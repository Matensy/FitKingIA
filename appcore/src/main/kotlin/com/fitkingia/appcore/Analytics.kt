package com.fitkingia.appcore

import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.ExerciseId
import java.time.Duration
import java.time.LocalDate

/** Um dia no calendário de treinos. */
data class CalendarDay(val date: LocalDate, val workouts: Int, val sets: Int)

/** Resumo de um período (mês, semana): o que foi feito, sem julgamento. */
data class PeriodReport(
    val from: LocalDate,
    val to: LocalDate,
    val workouts: Int,
    val sets: Int,
    val volumeKg: Double,
    val minutes: Int,
    val activeDays: Int,
    val records: List<PrRow>,
    /** Séries por músculo principal (nome → séries), da maior para a menor. */
    val muscleSets: List<Pair<String, Int>>,
    val topExercises: List<Pair<String, Int>>,
)

/** Exercício que já tem registro: para a lista "todos os exercícios" do Progresso. */
data class LoggedExercise(val id: ExerciseId, val name: String, val sessions: Int, val last: LocalDate)

/** Treino com séries, como entra nas análises (só concluídos, sem aquecimento). */
data class WorkoutWithSets(val row: WorkoutRow, val sets: List<LoggedSet>)

object Analytics {
    /** Dias de [from] até [to] (inclusive), com quantos treinos e séries em cada. */
    fun calendar(workouts: List<WorkoutWithSets>, from: LocalDate, to: LocalDate): List<CalendarDay> {
        val byDay = workouts.groupBy { it.row.startedAt.toLocalDate() }
        val out = mutableListOf<CalendarDay>()
        var d = from
        while (!d.isAfter(to)) {
            val ws = byDay[d].orEmpty()
            out += CalendarDay(d, ws.size, ws.sumOf { w -> w.sets.count { !it.warmup } })
            d = d.plusDays(1)
        }
        return out
    }

    fun period(workouts: List<WorkoutWithSets>, from: LocalDate, to: LocalDate, prs: List<PrRow>, kb: KnowledgeBase): PeriodReport {
        val inRange = workouts.filter { val d = it.row.startedAt.toLocalDate(); !d.isBefore(from) && !d.isAfter(to) }
        val sets = inRange.flatMap { w -> w.sets.filter { !it.warmup } }
        val minutes = inRange.sumOf { w ->
            val end = w.row.finishedAt ?: return@sumOf 0
            Duration.between(w.row.startedAt, end).toMinutes().coerceIn(0, 300).toInt()
        }
        val muscles = HashMap<String, Int>()
        val exercises = HashMap<String, Int>()
        for (s in sets) {
            val ex = kb.exerciseOrNull(s.exerciseId)
            exercises.merge(ex?.name ?: s.exerciseId.value, 1, Int::plus)
            ex?.primaryMuscles?.forEach { m -> muscles.merge(kb.muscleName(m), 1, Int::plus) }
        }
        val volume = sets.sumOf { s -> if (kb.exerciseOrNull(s.exerciseId)?.timed == true) 0.0 else s.loadKg * s.reps }
        return PeriodReport(
            from, to, inRange.size, sets.size, volume, minutes, inRange.map { it.row.startedAt.toLocalDate() }.distinct().size,
            prs.filter { !it.date.isBefore(from) && !it.date.isAfter(to) },
            muscles.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).map { it.key to it.value },
            exercises.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(5).map { it.key to it.value },
        )
    }

    fun loggedExercises(workouts: List<WorkoutWithSets>, kb: KnowledgeBase): List<LoggedExercise> =
        workouts.flatMap { w -> w.sets.filter { !it.warmup }.map { it.exerciseId to w.row.startedAt.toLocalDate() }.distinct() }
            .groupBy({ it.first }, { it.second })
            .map { (id, dates) -> LoggedExercise(id, kb.exerciseOrNull(id)?.name ?: id.value, dates.size, dates.max()) }
            .sortedWith(compareByDescending<LoggedExercise> { it.last }.thenBy { it.name })
}

/**
 * Cronômetro de intervalos (sem depender de tela): a lista de fases e "onde estou" num instante. A tela só
 * pergunta [stateAt] a cada tique — pausar e voltar não acumulam erro.
 */
object IntervalTimer {
    enum class Kind(val label: String, val hint: String) {
        EMOM("EMOM", "A cada minuto, faça as repetições combinadas; o que sobrar do minuto é descanso."),
        TABATA("Tabata", "Trabalho forte e pausa curta, em rodadas (o clássico é 20 s / 10 s × 8)."),
        AMRAP("AMRAP", "Máximo de voltas possível no tempo total."),
        INTERVALS("Intervalos", "Trabalho e descanso do jeito que você escolher."),
    }

    data class Config(val kind: Kind, val rounds: Int, val workSeconds: Int, val restSeconds: Int, val prepSeconds: Int = 10) {
        companion object {
            fun default(kind: Kind) = when (kind) {
                Kind.EMOM -> Config(kind, 10, 60, 0)
                Kind.TABATA -> Config(kind, 8, 20, 10)
                Kind.AMRAP -> Config(kind, 1, 12 * 60, 0)
                Kind.INTERVALS -> Config(kind, 6, 40, 20)
            }
        }
    }

    data class Phase(val label: String, val seconds: Int, val work: Boolean, val round: Int)

    data class State(val index: Int, val phase: Phase?, val leftSeconds: Int, val totalLeftSeconds: Int, val finished: Boolean)

    fun phases(c: Config): List<Phase> {
        val out = mutableListOf<Phase>()
        if (c.prepSeconds > 0) out += Phase("Prepare-se", c.prepSeconds, work = false, round = 0)
        when (c.kind) {
            Kind.EMOM -> for (r in 1..c.rounds) out += Phase("Minuto $r", c.workSeconds, work = true, round = r)
            Kind.AMRAP -> out += Phase("AMRAP", c.workSeconds, work = true, round = 1)
            Kind.TABATA, Kind.INTERVALS -> for (r in 1..c.rounds) {
                out += Phase("Trabalho", c.workSeconds, work = true, round = r)
                if (c.restSeconds > 0 && r < c.rounds) out += Phase("Descanso", c.restSeconds, work = false, round = r)
            }
        }
        return out
    }

    fun totalSeconds(c: Config): Int = phases(c).sumOf { it.seconds }

    /** Estado depois de [elapsedMs] rodando. */
    fun stateAt(phases: List<Phase>, elapsedMs: Long): State {
        val total = phases.sumOf { it.seconds }
        var acc = 0L
        phases.forEachIndexed { i, p ->
            val end = acc + p.seconds * 1000L
            if (elapsedMs < end) {
                val left = ((end - elapsedMs + 999) / 1000).toInt()
                val totalLeft = ((total * 1000L - elapsedMs + 999) / 1000).toInt()
                return State(i, p, left, totalLeft, finished = false)
            }
            acc = end
        }
        return State(phases.size, null, 0, 0, finished = true)
    }
}

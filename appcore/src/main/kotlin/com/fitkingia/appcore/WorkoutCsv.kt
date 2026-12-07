package com.fitkingia.appcore

import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.ExerciseId
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Importar e exportar histórico de treinos em CSV, para quem vem de outro app ou quer os dados numa planilha.
 * Reconhece as colunas pelos nomes do cabeçalho (os formatos de exportação mais comuns de apps de treino:
 * data, nome do treino, exercício, carga, repetições, segundos, RPE e tipo de série) — não pelo nome do app.
 * A exportação usa um formato de colunas simples e muito aceito por outros apps e planilhas.
 */
object WorkoutCsv {
    data class Row(val exercise: String, val loadKg: Double, val reps: Int, val rir: Int?, val warmup: Boolean)
    data class Workout(val startedAt: LocalDateTime, val minutes: Int?, val name: String, val rows: List<Row>)

    data class Parsed(
        val workouts: List<Workout>,
        /** Nome no arquivo → exercício do banco (null = não reconhecido). */
        val names: Map<String, ExerciseId?>,
        val skippedRows: Int,
        val pounds: Boolean,
    ) {
        val unresolved: List<String> get() = names.filterValues { it == null }.keys.sorted()
        val sets: Int get() = workouts.sumOf { it.rows.size }
    }

    private const val LB = 0.45359237

    fun parse(text: String, kb: KnowledgeBase): Parsed {
        val lines = text.removePrefix("﻿").lines().filter { it.isNotBlank() }
        require(lines.size >= 2) { "Arquivo vazio ou sem linhas de treino." }
        val delimiter = if (lines[0].count { it == ';' } > lines[0].count { it == ',' }) ';' else ','
        val header = split(lines[0], delimiter).map { it.trim().lowercase(Locale.ROOT) }
        fun col(vararg names: String): Int? = names.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } }
        fun colStarting(prefix: String): Int? = header.indexOfFirst { it.startsWith(prefix) }.takeIf { it >= 0 }

        val cDate = requireNotNull(col("date", "start_time", "data", "start time")) { "Não achei a coluna de data no cabeçalho." }
        val cExercise = requireNotNull(col("exercise name", "exercise_title", "exercise", "exercício", "exercicio")) { "Não achei a coluna do exercício no cabeçalho." }
        val cName = col("workout name", "title", "treino", "workout")
        val cWeightKg = col("weight_kg", "weight (kgs)", "weight (kg)", "carga", "carga (kg)", "peso")
        val cWeightLb = col("weight_lbs", "weight (lbs)", "weight (lb)")
        val cWeight = cWeightKg ?: col("weight") ?: colStarting("weight")
        val cReps = col("reps", "repetições", "repeticoes")
        val cSeconds = col("seconds", "duration_seconds", "time", "segundos")
        val cRpe = col("rpe")
        val cRir = col("rir")
        val cType = col("set_type", "set type")
        val cOrder = col("set order", "set_index")
        val cDuration = col("duration", "duração")
        val cEnd = col("end_time")
        val pounds = cWeightKg == null && cWeightLb != null
        val weightCol = if (pounds) cWeightLb else cWeight

        data class Raw(val start: LocalDateTime, val name: String, val minutes: Int?, val row: Row)
        val raws = mutableListOf<Raw>()
        var skipped = 0
        for (line in lines.drop(1)) {
            val f = split(line, delimiter)
            fun at(i: Int?) = i?.let { f.getOrNull(it)?.trim() }.orEmpty()
            val start = parseDate(at(cDate))
            val exercise = at(cExercise)
            // Linhas de "descanso" (algumas exportações têm "Rest Timer") e sem exercício ficam de fora.
            if (start == null || exercise.isEmpty() || at(cOrder).equals("rest timer", true)) { skipped++; continue }
            val type = at(cType).lowercase(Locale.ROOT)
            val warmup = type == "warmup" || type == "warm up" || type == "aquecimento" || at(cOrder).equals("w", true)
            var load = number(at(weightCol)) ?: 0.0
            if (pounds) load *= LB
            val seconds = number(at(cSeconds))?.roundToInt() ?: 0
            var reps = number(at(cReps))?.roundToInt() ?: 0
            if (reps <= 0 && seconds > 0) reps = seconds // exercício em tempo: o app guarda segundos em "repetições"
            if (reps <= 0) { skipped++; continue }
            val rir = number(at(cRir))?.roundToInt()?.coerceIn(0, 10)
                ?: number(at(cRpe))?.let { (10 - it).roundToInt().coerceIn(0, 10) }
            val minutes = duration(at(cDuration)) ?: parseDate(at(cEnd))?.let { java.time.Duration.between(start, it).toMinutes().toInt() }
            raws += Raw(start, at(cName).ifEmpty { "Treino importado" }, minutes,
                Row(exercise, (load * 100).roundToInt() / 100.0, reps, rir, warmup))
        }
        val workouts = raws.groupBy { it.start to it.name }.map { (k, v) -> Workout(k.first, v.firstNotNullOfOrNull { it.minutes }, k.second, v.map { it.row }) }
            .sortedBy { it.startedAt }
        val names = workouts.flatMap { w -> w.rows.map { it.exercise } }.distinct()
            .associateWith { n -> kb.findExercise(n)?.takeIf { PlanText.normalize(it.name) == PlanText.normalize(n) }?.id ?: PlanText.match(n, kb)?.exercise?.id ?: englishMatch(n, kb) }
        return Parsed(workouts, names, skipped, pounds)
    }

    /** Exportação: uma linha por série, colunas simples (aceitas por planilhas e por outros apps). */
    fun export(workouts: List<WorkoutWithSets>, kb: KnowledgeBase): String {
        val sb = StringBuilder("Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE\n")
        val fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
        for (w in workouts) {
            val duration = w.row.finishedAt?.let { java.time.Duration.between(w.row.startedAt, it).toMinutes() }?.let { m ->
                if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"
            } ?: ""
            val order = HashMap<ExerciseId, Int>()
            for (s in w.sets) {
                val ex = kb.exerciseOrNull(s.exerciseId)
                val n = if (s.warmup) "W" else order.merge(s.exerciseId, 1, Int::plus).toString()
                val timed = ex?.timed == true
                sb.append(listOf(
                    w.row.startedAt.format(fmt), w.row.plan?.name ?: "Treino", duration, ex?.name ?: s.exerciseId.value, n,
                    if (timed) "" else num(s.loadKg), if (timed) "0" else s.reps.toString(), "", if (timed) s.reps.toString() else "",
                    "", "", s.rir?.let { num((10 - it).toDouble()) } ?: "",
                ).joinToString(",") { quote(it) }).append('\n')
            }
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------------------------------------

    private fun num(v: Double): String = if (v == v.toLong().toDouble()) v.toLong().toString() else v.toString()

    private fun quote(s: String): String = if (s.any { it == ',' || it == '"' || it == '\n' }) "\"" + s.replace("\"", "\"\"") + "\"" else s

    /** CSV com aspas ("a, b" e aspas dobradas). */
    fun split(line: String, delimiter: Char = ','): List<String> {
        val out = mutableListOf<String>()
        val cur = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && line.getOrNull(i + 1) == '"' -> { cur.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == delimiter && !quoted -> { out += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
            i++
        }
        out += cur.toString()
        return out
    }

    private fun number(s: String): Double? {
        if (s.isBlank()) return null
        val t = s.trim()
        // "62,5" (vírgula decimal) e "1,234.5" (milhar).
        val normalized = if (t.contains(',') && !t.contains('.')) t.replace(',', '.') else t.replace(",", "")
        return normalized.toDoubleOrNull()
    }

    private val DATE_FORMATS = listOf(
        "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "d MMM yyyy, HH:mm", "d MMM yyyy HH:mm",
        "dd/MM/yyyy HH:mm:ss", "dd/MM/yyyy HH:mm",
    ).map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }
    private val DAY_FORMATS = listOf("yyyy-MM-dd", "dd/MM/yyyy", "d MMM yyyy").map { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

    fun parseDate(s: String): LocalDateTime? {
        val t = s.trim().removeSuffix("Z")
        if (t.isEmpty()) return null
        for (f in DATE_FORMATS) runCatching { return LocalDateTime.parse(t, f) }
        runCatching { return LocalDateTime.parse(t.take(19)) }
        for (f in DAY_FORMATS) runCatching { return LocalDate.parse(t, f).atTime(LocalTime.of(12, 0)) }
        return null
    }

    /** "1h 5m", "45m", "01:05:00", "3900" (segundos) → minutos. */
    private fun duration(s: String): Int? {
        val t = s.trim().lowercase(Locale.ROOT)
        if (t.isEmpty()) return null
        Regex("""(?:(\d+)\s*h)?\s*(?:(\d+)\s*m(?:in)?)?""").matchEntire(t)?.takeIf { it.value.isNotBlank() }?.let { m ->
            val h = m.groupValues[1].toIntOrNull() ?: 0
            val min = m.groupValues[2].toIntOrNull() ?: 0
            if (h + min > 0) return h * 60 + min
        }
        Regex("""(\d+):(\d{2})(?::(\d{2}))?""").matchEntire(t)?.let { m ->
            return if (m.groupValues[3].isEmpty()) m.groupValues[1].toInt() else m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
        }
        return t.toIntOrNull()?.let { it / 60 }
    }

    /** Nomes em inglês dos exercícios mais comuns (arquivos de apps estrangeiros). */
    private val ENGLISH = mapOf(
        "squat" to "barbell_back_squat", "back squat" to "barbell_back_squat", "front squat" to "front_squat", "goblet squat" to "goblet_squat",
        "leg press" to "leg_press", "hack squat" to "hack_squat", "bulgarian split squat" to "bulgarian_split_squat", "lunge" to "walking_lunge",
        "walking lunge" to "walking_lunge", "leg extension" to "leg_extension", "deadlift" to "conventional_deadlift",
        "romanian deadlift" to "romanian_deadlift", "stiff leg deadlift" to "romanian_deadlift", "hip thrust" to "barbell_hip_thrust",
        "glute bridge" to "glute_bridge", "leg curl" to "lying_or_seated_leg_curl", "lying leg curl" to "lying_or_seated_leg_curl",
        "seated leg curl" to "lying_or_seated_leg_curl", "standing calf raise" to "standing_calf_raise_machine", "calf raise" to "standing_calf_raise_machine",
        "seated calf raise" to "seated_calf_raise", "hip abduction" to "hip_abduction_machine", "hip adduction" to "hip_adduction_machine",
        "bench press" to "barbell_bench_press", "incline bench press" to "incline_barbell_bench_press", "dumbbell bench press" to "dumbbell_bench_press",
        "incline dumbbell press" to "incline_dumbbell_press", "chest press" to "machine_chest_press", "push up" to "push_up", "push-up" to "push_up",
        "chest dip" to "chest_dip", "dips" to "chest_dip", "chest fly" to "pec_deck", "pec deck" to "pec_deck", "cable fly" to "cable_fly",
        "cable crossover" to "cable_fly", "overhead press" to "barbell_overhead_press", "shoulder press" to "dumbbell_shoulder_press",
        "lateral raise" to "dumbbell_lateral_raise", "cable lateral raise" to "cable_lateral_raise", "reverse fly" to "reverse_pec_deck",
        "face pull" to "face_pull", "bent over row" to "barbell_row", "barbell row" to "barbell_row", "dumbbell row" to "one_arm_dumbbell_row",
        "seated cable row" to "seated_cable_row", "seated row" to "seated_cable_row", "t bar row" to "t_bar_row", "pull up" to "pull_up",
        "pull-up" to "pull_up", "chin up" to "chin_up", "chin-up" to "chin_up", "lat pulldown" to "lat_pulldown", "bicep curl" to "dumbbell_curl",
        "biceps curl" to "dumbbell_curl", "barbell curl" to "barbell_curl", "ez bar curl" to "ez_bar_curl", "hammer curl" to "hammer_curl",
        "preacher curl" to "preacher_curl", "cable curl" to "cable_curl", "triceps pushdown" to "cable_triceps_pushdown",
        "tricep pushdown" to "cable_triceps_pushdown", "triceps extension" to "overhead_cable_triceps_extension", "skullcrusher" to "skull_crusher",
        "skull crusher" to "skull_crusher", "plank" to "plank", "side plank" to "side_plank", "crunch" to "crunch", "cable crunch" to "cable_crunch",
        "hanging knee raise" to "hanging_knee_raise", "ab wheel" to "ab_wheel_rollout", "farmers walk" to "farmers_walk", "kettlebell swing" to "kettlebell_swing",
        "back extension" to "back_extension", "hyperextension" to "back_extension",
    )

    private fun englishMatch(name: String, kb: KnowledgeBase): ExerciseId? {
        // "Bench Press (Barbell)" → "bench press"; "Squat (Barbell)" → "squat".
        val base = PlanText.normalize(name.substringBefore("("))
        val equipment = PlanText.normalize(name.substringAfter("(", "").substringBefore(")"))
        val candidates = listOfNotNull(
            if (equipment.isNotEmpty()) "$equipment $base" else null,
            base,
        )
        for (c in candidates) ENGLISH[c]?.let { id -> ExerciseId(id).takeIf { kb.exerciseOrNull(it) != null }?.let { return it } }
        return null
    }
}

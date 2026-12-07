package com.fitkingia.appcore

import com.fitkingia.core.explain.Explanation
import com.fitkingia.core.knowledge.*
import com.fitkingia.core.model.*
import com.fitkingia.core.program.*
import java.time.DayOfWeek

/** Um exercício do plano montado pela pessoa (ou recebido do personal). */
data class PlanItem(
    var exerciseId: ExerciseId,
    var sets: Int = 3,
    var repsMin: Int = 8,
    var repsMax: Int = 12,
    /** Repetições sobrando ao fim da série (RIR). */
    var rir: Int = 2,
    var restSeconds: Int = 90,
    /** Mesma letra = supersérie/circuito. */
    var superset: String? = null,
    var note: String? = null,
    /** Exercício em tempo (prancha): segundos por série. */
    var holdMin: Int? = null,
    var holdMax: Int? = null,
    /**
     * Nome como está no plano ("Leg Press 45º", "Agachamento (Livre, Smith ou Hack)") quando difere do nome
     * do banco. É o nome que aparece em todo o app; null = nome do banco.
     */
    var label: String? = null,
)

/** Um dia/treino do plano ("Treino A", "Peito e tríceps"). */
data class PlanDay(
    var key: String,
    var name: String,
    var day: DayOfWeek? = null,
    var items: MutableList<PlanItem> = mutableListOf(),
    /** Observações do dia como vieram no plano (ex.: "Cardio 20 minutos esteira"), uma por linha. */
    var notes: String? = null,
)

/**
 * Rascunho editável de um plano. É o que as telas de montar/editar manipulam; [Plans.toProgram] o
 * transforma no mesmo [Program] que o motor gera, e daí em diante Hoje, Semana, Treino, progressão e
 * troca de exercício funcionam igual. O app NÃO muda o que a pessoa montou: só analisa e avisa.
 */
data class PlanDraft(
    var name: String = "Meu treino",
    var days: MutableList<PlanDay> = mutableListOf(),
    var author: String? = null,
    var notes: String? = null,
    var source: PlanSource = PlanSource.CUSTOM,
    /** Plano salvo que este rascunho edita (null = novo). */
    var programId: Long? = null,
) {
    fun deepCopy(): PlanDraft = copy(days = days.map { d -> d.copy(items = d.items.map { it.copy() }.toMutableList()) }.toMutableList())

    /** Chave nova para um dia adicionado (estável: treinos feitos ficam ligados ao dia certo). */
    fun newDayKey(): String {
        var n = days.size + 1
        while (days.any { it.key == "d$n" }) n++
        return "d$n"
    }

    val exerciseCount: Int get() = days.sumOf { it.items.size }
}

object Plans {
    const val CUSTOM_SPLIT = "custom"

    /** Limites de edição (os mesmos do kit de toque: +/−). */
    val SETS = 1..10
    val REPS = 1..50
    val RIR = 0..5
    val REST = 15..600

    /** "Modelo" de um plano que não veio do banco: o próprio plano, para as telas que mostram a divisão. */
    fun syntheticSplit(id: String, name: String, sessions: List<PlannedSession>) = SplitTemplate(
        id = SplitId(id), name = name, daysPerWeek = sessions.size, minTier = TrainingTier.NOVICE, focuses = emptySet(), priority = 0,
        rationale = "Plano seu: o app segue os exercícios, séries e repetições que estão nele e só sugere carga, adapta o dia quando você pede e avisa o que vê.",
        sessions = sessions.map { s -> SessionTemplate(s.key, s.name, s.exercises.map { e -> Slot(e.exercise.pattern, e.role, e.sets) }) },
    )

    /** Papel de cada exercício, pela posição: os dois primeiros compostos são principais, os outros compostos secundários. */
    fun roles(items: List<PlanItem>, kb: KnowledgeBase): List<SlotRole> {
        var compounds = 0
        return items.map { it ->
            val ex = kb.exerciseOrNull(it.exerciseId)
            when {
                ex == null || ex.mechanic == Mechanic.ISOLATION -> SlotRole.ACCESSORY
                compounds++ < 2 -> SlotRole.MAIN
                else -> SlotRole.SECONDARY
            }
        }
    }

    /** O exercício com o nome do plano (se houver): é o que todas as telas mostram. */
    fun labeled(ex: Exercise, label: String?): Exercise =
        label?.trim()?.takeIf { it.isNotEmpty() && it != ex.name }?.let { ex.copy(name = it) } ?: ex

    /** Nome do plano a guardar para [e] (null quando é o próprio nome do banco). */
    fun labelOf(e: PlannedExercise, kb: KnowledgeBase): String? =
        e.exercise.name.takeIf { n -> kb.exerciseOrNull(e.exercise.id)?.name?.let { it != n } == true }

    fun planned(item: PlanItem, role: SlotRole, ex0: Exercise): PlannedExercise {
        val ex = labeled(ex0, item.label)
        val reps = item.repsMin.coerceIn(REPS)..item.repsMax.coerceIn(REPS).coerceAtLeast(item.repsMin.coerceIn(REPS))
        val rest = item.restSeconds.coerceIn(REST)
        val hold = if (ex.timed) (item.holdMin ?: 20)..(item.holdMax ?: item.holdMin ?: 45).coerceAtLeast(item.holdMin ?: 20) else null
        val p = RepPrescription(reps, item.rir.coerceIn(RIR), (rest - 15).coerceAtLeast(15)..(rest + 15), "controlada", hold)
        return PlannedExercise(ex, role, item.sets.coerceIn(SETS), p, rest, note = item.note?.takeIf { it.isNotBlank() },
            superset = item.superset?.takeIf { it.isNotBlank() })
    }

    /**
     * Rascunho → programa. Exercícios que não existem no banco (removidos, ou de um código de outra versão)
     * são ignorados e contados em [Conversion.skipped].
     */
    fun toProgram(draft: PlanDraft, kb: KnowledgeBase, profile: UserProfile?): Conversion {
        val clock = SessionClock(kb.ruleSet.timing.params)
        var skipped = 0
        val sessions = draft.days.map { d ->
            val known = d.items.filter { kb.exerciseOrNull(it.exerciseId) != null }
            skipped += d.items.size - known.size
            val roles = roles(known, kb)
            val items = known.mapIndexed { i, it -> planned(it, roles[i], kb.exercise(it.exerciseId)) }
            val budget = d.day?.let { day -> profile?.availability?.firstOrNull { it.day == day }?.minutes }
            PlannedSession(d.key, d.name.ifBlank { "Treino" }, items, d.day, budget, clock.estimateMinutes(items), d.notes?.trim()?.ifEmpty { null })
        }
        val focus = profile?.focus ?: TrainingFocus.HYPERTROPHY
        val tier = profile?.tier ?: TrainingTier.INTERMEDIATE
        val weekly = VolumeCalculator(kb.ruleSet.volume.params).weekly(sessions)
        val targets = VolumeTargets(kb).forProgram(focus, tier, emptySet())
        val base = Program(
            syntheticSplit(CUSTOM_SPLIT, draft.name.ifBlank { "Meu treino" }, sessions), focus, tier, sessions, weekly, targets,
            explanations = listOfNotNull(
                Explanation.rule(
                    when (draft.source) {
                        PlanSource.IMPORTED -> "Plano recebido${draft.author?.let { " de $it" } ?: ""}: o app segue o plano como veio e só sugere carga e adapta o dia quando você pede."
                        else -> "Plano montado por você: o app segue os exercícios, séries e repetições que você escolheu e só sugere carga e adapta o dia quando você pede."
                    },
                ),
                draft.notes?.takeIf { it.isNotBlank() }?.let { Explanation.rule("Observações do plano: $it") },
            ),
            warnings = emptyList(),
        )
        return Conversion(base.copy(warnings = review(base, kb)), skipped)
    }

    data class Conversion(val program: Program, val skipped: Int)

    /**
     * Análise do plano (não muda nada): volume semanal por músculo comparado com a faixa da regra de
     * volume, músculos sem trabalho direto, sessões longas e dias repetidos. Vira "avisos" no Por quê.
     */
    fun review(program: Program, kb: KnowledgeBase): List<Explanation> {
        val rule = kb.ruleSet.volume.id
        val out = mutableListOf<Explanation>()
        val low = kb.trackedMuscles.filter { m -> (program.weeklyVolume[m.id] ?: 0.0) + 1e-9 < (program.volumeTargets[m.id]?.min ?: 0.0) }
        val high = kb.trackedMuscles.filter { m -> (program.weeklyVolume[m.id] ?: 0.0) > (program.volumeTargets[m.id]?.max ?: Double.MAX_VALUE) + 1e-9 }
        val none = low.filter { m -> program.sessions.none { s -> s.exercises.any { m.id in it.exercise.primaryMuscles } } }
        if (none.isNotEmpty()) out += Explanation.rule(
            "Sem exercício direto no plano: ${none.joinToString { it.name.lowercase() }}. Se for intencional, tudo bem — senão, vale incluir.", rule,
        )
        val lowWithWork = low - none.toSet()
        if (lowWithWork.isNotEmpty()) out += Explanation.rule(
            "Abaixo da faixa semanal (séries/semana, contagem fracionada): " +
                lowWithWork.joinToString { "${it.name.lowercase()} ${Fmt.num(program.weeklyVolume[it.id] ?: 0.0)} de ${Fmt.num(program.volumeTargets[it.id]?.min ?: 0.0)}" } + ".",
            rule,
        )
        if (high.isNotEmpty()) out += Explanation.rule(
            "Acima do teto semanal: " +
                high.joinToString { "${it.name.lowercase()} ${Fmt.num(program.weeklyVolume[it.id] ?: 0.0)} de ${Fmt.num(program.volumeTargets[it.id]?.max ?: 0.0)}" } +
                ". Mais séries que isso tendem a render pouco e cansar mais.",
            rule,
        )
        for (s in program.sessions) {
            val budget = s.budgetMinutes
            if (budget != null && s.estimatedMinutes > budget + 5) out += Explanation.rule(
                "${s.name}: ~${s.estimatedMinutes} min estimados para ${budget} min disponíveis no dia. Use \"⚡ Pouco tempo\" no dia ou ajuste o plano.",
                kb.ruleSet.timing.id,
            )
        }
        val days = program.sessions.mapNotNull { it.day }
        days.groupBy { it }.filter { it.value.size > 1 }.keys.forEach { d ->
            out += Explanation.rule("Dois treinos marcados para ${d.pt()}: só o primeiro aparece no dia.")
        }
        return out
    }

    /** Programa salvo (do motor, próprio ou recebido) → rascunho editável. */
    fun draftOf(stored: StoredProgram, kb: KnowledgeBase): PlanDraft = PlanDraft(
        name = stored.meta.name ?: stored.program.split.name,
        days = stored.program.sessions.map { s ->
            PlanDay(s.key, s.name, s.day, s.exercises.map { e ->
                PlanItem(
                    e.exercise.id, e.sets, e.prescription.reps.first, e.prescription.reps.last, e.prescription.rir, e.restSeconds,
                    e.superset, e.note, e.prescription.holdSeconds?.first, e.prescription.holdSeconds?.last, labelOf(e, kb),
                )
            }.toMutableList(), s.notes)
        }.toMutableList(),
        author = stored.meta.author, notes = stored.meta.notes,
        source = if (stored.meta.source == PlanSource.ENGINE) PlanSource.CUSTOM else stored.meta.source,
        programId = if (stored.meta.source == PlanSource.ENGINE) null else stored.id,
    )

    /** Item com a prescrição padrão do papel/objetivo (ponto de partida ao adicionar um exercício). */
    fun defaultItem(ex: Exercise, role: SlotRole, kb: KnowledgeBase, focus: TrainingFocus = TrainingFocus.HYPERTROPHY): PlanItem {
        val p = kb.ruleSet.prescription.params.forRole(focus, role)
        val rest = (p.restSeconds.first + p.restSeconds.last) / 2
        return PlanItem(
            ex.id, sets = if (role == SlotRole.ACCESSORY) 3 else 3, repsMin = p.reps.first, repsMax = p.reps.last, rir = p.rir,
            restSeconds = (rest / 15) * 15,
            holdMin = if (ex.timed) kb.ruleSet.prescription.params.timedHoldSeconds.first else null,
            holdMax = if (ex.timed) kb.ruleSet.prescription.params.timedHoldSeconds.last else null,
        )
    }
}

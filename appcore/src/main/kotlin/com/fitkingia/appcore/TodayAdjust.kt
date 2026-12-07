package com.fitkingia.appcore

import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.*
import com.fitkingia.core.program.Eligibility
import com.fitkingia.core.program.PlannedExercise
import com.fitkingia.core.program.PlannedSession
import com.fitkingia.core.program.UserConstraints
import com.fitkingia.core.session.ChangeKind
import com.fitkingia.core.session.SessionChange
import com.fitkingia.core.program.SessionClock
import com.fitkingia.core.substitution.SubstitutionEngine

/**
 * Ajustes "só hoje" do treino do dia, sem mexer no plano: treinar em outro lugar (outro equipamento) e
 * dor hoje. Cada exercício que não dá para fazer vira o substituto mais parecido (mesmo padrão/músculos)
 * que caiba no equipamento e poupe a articulação — com as mesmas séries, repetições e descanso do plano.
 * Sem substituto possível, o exercício sai do treino de hoje e isso é dito.
 */
object TodayAdjust {
    data class Result(val session: PlannedSession, val changes: List<SessionChange>)

    fun apply(
        session: PlannedSession,
        kb: KnowledgeBase,
        profile: UserProfile?,
        equipment: Set<EquipmentId>?,
        equipmentLabel: String?,
        pain: JointLimitation?,
    ): Result {
        if (equipment == null && pain == null) return Result(session, emptyList())
        val all = kb.equipment.map { it.id }.toSet()
        // Só equipamento e dor decidem o que trocar: o plano pode ter exercícios fora do perfil (vieram do personal).
        val check = UserConstraints(TrainingTier.ADVANCED, equipment ?: all, listOfNotNull(pain))
        val search = (profile?.let { UserConstraints.of(it) } ?: UserConstraints(TrainingTier.INTERMEDIATE, all))
            .let { c -> c.copy(equipment = equipment ?: all, limitations = c.limitations.filter { it.joint != pain?.joint } + listOfNotNull(pain)) }
        val engine = SubstitutionEngine(kb)
        val used = session.exercises.map { it.exercise.id }.toMutableSet()
        val changes = mutableListOf<SessionChange>()
        val out = mutableListOf<PlannedExercise>()
        for (pe in session.exercises) {
            val why = Eligibility.check(pe.exercise, check)
            if (why == null) { out += pe; continue }
            val reason = when (why) {
                com.fitkingia.core.program.IneligibleReason.EQUIPMENT -> "sem o equipamento ${equipmentLabel?.let { "em \"$it\"" } ?: "de hoje"}"
                else -> "poupar ${pain?.joint?.label ?: "a articulação"} hoje"
            }
            val sub = engine.find(pe.exercise.id, search, profile?.focus, pain?.joint, limit = 6, painSeverity = pain?.severity ?: 3)
                .options.firstOrNull { it.exercise.id !in used }?.exercise
            if (sub == null) {
                changes += SessionChange(ChangeKind.REMOVED, pe.exercise.name, "${pe.exercise.name} fica fora hoje", "nenhum substituto parecido — $reason")
                continue
            }
            used += sub.id
            val hold = if (sub.timed) pe.prescription.holdSeconds ?: (20..45) else null
            out += pe.copy(exercise = sub, prescription = pe.prescription.copy(holdSeconds = hold), note = "No lugar de ${pe.exercise.name} (só hoje)")
            changes += SessionChange(ChangeKind.SUBSTITUTED, pe.exercise.name, "${pe.exercise.name} → ${sub.name}", reason)
        }
        val clock = SessionClock(kb.ruleSet.timing.params)
        return Result(session.copy(exercises = out, estimatedMinutes = clock.estimateMinutes(out)), changes)
    }
}

/**
 * Ordem de execução com supersérie: depois de uma série de um exercício do bloco, vai para o próximo do
 * mesmo bloco que ainda tem série; o descanso só vem ao fim da volta. Sem supersérie, fica no exercício.
 */
object WorkoutFlow {
    data class Next(val index: Int, val rest: Boolean)

    /** Exercícios do mesmo bloco que [index] (o próprio, se não tiver letra). */
    fun block(exercises: List<PlannedExercise>, index: Int): List<Int> {
        val letter = exercises[index].superset ?: return listOf(index)
        // Bloco = sequência contígua com a mesma letra.
        var a = index
        while (a > 0 && exercises[a - 1].superset == letter) a--
        var b = index
        while (b < exercises.lastIndex && exercises[b + 1].superset == letter) b++
        return (a..b).toList()
    }

    /** Depois de registrar uma série em [index]: para onde ir e se descansa agora. */
    fun afterSet(exercises: List<PlannedExercise>, index: Int, done: (Int) -> Int): Next {
        val block = block(exercises, index)
        if (block.size == 1) return Next(index, rest = true)
        val pos = block.indexOf(index)
        // Próximo do bloco com série pendente, na ordem, dando a volta.
        for (k in 1..block.size) {
            val j = block[(pos + k) % block.size]
            if (done(j) < exercises[j].sets) {
                val wrapped = (pos + k) >= block.size
                return Next(j, rest = wrapped || j == index)
            }
        }
        return Next(index, rest = true)
    }

    /** Descanso ao fim de uma volta do bloco: o maior descanso planejado entre os exercícios dele. */
    fun restAfter(exercises: List<PlannedExercise>, index: Int): Int = block(exercises, index).maxOf { exercises[it].restSeconds }
}

package com.fitkingia.appcore

import com.fitkingia.core.knowledge.Exercise
import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.*
import com.fitkingia.knowledge.sql.SqlDatabase
import java.text.Normalizer

/**
 * Exercícios criados pela pessoa ("Remada no aparelho da minha academia"). Ficam no user.db e são
 * juntados ao banco de conhecimento quando o app abre, para todos os motores (volume, troca, figura,
 * progressão) tratarem o exercício como qualquer outro.
 */
object CustomExercises {
    const val PREFIX = "custom_"

    fun isCustom(id: ExerciseId) = id.value.startsWith(PREFIX)

    /** Banco de conhecimento + exercícios personalizados do user.db. */
    fun extend(base: KnowledgeBase, db: SqlDatabase): KnowledgeBase {
        val defs = runCatching { UserRepository(db, base).customExercises() }.getOrDefault(emptyList())
        if (defs.isEmpty()) return base
        val known = base.exercises.map { it.id }.toSet()
        val extra = defs.mapNotNull { toExercise(it, base) }.filter { it.id !in known }
        return with(base) {
            KnowledgeBase(muscles, patterns, equipment, environments, exercises + extra, splits, sports, safetyQuestions,
                foods, supplements, sources, claims, rules, ruleSet, meta)
        }
    }

    /** Definição → exercício do core. Músculo, padrão ou equipamento desconhecido descarta o item (nunca quebra o app). */
    fun toExercise(d: CustomExerciseDef, kb: KnowledgeBase): Exercise? = runCatching {
        val primary = d.primary.map(::MuscleId).filter { m -> kb.muscles.any { it.id == m } }.toSet()
        if (primary.isEmpty()) return null
        val pattern = PatternId(d.pattern).takeIf { p -> kb.patterns.any { it.id == p } } ?: return null
        Exercise(
            id = ExerciseId(d.id), name = d.name, aliases = emptyList(), pattern = pattern,
            mechanic = Mechanic.valueOf(d.mechanic), laterality = Laterality.valueOf(d.laterality), loadType = LoadType.valueOf(d.loadType),
            primaryMuscles = primary,
            secondaryMuscles = d.secondary.map(::MuscleId).filter { m -> kb.muscles.any { it.id == m } && m !in primary }.toSet(),
            equipment = d.equipment.map(::EquipmentId).filter { e -> kb.equipment.any { it.id == e } }.toSet(),
            difficulty = 2, stability = 2, mobility = 2,
            instructions = d.instructions?.lines()?.map(String::trim)?.filter(String::isNotEmpty).orEmpty()
                .ifEmpty { listOf("Exercício criado por você: siga a execução que você ou seu personal combinaram.") },
            staple = 1, timed = d.timed,
        )
    }.getOrNull()

    /** Id estável a partir do nome: "Remada no aparelho X" → "custom_remada_no_aparelho_x" (com sufixo se já existir). */
    fun newId(name: String, existing: Set<String>): String {
        val slug = Normalizer.normalize(name.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9]+"), "_").trim('_').take(40).ifEmpty { "exercicio" }
        var id = PREFIX + slug
        var n = 2
        while (id in existing) id = PREFIX + slug + "_" + n++
        return id
    }
}

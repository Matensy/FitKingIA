package com.fitkingia.appcore

import com.fitkingia.core.knowledge.Exercise
import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.Laterality
import com.fitkingia.core.model.LoadType
import com.fitkingia.core.model.Mechanic

/**
 * Catálogo para montar treino no app: exercícios do banco agrupados por grupo muscular (Peito, Costas,
 * Glúteos…) e um resumo de "para que serve" feito só com os dados do banco (músculos em foco, músculos
 * que também trabalham, tipo de movimento, equipamento). Não inventa benefício nem recomenda: é fato do banco.
 */
object ExerciseCatalog {
    /** Grupo do catálogo. [muscles] são ids de músculos do banco. */
    class Group(val key: String, val title: String, val emoji: String, val muscles: Set<String>)

    // Emojis do Emoji 5.0 ou anteriores (o Android 8 não desenha os mais novos).
    val GROUPS: List<Group> = listOf(
        Group("chest", "Peito", "🏋️", setOf("chest")),
        Group("back", "Costas", "🧗", setOf("lats", "mid_back", "traps", "lower_back")),
        Group("shoulders", "Ombros", "🤸", setOf("front_delts", "side_delts", "rear_delts")),
        Group("biceps", "Bíceps", "💪", setOf("biceps")),
        Group("triceps", "Tríceps", "💪", setOf("triceps")),
        Group("forearms", "Antebraço", "✊", setOf("forearms")),
        Group("glutes", "Glúteos", "🍑", setOf("glutes")),
        Group("quads", "Quadríceps", "🏃", setOf("quads")),
        Group("hamstrings", "Posterior de coxa", "🏃", setOf("hamstrings")),
        Group("adductors", "Adutores", "🏃", setOf("adductors")),
        Group("calves", "Panturrilha", "👟", setOf("calves")),
        Group("core", "Abdômen", "🧘", setOf("abs", "obliques")),
    )

    fun group(key: String): Group? = GROUPS.firstOrNull { it.key == key }

    /**
     * Exercícios de um grupo: [Listing.focused] têm o grupo como foco (o motivo de escolher o exercício);
     * [Listing.alsoWorks] têm o grupo entre os músculos principais, mas o foco é outro (ex.: agachamento em Glúteos).
     */
    class Listing(val group: Group, val focused: List<Exercise>, val alsoWorks: List<Exercise>) {
        val size get() = focused.size + alsoWorks.size
    }

    fun listing(kb: KnowledgeBase, group: Group, filter: (Exercise) -> Boolean = { true }): Listing {
        val ordered = kb.exercises.filter(filter).sortedWith(ORDER)
        val focused = ordered.filter { ex -> ex.focus.any { it.value in group.muscles } }
        val also = ordered.filter { ex -> ex !in focused && ex.primaryMuscles.any { it.value in group.muscles } }
        return Listing(group, focused, also)
    }

    /** Todos os grupos (na ordem de [GROUPS]), inclusive os vazios para o filtro atual. */
    fun listings(kb: KnowledgeBase, filter: (Exercise) -> Boolean = { true }): List<Listing> = GROUPS.map { listing(kb, it, filter) }

    /** Exercícios personalizados primeiro (são da pessoa), depois os mais usados como padrão, depois por nome. */
    private val ORDER = compareBy<Exercise> { !CustomExercises.isCustom(it.id) }.thenByDescending { it.staple }.thenBy { PlanText.normalize(it.name) }

    /** "Para que serve", em partes curtas para a tela. */
    data class Purpose(
        /** "Quadríceps" — músculo(s) em foco. */
        val focus: String,
        /** "Glúteos e adutores" — outros principais e secundários; null quando não há. */
        val also: String?,
        /** "Agachar · composto · máquina (prensa 45°)". */
        val how: String,
        /** Descrição do tipo de movimento, do banco ("Flexão simultânea de joelhos e quadril…"). */
        val pattern: String?,
    )

    fun purpose(ex: Exercise, kb: KnowledgeBase): Purpose {
        val focus = ex.focus.map { kb.muscleName(it) }
        val also = ((ex.primaryMuscles - ex.focus) + ex.secondaryMuscles).map { kb.muscleName(it) }
        val how = listOfNotNull(
            kb.patternName(ex.pattern),
            if (ex.mechanic == Mechanic.COMPOUND) "composto (várias articulações)" else "isolado (uma articulação)",
            if (ex.laterality == Laterality.UNILATERAL) "um lado por vez" else null,
            equipmentText(ex, kb),
            if (ex.timed) "em segundos" else null,
        ).joinToString(" · ")
        return Purpose(
            focus = joinPt(focus),
            also = also.takeIf { it.isNotEmpty() }?.let { joinPt(it.mapIndexed { i, s -> if (i == 0) s else s.lowerFirst() }) },
            how = how,
            pattern = runCatching { kb.pattern(ex.pattern).description }.getOrNull()?.takeIf { it.isNotBlank() },
        )
    }

    private fun equipmentText(ex: Exercise, kb: KnowledgeBase): String {
        val names = ex.equipment.mapNotNull { id -> runCatching { kb.equipment(id).name }.getOrNull() }
        if (names.isEmpty()) return if (ex.loadType == LoadType.BODYWEIGHT) "peso do corpo" else "sem equipamento"
        return names.joinToString(", ") { it.lowerFirst() }
    }

    /** "a", "a e b", "a, b e c". */
    internal fun joinPt(items: List<String>): String = when (items.size) {
        0 -> ""
        1 -> items[0]
        else -> items.dropLast(1).joinToString(", ") + " e " + items.last()
    }

    /** Minúscula na primeira letra, a não ser que a palavra seja uma sigla ("TRX"). */
    private fun String.lowerFirst(): String {
        val first = split(' ').firstOrNull().orEmpty()
        return if (first.length > 1 && first.all { it.isUpperCase() || !it.isLetter() }) this else replaceFirstChar { it.lowercaseChar() }
    }
}

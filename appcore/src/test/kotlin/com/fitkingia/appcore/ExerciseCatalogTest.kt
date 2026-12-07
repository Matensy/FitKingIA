package com.fitkingia.appcore

import com.fitkingia.core.model.ExerciseId
import com.fitkingia.knowledge.BundledKnowledge
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ExerciseCatalogTest {
    private val kb = BundledKnowledge.load()

    @Test
    fun `todo exercicio do banco aparece em algum grupo`() {
        val listings = ExerciseCatalog.listings(kb)
        val shown = listings.flatMap { it.focused + it.alsoWorks }.map { it.id }.toSet()
        val missing = kb.exercises.map { it.id }.filter { it !in shown }
        assertTrue(missing.isEmpty(), "fora do catálogo: $missing")
        assertTrue(listings.all { it.size > 0 }, "grupo vazio: ${listings.filter { it.size == 0 }.map { it.group.title }}")
    }

    @Test
    fun `costas tem remadas e puxadas no foco e agachamento fica em gluteos como tambem trabalha`() {
        val back = ExerciseCatalog.listing(kb, ExerciseCatalog.group("back")!!)
        val ids = back.focused.map { it.id.value }
        assertTrue(ids.any { "row" in it }, "remada em Costas: $ids")
        assertTrue(ids.any { "pulldown" in it || "pull_up" in it || "chin" in it }, "puxada em Costas: $ids")
        assertTrue(back.focused.none { it.pattern.value == "squat" })

        val glutes = ExerciseCatalog.listing(kb, ExerciseCatalog.group("glutes")!!)
        val legPress = kb.exercise(ExerciseId("leg_press"))
        assertTrue(legPress in glutes.alsoWorks, "leg press: foco em quadríceps, também glúteos")
        assertTrue(legPress in ExerciseCatalog.listing(kb, ExerciseCatalog.group("quads")!!).focused)
        // Mais usados primeiro.
        assertEquals(glutes.focused.map { it.staple }.sortedDescending(), glutes.focused.map { it.staple })
    }

    @Test
    fun `para que serve sai so dos dados do banco`() {
        val p = ExerciseCatalog.purpose(kb.exercise(ExerciseId("leg_press")), kb)
        assertEquals("Quadríceps", p.focus)
        assertEquals("Glúteos e adutores", p.also)
        assertTrue(p.how.startsWith("Agachar · composto"), p.how)
        assertNotNull(p.pattern)
        // Todo exercício do banco tem foco e descrição de movimento.
        kb.exercises.forEach { ex ->
            val q = ExerciseCatalog.purpose(ex, kb)
            assertTrue(q.focus.isNotBlank(), ex.id.value)
            assertTrue(q.how.isNotBlank(), ex.id.value)
        }
    }

    @Test
    fun `filtro de equipamento vale dentro do grupo`() {
        val noEquip = ExerciseCatalog.listing(kb, ExerciseCatalog.group("chest")!!) { it.equipment.isEmpty() }
        assertTrue(noEquip.size > 0)
        assertTrue((noEquip.focused + noEquip.alsoWorks).all { it.equipment.isEmpty() })
    }
}

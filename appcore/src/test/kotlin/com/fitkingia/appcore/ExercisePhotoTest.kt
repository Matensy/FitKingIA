package com.fitkingia.appcore

import com.fitkingia.core.model.ExerciseId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExercisePhotoTest {
    @Test fun `foto propria do exercicio vai e volta e some ao apagar os dados`() {
        val env = TestEnv()
        val leg = ExerciseId("leg_press_45")
        val row = ExerciseId("seated_cable_row")
        assertNull(env.app.exercisePhoto(leg), "sem usuário não há foto")
        assertTrue(env.app.exercisePhotos().isEmpty())
        env.app.setExercisePhoto(leg, "/data/fotos/leg.jpg")
        env.app.setExercisePhoto(row, "/data/fotos/remada.jpg")
        assertEquals("/data/fotos/leg.jpg", env.app.exercisePhoto(leg))
        assertEquals(mapOf(leg to "/data/fotos/leg.jpg", row to "/data/fotos/remada.jpg"), env.app.exercisePhotos())
        // Trocar e tirar a foto.
        env.app.setExercisePhoto(leg, "/data/fotos/leg2.jpg")
        assertEquals("/data/fotos/leg2.jpg", env.app.exercisePhoto(leg))
        env.app.setExercisePhoto(row, null)
        assertEquals(setOf(leg), env.app.exercisePhotos().keys)
        // "_" no id não vira curinga: outra preferência com prefixo parecido não entra.
        env.app.repo.setPref("exercise_photoXleg", "não é foto")
        assertEquals(setOf(leg), env.app.exercisePhotos().keys)
        env.app.deleteEverything()
        assertTrue(env.app.exercisePhotos().isEmpty())
    }
}

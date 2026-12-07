package com.fitkingia.appcore

import com.fitkingia.core.model.*
import com.fitkingia.core.session.ChangeKind
import java.time.DayOfWeek.*
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.test.*
import org.junit.jupiter.api.Test

/** Modelos prontos, ajustes só de hoje, supersérie, CSV, cópia de segurança, calendário e cronômetro de intervalos. */
class ToolsTest {
    private fun ex(env: TestEnv, id: String) = assertNotNull(env.kb.exerciseOrNull(ExerciseId(id)), id).id

    private fun withOwnPlan(): TestEnv {
        val env = TestEnv()
        env.app.submitProfileOnly(TestEnv.answers(kb = env.kb))
        val draft = PlanDraft("Plano de teste")
        draft.days += PlanDay("a", "Treino A", MONDAY, mutableListOf(
            PlanItem(ex(env, "barbell_bench_press"), 4, 6, 8, rir = 1, restSeconds = 150),
            PlanItem(ex(env, "barbell_back_squat"), 3, 5, 5, restSeconds = 180),
            PlanItem(ex(env, "cable_triceps_pushdown"), 3, 10, 12),
        ))
        env.app.savePlan(draft)
        return env
    }

    @Test fun `todos os modelos usam exercicios do banco`() {
        val env = TestEnv()
        for (t in PlanTemplates.all) {
            val missing = t.days.flatMap { it.items }.map { it.id }.filter { env.kb.exerciseOrNull(ExerciseId(it)) == null }
            assertTrue(missing.isEmpty(), "${t.name}: $missing")
            val draft = PlanTemplates.draft(t, env.kb)
            assertEquals(t.daysPerWeek, draft.days.size, t.name)
            val conv = Plans.toProgram(draft, env.kb, null)
            assertEquals(0, conv.skipped, t.name)
            assertTrue(conv.program.sessions.all { it.exercises.isNotEmpty() }, t.name)
            assertEquals(t.days.map { it.day }, conv.program.sessions.map { it.day }, t.name)
        }
        // "Inferiores" é o dia de glúteos, coxas e panturrilha; "Pernas" só no empurrar/puxar/pernas.
        assertTrue(PlanTemplates.all.filter { it.id != "ppl" }.flatMap { it.days }.none { it.name.startsWith("Pernas") })
    }

    @Test fun `treino em outro lugar troca so hoje mantendo series e repeticoes`() {
        val env = withOwnPlan()
        env.app.setTodayPlace(EnvironmentId("home"))
        val today = assertNotNull(env.app.todayView())
        val s = assertNotNull(today.session)
        val equipment = env.kb.environment(EnvironmentId("home")).equipment
        assertTrue(s.exercises.all { equipment.containsAll(it.exercise.equipment) }, s.exercises.joinToString { it.exercise.name })
        assertTrue(today.changes.any { it.kind == ChangeKind.SUBSTITUTED }, today.changes.joinToString())
        val first = s.exercises.first()
        assertEquals(4, first.sets)
        assertEquals(6..8, first.prescription.reps)
        assertEquals(150, first.restSeconds)
        assertTrue(first.note!!.contains("só hoje"))
        // O plano não mudou e amanhã (ou sem o ajuste) volta ao normal.
        assertEquals("barbell_bench_press", env.app.program()!!.program.sessions.first().exercises.first().exercise.id.value)
        env.app.setTodayPlace(null)
        assertEquals("barbell_bench_press", env.app.todayView()!!.session!!.exercises.first().exercise.id.value)
    }

    @Test fun `dor no joelho hoje troca o agachamento`() {
        val env = withOwnPlan()
        env.app.setTodayPain(Joint.KNEE, 6)
        val s = assertNotNull(env.app.todayView()?.session)
        assertTrue(s.exercises.none { it.exercise.id.value == "barbell_back_squat" }, s.exercises.joinToString { it.exercise.name })
        assertTrue(s.exercises.any { it.exercise.id.value == "barbell_bench_press" }, "o resto do treino fica")
        assertTrue(env.app.profile()!!.limitations.isEmpty(), "dor de hoje não vira limitação do perfil")
        env.app.setTodayPain(null)
        assertNull(env.app.todayPain())
    }

    @Test fun `superserie alterna os exercicios e descansa no fim da volta`() {
        val env = withOwnPlan()
        val kb = env.kb
        val items = listOf(
            Plans.planned(PlanItem(ex(env, "barbell_bench_press"), 3), SlotRole.MAIN, kb.exercise(ExerciseId("barbell_bench_press"))),
            Plans.planned(PlanItem(ex(env, "dumbbell_curl"), 2, restSeconds = 60, superset = "A"), SlotRole.ACCESSORY, kb.exercise(ExerciseId("dumbbell_curl"))),
            Plans.planned(PlanItem(ex(env, "cable_triceps_pushdown"), 2, restSeconds = 90, superset = "A"), SlotRole.ACCESSORY, kb.exercise(ExerciseId("cable_triceps_pushdown"))),
        )
        val done = IntArray(3)
        assertEquals(WorkoutFlow.Next(0, true), WorkoutFlow.afterSet(items, 0) { done[it] })
        done[1] = 1
        assertEquals(WorkoutFlow.Next(2, false), WorkoutFlow.afterSet(items, 1) { done[it] }, "rosca → tríceps sem descanso")
        done[2] = 1
        assertEquals(WorkoutFlow.Next(1, true), WorkoutFlow.afterSet(items, 2) { done[it] }, "fim da volta: descansa e volta à rosca")
        assertEquals(90, WorkoutFlow.restAfter(items, 2), "descanso do bloco = o maior")
        done[1] = 2; done[2] = 2
        assertEquals(WorkoutFlow.Next(2, true), WorkoutFlow.afterSet(items, 2) { done[it] })
    }

    @Test fun `csv de outro app entra no historico e nao duplica`() {
        val env = withOwnPlan()
        val csv = """
            Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE
            2026-09-01 18:00:00,Push,1h 5m,Bench Press (Barbell),1,60,10,,,,,8
            2026-09-01 18:00:00,Push,1h 5m,Bench Press (Barbell),2,62.5,8,,,,,9
            2026-09-01 18:00:00,Push,1h 5m,Lateral Raise (Dumbbell),1,8,15,,,,,
            2026-09-01 18:00:00,Push,1h 5m,Plank,1,0,0,,45,,,
            2026-09-01 18:00:00,Push,1h 5m,Exercicio Inventado Xyz,1,10,10,,,,,
            2026-09-03 18:00:00,Pernas,50m,Squat (Barbell),1,80,5,,,,,
        """.trimIndent()
        val parsed = env.app.parseCsv(csv)
        assertEquals(2, parsed.workouts.size)
        assertEquals(ExerciseId("barbell_bench_press"), parsed.names["Bench Press (Barbell)"])
        assertEquals(ExerciseId("barbell_back_squat"), parsed.names["Squat (Barbell)"])
        assertEquals(listOf("Exercicio Inventado Xyz"), parsed.unresolved)
        val r = env.app.importCsv(parsed)
        assertEquals(2, r.workouts)
        assertEquals(5, r.sets)
        assertEquals(1, r.skippedSets)
        val bench = env.app.exerciseLogs(ExerciseId("barbell_bench_press"))
        assertEquals(listOf(60.0, 62.5), bench.single().sets.map { it.loadKg })
        assertEquals(2, bench.single().sets[0].rir, "RPE 8 = 2 repetições sobrando")
        assertEquals(45, env.app.exerciseLogs(ExerciseId("plank")).single().sets.single().reps, "prancha: segundos")
        // De novo: nada duplica.
        assertEquals(2, env.app.importCsv(env.app.parseCsv(csv)).duplicates)
        assertEquals(2, env.app.loggedExercises().count { it.id.value in setOf("barbell_bench_press", "barbell_back_squat") })
    }

    @Test fun `csv em libras e com aspas e ponto e virgula`() {
        val env = TestEnv()
        val hevy = "\"title\",\"start_time\",\"end_time\",\"exercise_title\",\"set_index\",\"set_type\",\"weight_lbs\",\"reps\",\"rpe\"\n" +
            "\"Upper, heavy\",\"15 Sep 2026, 07:30\",\"15 Sep 2026, 08:30\",\"Lat Pulldown (Cable)\",0,\"warmup\",50,12,\n" +
            "\"Upper, heavy\",\"15 Sep 2026, 07:30\",\"15 Sep 2026, 08:30\",\"Lat Pulldown (Cable)\",1,\"normal\",100,10,\n"
        val p = env.app.parseCsv(hevy)
        assertTrue(p.pounds)
        val w = p.workouts.single()
        assertEquals("Upper, heavy", w.name)
        assertEquals(60, w.minutes)
        assertEquals(listOf(true, false), w.rows.map { it.warmup })
        assertEquals(45.36, w.rows[1].loadKg, 0.01)
        assertEquals(ExerciseId("lat_pulldown"), p.names["Lat Pulldown (Cable)"])
        val semi = "Data;Exercício;Carga (kg);Repetições\n2026-09-10;Supino reto com barra;62,5;8\n"
        val q = env.app.parseCsv(semi)
        assertEquals(62.5, q.workouts.single().rows.single().loadKg)
        assertEquals(ExerciseId("barbell_bench_press"), q.names["Supino reto com barra"])
    }

    @Test fun `exportar e importar csv devolve as mesmas series`() {
        val env = withOwnPlan()
        val s = env.app.todayView()!!.session!!
        val w = env.app.startWorkout(s, env.app.program()!!.sessionIds["a"], null)
        env.app.logSet(w.id, ExerciseId("barbell_bench_press"), 1, 60.0, 8, 2)
        env.app.logSet(w.id, ExerciseId("barbell_bench_press"), 2, 60.0, 7, 1)
        env.app.logSet(w.id, ExerciseId("barbell_back_squat"), 1, 80.0, 5, null)
        env.app.finishWorkout(w.id, Perceived.ADEQUATE)
        val csv = env.app.exportCsv()
        assertTrue(csv.startsWith("Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps"))
        val other = TestEnv()
        other.app.submitProfileOnly(TestEnv.answers(kb = other.kb))
        val r = other.app.importCsv(other.app.parseCsv(csv))
        assertEquals(1, r.workouts)
        assertEquals(3, r.sets)
        assertEquals(listOf(8, 7), other.app.exerciseLogs(ExerciseId("barbell_bench_press")).single().sets.map { it.reps })
        assertEquals(listOf(2, 1), other.app.exerciseLogs(ExerciseId("barbell_bench_press")).single().sets.map { it.rir })
    }

    @Test fun `copia de seguranca restaura tudo`() {
        val env = withOwnPlan()
        val s = env.app.todayView()!!.session!!
        val w = env.app.startWorkout(s, env.app.program()!!.sessionIds["a"], null)
        env.app.logSet(w.id, ExerciseId("barbell_bench_press"), 1, 60.0, 8, 2)
        env.app.finishWorkout(w.id, Perceived.ADEQUATE)
        env.app.addWater(500)
        env.app.setExerciseNote(ExerciseId("barbell_bench_press"), "banco no furo 3")
        val backup = env.app.exportJson()
        env.app.deleteEverything()
        assertFalse(env.app.hasProfile())
        assertFailsWith<IllegalArgumentException> { env.app.restoreBackup("{\"x\":1}") }
        assertTrue(env.app.restoreBackup(backup) > 10)
        val app = FitKing(env.kb, env.db, env.clock)
        assertTrue(app.hasProfile())
        assertEquals("Plano de teste", app.program()?.meta?.name)
        assertEquals(1, app.exerciseLogs(ExerciseId("barbell_bench_press")).size)
        assertEquals("banco no furo 3", app.exerciseNote(ExerciseId("barbell_bench_press")))
        assertEquals(500, app.water()!!.progress.consumedMl)
        // A cópia de agora é igual à anterior (fora o horário).
        fun strip(s: String) = s.replace(Regex("\"exported_at\":\"[^\"]+\""), "")
        assertEquals(strip(backup), strip(app.exportJson()))
    }

    @Test fun `calendario e relatorio do mes`() {
        val env = withOwnPlan()
        val s = env.app.todayView()!!.session!!
        val w = env.app.startWorkout(s, env.app.program()!!.sessionIds["a"], null)
        env.app.logSet(w.id, ExerciseId("barbell_bench_press"), 1, 60.0, 8, 2)
        env.app.logSet(w.id, ExerciseId("barbell_bench_press"), 2, 60.0, 8, 2)
        env.at(TestEnv.MONDAY_9H.plusMinutes(50))
        env.app.finishWorkout(w.id, Perceived.ADEQUATE)
        val cal = env.app.calendar(4)
        assertEquals(22, cal.size, "3 semanas inteiras + segunda")
        assertEquals(2, cal.last().sets)
        val rep = env.app.monthReport(YearMonth.from(TestEnv.MONDAY_9H))
        assertEquals(1, rep.workouts)
        assertEquals(2, rep.sets)
        assertEquals(960.0, rep.volumeKg)
        assertEquals(50, rep.minutes)
        assertEquals(2, rep.muscleSets.first().second, rep.muscleSets.toString())
    }

    @Test fun `cronometro de intervalos`() {
        val tabata = IntervalTimer.Config.default(IntervalTimer.Kind.TABATA)
        val phases = IntervalTimer.phases(tabata)
        assertEquals(1 + 8 + 7, phases.size)
        assertEquals(10 + 8 * 20 + 7 * 10, IntervalTimer.totalSeconds(tabata))
        assertEquals("Prepare-se", IntervalTimer.stateAt(phases, 0).phase?.label)
        val s = IntervalTimer.stateAt(phases, 10_500)
        assertEquals("Trabalho", s.phase?.label)
        assertEquals(20, s.leftSeconds)
        assertEquals(1, s.phase?.round)
        assertEquals("Descanso", IntervalTimer.stateAt(phases, 30_000).phase?.label)
        assertTrue(IntervalTimer.stateAt(phases, 240_000).finished)
        val emom = IntervalTimer.phases(IntervalTimer.Config.default(IntervalTimer.Kind.EMOM).copy(prepSeconds = 0))
        assertEquals(10, emom.size)
        assertTrue(emom.all { it.seconds == 60 && it.work })
    }

    @Test fun `trocar exercicio no plano proprio mantem a prescricao`() {
        val env = withOwnPlan()
        env.app.swap(ExerciseId("barbell_bench_press"), ExerciseId("dumbbell_bench_press"), "a")
        val pe = env.app.program()!!.program.sessions.first().exercises.first()
        assertEquals("dumbbell_bench_press", pe.exercise.id.value)
        assertEquals(4, pe.sets)
        assertEquals(6..8, pe.prescription.reps)
        assertEquals(150, pe.restSeconds)
        assertEquals(LocalDateTime.of(2026, 9, 28, 9, 0), env.clock.now)
    }
}

package com.fitkingia.appcore

import com.fitkingia.core.model.*
import com.fitkingia.core.program.ProgramResult
import com.fitkingia.knowledge.KnowledgeDbBuilder
import com.fitkingia.knowledge.sql.JdbcSqlDatabase
import java.time.DayOfWeek.*
import kotlin.test.*
import org.junit.jupiter.api.Test

/** Treino próprio, recebido e modo personal: o app segue o plano da pessoa e só analisa. */
class PlansTest {
    private fun ex(env: TestEnv, name: String) = assertNotNull(PlanText.match(name, env.kb), "sem exercício para \"$name\"").exercise.id

    /** Pessoa que só preencheu o perfil e montou o próprio treino (seg/qua/sex). */
    private fun ownPlanEnv(): Pair<TestEnv, PlanDraft> {
        val env = TestEnv()
        env.app.submitProfileOnly(TestEnv.answers(kb = env.kb))
        val draft = PlanDraft("Meu ABC")
        draft.days += PlanDay("a", "Treino A — peito", MONDAY, mutableListOf(
            PlanItem(ex(env, "supino reto com barra"), 4, 6, 8, rir = 1, restSeconds = 150),
            PlanItem(ex(env, "crucifixo com halteres"), 3, 10, 12, superset = "A"),
            PlanItem(ex(env, "triceps na polia"), 3, 10, 12, superset = "A"),
        ))
        draft.days += PlanDay("b", "Treino B — costas", WEDNESDAY, mutableListOf(PlanItem(ex(env, "puxada alta"), 4, 8, 10)))
        draft.days += PlanDay("c", "Treino C — pernas", FRIDAY, mutableListOf(PlanItem(ex(env, "agachamento livre com barra"), 5, 5, 5, restSeconds = 180)))
        return env to draft
    }

    @Test fun `plano proprio vira o treino do app sem o motor mexer`() {
        val (env, draft) = ownPlanEnv()
        assertNull(env.app.program(), "perfil sozinho não gera plano")
        val id = env.app.savePlan(draft)
        val stored = assertNotNull(env.app.program())
        assertEquals(id, stored.id)
        assertEquals(PlanSource.CUSTOM, stored.meta.source)
        assertEquals("Meu ABC", stored.meta.name)
        val a = stored.program.sessions.first { it.key == "a" }
        assertEquals(MONDAY, a.day)
        assertEquals(listOf(4, 3, 3), a.exercises.map { it.sets })
        assertEquals(6..8, a.exercises[0].prescription.reps)
        assertEquals(1, a.exercises[0].prescription.rir)
        assertEquals(150, a.exercises[0].restSeconds)
        assertEquals(listOf(null, "A", "A"), a.exercises.map { it.superset })
        // Hoje (segunda) é o treino A, como a pessoa montou.
        assertEquals("Treino A — peito", env.app.todayView()?.session?.name)
        // O motor não troca o plano da pessoa (ex.: dor registrada).
        assertNull(env.app.regenerate())
        assertEquals(id, env.app.program()?.id)
        // A análise aparece, sem mudar nada: só costas e peito têm volume; avisos de músculos sem exercício.
        assertTrue(stored.program.warnings.any { "Sem exercício direto" in it.text }, stored.program.warnings.joinToString { it.text })
    }

    @Test fun `editar o plano mantem os treinos feitos ligados ao dia`() {
        val (env, draft) = ownPlanEnv()
        env.app.savePlan(draft)
        val today = assertNotNull(env.app.todayView()?.session)
        val w = env.app.startWorkout(today, env.app.program()!!.sessionIds["a"], null)
        env.app.logSet(w.id, today.exercises.first().exercise.id, 1, 60.0, 8, 2)
        env.app.finishWorkout(w.id, Perceived.ADEQUATE)
        val edit = assertNotNull(env.app.planDraft())
        edit.days.first { it.key == "a" }.items.removeAt(1)
        edit.days += PlanDay(edit.newDayKey(), "Treino D — ombros", SATURDAY, mutableListOf(PlanItem(ex(env, "elevacao lateral com halteres"))))
        val id = env.app.savePlan(edit)
        assertEquals(draft.programId, id, "editar regrava o mesmo plano")
        val week = assertNotNull(env.app.week())
        assertEquals(DayStatus.DONE, week.days.first { it.date.dayOfWeek == MONDAY }.status)
        assertEquals(4, env.app.program()!!.program.sessions.size)
        assertEquals(1, env.app.plans().size)
    }

    @Test fun `varios planos trocar o ativo e apagar`() {
        val (env, draft) = ownPlanEnv()
        val first = env.app.savePlan(draft)
        val engine = assertNotNull(env.app.engineDraft(), "o motor ainda monta um rascunho editável")
        engine.name = "Do app (editado)"
        val second = env.app.savePlan(engine)
        assertEquals(second, env.app.program()?.id)
        assertEquals(2, env.app.plans().size)
        env.app.activatePlan(first)
        assertEquals("Meu ABC", env.app.program()?.meta?.name)
        env.app.deletePlan(first)
        assertEquals(second, env.app.program()?.id, "apagar o ativo ativa o que sobrou")
    }

    @Test fun `exercicio personalizado entra no app depois de recarregar`() {
        val (env, draft) = ownPlanEnv()
        val id = env.app.newCustomExerciseId("Remada no aparelho da academia")
        env.app.saveCustomExercise(CustomExerciseDef(id, "Remada no aparelho da academia", "horizontal_pull", "COMPOUND", "MACHINE", listOf("lats", "mid_back"), listOf("biceps")))
        assertTrue(env.app.reloadNeeded)
        val fresh = FitKing(env.app.baseKnowledge, env.app.database, env.clock)
        val custom = assertNotNull(fresh.kb.exerciseOrNull(ExerciseId(id)))
        assertEquals(setOf(MuscleId("lats"), MuscleId("mid_back")), custom.primaryMuscles)
        draft.days[1].items += PlanItem(custom.id, 3, 10, 12)
        fresh.savePlan(draft)
        assertTrue(fresh.program()!!.program.sessions.first { it.key == "b" }.exercises.any { it.exercise.id == custom.id })
        // Instância antiga (sem recarregar) não quebra: ignora o exercício que não conhece.
        assertNotNull(env.app.program())
    }

    @Test fun `codigo do plano vai e volta com exercicio personalizado`() {
        val (coach, draft) = ownPlanEnv()
        val cid = coach.app.newCustomExerciseId("Glúteo no cabo da academia")
        coach.app.saveCustomExercise(CustomExerciseDef(cid, "Glúteo no cabo da academia", "hip_extension", "ISOLATION", "CABLE", listOf("glutes")))
        val coachApp = FitKing(coach.app.baseKnowledge, coach.app.database, coach.clock)
        draft.author = "Personal Bia"
        draft.days[2].items += PlanItem(ExerciseId(cid), 3, 12, 15, note = "pausa de 1 s em cima")
        val message = coachApp.planShareMessage(draft)
        assertTrue(message.contains("FK1P:"), message)
        assertTrue(message.lines().first().contains("Meu ABC"))

        // Aluna: recebe colando a mensagem inteira (com texto em volta e quebras de linha do WhatsApp).
        val student = TestEnv()
        student.app.submitProfileOnly(TestEnv.answers(kb = student.kb))
        val item = assertIs<SharedItem.Plan>(student.app.readShared("Oi! segue o treino:\n" + message.chunked(70).joinToString("\n")))
        assertEquals("Personal Bia", item.draft.author)
        assertEquals(1, item.customExercises.size)
        assertNull(student.app.receivePlan(item), "exercício personalizado novo pede recarregar")
        val reloaded = FitKing(student.app.baseKnowledge, student.app.database, student.clock)
        val id = assertNotNull(reloaded.receivePlan(assertIs(reloaded.readShared(message))))
        val stored = assertNotNull(reloaded.program())
        assertEquals(id, stored.id)
        assertEquals(PlanSource.IMPORTED, stored.meta.source)
        assertEquals("Personal Bia", stored.meta.author)
        val c = stored.program.sessions.first { it.key == "c" }.exercises.last()
        assertEquals(cid, c.exercise.id.value)
        assertEquals("pausa de 1 s em cima", c.note)
        assertEquals(12..15, c.prescription.reps)
    }

    @Test fun `codigo alterado ou ausente explica o problema`() {
        val env = TestEnv()
        assertFailsWith<IllegalArgumentException> { env.app.readShared("treino de perna amanhã") }
        val e = assertFailsWith<IllegalArgumentException> { env.app.readShared("FK1P:abcdef") }
        assertTrue("incompleto" in e.message!!, e.message)
    }

    @Test fun `relatorio do aluno chega ao personal`() {
        val (env, draft) = ownPlanEnv()
        env.app.savePlan(draft)
        val s = env.app.todayView()!!.session!!
        val w = env.app.startWorkout(s, env.app.program()!!.sessionIds["a"], null)
        env.app.logSet(w.id, s.exercises[0].exercise.id, 1, 40.0, 10, 3, warmup = true)
        env.app.logSet(w.id, s.exercises[0].exercise.id, 2, 60.0, 8, 1)
        env.app.finishWorkout(w.id, Perceived.HARD)
        val today = env.clock.now.toLocalDate()
        val report = env.app.studentReport(today.minusDays(6), today, "Ana", "joelho ok")
        assertEquals(1, report.done)
        assertEquals(1, report.workouts.single().sets.size, "aquecimento não vai no relatório")
        val msg = env.app.studentReportMessage(report)

        val coach = TestEnv()
        coach.app.submitProfileOnly(TestEnv.answers(kb = coach.kb))
        val r = assertIs<SharedItem.Report>(coach.app.readShared(msg)).report
        assertEquals("Ana", r.student)
        assertEquals(60.0, r.workouts.single().sets.single().loadKg)
        val sid = coach.app.receiveReport(r)
        assertEquals("Ana", coach.app.student(sid)?.name)
        assertEquals(sid, coach.app.receiveReport(r), "o mesmo aluno, pelo nome")
        assertEquals(2, coach.app.studentReports(sid).size)
        // Plano do aluno guardado no modo personal e mandado de volta.
        val pid = coach.app.saveStudentPlan(sid, draft)
        val text = coach.app.studentPlanMessage(pid, sid, "Bia")
        assertNotNull(coach.app.studentPlans(sid).single().sentAt)
        assertEquals("Bia", assertIs<SharedItem.Plan>(coach.app.readShared(text)).draft.author)
    }

    @Test fun `treino colado do whatsapp vira plano`() {
        val env = TestEnv()
        val text = """
            TREINO A - Peito e tríceps
            1) Supino reto com barra 4x8-10
            2) Supino inclinado com halteres 3x12 descanso 60s
            - Crucifixo na polia + tríceps na polia 3x12-15
            Prancha 3x40s

            Treino B (quarta): costas
            Puxada alta 4 séries de 10
            Remada curvada com barra 3x8 rir 2
            Exercício que não existe aqui 3x10
        """.trimIndent()
        val p = env.app.parsePlanText(text, "Ficha da academia")
        assertEquals(2, p.draft.days.size, p.draft.days.joinToString { it.name })
        val a = p.draft.days[0]
        assertTrue(a.name.startsWith("TREINO A"))
        assertEquals(5, a.items.size, a.items.joinToString { it.exerciseId.value })
        assertEquals(4, a.items[0].sets); assertEquals(8, a.items[0].repsMin); assertEquals(10, a.items[0].repsMax)
        assertEquals(60, a.items[1].restSeconds)
        assertEquals("A", a.items[2].superset); assertEquals("A", a.items[3].superset)
        assertEquals(40, a.items[4].holdMin, "prancha em segundos")
        val b = p.draft.days[1]
        assertEquals(WEDNESDAY, b.day)
        assertEquals(10, b.items[0].repsMin)
        assertEquals(2, b.items[1].rir)
        assertEquals(1, p.unresolved.size)
        assertEquals(1, p.unresolved.single().dayIndex)
    }

    /** Esquema da 0.3.0 (v3): o atual sem as colunas da v4 (nome do exercício no plano e observações do dia). */
    private fun schemaV3(schema: String): String {
        val v3 = schema
            .replace(Regex(""",\s*--[^\n]*\(v4\)\n\s*notes\s+TEXT"""), "")
            .replace(Regex(""",\s*--[^\n]*Versão 4[^\n]*\n\s*label\s+TEXT"""), "")
        assertFalse("Versão 4" in v3 || "(v4)" in v3, "o teste precisa de um esquema v3 de verdade")
        return v3
    }

    @Test fun `banco da versao 2 migra para a 3 sem perder o plano`() {
        val schema = KnowledgeDbBuilder.schema("user.sql")
        // Esquema v2: sem as colunas e tabelas da v3 (nem da v4).
        val v3 = schemaV3(schema)
        var v2 = v3.substring(0, v3.indexOf("-- ---------------------------------------------------------------------------------------------\n-- Versão 3"))
            .replace(Regex(""",\s*--[^\n]*\n\s*source[^\n]*\n\s*name\s+TEXT,\n\s*author\s+TEXT,\n\s*notes\s+TEXT"""), "")
            .replace(Regex(""",\s*--[^\n]*\n\s*superset\s+TEXT"""), "")
        v2 += v3.substring(v3.indexOf("CREATE INDEX idx_workout_sets_exercise"))
        assertFalse("custom_exercises" in v2 || "superset" in v2 || "author" in v2, "o teste precisa de um esquema v2 de verdade")
        // Dados de quem usava a 0.2.0: perfil, programa do motor e um treino com séries.
        val old = TestEnv()
        assertIs<ProgramResult.Generated>(old.app.submit(TestEnv.answers(kb = old.kb)).result)
        val session = old.app.program()!!.program.sessions.first()
        val w = old.app.startWorkout(session, null, null)
        old.app.logSet(w.id, session.exercises.first().exercise.id, 1, 60.0, 8, 2)
        old.app.finishWorkout(w.id, null)
        val db = JdbcSqlDatabase.inMemory()
        db.runScript(v2)
        // Mesma cópia que a 0.2.0 exportava; no banco v2 entram só as colunas que ele tem.
        assertTrue(UserRepository(db, old.kb).restoreJson(old.app.exportJson()) > 10)
        db.execute("PRAGMA user_version = 2")
        UserDb.migrate(db, schema)
        assertEquals(UserDb.VERSION, db.single("PRAGMA user_version") { it.int("user_version") })
        UserDb.migrate(db, schema) // idempotente
        val env = TestEnv()
        val app = FitKing(env.kb, db, env.clock)
        assertTrue(app.hasProfile())
        assertEquals(PlanSource.ENGINE, app.program()?.meta?.source)
        assertEquals(old.app.program()!!.program.sessions.map { s -> s.key to s.exercises.map { it.exercise.id } },
            app.program()!!.program.sessions.map { s -> s.key to s.exercises.map { it.exercise.id } })
        assertTrue(app.program()!!.program.sessions.flatMap { it.exercises }.all { it.superset == null })
        assertEquals(1, app.exerciseLogs(session.exercises.first().exercise.id).size)
        assertEquals(1, app.plans().size)
        // Depois de migrar, as funções da 0.3.0 funcionam no mesmo banco.
        app.savePlan(PlanTemplates.draft(PlanTemplates.byId("ppl")!!, app.kb))
        assertEquals(2, app.plans().size)
        assertEquals(PlanSource.CUSTOM, app.program()?.meta?.source)
        app.setExerciseNote(app.program()!!.program.sessions.first().exercises.first().exercise.id, "banco no furo 4")
        assertEquals("banco no furo 4", app.exerciseNote(app.program()!!.program.sessions.first().exercises.first().exercise.id))
        assertEquals(1, app.addStudent("Carlos").let { app.students().size })
    }

    @Test fun `banco da versao 3 migra para a 4 sem perder plano treino nem exercicio proprio`() {
        val schema = KnowledgeDbBuilder.schema("user.sql")
        // Dados de quem usava a 0.3.0: perfil, plano próprio com supersérie, exercício personalizado, anotação e um treino.
        val old = TestEnv()
        old.app.submitProfileOnly(TestEnv.answers(kb = old.kb))
        old.app.saveCustomExercise(CustomExerciseDef("custom_remada_x", "Remada no aparelho X", "horizontal_pull", "COMPOUND", "MACHINE", listOf("lats")))
        val withCustom = FitKing(old.kb, old.db, old.clock)
        val draft = PlanTemplates.draft(PlanTemplates.byId("upper_lower")!!, withCustom.kb)
        draft.days[0].items[0].superset = "A"; draft.days[0].items[1].superset = "A"
        draft.days[0].items += PlanItem(com.fitkingia.core.model.ExerciseId("custom_remada_x"), 3, 10, 12)
        withCustom.savePlan(draft)
        val session = withCustom.program()!!.program.sessions.first()
        val w = withCustom.startWorkout(session, null, null)
        withCustom.logSet(w.id, session.exercises.first().exercise.id, 1, 40.0, 10, 2)
        withCustom.finishWorkout(w.id, null)
        withCustom.setExerciseNote(session.exercises.first().exercise.id, "banco no furo 3")
        val db = JdbcSqlDatabase.inMemory()
        db.runScript(schemaV3(schema))
        assertTrue(UserRepository(db, withCustom.kb).restoreJson(withCustom.exportJson()) > 10)
        db.execute("PRAGMA user_version = 3")
        UserDb.migrate(db, schema)
        assertEquals(4, db.single("PRAGMA user_version") { it.int("user_version") })
        UserDb.migrate(db, schema) // idempotente
        val app = FitKing(TestEnv().kb, db, old.clock)
        assertTrue(app.hasProfile())
        val before = withCustom.program()!!.program.sessions
        val after = app.program()!!.program.sessions
        assertEquals(before.map { s -> s.key to s.exercises.map { it.exercise.id to it.superset } }, after.map { s -> s.key to s.exercises.map { it.exercise.id to it.superset } })
        assertEquals(before.flatMap { s -> s.exercises.map { it.exercise.name } }, after.flatMap { s -> s.exercises.map { it.exercise.name } }, "sem nome do plano: nome do banco")
        assertTrue(after.all { it.notes == null })
        assertEquals(1, app.exerciseLogs(session.exercises.first().exercise.id).size)
        assertEquals("banco no furo 3", app.exerciseNote(session.exercises.first().exercise.id))
        assertEquals("Remada no aparelho X", app.kb.exercise(com.fitkingia.core.model.ExerciseId("custom_remada_x")).name)
        // A 0.4.0 no mesmo banco: o treino colado guarda o nome do texto e o cardio do dia.
        val pasted = app.parsePlanText("Segunda: Pernas\nLeg Press 45º: 4 séries x 10 a 12 repetições\nCardio 20 minutos esteira", "Colado")
        app.savePlan(pasted.draft)
        val again = FitKing(app.kb, db, old.clock).program()!!.program.sessions.single()
        assertEquals("Leg Press 45º", again.exercises.single().exercise.name)
        assertEquals("leg_press", again.exercises.single().exercise.id.value)
        assertEquals("Cardio 20 minutos esteira", again.notes)
        assertEquals("Leg Press 45º", app.planDraft()!!.days.single().items.single().label)
    }
}

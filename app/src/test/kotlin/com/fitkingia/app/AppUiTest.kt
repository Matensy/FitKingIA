package com.fitkingia.app

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.fitkingia.app.data.Graph
import com.fitkingia.app.screens.*
import com.fitkingia.app.ui.Motion
import com.fitkingia.appcore.AppClock
import com.fitkingia.appcore.FitKing
import com.fitkingia.appcore.UserDb
import com.fitkingia.knowledge.BundledKnowledge
import com.fitkingia.knowledge.KnowledgeDbBuilder
import com.fitkingia.knowledge.sql.JdbcSqlDatabase
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import java.time.LocalDateTime

/**
 * Roda a Activity real (Robolectric) com o mesmo app do celular sobre SQLite em memória e
 * percorre o fluxo só com toques: começo sem questionário → treino colado → treino → registros →
 * perfil (opcional) → telas de Mais.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class AppUiTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private var now = LocalDateTime.of(2026, 9, 28, 9, 0) // segunda-feira

    @Before fun setUp() {
        Motion.enabled = false // sem animações: estados finais imediatos e determinísticos
        MainActivity.synchronous = true
        Graph.fit = null
        Graph.override = {
            val db = JdbcSqlDatabase.inMemory().also { UserDb.migrate(it, KnowledgeDbBuilder.schema("user.sql")) }
            FitKing(BundledKnowledge.load(), db, AppClock { now })
        }
        controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        activity = controller.get()
        idle()
    }

    @After fun tearDown() {
        controller.pause().stop().destroy()
        Graph.fit = null
        Graph.override = null
    }

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun texts(v: View = activity.window.decorView): List<TextView> = when (v) {
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        is TextView -> listOf(v)
        else -> emptyList()
    }

    private fun screenText() = texts().joinToString("\n") { it.text.toString() }

    /** Toca no primeiro elemento clicável cujo texto contém [label] (ou num ancestral clicável). */
    private fun tap(label: String) {
        val matches = texts().filter { it.text.toString().contains(label) }
        if (matches.isEmpty()) fail("'$label' não está na tela:\n${screenText()}")
        val target = matches.asSequence().mapNotNull { t ->
            var v: View? = t
            while (v != null && !v.isClickable) v = v.parent as? View
            v
        }.firstOrNull()
        assertNotNull("'$label' não é clicável", target)
        target!!.performClick()
        idle()
    }

    /** Toca no [nth]-ésimo chip com texto exatamente igual a [label]. */
    private fun tapExact(label: String, nth: Int) {
        val all = texts().filter { it.text.toString() == label && it.isClickable }
        assertTrue("chip '$label' nº $nth não encontrado", all.size > nth)
        all[nth].performClick()
        idle()
    }

    /** Toca no item clicável do diálogo aberto (sheet) cujo texto contém [label]. */
    private fun tapInDialog(label: String) {
        val root = org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView
        val t = texts(root).firstOrNull { it.text.toString().contains(label) }
        if (t == null) fail("'$label' não está no diálogo:\n" + texts(root).joinToString("\n") { it.text })
        var v: View? = t
        while (v != null && !v.isClickable) v = v.parent as? View
        assertNotNull("'$label' não é clicável", v)
        v!!.performClick()
        idle()
    }

    private fun assertShows(s: String) = assertTrue("esperava '$s' na tela:\n${screenText()}", screenText().contains(s, ignoreCase = true))

    private fun type(hint: String, value: String) {
        val e = texts().filterIsInstance<android.widget.EditText>().firstOrNull { it.hint?.toString()?.contains(hint) == true }
            ?: throw AssertionError("campo '$hint' não está na tela:\n${screenText()}")
        e.setText(value)
        idle()
    }

    /** O treino do usuário, como ele colou do WhatsApp (o mesmo arquivo dos testes do leitor). */
    private fun userPlan(): String = listOf("../appcore", "appcore").map { java.io.File(it, "src/test/resources/planos/treino-usuario.txt") }
        .first { it.exists() }.readText()

    /** Perfil pelo questionário de toque, aberto em Mais → Perfil e dados (é opcional). */
    private fun fillProfile() {
        activity.switchTab(Tab.MORE); idle()
        tap("Perfil e dados")
        assertShows("Perfil (opcional)")
        tap("Preencher perfil")
        assertTrue(activity.current is QuestionnaireScreen)
        tap("Li e concordo"); tap("Começar")
        tap("Masculino")                  // avança sozinho
        tap("+1"); tap("Próximo")         // idade
        tap("Próximo")                    // altura
        tap("+½"); tap("Próximo")         // peso
        tap("Hipertrofia"); tap("Próximo")
        tap("1–2 anos")
        tap("Academia completa")
        tap("Seg/Qua/Sex · 60 min"); tap("Próximo")
        tap("Moderadamente ativo")
        // Triagem: tocar "Não" em todas as perguntas.
        while (texts().any { it.text == "Não" && it.isClickable && !it.contentDescription.toString().contains("selecionado") }) {
            texts().first { it.text == "Não" && it.isClickable && !it.contentDescription.toString().contains("selecionado") }.performClick(); idle()
        }
        tap("Próximo")
        assertShows("Resumo")
        tap("Salvar perfil")
        assertTrue("perfil salvo", activity.fit.hasProfile())
        assertTrue("volta ao perfil: ${activity.current}", activity.current is ProfileScreen)
        assertShows("Editar perfil")
    }

    /**
     * Começo sem questionário e um programa seg/qua/sex salvo por código (como o de quem vem da versão
     * anterior, que o app continua seguindo); os toques do perfil ficam no teste do treino colado.
     */
    private fun startWithProgram() {
        assertTrue("tela inicial: ${activity.current}\n${screenText()}", activity.current is StartScreen)
        tap("Já tenho meu treino")
        assertTrue(activity.current is NewPlanScreen)
        val fit = activity.fit
        val a = fit.currentAnswers()
        a.consent = true
        com.fitkingia.appcore.Questionnaire.selectSex(a, com.fitkingia.core.model.Sex.MALE)
        a.age = 31; a.primaryGoal = com.fitkingia.core.model.Goal.HYPERTROPHY
        a.experience = com.fitkingia.core.model.ExperienceLevel.YEARS_1_TO_2
        com.fitkingia.appcore.Questionnaire.selectEnvironment(a, fit.kb, com.fitkingia.core.model.EnvironmentId("full_gym"))
        com.fitkingia.appcore.Questionnaire.applyPreset(a, com.fitkingia.appcore.Questionnaire.DAY_PRESETS[0].second)
        a.activity = com.fitkingia.core.model.ActivityLevel.MODERATE
        com.fitkingia.appcore.Questionnaire.safetyQuestions(fit.kb, a).forEach { a.safety[it.id] = false }
        assertTrue(fit.submit(a).result is com.fitkingia.core.program.ProgramResult.Generated)
        activity.setRoot(HomeScreen()); idle()
    }

    @Test fun `comeco sem questionario cola o treino exato e treina ate concluir`() {
        assertTrue(activity.current is StartScreen)
        assertFalse(screenText().contains("Quero que o app monte"))
        tap("Meu personal me mandou um treino")
        assertTrue("vai direto para colar: ${activity.current}", activity.current is PastePlanScreen)
        assertFalse("sem perfil", activity.fit.hasProfile())
        type("Cole aqui", userPlan())
        tap("Ler treino")
        // Revisão: os dias e os nomes exatamente como na ficha, cardio do dia e palpites marcados.
        assertShows("4 dia(s) · 28 exercício(s)")
        assertShows("Membros Inferiores (Quadríceps e Glúteos)")
        assertShows("Membros Superiores (Peito, Ombros e Tríceps)")
        assertShows("Leg Press 45º")
        assertShows("Cadeira Extensora")
        assertShows("📝 Cardio 20 minutos esteira")
        assertShows("palpite(s) para conferir")
        // Palpite errado: troca pelo catálogo (Costas, Glúteos…) e o nome da ficha continua.
        tap("Agachamento Búlgaro na máquina")
        assertTrue(activity.current is PasteItemScreen)
        assertShows("Na sua ficha")
        tap("Trocar exercício")
        assertTrue(activity.current is ExercisePickerScreen)
        assertShows("Foco em glúteos") // já abre no grupo do exercício
        assertShows("Bom para:")
        val guessed = activity.fit.kb.exercise(com.fitkingia.core.model.ExerciseId("bulgarian_split_squat"))
        val glutes = com.fitkingia.appcore.ExerciseCatalog.listing(activity.fit.kb, com.fitkingia.appcore.ExerciseCatalog.group("glutes")!!)
        val lunge = glutes.focused.first { it.id != guessed.id }
        val pick = texts().first { it.text.toString() == lunge.name }
        var v: View? = pick
        while (v != null && !v.isClickable) v = v.parent as? View
        v!!.performClick(); idle()
        assertTrue(activity.current is PastePlanScreen)
        assertShows("Agachamento Búlgaro na máquina")
        assertShows("= ${lunge.name}")

        tap("Salvar e usar este treino")
        assertTrue(activity.current is PlansScreen)
        assertShows("Em uso")
        val program = activity.fit.program()!!.program
        assertEquals(4, program.sessions.size)
        assertTrue(program.sessions.flatMap { it.exercises }.any { it.exercise.name == "Agachamento Búlgaro na máquina" && it.exercise.id == lunge.id })

        // Segunda: o treino de segunda da ficha, com as observações do dia como vieram.
        activity.switchTab(Tab.HOME); idle()
        assertShows("Treino de hoje")
        assertShows("Membros Inferiores (Quadríceps e Glúteos)")
        assertShows("Leg Press 45º")
        assertShows("Cardio 20 minutos esteira")

        // Ajustes por toque: a pílula mostra o ajuste e o detalhe fica em "Ajustes de hoje".
        tap("Pouco tempo")
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        texts(dialog.window!!.decorView).first { it.text == "30 min" }.performClick(); idle()
        assertShows("⚡ 30 min")
        assertFalse("o detalhe só aparece ao abrir", screenText().contains("Removido:"))
        tap("Ajustes de hoje")
        assertShows("Removido:")
        tap("⚡ 30 min")
        texts(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView).first { it.text == "Tempo normal" }.performClick(); idle()
        assertFalse(screenText().contains("⚡ 30 min"))
        assertShows("⚡ Pouco tempo")

        tap("Como estou")
        assertTrue(activity.current is ReadinessScreen)
        tap("Normal")
        tapExact("7", 0)   // energia
        tapExact("3", 1)   // dor muscular
        tapExact("3", 2)   // estresse
        tapExact("8", 3)   // motivação
        tap("Ajustar meu treino")
        assertTrue(activity.current is HomeScreen)
        assertNotNull(activity.fit.todayView()!!.readiness)
        assertFalse("a pílula mostra como a pessoa está", screenText().contains("Como estou"))

        // Treino: registrar todas as séries do primeiro exercício e concluir.
        tap("Começar treino")
        assertTrue(activity.current is WorkoutScreen)
        assertShows("Série 1 de")
        repeat(5) { if (screenText().contains("Registrar série")) tap("Registrar série") }
        assertShows("Descanso")
        tap("Pular")
        tap("Finalizar treino")
        tap("Adequado")
        tap("Concluir treino")
        assertTrue(activity.current is WorkoutSummaryScreen)
        assertShows("XP ganho")
        tap("Voltar ao início")
        assertShows("Treino concluído")

        // Perfil é opcional: preencher depois não troca o treino colado.
        fillProfile()
        assertTrue("o treino colado continua em uso", activity.fit.ownPlanActive())
        assertEquals(4, activity.fit.program()!!.program.sessions.size)
        activity.switchTab(Tab.HOME); idle()
        assertFalse("sem água nem sono no Hoje", screenText().contains("+500 ml") || screenText().contains("Sono"))
    }

    @Test fun `sem perfil as telas de Mais abrem e explicam o que falta`() {
        tap("Sou personal")
        assertTrue(activity.current is CoachScreen)
        assertFalse(activity.fit.hasProfile())
        for (tab in Tab.values()) {
            activity.switchTab(tab); idle()
            assertFalse(screenText().contains("Algo deu errado"))
        }
        val screens = listOf(SupplementsScreen(), EvidenceScreen(), ProfileScreen(), AboutScreen(), BodyLogScreen(), PhotosScreen(),
            PlansScreen(), NewPlanScreen(), NotificationsScreen(), DataScreen(), ExercisePickerScreen("Exercícios", null))
        for (s in screens) {
            activity.push(s); idle()
            assertFalse("${s.title}:\n${screenText()}", screenText().contains("Algo deu errado"))
            assertTrue("${s.title} em branco", texts().isNotEmpty())
            activity.pop(); idle()
        }
        activity.push(NewPlanScreen()); idle()
        assertFalse("o app não monta treino sozinho", screenText().contains("Gerado pelo app"))
    }

    @Test fun `catalogo por grupo muscular com figura e para que serve`() {
        tap("Já tenho meu treino")
        tap("Montar do zero")
        assertTrue(activity.current is PlanEditorScreen)
        tap("Treino A")
        assertTrue(activity.current is PlanDayScreen)
        tap("＋ Adicionar")
        assertTrue(activity.current is ExercisePickerScreen)
        assertShows("Grupos musculares")
        assertShows("COSTAS"); assertShows("PEITO"); assertShows("GLÚTEOS"); assertShows("ABDÔMEN")
        tap("COSTAS")
        assertShows("Foco em costas")
        assertShows("Bom para:")
        assertTrue("figuras na lista", allViews().count { it is com.fitkingia.app.figure.ExerciseFigureView } >= 3)
        val info = allViews().first { it.contentDescription?.toString()?.startsWith("Como fazer ") == true }
        val chosen = info.contentDescription.toString().removePrefix("Como fazer ")
        info.performClick(); idle()
        assertTrue(activity.current is ExerciseInfoScreen)
        assertShows("Bom para")
        assertShows("Passo a passo")
        tap("Escolher este exercício")
        assertTrue("marca e volta à lista: ${activity.current}", activity.current is ExercisePickerScreen)
        tap("Adicionar 1 exercício")
        assertTrue("volta ao dia: ${activity.current}", activity.current is PlanDayScreen)
        assertShows(chosen)
        // Voltar no grupo volta ao índice, não sai da tela.
        tap("＋ Adicionar"); tap("PEITO"); assertShows("Foco em peito")
        activity.onBackPressed(); idle()
        assertTrue(activity.current is ExercisePickerScreen)
        assertShows("Grupos musculares")
        // Busca vale em todos os grupos.
        type("Buscar", "remada")
        assertTrue(texts().any { it.text.toString().contains("Remada", ignoreCase = true) })
    }

    private fun allViews(v: View = activity.window.decorView): List<View> =
        if (v is ViewGroup) listOf(v) + (0 until v.childCount).flatMap { allViews(v.getChildAt(it)) } else listOf(v)

    @Test fun `todas as abas e telas de Mais abrem sem erro`() {
        startWithProgram()
        for (tab in Tab.values()) {
            activity.switchTab(tab); idle()
            assertFalse(screenText().contains("Algo deu errado"))
        }
        activity.switchTab(Tab.WEEK); idle()
        assertFalse(screenText().contains("Simular"))
        assertShows("Editar treino")
        tap("Editar treino"); assertTrue(activity.current is PlanEditorScreen); activity.pop(); idle()

        val screens = listOf(SupplementsScreen(), EvidenceScreen(), ProfileScreen(), AboutScreen(), BodyLogScreen(), PhotosScreen(),
            NotificationsScreen(), DataScreen(), ExercisePickerScreen("Exercícios", null), MoreScreen())
        for (s in screens) {
            activity.push(s); idle()
            assertFalse("${s.title}:\n${screenText()}", screenText().contains("Algo deu errado"))
            activity.pop(); idle()
        }

        // Sessão → exercício → por que → trocar.
        val session = activity.fit.program()!!.program.sessions.first()
        activity.push(SessionScreen(session, null, null)); idle()
        tap(session.exercises.first().exercise.name)
        assertTrue(activity.current is ExerciseScreen)
        tap("Por que isso?"); assertShows("Por que"); activity.pop(); idle()
        tap("Trocar exercício"); assertTrue(activity.current is SwapScreen)
        assertShows("Recomendados para trocar")
        tap("Mais parecido")
        assertFalse(activity.fit.program()!!.program.sessions.first().exercises.any { it.exercise.id == session.exercises.first().exercise.id })
    }

    @Test fun `treino perdido mostra opcoes A a D`() {
        startWithProgram()
        now = now.plusDays(2) // quarta, segunda ficou sem treino
        activity.switchTab(Tab.HOME); idle()
        assertShows("não realizado")
        tap("não realizado")
        assertTrue(activity.current is MissedScreen)
        assertShows("A) "); assertShows("D) ")
        tap("Escolher C")
        activity.switchTab(Tab.WEEK); idle()
        assertShows("Opção C")
    }

    @Test fun `na terca abre o treino de segunda pela Semana e faz hoje`() {
        startWithProgram()
        now = now.plusDays(1) // terça: a segunda ficou sem treino
        activity.switchTab(Tab.WEEK); idle()
        val monday = activity.fit.week()!!.days.first()
        val s = monday.session!!
        tap("Segunda 28/09")
        assertTrue(activity.current is DayScreen)
        assertShows(s.name)
        assertShows("Não realizado")
        s.exercises.forEach { assertShows(it.exercise.name) }
        assertShows("Opções de treino perdido")
        tap(s.exercises.first().exercise.name)
        assertTrue(activity.current is ExerciseScreen)
        activity.pop(); idle()

        // Terça é descanso (Seg/Qua/Sex): nenhum treino é deslocado, então não há aviso de deslocamento.
        assertNull(activity.fit.week()!!.days[1].session)
        assertFalse(screenText().contains(", de hoje,"))
        tap("Fazer este treino hoje")
        assertTrue(activity.current is HomeScreen)
        assertShows("Semana reorganizada")
        assertShows("Treino de hoje")
        val today = activity.fit.todayView()!!
        assertEquals(s.key, today.session!!.key)
        assertTrue("não fica mais pendente", today.pendingMissed.isEmpty())
        activity.switchTab(Tab.WEEK); idle()
        assertShows("Replanejado")
    }

    @Test fun `troca o treino de hoje pela Home`() {
        startWithProgram()
        val before = activity.fit.week()!!.days
        val mon = before[0].session!!
        val wed = before[2].session!!
        tap("Trocar treino")
        val dialog = texts(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView).joinToString("\n") { it.text }
        assertTrue(dialog, dialog.contains("${mon.name}, de hoje, vai para quarta"))
        tapInDialog("${wed.name} · quarta")
        assertTrue(activity.current is HomeScreen)
        assertShows("Semana reorganizada")
        val after = activity.fit.week()!!.days
        assertEquals(wed.key, after[0].session!!.key)
        assertEquals(mon.key, after[2].session!!.key)
        assertEquals(wed.key, activity.fit.todayView()!!.session!!.key)
        tap("Entendi")
        assertFalse(screenText().contains("Semana reorganizada"))
        // Só nesta semana: na próxima, a segunda volta ao treino do programa.
        now = now.plusDays(7)
        assertEquals(mon.key, activity.fit.week()!!.days[0].session!!.key)
    }

    @Test fun `troca permanente pela tela do dia`() {
        startWithProgram()
        activity.switchTab(Tab.WEEK); idle()
        val fri = activity.fit.week()!!.days[4].session!!
        tap("Sexta 02/10")
        assertTrue(activity.current is DayScreen)
        tap("Trocar com outro dia")
        tap("Todas as semanas")
        tap("Sábado 03/10")
        assertShows("Semana reorganizada")
        assertShows("próximas semanas")
        assertShows("Descanso")
        val program = activity.fit.program()!!.program
        assertEquals(fri.key, program.sessionOn(java.time.DayOfWeek.SATURDAY)?.key)
        assertNull(program.sessionOn(java.time.DayOfWeek.FRIDAY))
    }

    @Test fun `triagem com sinal de alerta mostra o encaminhamento`() {
        val fit = activity.fit
        val a = fit.currentAnswers()
        // Preenche por código o mesmo que os toques fariam, com dor no peito = sim.
        com.fitkingia.appcore.Questionnaire.selectSex(a, com.fitkingia.core.model.Sex.FEMALE)
        a.consent = true; a.primaryGoal = com.fitkingia.core.model.Goal.FAT_LOSS
        a.experience = com.fitkingia.core.model.ExperienceLevel.NONE
        com.fitkingia.appcore.Questionnaire.selectEnvironment(a, fit.kb, com.fitkingia.core.model.EnvironmentId("home"))
        com.fitkingia.appcore.Questionnaire.applyPreset(a, com.fitkingia.appcore.Questionnaire.DAY_PRESETS[0].second)
        a.activity = com.fitkingia.core.model.ActivityLevel.LIGHT
        com.fitkingia.appcore.Questionnaire.safetyQuestions(fit.kb, a).forEach { a.safety[it.id] = it.id == "chest_pain" }
        val r = fit.submitProfileOnly(a)
        activity.setRoot(HomeScreen()); idle()
        activity.push(ScreeningNoticeScreen(r)); idle()
        assertShows("Procure avaliação profissional")
        tap("Entendi")
        assertTrue(activity.current is HomeScreen)
        assertShows("Colar meu treino")
    }
}

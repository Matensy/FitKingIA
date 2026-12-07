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
        assertShows("Grupos musculares")
        tap("GLÚTEOS")
        assertShows("Foco em glúteos")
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

        // Segunda: o treino de segunda da ficha, com o cardio do dia e atalho para registrar.
        activity.switchTab(Tab.HOME); idle()
        assertShows("Treino de hoje")
        assertShows("Membros Inferiores (Quadríceps e Glúteos)")
        assertShows("Leg Press 45º")
        assertShows("📝 Cardio 20 minutos esteira")
        tap("Registrar cardio")
        assertTrue(activity.current is CardioScreen)
        assertShows("Intensidade") // atividade e minutos já vieram do texto
        tap("Moderada")
        assertEquals(20.0, activity.fit.cardio().single().minutes, 0.01)
        activity.pop(); idle()

        // Ajustes por toque.
        tap("Pouco tempo")
        val dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog()
        texts(dialog.window!!.decorView).first { it.text == "30 min" }.performClick(); idle()
        assertShows("limite de 30 min")
        tap("Pouco tempo")
        texts(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView).first { it.text == "Tempo normal" }.performClick(); idle()
        assertFalse(screenText().contains("limite de 30 min"))

        tap("Como estou")
        assertTrue(activity.current is ReadinessScreen)
        tap("Normal")
        tapExact("7", 0)   // energia
        tapExact("3", 1)   // dor muscular
        tapExact("3", 2)   // estresse
        tapExact("8", 3)   // motivação
        tap("Ajustar meu treino")
        assertTrue(activity.current is HomeScreen)
        assertShows("Índice de recuperação")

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
        assertShows("Treino de hoje concluído")

        // Água precisa do perfil (opcional): sem ele, a tela explica e leva ao questionário.
        assertFalse(screenText().contains("+500 ml"))
        activity.push(WaterScreen()); idle()
        assertShows("Precisa do seu perfil")
        activity.pop(); idle()
        fillProfile()
        assertTrue("o treino colado continua em uso", activity.fit.ownPlanActive())
        assertEquals(4, activity.fit.program()!!.program.sessions.size)
        activity.switchTab(Tab.HOME); idle()
        tap("+500 ml")
        assertShows("500 /")
        tap("7 h"); tap("Boa")
        assertShows("Sono: 7 h")
    }

    @Test fun `sem perfil as telas de Mais abrem e explicam o que falta`() {
        tap("Sou personal")
        assertTrue(activity.current is CoachScreen)
        assertFalse(activity.fit.hasProfile())
        for (tab in Tab.values()) {
            activity.switchTab(tab); idle()
            assertFalse(screenText().contains("Algo deu errado"))
        }
        val screens = listOf(NutritionScreen(), WaterScreen(), SleepScreen(), CardioScreen(), MobilityScreen(), SupplementsScreen(),
            EvidenceScreen(), ToolsScreen(), ProfileScreen(), AboutScreen(), BodyLogScreen(), PhotosScreen(), PlansScreen(), NewPlanScreen())
        for (s in screens) {
            activity.push(s); idle()
            assertFalse("${s.title}:\n${screenText()}", screenText().contains("Algo deu errado"))
            assertTrue("${s.title} em branco", texts().isNotEmpty())
            activity.pop(); idle()
        }
        activity.push(NutritionScreen()); idle()
        assertShows("Precisa do seu perfil")
        activity.push(NewPlanScreen()); idle()
        assertFalse("o app não monta treino sozinho", screenText().contains("Gerado pelo app"))
    }

    @Test fun `catalogo por grupo muscular com figura e para que serve`() {
        tap("Já tenho meu treino")
        tap("Montar do zero")
        assertTrue(activity.current is PlanEditorScreen)
        tap("＋ Exercício")
        assertTrue(activity.current is ExercisePickerScreen)
        assertShows("Grupos musculares")
        assertShows("COSTAS"); assertShows("PEITO"); assertShows("GLÚTEOS"); assertShows("ABDÔMEN")
        tap("COSTAS")
        assertShows("Foco em costas")
        assertShows("Bom para:")
        assertTrue("figuras na lista", allViews().count { it is com.fitkingia.app.figure.ExerciseFigureView } >= 3)
        tap("Como fazer")
        assertTrue(activity.current is ExerciseInfoScreen)
        assertShows("Para que serve")
        assertShows("Passo a passo")
        tap("Escolher este exercício")
        assertTrue("volta ao editor: ${activity.current}", activity.current is PlanEditorScreen)
        assertEquals(1, texts().count { it.text.toString().startsWith("1. ") })
        // Voltar no grupo volta ao índice, não sai da tela.
        tap("＋ Exercício"); tap("PEITO"); assertShows("Foco em peito")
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

        val screens = listOf(NutritionScreen(), WaterScreen(), SleepScreen(), CardioScreen(), MobilityScreen(), SupplementsScreen(),
            EvidenceScreen(), ToolsScreen(), ProfileScreen(), AboutScreen(), BodyLogScreen(), PhotosScreen(), ExercisePickerScreen("Exercícios", null))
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
        tap("pts")
        assertFalse(activity.fit.program()!!.program.sessions.first().exercises.any { it.exercise.id == session.exercises.first().exercise.id })

        // Ferramentas por toque.
        activity.push(NutritionScreen()); idle()
        tap("Arroz"); tap("1½")
        assertShows("Hoje")
    }

    @Test fun `treino perdido mostra opcoes A a D`() {
        startWithProgram()
        now = now.plusDays(2) // quarta, segunda ficou sem treino
        activity.switchTab(Tab.HOME); idle()
        assertShows("não realizado")
        tap("Ver opções")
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
        tap("Trocar o treino de hoje")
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
        assertShows("Sem treino em uso")
    }
}

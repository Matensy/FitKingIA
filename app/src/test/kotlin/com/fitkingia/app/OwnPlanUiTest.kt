package com.fitkingia.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.TextView
import com.fitkingia.app.data.Graph
import com.fitkingia.app.screens.*
import com.fitkingia.app.ui.Motion
import com.fitkingia.appcore.AppClock
import com.fitkingia.appcore.FitKing
import com.fitkingia.appcore.PlanTemplates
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
import org.robolectric.shadows.ShadowDialog
import org.robolectric.shadows.ShadowToast
import java.io.File
import java.time.LocalDateTime

/**
 * Fluxos da versão 0.3 só com toques: começo rápido, plano próprio (modelo, texto colado, código do
 * personal), modo personal, ajustes só de hoje, supersérie, importação de CSV e cronômetro de intervalos.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE)
class OwnPlanUiTest {
    private lateinit var controller: ActivityController<MainActivity>
    private lateinit var activity: MainActivity
    private var now = LocalDateTime.of(2026, 9, 28, 9, 0) // segunda-feira

    @Before fun setUp() {
        Motion.enabled = false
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

    private fun clickableOf(t: View): View? {
        var v: View? = t
        while (v != null && !v.isClickable) v = v.parent as? View
        return v
    }

    private fun tap(label: String) {
        val t = texts().filter { it !is EditText && it.text.toString().contains(label) }.firstOrNull { clickableOf(it) != null }
            ?: throw AssertionError("'$label' não está na tela (ou não é clicável):\n${screenText()}")
        clickableOf(t)!!.performClick()
        idle()
    }

    private fun tapInDialog(label: String) {
        val root = ShadowDialog.getLatestDialog().window!!.decorView
        val t = texts(root).firstOrNull { it.text.toString().contains(label) }
            ?: throw AssertionError("'$label' não está no diálogo:\n" + texts(root).joinToString("\n") { it.text })
        val v = clickableOf(t)
        assertNotNull("'$label' não é clicável", v)
        v!!.performClick()
        idle()
    }

    private fun type(hint: String, value: String) {
        val e = texts().filterIsInstance<EditText>().firstOrNull { it.hint?.toString()?.contains(hint) == true }
            ?: throw AssertionError("campo '$hint' não está na tela:\n${screenText()}")
        e.setText(value)
        idle()
    }

    private fun assertShows(s: String) = assertTrue("esperava '$s' na tela:\n${screenText()}", screenText().contains(s, ignoreCase = true))

    /** Texto mandado para o "Compartilhar" (o seletor envolve o ACTION_SEND). */
    private fun sharedText(): String {
        val chooser = shadowOf(activity).nextStartedActivity ?: throw AssertionError("nada foi compartilhado")
        @Suppress("DEPRECATION")
        val send = (chooser as Intent).getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: chooser
        return send.getStringExtra(Intent.EXTRA_TEXT) ?: throw AssertionError("compartilhamento sem texto")
    }

    /** Começo sem questionário: o caminho escolhido abre direto (o perfil é opcional, em Mais). */
    private fun quickStart(path: String) {
        assertTrue("tela inicial: ${activity.current}", activity.current is StartScreen)
        tap(path)
        assertFalse("sem questionário", activity.current is QuestionnaireScreen)
        assertTrue(activity.fit.started())
        assertFalse("perfil fica para depois", activity.fit.hasProfile())
        assertNull("o app não monta treino sozinho", activity.fit.program())
    }

    /** Perfil e plano Superior/Inferior salvos por código (para os testes que começam já treinando). */
    private fun withUpperLowerPlan() {
        val fit = activity.fit
        val a = fit.currentAnswers()
        com.fitkingia.appcore.Questionnaire.selectSex(a, com.fitkingia.core.model.Sex.MALE)
        a.consent = true; a.primaryGoal = com.fitkingia.core.model.Goal.HYPERTROPHY
        a.experience = com.fitkingia.core.model.ExperienceLevel.YEARS_1_TO_2
        com.fitkingia.appcore.Questionnaire.selectEnvironment(a, fit.kb, com.fitkingia.core.model.EnvironmentId("full_gym"))
        com.fitkingia.appcore.Questionnaire.applyPreset(a, com.fitkingia.appcore.Questionnaire.DAY_PRESETS[0].second)
        a.activity = com.fitkingia.core.model.ActivityLevel.MODERATE
        com.fitkingia.appcore.Questionnaire.safetyQuestions(fit.kb, a).forEach { a.safety[it.id] = false }
        fit.submitProfileOnly(a)
        fit.savePlan(PlanTemplates.draft(PlanTemplates.byId("upper_lower")!!, fit.kb))
        activity.setRoot(HomeScreen()); idle()
    }

    @Test fun `comeco rapido com treino proprio a partir de modelo pronto`() {
        quickStart("Já tenho meu treino")
        assertTrue("o caminho abre o novo plano", activity.current is NewPlanScreen)
        tap("Começar de um modelo")
        assertShows("Corpo inteiro A/B/C")
        tap("Superior/Inferior 4×")
        assertShows("Inferiores A")
        tap("Usar este modelo")
        assertTrue(activity.current is PlanEditorScreen)
        assertShows("Análise do plano")
        tap("Salvar e usar este plano")
        assertTrue(activity.current is PlansScreen)
        assertShows("Em uso")
        assertTrue(activity.fit.ownPlanActive())
        assertEquals(4, activity.fit.program()!!.program.sessions.size)
        activity.setRoot(HomeScreen()); idle()
        assertShows("Superior A")
        assertShows("Outro lugar")
        assertShows("Dor hoje")
    }

    @Test fun `ficha colada em texto pede o exercicio desconhecido e salva`() {
        withUpperLowerPlan()
        activity.setRoot(PastePlanScreen("TREINO A\nSupino reto 4x10\nAgachamento livre 3x8-12 descanso 2min\nExercício que não existe aqui 3x12")); idle()
        assertShows("Escolha estes exercícios")
        assertShows("Exercício que não existe aqui")
        tap("Escolher")
        assertTrue(activity.current is ExercisePickerScreen)
        type("Buscar", "rosca direta")
        val first = texts().first { it.text.toString().contains("Rosca", ignoreCase = true) && it !is EditText && clickableOf(it) != null && it.textSize > 0 && activity.fit.kb.exercises.any { e -> e.name == it.text.toString() } }
        clickableOf(first)!!.performClick(); idle()
        assertTrue(activity.current is PastePlanScreen)
        assertShows("→ ${first.text}")
        tap("Revisar no editor")
        assertTrue(activity.current is PlanEditorScreen)
        // O dia mostra o nome da ficha e, embaixo, o exercício do app escolhido.
        tap("TREINO A")
        assertTrue(activity.current is PlanDayScreen)
        assertShows(first.text.toString())
        activity.onBackPressed(); idle()
        tap("Salvar e usar este plano")
        val p = activity.fit.program()!!
        assertEquals(1, p.program.sessions.size)
        assertEquals(3, p.program.sessions[0].exercises.size)
        assertEquals(com.fitkingia.appcore.PlanSource.IMPORTED, p.meta.source)
    }

    @Test fun `editor reordena dias e exercicios e troca mantendo o nome da ficha`() {
        withUpperLowerPlan()
        val before = activity.fit.planDraft()!!
        val d0 = before.days[0]
        activity.push(PlanEditorScreen(activity.fit.planDraft()!!)); idle()
        assertShows("Segure e arraste")
        // Arrasta o primeiro dia pela alça ≡ até depois do segundo.
        drag(d0.name, 1)
        assertEquals(d0.name, texts().map { it.text.toString() }.filter { it == d0.name || it == before.days[1].name }.last())
        // No dia, o leitor de tela também move: "Mover … para cima".
        tap(d0.name)
        assertTrue(activity.current is PlanDayScreen)
        val second = activity.fit.kb.exercise(d0.items[1].exerciseId).name
        val item = generateSequence(allViews().first { it.contentDescription?.toString() == "Arrastar $second" }) { it.parent as? View }
            .first { it.parent is com.fitkingia.app.ui.DragList }
        val up = item.createAccessibilityNodeInfo().actionList.first { it.label?.toString() == "Mover $second para cima" }
        assertTrue(item.performAccessibilityAction(up.id, null)); idle()
        // Nome da ficha: o exercício do app troca, o nome continua.
        tap(second)
        assertTrue(activity.current is PlanItemScreen)
        type("Como está na sua ficha", "Supino do meu jeito")
        tap("Pronto")
        assertTrue(activity.current is PlanDayScreen)
        activity.onBackPressed(); idle()
        assertTrue(activity.current is PlanEditorScreen)
        tap("Salvar alterações")
        val after = activity.fit.planDraft()!!
        assertEquals(before.days[1].name, after.days[0].name)
        assertEquals(d0.name, after.days[1].name)
        assertEquals(d0.items[1].exerciseId, after.days[1].items[0].exerciseId)
        assertEquals(d0.items[0].exerciseId, after.days[1].items[1].exerciseId)
        assertEquals("Supino do meu jeito", after.days[1].items[0].label)
        assertTrue(activity.fit.program()!!.program.sessions.flatMap { it.exercises }.any { it.exercise.name == "Supino do meu jeito" })
    }

    /** Arrasta o item [name] pela alça ≡ (toque, movimento, soltar) até a posição [to] da lista. */
    private fun drag(name: String, to: Int) {
        val handle = allViews().first { it.contentDescription?.toString() == "Arrastar $name" }
        val item = generateSequence(handle) { it.parent as? View }.first { it.parent is com.fitkingia.app.ui.DragList }
        val list = item.parent as com.fitkingia.app.ui.DragList
        val target = list.getChildAt(to)
        val dy = (target.top + target.height / 2f) - (item.top + item.height / 2f) + if (to > list.indexOfChild(item)) 2f else -2f
        val loc = IntArray(2)
        (generateSequence(list as View) { it.parent as? View }.first { it is android.widget.ScrollView }).getLocationOnScreen(loc)
        val y0 = loc[1] + 200f
        fun ev(action: Int, y: Float) = android.view.MotionEvent.obtain(0, 0, action, 10f, y, 0).also { handle.dispatchTouchEvent(it); it.recycle() }
        ev(android.view.MotionEvent.ACTION_DOWN, y0)
        assertTrue("começou a arrastar", list.dragging)
        ev(android.view.MotionEvent.ACTION_MOVE, y0 + dy / 2)
        ev(android.view.MotionEvent.ACTION_MOVE, y0 + dy)
        ev(android.view.MotionEvent.ACTION_UP, y0 + dy)
        idle()
    }

    private fun allViews(v: View = activity.window.decorView): List<View> =
        if (v is android.view.ViewGroup) listOf(v) + (0 until v.childCount).flatMap { allViews(v.getChildAt(it)) } else listOf(v)

    @Test fun `personal cadastra aluno monta plano e manda o codigo`() {
        quickStart("Sou personal")
        assertTrue(activity.current is CoachScreen)
        tap("Novo aluno")
        type("Nome do aluno", "Bia Souza")
        tap("Salvar")
        assertTrue(activity.current is StudentScreen)
        tap("Novo plano para Bia Souza")
        tap("Começar de um modelo")
        tap("Foco em glúteos 4×")
        tap("Usar este modelo")
        assertShows("Plano do aluno")
        tap("Salvar plano do aluno")
        assertTrue(activity.current is StudentScreen)
        assertFalse("plano do aluno não vira o plano do personal", activity.fit.ownPlanActive())
        tap("Enviar")
        val msg = sharedText()
        assertTrue(msg, msg.contains("FK1P:"))

        // O aluno (outro aparelho) cola a mensagem e passa a usar o plano.
        val student = FitKing(BundledKnowledge.load(), JdbcSqlDatabase.inMemory().also { UserDb.migrate(it, KnowledgeDbBuilder.schema("user.sql")) }, AppClock { now })
        val item = student.readShared(msg) as com.fitkingia.appcore.SharedItem.Plan
        assertEquals(activity.fit.studentPlans(activity.fit.students().single().id).single().name, item.draft.name)
    }

    @Test fun `codigo recebido abre o plano e passa a ser usado`() {
        withUpperLowerPlan()
        val coach = FitKing(BundledKnowledge.load(), JdbcSqlDatabase.inMemory().also { UserDb.migrate(it, KnowledgeDbBuilder.schema("user.sql")) }, AppClock { now })
        val draft = PlanTemplates.draft(PlanTemplates.byId("ppl")!!, coach.kb).also { it.author = "Prof. Ana" }
        activity.setRoot(PastePlanScreen(coach.planShareMessage(draft))); idle()
        assertTrue("código abre a tela do plano recebido", activity.current is ReceivedPlanScreen)
        assertShows("De Prof. Ana")
        assertShows("Empurrar")
        tap("Usar este plano")
        assertTrue(activity.current is HomeScreen)
        assertEquals(3, activity.fit.program()!!.program.sessions.size)
        assertEquals(2, activity.fit.plans().size)
    }

    @Test fun `personal recebe relatorio por codigo e guarda no aluno`() {
        withUpperLowerPlan()
        val from = now.toLocalDate().minusDays(6)
        val msg = activity.fit.studentReportMessage(activity.fit.studentReport(from, now.toLocalDate(), "Caio"))
        assertTrue(msg, msg.contains("FK1R:"))
        activity.setRoot(HomeScreen())
        activity.push(PastePlanScreen(msg)); idle()
        assertTrue(activity.current is ReceivedReportScreen)
        tap("Guardar (cria o aluno Caio)")
        assertTrue(activity.current is StudentScreen)
        assertEquals("Caio", activity.fit.students().single().name)
        assertShows("Relatórios")
    }

    @Test fun `outro lugar e dor hoje trocam so o treino do dia`() {
        withUpperLowerPlan()
        val before = activity.fit.todayView()!!.session!!.exercises.map { it.exercise.id }
        tap("Outro lugar")
        tapInDialog("Apenas peso corporal")
        assertShows("📍 Apenas peso corporal")
        val home = activity.fit.todayView()!!.session!!.exercises
        assertNotEquals(before, home.map { it.exercise.id })
        assertTrue(activity.fit.todayView()!!.session!!.exercises.any { it.note?.contains("só hoje") == true })
        // O plano salvo não mudou.
        assertEquals(before, activity.fit.program()!!.program.sessionOn(java.time.DayOfWeek.MONDAY)!!.exercises.map { it.exercise.id })
        tap("📍 Apenas peso corporal")
        tapInDialog("No lugar de sempre")
        assertShows("📍 Outro lugar")
        tap("Dor hoje")
        tapInDialog("Ombro")
        tapInDialog("Moderada")
        assertShows("🤕 Ombro")
        assertEquals(com.fitkingia.core.model.Joint.SHOULDER, activity.fit.todayPain()!!.joint)
        // Amanhã volta ao normal.
        now = now.plusDays(1)
        assertNull(activity.fit.todayPain())
        assertNull(activity.fit.todayPlace())
    }

    @Test fun `bi-set alterna os exercicios e descansa no fim da volta`() {
        withUpperLowerPlan()
        tap("Começar treino")
        assertTrue(activity.current is WorkoutScreen)
        val ex = activity.fit.activeWorkout()!!.session.exercises
        val a = ex.indexOfFirst { it.superset == "A" }
        repeat(a) { tap("Próximo →") }
        assertShows("Bi-set A")
        tap("Registrar série 1")
        assertEquals("Agora: ${ex[a + 1].exercise.name}", ShadowToast.getTextOfLatestToast())
        assertFalse("sem descanso no meio da volta", screenText().contains("Pular"))
        tap("Registrar série 1")
        assertEquals("Agora: ${ex[a].exercise.name}", ShadowToast.getTextOfLatestToast())
        assertShows("Pular") // fim da volta: descanso
    }

    @Test fun `importa historico CSV pelo seletor de arquivos`() {
        withUpperLowerPlan()
        val csv = File.createTempFile("treinos", ".csv").apply {
            writeText(
                "Date,Workout Name,Duration,Exercise Name,Set Order,Weight,Reps,Distance,Seconds,Notes,Workout Notes,RPE\n" +
                    "2026-09-01 18:00:00,Peito,50m,Bench Press (Barbell),1,60,10,0,0,,,8\n" +
                    "2026-09-01 18:00:00,Peito,50m,Bench Press (Barbell),2,60,9,0,0,,,9\n" +
                    "2026-09-01 18:00:00,Peito,50m,Exercicio Inventado Xyz,1,20,12,0,0,,,\n",
            )
            deleteOnExit()
        }
        activity.push(DataScreen()); idle()
        tap("Escolher arquivo CSV")
        val req = shadowOf(activity).nextStartedActivityForResult
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, req.intent.action)
        shadowOf(activity).receiveResult(req.intent, Activity.RESULT_OK, Intent().setData(Uri.fromFile(csv)))
        idle()
        assertShows("Treinos no arquivo")
        assertShows("Exercicio Inventado Xyz")
        tap("Importar treinos")
        assertEquals("1 treino(s) e 2 série(s) importados", ShadowToast.getTextOfLatestToast())
        assertEquals(1, activity.fit.loggedExercises().size)
    }
}

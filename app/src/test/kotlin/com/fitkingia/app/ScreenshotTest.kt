package com.fitkingia.app

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import com.fitkingia.app.data.Graph
import com.fitkingia.app.screens.*
import com.fitkingia.app.ui.Motion
import com.fitkingia.appcore.AppClock
import com.fitkingia.appcore.FitKing
import com.fitkingia.appcore.Questionnaire
import com.fitkingia.appcore.UserDb
import com.fitkingia.core.model.*
import com.fitkingia.knowledge.BundledKnowledge
import com.fitkingia.knowledge.KnowledgeDbBuilder
import com.fitkingia.knowledge.sql.JdbcSqlDatabase
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.time.DayOfWeek
import java.time.Duration
import java.time.LocalDateTime

/**
 * Gera capturas das telas principais em build/screenshots (gráficos nativos do Robolectric).
 * Rode com -Dscreenshots=true; no build normal é pulado.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], manifest = Config.NONE, qualifiers = "w411dp-h891dp-xxhdpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ScreenshotTest {

    private fun texts(v: View): List<TextView> = when (v) {
        is ViewGroup -> (0 until v.childCount).flatMap { texts(v.getChildAt(it)) }
        is TextView -> listOf(v)
        else -> emptyList()
    }

    /** Toca no primeiro elemento clicável cujo texto contém [label]. */
    private fun tapText(a: MainActivity, label: String) {
        texts(a.window.decorView).first { it.isClickable && it.text.toString().contains(label) }.performClick()
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test fun capture() {
        assumeTrue(System.getProperty("screenshots") == "true")
        val out = File(System.getProperty("screenshotDir") ?: "build/screenshots").also { it.mkdirs() }
        var now = LocalDateTime.of(2026, 9, 30, 18, 0) // quarta
        MainActivity.synchronous = true
        // Animações ligadas: cada captura avança o relógio do looper até o estado final, o que
        // também confere que nada fica transparente ou fora do lugar depois das transições.
        Motion.enabled = true
        Graph.fit = null
        Graph.override = {
            val db = JdbcSqlDatabase.inMemory().also { UserDb.migrate(it, KnowledgeDbBuilder.schema("user.sql")) }
            FitKing(BundledKnowledge.load(), db, AppClock { now })
        }
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val a = controller.get()
        fun idle() = shadowOf(Looper.getMainLooper()).idle()
        fun shot(name: String, settleMs: Long = 2500) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(settleMs))
            val root: View = a.window.decorView
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.EXACTLY))
            root.layout(0, 0, 1080, 2340)
            idle()
            val bmp = Bitmap.createBitmap(1080, 2340, Bitmap.Config.ARGB_8888)
            root.draw(Canvas(bmp))
            File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        fun draw(name: String, root: View, bg: Int) {
            root.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(2340, View.MeasureSpec.AT_MOST))
            root.layout(0, 0, 1080, root.measuredHeight)
            idle()
            val bmp = Bitmap.createBitmap(1080, maxOf(1, root.measuredHeight), Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            canvas.drawColor(bg)
            root.draw(canvas)
            File(out, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        /** Captura o diálogo aberto (sheet), sobre fundo escurecido. */
        fun shotDialog(name: String) {
            idle()
            draw(name, org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, 0xFF0B0D10.toInt())
        }
        fun views(v: View): List<View> = if (v is android.view.ViewGroup) listOf(v) + (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else listOf(v)
        /** Toca no primeiro elemento clicável cujo texto contém [label]. */
        fun click(root: View, label: String) {
            var v: View? = views(root).filterIsInstance<android.widget.TextView>().first { it.text.toString().contains(label) }
            while (v != null && !v.isClickable) v = v.parent as? View
            v!!.performClick()
            idle()
        }
        idle()
        shot("01_boas_vindas")
        val fit = a.fit
        val ans = fit.currentAnswers()
        a.setRoot(QuestionnaireScreen(ans.apply { consent = true; Questionnaire.selectSex(this, Sex.MALE); primaryGoal = Goal.WAIST_REDUCTION }))
        val qs = a.current as QuestionnaireScreen
        qs.goTo(com.fitkingia.appcore.Step.GOAL); shot("02_objetivo")
        ans.experience = ExperienceLevel.YEARS_1_TO_2
        Questionnaire.selectEnvironment(ans, fit.kb, EnvironmentId("full_gym"))
        Questionnaire.applyPreset(ans, mapOf(DayOfWeek.MONDAY to 60, DayOfWeek.TUESDAY to 45, DayOfWeek.THURSDAY to 60, DayOfWeek.FRIDAY to 60))
        qs.goTo(com.fitkingia.appcore.Step.DAYS); shot("03_dias")
        qs.goTo(com.fitkingia.appcore.Step.SAFETY); shot("03b_triagem")
        ans.activity = ActivityLevel.MODERATE
        ans.sports.add(SportCommitment(SportId("kickboxing"), DayOfWeek.WEDNESDAY, 3))
        Questionnaire.safetyQuestions(fit.kb, ans).forEach { ans.safety[it.id] = false }
        ans.waistCm = 94
        qs.goTo(com.fitkingia.appcore.Step.SUMMARY); shot("03c_resumo")
        // Programa salvo por código (como o de quem vem da versão anterior): o app não monta mais treino pela tela.
        fit.submit(ans)
        now = LocalDateTime.of(2026, 10, 1, 18, 0) // quinta
        fit.addWater(1250)
        a.setRoot(HomeScreen()); shot("05_hoje")
        // Convite dos lembretes (fica na Hoje até a pessoa responder): rola até o cartão.
        val homeScroll = views(a.window.decorView).filterIsInstance<android.widget.ScrollView>().first()
        val invite = views(a.window.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString().startsWith("🔔 Quer lembretes") }
        val inviteRect = android.graphics.Rect().also { invite.getDrawingRect(it) }
        homeScroll.offsetDescendantRectToMyCoords(invite, inviteRect)
        homeScroll.scrollTo(0, inviteRect.top - 600); shot("05b_hoje_convite_lembretes")
        a.switchTab(Tab.WEEK); shot("06_semana")
        val t = fit.todayView()!!
        val w = fit.startWorkout(t.session!!, t.sessionId, null)
        val pe = t.session!!.exercises.first()
        fit.logSet(w.id, pe.exercise.id, 1, 60.0, 8, 2)
        a.push(WorkoutScreen(fit.activeWorkout()!!)); shot("07_treino")
        tapText(a, "Registrar série"); shot("07a_descanso", settleMs = 600) // anel do descanso no rodapé
        val summary = fit.finishWorkout(w.id, com.fitkingia.appcore.Perceived.ADEQUATE)
        // Quadro do meio da comemoração: com o Choreographer pausado o relógio anda só o pedido
        // (por padrão o Robolectric avança até o fim das animações pendentes).
        ShadowChoreographer.setPaused(true)
        a.setRoot(WorkoutSummaryScreen(summary)); shot("07b_resumo_confete", settleMs = 650)
        ShadowChoreographer.setPaused(false)
        shot("07b_resumo")
        a.setRoot(HomeScreen())
        a.push(MissedScreen(fit.week()!!.days.first { it.status == com.fitkingia.appcore.DayStatus.MISSED })); shot("07c_faltei")
        a.setRoot(ReadinessScreen()); shot("07d_prontidao")
        fit.logBody(83.0, 93.0)
        a.switchTab(Tab.PROGRESS); shot("08_progresso")
        a.switchTab(Tab.MORE); shot("09_mais")
        a.push(NutritionScreen()); shot("10_nutricao")
        a.push(ExerciseScreen(t.session, pe)); shot("11_exercicio")
        a.push(WhyScreen(fit.why.forExercise(fit.program()!!.program, pe.exercise.id))); shot("12_por_que")
        a.setRoot(WaterScreen()); shot("13_agua")
        a.setRoot(ToolsScreen()); shot("14_ferramentas")
        a.setRoot(ProfileScreen()); shot("15_perfil")

        // Semana: qualquer dia abre a tela do dia (perdido, feito, futuro) e dá para trocar a ordem.
        val days = fit.week()!!.days
        a.switchTab(Tab.WEEK); shot("16_semana_toque")
        a.push(DayScreen(days.first { it.status == com.fitkingia.appcore.DayStatus.MISSED }.date)); shot("17_dia_perdido")
        a.push(DayScreen(days.first { it.day == DayOfWeek.THURSDAY }.date)); shot("18_dia_feito")
        a.push(DayScreen(days.first { it.day == DayOfWeek.FRIDAY }.date, swapping = true)); shot("19_trocar_dia")
        now = LocalDateTime.of(2026, 10, 2, 8, 0) // sexta
        a.switchTab(Tab.WEEK)
        a.push(DayScreen(days.first { it.day == DayOfWeek.TUESDAY }.date)); shot("19b_perdido_fazer_hoje")
        a.setRoot(HomeScreen())
        click(a.window.decorView, "Trocar o treino de hoje"); shotDialog("20_trocar_hoje_sheet")
        click(org.robolectric.shadows.ShadowDialog.getLatestDialog().window!!.decorView, "Trocar →"); shot("21_hoje_trocado")
        now = LocalDateTime.of(2026, 10, 3, 9, 0) // sábado, descanso
        a.setRoot(HomeScreen()); shot("22_descanso_fazer_hoje")
        // Lembretes: água a cada 2 h e treino às 18h ligados, motivação desligada (permissão já concedida).
        shadowOf(a.application).grantPermissions(com.fitkingia.app.notify.Notifier.PERMISSION)
        com.fitkingia.appcore.Reminders.save(fit, com.fitkingia.appcore.ReminderSettings(waterEnabled = true, workoutEnabled = true))
        a.setRoot(NotificationsScreen()); shot("33_lembretes")
        fun scrollView(v: View): android.widget.ScrollView? = v as? android.widget.ScrollView
            ?: (v as? android.view.ViewGroup)?.let { g -> (0 until g.childCount).asSequence().mapNotNull { scrollView(g.getChildAt(it)) }.firstOrNull() }
        scrollView(a.window.decorView)!!.scrollTo(0, 100_000); shot("33b_lembretes_fim")
        // Categoria "Lembretes" desligada no Android (NotificationChannel é da API 26 → reflexão).
        val nm = a.getSystemService(android.content.Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
        com.fitkingia.app.notify.Notifier.ensureChannel(a)
        val channel = android.app.NotificationManager::class.java.getMethod("getNotificationChannel", String::class.java).invoke(nm, com.fitkingia.app.notify.Notifier.CHANNEL_ID)
        channel.javaClass.getMethod("setImportance", Int::class.javaPrimitiveType).invoke(channel, 0)
        android.app.NotificationManager::class.java.getMethod("createNotificationChannel", channel.javaClass).invoke(nm, channel)
        a.setRoot(NotificationsScreen()); shot("33c_lembretes_categoria_desligada")

        // Versão 0.3: começo pelos caminhos, plano próprio, personal e ferramentas.
        a.setRoot(NewPlanScreen()); shot("60_novo_plano")
        a.push(TemplatesScreen()); shot("61_modelos")
        val ul = com.fitkingia.appcore.PlanTemplates.byId("upper_lower")!!
        a.push(TemplatePreviewScreen(ul, PlanTarget.Mine)); shot("62_modelo")
        val draft = com.fitkingia.appcore.PlanTemplates.draft(ul, fit.kb)
        a.push(PlanEditorScreen(draft)); shot("63_editor")
        a.push(PlanItemScreen(draft, 0, 4) {}); shot("64_exercicio_do_plano")
        a.pop(); click(a.window.decorView, "Reordenar dias e exercícios"); shot("63b_editor_reordenar")
        a.setRoot(StartScreen()); shot("59_comeco_sem_questionario")
        // O treino do usuário, colado como veio do WhatsApp: nomes exatos, cardio do dia e palpites marcados.
        val userPlan = listOf("../appcore", "appcore").map { java.io.File(it, "src/test/resources/planos/treino-usuario.txt") }.first { it.exists() }.readText()
        a.setRoot(PastePlanScreen(userPlan)); shot("65_colar_texto")
        click(a.window.decorView, "Agachamento Búlgaro na máquina"); shot("65b_conferir_palpite")
        a.setRoot(ExercisePickerScreen("Adicionar a Treino A") {}); shot("66_escolher_exercicio")
        click(a.window.decorView, "COSTAS"); shot("66b_grupo_costas")
        a.push(ExerciseInfoScreen(fit.kb.exercises.first { it.id.value == "lat_pulldown" || it.pattern.value == "vertical_pull" }) {}); shot("66c_para_que_serve")
        fit.activeWorkout()?.let { fit.discardWorkout(it.id) }
        fit.savePlan(draft)
        a.setRoot(PlansScreen()); shot("67_meus_treinos")
        now = LocalDateTime.of(2026, 10, 5, 9, 0) // segunda: Superior A
        fit.setTodayPlace(com.fitkingia.core.model.EnvironmentId("bodyweight"))
        a.setRoot(HomeScreen()); shot("68_hoje_outro_lugar")
        fit.setTodayPlace(null)
        a.setRoot(HomeScreen())
        a.push(WorkoutScreen(fit.startWorkout(fit.todayView()!!.session!!, fit.todayView()!!.sessionId, null)))
        repeat(4) { click(a.window.decorView, "Próximo →") }
        shot("69_treino_biset")
        fit.activeWorkout()?.let { fit.discardWorkout(it.id) }
        val sid = fit.addStudent("Bia Souza", "Glúteos e postura")
        fit.saveStudentPlan(sid, com.fitkingia.appcore.PlanTemplates.draft(com.fitkingia.appcore.PlanTemplates.byId("glutes_focus")!!, fit.kb))
        fit.setCoachName("Prof. Ana")
        a.setRoot(CoachScreen()); shot("70_personal")
        a.push(StudentScreen(sid)); shot("71_aluno")
        a.setRoot(SendReportScreen()); shot("72_relatorio_para_personal")
        a.setRoot(MonthReportScreen(java.time.YearMonth.of(2026, 10))); shot("73_relatorio_do_mes")
        a.setRoot(DataScreen()); shot("74_importar_exportar")
        a.setRoot(IntervalTimerScreen()); shot("75_cronometro")
        click(a.window.decorView, "Começar"); shot("75b_cronometro_rodando", settleMs = 12_500)
        click(a.window.decorView, "Parar")
        // 0.4.0: o treino colado em uso — nomes da ficha e o cardio do dia na Hoje.
        fit.activeWorkout()?.let { fit.discardWorkout(it.id) }
        fit.savePlan(fit.parsePlanText(userPlan, "Treino da academia").draft.also { it.source = com.fitkingia.appcore.PlanSource.IMPORTED })
        now = LocalDateTime.of(2026, 10, 12, 9, 0) // segunda
        fit.dismissLastWeekMissed()
        a.setRoot(HomeScreen()); shot("76_hoje_treino_colado")
        // Rola até o fim do cartão do treino: cardio do dia e "Registrar cardio".
        val notes = views(a.window.decorView).filterIsInstance<android.widget.TextView>().first { it.text.toString() == "TAMBÉM NESTE DIA" }
        val notesRect = android.graphics.Rect().also { notes.getDrawingRect(it) }
        val sv = views(a.window.decorView).filterIsInstance<android.widget.ScrollView>().first()
        sv.offsetDescendantRectToMyCoords(notes, notesRect)
        sv.scrollTo(0, notesRect.top - 900); shot("76b_hoje_cardio_do_dia")
        controller.pause().stop().destroy()
        Graph.override = null; Graph.fit = null
    }
}

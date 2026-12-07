package com.fitkingia.app.screens

import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.ui.*
import com.fitkingia.appcore.Answers
import com.fitkingia.core.safety.ScreeningResult
import com.fitkingia.core.safety.ScreeningStatus

/** Para onde o começo rápido leva depois de salvar o perfil. */
enum class QuickStart {
    /** Montar o próprio treino (do zero, colando o texto, de um modelo). */
    OWN,
    /** Receber o treino do personal (código ou texto colado). */
    FROM_COACH,
    /** Usar o modo personal (alunos, planos, relatórios). */
    COACH;

    fun next(from: Screen, screening: ScreeningResult) {
        val main = from.main
        when (this) {
            OWN -> main.push(NewPlanScreen())
            FROM_COACH -> main.push(PastePlanScreen())
            COACH -> main.push(CoachScreen())
        }
        // Cuidados da triagem por cima: "Entendi" volta para o caminho escolhido.
        if (screening.status != ScreeningStatus.CLEAR) main.push(ScreeningNoticeScreen(screening))
    }
}

/**
 * Primeira tela: o app serve a quem já tem treino (o próprio ou do personal), a quem quer que o app monte e
 * ao personal. Cada caminho pede só o que precisa.
 */
class StartScreen : Screen() {
    override val title = "Bem-vindo"

    override fun build(root: LinearLayout) {
        root.hero("👑", 52f)
        root.h1("Como você quer treinar?")
        root.muted("Dá para mudar depois em Mais → Meus treinos. Tudo funciona sem internet.", 14f)
        root.space(8)
        fun path(icon: String, title: String, desc: String, go: () -> Unit) = root.card(onClick = go) {
            text("$icon  $title", 17f, bold = true, bottom = 2)
            muted(desc, 14f)
        }
        path("📋", "Já tenho meu treino", "Monte do seu jeito, cole o texto da ficha ou comece de um modelo pronto. O app segue o seu plano.") {
            push(QuestionnaireScreen(Answers(), quick = QuickStart.OWN))
        }
        path("📨", "Meu personal me mandou um treino", "Cole a mensagem (texto ou código do FitKingIA). Depois é só treinar e mandar o relatório.") {
            push(QuestionnaireScreen(Answers(), quick = QuickStart.FROM_COACH))
        }
        path("🤖", "Quero que o app monte", "Questionário completo: o motor de regras monta o programa pelo seu objetivo, tempo e equipamento.") {
            push(QuestionnaireScreen(Answers(), firstRun = true))
        }
        path("🏋️", "Sou personal", "Cadastre alunos, monte planos, mande por mensagem e receba os relatórios — sem servidor.") {
            push(QuestionnaireScreen(Answers(), quick = QuickStart.COACH))
        }
    }

    override fun onBack(): Boolean = false
}

/** Resultado da triagem quando há cuidado ou encaminhamento (mostrado antes de seguir). */
class ScreeningNoticeScreen(private val s: ScreeningResult) : Screen() {
    override val title = "Triagem de segurança"

    override fun build(root: LinearLayout) {
        root.card(stroke = if (s.status == ScreeningStatus.REFER) C.danger else C.warning) {
            h3(s.status.label)
            s.messages.forEach { explanation(it) }
        }
        root.body(
            if (s.status == ScreeningStatus.REFER) "Procure avaliação profissional antes de treinar. Seus dados ficam salvos e o app continua disponível para registrar e acompanhar."
            else "Você pode seguir, com os cuidados acima. Eles também ficam em Mais → Perfil e dados.",
        )
        root.button("Entendi") { pop() }
    }
}

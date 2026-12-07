package com.fitkingia.app.screens

import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.ui.*
import com.fitkingia.core.safety.ScreeningResult
import com.fitkingia.core.safety.ScreeningStatus

/**
 * Primeira tela: o app segue o treino da pessoa (o próprio ou o do personal) e serve ao personal. Nenhum
 * caminho pede questionário; o perfil é opcional (Mais → Perfil e dados).
 */
class StartScreen : Screen() {
    override val title = "Bem-vindo"

    override fun build(root: LinearLayout) {
        root.hero("👑", 52f)
        root.h1("Como você quer começar?")
        root.muted("Dá para mudar depois em Mais → Meus treinos. Tudo funciona sem internet.", 14f)
        root.space(8)
        fun path(icon: String, title: String, desc: String, next: () -> Screen) = root.card(onClick = {
            fit.start()
            main.setRoot(HomeScreen())
            main.push(next())
        }) {
            text("$icon  $title", 17f, bold = true, bottom = 2)
            muted(desc, 14f)
        }
        path("📋", "Já tenho meu treino", "Cole o texto da sua ficha do jeito que estiver, monte do zero escolhendo os exercícios por grupo muscular ou comece de um modelo.") { NewPlanScreen() }
        path("📨", "Meu personal me mandou um treino", "Cole a mensagem (texto ou código do FitKingIA). O app reconhece dias, exercícios, séries e técnicas.") { PastePlanScreen() }
        path("🏋️", "Sou personal", "Cadastre alunos, monte planos, mande por mensagem e receba os relatórios — sem servidor.") { CoachScreen() }
        root.space(4)
        root.muted("O perfil (idade, peso, cuidados de saúde) é opcional e fica em Mais → Perfil e dados: serve à triagem de segurança e às metas de água e energia.", 12f)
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

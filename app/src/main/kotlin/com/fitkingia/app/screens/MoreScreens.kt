package com.fitkingia.app.screens

import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.Tab
import com.fitkingia.app.ui.*
import com.fitkingia.core.explain.Explanation
import com.fitkingia.core.knowledge.Stance
import com.fitkingia.core.knowledge.VerificationStatus
import com.fitkingia.core.model.*
import com.fitkingia.core.program.pt
import java.io.File

class MoreScreen : Screen() {
    override val title = "Mais"
    override val tab = Tab.MORE

    override fun build(root: LinearLayout) {
        root.menuGroup("Treino") {
            menuItem("📋", "Meus treinos", "Planos salvos e qual está em uso") { push(PlansScreen()) }
            menuItem("📥", "Receber treino", "Colar a ficha ou o código do personal", C.fact) { push(PastePlanScreen()) }
            menuItem("📚", "Exercícios", "Por grupo muscular, com figura e como fazer", C.success) { push(ExercisePickerScreen("Exercícios", null)) }
            menuItem("🔔", "Lembretes", "Treino do dia e sequência", C.warning) { push(NotificationsScreen()) }
            menuItem("🏋️", "Modo personal", "Alunos e planos, sem servidor", C.ai) { push(CoachScreen()) }
        }
        root.menuGroup("Você") {
            menuItem("👤", "Perfil e dados", "Perfil (opcional), dores, apagar dados") { push(ProfileScreen()) }
            menuItem("💾", "Backup e importação", "Cópia de segurança e CSV de outros apps", C.fact) { push(DataScreen()) }
        }
        root.menuGroup("Saiba mais") {
            menuItem("💊", "Suplementos", "Informação com evidência, não prescrição", C.success) { push(SupplementsScreen()) }
            menuItem("🔬", "Evidências", "Fontes e regras usadas pelo app", C.fact) { push(EvidenceScreen()) }
            menuItem("ℹ️", "Sobre o FitKingIA", null, C.muted) { push(AboutScreen()) }
        }
    }
}

class SupplementsScreen : Screen() {
    override val title = "Suplementos"
    private var open: SupplementId? = null

    override fun build(root: LinearLayout) {
        root.card(stroke = C.warning) { body("Informação educativa, não prescrição. Antes de usar qualquer suplemento, converse com médico ou nutricionista — especialmente se tiver alguma condição de saúde ou usar medicamentos.") }
        for (s in fit.kb.supplements) {
            val expanded = open == s.id
            root.card(onClick = { open = if (expanded) null else s.id; refresh() }) {
                row(bottom = 2) {
                    val t = text(s.name, 16f, bold = true, bottom = 0)
                    t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    badge(s.evidenceLevel.label, C.fact, bottom = 0)
                }
                muted(s.whatIs)
                if (expanded) {
                    kv("Para que é estudado", "")
                    body(s.purpose)
                    label("O que a evidência mostra"); body(s.evidenceSummary)
                    label("Como foi estudado"); body(s.howStudied)
                    label("Efeitos conhecidos"); body(s.knownEffects)
                    label("Limitações"); body(s.limitations)
                    label("Cuidados"); text(s.cautions, 15f, C.warning)
                    label("Fontes")
                    s.sourceIds.forEach { muted("• ${fit.kb.source(it).citation()}", 12f) }
                } else text("Ver detalhes ▾", 13f, C.accent, bottom = 2)
            }
        }
    }
}

class EvidenceScreen : Screen() {
    override val title = "Evidências"
    private var tabSel = 0

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        root.muted("Base de conhecimento ${kb.meta["content_version"] ?: ""} · revisada em ${kb.meta["last_reviewed"] ?: "?"}", 13f)
        root.chips(listOf(0 to "Afirmações (${kb.claims.size})", 1 to "Regras (${kb.rules.size})", 2 to "Fontes (${kb.sources.size})"), { it == tabSel }) { tabSel = it; refresh() }
        when (tabSel) {
            0 -> kb.claims.forEach { c ->
                root.card(bottom = 8, onClick = { push(ClaimScreen(c.id)) }) {
                    text("🔵 ${c.statement}", 14f)
                    row(bottom = 2) {
                        badge(c.evidenceLevel.label, C.fact, bottom = 0)
                        if (c.isConflicting) badge("Conflitante", C.warning, bottom = 0).let { (it.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(6) }
                    }
                }
            }
            1 -> kb.rules.forEach { r ->
                root.card(bottom = 8) {
                    label(r.basis.label)
                    text("🟢 ${r.description}", 14f, bold = true)
                    muted(r.rationale, 13f)
                    if (r.claimIds.isNotEmpty()) muted("Apoiada em: ${r.claimIds.joinToString { it.value }}", 12f)
                }
            }
            else -> kb.sources.forEach { s ->
                root.card(bottom = 8) {
                    text(s.citation(), 13f)
                    row(bottom = 2) {
                        badge("Nível ${s.tier} · ${s.type.label}", C.fact, bottom = 0)
                        val v = badge(if (s.verification == VerificationStatus.VERIFIED) "verificada" else "pendente", if (s.verification == VerificationStatus.VERIFIED) C.success else C.warning, bottom = 0)
                        (v.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(6)
                    }
                    (s.url ?: s.doi?.let { "https://doi.org/$it" })?.let { muted(it, 12f) }
                }
            }
        }
    }
}

class ClaimScreen(private val id: ClaimId) : Screen() {
    override val title = "Fontes"

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        val c = kb.claim(id)
        root.text("🔵 ${c.statement}", 16f, bold = true)
        root.row(bottom = 10) {
            badge(c.evidenceLevel.label, C.fact, bottom = 0)
            if (c.isConflicting) badge("Evidência conflitante", C.warning, bottom = 0).let { (it.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(6) }
        }
        if (c.isConflicting) root.muted("Há estudos com resultados diferentes. O app mostra os dois lados em vez de inventar um consenso.", 13f)
        for (st in Stance.values()) {
            val list = c.sources.filter { it.stance == st }
            if (list.isEmpty()) continue
            root.label(when (st) { Stance.SUPPORTS -> "Apoiam"; Stance.CONTRADICTS -> "Contradizem"; Stance.CONTEXT -> "Contexto" })
            list.forEach { cs ->
                val s = kb.source(cs.sourceId)
                root.card(bottom = 8) {
                    text(s.citation(), 13f)
                    muted(s.summary, 12f)
                    cs.note?.let { muted("Nota: $it", 12f) }
                    muted("Nível ${s.tier} · ${s.type.label} · ${if (s.verification == VerificationStatus.VERIFIED) "verificada em ${s.lastVerified}" else "verificação pendente"}", 12f)
                    (s.url ?: s.doi?.let { "https://doi.org/$it" })?.let { muted(it, 12f) }
                }
            }
        }
    }
}

class ProfileScreen : Screen() {
    override val title = "Perfil e dados"

    override fun build(root: LinearLayout) {
        val p = fit.profile()
        val kb = fit.kb
        if (p == null) root.card(stroke = C.accent) {
            h3("Perfil (opcional)")
            muted("O app segue o seu treino sem perfil. Preenchendo, ele faz a triagem de segurança e adapta os avisos a você.", 14f)
            button("Preencher perfil", bottom = 2) { push(QuestionnaireScreen(fit.currentAnswers())) }
        } else root.card {
            kv("Idade", "${p.age} anos"); kv("Altura", "${p.heightCm.toInt()} cm"); kv("Peso", "${Fmt.num(p.weightKg)} kg")
            kv("Objetivo", p.primaryGoal.label); p.secondaryGoal?.let { kv("Secundário", it.label) }
            kv("Experiência", p.experience.label); kv("Local", p.environment?.let { kb.environment(it).name } ?: "—")
            kv("Dias", p.availability.joinToString { "${it.day.pt().take(3)} ${it.minutes}′" })
            if (p.sports.isNotEmpty()) kv("Esportes", p.sports.joinToString { "${kb.sport(it.sportId).name} (${it.day.pt().take(3)})" })
        }
        val s = fit.screening()
        if (s != null) root.card(stroke = if (s.status.name == "CLEAR") null else C.warning) {
            label("Triagem de segurança")
            text(s.status.label, 16f, bold = true)
            s.messages.forEach { explanation(it, 13f) }
        }
        val pains = fit.pains()
        if (pains.isNotEmpty()) {
            root.h2("Dores registradas")
            pains.forEach { l ->
                root.card(bottom = 8) {
                    text("${l.joint.label.replaceFirstChar { it.uppercase() }} · ${l.severity}/10", 15f, bold = true)
                    button("Dor melhorou", Btn.SECONDARY) { fit.clearPain(l.joint); main.toast("Dor removida do perfil"); refresh() }
                }
            }
            root.muted("Registrar dor não muda o seu treino: no dia, use \"Dor hoje\" para trocar só o que pesa.", 12f)
        }
        if (p != null) root.button("Editar perfil") { push(QuestionnaireScreen(fit.currentAnswers())) }
        root.space(16)
        root.button("Exportar meus dados (JSON)", Btn.SECONDARY) {
            val name = "fitkingia-dados-${fit.clock.now().toLocalDate()}.json"
            main.createDocument(name, "application/json") { uri ->
                try {
                    main.contentResolver.openOutputStream(uri)?.use { it.write(fit.exportJson().toByteArray(Charsets.UTF_8)) }
                    main.toast("Dados exportados")
                } catch (e: Exception) {
                    main.toast("Não foi possível exportar")
                }
            }
        }
        root.button("Apagar todos os meus dados", Btn.DANGER) {
            main.confirm("Apagar tudo?", "Perfil, treinos, medidas, fotos e registros serão apagados deste aparelho. Não dá para desfazer.", "Apagar tudo", danger = true) {
                fit.photos().forEach { File(it.uri).delete() }
                fit.exercisePhotos().values.forEach { com.fitkingia.app.figure.ExercisePhotos.forget(it); File(it).delete() }
                fit.deleteEverything()
                main.toast("Dados apagados")
                main.setRoot(StartScreen())
            }
        }
        root.muted("Seus dados ficam só neste aparelho (user.db). O app não usa internet. A exportação gera um arquivo JSON com tudo o que está guardado, no lugar que você escolher.", 12f)
    }
}

class AboutScreen : Screen() {
    override val title = "Sobre"

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        root.h1("FitKingIA")
        root.muted("Conhecimento ${kb.meta["content_version"] ?: "?"} · ${kb.exercises.size} exercícios · ${kb.sources.size} fontes · ${kb.rules.size} regras", 13f)
        root.card {
            h3("Como funciona")
            bullets(listOf(
                "O treino é o seu (ou o do seu personal): cole a ficha do jeito que estiver ou monte pelo catálogo.",
                "O app segue o plano como está: sugere cargas pelo seu histórico, ajusta o dia quando você pede e só avisa — não troca seus exercícios.",
                "As regras ficam num banco de conhecimento com fontes e data de revisão.",
                "Nada é inventado por IA: o app não usa modelos de linguagem nem internet.",
                "Cada recomendação mostra o porquê: 🔵 fato com fonte · 🟢 regra do sistema.",
            ))
        }
        root.card(stroke = C.warning) {
            h3("Avisos")
            body("Ferramenta educativa. Não substitui médico, fisioterapeuta, nutricionista ou profissional de educação física. Não diagnostica dor nem doenças. Sinais de alerta (dor no peito, desmaio, falta de ar desproporcional) exigem avaliação médica.")
        }
        root.card {
            h3("Privacidade")
            body("Sem conta, sem internet, sem anúncios. Seus dados ficam no aparelho e podem ser apagados em Perfil e dados.")
        }
    }
}

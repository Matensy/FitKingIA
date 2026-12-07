package com.fitkingia.app.screens

import android.view.Gravity
import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.Tab
import com.fitkingia.app.figure.exerciseFigureCard
import com.fitkingia.appcore.ExerciseCatalog
import com.fitkingia.app.ui.*
import com.fitkingia.appcore.DayPlan
import com.fitkingia.appcore.DayStatus
import com.fitkingia.core.explain.WhyReport
import com.fitkingia.core.knowledge.VerificationStatus
import com.fitkingia.core.model.Fmt
import com.fitkingia.core.model.Joint
import com.fitkingia.core.program.PlannedExercise
import com.fitkingia.core.program.PlannedSession
import com.fitkingia.core.program.pt
import com.fitkingia.core.program.ptCapitalized
import java.time.LocalDate

/**
 * Semana: os 7 dias com status (feito, perdido, hoje, planejado, descanso). Navega para as semanas que
 * passaram (só consulta: o que foi feito e o que ficou sem fazer) e para a próxima (trocar a ordem).
 */
class WeekScreen(
    /** Início da semana mostrada; nulo = a atual. */
    start: LocalDate? = null,
) : Screen() {
    override val title = "Semana"
    override val tab = Tab.WEEK
    private var shown: LocalDate? = start
    private var pageNo = 0
    override val page: Int get() = pageNo

    override fun build(root: LinearLayout) {
        val today = fit.clock.now().toLocalDate()
        val current = fit.weekStart(today)
        val weeks = fit.browsableWeeks()
        val ws = shown?.let { fit.weekStart(it) }?.takeIf { it in weeks } ?: current
        val week = fit.week(ws)
        if (week == null) {
            root.card { body("Ainda não há treino em uso. Cole o seu ou monte escolhendo os exercícios."); button("📋  Colar ou montar meu treino") { push(NewPlanScreen()) } }
            return
        }
        val i = weeks.indexOf(ws)
        pageNo = i
        weekNav(root, weekName(ws, current), weeks.getOrNull(i - 1), weeks.getOrNull(i + 1))
        val past = ws.isBefore(current)
        val future = ws.isAfter(current)
        val p = week.program.program
        root.card(bottom = 14) {
            if (future) text(if (week.planned == 1) "1 treino planejado" else "${week.planned} treinos planejados", 18f, bold = true, bottom = 2)
            else {
                text("${week.done} de ${week.planned} treinos feitos", 18f, bold = true, bottom = 8)
                bar(if (week.planned == 0) 0.0 else week.done.toDouble() / week.planned, C.success, height = 10)
            }
            muted("${Dates.short(ws)} a ${Dates.short(ws.plusDays(6))} · ${p.split.name}", 13f)
        }
        week.plan?.reason?.takeIf { it.isNotBlank() }?.let { reason ->
            root.card(stroke = C.fact) { text("↪️ ${if (future) "Semana já trocada" else "Semana replanejada"}: $reason", 14f, bottom = 2) }
        }
        if (past) root.muted("Semana que passou: só consulta.", 13f)
        val remarked = if (future) "↪️ Remarcado nessa semana" else "↪️ Remarcado nesta semana"
        for (d in week.days) {
            // Numa semana que passou o programa atual pode ser outro: não diz "remarcado" por comparação com ele.
            val programDay = if (past) null else p.sessions.firstOrNull { it.key == d.session?.key }?.day
            dayCard(root, d, programDay, remarked)
        }
        if (!past) root.buttonRow(
            Triple("✏️ Editar treino", Btn.SECONDARY) { fit.planDraft()?.let { push(PlanEditorScreen(it)) } },
            Triple("📋 Meus treinos", Btn.SECONDARY) { push(PlansScreen()) },
        )
    }

    private fun weekName(ws: LocalDate, current: LocalDate): String = when (ws) {
        current -> "Esta semana"
        current.minusWeeks(1) -> "Semana passada"
        current.plusWeeks(1) -> "Próxima semana"
        else -> "Semana de ${Dates.short(ws)}"
    }

    /** ‹ Anterior · nome da semana · Próxima ›; as setas somem do alcance fora das semanas disponíveis. */
    private fun weekNav(root: LinearLayout, name: String, prev: LocalDate?, next: LocalDate?) = root.row(bottom = 6) {
        fun arrow(label: String, to: LocalDate?) = button(label, Btn.SECONDARY, bottom = 0, enabled = to != null) { go(to!!) }.also {
            it.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            it.setPadding(dp(12), dp(9), dp(12), dp(9))
            it.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 14f)
        }
        arrow("‹ Anterior", prev)
        val t = text(name, 16f, bold = true, bottom = 0, gravity = android.view.Gravity.CENTER)
        t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        arrow("Próxima ›", next)
    }

    private fun go(to: LocalDate) {
        shown = to
        pageNo = fit.browsableWeeks().indexOf(to)
        main.refreshTop(this)
    }

    private fun dayCard(root: LinearLayout, d: DayPlan, programDay: java.time.DayOfWeek?, remarked: String) {
        val s = d.session
        val color = when (d.status) {
            DayStatus.DONE -> C.success; DayStatus.MISSED -> C.warning; DayStatus.TODAY -> C.accent; else -> null
        }
        val status = if (s == null && d.status == DayStatus.REST) "Descanso" else d.status.label
        val extra = when {
            d.status == DayStatus.MISSED_RESOLVED -> "Opção ${d.missedOption} escolhida"
            programDay != null && programDay != d.day -> remarked
            s == null && d.workouts.isNotEmpty() -> "Treino extra registrado"
            else -> null
        }
        root.card(bottom = 8, stroke = if (d.status == DayStatus.TODAY) C.accent else null, onClick = { push(DayScreen(d.date)) }) {
            listRow(
                s?.name ?: status,
                listOfNotNull("${d.day.ptCapitalized()} ${Dates.short(d.date)}", status.takeIf { s != null },
                    s?.let { "${it.exercises.size} exercícios · ~${it.estimatedMinutes} min" }, extra).joinToString(" · "),
                leading = {
                    val box = column(bottom = 0) {
                        setGravity(Gravity.CENTER)
                        background = rounded(color?.let { tint(it, 45) } ?: C.surface2, dp(14).toFloat())
                        text(Dates.dayShort(d.date).uppercase(), 10f, color ?: C.muted, bold = true, bottom = 0, gravity = Gravity.CENTER)
                        text(d.date.dayOfMonth.toString(), 18f, color ?: C.text, bold = true, bottom = 0, gravity = Gravity.CENTER)
                    }
                    box.layoutParams = LinearLayout.LayoutParams(dp(50), dp(54))
                },
                trailing = { trailingText(HomeScreen.statusIcon(d.status, s != null), color ?: C.muted, 16f) },
                titleColor = if (s == null) C.muted else C.text, padV = 0,
            )
        }
    }
}

/** Sessão: lista de exercícios com figura e séries; tocar abre o exercício. */
class SessionScreen(private val session: PlannedSession, private val sessionId: Long?, private val date: LocalDate?) : Screen() {
    override val title get() = session.name

    override fun build(root: LinearLayout) {
        root.muted(listOfNotNull(date?.let { Dates.long(it).replaceFirstChar { c -> c.uppercase() } }, "~${session.estimatedMinutes} min",
            "${session.exercises.size} exercícios").joinToString(" · "), 14f)
        root.space(6)
        root.listCard {
            session.exercises.forEachIndexed { i, e ->
                if (i > 0) hairline(70)
                val p = e.prescription
                exerciseRow(this, e.exercise, "${i + 1}. ${e.exercise.name}",
                    detail = listOfNotNull(setsText(e.sets, p.target), "descanso ${Dates.mmss(e.restSeconds)}", e.superset?.let { "bi-set $it" }, e.note).joinToString(" · "),
                    trailing = { trailingText("›", C.muted, 22f) }) { push(ExerciseScreen(session, e)) }
            }
        }
        root.dayNotesCard(session.notes)
        // Explica o treino que a semana mostra nesse dia (se veio de outro dia, diz isso), não o dia do programa.
        date?.takeIf { d -> fit.week(d)?.days?.firstOrNull { it.date == d }?.session?.key == session.key }?.let { d ->
            fit.whyOn(d)?.let { w -> root.button("🔬 ${w.title}", Btn.GHOST) { push(WhyScreen(w)) } }
        }
    }

    override fun footer(root: LinearLayout) {
        val today = fit.clock.now().toLocalDate()
        if (date == null || !date.isAfter(today)) root.button("▶  Fazer este treino agora") { startOrAsk(session, sessionId, null) }
    }
}

/** Detalhe do exercício: figura (ou foto sua), séries, como fazer, histórico e ações (trocar, dor, favoritar). */
class ExerciseScreen(private val session: PlannedSession?, private val pe: PlannedExercise) : Screen() {
    override val title get() = pe.exercise.name

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        val ex = pe.exercise
        val p = pe.prescription
        root.exerciseFigureCard(ex, fit.exercisePhoto(ex.id))
        root.statTiles(
            Triple("${pe.sets}", if (pe.sets == 1) "série" else "séries", C.accent),
            Triple(p.target.removeSuffix(" s"), if (pe.exercise.timed) "segundos" else "repetições", C.text),
            Triple(Dates.mmss(pe.restSeconds), "descanso · RIR ${p.rir}", C.text),
        )
        root.card {
            label("Bom para")
            text(ex.primaryMuscles.joinToString { kb.muscleName(it) }, 16f, bold = true, bottom = 2)
            if (ex.secondaryMuscles.isNotEmpty()) muted("Também: ${ex.secondaryMuscles.joinToString { kb.muscleName(it) }}", 13f)
            muted(listOf(kb.patternName(ex.pattern), ex.equipment.joinToString { kb.equipment(it).name }.ifEmpty { "sem equipamento" }, "cadência ${p.tempo}").joinToString(" · "), 13f)
        }
        exerciseDetails(root, ex)

        val logs = fit.exerciseLogs(ex.id)
        if (logs.isNotEmpty()) {
            root.section("Seu histórico", top = 6)
            root.card {
                logs.takeLast(5).asReversed().forEach { l ->
                    kv(Dates.short(l.date), l.sets.joinToString(" · ") { s -> (if (s.loadKg > 0) "${Fmt.num(s.loadKg, 2)}×" else "") + s.reps })
                }
            }
        }
        root.buttonRow(
            Triple("⇄ Trocar exercício", Btn.SECONDARY) { push(SwapScreen(session, pe, null)) },
            Triple("🤕 Sinto dor", Btn.SECONDARY) { push(PainScreen(session, pe)) },
        )
        photoButtons(root, ex)
        val profile = fit.profile()
        val fav = profile?.favoriteExercises?.contains(ex.id) == true
        root.buttonRow(
            Triple(if (fav) "★ Favorito" else "☆ Favoritar", Btn.GHOST) { fit.setExercisePreference(ex.id, if (fav) null else "favorite"); refresh() },
            Triple("🚫 Não quero", Btn.GHOST) {
                main.confirm("Excluir ${ex.name}?", "Ele fica marcado como \"não quero\" e sai das sugestões de troca. Escolha um substituto agora.", "Excluir e trocar") {
                    fit.setExercisePreference(ex.id, "excluded")
                    push(SwapScreen(session, pe, null))
                }
            },
        )
        val sp = fit.program()
        if (sp != null && sp.program.sessions.any { s -> s.exercises.any { it.exercise.id == ex.id } }) {
            val day = session?.day?.takeIf { d -> sp.program.sessions.any { s -> s.day == d && s.exercises.any { it.exercise.id == ex.id } } }
            root.button("🔬 Por que isso?", Btn.GHOST) { push(WhyScreen(fit.why.forExercise(sp.program, ex.id, day))) }
        }
    }
}

/** "Por que isso?": recomendação → regra → evidência → fonte. */
class WhyScreen(private val report: WhyReport) : Screen() {
    override val title = "Por que isso?"

    override fun build(root: LinearLayout) {
        root.h2(report.title, top = 0)
        root.card { report.lines.forEach { text("🟢 $it", 14f) } }
        for (r in report.rules) {
            root.card {
                label(r.basis.label)
                h3(r.description)
                muted(r.rationale, 14f)
                muted("Revisada em ${Dates.short(r.lastReviewed)}/${r.lastReviewed.year}", 12f)
                for (e in r.evidence) {
                    divider()
                    text("🔵 ${e.statement}", 14f)
                    row(bottom = 6) {
                        badge(e.level.label, C.fact, bottom = 0)
                        if (e.conflicting) badge("Evidência conflitante", C.warning, bottom = 0).let { (it.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(6) }
                    }
                    e.supports.forEach { s -> muted("✔ ${s.citation} [${s.tier}${if (s.verification == VerificationStatus.PENDING) ", verificação pendente" else ""}]", 12f) }
                    e.contradicts.forEach { s -> muted("✖ ${s.citation} [${s.tier}]", 12f) }
                    e.context.forEach { s -> muted("◦ ${s.citation} [${s.tier}]", 12f) }
                }
            }
        }
        root.muted("🔵 fato com fonte · 🟢 regra do sistema. Nenhuma prescrição é gerada por IA.")
    }
}

/** Substituição por similaridade, com os motivos de cada opção. */
class SwapScreen(
    private val session: PlannedSession?,
    private val pe: PlannedExercise,
    private val painJoint: Joint?,
    private val painSeverity: Int = 3,
    /** Troca durante o treino: vale para o treino em andamento (e, se escolhido, para o programa). */
    private val workoutId: Long? = null,
) : Screen() {
    override val title = "Trocar exercício"
    private var allSessions = false

    override fun build(root: LinearLayout) {
        val result = fit.substitutes(pe.exercise, painJoint, painSeverity) ?: return
        root.label("Trocando")
        root.listCard { exerciseRow(this, pe.exercise, detail = setsText(pe.sets, pe.prescription.target), thumbDp = 64) }
        if (session != null || workoutId != null) {
            val labels = if (workoutId != null) listOf(false to "Só neste treino", true to "Treino e plano")
            else listOf(false to "Só nesta sessão", true to "Todo o plano")
            root.segmented(labels, allSessions) { allSessions = it; refresh() }
        }
        result.notes.forEach { root.card(stroke = C.warning) { text("🟢 $it", 14f, bottom = 2) } }
        root.section(if (painJoint != null) "Recomendados (menos carga no ${painJoint.label})" else "Recomendados para trocar", top = 4)
        root.listCard {
            result.options.forEachIndexed { i, o ->
                if (i > 0) hairline(70)
                exerciseRow(this, o.exercise, detail = (if (i == 0) "⭐ Mais parecido · " else "") + swapTags(o.reasons),
                    trailing = { trailingText("＋", C.accent, 20f, bold = true) }) { apply(o.exercise.id) }
            }
        }
        // Aparelho ocupado / prefere um específico: qualquer exercício da lista (ou um personalizado).
        root.button("🔎  Escolher outro no catálogo", Btn.SECONDARY) {
            val g = ExerciseCatalog.GROUPS.firstOrNull { gr -> pe.exercise.focus.any { it.value in gr.muscles } }
            push(ExercisePickerScreen("Trocar ${pe.exercise.name}", onPick = { id -> apply(id) }, startGroup = g?.key))
        }
    }

    private fun apply(to: com.fitkingia.core.model.ExerciseId) {
        if (to == pe.exercise.id) return
        val name = fit.kb.exerciseOrNull(to)?.name ?: to.value
        if (workoutId != null) {
            fit.swapInWorkout(workoutId, pe.exercise.id, to)
            if (allSessions) fit.swap(pe.exercise.id, to, null)
        } else fit.swap(pe.exercise.id, to, if (allSessions || session == null) null else session.key)
        main.toast("${pe.exercise.name} → $name")
        main.popTo { it is SessionScreen || it is WeekScreen || it is HomeScreen || it is WorkoutScreen }
    }
}

/** "Sinto dor": registra a região e mostra opções com menor demanda — sem diagnosticar. */
class PainScreen(private val session: PlannedSession?, private val pe: PlannedExercise) : Screen() {
    override val title = "Sinto dor"
    private var joint: Joint? = Joint.values().maxByOrNull { pe.exercise.demand(it) }?.takeIf { pe.exercise.demand(it) > 0 }
    private var severity = 2

    override fun build(root: LinearLayout) {
        root.card(stroke = C.danger) {
            body("Dor forte, súbita, com inchaço, formigamento ou que piora durante o movimento: pare o exercício e procure avaliação profissional. O app não diagnostica.")
        }
        root.label("Onde dói?")
        root.chips(Joint.values().map { it to it.label.replaceFirstChar { c -> c.uppercase() } }, { it == joint }) { joint = it; refresh() }
        root.label("Intensidade")
        root.chips(com.fitkingia.appcore.Questionnaire.PAIN_LEVELS, { it == severity }) { severity = it; refresh() }
        val j = joint ?: return
        root.button("Ver exercícios com menor demanda no ${j.label}") { push(SwapScreen(session, pe, j, severity)) }
        root.button("Só hoje: trocar o que pesa no ${j.label}", Btn.SECONDARY) {
            fit.setTodayPain(j, severity)
            main.toast("Treino de hoje ajustado para poupar o ${j.label}")
            main.setRoot(HomeScreen())
        }
        root.button("Registrar a dor no perfil", Btn.GHOST) {
            fit.notePain(j, severity)
            main.toast("Dor registrada. Seu treino não muda — use \"Dor hoje\" nos dias em que precisar.")
            refresh()
        }
        root.muted("O treino é seu (ou do seu personal): o app não troca exercícios dele sozinho. Converse com quem montou o plano se a dor continuar. Quando melhorar, marque \"Dor melhorou\" em Mais → Perfil e dados.")
    }
}

/** "Faltei um treino": opções A–D com o efeito de cada uma na semana. */
class MissedScreen(private val day: DayPlan) : Screen() {
    override val title = "Treino não realizado"

    override fun build(root: LinearLayout) {
        val report = fit.missedOptions(day)
        if (report == null) {
            when {
                fit.program() == null -> root.body("Não há programa ativo.")
                fit.weekStart(day.date) != fit.weekStart() -> {
                    root.body("A semana virou: este treino não pode mais ser replanejado.")
                    root.muted("A semana nova começa com o programa normal — treinos que ficaram sem fazer não passam para ela.", 14f)
                }
                else -> root.body("Este treino não precisa de replanejamento.")
            }
            return
        }
        root.body(report.message)
        root.muted("Sem culpa: escolha a opção que encaixa na sua semana.", 14f)
        for (o in report.options) {
            root.card(stroke = if (o.available) C.stroke else null, color = if (o.available) C.surface else C.bg) {
                h3("${o.key}) ${o.title}")
                body(o.description)
                o.details.forEach { muted("• $it", 13f) }
                if (o.key != 'C' && o.available) {
                    label("Como fica a semana")
                    o.remainingWeek.forEach { s -> muted("${s.day?.ptCapitalized()}: ${s.name} (~${s.estimatedMinutes} min)", 13f) }
                }
                if (o.available) button("Escolher ${o.key}", if (o.key == 'A') Btn.PRIMARY else Btn.SECONDARY) {
                    try {
                        fit.applyMissed(day, o)
                        main.toast("Semana atualizada")
                        pop()
                    } catch (e: IllegalArgumentException) {
                        // Ex.: treino em andamento num dia que a opção mudaria.
                        main.toast(e.message ?: "Não foi possível replanejar a semana")
                    }
                } else muted("Indisponível nesta semana.")
            }
        }
    }
}

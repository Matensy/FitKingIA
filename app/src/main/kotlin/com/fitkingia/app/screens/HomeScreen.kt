package com.fitkingia.app.screens

import android.view.Gravity
import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.Tab
import com.fitkingia.app.ui.*
import com.fitkingia.appcore.DayPlan
import com.fitkingia.appcore.DayStatus
import com.fitkingia.appcore.PlanText
import com.fitkingia.core.model.SleepQuality
import com.fitkingia.core.program.PlannedSession
import com.fitkingia.core.program.pt
import com.fitkingia.core.program.ptCapitalized
import com.fitkingia.core.recovery.ReadinessBand
import com.fitkingia.core.recovery.ReadinessCheck
import com.fitkingia.core.safety.ScreeningStatus

/** "Hoje": o treino do dia em destaque, ajustes do dia em pílulas, a lista de exercícios e a semana. */
class HomeScreen(
    /** Resultado da última reorganização da semana (troca de treino), mostrado até o usuário dispensar. */
    private var notice: com.fitkingia.appcore.ReorderResult? = null,
) : Screen() {
    override val title = "Hoje"
    override val tab = Tab.HOME

    override fun build(root: LinearLayout) {
        val today = fit.clock.now().toLocalDate()
        root.row(bottom = 14) {
            val d = text(Dates.long(today).replaceFirstChar { it.uppercase() }, 14f, C.muted, bottom = 0)
            d.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            val streak = fit.streak()
            if (streak > 0) badge("🔥 $streak ${if (streak == 1) "dia" else "dias"}", C.warning, bottom = 0)
        }

        val view = fit.todayView()
        if (view == null) {
            noProgram(root)
        } else {
            view.unfinished?.let { w ->
                root.card(stroke = C.accent, onClick = { fit.activeWorkout()?.let { push(WorkoutScreen(it)) } }) {
                    val day = w.startedAt.toLocalDate()
                    listRow("Treino em andamento", "${w.plan?.name ?: "Treino"} · começou ${if (day == view.date) "" else "${DayScreen.ref(day, view.date)}, "}às ${Dates.time(w.startedAt)}",
                        leading = { addView(context.circle("⏱", tint(C.accent, 60))) }, trailing = { trailingText("Retomar ›", C.accent, 14f, bold = true) }, padV = 0)
                }
            }
            for (missed in view.pendingMissed) {
                root.card(stroke = C.warning, onClick = { push(MissedScreen(missed)) }) {
                    listRow("Treino de ${missed.day.pt()} não realizado", "${missed.session?.name} · toque para ver as opções",
                        leading = { addView(context.circle("!", tint(C.warning, 60), C.warning)) }, trailing = { trailingText("›", C.muted, 22f) }, padV = 0)
                }
            }
            lastWeekCard(root)
            if (fit.screening()?.status == ScreeningStatus.CAUTION) root.card(stroke = C.warning, onClick = { push(ProfileScreen()) }) {
                text("⚠️ Liberado com cautela — toque para ver os cuidados", 14f, C.warning, bottom = 2)
            }
            notice?.let { n ->
                root.reorderNotice(n, onUndo = undoAction(n) { notice = it; refresh() },
                    onWhy = { fit.whyOn(view.date)?.let { push(WhyScreen(it)) } }) { notice = null; refresh() }
            }
            todayCard(root, view)
            reminderInvite(root)
        }
        fit.week()?.let { weekStrip(root, it.days, today) }
    }

    /**
     * A semana virou com treinos sem fazer: a semana nova não os repõe (as opções A–D são da semana em curso).
     * Diz isso com clareza, mostra quais foram e leva à semana passada; some quando o usuário dispensa.
     */
    private fun lastWeekCard(root: LinearLayout) {
        val missed = fit.lastWeekMissed()
        if (missed.isEmpty()) return
        root.card(stroke = C.warning) {
            h3(if (missed.size == 1) "Semana passada: 1 treino ficou sem fazer" else "Semana passada: ${missed.size} treinos ficaram sem fazer")
            missed.forEach { d -> muted("• ${d.day.ptCapitalized()} ${Dates.short(d.date)}: ${d.session?.name ?: "Treino"}", 14f) }
            muted("Eles não passam para esta semana, que começa com o plano normal. O que conta é a constância.", 13f)
            buttonRow(
                Triple("Ver semana passada", Btn.SECONDARY) { push(WeekScreen(fit.weekStart().minusWeeks(1))) },
                Triple("Entendi", Btn.GHOST) { fit.dismissLastWeekMissed(); refresh() },
                bottom = 2,
            )
        }
    }

    private fun noProgram(root: LinearLayout) {
        val s = fit.screening()
        if (s != null && !s.allowsProgram) root.card(stroke = C.warning) { s.messages.take(4).forEach { explanation(it) } }
        root.heroCard {
            onHero("COMECE AQUI", 12f, 0xB3, bold = true)
            onHero("Seu treino no app", 24f, bold = true, bottom = 6)
            onHero("Cole a ficha do jeito que estiver ou monte escolhendo os exercícios por grupo muscular.", 14f, 0xE6, bottom = 16)
            heroButton("📋  Colar meu treino") { push(PastePlanScreen()) }
        }
        root.button("✍️  Montar ou usar um modelo", Btn.SECONDARY) { push(NewPlanScreen()) }
        if (fit.plans().isNotEmpty()) root.button("Escolher um dos meus treinos", Btn.GHOST) { push(PlansScreen()) }
    }

    /** "Hoje vou treinar em outro lugar": o treino do dia troca o que não tiver lá (o plano não muda). */
    private fun placeSheet() {
        val current = fit.todayPlace()
        main.sheet("Onde você vai treinar hoje?") { close ->
            muted("Só o treino de hoje muda: o que precisar de equipamento que não tem lá vira o mais parecido, com as mesmas séries.", 13f)
            space(6)
            fit.kb.environments.forEach { env ->
                option(env.name, if (env.equipment.isEmpty()) "Sem equipamento" else "${env.equipment.size} equipamentos", env.id == current?.id) {
                    fit.setTodayPlace(env.id); close(); refresh()
                }
            }
            if (current != null) button("No lugar de sempre", Btn.SECONDARY) { fit.setTodayPlace(null); close(); refresh() }
        }
    }

    /** Dor só hoje: troca o que pesa nessa articulação no treino do dia. */
    private fun painSheet() {
        val current = fit.todayPain()
        main.sheet("Onde dói hoje?") { close ->
            muted("Só o treino de hoje muda. Dor forte, súbita, com inchaço ou formigamento: não treine e procure avaliação.", 13f)
            space(6)
            chips(com.fitkingia.core.model.Joint.values().map { it to it.label.replaceFirstChar { c -> c.uppercase() } }, { it == current?.joint }) { j ->
                close()
                main.sheet("Intensidade da dor") { c2 ->
                    com.fitkingia.appcore.Questionnaire.PAIN_LEVELS.forEach { (sev, label) ->
                        option(label, null, false) { fit.setTodayPain(j, sev); c2(); refresh() }
                    }
                }
            }
            if (current != null) button("Sem dor hoje", Btn.SECONDARY) { fit.setTodayPain(null); close(); refresh() }
        }
    }

    private fun todayCard(root: LinearLayout, v: com.fitkingia.appcore.TodayView) {
        val plan = v.today
        when {
            plan.status == DayStatus.DONE -> {
                root.heroCard(intArrayOf(0xFF2BB673.toInt(), 0xFF1D8A57.toInt())) {
                    onHero("HOJE", 12f, 0xB3, bold = true)
                    onHero("Treino concluído ✅", 24f, bold = true, bottom = 6)
                    onHero(plan.session?.name ?: "Bom trabalho!", 14f, 0xE6, bottom = if (plan.session != null) 16 else 2)
                    plan.session?.let { s -> heroButton("Ver o treino") { push(SessionScreen(s, plan.sessionId, plan.date)) } }
                }
            }
            v.session != null -> sessionCard(root, v, v.session!!)
            else -> {
                root.heroCard(intArrayOf(0xFF2A3140.toInt(), 0xFF1B1F27.toInt())) {
                    onHero("HOJE", 12f, 0xB3, bold = true)
                    onHero("Dia de descanso 😴", 24f, bold = true, bottom = 6)
                    onHero("Recuperar também faz parte do treino.", 14f, 0xE6, bottom = 2)
                }
                doTodayOptions(root) { r -> notice = r; main.refreshTop(this@HomeScreen) }
            }
        }
    }

    private fun sessionCard(root: LinearLayout, v: com.fitkingia.appcore.TodayView, s: PlannedSession) {
        root.heroCard {
            onHero("TREINO DE HOJE", 12f, 0xB3, bold = true)
            onHero(s.name, 24f, bold = true, bottom = 6)
            onHero("⏱ ~${s.estimatedMinutes} min   ·   ${s.exercises.size} exercícios", 14f, 0xE6, bottom = 16)
            heroButton("▶  Começar treino") { startOrAsk(s, v.sessionId, v.readinessId) }
        }
        val place = fit.todayPlace()
        val pain = fit.todayPain()
        val r = v.readiness
        root.pillRow(listOfNotNull(
            Pill(v.quickMinutes?.let { "⚡ $it min" } ?: "⚡ Pouco tempo", v.quickMinutes != null) { quickTime(v.quickMinutes) },
            Pill(place?.let { "📍 ${it.name}" } ?: "📍 Outro lugar", place != null) { placeSheet() },
            Pill(pain?.let { "🤕 ${it.joint.label.replaceFirstChar { c -> c.uppercase() }}" } ?: "🤕 Dor hoje", pain != null) { painSheet() },
            Pill(r?.let { "🙂 ${it.band.label}" } ?: "🙂 Como estou", r != null) { push(ReadinessScreen()) },
            // Com um treino em andamento, trocar o treino de hoje faria o treino aberto contar no dia errado.
            if (fit.workoutBlockingToday() != null) null
            else Pill("🔄 Trocar treino") { swapTodaySheet { res -> notice = res; main.refreshTop(this@HomeScreen) } },
        ))
        if (v.changes.isNotEmpty() || v.notes.isNotEmpty()) {
            val n = v.changes.size
            root.collapsible("Ajustes de hoje", if (n == 1) "1 mudança no treino — toque para ver" else "$n mudanças no treino — toque para ver") {
                v.changes.forEach { c -> text("• ${c.description}", 14f, bottom = 1); muted(c.reason, 12f) }
                v.notes.forEach { explanation(it, 13f) }
            }
        }
        root.section("Exercícios", "Detalhes") { push(SessionScreen(s, v.sessionId, v.date)) }
        root.listCard {
            s.exercises.forEachIndexed { i, e ->
                if (i > 0) hairline(70)
                exerciseRow(this, e.exercise, detail = setsText(e.sets, e.prescription.target) + (e.superset?.let { " · bi-set $it" } ?: ""),
                    trailing = { trailingText("›", C.muted, 22f) }) { push(ExerciseScreen(s, e)) }
            }
        }
        root.dayNotesCard(s.notes)
    }

    private fun quickTime(current: Int?) {
        main.sheet("Quanto tempo você tem hoje?") { close ->
            muted("O app corta primeiro o que é redundante e mantém os exercícios principais.", 13f)
            space(6)
            chips(listOf(20, 25, 30, 35, 40, 45, 50, 60).map { it to "$it min" }, { it == current }) { m ->
                fit.setQuickMinutes(m); close(); refresh()
            }
            button("Tempo normal", Btn.SECONDARY) { fit.setQuickMinutes(null); close(); refresh() }
        }
    }

    /** Semana em 7 círculos (letra do dia e número), coloridos pelo status. */
    private fun weekStrip(root: LinearLayout, days: List<DayPlan>, today: java.time.LocalDate) {
        root.section("Sua semana", "Ver semana") { main.switchTab(Tab.WEEK) }
        root.card(onClick = { main.switchTab(Tab.WEEK) }) {
            row(bottom = 4) {
                days.forEach { d ->
                    val cell = column(bottom = 0) {
                        setGravity(Gravity.CENTER_HORIZONTAL)
                        text(Dates.dayShort(d.date).take(1), 12f, if (d.date == today) C.accent else C.muted, bold = d.date == today, bottom = 6, gravity = Gravity.CENTER)
                        val (bg, fg) = when (d.status) {
                            DayStatus.DONE -> C.success to C.onAccent
                            DayStatus.TODAY -> C.accent to C.onAccent
                            DayStatus.MISSED -> tint(C.warning, 70) to C.warning
                            DayStatus.MISSED_RESOLVED -> tint(C.fact, 60) to C.fact
                            DayStatus.PLANNED -> C.surface2 to C.text
                            DayStatus.REST -> android.graphics.Color.TRANSPARENT to (if (d.session != null) C.text else C.muted)
                        }
                        addView(context.circle(d.date.dayOfMonth.toString(), bg, fg, sizeDp = 34, textSp = 13f))
                        // Pontinho embaixo: dia com treino.
                        val dot = android.view.View(context)
                        dot.background = rounded(if (d.session != null && d.status != DayStatus.DONE) C.accent else android.graphics.Color.TRANSPARENT, dp(2).toFloat())
                        addView(dot, LinearLayout.LayoutParams(dp(4), dp(4)).apply { topMargin = dp(5) })
                    }
                    cell.contentDescription = "${d.day.ptCapitalized()} ${d.date.dayOfMonth}: ${statusIcon(d.status, d.session != null)} ${d.session?.name ?: "descanso"}"
                    cell.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }
            }
        }
    }

    companion object {
        fun statusIcon(s: DayStatus, hasSession: Boolean): String = when (s) {
            DayStatus.DONE -> "✅"
            DayStatus.MISSED -> "⚠️"
            DayStatus.MISSED_RESOLVED -> "↪️"
            DayStatus.TODAY -> "🔥"
            DayStatus.PLANNED -> "🏋️"
            DayStatus.REST -> if (hasSession) "🏋️" else "·"
        }
    }
}

/** Check-in "Como você está hoje?" — tudo por toque. */
class ReadinessScreen : Screen() {
    override val title = "Como você está hoje?"
    private var sleep: SleepQuality? = null
    private var energy: Int? = null
    private var soreness: Int? = null
    private var stress: Int? = null
    private var motivation: Int? = null

    override fun build(root: LinearLayout) {
        root.muted("Suas respostas ajustam o treino de hoje: volume, distância da falha (RIR), descanso e exercícios mais exigentes.", 14f)
        root.label("Sono")
        root.chips(SleepQuality.values().map { it to it.label }, { it == sleep }) { sleep = it; refresh() }
        scale(root, "Energia", "1 = sem energia · 10 = máxima", 1..10, energy) { energy = it }
        scale(root, "Dor muscular", "0 = nenhuma · 10 = muita", 0..10, soreness) { soreness = it }
        scale(root, "Estresse", "1 = tranquilo · 10 = muito estressado", 1..10, stress) { stress = it }
        scale(root, "Motivação", "1 = nenhuma · 10 = total", 1..10, motivation) { motivation = it }
        val ready = sleep != null && energy != null && soreness != null && stress != null && motivation != null
        root.button("Ajustar meu treino", enabled = ready) {
            val r = fit.checkIn(ReadinessCheck(sleep!!, energy!!, soreness!!, stress!!, motivation!!))
            main.toast("Índice de recuperação ${r.score} — ${r.band.label}")
            pop()
        }
        if (fit.todayView()?.readiness != null) root.button("Apagar a avaliação de hoje", Btn.GHOST) { fit.clearCheckIn(); pop() }
        root.muted("O Índice de recuperação é uma heurística do app para comparar seus próprios dias — não é medida clínica.")
    }

    private fun scale(root: LinearLayout, title: String, hint: String, range: IntRange, value: Int?, set: (Int) -> Unit) {
        root.label(title)
        root.muted(hint, 12f)
        root.chips(range.map { it to it.toString() }, { it == value }, small = true) { set(it); refresh() }
    }
}

/** Observações do dia do plano (cardio, aquecimento, recados), como vieram na ficha. */
internal fun LinearLayout.dayNotes(notes: String?) {
    val lines = PlanText.noteLines(notes)
    if (lines.isEmpty()) return
    label("Também neste dia")
    lines.forEach { muted("📝 $it", 14f) }
}

/** As observações do dia num cartão próprio (nada quando não há). */
internal fun LinearLayout.dayNotesCard(notes: String?) {
    if (PlanText.noteLines(notes).isEmpty()) return
    card { dayNotes(notes) }
}

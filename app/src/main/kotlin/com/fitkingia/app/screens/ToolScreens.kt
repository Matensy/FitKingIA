package com.fitkingia.app.screens

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.ui.*
import com.fitkingia.appcore.CalendarDay
import com.fitkingia.appcore.IntervalTimer
import com.fitkingia.appcore.PeriodReport
import com.fitkingia.appcore.WorkoutCsv
import com.fitkingia.core.model.ExerciseId
import com.fitkingia.core.model.Fmt
import java.time.YearMonth

/** Calendário de treinos (semanas em colunas, segunda a domingo em linhas), cor pela quantidade de séries. */
class TrainingCalendar(context: Context, private val days: List<CalendarDay>) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = C.muted
        textSize = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 10f, context.resources.displayMetrics)
    }
    private val weeks = (days.size + 6) / 7
    private val rect = RectF()

    init {
        val trained = days.count { it.workouts > 0 }
        contentDescription = "$trained dia(s) com treino nas últimas $weeks semanas"
    }

    private fun cell(): Float {
        val labelW = context.dp(16).toFloat()
        val gap = context.dp(3).toFloat()
        val avail = (width.takeIf { it > 0 } ?: context.resources.displayMetrics.widthPixels) - labelW
        return ((avail - gap * (weeks - 1)) / weeks).coerceAtMost(context.dp(20).toFloat())
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val gap = context.dp(3)
        val c = ((w - context.dp(16) - gap * (weeks - 1)) / weeks.coerceAtLeast(1)).coerceAtMost(context.dp(20))
        setMeasuredDimension(w, c * 7 + gap * 6 + context.dp(4))
    }

    override fun onDraw(canvas: Canvas) {
        val c = cell()
        val gap = context.dp(3).toFloat()
        val left = context.dp(16).toFloat()
        val r = context.dp(3).toFloat()
        listOf(0 to "S", 2 to "Q", 4 to "S", 6 to "D").forEach { (row, l) -> canvas.drawText(l, 0f, row * (c + gap) + c * 0.75f, label) }
        days.forEachIndexed { i, d ->
            val col = i / 7
            val row = i % 7
            paint.color = when {
                d.workouts == 0 -> C.surface2
                d.sets < 10 -> 0x66FF6B2C
                d.sets < 20 -> 0xAAFF6B2C.toInt()
                else -> C.accent
            }
            val x = left + col * (c + gap)
            val y = row * (c + gap)
            rect.set(x, y, x + c, y + c)
            canvas.drawRoundRect(rect, r, r, paint)
        }
    }
}

/** Relatório do mês: o que foi feito e a comparação com o mês anterior. */
class MonthReportScreen(private var month: YearMonth) : Screen() {
    override val title = "Relatório do mês"
    override val page get() = month.year * 12 + month.monthValue

    override fun build(root: LinearLayout) {
        val now = YearMonth.from(fit.clock.now())
        root.row(bottom = 10) {
            val prev = button("←", Btn.SECONDARY, bottom = 0) { month = month.minusMonths(1); main.refreshTop(this@MonthReportScreen) }
            prev.layoutParams = LinearLayout.LayoutParams(dp(56), LinearLayout.LayoutParams.WRAP_CONTENT)
            val t = text("${Dates.monthName(month.monthValue)} ${month.year}", 18f, bold = true, bottom = 0, gravity = Gravity.CENTER)
            t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            val next = button("→", Btn.SECONDARY, bottom = 0, enabled = month < now) { month = month.plusMonths(1); main.refreshTop(this@MonthReportScreen) }
            next.layoutParams = LinearLayout.LayoutParams(dp(56), LinearLayout.LayoutParams.WRAP_CONTENT)
        }
        val r = fit.monthReport(month)
        val p = fit.monthReport(month.minusMonths(1))
        if (r.workouts == 0) {
            root.card {
                body("Nenhum treino concluído em ${Dates.monthName(month.monthValue).lowercase()} de ${month.year}.")
                if (p.workouts > 0) muted("No mês anterior: ${p.workouts} treino(s) e ${p.sets} séries.", 13f)
            }
            return
        }
        root.card {
            fun line(k: String, v: Int, prev: Int, unit: String = "") =
                kv(k, "$v$unit" + delta(v - prev), bottom = 4)
            line("Treinos", r.workouts, p.workouts)
            line("Dias treinados", r.activeDays, p.activeDays)
            line("Séries", r.sets, p.sets)
            kv("Volume (carga × repetições)", "${Fmt.num(r.volumeKg / 1000, 1)} t" + deltaPct(r.volumeKg, p.volumeKg), bottom = 4)
            kv("Tempo treinando", "${r.minutes / 60} h ${r.minutes % 60} min", bottom = 4)
            muted("Entre parênteses: diferença para o mês anterior.", 12f)
        }
        if (r.records.isNotEmpty()) {
            root.h2("Recordes do mês")
            root.card { r.records.take(8).forEach { kv(Dates.short(it.date), it.description.removePrefix("🏆 NOVO RECORDE — ").removePrefix("🏆 NOVO PR — "), bottom = 3) } }
        }
        if (r.muscleSets.isNotEmpty()) {
            root.h2("Séries por músculo (principais)")
            root.card {
                val max = r.muscleSets.first().second.toDouble()
                r.muscleSets.take(12).forEach { (m, n) ->
                    itemKv(m, n.toString(), bottom = 2)
                    bar(n / max, C.fact, height = 6, bottom = 6)
                }
            }
        }
        if (r.topExercises.isNotEmpty()) {
            root.h2("Exercícios mais feitos")
            root.card { r.topExercises.forEach { (n, s) -> itemKv(n, "$s séries", bottom = 3) } }
        }
    }

    private fun delta(d: Int) = if (d == 0) "" else " (${if (d > 0) "+" else ""}$d)"
    private fun deltaPct(a: Double, b: Double) = if (b <= 0.0) "" else " (${if (a >= b) "+" else ""}${Fmt.num((a - b) / b * 100, 0)}%)"
}

/** Todos os exercícios que já têm registro (inclusive importados), com o histórico de cada um. */
class AllExercisesScreen : Screen() {
    override val title = "Todos os exercícios"

    override fun build(root: LinearLayout) {
        val list = fit.loggedExercises()
        if (list.isEmpty()) { root.muted("Os exercícios aparecem aqui depois do primeiro treino concluído.", 14f); return }
        list.forEach { e ->
            root.card(bottom = 6, onClick = { fit.kb.exerciseOrNull(e.id)?.let { push(ExerciseHistoryScreen(it, fit.trendOf(e.id))) } }) {
                text(e.name, 15f, bold = true, bottom = 0)
                muted("${e.sessions} treino(s) · último em ${Dates.short(e.last)}", 12f)
            }
        }
    }
}

/** Dados: importar/exportar histórico (CSV) e cópia de segurança completa. */
class DataScreen : Screen() {
    override val title = "Importar e exportar"
    private var parsed: WorkoutCsv.Parsed? = null
    private val mapping = HashMap<String, ExerciseId>()
    private var busy = false

    override fun build(root: LinearLayout) {
        val p = parsed
        if (p != null) { importPreview(root, p); return }
        root.h2("Histórico de treinos (CSV)", top = 0)
        root.card {
            muted("Trazer treinos de outro app de academia ou de uma planilha: exporte lá em CSV e escolha o arquivo aqui. O app reconhece as colunas mais comuns (data, treino, exercício, carga, repetições, RPE).", 13f)
            button("📥  Escolher arquivo CSV", Btn.PRIMARY) {
                main.openDocument(arrayOf("text/csv", "text/comma-separated-values", "text/plain", "application/csv", "application/vnd.ms-excel")) { uri ->
                    val text = main.readText(uri)
                    if (text == null) { main.toast("Não foi possível ler o arquivo"); return@openDocument }
                    try {
                        parsed = fit.parseCsv(text); mapping.clear(); main.refreshTop(this@DataScreen)
                    } catch (e: IllegalArgumentException) { main.toast(e.message ?: "Arquivo não reconhecido") }
                }
            }
            button("📤  Exportar meu histórico (CSV)", Btn.SECONDARY) {
                main.createDocument("fitkingia-treinos-${fit.clock.now().toLocalDate()}.csv", "text/csv") { uri ->
                    main.toast(if (main.writeText(uri, fit.exportCsv())) "Histórico exportado" else "Não foi possível exportar")
                }
            }
        }
        root.h2("Cópia de segurança")
        root.card {
            muted("Tudo o que está no app (perfil, planos, treinos, medidas, registros) num arquivo. Guarde no Drive, no computador ou mande para você mesmo — e restaure num aparelho novo.", 13f)
            button("💾  Fazer cópia de segurança", Btn.PRIMARY) {
                main.createDocument("fitkingia-copia-${fit.clock.now().toLocalDate()}.json", "application/json") { uri ->
                    main.toast(if (main.writeText(uri, fit.exportJson())) "Cópia salva" else "Não foi possível salvar")
                }
            }
            button("♻️  Restaurar uma cópia", Btn.SECONDARY) {
                main.openDocument(arrayOf("application/json", "text/plain", "application/octet-stream")) { uri ->
                    val text = main.readText(uri) ?: run { main.toast("Não foi possível ler o arquivo"); return@openDocument }
                    main.confirm("Restaurar a cópia?", "Tudo o que está no app agora será trocado pelo conteúdo da cópia. Não dá para desfazer.", "Restaurar", danger = true) {
                        try {
                            val n = fit.restoreBackup(text)
                            main.reloadFit()
                            main.toast("Cópia restaurada ($n registros)")
                            main.setRoot(if (main.fit.hasProfile()) HomeScreen() else StartScreen())
                        } catch (e: IllegalArgumentException) { main.toast(e.message ?: "Arquivo inválido") }
                    }
                }
            }
            muted("Fotos de progresso não entram na cópia (ficam na pasta do app).", 12f)
        }
    }

    private fun importPreview(root: LinearLayout, p: WorkoutCsv.Parsed) {
        root.card {
            kv("Treinos no arquivo", p.workouts.size.toString())
            kv("Séries", p.sets.toString())
            if (p.workouts.isNotEmpty()) kv("Período", "${Dates.short(p.workouts.first().startedAt.toLocalDate())}/${p.workouts.first().startedAt.year} a ${Dates.short(p.workouts.last().startedAt.toLocalDate())}/${p.workouts.last().startedAt.year}")
            if (p.pounds) muted("Cargas em libras convertidas para kg.", 12f)
            if (p.skippedRows > 0) muted("${p.skippedRows} linha(s) sem data, exercício ou repetições ficaram de fora.", 12f)
        }
        val unresolved = p.unresolved
        if (unresolved.isNotEmpty()) {
            root.h2("Exercícios não reconhecidos")
            root.muted("Escolha o equivalente; os que ficarem sem escolha não entram.", 13f)
            unresolved.forEach { n ->
                root.card(bottom = 6) {
                    row(bottom = 0) {
                        val c = column(bottom = 0) {
                            text(n, 14f, bold = true, bottom = 0)
                            mapping[n]?.let { text("→ ${fit.kb.exerciseOrNull(it)?.name}", 13f, C.success, bottom = 0) }
                        }
                        c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        val b = button("Escolher", Btn.SECONDARY, bottom = 0) { push(ExercisePickerScreen("“$n”") { id -> mapping[n] = id }) }
                        b.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    }
                }
            }
        }
        val recognized = p.names.filterValues { it != null }
        if (recognized.isNotEmpty()) {
            root.h2("Reconhecidos")
            root.card { recognized.entries.take(30).forEach { (n, id) -> stacked(n, "→ " + (fit.kb.exerciseOrNull(id!!)?.name ?: "?"), bottom = 4) } }
        }
        root.button(if (busy) "Importando…" else "Importar treinos", enabled = !busy) {
            busy = true; refresh()
            main.background({ fit.importCsv(p, mapping) }) { r ->
                busy = false
                r.onSuccess { res ->
                    main.toast("${res.workouts} treino(s) e ${res.sets} série(s) importados" + if (res.duplicates > 0) " · ${res.duplicates} já existiam" else "")
                    parsed = null
                    main.refreshTop(this)
                }.onFailure { main.toast(it.message ?: "Não foi possível importar"); refresh() }
            }
        }
        root.button("Cancelar", Btn.GHOST) { parsed = null; main.refreshTop(this) }
        root.muted("Importar o mesmo arquivo de novo não duplica treinos. Recordes antigos não são recalculados.", 12f)
    }
}

/** Cronômetro de intervalos: EMOM, Tabata, AMRAP e intervalos livres, com aviso sonoro nas trocas. */
class IntervalTimerScreen : Screen() {
    override val title = "Cronômetro de intervalos"
    override val keepScreenOn get() = running
    private var config = IntervalTimer.Config.default(IntervalTimer.Kind.TABATA)
    private var running = false
    private var paused = false
    private var startedAt = 0L
    private var pausedElapsed = 0L
    private var lastPhase = -1
    private var phases = IntervalTimer.phases(config)
    private var big: android.widget.TextView? = null
    private var sub: android.widget.TextView? = null
    private val tick = Runnable { onTick() }
    private var tone: ToneGenerator? = null

    override fun build(root: LinearLayout) {
        if (!running) setup(root) else live(root)
    }

    private fun setup(root: LinearLayout) {
        root.chips(IntervalTimer.Kind.values().map { it to it.label }, { it == config.kind }) { config = IntervalTimer.Config.default(it); refresh() }
        root.muted(config.kind.hint, 13f)
        when (config.kind) {
            IntervalTimer.Kind.AMRAP -> {
                root.label("Tempo total")
                root.stepper("${config.workSeconds / 60}", "min", steps = listOf(
                    "−1" to { config = config.copy(workSeconds = (config.workSeconds - 60).coerceAtLeast(60)); refresh() },
                    "+1" to { config = config.copy(workSeconds = (config.workSeconds + 60).coerceAtMost(90 * 60)); refresh() },
                ))
            }
            IntervalTimer.Kind.EMOM -> {
                root.label("Minutos")
                root.stepper(config.rounds.toString(), "", steps = listOf(
                    "−1" to { config = config.copy(rounds = (config.rounds - 1).coerceAtLeast(1)); refresh() },
                    "+1" to { config = config.copy(rounds = (config.rounds + 1).coerceAtMost(60)); refresh() },
                ))
            }
            else -> {
                root.label("Rodadas")
                root.stepper(config.rounds.toString(), "", steps = listOf(
                    "−1" to { config = config.copy(rounds = (config.rounds - 1).coerceAtLeast(1)); refresh() },
                    "+1" to { config = config.copy(rounds = (config.rounds + 1).coerceAtMost(50)); refresh() },
                ))
                root.label("Trabalho")
                root.stepper("${config.workSeconds}", "s", steps = listOf(
                    "−5" to { config = config.copy(workSeconds = (config.workSeconds - 5).coerceAtLeast(5)); refresh() },
                    "+5" to { config = config.copy(workSeconds = (config.workSeconds + 5).coerceAtMost(600)); refresh() },
                ))
                root.label("Descanso")
                root.stepper("${config.restSeconds}", "s", steps = listOf(
                    "−5" to { config = config.copy(restSeconds = (config.restSeconds - 5).coerceAtLeast(0)); refresh() },
                    "+5" to { config = config.copy(restSeconds = (config.restSeconds + 5).coerceAtMost(600)); refresh() },
                ))
            }
        }
        val total = IntervalTimer.totalSeconds(config)
        root.muted("Total: ${Dates.mmss(total)} (com ${config.prepSeconds} s para se preparar)", 13f)
        root.button("▶  Começar") { start() }
    }

    private fun live(root: LinearLayout) {
        val s = IntervalTimer.stateAt(phases, elapsed())
        val p = s.phase
        root.card(color = if (p?.work == true) C.accentDark else C.surface, stroke = if (p?.work == true) C.accent else C.fact) {
            text(p?.label ?: "Fim", 22f, bold = true, gravity = Gravity.CENTER, bottom = 2)
            big = text(if (s.finished) "✓" else Dates.mmss(s.leftSeconds), 64f, bold = true, gravity = Gravity.CENTER, bottom = 0)
            sub = text(subtitle(s), 14f, C.muted, gravity = Gravity.CENTER, bottom = 4)
        }
        if (s.finished) {
            root.button("De novo") { start() }
            root.button("Ajustar", Btn.SECONDARY) { stop(); refresh() }
            return
        }
        root.buttonRow(
            Triple(if (paused) "▶ Continuar" else "⏸ Pausar", Btn.PRIMARY) { togglePause() },
            Triple("■ Parar", Btn.SECONDARY) { stop(); refresh() },
        )
    }

    private fun subtitle(s: IntervalTimer.State): String {
        val p = s.phase ?: return "Bom trabalho!"
        val rounds = when (config.kind) { IntervalTimer.Kind.AMRAP -> null; else -> config.rounds }
        return listOfNotNull(rounds?.takeIf { p.round > 0 }?.let { "Rodada ${p.round} de $it" }, "falta ${Dates.mmss(s.totalLeftSeconds)} no total",
            if (paused) "pausado" else null).joinToString(" · ")
    }

    private fun elapsed(): Long = if (paused || !running) pausedElapsed else SystemClock.elapsedRealtime() - startedAt

    private fun start() {
        phases = IntervalTimer.phases(config)
        running = true; paused = false; pausedElapsed = 0; lastPhase = 0
        startedAt = SystemClock.elapsedRealtime()
        main.refreshTop(this)
        schedule()
    }

    private fun togglePause() {
        if (paused) { startedAt = SystemClock.elapsedRealtime() - pausedElapsed; paused = false; schedule() }
        else { pausedElapsed = elapsed(); paused = true; main.mainHandler.removeCallbacks(tick) }
        refresh()
    }

    private fun stop() {
        running = false; paused = false
        main.mainHandler.removeCallbacks(tick)
    }

    private fun schedule() {
        main.mainHandler.removeCallbacks(tick)
        if (running && !paused) main.mainHandler.postDelayed(tick, 200)
    }

    private fun onTick() {
        if (!running || paused) return
        val s = IntervalTimer.stateAt(phases, elapsed())
        if (s.index != lastPhase) {
            lastPhase = s.index
            beep(if (s.finished) 3 else 1)
            if (main.current === this) refresh()
            if (s.finished) { main.mainHandler.removeCallbacks(tick); return }
        } else {
            big?.text = Dates.mmss(s.leftSeconds)
            sub?.text = subtitle(s)
            if (s.leftSeconds in 1..3 && (elapsed() % 1000) < 200) beep(0)
        }
        schedule()
    }

    /** 0 = contagem (curto), 1 = troca de fase, 3 = fim. */
    private fun beep(kind: Int) {
        try {
            val t = tone ?: ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80).also { tone = it }
            t.startTone(if (kind == 0) ToneGenerator.TONE_PROP_BEEP else ToneGenerator.TONE_PROP_BEEP2, if (kind == 3) 900 else if (kind == 1) 400 else 120)
        } catch (_: Exception) {}
    }

    override fun onBack(): Boolean {
        if (running) { stop(); refresh(); return true }
        return false
    }

    override fun onLeave() {
        stop()
        tone?.release(); tone = null
    }
}

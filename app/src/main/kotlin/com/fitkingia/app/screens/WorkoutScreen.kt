package com.fitkingia.app.screens

import android.content.Context
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.SystemClock
import android.os.Vibrator
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.fitkingia.app.Screen
import com.fitkingia.app.figure.exerciseFigureToggle
import com.fitkingia.app.ui.*
import com.fitkingia.appcore.ActiveWorkout
import com.fitkingia.appcore.Perceived
import com.fitkingia.appcore.RestTimer
import com.fitkingia.appcore.WorkoutDisplay
import com.fitkingia.appcore.WorkoutFlow
import com.fitkingia.appcore.WorkoutSummary
import com.fitkingia.core.model.ExerciseId
import com.fitkingia.core.model.Fmt
import com.fitkingia.core.model.LoadType
import com.fitkingia.core.model.SlotRole
import com.fitkingia.core.program.PlannedExercise
import com.fitkingia.core.progression.ProgressionAction

/**
 * Execução do treino: carga sugerida pelo histórico, aquecimento, anilhas, registro de cada
 * série por toques (carga, repetições, RIR), cronômetro de descanso e resumo com PRs.
 */
class WorkoutScreen(private var w: ActiveWorkout) : Screen() {
    override val title get() = w.session.name
    override val keepScreenOn = true

    private var index = -1
    private var finishing = false
    private var perceived: Perceived? = null
    private val load = HashMap<ExerciseId, Double>()
    private val reps = HashMap<ExerciseId, Int>()
    private val rir = HashMap<ExerciseId, Int>()
    /** Iniciantes começam com a ilustração aberta; os outros, fechada (só nesta tela, como o aquecimento). */
    private var figureByDefault: Boolean? = null
    /** Exercícios em que a pessoa inverteu o padrão (abriu ou escondeu a ilustração). */
    private val figureToggled = HashSet<ExerciseId>()

    /** Descanso pelo horário de término: continua certo com a tela coberta (ex.: "Como fazer"). */
    private val rest = RestTimer()
    private var restRing: RestRing? = null
    private val tick = Runnable { onTick() }
    override val page get() = if (finishing) Int.MAX_VALUE else index

    override fun build(root: LinearLayout) {
        w = fit.activeWorkout()?.takeIf { it.id == w.id } ?: w
        val exercises = w.session.exercises
        if (exercises.isEmpty()) { root.body("Sessão sem exercícios."); return }
        if (index < 0) index = exercises.indexOfFirst { e -> setsDone(e.exercise.id) < e.sets }.let { if (it < 0) exercises.lastIndex else it }
        index = index.coerceIn(0, exercises.lastIndex)

        val totalSets = exercises.sumOf { it.sets }
        val doneSets = exercises.sumOf { setsDone(it.exercise.id).coerceAtMost(it.sets) }
        root.row(bottom = 6) {
            val t = text("$doneSets de $totalSets séries", 14f, bold = true, bottom = 0)
            t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            text("começou às ${Dates.time(w.startedAt)}", 13f, C.muted, bottom = 0)
        }
        root.bar(doneSets.toDouble() / totalSets, C.success, height = 8, bottom = 14)

        if (finishing) { finishPanel(root); return }

        val pe = exercises[index]
        exerciseCard(root, pe, exercises.size)
        root.buttonRow(
            Triple("← Anterior", Btn.SECONDARY) { if (index > 0) { index--; main.refreshTop(this) } },
            Triple("⇄ Trocar", Btn.SECONDARY) { push(SwapScreen(null, pe, null, workoutId = w.id)) },
            Triple("Próximo →", Btn.SECONDARY) { if (index < exercises.lastIndex) { index++; main.refreshTop(this) } },
        )
        root.button("Finalizar treino", if (doneSets >= totalSets) Btn.PRIMARY else Btn.GHOST) { finishing = true; main.refreshTop(this) }

        root.section("Sessão", top = 8)
        root.listCard {
            exercises.forEachIndexed { i, e ->
                if (i > 0) hairline(62)
                val done = setsDone(e.exercise.id)
                val r = exerciseRow(this, e.exercise, "${i + 1}. ${e.exercise.name}", detail = setsText(e.sets, e.prescription.target) + (e.superset?.let { " · bi-set $it" } ?: ""),
                    thumbDp = 46, titleColor = if (i == index) C.accent else C.text, trailing = {
                        if (done >= e.sets) trailingText("✅", size = 16f) else trailingText("$done/${e.sets}", C.muted, 13f, bold = true)
                    }) { index = i; main.refreshTop(this@WorkoutScreen) }
                if (i == index) r.isSelected = true
            }
        }
        if (com.fitkingia.appcore.PlanText.noteLines(w.session.notes).isNotEmpty()) root.card { dayNotes(w.session.notes) }
    }

    private fun exerciseCard(root: LinearLayout, pe: PlannedExercise, count: Int) {
        val ex = pe.exercise
        val p = pe.prescription
        val id = ex.id
        val logged = w.sets.filter { it.exerciseId == id && !it.warmup }
        val suggestion = fit.suggestion(pe)
        val timed = ex.timed
        val step = fit.loadStep(ex)
        val loaded = ex.loadType != LoadType.BODYWEIGHT && ex.loadType != LoadType.BAND
        // Ao retomar um treino, continua de onde parou (última série registrada).
        if (id !in load) load[id] = logged.lastOrNull()?.loadKg ?: suggestion.suggestedLoadKg ?: fit.lastLog(id)?.workingLoad ?: fit.defaultLoad(ex)
        if (id !in reps) reps[id] = logged.lastOrNull()?.reps
            ?: if (timed) p.holdSeconds?.first ?: 30 else suggestion.repTargets.getOrNull(logged.size) ?: p.reps.last
        if (id !in rir) rir[id] = p.rir

        root.row(bottom = 8, gravity = android.view.Gravity.CENTER_VERTICAL) {
            thumb(this, ex, 72)
            val c = column(bottom = 0) {
                text("EXERCÍCIO ${index + 1} DE $count · ${pe.role.label.uppercase()}", 11f, C.muted, bold = true, bottom = 2)
                text(ex.name, 20f, bold = true, bottom = 4, maxLines = 3)
                badge("${setsText(pe.sets, p.target)} · RIR ${p.rir} · ${Dates.mmss(pe.restSeconds)}", C.accent, bottom = 0)
            }
            c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(14) }
        }
        root.exerciseFigureToggle(ex, figureShown(id)) { if (!figureToggled.add(id)) figureToggled.remove(id); refresh() }
        pe.superset?.let { letter ->
            val mates = WorkoutFlow.block(w.session.exercises, index).filter { it != index }.map { w.session.exercises[it].exercise.name }
            if (mates.isNotEmpty()) root.badge("Bi-set $letter · alterne com ${mates.joinToString()} · descanso no fim da volta", C.ai)
        }
        pe.note?.let { root.muted(it, 13f) }
        // Séries: feitas (com ✕ para apagar), a atual e as que faltam.
        val n = logged.size + 1
        root.listCard {
            val rows = maxOf(pe.sets, n)
            for (k in 1..rows) {
                if (k > 1) hairline(0)
                val s = logged.getOrNull(k - 1)
                when {
                    s != null -> {
                        val what = (if (timed) "${s.reps} s" else (if (s.loadKg > 0 || loaded) "${Fmt.kg(s.loadKg)} × ${s.reps}" else repetitions(s.reps))) +
                            (s.rir?.let { " · RIR $it" } ?: "")
                        listRow("Série $k: $what", null, leading = { addView(context.circle("✓", tint(C.success, 60), C.success, 30, 14f)) },
                            trailing = { iconButton("✕", "Apagar série $k", 32, C.muted, android.graphics.Color.TRANSPARENT) { fit.undoSet(s.id); refresh() } }, padV = 6)
                    }
                    k == n -> listRow(if (k > pe.sets) "Série extra ($k)" else "Série $k — agora", null, titleColor = C.accent,
                        leading = { addView(context.circle("$k", C.accent, C.onAccent, 30, 13f)) }, padV = 6)
                    else -> listRow("Série $k", "alvo ${p.target}", titleColor = C.muted,
                        leading = { addView(context.circle("$k", C.surface2, C.muted, 30, 13f)) }, padV = 6)
                }
            }
        }

        root.card(stroke = C.accent) {
            label(if (logged.size >= pe.sets) "Série extra ($n)" else "Série $n de ${pe.sets}")
            text("🟢 ${suggestion.message}", 13f, bottom = 2)
            suggestion.pattern?.let { muted(it, 12f) }
            fit.lastLog(id)?.let { l ->
                muted("Última vez (${Dates.short(l.date)}): " + l.sets.joinToString(" · ") { s ->
                    if (timed) "${s.reps} s" else if (s.loadKg > 0) "${Fmt.num(s.loadKg, 2)}×${s.reps}" else repetitions(s.reps)
                }, 12f)
            }
            space(4)
            if (!timed) {
                muted(if (loaded) "Carga" else "Carga extra (colete, mochila…)", 12f)
                val l = load.getValue(id)
                stepper(Fmt.num(l, 2), "kg", steps = listOf(
                    "−5" to { load[id] = (l - 5).coerceAtLeast(0.0); refresh() },
                    "−${Fmt.num(step, 2)}" to { load[id] = (l - step).coerceAtLeast(0.0); refresh() },
                    "+${Fmt.num(step, 2)}" to { load[id] = l + step; refresh() },
                    "+5" to { load[id] = l + 5; refresh() },
                ))
            }
            muted(if (timed) "Tempo (segundos)" else "Repetições", 12f)
            val r = reps.getValue(id)
            val d = if (timed) 5 else 1
            stepper(r.toString(), if (timed) "s" else repetitionsUnit(r), steps = listOf(
                "−$d" to { reps[id] = (r - d).coerceAtLeast(0); refresh() },
                "+$d" to { reps[id] = r + d; refresh() },
            ))
            muted("Quantas repetições ainda sobravam? (RIR)", 12f)
            chips((0..5).map { it to if (it == 5) "5+" else it.toString() }, { it == rir[id] }, small = true) { rir[id] = it; refresh() }
            button("✓  Registrar série $n") {
                fit.logSet(w.id, id, n, if (timed) 0.0 else load.getValue(id), reps.getValue(id), rir[id])
                val next = suggestion.repTargets.getOrNull(n)
                if (next != null && !timed) reps[id] = next
                val exercises = w.session.exercises
                // Supersérie: vai para o próximo do bloco; o descanso só vem no fim da volta.
                val flow = WorkoutFlow.afterSet(exercises, index) { j -> setsDone(exercises[j].exercise.id) + if (j == index) 1 else 0 }
                if (flow.rest) startRest(WorkoutFlow.restAfter(exercises, index)) else stopRest()
                if (flow.index != index) {
                    index = flow.index
                    main.toast("Agora: ${exercises[index].exercise.name}")
                    main.refreshTop(this@WorkoutScreen)
                    return@button
                }
                if (n >= pe.sets && index < exercises.lastIndex) main.toast("Exercício concluído ✅ — toque em Próximo")
                refresh()
            }
        }
        if (pe.role == SlotRole.MAIN && loaded && !timed) root.collapsible("Aquecimento", "Séries leves antes das válidas") {
            fit.warmup(pe, load.getValue(id)).forEach { s -> kv("${if (s.loadKg > 0) Fmt.kg(s.loadKg) else "leve"} × ${s.reps}", s.note) }
        }
        val machine = fit.exerciseNote(id)
        root.menuGroup {
            menuItem("📝", machine ?: "Anotar ajuste do aparelho", if (machine != null) "Ajuste do aparelho · toque para mudar" else "Banco, altura, pegada…", C.muted) { editNote(id, ex.name, machine) }
            menuItem("ℹ️", "Como fazer e por quê", "Passo a passo, cuidados e a regra por trás", C.fact) { push(ExerciseScreen(null, pe)) }
        }
    }

    /** Ajuste do aparelho (banco no furo 4, pino 7…): fica guardado e aparece toda vez. */
    private fun editNote(id: ExerciseId, name: String, current: String?) {
        var text = current.orEmpty()
        main.sheet("Anotação — $name") { close ->
            muted("Aparece aqui e no histórico do exercício, em todos os treinos.")
            input(text, "Ex.: banco no furo 4, pegada fechada") { text = it }
            button("Salvar") { fit.setExerciseNote(id, text.ifBlank { null }); close(); refresh() }
            if (current != null) button("Apagar anotação", Btn.GHOST) { fit.setExerciseNote(id, null); close(); refresh() }
        }
    }

    private fun finishPanel(root: LinearLayout) {
        root.h2("Como foi o treino?", top = 0)
        root.chips(Perceived.values().map { it to it.label }, { it == perceived }) { perceived = it; refresh() }
        val total = w.sets.count { !it.warmup }
        root.muted("$total série(s) registrada(s).")
        if (total == 0) root.card(stroke = C.warning) { body("Nenhuma série registrada. Se quiser, descarte o treino em vez de concluir.") }
        root.button("Concluir treino", enabled = total > 0) {
            stopRest()
            val summary = fit.finishWorkout(w.id, perceived)
            main.setRoot(HomeScreen())
            main.push(WorkoutSummaryScreen(summary))
        }
        root.button("Voltar ao treino", Btn.SECONDARY) { finishing = false; refresh() }
        root.button("Descartar treino", Btn.DANGER) {
            main.confirm("Descartar treino?", "As séries registradas neste treino serão apagadas.", "Descartar", danger = true) {
                stopRest(); fit.discardWorkout(w.id); main.setRoot(HomeScreen())
            }
        }
    }

    override fun footer(root: LinearLayout) {
        restRing = null
        if (!rest.active) return
        // Toda vez que a tela é desenhada com descanso em andamento, o próximo tique fica agendado
        // (inclusive ao voltar de outra tela); se ele acabou enquanto ela estava coberta, avisa já.
        scheduleTick()
        val left = rest.left(now())
        if (left <= 0) return
        root.card(bottom = 6, color = C.surface2, stroke = C.fact) {
            restRing = restTimer(left, rest.total)
            buttonRow(
                Triple("−15 s", Btn.SECONDARY) { adjustRest(-15) },
                Triple("+15 s", Btn.SECONDARY) { adjustRest(15) },
                Triple("Pular", Btn.GHOST) { stopRest(); refresh() },
                bottom = 2,
            )
        }
    }

    private fun now() = SystemClock.elapsedRealtime()

    private fun figureShown(id: ExerciseId): Boolean {
        val byDefault = figureByDefault ?: WorkoutDisplay.figureOpenByDefault(fit.profile()?.experience).also { figureByDefault = it }
        return byDefault != (id in figureToggled)
    }

    private fun startRest(seconds: Int) {
        stopRest()
        rest.start(seconds, now())
        scheduleTick()
    }

    private fun stopRest() {
        main.mainHandler.removeCallbacks(tick)
        rest.stop()
        restRing = null
    }

    private fun adjustRest(seconds: Int) {
        rest.adjust(seconds, now())
        updateRest()
        scheduleTick()
    }

    /** Próximo tique na virada do segundo (calculado do relógio: refresh no meio não atrasa o descanso). */
    private fun scheduleTick() {
        main.mainHandler.removeCallbacks(tick)
        if (rest.active) main.mainHandler.postDelayed(tick, rest.nextTickIn(now()))
    }

    private fun updateRest() {
        restRing?.set(rest.left(now()), rest.total)
    }

    private fun onTick() {
        if (!rest.active) return
        if (rest.finished(now())) {
            // Toca e vibra mesmo com outra tela por cima (ex.: lendo "Como fazer" no descanso).
            stopRest()
            alert()
            if (main.current === this) refresh()
            return
        }
        if (main.current === this) updateRest()
        scheduleTick()
    }

    private fun alert() {
        try {
            @Suppress("DEPRECATION")
            (main.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(longArrayOf(0, 300, 150, 300), -1)
        } catch (_: Exception) {}
        try {
            val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
            main.mainHandler.postDelayed({ tone.release() }, 800)
        } catch (_: Exception) {}
        main.toast("Descanso terminado — próxima série!")
    }

    private fun setsDone(id: ExerciseId) = w.sets.count { it.exerciseId == id && !it.warmup }

    override fun onBack(): Boolean {
        if (finishing) { finishing = false; refresh(); return true }
        main.sheet("Sair do treino?") { close ->
            muted("O treino fica salvo e você pode retomar pela tela Hoje.")
            button("Continuar treinando") { close() }
            button("Sair e retomar depois", Btn.SECONDARY) { close(); stopRest(); main.setRoot(HomeScreen()) }
        }
        return true
    }

    /** Saiu de vez (voltar, nova raiz, Activity destruída). Coberta por outra tela, o descanso segue. */
    override fun onLeave() {
        main.mainHandler.removeCallbacks(tick)
    }
}

/** "1 repetição", "8 repetições". */
internal fun repetitions(n: Int) = "$n ${repetitionsUnit(n)}"
internal fun repetitionsUnit(n: Int) = if (n == 1) "repetição" else "repetições"

/** Resumo depois do treino: PRs, XP, volume. */
class WorkoutSummaryScreen(private val s: WorkoutSummary) : Screen() {
    override val title = "Treino concluído"

    override fun build(root: LinearLayout) {
        root.hero("🏁", 48f)
        root.h1("Mandou bem!")
        root.card {
            kv("Duração", "${s.minutes} min")
            kv("Séries", s.setsDone.toString())
            kv("Volume", "${Fmt.int(s.volumeKg.toInt())} kg")
            kvCount("XP ganho", s.xpGained, C.ai) { "+$it" }
        }
        if (s.levelAfter > s.levelBefore) root.card(stroke = C.ai) { h3("⬆️ Subiu para o nível ${s.levelAfter}!") }
        if (s.weekCompleted) root.card(stroke = C.success) { h3("📅 Semana completa! Todos os treinos planejados foram feitos.") }
        if (s.records.isNotEmpty()) {
            root.h2("Recordes pessoais")
            root.card(stroke = C.warning) { hero("🏆", 36f, delay = 520); s.records.forEach { body(it.description) } }
        }
        root.h2("O que você fez")
        root.card { s.perExercise.forEach { (n, sets) -> kv(n, sets) } }
        root.muted("As próximas sugestões de carga usam estes registros (dupla progressão).")
        root.button("Voltar ao início") { main.setRoot(HomeScreen()) }
        root.celebrate()
    }
}

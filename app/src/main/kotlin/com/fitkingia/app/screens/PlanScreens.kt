package com.fitkingia.app.screens

import android.view.Gravity
import android.widget.LinearLayout
import android.widget.TextView
import com.fitkingia.app.Screen
import com.fitkingia.app.figure.exerciseFigureCard
import com.fitkingia.app.ui.*
import com.fitkingia.appcore.*
import com.fitkingia.core.knowledge.Exercise
import com.fitkingia.core.model.*
import com.fitkingia.core.program.ptCapitalized
import java.time.DayOfWeek

/** Onde o plano editado vai parar: os meus treinos ou o plano de um aluno (modo personal). */
sealed class PlanTarget {
    object Mine : PlanTarget()
    data class Student(val studentId: Long, val planId: Long?) : PlanTarget()
}

/** "8–12" (ou "20–45 s" para exercício em tempo). */
internal fun PlanItem.target(ex: Exercise?): String =
    if (ex?.timed == true) "${holdMin ?: 20}–${holdMax ?: holdMin ?: 45} s" else if (repsMin == repsMax) "$repsMin" else "$repsMin–$repsMax"

/** "3 × 8–12 · RIR 2 · 1:30" (e o bloco da supersérie). */
internal fun PlanItem.summary(ex: Exercise?): String = "$sets × ${target(ex)} · RIR $rir · ${Dates.mmss(restSeconds)}"

/** Curto para listas: "3 × 8–12 · descanso 1:30 · bi-set A". */
internal fun PlanItem.short(ex: Exercise?): String = listOfNotNull(
    "$sets × ${target(ex)}", "descanso ${Dates.mmss(restSeconds)}", if (rir == 0) "até a falha" else null, superset?.let { "bi-set $it" },
).joinToString(" · ")

/** Troca o exercício do app mantendo séries, repetições e o nome da ficha. */
internal fun PlanItem.switchTo(n: Exercise) {
    exerciseId = n.id
    if (n.timed) { holdMin = holdMin ?: 20; holdMax = holdMax ?: 45 } else { holdMin = null; holdMax = null }
}

internal fun dayShort(d: DayOfWeek?) = d?.ptCapitalized()?.take(3) ?: "Livre"

/** Como começar um plano: colando o texto, montando do zero pelo catálogo ou de um modelo. */
class NewPlanScreen(private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title = "Novo plano"

    override fun build(root: LinearLayout) {
        root.menuGroup {
            menuItem("📋", "Colar o treino em texto", "Do WhatsApp, de uma nota ou do personal, do jeito que estiver") { push(PastePlanScreen(target = target)) }
            menuItem("✍️", "Montar do zero", "Escolha os exercícios por grupo muscular, com figura", C.success) {
                push(PlanEditorScreen(PlanDraft(name = "Meu treino").also { it.days += PlanDay("d1", "Treino A") }, target))
            }
            menuItem("📚", "Começar de um modelo", "ABC, superior/inferior, glúteos, em casa…", C.fact) { push(TemplatesScreen(target)) }
            if (target == PlanTarget.Mine) menuItem("📥", "Importar histórico de outro app", "Arquivo CSV com cargas e repetições", C.muted) { push(DataScreen()) }
        }
    }
}

/** "Meus treinos": os planos salvos, qual está ativo e o que fazer com cada um. */
class PlansScreen : Screen() {
    override val title = "Meus treinos"

    override fun build(root: LinearLayout) {
        val plans = fit.plans()
        root.buttonRow(
            Triple("＋ Novo plano", Btn.PRIMARY) { push(NewPlanScreen()) },
            Triple("📥 Receber", Btn.SECONDARY) { push(PastePlanScreen()) },
            bottom = 14,
        )
        if (plans.isEmpty()) {
            root.card { body("Nenhum plano ainda. Monte o seu, cole o do personal ou comece de um modelo.") }
            return
        }
        for (p in plans) {
            root.card(stroke = if (p.active) C.accent else null) {
                listRow(p.name, "${p.sessions} treino(s) · ${p.exercises} exercícios · ${p.meta.source.label}${p.meta.author?.let { " · de $it" } ?: ""}",
                    leading = { addView(context.circle(p.name.trim().take(1).uppercase().ifBlank { "•" }, tint(if (p.active) C.accent else C.fact, 50), if (p.active) C.accent else C.fact, 44, 18f)) },
                    trailing = { if (p.active) badge("Em uso", C.accent, bottom = 0) }, padV = 0)
                space(10)
                val actions = ArrayList<Triple<String, Btn, () -> Unit>>()
                actions += Triple("✏️ Editar", Btn.SECONDARY) { fit.planDraft(p.id)?.let { push(PlanEditorScreen(it)) } }
                actions += Triple("📤 Enviar", Btn.SECONDARY) { fit.planDraft(p.id)?.let { d -> main.shareText("Treino ${d.name}", fit.planShareMessage(d)) } }
                if (!p.active) actions += Triple("Usar este", Btn.PRIMARY) { fit.activatePlan(p.id); main.toast("${p.name} em uso"); refresh() }
                buttonRow(*actions.toTypedArray(), bottom = 2)
                if (!p.active || plans.size == 1) {
                    val t = text("Apagar plano", 13f, C.danger, bottom = 0, gravity = Gravity.CENTER)
                    t.setPadding(0, dp(8), 0, dp(4))
                    t.isClickable = true
                    t.setOnClickListener {
                        val msg = if (p.active) "Sem plano, a tela Hoje fica vazia até você montar ou receber outro. Os treinos feitos continuam no histórico."
                        else "Os treinos já feitos continuam no histórico."
                        main.confirm("Apagar ${p.name}?", msg, "Apagar", danger = true) { fit.deletePlan(p.id); refresh() }
                    }
                }
            }
        }
        root.muted("O app segue o plano em uso como ele é: sugere cargas, adapta o dia quando você pede e não troca seus exercícios sozinho.", 12f)
    }
}

/**
 * Editor de plano: nome, dias (segure e arraste para mudar a ordem; toque para editar os exercícios do dia),
 * observações e a análise do plano (tempo por dia, volume semanal, avisos), sem mudar nada.
 */
class PlanEditorScreen(private val draft: PlanDraft, private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title get() = if (target is PlanTarget.Student) "Plano do aluno" else if (draft.programId == null) "Novo plano" else "Editar plano"
    private var dirty = draft.programId == null

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        root.input(draft.name, "Nome do plano (ex.: ABC da academia)") { draft.name = it; dirty = true }
        val conv = fit.previewPlan(draft)
        val sessions = conv.program.sessions.associateBy { it.key }
        root.section("Dias de treino", top = 6)
        if (draft.days.size > 1) root.muted("Segure e arraste para mudar a ordem. Toque no dia para editar os exercícios.", 12f)
        val list = DragList(root.context) { f, t -> draft.days.add(t, draft.days.removeAt(f)); dirty = true; refresh() }
        draft.days.forEachIndexed { di, day ->
            val name = day.name.ifBlank { "Treino" }
            val handle = DragList.handle(root.context, name)
            val s = sessions[day.key]
            val item = PressableLayout(root.context)
            item.orientation = LinearLayout.HORIZONTAL
            item.setGravity(Gravity.CENTER_VERTICAL)
            item.setPadding(dp(14), dp(14), dp(4), dp(14))
            val r = dp(20).toFloat()
            item.background = ripple(rounded(C.surface, r), r)
            item.addView(item.context.circle(('A' + di).toString(), tint(C.accent, 50), C.accent, 44, 17f),
                LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(14) })
            val col = LinearLayout(root.context)
            col.orientation = LinearLayout.VERTICAL
            col.text(name, 16f, bold = true, bottom = 2, maxLines = 2)
            col.text(listOfNotNull(day.day?.let { dayShort(it) }, if (day.items.size == 1) "1 exercício" else "${day.items.size} exercícios",
                s?.let { "~${it.estimatedMinutes} min" }).joinToString(" · "), 13f, C.muted, bottom = 2)
            val names = day.items.mapNotNull { it.label?.takeIf { l -> l.isNotBlank() } ?: kb.exerciseOrNull(it.exerciseId)?.name }
            if (names.isNotEmpty()) col.text(names.joinToString(" · "), 12f, C.muted, bottom = 0, maxLines = 2)
            item.addView(col, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            if (draft.days.size > 1) item.addView(handle) else item.addView(TextView(root.context).apply { text = "›"; setTextColor(C.muted); textSize = 22f; setPadding(dp(8), 0, dp(10), 0) })
            item.isClickable = true
            item.contentDescription = "$name, ${day.items.size} exercícios. Toque para editar"
            item.setOnClickListener { Motion.noteTap(it); push(PlanDayScreen(draft, di) { dirty = true }) }
            list.addItem(item, handle.takeIf { draft.days.size > 1 }, name)
        }
        root.add(list, bottom = 4)
        if (draft.days.isEmpty()) root.card { muted("Nenhum dia ainda.", 14f) }
        root.button("＋  Adicionar dia de treino", Btn.SECONDARY) {
            val letter = ('A' + draft.days.size).toString()
            draft.days += PlanDay(draft.newDayKey(), "Treino $letter")
            dirty = true
            push(PlanDayScreen(draft, draft.days.lastIndex) { dirty = true })
        }
        root.collapsible("Observações do plano", draft.notes?.takeIf { it.isNotBlank() }?.replace("\n", " ")?.take(60) ?: "Aparecem no Por quê", bottom = 10) {
            input(draft.notes.orEmpty(), "Ex.: progressão de carga quando fizer o topo das repetições", lines = 2) { draft.notes = it.ifBlank { null }; dirty = true }
        }
        if (draft.exerciseCount > 0) {
            val w = conv.program.warnings.size
            root.collapsible("Análise do plano", if (w == 0) "Volume e tempo dentro das faixas" else if (w == 1) "1 aviso — toque para ver" else "$w avisos — toque para ver") {
                muted("O app não muda nada: só compara com as faixas de volume das regras e com o seu tempo.", 12f)
                conv.program.warnings.forEach { explanation(it, 13f) }
                if (w == 0) explanation(com.fitkingia.core.explain.Explanation.rule("Volume semanal dentro das faixas para os músculos acompanhados e treinos dentro do tempo informado."), 13f)
                if (conv.skipped > 0) muted("${conv.skipped} exercício(s) não existem mais no banco e ficam de fora.", 12f)
                label("Séries por semana, por músculo")
                kb.trackedMuscles.forEach { m ->
                    val v = conv.program.weeklyVolume[m.id] ?: 0.0
                    val t = conv.program.volumeTargets[m.id]
                    val color = when {
                        t == null -> C.text
                        v + 1e-9 < t.min -> C.warning
                        v > t.max + 1e-9 -> C.warning
                        else -> C.success
                    }
                    itemKv(m.name, "${Fmt.num(v)}${t?.let { " (${Fmt.num(it.min)}–${Fmt.num(it.max)})" } ?: ""}", color, bottom = 2)
                }
            }
        }
    }

    override fun footer(root: LinearLayout) {
        val label = when (target) {
            is PlanTarget.Student -> "Salvar plano do aluno"
            else -> if (draft.programId == null) "Salvar e usar este plano" else "Salvar alterações"
        }
        root.button(label, enabled = draft.exerciseCount > 0) { save() }
    }

    private fun save() {
        if (saveDraft(draft, target)) dirty = false
    }

    override fun onBack(): Boolean {
        if (!dirty || draft.exerciseCount == 0) return false
        main.confirm("Sair sem salvar?", "As mudanças neste plano serão perdidas.", "Sair sem salvar", danger = true) { dirty = false; pop() }
        return true
    }
}

/**
 * Salva o rascunho no destino (meus treinos: salva, deixa em uso e abre Meus treinos; aluno: volta ao aluno).
 * false = não salvou (o aviso já apareceu).
 */
internal fun Screen.saveDraft(draft: PlanDraft, target: PlanTarget): Boolean = try {
    when (target) {
        is PlanTarget.Mine -> {
            fit.savePlan(draft)
            main.toast("Plano salvo e em uso")
            main.setRoot(HomeScreen())
            main.push(PlansScreen())
        }
        is PlanTarget.Student -> {
            val id = fit.saveStudentPlan(target.studentId, draft, target.planId)
            main.toast("Plano do aluno salvo")
            main.popTo { it is StudentScreen }
            if (target.planId == null) (main.current as? StudentScreen)?.highlight(id)
        }
    }
    true
} catch (e: IllegalArgumentException) {
    main.toast(e.message ?: "Não foi possível salvar")
    false
}

/**
 * Um dia do plano: nome, dia da semana e os exercícios — segure e arraste para mudar a ordem, ⇄ abre os
 * recomendados para trocar, ＋ adiciona vários de uma vez pelo catálogo.
 */
class PlanDayScreen(private val draft: PlanDraft, private val index: Int, private val onChange: () -> Unit) : Screen() {
    override val title get() = draft.days.getOrNull(index)?.name?.ifBlank { null } ?: "Dia de treino"

    override fun build(root: LinearLayout) {
        val day = draft.days.getOrNull(index) ?: run { pop(); return }
        val kb = fit.kb
        root.input(day.name, "Nome do dia (ex.: Treino A — peito e tríceps)") { day.name = it; onChange() }
        root.label("Dia da semana")
        root.pillRow((listOf<DayOfWeek?>(null) + DayOfWeek.values()).map { d -> Pill(dayShort(d), d == day.day) { day.day = d; onChange(); refresh() } }, small = true)
        val taken = draft.days.filterIndexed { i, d -> i != index && d.day != null && d.day == day.day }
        if (taken.isNotEmpty()) root.card(stroke = C.warning) { muted("${taken.first().name} também está nesse dia: só o primeiro aparece no dia.") }
        root.section("Exercícios", "＋ Adicionar") { addExercises(day) }
        if (day.items.isEmpty()) root.card { muted("Nenhum exercício ainda. Toque em Adicionar e escolha por grupo muscular.", 14f) }
        else if (day.items.size > 1) root.muted("Segure e arraste para mudar a ordem · ⇄ mostra os recomendados para trocar", 12f)
        val list = DragList(root.context) { f, t -> day.items.add(t, day.items.removeAt(f)); onChange(); refresh() }
        day.items.forEachIndexed { ii, item ->
            val ex = kb.exerciseOrNull(item.exerciseId)
            val name = item.label?.takeIf { it.isNotBlank() } ?: ex?.name ?: "Exercício removido (${item.exerciseId.value})"
            val handle = DragList.handle(root.context, name)
            val tmp = LinearLayout(root.context)
            val open = { push(PlanItemScreen(draft, index, ii, onChange)) }
            val row = if (ex != null) {
                exerciseRow(tmp, ex, name, detail = item.short(ex) + (if (name != ex.name) "\n≈ ${ex.name}" else ""), thumbDp = 52,
                    trailing = { iconButton("⇄", "Trocar $name") { replace(item, ex, name) }; if (day.items.size > 1) addView(handle) }, onClick = open)
            } else {
                tmp.listRow(name, "Toque para trocar", titleColor = C.danger, trailing = { if (day.items.size > 1) addView(handle) }, onClick = open)
            }
            tmp.removeView(row)
            val r = dp(18).toFloat()
            row.background = ripple(rounded(C.surface, r), r)
            row.setPadding(dp(10), dp(8), dp(4), dp(8))
            list.addItem(row, handle.takeIf { day.items.size > 1 }, name)
        }
        root.add(list, bottom = 4)
        if (day.items.isNotEmpty()) root.button("＋  Adicionar exercícios", Btn.SECONDARY) { addExercises(day) }
        root.collapsible("Observações do dia", day.notes?.takeIf { it.isNotBlank() }?.replace("\n", " · ")?.take(60) ?: "Cardio, aquecimento, recados") {
            input(day.notes.orEmpty(), "Ex.: Cardio 20 min na esteira no fim", lines = 2) { day.notes = it.trim().ifBlank { null }; onChange() }
            muted("Aparecem no Hoje e no treino. Uma por linha.", 12f)
        }
        root.buttonRow(
            Triple("Duplicar dia", Btn.GHOST) {
                draft.days.add(index + 1, day.copy(key = draft.newDayKey(), name = "${day.name} (cópia)", day = null, items = day.items.map { it.copy() }.toMutableList()))
                onChange(); main.toast("Dia duplicado"); pop()
            },
            Triple("Apagar dia", Btn.DANGER) {
                main.confirm("Apagar ${day.name}?", "Os exercícios deste dia saem do plano.", "Apagar", danger = true) { draft.days.removeAt(index); onChange(); pop() }
            },
        )
        root.muted("Sem dia fixo (Livre): o treino fica na lista e você escolhe quando fazer.", 12f)
    }

    private fun addExercises(day: PlanDay) {
        push(ExercisePickerScreen("Adicionar a ${day.name}", null, onPickMany = { ids ->
            ids.forEach { id -> day.items += defaultItem(fit, day, id) }
            onChange()
        }))
    }

    private fun replace(item: PlanItem, ex: Exercise, name: String) {
        push(ReplaceExerciseScreen(ex, "Trocar $name") { id -> item.switchTo(fit.kb.exercise(id)); onChange() })
    }
}

/** Item padrão para um exercício novo no dia (principal, secundário ou acessório pela mecânica e ordem). */
internal fun defaultItem(fit: FitKing, day: PlanDay, id: ExerciseId): PlanItem {
    val ex = fit.kb.exercise(id)
    val compounds = day.items.count { fit.kb.exerciseOrNull(it.exerciseId)?.mechanic == Mechanic.COMPOUND }
    val role = if (ex.mechanic == Mechanic.COMPOUND && compounds < 2) SlotRole.MAIN else if (ex.mechanic == Mechanic.COMPOUND) SlotRole.SECONDARY else SlotRole.ACCESSORY
    return Plans.defaultItem(ex, role, fit.kb, fit.profile()?.focus ?: TrainingFocus.HYPERTROPHY)
}

/** Um exercício do plano: nome da ficha, trocar (com recomendados), séries, repetições, RIR, descanso, bi-set, mover e remover. */
class PlanItemScreen(private val draft: PlanDraft, private val dayIndex: Int, private val itemIndex: Int, private val onChange: () -> Unit) : Screen() {
    override val title = "Exercício do plano"

    override fun build(root: LinearLayout) {
        val day = draft.days.getOrNull(dayIndex) ?: run { pop(); return }
        val item = day.items.getOrNull(itemIndex) ?: run { pop(); return }
        val ex = fit.kb.exerciseOrNull(item.exerciseId)
        val name = item.label?.takeIf { it.isNotBlank() } ?: ex?.name ?: item.exerciseId.value
        root.listCard {
            if (ex != null) exerciseRow(this, ex, name, detail = if (name != ex.name) "No app: ${ex.name}" else "Bom para: ${ExerciseCatalog.purpose(ex, fit.kb).focus}", thumbDp = 72)
            else listRow(name, "Este exercício não está mais no banco: troque por outro.", titleColor = C.danger)
        }
        root.buttonRow(
            Triple("⇄ Trocar exercício", Btn.SECONDARY) {
                if (ex != null) push(ReplaceExerciseScreen(ex, "Trocar $name") { id -> item.switchTo(fit.kb.exercise(id)); onChange() })
                else push(ExercisePickerScreen("Trocar $name", { id -> item.switchTo(fit.kb.exercise(id)); onChange() }))
            },
            Triple("ℹ️ Como fazer", Btn.GHOST) { ex?.let { push(ExerciseInfoScreen(it)) } },
        )
        root.label("Nome na sua ficha")
        root.input(item.label ?: ex?.name.orEmpty(), "Como está na sua ficha") { v ->
            item.label = v.trim().takeIf { it.isNotEmpty() && it != ex?.name }; onChange()
        }
        root.card {
            label("Séries")
            stepper(item.sets.toString(), if (item.sets == 1) "série" else "séries", steps = listOf(
                "−1" to { item.sets = (item.sets - 1).coerceIn(Plans.SETS); onChange(); refresh() },
                "+1" to { item.sets = (item.sets + 1).coerceIn(Plans.SETS); onChange(); refresh() },
            ))
            if (ex?.timed == true) {
                label("Segundos por série")
                val a = item.holdMin ?: 20
                val b = item.holdMax ?: a
                stepper("$a", "s mín.", steps = listOf(
                    "−5" to { item.holdMin = (a - 5).coerceAtLeast(5); item.holdMax = b.coerceAtLeast(item.holdMin!!); onChange(); refresh() },
                    "+5" to { item.holdMin = (a + 5).coerceAtMost(600); item.holdMax = b.coerceAtLeast(item.holdMin!!); onChange(); refresh() },
                ))
                stepper("$b", "s máx.", steps = listOf(
                    "−5" to { item.holdMax = (b - 5).coerceAtLeast(a); onChange(); refresh() },
                    "+5" to { item.holdMax = (b + 5).coerceAtMost(600); onChange(); refresh() },
                ))
            } else {
                label("Repetições")
                stepper(item.repsMin.toString(), "mín.", steps = listOf(
                    "−1" to { item.repsMin = (item.repsMin - 1).coerceIn(Plans.REPS); onChange(); refresh() },
                    "+1" to { item.repsMin = (item.repsMin + 1).coerceIn(Plans.REPS); item.repsMax = item.repsMax.coerceAtLeast(item.repsMin); onChange(); refresh() },
                ))
                stepper(item.repsMax.toString(), "máx.", steps = listOf(
                    "−1" to { item.repsMax = (item.repsMax - 1).coerceIn(Plans.REPS).coerceAtLeast(item.repsMin); onChange(); refresh() },
                    "+1" to { item.repsMax = (item.repsMax + 1).coerceIn(Plans.REPS); onChange(); refresh() },
                ))
                pillRow(listOf(5 to 5, 6 to 8, 8 to 12, 10 to 15, 12 to 15, 15 to 20).map { (a, b) ->
                    Pill("$a–$b", item.repsMin == a && item.repsMax == b) { item.repsMin = a; item.repsMax = b; onChange(); refresh() }
                }, small = true, bottom = 4)
            }
        }
        root.label("Repetições sobrando no fim da série (RIR)")
        root.pillRow(Plans.RIR.map { r -> Pill(if (r == 0) "0 (falha)" else r.toString(), r == item.rir) { item.rir = r; onChange(); refresh() } }, small = true)
        root.label("Descanso")
        root.pillRow(listOf(30, 45, 60, 75, 90, 120, 150, 180, 240).map { s -> Pill(Dates.mmss(s), s == item.restSeconds) { item.restSeconds = s; onChange(); refresh() } }, small = true)
        root.label("Bi-set (mesma letra = um depois do outro)")
        root.pillRow(listOf<String?>(null, "A", "B", "C", "D").map { l -> Pill(l ?: "Nenhum", l == item.superset) { item.superset = l; onChange(); refresh() } }, small = true, bottom = 4)
        if (item.superset != null) {
            val mates = day.items.filterIndexed { i, o -> i != itemIndex && o.superset == item.superset }
            root.muted(if (mates.isEmpty()) "Marque com a mesma letra o exercício que vem junto (de preferência logo abaixo)."
                else "Junto com: ${mates.joinToString { it.label ?: fit.kb.exerciseOrNull(it.exerciseId)?.name ?: "?" }}. O descanso vem no fim da volta.", 12f)
        }
        root.space(6)
        root.label("Observação")
        root.input(item.note.orEmpty(), "Ex.: pegada fechada, cadência 3 s na descida") { item.note = it.ifBlank { null }; onChange() }
        if (draft.days.size > 1) {
            root.label("Mover para outro dia")
            root.pillRow(draft.days.withIndex().filter { it.index != dayIndex }.map { (i, d) ->
                Pill(d.name.ifBlank { "Treino" }) {
                    day.items.removeAt(itemIndex)
                    draft.days[i].items += item
                    onChange()
                    main.toast("$name → ${d.name}")
                    pop()
                }
            }, small = true)
        }
        root.button("Remover do plano", Btn.DANGER) { day.items.removeAt(itemIndex); onChange(); pop() }
    }

    override fun footer(root: LinearLayout) {
        root.button("Pronto") { pop() }
    }
}

/**
 * Trocar um exercício: primeiro os recomendados (motor de substituição: mesmo tipo de movimento, músculos e
 * equipamento parecidos, do mais para o menos parecido, com o motivo), depois o catálogo inteiro.
 */
class ReplaceExerciseScreen(
    private val current: Exercise,
    private val heading: String,
    private val onPick: (ExerciseId) -> Unit,
) : Screen() {
    override val title = "Trocar exercício"

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        root.label(heading)
        root.listCard { exerciseRow(this, current, detail = "Bom para: ${ExerciseCatalog.purpose(current, kb).focus}", thumbDp = 64) }
        val subs = fit.substitutes(current)?.options.orEmpty()
        root.section("Recomendados para trocar", top = 4)
        if (subs.isEmpty()) root.card { muted("Nenhum parecido o bastante no banco. Escolha no catálogo abaixo.", 14f) }
        else {
            root.muted("Os mais parecidos primeiro: mesmo tipo de movimento, mesmos músculos e equipamento próximo.", 12f)
            root.listCard {
                subs.forEachIndexed { i, o ->
                    if (i > 0) hairline(70)
                    val why = swapTags(o.reasons).ifBlank { "Bom para: ${ExerciseCatalog.purpose(o.exercise, kb).focus}" }
                    exerciseRow(this, o.exercise, detail = (if (i == 0) "⭐ Mais parecido · " else "") + why,
                        trailing = { iconButton("ⓘ", "Como fazer ${o.exercise.name}") { push(ExerciseInfoScreen(o.exercise) { pick(o.exercise.id) }) } }) { pick(o.exercise.id) }
                }
            }
        }
        root.button("🔎  Escolher outro no catálogo", Btn.SECONDARY) {
            val g = ExerciseCatalog.GROUPS.firstOrNull { gr -> current.focus.any { it.value in gr.muscles } }
            push(ExercisePickerScreen(heading, { id -> pick(id) }, startGroup = g?.key))
        }
    }

    private fun pick(id: ExerciseId) {
        if (id == current.id) { main.toast("É o mesmo exercício"); return }
        onPick(id)
        main.toast("${current.name} → ${fit.kb.exerciseOrNull(id)?.name ?: id.value}")
        main.popPast(this)
    }
}

/**
 * Escolher exercícios: grupos musculares em pílulas (Peito, Costas, Glúteos…) que trocam a lista na hora, busca
 * por nome e filtro de equipamento. Com [onPickMany] (montar um dia), toca-se em vários e adiciona de uma vez;
 * com [onPick], um toque escolhe; sem os dois, só consulta (tocar abre o exercício).
 */
class ExercisePickerScreen(
    private val heading: String = "Escolher exercício",
    private val onPick: ((ExerciseId) -> Unit)?,
    private val onPickMany: ((List<ExerciseId>) -> Unit)? = null,
    startGroup: String? = null,
) : Screen() {
    override val title get() = if (onPickMany != null) "Adicionar exercícios" else group?.let { "${it.emoji} ${it.title}" } ?: heading
    override val page get() = group?.let { ExerciseCatalog.GROUPS.indexOf(it) + 1 } ?: 0
    private var query = ""
    private var group: ExerciseCatalog.Group? = startGroup?.let { ExerciseCatalog.group(it) }
    private var equipment = "all"
    private var results: LinearLayout? = null
    private val selected = LinkedHashSet<ExerciseId>()
    private var addButton: TextView? = null
    private val multi get() = onPickMany != null

    override fun build(root: LinearLayout) {
        if (multi || group != null) root.muted(heading, 13f)
        root.input(query, "Buscar: supino, puxada, glúteo…") { query = it; fill() }
        root.pillRow(listOf(Pill("Todos", group == null) { group = null; main.refreshTop(this) }) +
            ExerciseCatalog.GROUPS.map { g -> Pill("${g.emoji} ${g.title}", g == group) { group = g; main.refreshTop(this) } }, bottom = 8)
        val profileEquipment = fit.profile()?.equipment
        val eq = listOfNotNull("all" to "Todo equipamento", profileEquipment?.let { "mine" to "O que eu tenho" }, "none" to "Sem equipamento",
            "dumbbells" to "Halteres", "machine" to "Máquinas", "cable" to "Polia", "barbell" to "Barra")
        root.pillRow(eq.map { (k, l) -> Pill(l, k == equipment) { equipment = k; refresh() } }, small = true)
        results = root.column(bottom = 0)
        fill()
        val single = onPick ?: onPickMany?.let { many -> { id: ExerciseId -> many(listOf(id)) } } ?: return
        root.button("＋  Criar exercício personalizado", Btn.GHOST) {
            push(CustomExerciseScreen { id -> single(id); main.popTo { it !is CustomExerciseScreen && it !is ExercisePickerScreen } })
        }
    }

    override fun footer(root: LinearLayout) {
        addButton = null
        if (!multi) return
        addButton = root.button(addLabel()) {
            if (selected.isEmpty()) { main.toast("Toque nos exercícios que você quer adicionar"); return@button }
            onPickMany?.invoke(selected.toList())
            main.toast(if (selected.size == 1) "1 exercício adicionado" else "${selected.size} exercícios adicionados")
            main.popPast(this)
        }
    }

    private fun addLabel() = when (selected.size) {
        0 -> "Toque para escolher"
        1 -> "＋  Adicionar 1 exercício"
        else -> "＋  Adicionar ${selected.size} exercícios"
    }

    override fun onBack(): Boolean {
        if (group == null || query.isNotBlank()) return false
        group = null
        main.refreshTop(this)
        return true
    }

    private fun equipmentOk(ex: Exercise): Boolean = when (equipment) {
        "mine" -> fit.profile()?.equipment?.containsAll(ex.equipment) ?: true
        "none" -> ex.equipment.isEmpty()
        "dumbbells" -> ex.loadType == LoadType.DUMBBELL
        "machine" -> ex.loadType == LoadType.MACHINE || ex.loadType == LoadType.SMITH
        "cable" -> ex.loadType == LoadType.CABLE
        "barbell" -> ex.loadType == LoadType.BARBELL
        else -> true
    }

    private fun matchesQuery(ex: Exercise): Boolean {
        val kb = fit.kb
        val words = PlanText.normalize(query).split(" ").filter { it.length >= 2 }
        if (words.isEmpty()) return true
        val hay = PlanText.normalize((listOf(ex.name) + ex.aliases + ex.primaryMuscles.map { kb.muscleName(it) }).joinToString(" "))
        return words.all { hay.contains(it) }
    }

    /** Só a lista muda enquanto se digita (redesenhar a tela inteira tiraria o teclado). */
    private fun fill() {
        val box = results ?: return
        box.removeAllViews()
        val g = group
        when {
            query.isNotBlank() -> search(box, g)
            g == null -> groups(box)
            else -> groupList(box, g)
        }
    }

    private fun search(box: LinearLayout, g: ExerciseCatalog.Group?) {
        val list = fit.kb.exercises.filter { ex -> equipmentOk(ex) && matchesQuery(ex) && (g == null || ex.primaryMuscles.any { it.value in g.muscles }) }
            .sortedWith(compareBy<Exercise> { !CustomExercises.isCustom(it.id) }.thenByDescending { it.staple }.thenBy { it.name })
        if (list.isEmpty()) {
            box.card { muted("Nada encontrado. Tente outra palavra, outro grupo ou crie um exercício personalizado.", 14f) }
            return
        }
        val shown = list.take(40)
        box.listCard { shown.forEachIndexed { i, ex -> if (i > 0) hairline(76); exerciseItem(this, ex) } }
        if (list.size > shown.size) box.muted("Mais ${list.size - shown.size} — refine a busca.", 12f)
    }

    /** Índice: um cartão por grupo muscular, com a figura do exercício mais usado do grupo. */
    private fun groups(box: LinearLayout) {
        box.label("Grupos musculares")
        val listings = ExerciseCatalog.listings(fit.kb, ::equipmentOk)
        listings.chunked(2).forEach { pair ->
            val r = box.row(bottom = 10, gravity = Gravity.TOP) {}
            pair.forEachIndexed { i, l ->
                val c = r.card(bottom = 0, onClick = { group = l.group; main.refreshTop(this) }) {
                    setGravity(Gravity.CENTER_HORIZONTAL)
                    (l.focused.firstOrNull() ?: l.alsoWorks.firstOrNull())?.let { thumb(this, it, 84) }
                    space(8)
                    text(l.group.title.uppercase(), 14f, bold = true, bottom = 0, gravity = Gravity.CENTER)
                    text(if (l.size == 1) "1 exercício" else "${l.size} exercícios", 12f, C.muted, bottom = 2, gravity = Gravity.CENTER)
                }
                c.contentDescription = "${l.group.title}, ${l.size} exercícios"
                c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = r.dp(10) }
            }
            if (pair.size == 1) r.addView(android.view.View(r.context), LinearLayout.LayoutParams(0, 0, 1f).apply { leftMargin = r.dp(10) })
        }
    }

    private fun groupList(box: LinearLayout, g: ExerciseCatalog.Group) {
        val l = ExerciseCatalog.listing(fit.kb, g, ::equipmentOk)
        if (l.size == 0) { box.card { muted("Nenhum exercício de ${g.title.lowercase()} com esse equipamento.", 14f) }; return }
        box.muted(when {
            multi -> "Toque nos exercícios para marcar e depois em Adicionar. ⓘ mostra como fazer."
            onPick != null -> "Toque no exercício para escolher. ⓘ mostra como fazer."
            else -> "Toque no exercício para ver o movimento, o passo a passo e os cuidados."
        }, 12f)
        if (l.focused.isNotEmpty()) {
            box.section("Foco em ${g.title.lowercase()}", top = 4)
            box.listCard { l.focused.forEachIndexed { i, ex -> if (i > 0) hairline(76); exerciseItem(this, ex) } }
        }
        if (l.alsoWorks.isNotEmpty()) {
            box.section("Também trabalham ${g.title.lowercase()}", top = 4)
            box.muted("O foco destes é outro músculo, mas ${g.title.lowercase()} também trabalha bastante.", 12f)
            box.listCard { l.alsoWorks.forEachIndexed { i, ex -> if (i > 0) hairline(76); exerciseItem(this, ex) } }
        }
    }

    /** Linha do catálogo: miniatura, nome, "Bom para" e, à direita, ⓘ e a marcação (vários) ou ＋ (um). */
    private fun exerciseItem(box: LinearLayout, ex: Exercise) {
        val p = ExerciseCatalog.purpose(ex, fit.kb)
        val name = (if (CustomExercises.isCustom(ex.id)) "⭐ " else "") + ex.name
        lateinit var mark: TextView
        lateinit var row: LinearLayout
        row = exerciseRow(box, ex, name, detail = "Bom para: ${p.focus}" + (p.also?.let { "\nTambém: $it" } ?: ""), thumbDp = 64, trailing = {
            if (onPick != null || multi) iconButton("ⓘ", "Como fazer ${ex.name}", sizeDp = 34, color = C.muted, bg = android.graphics.Color.TRANSPARENT) {
                push(ExerciseInfoScreen(ex) { choose(ex.id, row, mark) })
            }
            mark = trailingText(if (multi) "" else if (onPick != null) "＋" else "›", if (onPick != null) C.accent else C.muted, 20f, bold = true)
            if (multi) styleMark(mark, ex.id in selected)
            else mark.setPadding(dp(8), 0, dp(4), 0)
        }) { choose(ex.id, row, mark) }
        if (multi) row.isSelected = ex.id in selected
    }

    private fun styleMark(mark: TextView, on: Boolean) {
        val size = mark.dp(26)
        mark.layoutParams = LinearLayout.LayoutParams(size, size).apply { marginStart = mark.dp(6) }
        mark.gravity = Gravity.CENTER
        mark.text = if (on) "✓" else ""
        mark.setTextColor(C.onAccent)
        mark.textSize = 15f
        mark.background = rounded(if (on) C.accent else android.graphics.Color.TRANSPARENT, mark.dp(13).toFloat(), if (on) null else C.muted, mark.dp(2))
    }

    private fun choose(id: ExerciseId, row: LinearLayout, mark: TextView) {
        when {
            multi -> {
                // Marca e desmarca no lugar (sem redesenhar: a lista não pula) e atualiza o botão de baixo.
                val on = selected.add(id) || run { selected.remove(id); false }
                styleMark(mark, on)
                row.isSelected = on
                row.contentDescription = (row.contentDescription?.toString()?.removeSuffix(" (marcado)") ?: "") + if (on) " (marcado)" else ""
                if (on) Motion.pop(mark, from = 0.6f)
                addButton?.text = addLabel()
                if (main.current is ExerciseInfoScreen) pop()
            }
            onPick != null -> {
                onPick.invoke(id)
                // Quem escolheu pode já ter navegado (ex.: troca no treino volta direto ao treino).
                if (main.current === this || main.current is ExerciseInfoScreen) main.popPast(this)
            }
            else -> fit.kb.exerciseOrNull(id)?.let { push(ExerciseInfoScreen(it)) }
        }
    }
}

/** Um exercício do catálogo: foto (se houver) e figura animada, para que serve, passo a passo e cuidados; e escolher. */
class ExerciseInfoScreen(private val ex: Exercise, private val onPick: (() -> Unit)? = null) : Screen() {
    override val title get() = ex.name

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        val p = ExerciseCatalog.purpose(ex, kb)
        root.exerciseFigureCard(ex, fit.exercisePhoto(ex.id))
        root.card {
            label("Bom para")
            text(p.focus, 18f, bold = true, bottom = 4)
            p.also?.let { muted("Também trabalha: $it", 13f) }
            muted(p.how, 13f)
            p.pattern?.let { muted(it, 12f) }
        }
        exerciseDetails(root, ex)
        photoButtons(root, ex)
    }

    override fun footer(root: LinearLayout) {
        val pick = onPick ?: return
        root.button("＋  Escolher este exercício") { pick() }
    }
}

/** Passo a passo, erros comuns, segurança e progressão — fechados, para abrir só o que interessa. */
internal fun exerciseDetails(root: LinearLayout, ex: Exercise) {
    if (ex.instructions.isNotEmpty()) root.collapsible("Passo a passo", "${ex.instructions.size} passos", open = true) {
        ex.instructions.forEachIndexed { i, s ->
            row(bottom = 8, gravity = Gravity.TOP) {
                addView(context.circle("${i + 1}", tint(C.accent, 50), C.accent, 24, 12f), LinearLayout.LayoutParams(dp(24), dp(24)).apply { marginEnd = dp(10) })
                val t = text(s, 14f, bottom = 0)
                t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
        }
    }
    if (ex.commonMistakes.isNotEmpty()) root.collapsible("Erros comuns", "${ex.commonMistakes.size} itens") { bullets(ex.commonMistakes) }
    if (ex.safetyNotes.isNotEmpty()) root.collapsible("Segurança", "Cuidados com este exercício") { bullets(ex.safetyNotes, color = C.warning) }
    if (ex.progressionMethods.isNotEmpty()) root.collapsible("Como progredir", null) { bullets(ex.progressionMethods) }
}

/** Exercício que não está no banco (ex.: a máquina específica da sua academia). */
class CustomExerciseScreen(private val onCreated: (ExerciseId) -> Unit) : Screen() {
    override val title = "Exercício personalizado"
    private var name = ""
    private var pattern: String? = null
    private val primary = linkedSetOf<String>()
    private val secondary = linkedSetOf<String>()
    private val equipment = linkedSetOf<String>()
    private var compound = false
    private var load = LoadType.MACHINE
    private var timed = false
    private var instructions = ""
    private var error: String? = null

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        root.label("Nome")
        root.input(name, "Ex.: Remada articulada unilateral") { name = it }
        root.label("Tipo de movimento")
        root.chips(kb.patterns.map { it.id.value to it.name }, { it == pattern }, small = true) { pattern = it; refresh() }
        root.label("Músculos principais")
        root.chips(kb.muscles.map { it.id.value to it.name }, { it in primary }, small = true) { if (!primary.add(it)) primary.remove(it); secondary.remove(it); refresh() }
        root.label("Músculos secundários (opcional)")
        root.chips(kb.muscles.filter { it.id.value !in primary }.map { it.id.value to it.name }, { it in secondary }, small = true) { if (!secondary.add(it)) secondary.remove(it); refresh() }
        root.label("Mecânica")
        root.chips(listOf(true to "Composto (várias articulações)", false to "Isolado (uma articulação)"), { it == compound }, small = true) { compound = it; refresh() }
        root.label("Como se põe carga")
        root.chips(listOf(LoadType.MACHINE to "Máquina", LoadType.CABLE to "Polia", LoadType.BARBELL to "Barra", LoadType.DUMBBELL to "Halteres",
            LoadType.SMITH to "Smith", LoadType.KETTLEBELL to "Kettlebell", LoadType.BODYWEIGHT to "Peso do corpo", LoadType.BAND to "Elástico"), { it == load }, small = true) {
            load = it; refresh()
        }
        root.label("Equipamento (opcional)")
        root.chips(kb.equipment.map { it.id.value to it.name }, { it in equipment }, small = true) { if (!equipment.add(it)) equipment.remove(it); refresh() }
        root.chips(listOf(false to "Por repetições", true to "Por tempo (segundos)"), { it == timed }, small = true) { timed = it; refresh() }
        root.label("Como fazer (opcional)")
        root.input(instructions, "Ajustes do aparelho, posição, cuidados…", lines = 3) { instructions = it }
        error?.let { root.card(stroke = C.warning) { body(it) } }
        root.button("Salvar exercício") { save() }
        root.muted("Fica só neste aparelho. Ao mandar um plano com ele, o exercício vai junto no código.", 12f)
    }

    private fun save() {
        val p = pattern
        when {
            name.isBlank() -> { error = "Dê um nome ao exercício."; refresh(); return }
            p == null -> { error = "Escolha o tipo de movimento."; refresh(); return }
            primary.isEmpty() -> { error = "Escolha pelo menos um músculo principal."; refresh(); return }
        }
        val def = CustomExerciseDef(
            id = fit.newCustomExerciseId(name), name = name.trim(), pattern = p!!, mechanic = if (compound) "COMPOUND" else "ISOLATION",
            loadType = load.name, primary = primary.toList(), secondary = secondary.toList(), equipment = equipment.toList(),
            timed = timed, instructions = instructions.trim().ifEmpty { null },
        )
        try {
            fit.saveCustomExercise(def)
            main.reloadFit()
            main.toast("${def.name} criado")
            onCreated(ExerciseId(def.id))
        } catch (e: IllegalArgumentException) {
            error = e.message; refresh()
        }
    }
}

/** Modelos prontos para começar. */
class TemplatesScreen(private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title = "Modelos prontos"

    override fun build(root: LinearLayout) {
        root.muted("Estruturas de treino comuns, para começar e ajustar. Não são \"o melhor treino\": depois de escolher, o app analisa volume e tempo como em qualquer plano.", 13f)
        for (t in PlanTemplates.all) {
            root.card(onClick = { push(TemplatePreviewScreen(t, target)) }) {
                text(t.name, 16f, bold = true, bottom = 2)
                muted("${t.daysPerWeek}×/semana · ${t.level} · ${t.equipment}", 12f)
                text(t.summary, 14f, bottom = 2)
            }
        }
    }
}

class TemplatePreviewScreen(private val t: PlanTemplates.Template, private val target: PlanTarget) : Screen() {
    override val title get() = t.name

    override fun build(root: LinearLayout) {
        val draft = PlanTemplates.draft(t, fit.kb)
        root.body(t.summary)
        root.muted("${t.daysPerWeek}×/semana · ${t.level} · equipamento: ${t.equipment}", 13f)
        val profileEq = fit.profile()?.equipment
        draft.days.forEach { d ->
            root.card {
                row(bottom = 4) {
                    val tv = text(d.name, 16f, bold = true, bottom = 0)
                    tv.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    badge(dayShort(d.day), C.fact, bottom = 0)
                }
                d.items.forEach { i ->
                    val ex = fit.kb.exerciseOrNull(i.exerciseId)
                    val missing = profileEq != null && ex != null && !profileEq.containsAll(ex.equipment)
                    itemKv((ex?.name ?: "?") + if (missing) " ⚠️" else "", i.summary(ex).substringBefore(" · RIR") + (i.superset?.let { " · bi-set $it" } ?: ""),
                        bottom = 3)
                }
            }
        }
        if (profileEq != null && draft.days.any { d -> d.items.any { i -> fit.kb.exerciseOrNull(i.exerciseId)?.equipment?.let { !profileEq.containsAll(it) } == true } })
            root.muted("⚠️ Usa equipamento que não está no seu perfil — troque no editor ou use \"Outro lugar hoje\" no dia.", 12f)
        root.button("Usar este modelo") { push(PlanEditorScreen(draft, target)) }
    }
}

/**
 * Receber/colar: código do FitKingIA (plano ou relatório do aluno) ou texto livre da ficha, do jeito que
 * estiver. O texto vira rascunho com os nomes exatos da ficha; cada exercício fica ligado a um do app (os
 * palpites aparecem marcados) e a pessoa troca o que estiver errado antes de salvar.
 */
class PastePlanScreen(initial: String = "", private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title = "Receber treino"
    override val page get() = if (parsed == null) 0 else 1
    private var text = initial
    private var parsed: PlanText.Parsed? = null
    private val chosen = HashMap<Int, ExerciseId?>()
    /** Palpites ainda não conferidos (dia, posição); some quando a pessoa troca ou confirma. */
    private val unsure = HashSet<Pair<Int, Int>>()
    private var error: String? = null
    private var autoRead = initial.isNotBlank()

    override fun build(root: LinearLayout) {
        if (autoRead) {
            // Veio do "Compartilhar" de outro app: lê na hora. Código abre a tela própria (depois de montar esta).
            autoRead = false
            if (isCode()) main.mainHandler.post { if (main.current === this) read() } else parseText()
        }
        val p = parsed
        if (p == null) {
            root.muted("Cole o treino do jeito que estiver: do WhatsApp, de uma nota ou o código do FitKingIA. Ex.:\nSegunda – Peito e tríceps\nSupino reto: 4x10\nCrucifixo 3x12-15 descanso 60s\nTríceps corda + francês 3x12", 13f)
            root.input(text, "Cole aqui o treino ou o código", lines = 6) { text = it }
            root.buttonRow(
                Triple("📋 Colar", Btn.SECONDARY) { main.clipboardText()?.let { text = it; refresh() } ?: main.toast("Nada copiado") },
                Triple("Ler treino", Btn.PRIMARY) { read() },
            )
            error?.let { root.card(stroke = C.warning) { body(it) } }
            root.muted("O app reconhece dias (Segunda, Treino A…), exercícios, séries e repetições, descanso, falha, bi-set e observações. O nome fica como está na sua ficha; você confere o exercício do app que vai junto. O código (FK1P:… ou FK1R:…) traz o plano exato.", 12f)
            return
        }
        val draft = p.draft
        val kb = fit.kb
        root.label("Nome do plano")
        root.input(draft.name, "Nome do plano") { draft.name = it }
        root.muted("${draft.days.size} dia(s) · ${draft.exerciseCount} exercício(s)" + if (unsure.isNotEmpty()) " · ${unsure.size} palpite(s) para conferir" else "", 13f)
        root.card(stroke = if (unsure.isNotEmpty()) C.warning else null) {
            muted("Em cada exercício: em cima, o nome como está na sua ficha; embaixo, o exercício do app que vai junto (figura, cargas e histórico). " +
                "Toque no exercício para trocar se reconheceu errado. Ordem dos dias e dos exercícios, séries e nomes: “Revisar no editor”.", 12f)
            if (unsure.isNotEmpty()) text("❓ = palpite pelo tipo de movimento: confira.", 13f, C.warning, bottom = 2)
        }
        if (p.unresolved.isNotEmpty()) {
            root.h2("Escolha estes exercícios")
            p.unresolved.forEachIndexed { i, u ->
                val pick = chosen[i]
                root.card(stroke = if (pick == null && i !in chosen) C.warning else null) {
                    text("“${u.text}”", 15f, bold = true, bottom = 2)
                    muted("${draft.days.getOrNull(u.dayIndex)?.name ?: ""} · ${u.item.summary(null)}", 12f)
                    when {
                        pick != null -> text("→ ${kb.exerciseOrNull(pick)?.name}", 14f, C.success, bottom = 4)
                        i in chosen -> muted("Ignorado", 12f)
                    }
                    buttonRow(
                        Triple("Escolher", Btn.SECONDARY) { push(ExercisePickerScreen("“${u.text}”", onPick = { id -> chosen[i] = id })) },
                        Triple("Ignorar", Btn.GHOST) { chosen[i] = null; refresh() },
                        bottom = 2,
                    )
                }
            }
        }
        if (p.ignored.isNotEmpty()) root.muted("Linhas não usadas: ${p.ignored.take(6).joinToString(" · ")}${if (p.ignored.size > 6) "…" else ""}", 12f)
        draft.notes?.takeIf { it.isNotBlank() }?.let { n -> root.card { label("Observações do plano"); muted(n, 13f) } }
        draft.days.forEachIndexed { di, d ->
            root.row(bottom = 6) {
                val t = text(d.name, 17f, bold = true, bottom = 0)
                t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                badge(dayShort(d.day), if (d.day != null) C.fact else C.muted, bottom = 0)
            }.also { (it.layoutParams as? LinearLayout.LayoutParams)?.topMargin = it.dp(8) }
            d.notes?.takeIf { it.isNotBlank() }?.let { root.muted("📝 " + it.replace("\n", " · "), 12f) }
            root.listCard {
                d.items.forEachIndexed { ii, item ->
                    if (ii > 0) hairline(66)
                    val ex = kb.exerciseOrNull(item.exerciseId)
                    val name = item.label?.takeIf { it.isNotBlank() } ?: ex?.name ?: "?"
                    val guess = (di to ii) in unsure
                    val link = when {
                        guess -> "❓ ≈ ${ex?.name} — toque para conferir"
                        ex != null && ex.name != name -> "= ${ex.name}"
                        else -> null
                    }
                    val detail = listOfNotNull(link, item.summary(ex).substringBefore(" · RIR") + (if (item.rir == 0) " · até a falha" else "") +
                        (item.superset?.let { " · bi-set $it" } ?: "") + (item.note?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")).joinToString("\n")
                    val open = { push(PasteItemScreen(item, guess) { confirmed -> if (confirmed) unsure.remove(di to ii) }) }
                    if (ex != null) exerciseRow(this, ex, "${ii + 1}. $name", detail, thumbDp = 52, detailColor = if (guess) C.warning else C.muted,
                        trailing = { trailingText("›", C.muted, 22f) }, onClick = open)
                    else listRow("${ii + 1}. $name", detail, onClick = open)
                }
            }
        }
        root.button("✏️  Revisar no editor (ordem, séries, nomes)", Btn.SECONDARY) { push(PlanEditorScreen(merged(), target)) }
        root.button("Ler outro texto", Btn.GHOST) { parsed = null; chosen.clear(); unsure.clear(); main.refreshTop(this) }
    }

    override fun footer(root: LinearLayout) {
        if (parsed == null) return
        root.button(if (target is PlanTarget.Student) "✅  Salvar plano do aluno" else "✅  Salvar e usar este treino") {
            val pending = parsed!!.unresolved.indices.count { it !in chosen }
            if (pending > 0) main.confirm("Salvar sem ${if (pending == 1) "1 exercício" else "$pending exercícios"}?",
                "Há nome(s) que o app não reconheceu e você não escolheu. Eles ficam de fora (dá para adicionar depois no editor).", "Salvar assim") { saveDraft(merged(), target) }
            else saveDraft(merged(), target)
        }
    }

    override fun onBack(): Boolean {
        if (parsed == null) return false
        parsed = null; chosen.clear(); unsure.clear()
        main.refreshTop(this)
        return true
    }

    /** O rascunho com as escolhas feitas para os nomes não reconhecidos (na posição original). */
    private fun merged(): PlanDraft {
        val p = parsed!!
        val d = p.draft.deepCopy()
        p.unresolved.withIndex().sortedByDescending { it.value.position }.forEach { (i, u) ->
            val id = chosen[i] ?: return@forEach
            val day = d.days.getOrNull(u.dayIndex) ?: return@forEach
            day.items.add(u.position.coerceAtMost(day.items.size), u.item.copy(exerciseId = id, label = u.item.label ?: u.text))
        }
        d.days.removeAll { it.items.isEmpty() }
        if (target is PlanTarget.Mine) d.source = PlanSource.IMPORTED
        return d
    }

    private fun isCode() = Regex("FK1[PR]:").containsMatchIn(text.replace(Regex("\\s"), ""))

    private fun read() {
        error = null
        if (text.isBlank()) { error = "Cole o treino primeiro."; refresh(); return }
        if (isCode()) {
            try {
                when (val item = fit.readShared(text)) {
                    is SharedItem.Plan -> { main.pop(); main.push(ReceivedPlanScreen(item, target)) }
                    is SharedItem.Report -> { main.pop(); main.push(ReceivedReportScreen(item.report)) }
                }
            } catch (e: IllegalArgumentException) {
                error = e.message; refresh()
            }
            return
        }
        parseText()
        if (parsed != null) main.refreshTop(this) else refresh()
    }

    /** Texto livre → rascunho (sem redesenhar: quem chama decide). */
    private fun parseText() {
        val p = fit.parsePlanText(text, "Treino recebido")
        if (p.draft.exerciseCount == 0 && p.unresolved.isEmpty()) {
            error = "Não achei exercícios no texto. Coloque um exercício por linha (ex.: \"Supino reto 4x10\" ou \"Supino reto: 4 séries de 10\")."
            return
        }
        parsed = p
        chosen.clear()
        unsure.clear()
        unsure.addAll(p.guessed)
    }
}

/** Conferir um exercício lido do texto: nome da ficha, exercício do app (com figura), parecidos e trocar. */
class PasteItemScreen(private val item: PlanItem, private val guess: Boolean, private val onDone: (Boolean) -> Unit) : Screen() {
    override val title = "Conferir exercício"

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        val ex = kb.exerciseOrNull(item.exerciseId)
        val name = item.label?.takeIf { it.isNotBlank() } ?: ex?.name ?: "?"
        root.label("Na sua ficha")
        root.h1(name)
        root.space(6)
        root.label(if (guess) "Palpite do app" else "Exercício do app")
        if (ex != null) {
            val p = ExerciseCatalog.purpose(ex, kb)
            root.listCard {
                exerciseRow(this, ex, detail = "Bom para: ${p.focus}\n${p.how}", thumbDp = 72,
                    trailing = { iconButton("ⓘ", "Como fazer ${ex.name}") { push(ExerciseInfoScreen(ex)) } })
            }
        }
        root.muted(if (guess) "O app não achou esse nome exato e escolheu pelo tipo de movimento. Se não for esse, escolha outro: o nome da sua ficha continua igual."
            else "O nome da sua ficha continua igual; o exercício do app dá a figura, as cargas sugeridas e o histórico.", 12f)
        if (guess) root.button("✅  Está certo") { onDone(true); pop() }
        if (ex != null) {
            val subs = fit.substitutes(ex)?.options.orEmpty().take(5)
            if (subs.isNotEmpty()) {
                root.section(if (guess) "Não é esse? Os mais parecidos" else "Parecidos", top = 6)
                root.listCard {
                    subs.forEachIndexed { i, o ->
                        if (i > 0) hairline(70)
                        exerciseRow(this, o.exercise, detail = swapTags(o.reasons).ifBlank { "Bom para: ${ExerciseCatalog.purpose(o.exercise, kb).focus}" },
                            trailing = { trailingText("＋", C.accent, 20f, bold = true) }) { choose(o.exercise.id) }
                    }
                }
            }
        }
        root.button("🔁  Trocar exercício (catálogo)", if (guess) Btn.SECONDARY else Btn.PRIMARY) {
            val g = ex?.let { e -> ExerciseCatalog.GROUPS.firstOrNull { gr -> e.focus.any { it.value in gr.muscles } } }
            push(ExercisePickerScreen("“$name”", onPick = { id -> choose(id) }, startGroup = g?.key))
        }
    }

    private fun choose(id: ExerciseId) {
        item.switchTo(fit.kb.exercise(id))
        onDone(true)
        main.popTo { it is PastePlanScreen }
    }
}

/** Plano recebido por código: mostra o que veio e salva (com os exercícios personalizados dele). */
class ReceivedPlanScreen(private val item: SharedItem.Plan, private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title = "Plano recebido"

    override fun build(root: LinearLayout) {
        val d = item.draft
        root.h1(d.name)
        root.muted(listOfNotNull(d.author?.let { "De $it" }, "${d.days.size} dia(s)", "${d.exerciseCount} exercícios").joinToString(" · "), 14f)
        d.notes?.let { root.card { muted(it, 14f) } }
        if (item.customExercises.isNotEmpty()) root.muted("Traz ${item.customExercises.size} exercício(s) personalizado(s): ${item.customExercises.joinToString { it.name }}", 12f)
        d.days.forEach { day ->
            root.card {
                h3("${day.name} · ${dayShort(day.day)}")
                day.items.forEach { i ->
                    val name = fit.kb.exerciseOrNull(i.exerciseId)?.name ?: item.customExercises.firstOrNull { it.id == i.exerciseId.value }?.name ?: i.exerciseId.value
                    itemKv(name, i.summary(fit.kb.exerciseOrNull(i.exerciseId)).substringBefore(" · RIR") + (i.superset?.let { " · bi-set $it" } ?: ""), bottom = 3)
                }
            }
        }
        when (target) {
            is PlanTarget.Mine -> {
                root.button("Usar este plano") { receive(activate = true) }
                root.button("Guardar sem usar agora", Btn.SECONDARY) { receive(activate = false) }
                root.button("Editar antes", Btn.GHOST) { ensureCustom(); push(PlanEditorScreen(item.draft.deepCopy().also { it.source = PlanSource.IMPORTED; it.programId = null })) }
            }
            is PlanTarget.Student -> root.button("Abrir no editor do aluno") { ensureCustom(); push(PlanEditorScreen(item.draft.deepCopy(), target)) }
        }
    }

    /** Exercícios personalizados que vieram no código: salva e recarrega antes de editar. */
    private fun ensureCustom() {
        if (fit.receivePlanExercisesOnly(item)) main.reloadFit()
    }

    private fun receive(activate: Boolean) {
        var id = fit.receivePlan(item, activate)
        if (id == null && fit.reloadNeeded) id = main.reloadFit().receivePlan(item, activate)
        if (id == null) { main.toast("Não foi possível salvar o plano"); return }
        main.toast(if (activate) "Plano em uso — bom treino!" else "Plano guardado em Meus treinos")
        main.setRoot(HomeScreen())
        if (!activate) main.push(PlansScreen())
    }
}

/** Relatório de um aluno recebido por código (modo personal). */
class ReceivedReportScreen(private val r: StudentReport) : Screen() {
    override val title = "Relatório recebido"

    override fun build(root: LinearLayout) {
        root.reportView(r, fit.kb)
        val match = fit.students().firstOrNull { PlanText.normalize(it.name) == PlanText.normalize(r.student) }
        root.button(if (match != null) "Guardar no aluno ${match.name}" else "Guardar (cria o aluno ${r.student})") {
            try {
                val id = fit.receiveReport(r, match?.id)
                main.toast("Relatório guardado")
                main.setRoot(HomeScreen())
                main.push(CoachScreen())
                main.push(StudentScreen(id))
            } catch (e: IllegalArgumentException) {
                main.toast(e.message ?: "Não foi possível guardar")
            }
        }
    }
}

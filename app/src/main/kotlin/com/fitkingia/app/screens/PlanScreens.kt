package com.fitkingia.app.screens

import android.view.Gravity
import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.figure.exerciseFigureCard
import com.fitkingia.app.figure.exerciseThumb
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

/** "3 × 8–12 · RIR 2 · 1:30" (e o bloco da supersérie). */
internal fun PlanItem.summary(ex: Exercise?): String {
    val target = if (ex?.timed == true) "${holdMin ?: 20}–${holdMax ?: holdMin ?: 45} s" else if (repsMin == repsMax) "$repsMin" else "$repsMin–$repsMax"
    return "$sets × $target · RIR $rir · ${Dates.mmss(restSeconds)}"
}

internal fun dayShort(d: DayOfWeek?) = d?.ptCapitalized()?.take(3) ?: "Livre"

/** Como começar um plano: colando o texto, montando do zero pelo catálogo ou de um modelo. */
class NewPlanScreen(private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title = "Novo plano"

    override fun build(root: LinearLayout) {
        fun item(icon: String, name: String, desc: String, go: () -> Unit) =
            root.card(onClick = go) { text("$icon  $name", 16f, bold = true, bottom = 2); muted(desc) }
        item("📋", "Colar o treino em texto", "Cole a ficha do jeito que estiver (WhatsApp, nota, personal). O app reconhece dias, exercícios, séries e técnicas; você confere e ajusta.") {
            push(PastePlanScreen(target = target))
        }
        item("✍️", "Montar do zero", "Escolha os dias e os exercícios por grupo muscular (Peito, Costas, Glúteos…), com figura e para que serve cada um.") {
            push(PlanEditorScreen(PlanDraft(name = "Meu treino").also { it.days += PlanDay("d1", "Treino A") }, target))
        }
        item("📚", "Começar de um modelo", "Corpo inteiro, superior/inferior, empurrar/puxar/pernas, força, glúteos, em casa… e ajuste do seu jeito.") { push(TemplatesScreen(target)) }
        if (target == PlanTarget.Mine) {
            item("📥", "Importar histórico de outro app", "Arquivo CSV com seus treinos passados (cargas e repetições).") { push(DataScreen()) }
        }
    }
}

/** "Meus treinos": os planos salvos, qual está ativo e o que fazer com cada um. */
class PlansScreen : Screen() {
    override val title = "Meus treinos"

    override fun build(root: LinearLayout) {
        val plans = fit.plans()
        root.button("＋  Novo plano") { push(NewPlanScreen()) }
        root.button("📥  Receber treino (código ou texto)", Btn.SECONDARY) { push(PastePlanScreen()) }
        if (plans.isEmpty()) {
            root.card { body("Nenhum plano ainda. Monte o seu, cole o do personal ou comece de um modelo.") }
            return
        }
        root.h2("Planos")
        for (p in plans) {
            root.card(stroke = if (p.active) C.accent else null) {
                row(bottom = 2) {
                    val t = text(p.name, 16f, bold = true, bottom = 0)
                    t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    if (p.active) badge("Em uso", C.accent, bottom = 0)
                }
                muted("${p.meta.source.label}${p.meta.author?.let { " · de $it" } ?: ""} · ${p.sessions} treino(s) · ${p.exercises} exercícios · ${Dates.short(p.createdAt.toLocalDate())}")
                buttonRow(
                    Triple("✏️ Editar", Btn.SECONDARY) { fit.planDraft(p.id)?.let { push(PlanEditorScreen(it)) } },
                    Triple("📤 Enviar", Btn.SECONDARY) { fit.planDraft(p.id)?.let { d -> main.shareText("Treino ${d.name}", fit.planShareMessage(d)) } },
                    bottom = 6,
                )
                if (!p.active) buttonRow(
                    Triple("Usar este", Btn.PRIMARY) { fit.activatePlan(p.id); main.toast("${p.name} em uso"); refresh() },
                    Triple("Apagar", Btn.DANGER) {
                        main.confirm("Apagar ${p.name}?", "Os treinos já feitos continuam no histórico.", "Apagar", danger = true) { fit.deletePlan(p.id); refresh() }
                    },
                    bottom = 2,
                ) else if (plans.size == 1) button("Apagar", Btn.GHOST, bottom = 2) {
                    main.confirm("Apagar ${p.name}?", "Sem plano, a tela Hoje fica vazia até você montar ou receber outro. Os treinos feitos continuam no histórico.", "Apagar", danger = true) {
                        fit.deletePlan(p.id); refresh()
                    }
                }
            }
        }
        root.muted("O app segue o plano em uso como ele é: sugere cargas, adapta o dia quando você pede e mostra avisos — não troca seus exercícios sozinho.", 12f)
    }
}

/**
 * Editor de plano: dias, exercícios, séries, repetições, RIR, descanso, supersérie e anotações. Mostra a
 * análise do plano (tempo por dia, volume semanal, avisos) sem mudar nada.
 */
class PlanEditorScreen(private val draft: PlanDraft, private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title get() = if (target is PlanTarget.Student) "Plano do aluno" else if (draft.programId == null) "Novo plano" else "Editar plano"
    private var dirty = draft.programId == null
    private var showVolume = false
    /** Modo "Reordenar": setas em cada dia e exercício (tocar no exercício deixa de abrir a edição). */
    private var reorder = false

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        root.label("Nome do plano")
        root.input(draft.name, "Ex.: ABC da academia") { draft.name = it; dirty = true }
        val conv = fit.previewPlan(draft)
        val sessions = conv.program.sessions.associateBy { it.key }
        if (draft.days.isNotEmpty() && (draft.days.size > 1 || draft.exerciseCount > 1)) {
            root.button(if (reorder) "✓  Pronto (sair do modo reordenar)" else "↕️  Reordenar dias e exercícios", if (reorder) Btn.PRIMARY else Btn.SECONDARY) {
                reorder = !reorder; refresh()
            }
        }
        draft.days.forEachIndexed { di, day ->
            root.card(bottom = 10, stroke = if (reorder) C.accent else null) {
                row(bottom = 4) {
                    val t = text(day.name.ifBlank { "Treino" }, 17f, bold = true, bottom = 0)
                    t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    if (reorder) {
                        arrows("dia ${day.name}", di > 0, di < draft.days.lastIndex,
                            up = { draft.days.add(di - 1, draft.days.removeAt(di)); dirty = true; refresh() },
                            down = { draft.days.add(di + 1, draft.days.removeAt(di)); dirty = true; refresh() })
                    } else badge(dayShort(day.day), if (day.day != null) C.fact else C.muted, bottom = 0)
                }
                if (!reorder) sessions[day.key]?.let { s -> muted("~${s.estimatedMinutes} min${s.budgetMinutes?.let { b -> " · você tem $b min nesse dia" } ?: ""}", 12f) }
                if (!reorder) day.notes?.takeIf { it.isNotBlank() }?.let { n -> muted("📝 " + n.replace("\n", " · "), 12f) }
                day.items.forEachIndexed { ii, item ->
                    val ex = kb.exerciseOrNull(item.exerciseId)
                    val shown = item.label?.takeIf { it.isNotBlank() } ?: ex?.name
                    val r = row(bottom = 2, gravity = Gravity.TOP) {
                        val c = column(bottom = 0) {
                            text("${ii + 1}. ${shown ?: "Exercício removido (${item.exerciseId.value})"}", 15f, if (ex == null) C.danger else C.text, bottom = 0)
                            if (ex != null && shown != ex.name) muted("≈ ${ex.name}", 12f)
                            if (!reorder) muted(item.summary(ex) + (item.note?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), 12f)
                        }
                        c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        if (reorder) arrows(shown ?: "exercício", ii > 0, ii < day.items.lastIndex,
                            up = { day.items.add(ii - 1, day.items.removeAt(ii)); dirty = true; refresh() },
                            down = { day.items.add(ii + 1, day.items.removeAt(ii)); dirty = true; refresh() })
                        else item.superset?.let { badge("Bi-set $it", C.ai, bottom = 0) }
                    }
                    r.setPadding(0, dp(6), 0, dp(6))
                    if (!reorder) {
                        r.isClickable = true
                        r.background = ripple(rounded(C.surface, dp(8).toFloat()), dp(8).toFloat())
                        r.contentDescription = "Editar ${shown ?: "exercício"}"
                        r.setOnClickListener { push(PlanItemScreen(draft, di, ii) { dirty = true }) }
                    }
                }
                if (day.items.isEmpty()) muted("Sem exercícios ainda.", 13f)
                if (reorder) return@card
                space(4)
                buttonRow(
                    Triple("＋ Exercício", Btn.SECONDARY) {
                        push(ExercisePickerScreen("Adicionar a ${day.name}") { id ->
                            val ex = fit.kb.exercise(id)
                            val role = if (ex.mechanic == Mechanic.COMPOUND && day.items.count { fit.kb.exerciseOrNull(it.exerciseId)?.mechanic == Mechanic.COMPOUND } < 2) SlotRole.MAIN
                            else if (ex.mechanic == Mechanic.COMPOUND) SlotRole.SECONDARY else SlotRole.ACCESSORY
                            day.items += Plans.defaultItem(ex, role, fit.kb, fit.profile()?.focus ?: TrainingFocus.HYPERTROPHY)
                            dirty = true
                        })
                    },
                    Triple("⚙️ Dia", Btn.GHOST) { push(PlanDayScreen(draft, di) { dirty = true }) },
                    bottom = 2,
                )
            }
        }
        if (reorder) return
        root.button("＋  Adicionar dia de treino", Btn.SECONDARY) {
            val letter = ('A' + draft.days.size).toString()
            draft.days += PlanDay(draft.newDayKey(), "Treino $letter")
            dirty = true
            refresh()
        }
        root.label("Observações (aparecem no Por quê)")
        root.input(draft.notes.orEmpty(), "Ex.: progressão de carga quando fizer o topo das repetições", lines = 2) { draft.notes = it.ifBlank { null }; dirty = true }

        if (draft.exerciseCount > 0) {
            root.h2("Análise do plano")
            root.card {
                muted("O app não muda nada: só compara com as faixas de volume das regras e com o seu tempo.", 12f)
                conv.program.warnings.forEach { explanation(it, 13f) }
                if (conv.program.warnings.isEmpty()) explanation(com.fitkingia.core.explain.Explanation.rule("Volume semanal dentro das faixas para os músculos acompanhados e treinos dentro do tempo informado."), 13f)
                if (conv.skipped > 0) muted("${conv.skipped} exercício(s) não existem mais no banco e ficam de fora.", 12f)
                button(if (showVolume) "Esconder volume por músculo" else "Ver volume por músculo (séries/semana)", Btn.GHOST, bottom = 2) { showVolume = !showVolume; refresh() }
                if (showVolume) kb.trackedMuscles.forEach { m ->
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

    /** Setas ↑ ↓ do modo reordenar (a desabilitada fica apagada e não responde). */
    private fun LinearLayout.arrows(what: String, canUp: Boolean, canDown: Boolean, up: () -> Unit, down: () -> Unit) {
        for ((sym, ok, go, verb) in listOf(Quad("↑", canUp, up, "Subir"), Quad("↓", canDown, down, "Descer"))) {
            val b = button(sym, Btn.SECONDARY, bottom = 0, width = dp(46), enabled = ok) { go() }
            b.setPadding(0, dp(8), 0, dp(8))
            b.contentDescription = "$verb $what"
            (b.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(6)
        }
    }

    private data class Quad(val a: String, val b: Boolean, val c: () -> Unit, val d: String)

    override fun footer(root: LinearLayout) {
        if (reorder) { root.button("✓  Pronto") { reorder = false; refresh() }; return }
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

/** Um dia do plano: nome, dia da semana, ordem e apagar. */
class PlanDayScreen(private val draft: PlanDraft, private val index: Int, private val onChange: () -> Unit) : Screen() {
    override val title = "Dia de treino"

    override fun build(root: LinearLayout) {
        val day = draft.days.getOrNull(index) ?: run { pop(); return }
        root.label("Nome")
        root.input(day.name, "Ex.: Treino A — peito e tríceps") { day.name = it; onChange() }
        root.label("Dia da semana")
        root.chips(listOf<Pair<DayOfWeek?, String>>(null to "Sem dia fixo") + DayOfWeek.values().map { it to it.ptCapitalized() }, { it == day.day }, small = true) {
            day.day = it; onChange(); refresh()
        }
        val taken = draft.days.filterIndexed { i, d -> i != index && d.day != null && d.day == day.day }
        if (taken.isNotEmpty()) root.card(stroke = C.warning) { muted("${taken.first().name} também está nesse dia: só o primeiro aparece no dia.") }
        root.muted("Sem dia fixo: o treino fica na lista e você escolhe quando fazer (Hoje → Trocar o treino de hoje).", 12f)
        root.label("Observações do dia (cardio, aquecimento, recados)")
        root.input(day.notes.orEmpty(), "Ex.: Cardio 20 min na esteira no fim", lines = 2) { day.notes = it.trim().ifBlank { null }; onChange() }
        root.muted("Aparecem no Hoje e no treino. Uma por linha.", 12f)
        root.buttonRow(
            Triple("↑ Subir", Btn.SECONDARY) { if (index > 0) { draft.days.add(index - 1, draft.days.removeAt(index)); onChange(); pop() } },
            Triple("↓ Descer", Btn.SECONDARY) { if (index < draft.days.lastIndex) { draft.days.add(index + 1, draft.days.removeAt(index)); onChange(); pop() } },
        )
        root.button("Duplicar este dia", Btn.SECONDARY) {
            draft.days.add(index + 1, day.copy(key = draft.newDayKey(), name = "${day.name} (cópia)", day = null, items = day.items.map { it.copy() }.toMutableList()))
            onChange(); pop()
        }
        root.button("Apagar este dia", Btn.DANGER) {
            main.confirm("Apagar ${day.name}?", "Os exercícios deste dia saem do plano.", "Apagar", danger = true) { draft.days.removeAt(index); onChange(); pop() }
        }
    }
}

/** Um exercício do plano: séries, repetições, RIR, descanso, supersérie, observação, ordem, trocar e remover. */
class PlanItemScreen(private val draft: PlanDraft, private val dayIndex: Int, private var itemIndex: Int, private val onChange: () -> Unit) : Screen() {
    override val title = "Exercício do plano"

    override fun build(root: LinearLayout) {
        val day = draft.days.getOrNull(dayIndex) ?: run { pop(); return }
        val item = day.items.getOrNull(itemIndex) ?: run { pop(); return }
        val ex = fit.kb.exerciseOrNull(item.exerciseId)
        root.h1(item.label?.takeIf { it.isNotBlank() } ?: ex?.name ?: item.exerciseId.value)
        root.label("Nome no seu plano")
        root.input(item.label ?: ex?.name.orEmpty(), "Como está na sua ficha") { v ->
            item.label = v.trim().takeIf { it.isNotEmpty() && it != ex?.name }; onChange()
        }
        root.card(bottom = 8) {
            label("Exercício do app (figura, cargas e histórico)")
            text(ex?.name ?: "Exercício removido (${item.exerciseId.value})", 15f, if (ex == null) C.danger else C.text, bold = true, bottom = 2)
            if (ex != null) muted("${fit.kb.patternName(ex.pattern)} · ${ex.primaryMuscles.joinToString { fit.kb.muscleName(it) }}", 12f)
            muted("Reconheceu errado? Toque em Trocar: o nome da sua ficha continua o mesmo.", 12f)
        }
        root.buttonRow(
            Triple("🔁 Trocar exercício", Btn.SECONDARY) {
                push(ExercisePickerScreen("Trocar ${ex?.name ?: "exercício"}") { id ->
                    val n = fit.kb.exercise(id)
                    item.exerciseId = id
                    if (n.timed) { item.holdMin = item.holdMin ?: 20; item.holdMax = item.holdMax ?: 45 } else { item.holdMin = null; item.holdMax = null }
                    onChange()
                })
            },
            Triple("ℹ️ Como fazer", Btn.GHOST) { ex?.let { push(ExerciseInfoScreen(it)) } },
        )
        root.label("Séries")
        root.stepper(item.sets.toString(), if (item.sets == 1) "série" else "séries", steps = listOf(
            "−1" to { item.sets = (item.sets - 1).coerceIn(Plans.SETS); onChange(); refresh() },
            "+1" to { item.sets = (item.sets + 1).coerceIn(Plans.SETS); onChange(); refresh() },
        ))
        if (ex?.timed == true) {
            root.label("Tempo por série (segundos)")
            val a = item.holdMin ?: 20
            val b = item.holdMax ?: a
            root.stepper("$a–$b", "s", steps = listOf(
                "−5" to { item.holdMin = (a - 5).coerceAtLeast(5); item.holdMax = b.coerceAtLeast(item.holdMin!!); onChange(); refresh() },
                "+5" to { item.holdMin = (a + 5).coerceAtMost(600); item.holdMax = b.coerceAtLeast(item.holdMin!!); onChange(); refresh() },
            ))
            root.stepper("até $b", "s", steps = listOf(
                "−5" to { item.holdMax = (b - 5).coerceAtLeast(a); onChange(); refresh() },
                "+5" to { item.holdMax = (b + 5).coerceAtMost(600); onChange(); refresh() },
            ))
        } else {
            root.label("Repetições — mínimo")
            root.stepper(item.repsMin.toString(), repetitionsUnit(item.repsMin), steps = listOf(
                "−1" to { item.repsMin = (item.repsMin - 1).coerceIn(Plans.REPS); onChange(); refresh() },
                "+1" to { item.repsMin = (item.repsMin + 1).coerceIn(Plans.REPS); item.repsMax = item.repsMax.coerceAtLeast(item.repsMin); onChange(); refresh() },
            ))
            root.label("Repetições — máximo")
            root.stepper(item.repsMax.toString(), repetitionsUnit(item.repsMax), steps = listOf(
                "−1" to { item.repsMax = (item.repsMax - 1).coerceIn(Plans.REPS).coerceAtLeast(item.repsMin); onChange(); refresh() },
                "+1" to { item.repsMax = (item.repsMax + 1).coerceIn(Plans.REPS); onChange(); refresh() },
            ))
            root.chips(listOf(5 to 5, 6 to 8, 8 to 12, 10 to 15, 12 to 15, 15 to 20).map { it to "${it.first}–${it.second}" }, { false }, small = true) { (a, b) ->
                item.repsMin = a; item.repsMax = b; onChange(); refresh()
            }
        }
        root.label("Repetições sobrando no fim da série (RIR)")
        root.chips(Plans.RIR.map { it to if (it == 0) "0 (falha)" else it.toString() }, { it == item.rir }, small = true) { item.rir = it; onChange(); refresh() }
        root.label("Descanso")
        root.chips(listOf(30, 45, 60, 75, 90, 120, 150, 180, 240).map { it to Dates.mmss(it) }, { it == item.restSeconds }, small = true) {
            item.restSeconds = it; onChange(); refresh()
        }
        root.label("Supersérie (bi-set): mesma letra = um depois do outro")
        root.chips(listOf<String?>(null, "A", "B", "C", "D").map { it to (it ?: "Nenhuma") }, { it == item.superset }, small = true) {
            item.superset = it; onChange(); refresh()
        }
        if (item.superset != null) {
            val mates = day.items.filterIndexed { i, o -> i != itemIndex && o.superset == item.superset }
            root.muted(if (mates.isEmpty()) "Marque com a mesma letra o exercício que vem junto (de preferência logo abaixo)."
                else "Junto com: ${mates.joinToString { fit.kb.exerciseOrNull(it.exerciseId)?.name ?: "?" }}. O descanso vem no fim da volta.", 12f)
        }
        root.label("Observação")
        root.input(item.note.orEmpty(), "Ex.: pegada fechada, cadência 3 s na descida") { item.note = it.ifBlank { null }; onChange() }
        root.buttonRow(
            Triple("↑ Subir", Btn.SECONDARY) { if (itemIndex > 0) { day.items.add(itemIndex - 1, day.items.removeAt(itemIndex)); itemIndex--; onChange(); refresh() } },
            Triple("↓ Descer", Btn.SECONDARY) { if (itemIndex < day.items.lastIndex) { day.items.add(itemIndex + 1, day.items.removeAt(itemIndex)); itemIndex++; onChange(); refresh() } },
        )
        root.button("Remover do plano", Btn.DANGER) { day.items.removeAt(itemIndex); onChange(); pop() }
        root.button("Pronto") { pop() }
    }
}

/**
 * Escolher um exercício: catálogo por grupo muscular (Peito, Costas, Glúteos…) com figura e "para que serve",
 * busca por nome e filtro de equipamento; ou criar um personalizado. Tocar no exercício escolhe.
 */
class ExercisePickerScreen(
    private val heading: String = "Escolher exercício",
    /** null = só consultar o catálogo (Mais → Exercícios): tocar abre o exercício. */
    private val onPick: ((ExerciseId) -> Unit)?,
) : Screen() {
    override val title get() = group?.let { "${it.emoji} ${it.title}" } ?: heading
    override val page get() = if (group == null) 0 else 1
    private var query = ""
    private var group: ExerciseCatalog.Group? = null
    private var equipment = "all"
    private var results: LinearLayout? = null

    override fun build(root: LinearLayout) {
        if (group != null) root.muted(heading, 13f)
        root.input(query, "Buscar: supino, puxada, glúteo…") { query = it; fill() }
        val profileEquipment = fit.profile()?.equipment
        val eq = listOfNotNull("all" to "Todo equipamento", profileEquipment?.let { "mine" to "O que eu tenho" }, "none" to "Sem equipamento",
            "dumbbells" to "Halteres", "machine" to "Máquinas", "cable" to "Polia", "barbell" to "Barra")
        root.chips(eq, { it == equipment }, small = true) { equipment = it; refresh() }
        results = root.column(bottom = 0)
        fill()
        val pick = onPick ?: return
        root.button("＋  Criar exercício personalizado", Btn.GHOST) {
            push(CustomExerciseScreen { id -> pick(id); main.popTo { it !is CustomExerciseScreen && it !is ExercisePickerScreen } })
        }
    }

    override fun onBack(): Boolean {
        if (group == null) return false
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
            query.isNotBlank() -> search(box)
            g == null -> groups(box)
            else -> groupList(box, g)
        }
    }

    private fun search(box: LinearLayout) {
        val list = fit.kb.exercises.filter { equipmentOk(it) && matchesQuery(it) }
            .sortedWith(compareBy<Exercise> { !CustomExercises.isCustom(it.id) }.thenByDescending { it.staple }.thenBy { it.name })
        if (list.isEmpty()) {
            box.muted("Nada encontrado. Tente outra palavra, escolha um grupo (apague a busca) ou crie um exercício personalizado.", 14f)
            return
        }
        val shown = list.take(40)
        shown.forEach { exerciseRow(box, it) }
        if (list.size > shown.size) box.muted("Mais ${list.size - shown.size} — refine a busca.", 12f)
    }

    /** Índice: um cartão por grupo muscular, com a figura do exercício mais usado do grupo. */
    private fun groups(box: LinearLayout) {
        box.label("Grupos musculares")
        val listings = ExerciseCatalog.listings(fit.kb, ::equipmentOk)
        listings.chunked(2).forEach { pair ->
            val r = box.row(bottom = 8, gravity = Gravity.TOP) {}
            pair.forEachIndexed { i, l ->
                val c = r.card(bottom = 0, onClick = { group = l.group; main.refreshTop(this) }) {
                    setGravity(Gravity.CENTER_HORIZONTAL)
                    (l.focused.firstOrNull() ?: l.alsoWorks.firstOrNull())?.let { exerciseThumb(it, 72) }
                    text(l.group.title.uppercase(), 15f, bold = true, bottom = 0, gravity = Gravity.CENTER)
                    muted(if (l.size == 1) "1 exercício" else "${l.size} exercícios", 12f).gravity = Gravity.CENTER
                }
                c.contentDescription = "${l.group.title}, ${l.size} exercícios"
                c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = r.dp(8) }
            }
            if (pair.size == 1) r.addView(android.view.View(r.context), LinearLayout.LayoutParams(0, 0, 1f).apply { leftMargin = r.dp(8) })
        }
    }

    private fun groupList(box: LinearLayout, g: ExerciseCatalog.Group) {
        box.chips(ExerciseCatalog.GROUPS.map { it.key to it.title }, { it == g.key }, small = true) { k ->
            group = ExerciseCatalog.group(k); main.refreshTop(this)
        }
        val l = ExerciseCatalog.listing(fit.kb, g, ::equipmentOk)
        if (l.size == 0) { box.muted("Nenhum exercício de ${g.title.lowercase()} com esse equipamento.", 14f); return }
        box.muted(if (onPick != null) "Toque no exercício para escolher; “Como fazer” mostra o movimento e os cuidados." else "Toque no exercício para ver o movimento, o passo a passo e os cuidados.", 12f)
        if (l.focused.isNotEmpty()) {
            box.label("Foco em ${g.title.lowercase()}")
            l.focused.forEach { exerciseRow(box, it) }
        }
        if (l.alsoWorks.isNotEmpty()) {
            box.label("Também trabalham ${g.title.lowercase()}")
            box.muted("O foco destes é outro músculo, mas ${g.title.lowercase()} também trabalha bastante.", 12f)
            l.alsoWorks.forEach { exerciseRow(box, it) }
        }
    }

    private fun exerciseRow(box: LinearLayout, ex: Exercise) {
        val kb = fit.kb
        val p = ExerciseCatalog.purpose(ex, kb)
        box.card(bottom = 8, onClick = { if (onPick != null) pick(ex.id) else push(ExerciseInfoScreen(ex)) }) {
            row(bottom = 4, gravity = Gravity.TOP) {
                exerciseThumb(ex, 84)
                val c = column(bottom = 0) {
                    text((if (CustomExercises.isCustom(ex.id)) "⭐ " else "") + ex.name, 15f, bold = true, bottom = 2)
                    text("Bom para: ${p.focus}", 13f, C.text, bottom = 1)
                    p.also?.let { muted("Também: $it", 12f) }
                    muted(p.how, 12f)
                }
                c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12) }
            }
            if (onPick != null) button("ℹ️  Como fazer", Btn.GHOST, bottom = 2) { push(ExerciseInfoScreen(ex) { pick(ex.id) }) }
        }
    }

    private fun pick(id: ExerciseId) {
        onPick?.invoke(id) ?: return
        // Quem escolheu pode já ter navegado (ex.: troca no treino volta direto ao treino).
        if (main.current === this) pop()
        else if (main.current is ExerciseInfoScreen) main.popTo { it !is ExerciseInfoScreen && it !is ExercisePickerScreen }
    }
}

/** Um exercício do catálogo: figura animada, para que serve, passo a passo e cuidados; e escolher. */
class ExerciseInfoScreen(private val ex: Exercise, private val onPick: (() -> Unit)? = null) : Screen() {
    override val title get() = ex.name

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        val p = ExerciseCatalog.purpose(ex, kb)
        root.exerciseFigureCard(ex)
        root.card {
            label("Para que serve")
            kv("Foco", p.focus)
            p.also?.let { kv("Também trabalha", it) }
            kv("Movimento", p.how)
            p.pattern?.let { muted(it, 13f) }
            kv("Dificuldade", "${ex.difficulty}/5")
            muted("Dados do banco de exercícios do app.", 11f)
        }
        if (ex.instructions.isNotEmpty()) { root.h2("Passo a passo"); root.card { ex.instructions.forEachIndexed { i, s -> body("${i + 1}. $s") } } }
        if (ex.commonMistakes.isNotEmpty()) { root.h2("Erros comuns"); root.card { bullets(ex.commonMistakes) } }
        if (ex.safetyNotes.isNotEmpty()) { root.h2("Segurança"); root.card(stroke = C.warning) { bullets(ex.safetyNotes) } }
        if (ex.progressionMethods.isNotEmpty()) { root.h2("Como progredir"); root.card { bullets(ex.progressionMethods) } }
    }

    override fun footer(root: LinearLayout) {
        val pick = onPick ?: return
        root.button("＋  Escolher este exercício") { pick() }
    }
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
                        Triple("Escolher", Btn.SECONDARY) { push(ExercisePickerScreen("“${u.text}”") { id -> chosen[i] = id }) },
                        Triple("Ignorar", Btn.GHOST) { chosen[i] = null; refresh() },
                        bottom = 2,
                    )
                }
            }
        }
        if (p.ignored.isNotEmpty()) root.muted("Linhas não usadas: ${p.ignored.take(6).joinToString(" · ")}${if (p.ignored.size > 6) "…" else ""}", 12f)
        draft.notes?.takeIf { it.isNotBlank() }?.let { n -> root.card { label("Observações do plano"); muted(n, 13f) } }
        draft.days.forEachIndexed { di, d ->
            root.card {
                row(bottom = 2) {
                    val t = text(d.name, 16f, bold = true, bottom = 0)
                    t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    badge(dayShort(d.day), if (d.day != null) C.fact else C.muted, bottom = 0)
                }
                d.notes?.takeIf { it.isNotBlank() }?.let { muted("📝 " + it.replace("\n", " · "), 12f) }
                d.items.forEachIndexed { ii, item ->
                    val ex = kb.exerciseOrNull(item.exerciseId)
                    val name = item.label?.takeIf { it.isNotBlank() } ?: ex?.name ?: "?"
                    val guess = (di to ii) in unsure
                    val r = column(bottom = 2) {
                        text("${ii + 1}. $name", 15f, bold = true, bottom = 0)
                        when {
                            guess -> text("❓ ≈ ${ex?.name} — toque para conferir", 12f, C.warning, bottom = 0)
                            ex != null && ex.name != name -> text("= ${ex.name}", 12f, C.success, bottom = 0)
                        }
                        muted(item.summary(ex).substringBefore(" · RIR") + (if (item.rir == 0) " · até a falha" else "") +
                            (item.superset?.let { " · bi-set $it" } ?: "") + (item.note?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), 12f)
                    }
                    r.setPadding(0, dp(6), 0, dp(6))
                    r.isClickable = true
                    r.background = ripple(rounded(C.surface, dp(8).toFloat()), dp(8).toFloat())
                    r.contentDescription = "Conferir $name"
                    r.setOnClickListener { push(PasteItemScreen(item, guess) { confirmed -> if (confirmed) unsure.remove(di to ii) }) }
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

/** Conferir um exercício lido do texto: nome da ficha, exercício do app (com figura) e trocar. */
class PasteItemScreen(private val item: PlanItem, private val guess: Boolean, private val onDone: (Boolean) -> Unit) : Screen() {
    override val title = "Conferir exercício"

    override fun build(root: LinearLayout) {
        val ex = fit.kb.exerciseOrNull(item.exerciseId)
        root.label("Na sua ficha")
        root.h1(item.label?.takeIf { it.isNotBlank() } ?: ex?.name ?: "?")
        root.label(if (guess) "Palpite do app" else "Exercício do app")
        if (ex != null) {
            val p = ExerciseCatalog.purpose(ex, fit.kb)
            root.card(stroke = if (guess) C.warning else null) {
                row(bottom = 4, gravity = Gravity.TOP) {
                    exerciseThumb(ex, 84)
                    val c = column(bottom = 0) {
                        text(ex.name, 15f, bold = true, bottom = 2)
                        text("Bom para: ${p.focus}", 13f, bottom = 1)
                        muted(p.how, 12f)
                    }
                    c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply { leftMargin = dp(12) }
                }
                button("ℹ️  Como fazer", Btn.GHOST, bottom = 2) { push(ExerciseInfoScreen(ex)) }
            }
        }
        root.muted(if (guess) "O app não achou esse nome exato no banco e escolheu pelo tipo de movimento. Se não for esse, troque: o nome da sua ficha continua igual."
            else "O nome da sua ficha continua igual; o exercício do app dá a figura, as cargas sugeridas e o histórico.", 12f)
        if (guess) root.button("✅  Está certo") { onDone(true); pop() }
        root.button("🔁  Trocar exercício", if (guess) Btn.SECONDARY else Btn.PRIMARY) {
            push(ExercisePickerScreen("“${item.label ?: ex?.name.orEmpty()}”") { id ->
                val n = fit.kb.exercise(id)
                item.exerciseId = id
                if (n.timed) { item.holdMin = item.holdMin ?: 30; item.holdMax = item.holdMax ?: item.holdMin } else { item.holdMin = null; item.holdMax = null }
                onDone(true)
                main.popTo { it is PastePlanScreen }
            })
        }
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

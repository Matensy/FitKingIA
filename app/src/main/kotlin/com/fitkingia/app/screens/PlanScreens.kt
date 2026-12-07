package com.fitkingia.app.screens

import android.view.Gravity
import android.widget.LinearLayout
import com.fitkingia.app.Screen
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

/** Como começar um plano: do zero, colando, de um modelo ou do motor. */
class NewPlanScreen(private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title = "Novo plano"

    override fun build(root: LinearLayout) {
        fun item(icon: String, name: String, desc: String, go: () -> Unit) =
            root.card(onClick = go) { text("$icon  $name", 16f, bold = true, bottom = 2); muted(desc) }
        item("✍️", "Montar do zero", "Escolha os dias, os exercícios, as séries e as repetições.") {
            push(PlanEditorScreen(PlanDraft(name = "Meu treino").also { it.days += PlanDay("d1", "Treino A") }, target))
        }
        item("📋", "Colar o treino em texto", "Cole a ficha (do WhatsApp, de uma nota ou do personal) e o app lê os exercícios.") { push(PastePlanScreen(target = target)) }
        item("📚", "Começar de um modelo", "Corpo inteiro, superior/inferior, empurrar/puxar/pernas, força, glúteos, em casa…") { push(TemplatesScreen(target)) }
        if (target == PlanTarget.Mine) {
            item("🤖", "Gerado pelo app", "O motor monta pelo seu perfil (objetivo, dias e equipamento) e você ajusta o que quiser.") {
                main.background({ fit.engineDraft() }) { r ->
                    val d = r.getOrNull()
                    if (d == null) {
                        main.toast("Para o app montar, responda o questionário completo")
                        push(QuestionnaireScreen(fit.currentAnswers()))
                    } else push(PlanEditorScreen(d, target))
                }
            }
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

    override fun build(root: LinearLayout) {
        val kb = fit.kb
        root.label("Nome do plano")
        root.input(draft.name, "Ex.: ABC da academia") { draft.name = it; dirty = true }
        val conv = fit.previewPlan(draft)
        val sessions = conv.program.sessions.associateBy { it.key }
        draft.days.forEachIndexed { di, day ->
            root.card(bottom = 10) {
                row(bottom = 4) {
                    val t = text(day.name.ifBlank { "Treino" }, 17f, bold = true, bottom = 0)
                    t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    badge(dayShort(day.day), if (day.day != null) C.fact else C.muted, bottom = 0)
                }
                sessions[day.key]?.let { s -> muted("~${s.estimatedMinutes} min${s.budgetMinutes?.let { b -> " · você tem $b min nesse dia" } ?: ""}", 12f) }
                day.items.forEachIndexed { ii, item ->
                    val ex = kb.exerciseOrNull(item.exerciseId)
                    val r = row(bottom = 2, gravity = Gravity.TOP) {
                        val c = column(bottom = 0) {
                            text("${ii + 1}. ${ex?.name ?: "Exercício removido (${item.exerciseId.value})"}", 15f, if (ex == null) C.danger else C.text, bottom = 0)
                            muted(item.summary(ex) + (item.note?.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), 12f)
                        }
                        c.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        item.superset?.let { badge("Bi-set $it", C.ai, bottom = 0) }
                    }
                    r.setPadding(0, dp(6), 0, dp(6))
                    r.isClickable = true
                    r.background = ripple(rounded(C.surface, dp(8).toFloat()), dp(8).toFloat())
                    r.contentDescription = "Editar ${ex?.name ?: "exercício"}"
                    r.setOnClickListener { push(PlanItemScreen(draft, di, ii) { dirty = true }) }
                }
                if (day.items.isEmpty()) muted("Sem exercícios ainda.", 13f)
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

    override fun footer(root: LinearLayout) {
        val label = when (target) {
            is PlanTarget.Student -> "Salvar plano do aluno"
            else -> if (draft.programId == null) "Salvar e usar este plano" else "Salvar alterações"
        }
        root.button(label, enabled = draft.exerciseCount > 0) { save() }
    }

    private fun save() {
        try {
            when (target) {
                is PlanTarget.Mine -> {
                    fit.savePlan(draft)
                    dirty = false
                    main.toast("Plano salvo e em uso")
                    main.setRoot(HomeScreen())
                    main.push(PlansScreen())
                }
                is PlanTarget.Student -> {
                    val id = fit.saveStudentPlan(target.studentId, draft, target.planId)
                    dirty = false
                    main.toast("Plano do aluno salvo")
                    main.popTo { it is StudentScreen }
                    if (target.planId == null) (main.current as? StudentScreen)?.highlight(id)
                }
            }
        } catch (e: IllegalArgumentException) {
            main.toast(e.message ?: "Não foi possível salvar")
        }
    }

    override fun onBack(): Boolean {
        if (!dirty || draft.exerciseCount == 0) return false
        main.confirm("Sair sem salvar?", "As mudanças neste plano serão perdidas.", "Sair sem salvar", danger = true) { dirty = false; pop() }
        return true
    }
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
        root.h1(ex?.name ?: item.exerciseId.value)
        if (ex != null) root.muted("${fit.kb.patternName(ex.pattern)} · ${ex.primaryMuscles.joinToString { fit.kb.muscleName(it) }}")
        root.buttonRow(
            Triple("🔁 Trocar exercício", Btn.SECONDARY) {
                push(ExercisePickerScreen("Trocar ${ex?.name ?: "exercício"}") { id ->
                    val n = fit.kb.exercise(id)
                    item.exerciseId = id
                    if (n.timed) { item.holdMin = item.holdMin ?: 20; item.holdMax = item.holdMax ?: 45 } else { item.holdMin = null; item.holdMax = null }
                    onChange()
                })
            },
            Triple("ℹ️ Como fazer", Btn.GHOST) { ex?.let { push(ExerciseScreen(null, Plans.planned(item, SlotRole.ACCESSORY, it))) } },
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

/** Escolher um exercício: busca por nome, filtro por região e equipamento; ou criar um personalizado. */
class ExercisePickerScreen(override val title: String = "Escolher exercício", private val onPick: (ExerciseId) -> Unit) : Screen() {
    private var query = ""
    private var region: BodyRegion? = null
    private var equipment = "all"
    private var results: LinearLayout? = null

    override fun build(root: LinearLayout) {
        root.input(query, "Buscar: supino, puxada, glúteo…") { query = it; fill() }
        root.chips(listOf<Pair<BodyRegion?, String>>(null to "Todas") + BodyRegion.values().map { it to "${it.emoji} ${it.label}" }, { it == region }, small = true, bottom = 4) {
            region = it; refresh()
        }
        val profileEquipment = fit.profile()?.equipment
        val eq = listOfNotNull("all" to "Todo equipamento", profileEquipment?.let { "mine" to "O que eu tenho" }, "none" to "Sem equipamento",
            "dumbbells" to "Halteres", "machine" to "Máquinas", "cable" to "Polia", "barbell" to "Barra")
        root.chips(eq, { it == equipment }, small = true) { equipment = it; refresh() }
        root.button("＋  Criar exercício personalizado", Btn.GHOST) {
            push(CustomExerciseScreen { id -> onPick(id); main.popTo { it !is CustomExerciseScreen && it !is ExercisePickerScreen } })
        }
        results = root.column(bottom = 0)
        fill()
    }

    private fun matches(ex: Exercise): Boolean {
        val kb = fit.kb
        if (region != null && ex.primaryMuscles.none { kb.muscle(it).focusRegion == region }) return false
        val ok = when (equipment) {
            "mine" -> fit.profile()?.equipment?.containsAll(ex.equipment) ?: true
            "none" -> ex.equipment.isEmpty()
            "dumbbells" -> ex.loadType == LoadType.DUMBBELL
            "machine" -> ex.loadType == LoadType.MACHINE || ex.loadType == LoadType.SMITH
            "cable" -> ex.loadType == LoadType.CABLE
            "barbell" -> ex.loadType == LoadType.BARBELL
            else -> true
        }
        if (!ok) return false
        if (query.isBlank()) return true
        val q = PlanText.normalize(query)
        val words = q.split(" ").filter { it.length >= 2 }
        val hay = PlanText.normalize((listOf(ex.name) + ex.aliases + ex.primaryMuscles.map { kb.muscleName(it) }).joinToString(" "))
        return words.all { hay.contains(it) }
    }

    private fun fill() {
        val box = results ?: return
        box.removeAllViews()
        val kb = fit.kb
        val list = kb.exercises.filter(::matches).sortedWith(compareBy<Exercise> { !CustomExercises.isCustom(it.id) }.thenByDescending { it.staple }.thenBy { it.name })
        if (list.isEmpty()) {
            box.muted("Nada encontrado. Tente outra palavra ou crie um exercício personalizado.", 14f)
            return
        }
        val shown = list.take(80)
        shown.forEach { ex ->
            // Quem escolheu pode já ter navegado (ex.: troca no treino volta direto ao treino).
            box.card(bottom = 6, onClick = { onPick(ex.id); if (main.current === this) pop() }) {
                text((if (CustomExercises.isCustom(ex.id)) "⭐ " else "") + ex.name, 15f, bold = true, bottom = 0)
                muted(ex.primaryMuscles.joinToString { kb.muscleName(it) } + " · " + (ex.equipment.joinToString { kb.equipment(it).name }.ifEmpty { "sem equipamento" }), 12f)
            }
        }
        if (list.size > shown.size) box.muted("Mais ${list.size - shown.size} — refine a busca.", 12f)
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
 * Receber/colar: código do FitKingIA (plano ou relatório do aluno) ou texto livre da ficha. O texto vira
 * rascunho; os nomes que o app não reconheceu ficam para a pessoa escolher.
 */
class PastePlanScreen(initial: String = "", private val target: PlanTarget = PlanTarget.Mine) : Screen() {
    override val title = "Receber treino"
    private var text = initial
    private var parsed: PlanText.Parsed? = null
    private val chosen = HashMap<Int, ExerciseId?>()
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
            root.muted("Cole a mensagem do personal (texto da ficha ou código do FitKingIA). Ex.:\nTREINO A\nSupino reto 4x10\nCrucifixo 3x12-15 descanso 60s\nTríceps corda + francês 3x12", 13f)
            root.input(text, "Cole aqui o treino ou o código", lines = 6) { text = it }
            root.buttonRow(
                Triple("📋 Colar", Btn.SECONDARY) { main.clipboardText()?.let { text = it; refresh() } ?: main.toast("Nada copiado") },
                Triple("Ler treino", Btn.PRIMARY) { read() },
            )
            error?.let { root.card(stroke = C.warning) { body(it) } }
            root.muted("O código (FK1P:… ou FK1R:…) traz o plano exato, com exercícios personalizados. O texto livre é lido linha a linha: o que o app não reconhecer você escolhe na lista.", 12f)
            return
        }
        val draft = p.draft
        root.label("Nome")
        root.input(draft.name, "Nome do plano") { draft.name = it }
        root.muted("${draft.days.size} dia(s) · ${draft.exerciseCount} exercício(s) reconhecido(s)", 13f)
        if (p.unresolved.isNotEmpty()) {
            root.h2("Escolha estes exercícios")
            p.unresolved.forEachIndexed { i, u ->
                val pick = chosen[i]
                root.card(stroke = if (pick == null && i !in chosen) C.warning else null) {
                    text("“${u.text}”", 15f, bold = true, bottom = 2)
                    muted("${draft.days.getOrNull(u.dayIndex)?.name ?: ""} · ${u.item.summary(null)}", 12f)
                    when {
                        pick != null -> text("→ ${fit.kb.exerciseOrNull(pick)?.name}", 14f, C.success, bottom = 4)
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
        if (p.ignored.isNotEmpty()) root.muted("Linhas ignoradas: ${p.ignored.take(6).joinToString(" · ")}${if (p.ignored.size > 6) "…" else ""}", 12f)
        draft.days.forEach { d ->
            root.card {
                h3("${d.name} · ${dayShort(d.day)}")
                d.items.forEach { i -> itemKv(fit.kb.exerciseOrNull(i.exerciseId)?.name ?: "?", i.summary(fit.kb.exerciseOrNull(i.exerciseId)).substringBefore(" · RIR"), bottom = 3) }
            }
        }
        root.button("Revisar no editor") { push(PlanEditorScreen(merged(), target)) }
        root.button("Ler outro texto", Btn.GHOST) { parsed = null; chosen.clear(); refresh() }
    }

    /** O rascunho com as escolhas feitas para os nomes não reconhecidos (na posição original). */
    private fun merged(): PlanDraft {
        val p = parsed!!
        val d = p.draft.deepCopy()
        p.unresolved.withIndex().sortedByDescending { it.value.position }.forEach { (i, u) ->
            val id = chosen[i] ?: return@forEach
            val day = d.days.getOrNull(u.dayIndex) ?: return@forEach
            day.items.add(u.position.coerceAtMost(day.items.size), u.item.copy(exerciseId = id))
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
            error = "Não achei exercícios no texto. Cada exercício precisa de séries e repetições (ex.: \"Supino reto 4x10\")."
            return
        }
        parsed = p
        chosen.clear()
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

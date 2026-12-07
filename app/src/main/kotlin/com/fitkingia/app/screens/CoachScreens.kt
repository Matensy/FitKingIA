package com.fitkingia.app.screens

import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.ui.*
import com.fitkingia.appcore.Perceived
import com.fitkingia.appcore.StudentReport
import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.Fmt
import com.fitkingia.core.progression.OneRepMax

/**
 * Modo personal, sem servidor: alunos, planos montados no mesmo editor, envio por mensagem (código do
 * FitKingIA) e relatórios que o aluno manda de volta.
 */
class CoachScreen : Screen() {
    override val title = "Modo personal"
    private var showArchived = false

    override fun build(root: LinearLayout) {
        root.label("Seu nome (vai nos planos que você manda)")
        root.input(fit.coachName().orEmpty(), "Ex.: Prof. Ana") { fit.setCoachName(it) }
        root.buttonRow(
            Triple("＋ Novo aluno", Btn.PRIMARY) { push(StudentEditScreen(null)) },
            Triple("📥 Relatório", Btn.SECONDARY) { push(PastePlanScreen()) },
        )
        val students = fit.repo.coachStudents(includeArchived = showArchived)
        if (students.isEmpty()) {
            root.card {
                h3("Como funciona")
                bullets(listOf(
                    "Cadastre o aluno e monte o plano (do zero, de um modelo ou colando um texto).",
                    "Toque em \"Enviar\": vai uma mensagem com o treino e um código. O aluno cola o código no FitKingIA dele (ou só lê o texto).",
                    "O aluno treina e manda o relatório pelo app; você cola aqui e vê adesão e cargas.",
                    "Tudo fica neste aparelho. Não há conta nem servidor.",
                ))
            }
        }
        for (s in students) {
            val plans = fit.studentPlans(s.id)
            val reports = fit.repo.coachReports(s.id)
            root.card(onClick = { push(StudentScreen(s.id)) }, stroke = if (s.archived) C.stroke else null) {
                row(bottom = 2) {
                    val t = text(s.name, 16f, bold = true, bottom = 0)
                    t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                    if (s.archived) badge("Arquivado", C.muted, bottom = 0)
                }
                s.goal?.let { muted(it, 13f) }
                muted("${plans.size} plano(s)" + (reports.firstOrNull()?.let { " · último relatório ${Dates.short(it.receivedAt.toLocalDate())}" } ?: " · sem relatório ainda"), 12f)
            }
        }
        root.chips(listOf(false to "Ativos", true to "Incluir arquivados"), { it == showArchived }, small = true) { showArchived = it; refresh() }
    }
}

class StudentEditScreen(private val id: Long?) : Screen() {
    override val title get() = if (id == null) "Novo aluno" else "Editar aluno"
    private var name = ""
    private var goal = ""
    private var notes = ""
    private var loaded = false

    override fun build(root: LinearLayout) {
        if (!loaded) {
            loaded = true
            id?.let { fit.student(it) }?.let { s -> name = s.name; goal = s.goal.orEmpty(); notes = s.notes.orEmpty() }
        }
        root.label("Nome")
        root.input(name, "Nome do aluno") { name = it }
        root.label("Objetivo")
        root.input(goal, "Ex.: hipertrofia, glúteos, voltar a treinar") { goal = it }
        root.label("Anotações")
        root.input(notes, "Restrições, horários, preferências…", lines = 3) { notes = it }
        root.button("Salvar") {
            try {
                if (id == null) {
                    val newId = fit.addStudent(name, goal, notes)
                    main.pop()
                    main.push(StudentScreen(newId))
                } else {
                    val s = fit.student(id) ?: return@button
                    fit.updateStudent(s.copy(name = name.trim().ifEmpty { s.name }, goal = goal.trim().ifEmpty { null }, notes = notes.trim().ifEmpty { null }))
                    pop()
                }
            } catch (e: IllegalArgumentException) {
                main.toast(e.message ?: "Não foi possível salvar")
            }
        }
    }
}

class StudentScreen(private val studentId: Long) : Screen() {
    override val title get() = fit.student(studentId)?.name ?: "Aluno"
    private var highlighted: Long? = null

    fun highlight(planId: Long) { highlighted = planId; refresh() }

    override fun build(root: LinearLayout) {
        val sid = studentId
        val s = fit.student(sid) ?: run { root.body("Aluno não encontrado."); return }
        root.card {
            s.goal?.let { kv("Objetivo", it) }
            s.notes?.let { muted(it, 13f) }
            kv("Desde", Dates.short(s.createdAt.toLocalDate()))
        }
        root.h2("Planos")
        root.button("＋  Novo plano para ${s.name}") { push(NewPlanScreen(PlanTarget.Student(sid, null))) }
        for (p in fit.studentPlans(sid)) {
            val planId = p.id
            root.card(stroke = if (planId == highlighted) C.accent else null) {
                text(p.name, 16f, bold = true, bottom = 2)
                muted("Criado ${Dates.short(p.createdAt.toLocalDate())}" + (p.sentAt?.let { " · enviado ${Dates.short(it.toLocalDate())}" } ?: " · ainda não enviado"), 12f)
                buttonRow(
                    Triple("✏️ Editar", Btn.SECONDARY) { fit.studentPlanDraft(planId, sid)?.let { push(PlanEditorScreen(it, PlanTarget.Student(sid, planId))) } },
                    Triple("📤 Enviar", Btn.PRIMARY) {
                        val msg = fit.studentPlanMessage(planId, sid, fit.coachName())
                        main.shareText("Treino para ${s.name}", msg)
                        refresh()
                    },
                    bottom = 4,
                )
                button("Apagar plano", Btn.GHOST, bottom = 0) {
                    main.confirm("Apagar ${p.name}?", "O plano sai da lista deste aluno.", "Apagar", danger = true) { fit.deleteStudentPlan(planId); refresh() }
                }
            }
        }
        val reports = fit.studentReports(sid)
        root.h2("Relatórios")
        if (reports.isEmpty()) root.muted("O aluno manda pelo app dele (Mais → Relatório para o personal). Cole a mensagem em Modo personal → Relatório.", 13f)
        reports.forEach { r ->
            val pct = if (r.planned > 0) r.done * 100 / r.planned else null
            root.card(onClick = { push(ReportDetailScreen(r)) }) {
                text("${Dates.short(r.from)} a ${Dates.short(r.to)}", 15f, bold = true, bottom = 2)
                muted("${r.done} de ${r.planned} treinos" + (pct?.let { " · $it% de adesão" } ?: "") + (r.plan?.let { " · $it" } ?: ""), 13f)
                if (pct != null) bar(pct / 100.0, if (pct >= 80) C.success else if (pct >= 50) C.warning else C.danger, bottom = 2)
            }
        }
        if (reports.size >= 2) {
            root.h2("Evolução das cargas")
            root.card { loadEvolution(reports, fit.kb) }
        }
        root.space(8)
        root.buttonRow(
            Triple("Editar dados", Btn.SECONDARY) { push(StudentEditScreen(sid)) },
            Triple(if (s.archived) "Desarquivar" else "Arquivar", Btn.GHOST) { fit.updateStudent(s.copy(archived = !s.archived)); refresh() },
        )
        root.button("Apagar aluno", Btn.DANGER) {
            main.confirm("Apagar ${s.name}?", "Planos e relatórios deste aluno serão apagados deste aparelho.", "Apagar", danger = true) {
                fit.deleteStudent(sid); pop()
            }
        }
    }
}

/** Melhor e1RM por exercício no primeiro e no último relatório (onde houver os dois). */
private fun LinearLayout.loadEvolution(reports: List<StudentReport>, kb: KnowledgeBase) {
    fun best(r: StudentReport) = r.workouts.flatMap { it.sets }.filter { it.loadKg > 0 && it.reps > 0 }
        .groupBy { it.name }.mapValues { (_, sets) -> sets.maxOf { OneRepMax.epley(it.loadKg, it.reps + (it.rir ?: 0)) } }
    val sorted = reports.sortedBy { it.from }
    val first = best(sorted.first())
    val last = best(sorted.last())
    val common = first.keys.intersect(last.keys).sorted()
    if (common.isEmpty()) { muted("Ainda não há o mesmo exercício nos dois relatórios para comparar.", 13f); return }
    muted("1RM estimado (Epley) — ${Dates.short(sorted.first().from)} → ${Dates.short(sorted.last().to)}", 12f)
    common.forEach { n ->
        val a = first.getValue(n); val b = last.getValue(n)
        val pct = (b - a) / a * 100
        itemKv(n, "${Fmt.kg(a)} → ${Fmt.kg(b)} (${if (pct >= 0) "+" else ""}${Fmt.num(pct, 0)}%)", if (pct >= 0) C.success else C.warning, bottom = 3)
    }
}

class ReportDetailScreen(private val r: StudentReport) : Screen() {
    override val title = "Relatório"
    override fun build(root: LinearLayout) = root.reportView(r, fit.kb)
}

/** Relatório do aluno: período, adesão e o que foi feito em cada treino. */
fun LinearLayout.reportView(r: StudentReport, kb: KnowledgeBase) {
    h1(r.student)
    muted("${Dates.short(r.from)} a ${Dates.short(r.to)}" + (r.plan?.let { " · $it" } ?: ""), 14f)
    val pct = if (r.planned > 0) r.done * 100 / r.planned else null
    card {
        kv("Treinos feitos", "${r.done} de ${r.planned}")
        pct?.let { kv("Adesão", "$it%", if (it >= 80) C.success else if (it >= 50) C.warning else C.danger); bar(it / 100.0, C.success) }
        kv("Séries registradas", r.workouts.sumOf { it.sets.size }.toString())
        r.note?.let { muted("“$it”", 14f) }
    }
    r.workouts.sortedByDescending { it.date }.forEach { w ->
        card {
            row(bottom = 2) {
                val t = text("${Dates.dayShort(w.date)} ${Dates.short(w.date)} · ${w.session}", 15f, bold = true, bottom = 0)
                t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                w.perceived?.let { p -> runCatching { Perceived.valueOf(p).label }.getOrNull()?.let { muted(it, 12f) } }
            }
            w.sets.groupBy { it.name }.forEach { (name, sets) ->
                val timed = kb.exerciseOrNull(com.fitkingia.core.model.ExerciseId(sets.first().exerciseId))?.timed == true
                stacked(name, sets.joinToString("  ") { s ->
                    (if (timed) "${s.reps}s" else if (s.loadKg > 0) "${Fmt.num(s.loadKg, 2)}×${s.reps}" else "${s.reps}") + (s.rir?.let { "@$it" } ?: "")
                }, bottom = 3)
            }
        }
    }
    muted("Carga × repetições @ repetições sobrando (RIR).", 12f)
}

/** Lado do aluno: manda o relatório do período ao personal (texto + código). */
class SendReportScreen : Screen() {
    override val title = "Relatório para o personal"
    private var days = 7
    private var name: String? = null
    private var note = ""

    override fun build(root: LinearLayout) {
        if (name == null) name = fit.studentName().orEmpty()
        root.label("Seu nome (como o personal te conhece)")
        root.input(name.orEmpty(), "Seu nome") { name = it; fit.setStudentName(it) }
        root.label("Período")
        root.chips(listOf(7 to "Última semana", 14 to "2 semanas", 30 to "30 dias"), { it == days }, small = true) { days = it; refresh() }
        val to = fit.clock.now().toLocalDate()
        val from = to.minusDays((days - 1).toLong())
        val r = fit.studentReport(from, to, name?.ifBlank { null } ?: "Aluno", note.ifBlank { null })
        root.card {
            kv("Treinos feitos", "${r.done} de ${r.planned}")
            kv("Séries", r.workouts.sumOf { it.sets.size }.toString())
            r.workouts.forEach { w -> muted("• ${Dates.short(w.date)} ${w.session} (${w.sets.size} séries)", 13f) }
        }
        root.label("Recado (opcional)")
        root.input(note, "Ex.: senti o ombro no desenvolvimento", lines = 2) { note = it }
        root.button("📤  Enviar ao personal") {
            // O campo não redesenha a tela a cada letra: confere o nome só na hora de enviar.
            val who = name.orEmpty().trim()
            if (who.isEmpty()) { main.toast("Escreva seu nome para o personal saber de quem é"); return@button }
            val rep = fit.studentReport(from, to, who, note.trim().ifEmpty { null })
            main.shareText("Relatório de treino", fit.studentReportMessage(rep))
        }
        root.muted("Vai uma mensagem com o resumo e um código. O personal cola o código no FitKingIA dele.", 12f)
    }
}

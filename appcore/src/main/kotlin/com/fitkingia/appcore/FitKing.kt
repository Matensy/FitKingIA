package com.fitkingia.appcore

import com.fitkingia.core.analytics.Consistency
import com.fitkingia.core.analytics.MuscleVolumeStatus
import com.fitkingia.core.analytics.VolumeDashboard
import com.fitkingia.core.body.*
import com.fitkingia.core.explain.Explanation
import com.fitkingia.core.explain.WhyReport
import com.fitkingia.core.explain.WhyService
import com.fitkingia.core.gamification.Gamification
import com.fitkingia.core.gamification.XpEvent
import com.fitkingia.core.gamification.XpStatus
import com.fitkingia.core.hydration.*
import com.fitkingia.core.knowledge.Exercise
import com.fitkingia.core.knowledge.Food
import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.*
import com.fitkingia.core.nutrition.EnergyEstimator
import com.fitkingia.core.nutrition.MealItem
import com.fitkingia.core.nutrition.NutritionTargets
import com.fitkingia.core.planning.MissedOption
import com.fitkingia.core.planning.MissedWorkoutPlanner
import com.fitkingia.core.planning.MissedWorkoutReport
import com.fitkingia.core.planning.ProgramSimulator
import com.fitkingia.core.planning.Scenario
import com.fitkingia.core.planning.Simulation
import com.fitkingia.core.program.*
import com.fitkingia.core.progression.*
import com.fitkingia.core.recovery.ReadinessCheck
import com.fitkingia.core.recovery.ReadinessResult
import com.fitkingia.core.recovery.RecoveryScorer
import com.fitkingia.core.safety.SafetyScreening
import com.fitkingia.core.safety.ScreeningResult
import com.fitkingia.core.session.SessionAdapter
import com.fitkingia.core.session.SessionChange
import com.fitkingia.core.substitution.SubstitutionEngine
import com.fitkingia.core.substitution.SubstitutionResult
import com.fitkingia.core.tools.PlateCalculator
import com.fitkingia.core.tools.PlateLoad
import com.fitkingia.core.tools.WarmupGenerator
import com.fitkingia.core.tools.WarmupSet
import com.fitkingia.knowledge.sql.SqlDatabase
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.roundToInt

fun interface AppClock {
    fun now(): LocalDateTime
}

val SystemAppClock = AppClock { LocalDateTime.now().withNano(0) }

enum class DayStatus(val label: String) {
    DONE("Feito"), MISSED("Não realizado"), MISSED_RESOLVED("Replanejado"), TODAY("Hoje"), PLANNED("Planejado"), REST("Descanso"),
}

data class DayPlan(
    val date: LocalDate,
    val session: PlannedSession?,
    val sessionId: Long?,
    val status: DayStatus,
    val workouts: List<WorkoutRow>,
    val missedOption: Char?,
) {
    val day: DayOfWeek get() = date.dayOfWeek
}

data class WeekView(val weekStart: LocalDate, val days: List<DayPlan>, val plan: WeekPlan?, val program: StoredProgram) {
    /** Sessões distintas: um treino remarcado aparece no dia original (replanejado) e no novo, mas conta uma vez. */
    val planned: Int get() = days.mapNotNull { it.session?.key }.distinct().size
    val done: Int get() = days.filter { it.status == DayStatus.DONE }.mapNotNull { it.session?.key }.distinct().size
}

data class TodayView(
    val date: LocalDate,
    val today: DayPlan,
    /** Sessão a executar hoje, já com ajustes de tempo e prontidão. Nula em dia de descanso ou se já treinou. */
    val session: PlannedSession?,
    val sessionId: Long?,
    val title: String?,
    val changes: List<SessionChange>,
    val notes: List<Explanation>,
    val quickMinutes: Int?,
    val readiness: ReadinessResult?,
    val readinessId: Long?,
    val next: DayPlan?,
    val pendingMissed: List<DayPlan>,
    val unfinished: WorkoutRow?,
)

data class ActiveWorkout(val id: Long, val session: PlannedSession, val sessionId: Long?, val startedAt: LocalDateTime, val sets: List<LoggedSet>)

enum class Perceived(val label: String) { VERY_EASY("Muito fácil"), ADEQUATE("Adequado"), HARD("Difícil"), EXTREMELY_HARD("Extremamente difícil") }

data class WorkoutSummary(
    val minutes: Int,
    val setsDone: Int,
    val volumeKg: Double,
    val records: List<PersonalRecord>,
    val xpGained: Int,
    val levelBefore: Int,
    val levelAfter: Int,
    val weekCompleted: Boolean,
    val perExercise: List<Pair<String, String>>,
)

data class ConsistencyView(
    val weekDone: Int,
    val weekPlanned: Int,
    /** Null enquanto o programa não tem semanas anteriores completas. */
    val last4WeeksPct: Int?,
    val streak: Int,
    val xp: XpStatus,
)

data class BodyView(
    val latest: BodyMeasurement?,
    val bmi: MetricResult?,
    val waistToHeight: MetricResult?,
    val trend: FluctuationReport,
    val weights: List<WeightEntry>,
    val waists: List<Pair<LocalDate, Double>>,
)

data class WaterView(val target: HydrationTarget, val progress: HydrationProgress, val last7: List<Pair<LocalDate, Int>>)

data class NutritionView(
    val targets: NutritionTargets,
    val meals: List<MealRow>,
    val kcal: Double,
    val proteinG: Double,
    val carbsG: Double,
    val fatG: Double,
    val fiberG: Double,
)

data class SubmitOutcome(val profile: UserProfile, val screening: ScreeningResult, val result: ProgramResult)

/**
 * Casos de uso do aplicativo. A tela só chama isto; isto só chama os motores do core e o
 * user.db. Nenhuma prescrição é criada aqui — apenas orquestração e persistência.
 */
class FitKing(baseKb: KnowledgeBase, db: SqlDatabase, val clock: AppClock = SystemAppClock) {
    /** O user.db (para [baseKnowledge] + este banco montarem uma instância nova). */
    val database: SqlDatabase = db
    /** Banco de conhecimento + exercícios personalizados da pessoa (user.db). */
    val kb: KnowledgeBase = CustomExercises.extend(baseKb, db)
    /** Conhecimento sem os exercícios personalizados (para recarregar o app depois de criar um). */
    val baseKnowledge: KnowledgeBase = baseKb
    val repo = UserRepository(db, kb)

    /**
     * Um exercício personalizado foi criado/recebido: os motores só o enxergam numa instância nova do app
     * (`FitKing(baseKnowledge, db)`). A tela recarrega ao ver isto ligado.
     */
    var reloadNeeded: Boolean = false
        private set
    val why = WhyService(kb)
    private val generator = ProgramGenerator(kb)
    private val screening = SafetyScreening(kb)
    private val adapter = SessionAdapter(kb)
    private val progression = ProgressionEngine(kb)
    private val scorer = RecoveryScorer(kb.ruleSet.recovery)
    private val gamification = Gamification(kb.ruleSet.gamification)
    private val hydration = HydrationEngine(kb.ruleSet.hydration)
    private val energy = EnergyEstimator(kb.ruleSet.nutrition)
    private val bodyMetrics = BodyMetrics(kb.ruleSet.bodyMetrics)
    private val weightTrend = WeightTrend(kb.ruleSet.weightTrend)
    private val substitutions = SubstitutionEngine(kb)
    private val missedPlanner = MissedWorkoutPlanner(kb)
    private val dashboard = VolumeDashboard(kb)
    private val deload = DeloadAdvisor(kb)
    private val simulator = ProgramSimulator(kb)
    private val sessionClock = SessionClock(kb.ruleSet.timing.params)

    private fun now() = clock.now()
    private fun today() = clock.now().toLocalDate()

    // =====================================================================================
    // Perfil e questionário
    // =====================================================================================

    /** Perfil preenchido (é opcional: o app funciona só com o treino). */
    fun hasProfile(): Boolean = repo.hasUser() && !repo.profilePending()

    /** A pessoa já começou a usar o app (com ou sem perfil). */
    fun started(): Boolean = repo.hasUser()

    /**
     * Começa sem questionário: cria o registro local (perfil "não preenchido"). Idempotente. Tudo que grava
     * dados chama isto antes; o perfil pode ser preenchido depois, se a pessoa quiser.
     */
    fun start() = repo.ensureUser(now())

    fun profile(): UserProfile? = repo.loadProfile(today())

    fun sweat(): SweatLevel = repo.pref(UserRepository.PREF_SWEAT)?.let(SweatLevel::valueOf) ?: SweatLevel.MODERATE
    fun hotClimate(): Boolean = repo.pref(UserRepository.PREF_HOT) == "true"

    /** Respostas atuais (para refazer o questionário já preenchido). */
    fun currentAnswers(): Answers {
        val p = profile() ?: return Answers()
        val waist = repo.measurements().lastOrNull { it.waistCm != null }?.waistCm?.roundToInt()
        return Answers.from(p, waist, repo.safetyAnswers(), sweat(), hotClimate())
    }

    fun submit(a: Answers): SubmitOutcome {
        val old = profile()
        val profile = a.toProfile(old?.exerciseHistory.orEmpty(), old?.favoriteExercises.orEmpty(), old?.excludedExercises.orEmpty())
        val result = screening.evaluate(profile, a.safety)
        val generated = generator.generate(profile, result)
        repo.saveProfile(profile, a.safety, a.waistCm, a.sweat, a.hot, now())
        dismissPriorityHint() // o questionário atual já tem a pergunta de prioridade
        saveNutritionTargets(profile)
        if (generated is ProgramResult.Generated) {
            repo.saveProgram(generated.program, now())
            repo.clearWeekPlans()
            // Questionário refeito: o motor decide os dias de novo (a ordem escolhida antes não vale mais).
            repo.setPref(WeekReorder.PREF_DAY_ORDER, null)
        }
        repo.logEvent("questionnaire", null, now())
        return SubmitOutcome(profile, result, generated)
    }

    /**
     * Só o perfil, sem gerar plano: para quem vai montar o próprio treino, colar o do personal ou importar
     * de outro app. A triagem de segurança vale igual (o resultado volta para a tela mostrar os cuidados).
     */
    fun submitProfileOnly(a: Answers): ScreeningResult {
        val old = profile()
        val profile = a.toProfile(old?.exerciseHistory.orEmpty(), old?.favoriteExercises.orEmpty(), old?.excludedExercises.orEmpty())
        val result = screening.evaluate(profile, a.safety)
        repo.saveProfile(profile, a.safety, a.waistCm, a.sweat, a.hot, now())
        dismissPriorityHint()
        saveNutritionTargets(profile)
        repo.logEvent("profile", null, now())
        return result
    }

    fun screening(): ScreeningResult? = profile()?.let { screening.evaluate(it, repo.safetyAnswers()) }

    /**
     * Gera de novo o programa a partir do perfil salvo (ex.: depois de registrar dor). A ordem de dias que o
     * usuário escolheu (troca “todas as semanas”) volta se o programa novo tiver as mesmas sessões nos mesmos dias.
     */
    fun regenerate(): ProgramResult? {
        // Plano montado pela pessoa ou recebido do personal nunca é trocado pelo do motor sem ela pedir.
        if (ownPlanActive()) return null
        val p = profile() ?: return null
        val r = generator.generate(p, screening.evaluate(p, repo.safetyAnswers()))
        if (r is ProgramResult.Generated) {
            repo.saveProgram(r.program, now())
            repo.clearWeekPlans()
            reorder.reapplyOrder()
        }
        return r
    }

    private fun saveNutritionTargets(p: UserProfile) {
        val t = energy.targets(p)
        repo.saveNutritionTargets(today(), t.targetKcal, t.proteinG.first, t.proteinG.last, t.energyGoal)
    }

    /** Dor relatada depois do questionário: vira limitação ativa e o programa é refeito com os filtros. */
    /** Registra a dor no perfil e refaz o programa do motor (CLI e testes; o app só registra: [notePain]). */
    fun reportPain(joint: Joint, severity: Int): ProgramResult? {
        notePain(joint, severity)
        return regenerate()
    }

    /** Registra a dor no perfil sem mexer no treino: o app não refaz nem troca o plano sozinho. */
    fun notePain(joint: Joint, severity: Int) {
        start()
        val current = repo.activeLimitations().filter { it.joint != joint }
        repo.replaceLimitations(current + JointLimitation(joint, severity), now())
        if (severity > 0 && repo.safetyAnswers()["current_pain"] != true) {
            // Mantém a triagem coerente com a dor registrada.
            val answers = repo.safetyAnswers().toMutableMap().apply { put("current_pain", true) }
            profile()?.let { repo.saveProfile(it, answers, null, sweat(), hotClimate(), now()) }
        }
    }

    fun resolvePain(joint: Joint): ProgramResult? {
        clearPain(joint)
        return regenerate()
    }

    /** Dores registradas (com ou sem perfil preenchido). */
    fun pains(): List<JointLimitation> = if (repo.hasUser()) repo.activeLimitations() else emptyList()

    /** Tira a dor do perfil sem mexer no treino. */
    fun clearPain(joint: Joint) = repo.replaceLimitations(repo.activeLimitations().filter { it.joint != joint }, now())

    // =====================================================================================
    // Programa e semana
    // =====================================================================================

    fun program(): StoredProgram? = repo.activeProgram()

    // =====================================================================================
    // Meus planos: treino próprio, recebido do personal ou gerado pelo app (e editável)
    // =====================================================================================

    fun plans(): List<ProgramSummary> = repo.programs()

    /** O plano ativo foi montado pela pessoa ou recebido (o app não deve refazê-lo sozinho). */
    fun ownPlanActive(): Boolean = program()?.meta?.source?.let { it != PlanSource.ENGINE } == true

    /** Rascunho para editar: do plano indicado ou do ativo. Plano do motor vira cópia editável. */
    fun planDraft(programId: Long? = null): PlanDraft? = (programId?.let(repo::program) ?: program())?.let { Plans.draftOf(it, kb) }

    /** Como o plano ficaria (sem salvar): volume por músculo, tempo estimado e avisos. */
    fun previewPlan(draft: PlanDraft): Plans.Conversion = Plans.toProgram(draft, kb, profile())

    /**
     * Salva o plano (novo ou editado) e o deixa ativo. O app segue o plano como está: só analisa e avisa.
     * Ao trocar de plano, os replanejamentos da semana e a ordem de dias escolhida antes deixam de valer.
     */
    fun savePlan(draft: PlanDraft, activate: Boolean = true): Long {
        require(draft.days.any { it.items.isNotEmpty() }) { "O plano precisa de pelo menos um exercício." }
        start()
        val program = previewPlan(draft).program
        val meta = ProgramMeta(draft.source, draft.name.ifBlank { "Meu treino" }, draft.author, draft.notes)
        val existing = draft.programId?.takeIf { repo.program(it) != null }
        val id = if (existing != null) { repo.updateProgram(existing, program, meta); existing }
        else repo.saveProgram(program, now(), meta)
        draft.programId = id
        if (activate) activatePlan(id) else if (existing == null) repo.activateProgram(program()?.id ?: id)
        repo.logEvent("plan_saved", null, now())
        return id
    }

    fun activatePlan(id: Long) {
        val wasActive = program()?.id == id
        repo.activateProgram(id)
        if (!wasActive) {
            repo.clearWeekPlans()
            repo.setPref(WeekReorder.PREF_DAY_ORDER, null)
        }
    }

    /** Apaga um plano; se era o ativo, o mais recente que sobrar passa a ser o ativo. */
    fun deletePlan(id: Long) {
        val wasActive = program()?.id == id
        repo.deleteProgram(id)
        if (wasActive) repo.programs().firstOrNull()?.let { activatePlan(it.id) }
    }

    /** Plano montado pelo motor a partir do perfil, como rascunho editável (não salva nada). */
    fun engineDraft(): PlanDraft? {
        val p = profile() ?: return null
        val r = generator.generate(p, screening.evaluate(p, repo.safetyAnswers()))
        val program = (r as? ProgramResult.Generated)?.program ?: return null
        return Plans.draftOf(StoredProgram(-1, program, now(), "", emptyMap()), kb).also { it.name = program.split.name; it.programId = null }
    }

    /** Treino colado como texto (ex.: do WhatsApp). O que não casar volta em `unresolved`. */
    fun parsePlanText(text: String, name: String = "Treino colado"): PlanText.Parsed = PlanText.parse(text, kb, name)

    /** Sessões do plano ativo sem dia fixo e a sugestão da vez (a feita há mais tempo, ou nunca feita). */
    fun rotation(): List<PlannedSession> = program()?.program?.sessions.orEmpty()

    fun nextInRotation(): PlannedSession? {
        val stored = program() ?: return null
        val last = repo.workoutsBetween(today().minusDays(60), today()).groupBy { it.sessionKey }.mapValues { (_, w) -> w.maxOf { it.startedAt } }
        return stored.program.sessions.minByOrNull { s -> last[s.key] ?: LocalDateTime.MIN }
    }

    // ----------------------------------------------------------------- exercícios personalizados

    fun customExercises(): List<CustomExerciseDef> = repo.customExercises()

    /** Cria (ou edita) um exercício personalizado. Liga [reloadNeeded]. */
    fun saveCustomExercise(def: CustomExerciseDef): CustomExerciseDef {
        requireNotNull(CustomExercises.toExercise(def, kb)) { "Escolha pelo menos um músculo e o tipo de movimento." }
        start()
        repo.saveCustomExercise(def, now())
        reloadNeeded = true
        return def
    }

    fun newCustomExerciseId(name: String): String =
        CustomExercises.newId(name, (kb.exercises.map { it.id.value } + repo.customExercises().map { it.id }).toSet())

    fun exerciseNote(id: ExerciseId): String? = repo.exerciseNote(id)
    fun setExerciseNote(id: ExerciseId, note: String?) = repo.setExerciseNote(id, note, now())

    /**
     * Foto própria do exercício (a máquina da sua academia, a sua execução): caminho de um arquivo no armazenamento
     * privado do app. Null = o app mostra a ilustração. Fica só no aparelho.
     */
    fun exercisePhoto(id: ExerciseId): String? = if (repo.hasUser()) repo.pref(PHOTO_PREF + id.value) else null

    fun setExercisePhoto(id: ExerciseId, path: String?) {
        start()
        repo.setPref(PHOTO_PREF + id.value, path)
    }

    /** Todas as fotos próprias (para apagar os arquivos junto com os dados). */
    fun exercisePhotos(): Map<ExerciseId, String> =
        if (repo.hasUser()) repo.prefsWithPrefix(PHOTO_PREF).mapKeys { ExerciseId(it.key.removePrefix(PHOTO_PREF)) } else emptyMap()

    // ----------------------------------------------------------------- compartilhar (sem servidor)

    /** Mensagem pronta para mandar o plano (WhatsApp, e-mail…). */
    fun planShareMessage(draft: PlanDraft): String = ShareCodes.planMessage(draft, ShareCodes.planJson(draft, kb, repo.customExercises()))

    /** Lê um código colado (plano ou relatório). Lança IllegalArgumentException com o motivo em português. */
    fun readShared(text: String): SharedItem = ShareCodes.decode(text, kb)

    /**
     * Guarda um plano recebido. Exercícios personalizados que vieram junto são salvos primeiro; se houver
     * algum novo, o app precisa recarregar ([reloadNeeded]) e o plano é salvo pela instância nova.
     * Devolve o id do plano, ou null quando falta recarregar.
     */
    fun receivePlan(item: SharedItem.Plan, activate: Boolean = true): Long? {
        val known = kb.exercises.map { it.id.value }.toSet()
        val fresh = item.customExercises.filter { it.id !in known }
        if (fresh.isNotEmpty()) {
            start()
            fresh.forEach { repo.saveCustomExercise(it, now()) }
            reloadNeeded = true
            return null
        }
        return savePlan(item.draft.deepCopy().also { it.source = PlanSource.IMPORTED; it.programId = null }, activate)
    }

    /** Só os exercícios personalizados que vieram com o plano (para editar antes de salvar). true = precisa recarregar. */
    fun receivePlanExercisesOnly(item: SharedItem.Plan): Boolean {
        val known = kb.exercises.map { it.id.value }.toSet()
        val fresh = item.customExercises.filter { it.id !in known }
        if (fresh.isNotEmpty()) start()
        fresh.forEach { repo.saveCustomExercise(it, now()) }
        if (fresh.isNotEmpty()) reloadNeeded = true
        return fresh.isNotEmpty()
    }

    /** Relatório do aluno para o personal: treinos feitos no período, sem aquecimento. */
    fun studentReport(from: LocalDate, to: LocalDate, studentName: String, note: String? = null): StudentReport {
        val workouts = repo.workoutsBetween(from, to).map { w ->
            ReportWorkout(
                w.startedAt.toLocalDate(), w.plan?.name ?: "Treino", w.perceived,
                repo.sets(w.id).filter { !it.warmup }.map { s ->
                    ReportSet(s.exerciseId.value, kb.exerciseOrNull(s.exerciseId)?.name ?: s.exerciseId.value, s.loadKg, s.reps, s.rir)
                },
            )
        }
        var planned = 0
        var d = weekStart(from)
        while (!d.isAfter(to)) {
            week(d)?.days?.count { it.session != null && !it.date.isBefore(from) && !it.date.isAfter(to) && !it.date.isAfter(today()) }?.let { planned += it }
            d = d.plusWeeks(1)
        }
        return StudentReport(studentName, program()?.meta?.name ?: program()?.program?.split?.name, from, to,
            maxOf(planned, workouts.size), workouts.size, workouts, note)
    }

    fun studentReportMessage(r: StudentReport): String = ShareCodes.reportMessage(r, ShareCodes.reportJson(r))

    // ----------------------------------------------------------------- modo personal

    /** Nome do personal (vai como autor nos planos enviados). */
    fun coachName(): String? = repo.pref("coach_name")
    fun setCoachName(name: String?) = repo.setPref("coach_name", name?.trim()?.ifEmpty { null })

    /** Nome do aluno nos relatórios que ele manda. */
    fun studentName(): String? = repo.pref("student_name")
    fun setStudentName(name: String?) = repo.setPref("student_name", name?.trim()?.ifEmpty { null })

    fun students(): List<CoachStudent> = repo.coachStudents()
    fun student(id: Long): CoachStudent? = repo.coachStudent(id)
    fun addStudent(name: String, goal: String? = null, notes: String? = null): Long {
        require(name.isNotBlank()) { "Dê um nome ao aluno." }
        start()
        return repo.addCoachStudent(name.trim(), goal?.trim()?.ifEmpty { null }, notes?.trim()?.ifEmpty { null }, now())
    }
    fun updateStudent(s: CoachStudent) = repo.updateCoachStudent(s.id, s.name, s.goal, s.notes, s.archived)
    fun deleteStudent(id: Long) = repo.deleteCoachStudent(id)

    fun studentPlans(studentId: Long): List<CoachPlanRow> = repo.coachPlans(studentId)

    /** Salva (ou atualiza) o plano de um aluno. O autor vai como o nome do personal no perfil, se houver. */
    fun saveStudentPlan(studentId: Long, draft: PlanDraft, planId: Long? = null): Long =
        repo.saveCoachPlan(studentId, draft.name, ShareCodes.planJson(draft, kb, repo.customExercises()).toString(), now(), planId)

    fun studentPlanDraft(planId: Long, studentId: Long): PlanDraft? =
        repo.coachPlans(studentId).firstOrNull { it.id == planId }?.let {
            ShareCodes.planFrom(Json.parseToJsonElement(it.planJson).jsonObject, kb).draft.also { d -> d.source = PlanSource.CUSTOM }
        }

    /** Mensagem para mandar o plano ao aluno; marca como enviado. */
    fun studentPlanMessage(planId: Long, studentId: Long, coachName: String?): String {
        val draft = requireNotNull(studentPlanDraft(planId, studentId)) { "Plano não encontrado." }
        draft.author = coachName?.takeIf { it.isNotBlank() } ?: draft.author
        repo.markCoachPlanSent(planId, now())
        return planShareMessage(draft)
    }

    fun deleteStudentPlan(planId: Long) = repo.deleteCoachPlan(planId)

    /** Guarda o relatório recebido; acha o aluno pelo nome ou cria um novo. Devolve o id do aluno. */
    fun receiveReport(r: StudentReport, studentId: Long? = null): Long {
        val sid = studentId ?: repo.coachStudents(includeArchived = true).firstOrNull { PlanText.normalize(it.name) == PlanText.normalize(r.student) }?.id
            ?: addStudent(r.student)
        repo.addCoachReport(sid, r.from, r.to, ShareCodes.reportJson(r).toString(), now())
        return sid
    }

    fun studentReports(studentId: Long): List<StudentReport> =
        repo.coachReports(studentId).mapNotNull { runCatching { ShareCodes.reportFrom(Json.parseToJsonElement(it.reportJson).jsonObject) }.getOrNull() }

    /**
     * Checagem "seu objetivo × seu treino" recalculada no programa atual — continua valendo depois de
     * trocas de exercício. Usa as prioridades com que o programa foi gerado.
     */
    fun goalCheck(): AlignmentReport? {
        val p = profile() ?: return null
        val program = program()?.program ?: return null
        return GoalAlignment(kb).check(program, p.copy(priorities = program.priorities))
    }

    /** Programa salvo sem prioridade e a pessoa ainda não viu a novidade → sugerir na Home. */
    fun showPriorityHint(): Boolean =
        repo.pref(UserRepository.PREF_PRIORITY_HINT) == null && program()?.program?.priorities?.isEmpty() == true

    fun dismissPriorityHint() = repo.setPref(UserRepository.PREF_PRIORITY_HINT, "dismissed")

    fun weekStart(date: LocalDate = today()): LocalDate = date.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))

    /**
     * Semanas que dá para abrir na tela Semana (início de cada uma): as anteriores desde que o programa atual
     * existe (até [HISTORY_WEEKS] atrás), só para consulta; a atual; e a próxima, para trocar a ordem.
     */
    fun browsableWeeks(): List<LocalDate> {
        val stored = program() ?: return emptyList()
        val current = weekStart()
        val first = maxOf(weekStart(stored.createdAt.toLocalDate()), current.minusWeeks(HISTORY_WEEKS))
        return generateSequence(minOf(first, current)) { it.plusWeeks(1) }.takeWhile { !it.isAfter(current.plusWeeks(1)) }.toList()
    }

    private fun effectiveSessions(stored: StoredProgram, plan: WeekPlan?): List<PlannedSession> {
        plan ?: return stored.program.sessions
        val before = stored.program.sessions.filter { s -> s.day.let { it != null && it < plan.fromDay } }
        return (before + plan.sessions.filter { it.day != null }).sortedBy { it.day }
    }

    fun week(date: LocalDate = today()): WeekView? {
        val stored = program() ?: return null
        val ws = weekStart(date)
        val plan = repo.weekPlan(ws)
        val sessions = effectiveSessions(stored, plan)
        val workouts = repo.workoutsBetween(ws, ws.plusDays(6))
        val missed = repo.missedBetween(ws, ws.plusDays(6))
        val doneKeys = workouts.mapNotNull { it.sessionKey }.toSet()
        val today = today()
        val days = (0L..6L).map { i ->
            val d = ws.plusDays(i)
            val s = sessions.firstOrNull { it.day == d.dayOfWeek }
            val wk = workouts.filter { it.startedAt.toLocalDate() == d }
            val decision = missed.firstOrNull { it.missedOn == d }
            val status = when {
                s == null -> if (wk.isNotEmpty()) DayStatus.DONE else DayStatus.REST
                wk.any { it.sessionKey == s.key } -> DayStatus.DONE
                // Perdido e já decidido (remarcado/ignorado): não vira "feito" quando a sessão é feita em outro dia.
                d.isBefore(today) && decision != null -> DayStatus.MISSED_RESOLVED
                s.key in doneKeys -> DayStatus.DONE
                d == today -> DayStatus.TODAY
                d.isBefore(today) -> if (decision != null) DayStatus.MISSED_RESOLVED else DayStatus.MISSED
                else -> DayStatus.PLANNED
            }
            DayPlan(d, s, s?.let { stored.sessionIds[it.key] }, status, wk, decision?.option)
        }
        return WeekView(ws, days, plan, stored)
    }

    fun todayView(): TodayView? {
        val week = week() ?: return null
        val date = today()
        val todayPlan = week.days.first { it.date == date }
        val readiness = repo.readiness(1).firstOrNull { it.at.toLocalDate() == date }
        val readinessResult = readiness?.let {
            scorer.score(ReadinessCheck(it.sleep, it.energy, it.soreness, it.stress, it.motivation))
        }
        val quick = repo.pref(quickKey(date))?.toIntOrNull()
        var session: PlannedSession? = null
        var title: String? = null
        val changes = mutableListOf<SessionChange>()
        val notes = mutableListOf<Explanation>()
        if (todayPlan.status == DayStatus.TODAY && todayPlan.session != null) {
            // Só hoje: outro lugar (equipamento) e dor. Depois a prontidão e o tempo, como sempre.
            val place = todayPlace()
            val adjusted = TodayAdjust.apply(todayPlan.session, kb, profile(), place?.equipment, place?.name, todayPain())
            changes += adjusted.changes
            val adapted = adapt(adjusted.session, readinessResult, quick)
            session = adapted.first
            title = adapted.second
            changes += adapted.third.first
            notes += adapted.third.second
        }
        val next = week.days.firstOrNull { it.date.isAfter(date) && it.status == DayStatus.PLANNED }
        val pending = week.days.filter { it.status == DayStatus.MISSED }
        return TodayView(date, todayPlan, session, todayPlan.sessionId, title, changes, notes, quick, readinessResult, readiness?.id,
            next, pending, repo.unfinishedWorkout())
    }

    /**
     * Treinos da semana passada que ficaram sem fazer (e sem decisão). A semana virou: eles não são repostos —
     * a Home avisa, até o usuário dispensar. Dias antes de o programa existir não contam.
     */
    fun lastWeekMissed(): List<DayPlan> {
        val stored = program() ?: return emptyList()
        val ws = weekStart().minusWeeks(1)
        if (repo.pref(lastWeekKey(ws)) != null) return emptyList()
        val created = stored.createdAt.toLocalDate()
        return week(ws)?.days.orEmpty().filter { it.status == DayStatus.MISSED && !it.date.isBefore(created) }
    }

    fun dismissLastWeekMissed() = repo.setPref(lastWeekKey(weekStart().minusWeeks(1)), "seen")

    private fun lastWeekKey(ws: LocalDate) = "missed_seen:$ws"

    /**
     * “Por que este treino neste dia?”: explica o dia do programa. Se nesta semana o treino foi trocado de dia,
     * diz isso primeiro e explica o dia em que ele fica no programa. Nulo em dia sem treino.
     */
    fun whyOn(date: LocalDate): WhyReport? {
        val week = week(date) ?: return null
        val s = week.days.first { it.date == date }.session ?: return null
        val program = week.program.program
        val day = date.dayOfWeek
        val ref = if (date == today()) "hoje" else day.ptWithArticle()
        if (program.sessionOn(day)?.key == s.key) return why.forDay(program, day).copy(title = "Por que ${s.name} $ref?")
        val baseDay = program.sessions.firstOrNull { it.key == s.key }?.day
        val ws = week.weekStart
        val which = if (ws == weekStart()) "Nesta semana" else "Na semana de ${ws.dayOfMonth.toString().padStart(2, '0')}/${ws.monthValue.toString().padStart(2, '0')}"
        val moved = "$which, ${s.name} está $ref" +
            (baseDay?.let { " — no programa, fica ${it.ptWithArticle()}" } ?: "") +
            (week.plan?.reason?.takeIf { it.isNotBlank() }?.let { ". Motivo: $it" } ?: "") +
            ". Duração estimada neste dia: ~${s.estimatedMinutes} min."
        val base = baseDay?.let { why.forDay(program, it) }
        return WhyReport("Por que ${s.name} $ref?", listOf(moved) + base?.lines.orEmpty(), base?.rules.orEmpty())
    }

    /** Aplica prontidão (autorregulação) e depois o limite de tempo do dia. */
    fun adapt(base: PlannedSession, readiness: ReadinessResult?, minutes: Int?): Triple<PlannedSession, String, Pair<List<SessionChange>, List<Explanation>>> {
        var s = base
        var title = base.name
        val changes = mutableListOf<SessionChange>()
        val notes = mutableListOf<Explanation>()
        if (readiness != null) {
            val p = profile()
            val a = adapter.forReadiness(s, readiness, p?.let { UserConstraints.of(it) } ?: UserConstraints(TrainingTier.NOVICE, emptySet()))
            s = a.session; changes += a.changes; notes += a.explanations
            if (a.changes.isNotEmpty()) title = a.title
        }
        if (minutes != null) {
            // Como no gerador: os exercícios da região priorizada são os últimos a sair.
            val a = adapter.forTime(s, minutes, protect = kb.priorityMuscles(program()?.program?.priorities.orEmpty()))
            s = a.session; changes += a.changes; notes += a.explanations
            title = a.title
        }
        return Triple(s, title, changes to notes)
    }

    private fun quickKey(d: LocalDate) = "quick:$d"

    /** "Hoje vou treinar em outro lugar": o treino do dia usa o equipamento desse ambiente (só hoje). */
    fun setTodayPlace(env: EnvironmentId?) = repo.setPref("place:${today()}", env?.value)

    fun todayPlace(): com.fitkingia.core.knowledge.TrainingEnvironment? =
        repo.pref("place:${today()}")?.let { id -> kb.environments.firstOrNull { it.id.value == id } }

    /** Dor só hoje: troca o que pesa nessa articulação no treino do dia, sem mexer no plano nem no perfil. */
    fun setTodayPain(joint: Joint?, severity: Int = 4) = repo.setPref("pain:${today()}", joint?.let { "${it.name}:$severity" })

    fun todayPain(): JointLimitation? = repo.pref("pain:${today()}")?.split(":")?.let { p ->
        runCatching { JointLimitation(Joint.valueOf(p[0]), p.getOrNull(1)?.toIntOrNull() ?: 4) }.getOrNull()
    }

    /** "Tenho só X minutos hoje" (null volta ao tempo normal). */
    fun setQuickMinutes(minutes: Int?) = repo.setPref(quickKey(today()), minutes?.toString())

    fun checkIn(c: ReadinessCheck): ReadinessResult {
        val r = scorer.score(c)
        repo.saveReadiness(ReadinessRow(0, now(), r.score, c.sleep, c.energy, c.soreness, c.stress, c.motivation))
        award(XpEvent.CHECK_IN, oncePerDay = true)
        return r
    }

    fun clearCheckIn() {
        repo.readiness(5).filter { it.at.toLocalDate() == today() }.forEach { repo.deleteReadiness(it.id) }
    }

    /** Opções A–D para um treino perdido desta semana (nulo para outra semana: a semana já virou). */
    fun missedOptions(day: DayPlan): MissedWorkoutReport? {
        val week = week() ?: return null
        val p = profile() ?: return null
        val today = today()
        if (weekStart(day.date) != week.weekStart || !day.date.isBefore(today) || day.session == null) return null
        // Já treinou hoje: as opções mexem só de amanhã em diante — o treino feito fica onde está e nada
        // novo é marcado para hoje ([WeekReorder.applyMissed] grava pelo mesmo critério).
        val todayDone = week.days.first { it.date == today }.status == DayStatus.DONE
        val sessions = week.days.filter { !(todayDone && it.date == today) }.mapNotNull { it.session }
        val profile = if (todayDone) p.copy(availability = p.availability.filter { it.day != today.dayOfWeek }) else p
        val program = week.program.program.copy(sessions = sessions)
        return missedPlanner.options(program, profile, day.day, today.dayOfWeek)
    }

    /** Aplica a opção escolhida para o treino perdido, sem desfazer o que já foi replanejado na semana. */
    fun applyMissed(day: DayPlan, option: MissedOption) = reorder.applyMissed(day, option)

    // =====================================================================================
    // Reorganizar a semana (trocar dias, fazer hoje o treino de outro dia)
    // =====================================================================================

    private val reorder by lazy { WeekReorder(this) }

    /**
     * Troca os treinos de dois dias (hoje ou futuros) da semana atual; um deles pode ser descanso.
     * Cada sessão é reajustada ao tempo do novo dia. [permanent] = muda também o programa base.
     */
    fun swapDays(a: LocalDate, b: LocalDate, permanent: Boolean): ReorderResult = reorder.swapDays(a, b, permanent)

    /** Faz hoje o treino de outro dia desta semana (inclusive um treino perdido). Só esta semana. */
    fun doToday(from: LocalDate): ReorderResult = reorder.doToday(from)

    /** Prévia de [doToday]: para onde iria o treino de hoje (nulo se hoje é descanso). */
    fun doTodayDisplaces(from: LocalDate): Displaced? = reorder.displaced(from)

    /** Treino de um dia que passou e foi remarcado nesta semana: onde ele está agora (nulo se não foi remarcado). */
    fun rescheduledTo(date: LocalDate): DayPlan? = reorder.copyOf(date)

    /** “Desfazer” de uma troca; recusa (IllegalArgumentException) se a semana mudou depois. */
    fun undoReorder(undo: ReorderUndo) = reorder.undo(undo)

    /**
     * Treino em andamento que impede trocar o treino de hoje: começado hoje, ou com a sessão de hoje.
     * Ao concluir, ele marcaria como feito o dia errado — a Home pede para concluir ou descartar antes.
     */
    fun workoutBlockingToday(): WorkoutRow? {
        val w = repo.unfinishedWorkout() ?: return null
        val today = today()
        if (w.startedAt.toLocalDate() == today) return w
        val key = week()?.days?.firstOrNull { it.date == today }?.session?.key
        return w.takeIf { weekStart(it.startedAt.toLocalDate()) == weekStart(today) && key != null && (it.sessionKey ?: it.plan?.key) == key }
    }

    // =====================================================================================
    // Exercícios: por que, substituir, dor
    // =====================================================================================

    fun constraints(): UserConstraints? = profile()?.let { UserConstraints.of(it) }

    fun substitutes(exercise: Exercise, painJoint: Joint? = null, painSeverity: Int = 3): SubstitutionResult? {
        val p = profile()
        // Sem perfil (é opcional): qualquer equipamento do banco vale e o objetivo é o padrão do plano.
        val constraints = p?.let { UserConstraints.of(it) }
            ?: UserConstraints(program()?.program?.tier ?: TrainingTier.INTERMEDIATE, kb.equipment.map { it.id }.toSet())
        val focus = p?.focus ?: program()?.program?.focus ?: TrainingFocus.HYPERTROPHY
        return substitutions.find(exercise.id, constraints, focus, painJoint, limit = 6, painSeverity = painSeverity)
    }

    /** Troca um exercício na sessão indicada (ou em todo o programa). A prescrição segue a regra do papel do slot. */
    fun swap(from: ExerciseId, to: ExerciseId, sessionKey: String?) {
        val stored = program() ?: return
        val newEx = kb.exercise(to)
        fun swapIn(s: PlannedSession): PlannedSession {
            if (s.exercises.none { it.exercise.id == from }) return s
            val items = s.exercises.map { pe ->
                if (pe.exercise.id != from) pe else replaced(pe, newEx, own = stored.meta.source != PlanSource.ENGINE, stored.program.focus, stored.program.tier)
            }
            return s.copy(exercises = items, estimatedMinutes = sessionClock.estimateMinutes(items))
        }
        for (s in stored.program.sessions) {
            if (sessionKey != null && s.key != sessionKey) continue
            val swapped = swapIn(s)
            if (swapped !== s) repo.replaceSessionExercises(stored.sessionIds.getValue(s.key), swapped)
        }
        val ws = weekStart()
        repo.weekPlan(ws)?.let { plan ->
            repo.saveWeekPlan(plan.copy(sessions = plan.sessions.map { if (sessionKey == null || it.key == sessionKey) swapIn(it) else it }), now())
        }
        repo.logEvent("swap", "{\"from\":\"${from.value}\",\"to\":\"${to.value}\"}", now())
    }

    fun setExercisePreference(id: ExerciseId, preference: String?) = repo.setExercisePreference(id, preference)

    /** Troca só no treino em andamento (ex.: aparelho ocupado). */
    fun swapInWorkout(workoutId: Long, from: ExerciseId, to: ExerciseId) {
        val w = repo.workout(workoutId) ?: return
        val plan = w.plan ?: return
        val stored = program()
        val newEx = kb.exercise(to)
        val items = plan.exercises.map { pe ->
            if (pe.exercise.id != from) pe
            else replaced(pe, newEx, own = stored?.meta?.source?.let { it != PlanSource.ENGINE } == true,
                stored?.program?.focus ?: TrainingFocus.HYPERTROPHY, stored?.program?.tier ?: TrainingTier.NOVICE)
        }
        repo.updateWorkoutPlan(workoutId, plan.copy(exercises = items, estimatedMinutes = sessionClock.estimateMinutes(items)))
    }

    /**
     * Exercício trocado. No plano da pessoa (ou do personal) ficam as séries, repetições e descanso que ela
     * escolheu; no do motor, a prescrição segue a regra do papel. A supersérie continua no mesmo bloco.
     */
    private fun replaced(pe: PlannedExercise, newEx: Exercise, own: Boolean, focus: TrainingFocus, tier: TrainingTier): PlannedExercise {
        val note = "Substitui ${pe.exercise.name}"
        if (own) {
            val hold = if (newEx.timed) pe.prescription.holdSeconds ?: kb.ruleSet.prescription.params.timedHoldSeconds else null
            return pe.copy(exercise = newEx, prescription = pe.prescription.copy(holdSeconds = hold), note = note)
        }
        val p = generator.prescription(focus, pe.role, tier, newEx)
        return PlannedExercise(newEx, pe.role, pe.sets, p, note = note, superset = pe.superset)
    }

    /** Carga inicial sugerida quando não há histórico (o usuário ajusta pelo RIR). */
    fun defaultLoad(ex: Exercise): Double = when (ex.loadType) {
        LoadType.BARBELL -> barKg()
        LoadType.SMITH, LoadType.MACHINE, LoadType.CABLE -> 20.0
        LoadType.DUMBBELL -> 8.0
        LoadType.KETTLEBELL -> 12.0
        LoadType.BODYWEIGHT, LoadType.BAND -> 0.0
    }

    // =====================================================================================
    // Execução do treino
    // =====================================================================================

    /**
     * Começa (ou retoma, se já estava aberto) o treino de [session]. Com outro treino em andamento, recusa
     * (IllegalArgumentException): a tela pergunta antes se retoma aquele ou descarta ([openWorkoutConflict]).
     */
    fun startWorkout(session: PlannedSession, sessionId: Long?, readinessId: Long?): ActiveWorkout {
        repo.unfinishedWorkout()?.let { w ->
            require(isSameSession(w, session, sessionId)) {
                "Há outro treino em andamento (${w.plan?.name ?: "Treino"}). Retome ou descarte esse treino antes de começar ${session.name}."
            }
            return activeFrom(w)
        }
        val id = repo.startWorkout(sessionId, readinessId, session, now())
        return ActiveWorkout(id, session, sessionId, now(), emptyList())
    }

    /** Treino em andamento de outra sessão: “Começar” [session] não pode abrir esse em silêncio. */
    fun openWorkoutConflict(session: PlannedSession, sessionId: Long?): WorkoutRow? =
        repo.unfinishedWorkout()?.takeIf { !isSameSession(it, session, sessionId) }

    /**
     * O treino aberto é o mesmo que se quer começar: mesma sessão e começado nesta semana. Um treino aberto de
     * outra semana conta lá ao concluir — retomá-lo em silêncio deixaria o treino desta semana pendente.
     */
    private fun isSameSession(w: WorkoutRow, session: PlannedSession, sessionId: Long?): Boolean =
        weekStart(w.startedAt.toLocalDate()) == weekStart() &&
            (w.sessionKey ?: w.plan?.key) == session.key && (sessionId == null || w.programSessionId == null || w.programSessionId == sessionId)

    fun activeWorkout(): ActiveWorkout? = repo.unfinishedWorkout()?.let(::activeFrom)

    private fun activeFrom(w: WorkoutRow) = ActiveWorkout(w.id, w.plan ?: PlannedSession("?", "Treino", emptyList()), w.programSessionId, w.startedAt, repo.sets(w.id))

    fun suggestion(pe: PlannedExercise): ProgressionSuggestion =
        progression.suggest(pe.exercise, pe.prescription, pe.sets, repo.exerciseLogs(pe.exercise.id))

    fun lastLog(id: ExerciseId): ExerciseLog? = repo.exerciseLogs(id).lastOrNull()

    fun loadStep(ex: Exercise): Double = kb.ruleSet.progression.params.increments[ex.loadType] ?: 2.5

    fun barKg(): Double = repo.pref(UserRepository.PREF_BAR_KG)?.toDoubleOrNull() ?: 20.0
    fun setBarKg(kg: Double) = repo.setPref(UserRepository.PREF_BAR_KG, kg.toString())

    fun warmup(pe: PlannedExercise, workingKg: Double): List<WarmupSet> = WarmupGenerator.forWorkingLoad(pe.exercise, workingKg, barKg())

    fun plates(kg: Double, bar: Double = barKg()): PlateLoad = PlateCalculator.compute(kg, bar)

    fun logSet(workoutId: Long, exercise: ExerciseId, setIndex: Int, loadKg: Double, reps: Int, rir: Int?, warmup: Boolean = false): Long =
        repo.logSet(workoutId, exercise, setIndex, loadKg, reps, rir, warmup, now())

    fun undoSet(setId: Long) = repo.deleteSet(setId)

    fun setsOf(workoutId: Long): List<LoggedSet> = repo.sets(workoutId)

    fun discardWorkout(workoutId: Long) = repo.discardWorkout(workoutId)

    fun finishWorkout(workoutId: Long, perceived: Perceived?): WorkoutSummary {
        val w = repo.workout(workoutId) ?: error("treino $workoutId não existe")
        val previous = repo.exerciseLogs()
        val sets = repo.sets(workoutId).filter { !it.warmup }
        val levelBefore = xpStatus().level
        repo.finishWorkout(workoutId, perceived?.name, now())
        val date = w.startedAt.toLocalDate()
        val records = mutableListOf<PersonalRecord>()
        val per = mutableListOf<Pair<String, String>>()
        for ((exId, list) in sets.groupBy { it.exerciseId }) {
            val log = ExerciseLog(exId, date, list.map { SetLog(it.loadKg, it.reps, it.rir) })
            val name = kb.exerciseOrNull(exId)?.name ?: exId.value
            per += name to list.joinToString(" · ") { s -> (if (s.loadKg > 0) "${Fmt.num(s.loadKg, 2)}×" else "") + s.reps }
            for (pr in PersonalRecords.detect(kb, log, previous)) {
                records += pr
                val value = when (pr.type) {
                    PrType.HEAVIEST_LOAD -> log.topLoad
                    PrType.MOST_REPS_AT_LOAD -> list.maxOf { it.reps }.toDouble()
                    PrType.BEST_E1RM -> OneRepMax.bestOf(log) ?: 0.0
                    PrType.BEST_SESSION_VOLUME -> log.volumeKg
                }
                repo.savePr(exId, pr.type.name, value, date, workoutId, pr.description)
            }
        }
        var xp = award(XpEvent.WORKOUT_COMPLETED)
        repeat(records.size) { xp += award(XpEvent.PERSONAL_RECORD) }
        val week = week()
        val weekCompleted = week != null && week.planned > 0 && week.done >= week.planned &&
            !repo.hasXpBetween(XpEvent.WEEK_COMPLETED.key, week.weekStart, week.weekStart.plusDays(6))
        if (weekCompleted) xp += award(XpEvent.WEEK_COMPLETED)
        val minutes = ChronoUnit.MINUTES.between(w.startedAt, now()).toInt().coerceAtLeast(1)
        return WorkoutSummary(minutes, sets.size, sets.sumOf { it.loadKg * it.reps }, records, xp, levelBefore, xpStatus().level, weekCompleted, per)
    }

    // =====================================================================================
    // Progresso
    // =====================================================================================

    fun volumeWeek(): List<MuscleVolumeStatus> {
        val week = week() ?: return emptyList()
        val program = week.program.program.copy(sessions = week.days.mapNotNull { it.session })
        val logs = repo.exerciseLogs().filter { !it.date.isBefore(week.weekStart) && !it.date.isAfter(week.weekStart.plusDays(6)) }
        return dashboard.week(program, logs, today().dayOfWeek)
    }

    /** Tendência dos exercícios principais do programa. */
    fun trends(): List<Pair<Exercise, PerformanceTrend>> {
        val program = program()?.program ?: return emptyList()
        val logs = repo.exerciseLogs()
        val mains = program.sessions.flatMap { it.exercises }.filter { it.role == SlotRole.MAIN }.map { it.exercise }.distinctBy { it.id }
        val logged = logs.map { it.exerciseId }.toSet()
        val extra = logged.filter { id -> mains.none { it.id == id } }.mapNotNull { kb.exerciseOrNull(it) }
        return (mains + extra).map { it to Trends.of(it.id, logs) }
    }

    fun deloadAdvice(): DeloadAdvice {
        val trends = trends().filter { it.second.direction != TrendDirection.INSUFFICIENT_DATA }.map { it.second }
        val recent = repo.readiness(7).filter { !it.at.toLocalDate().isBefore(today().minusDays(7)) }.map { it.score }
        return deload.advise(trends, recent)
    }

    fun records(): List<PrRow> = repo.prs()

    fun exerciseLogs(id: ExerciseId): List<ExerciseLog> = repo.exerciseLogs(id)

    fun xpStatus(): XpStatus = gamification.status(repo.xpEvents().mapNotNull { (k, _) -> XpEvent.values().firstOrNull { it.key == k } })

    fun streak(): Int = gamification.streak(repo.activeDays(), today())

    fun consistency(): ConsistencyView {
        val week = week()
        val stored = program()
        var planned = 0
        var done = 0
        if (stored != null) {
            for (w in 1..4) {
                val ws = weekStart().minusWeeks(w.toLong())
                if (ws.plusDays(6).isBefore(stored.createdAt.toLocalDate())) continue
                val view = week(ws) ?: continue
                planned += view.planned; done += view.done
            }
        }
        return ConsistencyView(week?.done ?: 0, week?.planned ?: 0, if (planned == 0) null else Consistency.pct(planned, done), streak(), xpStatus())
    }

    private fun award(e: XpEvent, oncePerDay: Boolean = false): Int {
        if (oncePerDay && repo.hasXpOn(e.key, today())) return 0
        val pts = gamification.points(e)
        repo.addXp(e.key, pts, now())
        return pts
    }

    // =====================================================================================
    // Corpo
    // =====================================================================================

    fun logBody(weightKg: Double?, waistCm: Double?) {
        repo.addMeasurement(BodyMeasurement(today(), weightKg = weightKg, waistCm = waistCm))
    }

    fun body(): BodyView {
        val all = repo.measurements()
        val height = profile()?.heightCm
        val weights = all.mapNotNull { m -> m.weightKg?.let { WeightEntry(m.date, it) } }
        val waists = all.mapNotNull { m -> m.waistCm?.let { m.date to it } }
        val lastW = weights.lastOrNull()?.kg
        val lastWaist = waists.lastOrNull()?.second
        return BodyView(
            all.lastOrNull(),
            if (lastW != null && height != null) bodyMetrics.bmi(lastW, height) else null,
            if (lastWaist != null && height != null) bodyMetrics.waistToHeight(lastWaist, height) else null,
            weightTrend.analyze(weights), weights, waists,
        )
    }

    fun photos() = repo.photos()
    fun addPhoto(angle: String, uri: String) = repo.addPhoto(today(), angle, uri)
    fun deletePhoto(id: Long) = repo.deletePhoto(id)

    // =====================================================================================
    // Água, sono, nutrição, cardio, mobilidade
    // =====================================================================================

    fun water(): WaterView? {
        val p = profile() ?: return null
        val today = today()
        val session = todayView()?.session?.estimatedMinutes ?: 0
        val cardio = repo.cardio(20).filter { it.at.toLocalDate() == today }.sumOf { it.minutes }.roundToInt()
        val target = hydration.target(HydrationInput(p.weightKg, session + cardio, sweat(), hotClimate()))
        val byDay = repo.waterByDay(today.minusDays(6), today)
        val logs = byDay.map { WaterLog(it.key, it.value) }
        return WaterView(target, hydration.progress(target, logs, today), (6L downTo 0L).map { today.minusDays(it).let { d -> d to (byDay[d] ?: 0) } })
    }

    fun addWater(ml: Int): WaterView? {
        repo.addWater(ml, now())
        val v = water()
        if (v != null && v.progress.consumedMl >= v.target.totalMl) award(XpEvent.HYDRATION_GOAL, oncePerDay = true)
        return v
    }

    fun undoWater() = repo.undoLastWater(today())

    fun setHydrationPrefs(sweat: SweatLevel, hot: Boolean) {
        repo.setPref(UserRepository.PREF_SWEAT, sweat.name)
        repo.setPref(UserRepository.PREF_HOT, hot.toString())
    }

    /** Sono da noite passada. */
    fun logSleep(hours: Double, quality: Int) = repo.logSleep(today().minusDays(1), hours, quality)

    fun sleep() = repo.sleep()

    fun nutrition(): NutritionView? {
        val p = profile() ?: return null
        val meals = repo.mealsOn(today())
        val items = meals.flatMap { it.items }
        return NutritionView(energy.targets(p), meals, items.sumOf { it.kcal }, items.sumOf { it.proteinG ?: 0.0 },
            items.sumOf { it.carbsG ?: 0.0 }, items.sumOf { it.fatG ?: 0.0 }, items.sumOf { it.fiberG ?: 0.0 })
    }

    fun logFood(food: Food, portions: Double, label: String?) {
        val item = MealItem(food.name, food, food.defaultServingG * portions)
        repo.logMeal(label, listOf(MealItemRow(food.id, item.grams, item.kcal, item.proteinG, item.carbsG, item.fatG, item.fiberG)), now())
        if (repo.mealsOn(today()).size <= MAX_MEAL_XP_PER_DAY) award(XpEvent.MEAL_LOGGED)
    }

    fun deleteMeal(id: Long) = repo.deleteMeal(id)

    fun logCardio(kind: String, minutes: Int, rpe: Int?) = repo.logCardio(kind, minutes.toDouble(), rpe, now())
    fun cardio() = repo.cardio()
    fun deleteCardio(id: Long) = repo.deleteCardio(id)

    fun logMobility(region: String, minutes: Int) = repo.logMobility(region, minutes.toDouble(), now())
    fun mobility() = repo.mobility()

    // =====================================================================================
    // Simulador e dados
    // =====================================================================================

    fun simulate(scenarios: List<Scenario>): Simulation? {
        val p = profile() ?: return null
        return simulator.compare(p, screening.evaluate(p, repo.safetyAnswers()), scenarios)
    }

    /**
     * Chamado depois de [deleteEverything]. O app Android usa para cancelar o alarme dos lembretes e
     * tirar da barra as notificações com nome de treino e números (o appcore não conhece o Android).
     */
    @Volatile var onEverythingDeleted: (() -> Unit)? = null

    fun deleteEverything() {
        repo.deleteEverything()
        onEverythingDeleted?.invoke()
    }

    fun exportJson(): String = repo.exportJson(now())

    /**
     * Restaura uma cópia de segurança (o JSON de [exportJson]). Tudo o que há no aparelho é trocado pelo
     * conteúdo da cópia. Liga [reloadNeeded] (a cópia pode trazer exercícios personalizados).
     */
    fun restoreBackup(text: String): Int {
        val n = repo.restoreJson(text)
        reloadNeeded = true
        return n
    }

    // =====================================================================================
    // Histórico em CSV (outros apps, planilhas)
    // =====================================================================================

    fun exportCsv(): String = WorkoutCsv.export(repo.finishedWorkoutsWithSets(), kb)

    fun parseCsv(text: String): WorkoutCsv.Parsed = WorkoutCsv.parse(text, kb)

    data class ImportResult(val workouts: Int, val sets: Int, val duplicates: Int, val skippedSets: Int)

    /**
     * Grava os treinos lidos do CSV. [mapping] completa (ou corrige) os nomes que o app não reconheceu;
     * séries de nomes sem exercício ficam de fora. Treino com o mesmo horário de início de um já salvo é
     * considerado repetido (importar o mesmo arquivo duas vezes não duplica nada).
     */
    fun importCsv(parsed: WorkoutCsv.Parsed, mapping: Map<String, ExerciseId> = emptyMap()): ImportResult {
        start()
        var workouts = 0; var sets = 0; var duplicates = 0; var skipped = 0
        for (w in parsed.workouts) {
            if (repo.workoutStartedAt(w.startedAt)) { duplicates++; continue }
            val rows = w.rows.mapNotNull { r ->
                val id = mapping[r.exercise] ?: parsed.names[r.exercise]
                val ex = id?.let { kb.exerciseOrNull(it) }
                if (ex == null) { skipped++; null } else Triple(ex, r, r.warmup)
            }
            if (rows.none { !it.third }) continue
            val byExercise = rows.filter { !it.third }.groupBy { it.first.id }
            val exercises = byExercise.values.map { it.first().first }
            val roles = Plans.roles(exercises.map { PlanItem(it.id) }, kb)
            val planned = exercises.mapIndexed { i, ex ->
                val rs = byExercise.getValue(ex.id).map { it.second }
                val reps = rs.minOf { it.reps }.coerceAtLeast(1)..rs.maxOf { it.reps }.coerceAtLeast(1)
                PlannedExercise(ex, roles[i], rs.size, com.fitkingia.core.knowledge.RepPrescription(if (ex.timed) 8..12 else reps, 2, 60..120, "controlada", if (ex.timed) reps else null))
            }
            val plan = PlannedSession("import", w.name.take(60), planned, estimatedMinutes = sessionClock.estimateMinutes(planned))
            val minutes = (w.minutes ?: (rows.size * 3)).coerceIn(5, 300)
            repo.importWorkout(w.startedAt, w.startedAt.plusMinutes(minutes.toLong()), plan,
                rows.map { (ex, r, warm) -> Triple(ex.id, SetLog(r.loadKg, r.reps, r.rir), warm) })
            workouts++
            sets += rows.count { !it.third }
        }
        if (workouts > 0) repo.logEvent("csv_import", "{\"workouts\":$workouts}", now())
        return ImportResult(workouts, sets, duplicates, skipped)
    }

    // =====================================================================================
    // Análises: calendário, relatório do mês, todos os exercícios
    // =====================================================================================

    /** Últimas [weeks] semanas (de segunda) até hoje. */
    fun calendar(weeks: Int = 17): List<CalendarDay> {
        val from = weekStart().minusWeeks((weeks - 1).toLong())
        return Analytics.calendar(repo.finishedWorkoutsWithSets(from, today()), from, today())
    }

    fun periodReport(from: LocalDate, to: LocalDate): PeriodReport =
        Analytics.period(repo.finishedWorkoutsWithSets(from, to), from, to, repo.prs(), kb)

    fun monthReport(month: java.time.YearMonth): PeriodReport = periodReport(month.atDay(1), month.atEndOfMonth())

    fun loggedExercises(): List<LoggedExercise> = Analytics.loggedExercises(repo.finishedWorkoutsWithSets(), kb)

    fun trendOf(id: ExerciseId): PerformanceTrend = Trends.of(id, repo.exerciseLogs(id), window = 12)

    companion object {
        private const val PHOTO_PREF = "exercise_photo:"
        const val MAX_MEAL_XP_PER_DAY = 5

        /** Quantas semanas para trás a tela Semana mostra. */
        const val HISTORY_WEEKS = 4L
    }
}

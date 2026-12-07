package com.fitkingia.appcore

import com.fitkingia.core.body.BodyMeasurement
import com.fitkingia.core.explain.Explanation
import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.*
import com.fitkingia.core.program.PlannedSession
import com.fitkingia.core.program.Program
import com.fitkingia.core.program.VolumeCalculator
import com.fitkingia.core.program.VolumeTargets
import com.fitkingia.core.progression.ExerciseLog
import com.fitkingia.core.progression.SetLog
import com.fitkingia.knowledge.sql.SqlDatabase
import com.fitkingia.knowledge.sql.SqlRow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** Programa ativo guardado no user.db, com os ids das sessões (para vincular treinos realizados). */
data class StoredProgram(
    val id: Long, val program: Program, val createdAt: LocalDateTime, val kbVersion: String, val sessionIds: Map<String, Long>,
    val meta: ProgramMeta = ProgramMeta.ENGINE,
)

/** De onde veio o plano: o motor do app, a própria pessoa ou alguém de fora (personal, arquivo, outro app). */
enum class PlanSource(val label: String) { ENGINE("Gerado pelo app"), CUSTOM("Meu treino"), IMPORTED("Recebido") }

data class ProgramMeta(val source: PlanSource, val name: String? = null, val author: String? = null, val notes: String? = null) {
    companion object { val ENGINE = ProgramMeta(PlanSource.ENGINE) }
}

/** Linha da lista "Meus planos". */
data class ProgramSummary(
    val id: Long, val name: String, val meta: ProgramMeta, val createdAt: LocalDateTime, val active: Boolean,
    val sessions: Int, val exercises: Int,
)

/** Exercício criado pela pessoa (fica no user.db; o app o junta ao banco de conhecimento ao abrir). */
data class CustomExerciseDef(
    val id: String, val name: String, val pattern: String, val mechanic: String, val loadType: String,
    val primary: List<String>, val secondary: List<String> = emptyList(), val equipment: List<String> = emptyList(),
    val laterality: String = "BILATERAL", val timed: Boolean = false, val instructions: String? = null,
)

data class CoachStudent(val id: Long, val name: String, val goal: String?, val notes: String?, val createdAt: LocalDateTime, val archived: Boolean)
data class CoachPlanRow(val id: Long, val studentId: Long, val name: String, val planJson: String, val createdAt: LocalDateTime, val sentAt: LocalDateTime?)
data class CoachReportRow(val id: Long, val studentId: Long, val receivedAt: LocalDateTime, val from: LocalDate?, val to: LocalDate?, val reportJson: String)

data class WeekPlan(val weekStart: LocalDate, val fromDay: DayOfWeek, val reason: String, val sessions: List<PlannedSession>)

data class WorkoutRow(
    val id: Long,
    val programSessionId: Long?,
    val sessionKey: String?,
    val startedAt: LocalDateTime,
    val finishedAt: LocalDateTime?,
    val perceived: String?,
    val plan: PlannedSession?,
)

data class LoggedSet(val id: Long, val workoutId: Long, val exerciseId: ExerciseId, val setIndex: Int, val loadKg: Double, val reps: Int, val rir: Int?, val warmup: Boolean)

data class ReadinessRow(val id: Long, val at: LocalDateTime, val score: Int, val sleep: SleepQuality, val energy: Int, val soreness: Int, val stress: Int, val motivation: Int)

data class PrRow(val exerciseId: ExerciseId, val type: String, val value: Double, val date: LocalDate, val description: String)

data class SleepRow(val id: Long, val nightOf: LocalDate, val hours: Double, val quality: Int)

data class CardioRow(val id: Long, val at: LocalDateTime, val kind: String, val minutes: Double, val rpe: Int?)

data class MobilityRow(val id: Long, val at: LocalDateTime, val region: String, val minutes: Double)

data class MealItemRow(val foodId: FoodId, val grams: Double, val kcal: Double, val proteinG: Double?, val carbsG: Double?, val fatG: Double?, val fiberG: Double?)

data class MealRow(val id: Long, val at: LocalDateTime, val label: String?, val items: List<MealItemRow>)

data class PhotoRow(val id: Long, val date: LocalDate, val angle: String, val uri: String)

data class MissedRow(val programSessionId: Long?, val missedOn: LocalDate, val option: Char?)

/**
 * Todo acesso ao user.db. Um único usuário local (id 1). Datas e horas são gravadas em ISO
 * no fuso do aparelho — o app é local e não sincroniza com servidor.
 */
class UserRepository(private val db: SqlDatabase, private val kb: KnowledgeBase) {

    // -------------------------------------------------------------------------------------
    // Perfil
    // -------------------------------------------------------------------------------------

    /** Várias gravações que valem juntas (ex.: desfazer uma troca de dias). */
    fun <T> transaction(block: () -> T): T = db.transaction(block)

    fun hasUser(): Boolean = db.single("SELECT id FROM users WHERE id = ?", listOf(USER)) { it.long("id") } != null

    /**
     * Começar sem questionário: cria o registro local (os dados do app pertencem a ele) com o perfil
     * marcado como "não preenchido". Nada do registro provisório é usado como perfil: [loadProfile] devolve
     * null até a pessoa preencher (opcional) em Mais › Perfil.
     */
    fun ensureUser(now: LocalDateTime) = db.transaction {
        if (!hasUser()) {
            db.execute("INSERT INTO users(id, name, birth_year, sex, height_cm, experience, environment, activity, created_at) VALUES ($USER,?,?,?,?,?,?,?,?)",
                listOf("Você", now.year - 30, "FEMALE", 170.0, ExperienceLevel.values().first().name, null, ActivityLevel.MODERATE.name, now.toString()))
            db.execute("INSERT INTO consents(user_id, kind, granted, decided_at) VALUES ($USER, 'data_storage', 1, ?)", listOf(now.toString()))
            setPref(PREF_PROFILE_PENDING, "true")
        }
    }

    /** Registro criado sem perfil (o perfil é opcional). */
    fun profilePending(): Boolean = pref(PREF_PROFILE_PENDING) == "true"

    fun saveProfile(p: UserProfile, safety: Map<String, Boolean>, waistCm: Int?, sweat: SweatLevel, hot: Boolean, now: LocalDateTime) = db.transaction {
        val birthYear = now.year - p.age
        val args = listOf(p.name, birthYear, p.sex.name, p.heightCm, p.experience.name, p.environment?.value, p.activityLevel.name)
        if (hasUser()) {
            db.execute("UPDATE users SET name=?, birth_year=?, sex=?, height_cm=?, experience=?, environment=?, activity=? WHERE id=$USER", args)
        } else {
            db.execute("INSERT INTO users(id, name, birth_year, sex, height_cm, experience, environment, activity, created_at) VALUES ($USER,?,?,?,?,?,?,?,?)", args + now.toString())
            db.execute("INSERT INTO consents(user_id, kind, granted, decided_at) VALUES ($USER, 'data_storage', 1, ?)", listOf(now.toString()))
        }
        db.execute("DELETE FROM user_goals WHERE user_id=$USER")
        db.execute("INSERT INTO user_goals(user_id, goal, priority, since) VALUES ($USER, ?, 1, ?)", listOf(p.primaryGoal.name, now.toLocalDate().toString()))
        p.secondaryGoal?.let { db.execute("INSERT INTO user_goals(user_id, goal, priority, since) VALUES ($USER, ?, 2, ?)", listOf(it.name, now.toLocalDate().toString())) }

        db.execute("DELETE FROM user_availability WHERE user_id=$USER")
        for (d in DayOfWeek.values()) {
            val m = p.availability.firstOrNull { it.day == d }?.minutes ?: 0
            db.execute("INSERT INTO user_availability(user_id, day_of_week, minutes) VALUES ($USER, ?, ?)", listOf(d.value, m))
        }
        db.execute("DELETE FROM user_equipment WHERE user_id=$USER")
        p.equipment.forEach { db.execute("INSERT INTO user_equipment(user_id, equipment_id) VALUES ($USER, ?)", listOf(it.value)) }

        replaceLimitations(p.limitations, now)

        db.execute("DELETE FROM user_sports WHERE user_id=$USER")
        p.sports.forEach {
            db.execute("INSERT OR IGNORE INTO user_sports(user_id, sport_id, day_of_week, intensity) VALUES ($USER, ?, ?, ?)", listOf(it.sportId.value, it.day.value, it.intensity))
        }
        val previous = safetyAnswers()
        safety.filter { (q, yes) -> previous[q] != yes }.forEach { (q, yes) ->
            db.execute("INSERT OR REPLACE INTO safety_answers(user_id, question_id, answer, answered_at) VALUES ($USER, ?, ?, ?)", listOf(q, yes, now.toString()))
        }
        setPref(PREF_PROFILE_PENDING, null)
        setPref(PREF_MAX_DAYS, p.maxTrainingDays?.toString())
        setPref(PREF_SPLIT, p.preferredSplit?.value)
        setPref(PREF_PRIORITIES, p.priorities.takeIf { it.isNotEmpty() }?.joinToString(",") { it.name })
        setPref(PREF_SWEAT, sweat.name)
        setPref(PREF_HOT, hot.toString())

        val last = measurements().lastOrNull()
        if (last?.weightKg != p.weightKg || (waistCm != null && last.waistCm != waistCm.toDouble())) {
            addMeasurement(BodyMeasurement(now.toLocalDate(), weightKg = p.weightKg, waistCm = waistCm?.toDouble() ?: last?.waistCm))
        }
    }

    fun replaceLimitations(limitations: List<JointLimitation>, now: LocalDateTime) {
        db.execute("UPDATE user_limitations SET resolved_at=? WHERE user_id=$USER AND resolved_at IS NULL", listOf(now.toString()))
        limitations.forEach {
            db.execute("INSERT INTO user_limitations(user_id, joint, severity, note, reported_at) VALUES ($USER, ?, ?, ?, ?)",
                listOf(it.joint.name, it.severity, it.note, now.toString()))
        }
    }

    private class UserHead(val name: String, val birthYear: Int, val sex: String, val height: Double, val experience: String, val environment: String?, val activity: String)

    fun loadProfile(today: LocalDate): UserProfile? {
        if (profilePending()) return null
        val r = db.single("SELECT * FROM users WHERE id=$USER") {
            UserHead(it.str("name"), it.int("birth_year"), it.str("sex"), it.double("height_cm"), it.str("experience"), it.strOrNull("environment"), it.str("activity"))
        } ?: return null
        val goals = db.query("SELECT goal, priority FROM user_goals WHERE user_id=$USER ORDER BY priority") { Goal.valueOf(it.str("goal")) }
        val availability = db.query("SELECT day_of_week, minutes FROM user_availability WHERE user_id=$USER AND minutes > 0 ORDER BY day_of_week") {
            DayAvailability(DayOfWeek.of(it.int("day_of_week")), it.int("minutes"))
        }
        val equipment = db.query("SELECT equipment_id FROM user_equipment WHERE user_id=$USER") { EquipmentId(it.str("equipment_id")) }.toSet()
        val sports = db.query("SELECT * FROM user_sports WHERE user_id=$USER ORDER BY day_of_week") {
            SportCommitment(SportId(it.str("sport_id")), DayOfWeek.of(it.int("day_of_week")), it.int("intensity"))
        }.filter { s -> kb.sports.any { it.id == s.sportId } }
        val prefs = db.query("SELECT exercise_id, preference FROM user_exercise_preferences WHERE user_id=$USER") { ExerciseId(it.str("exercise_id")) to it.str("preference") }
        val weight = measurements().lastOrNull { it.weightKg != null }?.weightKg ?: 70.0
        return UserProfile(
            name = r.name,
            age = today.year - r.birthYear,
            sex = Sex.valueOf(r.sex),
            heightCm = r.height,
            weightKg = weight,
            primaryGoal = goals.first(),
            secondaryGoal = goals.getOrNull(1),
            experience = ExperienceLevel.valueOf(r.experience),
            environment = r.environment?.let(::EnvironmentId),
            equipment = equipment,
            availability = availability,
            sports = sports,
            limitations = activeLimitations(),
            excludedExercises = prefs.filter { it.second == "excluded" }.map { it.first }.toSet(),
            favoriteExercises = prefs.filter { it.second == "favorite" }.map { it.first }.toSet(),
            exerciseHistory = db.query("SELECT DISTINCT exercise_id FROM workout_sets") { ExerciseId(it.str("exercise_id")) }.toSet(),
            preferredSplit = pref(PREF_SPLIT)?.let(::SplitId),
            maxTrainingDays = pref(PREF_MAX_DAYS)?.toIntOrNull(),
            priorities = pref(PREF_PRIORITIES).orEmpty().split(",").filter { it.isNotBlank() }
                .mapNotNull { n -> BodyRegion.values().firstOrNull { it.name == n } }.toCollection(linkedSetOf()),
            activityLevel = ActivityLevel.valueOf(r.activity),
        )
    }

    fun activeLimitations(): List<JointLimitation> =
        db.query("SELECT joint, severity, note FROM user_limitations WHERE user_id=$USER AND resolved_at IS NULL ORDER BY id") {
            JointLimitation(Joint.valueOf(it.str("joint")), it.int("severity"), it.strOrNull("note"))
        }

    /** Última resposta de cada pergunta de segurança. */
    fun safetyAnswers(): Map<String, Boolean> =
        db.query("SELECT question_id, answer FROM safety_answers WHERE user_id=$USER ORDER BY answered_at, rowid") { it.str("question_id") to it.bool("answer") }.toMap()

    fun setExercisePreference(id: ExerciseId, preference: String?) {
        db.execute("DELETE FROM user_exercise_preferences WHERE user_id=$USER AND exercise_id=?", listOf(id.value))
        if (preference != null) db.execute("INSERT INTO user_exercise_preferences(user_id, exercise_id, preference) VALUES ($USER, ?, ?)", listOf(id.value, preference))
    }

    // -------------------------------------------------------------------------------------
    // Preferências (chave/valor)
    // -------------------------------------------------------------------------------------

    fun pref(key: String): String? = db.single("SELECT value FROM user_preferences WHERE user_id=$USER AND key=?", listOf(key)) { it.str("value") }

    /** Preferências cuja chave começa com [prefix] (sem LIKE: "_" nos ids seria curinga). */
    fun prefsWithPrefix(prefix: String): Map<String, String> =
        db.query("SELECT key, value FROM user_preferences WHERE user_id=$USER AND substr(key, 1, ?) = ?", listOf(prefix.length, prefix)) {
            it.str("key") to it.str("value")
        }.toMap()

    fun setPref(key: String, value: String?) {
        db.execute("DELETE FROM user_preferences WHERE user_id=$USER AND key=?", listOf(key))
        if (value != null) db.execute("INSERT INTO user_preferences(user_id, key, value) VALUES ($USER, ?, ?)", listOf(key, value))
    }

    // -------------------------------------------------------------------------------------
    // Programa
    // -------------------------------------------------------------------------------------

    fun saveProgram(program: Program, now: LocalDateTime, meta: ProgramMeta = ProgramMeta.ENGINE): Long = db.transaction {
        db.execute("UPDATE programs SET active=0 WHERE user_id=$USER")
        val explanations = buildJsonObject {
            put("explanations", Codec.explanations(program.explanations))
            put("warnings", Codec.explanations(program.warnings))
        }.toString()
        val version = kb.meta["content_version"] ?: "?"
        val pid = db.insert(
            "INSERT INTO programs(user_id, split_id, focus, tier, created_at, kb_content_version, active, explanations_json, priorities, source, name, author, notes) " +
                "VALUES ($USER,?,?,?,?,?,1,?,?,?,?,?,?)",
            listOf(program.split.id.value, program.focus.name, program.tier.name, now.toString(), version, explanations,
                program.priorities.takeIf { it.isNotEmpty() }?.joinToString(",") { it.name },
                meta.source.name.lowercase(), meta.name, meta.author, meta.notes),
        )
        program.sessions.forEachIndexed { i, s -> insertSession(pid, i, s) }
        db.execute(
            "INSERT INTO recommendation_log(user_id, shown_at, kind, provenance, rule_ids, kb_content_version, payload_json) VALUES ($USER,?,?,?,?,?,?)",
            listOf(now.toString(), "program", "SYSTEM_RULE", (program.explanations + program.warnings).mapNotNull { it.ruleId?.value }.distinct().joinToString(","),
                version, buildJsonObject { put("program_id", JsonPrimitive(pid)); put("split", JsonPrimitive(program.split.id.value)) }.toString()),
        )
        pid
    }

    private fun insertSession(programId: Long, position: Int, s: PlannedSession) {
        val sid = db.insert(
            "INSERT INTO program_sessions(program_id, position, key, name, day_of_week, budget_minutes, estimated_minutes, notes) VALUES (?,?,?,?,?,?,?,?)",
            listOf(programId, position, s.key, s.name, s.day?.value, s.budgetMinutes, s.estimatedMinutes, s.notes?.takeIf { it.isNotBlank() }),
        )
        s.exercises.forEachIndexed { j, e -> insertExercise(sid, j, e) }
    }

    private fun insertExercise(sessionId: Long, position: Int, e: com.fitkingia.core.program.PlannedExercise) {
        val p = e.prescription
        db.execute(
            "INSERT INTO program_exercises(session_id, position, exercise_id, role, sets, reps_min, reps_max, rir, rest_seconds, rest_min, rest_max, hold_min, hold_max, tempo, note, superset, label) " +
                "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
            listOf(sessionId, position, e.exercise.id.value, e.role.name, e.sets, p.reps.first, p.reps.last, p.rir, e.restSeconds,
                p.restSeconds.first, p.restSeconds.last, p.holdSeconds?.first, p.holdSeconds?.last, p.tempo, e.note, e.superset, Plans.labelOf(e, kb)),
        )
    }

    /** Substitui as sessões do programa ativo (ex.: troca de exercício), mantendo ids das sessões. */
    fun replaceSessionExercises(sessionId: Long, session: PlannedSession) = db.transaction {
        db.execute("DELETE FROM program_exercises WHERE session_id=?", listOf(sessionId))
        session.exercises.forEachIndexed { j, e -> insertExercise(sessionId, j, e) }
        db.execute("UPDATE program_sessions SET estimated_minutes=? WHERE id=?", listOf(session.estimatedMinutes, sessionId))
    }

    fun activeProgram(): StoredProgram? =
        db.single("SELECT id FROM programs WHERE user_id=$USER AND active=1 ORDER BY id DESC LIMIT 1") { it.long("id") }?.let(::program)

    /** Qualquer plano salvo (ativo ou não), pelo id. */
    fun program(id: Long): StoredProgram? {
        data class Head(val id: Long, val split: String, val focus: String, val tier: String, val created: String, val version: String, val json: String?, val priorities: String?, val meta: ProgramMeta)
        val h = db.single("SELECT * FROM programs WHERE user_id=$USER AND id=?", listOf(id)) {
            Head(it.long("id"), it.str("split_id"), it.str("focus"), it.str("tier"), it.str("created_at"), it.str("kb_content_version"),
                it.strOrNull("explanations_json"), it.strOrNull("priorities"), metaFrom(it))
        } ?: return null
        data class SRow(val id: Long, val key: String, val name: String, val day: Int?, val budget: Int?, val est: Int, val notes: String?)
        val sessionRows = db.query("SELECT * FROM program_sessions WHERE program_id=? ORDER BY position", listOf(h.id)) {
            SRow(it.long("id"), it.str("key"), it.str("name"), it.intOrNull("day_of_week"), it.intOrNull("budget_minutes"), it.int("estimated_minutes"),
                it.strOrNull("notes"))
        }
        val sessions = sessionRows.map { s ->
            val items = db.query("SELECT * FROM program_exercises WHERE session_id=? ORDER BY position", listOf(s.id)) { r ->
                val ex = kb.exerciseOrNull(ExerciseId(r.str("exercise_id")))?.let { Plans.labeled(it, r.strOrNull("label")) }
                ex?.let {
                    com.fitkingia.core.program.PlannedExercise(
                        it, SlotRole.valueOf(r.str("role")), r.int("sets"),
                        com.fitkingia.core.knowledge.RepPrescription(
                            r.int("reps_min")..r.int("reps_max"), r.int("rir"), r.int("rest_min")..r.int("rest_max"), r.str("tempo"),
                            r.intOrNull("hold_min")?.let { a -> a..r.int("hold_max") },
                        ),
                        r.int("rest_seconds"), note = r.strOrNull("note"), superset = r.strOrNull("superset"),
                    )
                }
            }.filterNotNull()
            PlannedSession(s.key, LegacyNames.pt(s.name), items, s.day?.let(DayOfWeek::of), s.budget, s.est, s.notes)
        }
        // Plano montado pela pessoa ou recebido não vem de um modelo do banco: o "modelo" é o próprio plano.
        val split = kb.splits.firstOrNull { it.id.value == h.split && h.meta.source == PlanSource.ENGINE }
            ?: Plans.syntheticSplit(h.split, h.meta.name ?: "Meu treino", sessions)
        val focus = TrainingFocus.valueOf(h.focus)
        val tier = TrainingTier.valueOf(h.tier)
        val priorities = h.priorities.orEmpty().split(",").filter { it.isNotBlank() }
            .mapNotNull { n -> BodyRegion.values().firstOrNull { it.name == n } }.toSet()
        val json = h.json?.let { Json.parseToJsonElement(it).jsonObject }
        val program = Program(
            split, focus, tier, sessions, VolumeCalculator(kb.ruleSet.volume.params).weekly(sessions),
            VolumeTargets(kb).forProgram(focus, tier, priorities),
            Codec.explanationsFrom(json?.get("explanations")?.jsonArray), Codec.explanationsFrom(json?.get("warnings")?.jsonArray),
            priorities = priorities,
        )
        return StoredProgram(h.id, program, LocalDateTime.parse(h.created), h.version, sessionRows.associate { it.key to it.id }, h.meta)
    }

    private fun metaFrom(r: SqlRow) = ProgramMeta(
        PlanSource.values().firstOrNull { it.name.equals(r.strOrNull("source") ?: "engine", ignoreCase = true) } ?: PlanSource.ENGINE,
        r.strOrNull("name"), r.strOrNull("author"), r.strOrNull("notes"),
    )

    /** "Meus planos": todos os planos salvos, o ativo primeiro. */
    fun programs(): List<ProgramSummary> = db.query(
        "SELECT p.*, (SELECT COUNT(*) FROM program_sessions s WHERE s.program_id=p.id) AS n_sessions, " +
            "(SELECT COUNT(*) FROM program_exercises e JOIN program_sessions s ON s.id=e.session_id WHERE s.program_id=p.id) AS n_ex " +
            "FROM programs p WHERE p.user_id=$USER ORDER BY p.active DESC, p.id DESC",
    ) {
        val meta = metaFrom(it)
        val name = meta.name ?: kb.splits.firstOrNull { s -> s.id.value == it.str("split_id") }?.name ?: "Plano"
        ProgramSummary(it.long("id"), name, meta, LocalDateTime.parse(it.str("created_at")), it.int("active") == 1, it.int("n_sessions"), it.int("n_ex"))
    }

    /**
     * Regrava um plano editado no mesmo registro: dias com a mesma chave mantêm o id da sessão (os treinos já
     * feitos continuam ligados ao dia certo), dias novos entram, dias removidos saem.
     */
    fun updateProgram(id: Long, program: Program, meta: ProgramMeta) = db.transaction {
        db.execute("UPDATE programs SET name=?, author=?, notes=?, source=?, split_id=?, focus=?, tier=? WHERE user_id=$USER AND id=?",
            listOf(meta.name, meta.author, meta.notes, meta.source.name.lowercase(), program.split.id.value, program.focus.name, program.tier.name, id))
        val existing = db.query("SELECT id, key FROM program_sessions WHERE program_id=?", listOf(id)) { it.str("key") to it.long("id") }.toMap()
        val keys = program.sessions.map { it.key }.toSet()
        for ((k, sid) in existing) if (k !in keys) db.execute("DELETE FROM program_sessions WHERE id=?", listOf(sid))
        program.sessions.forEachIndexed { i, s ->
            val sid = existing[s.key]
            if (sid == null) insertSession(id, i, s)
            else {
                db.execute("UPDATE program_sessions SET position=?, name=?, day_of_week=?, budget_minutes=?, estimated_minutes=?, notes=? WHERE id=?",
                    listOf(i, s.name, s.day?.value, s.budgetMinutes, s.estimatedMinutes, s.notes?.takeIf { it.isNotBlank() }, sid))
                db.execute("DELETE FROM program_exercises WHERE session_id=?", listOf(sid))
                s.exercises.forEachIndexed { j, e -> insertExercise(sid, j, e) }
            }
        }
    }

    fun activateProgram(id: Long) = db.transaction {
        db.execute("UPDATE programs SET active=0 WHERE user_id=$USER")
        db.execute("UPDATE programs SET active=1 WHERE user_id=$USER AND id=?", listOf(id))
    }

    /** Apaga um plano. Os treinos feitos com ele continuam no histórico (a sessão vira NULL). */
    fun deleteProgram(id: Long) = db.execute("DELETE FROM programs WHERE user_id=$USER AND id=?", listOf(id))

    fun renameProgram(id: Long, name: String) = db.execute("UPDATE programs SET name=? WHERE user_id=$USER AND id=?", listOf(name, id))

    // -------------------------------------------------------------------------------------
    // Exercícios personalizados e anotações de aparelho
    // -------------------------------------------------------------------------------------

    fun customExercises(): List<CustomExerciseDef> = db.query("SELECT * FROM custom_exercises WHERE user_id=$USER ORDER BY name") {
        fun csv(c: String) = it.str(c).split(",").map(String::trim).filter(String::isNotEmpty)
        CustomExerciseDef(
            it.str("id"), it.str("name"), it.str("pattern"), it.str("mechanic"), it.str("load_type"),
            csv("primary_csv"), csv("secondary_csv"), csv("equipment_csv"), it.str("laterality"), it.int("timed") == 1, it.strOrNull("instructions"),
        )
    }

    fun saveCustomExercise(d: CustomExerciseDef, now: LocalDateTime) = db.transaction {
        db.execute("DELETE FROM custom_exercises WHERE user_id=$USER AND id=?", listOf(d.id))
        db.execute(
            "INSERT INTO custom_exercises(id, user_id, name, pattern, mechanic, laterality, load_type, primary_csv, secondary_csv, equipment_csv, timed, instructions, created_at) " +
                "VALUES (?,$USER,?,?,?,?,?,?,?,?,?,?,?)",
            listOf(d.id, d.name, d.pattern, d.mechanic, d.laterality, d.loadType, d.primary.joinToString(","), d.secondary.joinToString(","),
                d.equipment.joinToString(","), if (d.timed) 1 else 0, d.instructions, now.toString()),
        )
    }

    fun deleteCustomExercise(id: String) = db.execute("DELETE FROM custom_exercises WHERE user_id=$USER AND id=?", listOf(id))

    fun exerciseNote(exerciseId: ExerciseId): String? =
        db.single("SELECT note FROM exercise_notes WHERE user_id=$USER AND exercise_id=?", listOf(exerciseId.value)) { it.str("note") }

    fun setExerciseNote(exerciseId: ExerciseId, note: String?, now: LocalDateTime) = db.transaction {
        db.execute("DELETE FROM exercise_notes WHERE user_id=$USER AND exercise_id=?", listOf(exerciseId.value))
        if (!note.isNullOrBlank()) db.execute("INSERT INTO exercise_notes(user_id, exercise_id, note, updated_at) VALUES ($USER,?,?,?)",
            listOf(exerciseId.value, note.trim(), now.toString()))
    }

    // -------------------------------------------------------------------------------------
    // Modo personal (alunos, planos enviados, relatórios recebidos)
    // -------------------------------------------------------------------------------------

    fun coachStudents(includeArchived: Boolean = false): List<CoachStudent> =
        db.query("SELECT * FROM coach_students WHERE user_id=$USER ${if (includeArchived) "" else "AND archived=0"} ORDER BY name") {
            CoachStudent(it.long("id"), it.str("name"), it.strOrNull("goal"), it.strOrNull("notes"), LocalDateTime.parse(it.str("created_at")), it.int("archived") == 1)
        }

    fun coachStudent(id: Long): CoachStudent? =
        db.single("SELECT * FROM coach_students WHERE user_id=$USER AND id=?", listOf(id)) {
            CoachStudent(it.long("id"), it.str("name"), it.strOrNull("goal"), it.strOrNull("notes"), LocalDateTime.parse(it.str("created_at")), it.int("archived") == 1)
        }

    fun addCoachStudent(name: String, goal: String?, notes: String?, now: LocalDateTime): Long =
        db.insert("INSERT INTO coach_students(user_id, name, goal, notes, created_at) VALUES ($USER,?,?,?,?)", listOf(name, goal, notes, now.toString()))

    fun updateCoachStudent(id: Long, name: String, goal: String?, notes: String?, archived: Boolean) =
        db.execute("UPDATE coach_students SET name=?, goal=?, notes=?, archived=? WHERE user_id=$USER AND id=?", listOf(name, goal, notes, if (archived) 1 else 0, id))

    fun deleteCoachStudent(id: Long) = db.execute("DELETE FROM coach_students WHERE user_id=$USER AND id=?", listOf(id))

    fun coachPlans(studentId: Long): List<CoachPlanRow> =
        db.query("SELECT * FROM coach_plans WHERE student_id=? ORDER BY id DESC", listOf(studentId)) {
            CoachPlanRow(it.long("id"), it.long("student_id"), it.str("name"), it.str("plan_json"), LocalDateTime.parse(it.str("created_at")),
                it.strOrNull("sent_at")?.let(LocalDateTime::parse))
        }

    fun saveCoachPlan(studentId: Long, name: String, planJson: String, now: LocalDateTime, id: Long? = null): Long = db.transaction {
        if (id != null) {
            db.execute("UPDATE coach_plans SET name=?, plan_json=? WHERE id=? AND student_id=?", listOf(name, planJson, id, studentId)); id
        } else db.insert("INSERT INTO coach_plans(student_id, name, plan_json, created_at) VALUES (?,?,?,?)", listOf(studentId, name, planJson, now.toString()))
    }

    fun markCoachPlanSent(id: Long, now: LocalDateTime) = db.execute("UPDATE coach_plans SET sent_at=? WHERE id=?", listOf(now.toString(), id))

    fun deleteCoachPlan(id: Long) = db.execute("DELETE FROM coach_plans WHERE id=?", listOf(id))

    fun coachReports(studentId: Long): List<CoachReportRow> =
        db.query("SELECT * FROM coach_reports WHERE student_id=? ORDER BY received_at DESC", listOf(studentId)) {
            CoachReportRow(it.long("id"), it.long("student_id"), LocalDateTime.parse(it.str("received_at")),
                it.strOrNull("period_from")?.let(LocalDate::parse), it.strOrNull("period_to")?.let(LocalDate::parse), it.str("report_json"))
        }

    fun addCoachReport(studentId: Long, from: LocalDate?, to: LocalDate?, json: String, now: LocalDateTime): Long =
        db.insert("INSERT INTO coach_reports(student_id, received_at, period_from, period_to, report_json) VALUES (?,?,?,?,?)",
            listOf(studentId, now.toString(), from?.toString(), to?.toString(), json))

    fun saveWeekPlan(plan: WeekPlan, now: LocalDateTime) {
        db.execute("DELETE FROM week_plans WHERE user_id=$USER AND week_start=?", listOf(plan.weekStart.toString()))
        db.execute("INSERT INTO week_plans(user_id, week_start, from_day, reason, sessions_json, created_at) VALUES ($USER,?,?,?,?,?)",
            listOf(plan.weekStart.toString(), plan.fromDay.value, plan.reason, Codec.sessions(plan.sessions), now.toString()))
    }

    fun weekPlan(weekStart: LocalDate): WeekPlan? =
        db.single("SELECT * FROM week_plans WHERE user_id=$USER AND week_start=?", listOf(weekStart.toString())) {
            WeekPlan(weekStart, DayOfWeek.of(it.int("from_day")), LegacyNames.pt(it.str("reason")), Codec.sessionsFrom(it.str("sessions_json"), kb))
        }

    fun clearWeekPlans() = db.execute("DELETE FROM week_plans WHERE user_id=$USER")

    fun deleteWeekPlan(weekStart: LocalDate) =
        db.execute("DELETE FROM week_plans WHERE user_id=$USER AND week_start=?", listOf(weekStart.toString()))

    /**
     * Troca permanente de dias: muda dia, tempo do dia e exercícios das sessões indicadas (ids mantidos,
     * para os treinos já feitos continuarem vinculados) e renumera as posições na ordem dos dias.
     */
    fun rescheduleProgramSessions(programId: Long, sessions: Map<Long, PlannedSession>) = db.transaction {
        for ((id, s) in sessions) {
            db.execute("UPDATE program_sessions SET day_of_week=?, budget_minutes=?, estimated_minutes=? WHERE id=?",
                listOf(s.day?.value, s.budgetMinutes, s.estimatedMinutes, id))
            db.execute("DELETE FROM program_exercises WHERE session_id=?", listOf(id))
            s.exercises.forEachIndexed { j, e -> insertExercise(id, j, e) }
        }
        val order = db.query("SELECT id FROM program_sessions WHERE program_id=? ORDER BY COALESCE(day_of_week, 8), position", listOf(programId)) { it.long("id") }
        order.forEachIndexed { i, id -> db.execute("UPDATE program_sessions SET position=? WHERE id=?", listOf(i, id)) }
    }

    // -------------------------------------------------------------------------------------
    // Treinos
    // -------------------------------------------------------------------------------------

    fun startWorkout(programSessionId: Long?, readinessId: Long?, plan: PlannedSession, now: LocalDateTime): Long =
        db.insert("INSERT INTO workouts(user_id, program_session_id, readiness_check_id, started_at, plan_json) VALUES ($USER,?,?,?,?)",
            listOf(programSessionId, readinessId, now.toString(), Codec.session(plan).toString()))

    fun updateWorkoutPlan(workoutId: Long, plan: PlannedSession) =
        db.execute("UPDATE workouts SET plan_json=? WHERE id=?", listOf(Codec.session(plan).toString(), workoutId))

    fun logSet(workoutId: Long, exerciseId: ExerciseId, setIndex: Int, loadKg: Double, reps: Int, rir: Int?, warmup: Boolean, now: LocalDateTime): Long =
        db.insert("INSERT INTO workout_sets(workout_id, exercise_id, set_index, load_kg, reps, rir, is_warmup, completed_at) VALUES (?,?,?,?,?,?,?,?)",
            listOf(workoutId, exerciseId.value, setIndex, loadKg, reps, rir, warmup, now.toString()))

    fun deleteSet(setId: Long) = db.execute("DELETE FROM workout_sets WHERE id=?", listOf(setId))

    fun finishWorkout(workoutId: Long, perceived: String?, now: LocalDateTime) =
        db.execute("UPDATE workouts SET finished_at=?, perceived=? WHERE id=?", listOf(now.toString(), perceived, workoutId))

    fun discardWorkout(workoutId: Long) = db.execute("DELETE FROM workouts WHERE id=?", listOf(workoutId))

    fun workout(id: Long): WorkoutRow? = db.single("$WORKOUT_SELECT WHERE w.id=?", listOf(id), ::workoutFrom)

    fun unfinishedWorkout(): WorkoutRow? = db.single("$WORKOUT_SELECT WHERE w.user_id=$USER AND w.finished_at IS NULL ORDER BY w.id DESC LIMIT 1", map = ::workoutFrom)

    fun workoutsBetween(from: LocalDate, toInclusive: LocalDate, finishedOnly: Boolean = true): List<WorkoutRow> =
        db.query("$WORKOUT_SELECT WHERE w.user_id=$USER AND substr(w.started_at,1,10) BETWEEN ? AND ?" +
            (if (finishedOnly) " AND w.finished_at IS NOT NULL" else "") + " ORDER BY w.started_at",
            listOf(from.toString(), toInclusive.toString()), ::workoutFrom)

    private fun workoutFrom(r: SqlRow) = WorkoutRow(
        r.long("id"), r.longOrNull("program_session_id"), r.strOrNull("session_key"), LocalDateTime.parse(r.str("started_at")),
        r.strOrNull("finished_at")?.let(LocalDateTime::parse), r.strOrNull("perceived"),
        r.strOrNull("plan_json")?.let { Codec.sessionFrom(Json.parseToJsonElement(it).jsonObject, kb) },
    )

    fun sets(workoutId: Long): List<LoggedSet> =
        db.query("SELECT * FROM workout_sets WHERE workout_id=? ORDER BY id", listOf(workoutId), ::setFrom)

    /** Treinos concluídos com as séries (análises, exportação CSV). Uma consulta para as séries de todos. */
    fun finishedWorkoutsWithSets(from: LocalDate? = null, toInclusive: LocalDate? = null): List<WorkoutWithSets> {
        val rows = workoutsBetween(from ?: LocalDate.of(1970, 1, 1), toInclusive ?: LocalDate.of(9999, 12, 31))
        if (rows.isEmpty()) return emptyList()
        val sets = db.query(
            "SELECT s.* FROM workout_sets s JOIN workouts w ON w.id = s.workout_id WHERE w.user_id=$USER AND w.finished_at IS NOT NULL ORDER BY s.id",
        ) { setFrom(it) }.groupBy { it.workoutId }
        return rows.map { WorkoutWithSets(it, sets[it.id].orEmpty()) }
    }

    fun workoutStartedAt(at: LocalDateTime): Boolean =
        db.single("SELECT COUNT(*) AS n FROM workouts WHERE user_id=$USER AND started_at=?", listOf(at.toString())) { it.int("n") }!! > 0

    /** Treino já concluído vindo de outro app (importação): entra com as séries e o horário original. */
    fun importWorkout(startedAt: LocalDateTime, finishedAt: LocalDateTime, plan: PlannedSession, sets: List<Triple<ExerciseId, SetLog, Boolean>>): Long =
        db.transaction {
            val id = db.insert("INSERT INTO workouts(user_id, program_session_id, readiness_check_id, started_at, finished_at, plan_json) VALUES ($USER,NULL,NULL,?,?,?)",
                listOf(startedAt.toString(), finishedAt.toString(), Codec.session(plan).toString()))
            val order = HashMap<ExerciseId, Int>()
            for ((ex, s, warmup) in sets) {
                val n = order.merge(ex, 1, Int::plus)!!
                db.insert("INSERT INTO workout_sets(workout_id, exercise_id, set_index, load_kg, reps, rir, is_warmup, completed_at) VALUES (?,?,?,?,?,?,?,?)",
                    listOf(id, ex.value, n, s.loadKg, s.reps, s.rir, warmup, finishedAt.toString()))
            }
            id
        }

    /**
     * Restaura uma cópia feita por [exportJson]: apaga o que há no aparelho e grava as tabelas da cópia, na
     * ordem de criação (as chaves estrangeiras ficam satisfeitas). Colunas que não existem mais são ignoradas
     * e as novas ficam com o padrão — cópia de uma versão antiga do app também volta. Devolve linhas gravadas.
     */
    fun restoreJson(text: String): Int {
        val root = runCatching { Json.parseToJsonElement(text).jsonObject }.getOrNull()
        require(root != null && (root["app"] as? JsonPrimitive)?.content == "FitKingIA") { "Este arquivo não é uma cópia de segurança do FitKingIA." }
        val tables = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY rowid") { it.str("name") }
        var rows = 0
        db.transaction {
            for (t in tables.reversed()) db.execute("DELETE FROM $t")
            for (t in tables) {
                val data = root[t] as? kotlinx.serialization.json.JsonArray ?: continue
                // Tipo declarado de cada coluna: a cópia guarda tudo como texto, e o CHECK (x IN (0,1)) quer número.
                val cols = db.query("PRAGMA table_info($t)") { it.str("name") to it.str("type").uppercase() }.toMap()
                for (el in data) {
                    val obj = el as? JsonObject ?: continue
                    val present = obj.keys.filter { it in cols }
                    if (present.isEmpty()) continue
                    val values = present.map { k ->
                        val raw = (obj[k] as? JsonPrimitive)?.takeIf { it !is kotlinx.serialization.json.JsonNull }?.content
                        val type = cols.getValue(k)
                        when {
                            raw == null -> null
                            "INT" in type || "BOOL" in type -> raw.toLongOrNull() ?: raw
                            "REAL" in type || "DOUB" in type || "FLOA" in type || "NUM" in type -> raw.toDoubleOrNull() ?: raw
                            else -> raw
                        }
                    }
                    db.execute("INSERT INTO $t(${present.joinToString(",")}) VALUES (${present.joinToString(",") { "?" }})", values)
                    rows++
                }
            }
        }
        return rows
    }

    private fun setFrom(r: SqlRow) = LoggedSet(r.long("id"), r.long("workout_id"), ExerciseId(r.str("exercise_id")), r.int("set_index"),
        r.double("load_kg"), r.int("reps"), r.intOrNull("rir"), r.bool("is_warmup"))

    /** Histórico de exercícios (séries de trabalho), um registro por exercício por treino concluído. */
    fun exerciseLogs(exercise: ExerciseId? = null): List<ExerciseLog> {
        data class R(val workout: Long, val date: LocalDate, val set: LoggedSet)
        val rows = db.query(
            "SELECT s.*, w.started_at FROM workout_sets s JOIN workouts w ON w.id = s.workout_id " +
                "WHERE w.user_id=$USER AND w.finished_at IS NOT NULL AND s.is_warmup = 0" +
                (if (exercise != null) " AND s.exercise_id = ?" else "") + " ORDER BY w.started_at, s.id",
            listOfNotNull(exercise?.value),
        ) { R(it.long("workout_id"), LocalDate.parse(it.str("started_at").substring(0, 10)), setFrom(it)) }
        return rows.groupBy { it.workout to it.set.exerciseId }.map { (k, v) ->
            ExerciseLog(k.second, v.first().date, v.map { SetLog(it.set.loadKg, it.set.reps, it.set.rir) })
        }
    }

    // -------------------------------------------------------------------------------------
    // Prontidão, faltas, PRs, XP
    // -------------------------------------------------------------------------------------

    fun saveReadiness(r: ReadinessRow): Long =
        db.insert("INSERT INTO readiness_checks(user_id, checked_at, sleep, energy, soreness, stress, motivation, score) VALUES ($USER,?,?,?,?,?,?,?)",
            listOf(r.at.toString(), r.sleep.name, r.energy, r.soreness, r.stress, r.motivation, r.score))

    fun readiness(limit: Int = 30): List<ReadinessRow> =
        db.query("SELECT * FROM readiness_checks WHERE user_id=$USER ORDER BY checked_at DESC, id DESC LIMIT $limit") {
            ReadinessRow(it.long("id"), LocalDateTime.parse(it.str("checked_at")), it.int("score"), SleepQuality.valueOf(it.str("sleep")),
                it.int("energy"), it.int("soreness"), it.int("stress"), it.int("motivation"))
        }

    fun deleteReadiness(id: Long) = db.execute("DELETE FROM readiness_checks WHERE id=?", listOf(id))

    /** Decisão sobre um treino perdido; devolve o id (para “Desfazer”). */
    fun recordMissed(programSessionId: Long?, missedOn: LocalDate, option: Char, now: LocalDateTime): Long =
        db.insert("INSERT INTO missed_workouts(user_id, program_session_id, missed_on, chosen_option, decided_at) VALUES ($USER,?,?,?,?)",
            listOf(programSessionId, missedOn.toString(), option.toString(), now.toString()))

    fun deleteMissed(id: Long) = db.execute("DELETE FROM missed_workouts WHERE user_id=$USER AND id=?", listOf(id))

    fun missedBetween(from: LocalDate, to: LocalDate): List<MissedRow> =
        db.query("SELECT * FROM missed_workouts WHERE user_id=$USER AND missed_on BETWEEN ? AND ?", listOf(from.toString(), to.toString())) {
            MissedRow(it.longOrNull("program_session_id"), LocalDate.parse(it.str("missed_on")), it.strOrNull("chosen_option")?.firstOrNull())
        }

    fun savePr(exerciseId: ExerciseId, type: String, value: Double, date: LocalDate, workoutId: Long?, description: String) =
        db.execute("INSERT INTO personal_records(user_id, exercise_id, type, value, achieved_on, workout_id, description) VALUES ($USER,?,?,?,?,?,?)",
            listOf(exerciseId.value, type, value, date.toString(), workoutId, description))

    fun prs(): List<PrRow> = db.query("SELECT * FROM personal_records WHERE user_id=$USER ORDER BY achieved_on DESC, id DESC") {
        PrRow(ExerciseId(it.str("exercise_id")), it.str("type"), it.double("value"), LocalDate.parse(it.str("achieved_on")), it.str("description"))
    }

    fun addXp(event: String, points: Int, at: LocalDateTime) =
        db.execute("INSERT INTO xp_events(user_id, event, points, at) VALUES ($USER,?,?,?)", listOf(event, points, at.toString()))

    fun xpEvents(): List<Pair<String, LocalDateTime>> =
        db.query("SELECT event, at FROM xp_events WHERE user_id=$USER ORDER BY at") { it.str("event") to LocalDateTime.parse(it.str("at")) }

    fun hasXpOn(event: String, date: LocalDate): Boolean =
        db.single("SELECT COUNT(*) AS n FROM xp_events WHERE user_id=$USER AND event=? AND substr(at,1,10)=?", listOf(event, date.toString())) { it.int("n") }!! > 0

    fun hasXpBetween(event: String, from: LocalDate, to: LocalDate): Boolean =
        db.single("SELECT COUNT(*) AS n FROM xp_events WHERE user_id=$USER AND event=? AND substr(at,1,10) BETWEEN ? AND ?",
            listOf(event, from.toString(), to.toString())) { it.int("n") }!! > 0

    /**
     * Dias com qualquer registro (treino, check-in, água, refeição, sono, peso/medidas, foto, cardio,
     * mobilidade) — é o que o 🔥 da tela Hoje e o lembrete da sequência ("qualquer registro conta") usam.
     * O sono é guardado pela noite (night_of = ontem): conta no dia seguinte, quando foi registrado.
     */
    fun activeDays(): Set<LocalDate> {
        val q = listOf(
            "SELECT DISTINCT date(night_of, '+1 day') AS d FROM sleep_logs WHERE user_id=$USER",
            "SELECT DISTINCT measured_on AS d FROM body_measurements WHERE user_id=$USER",
            "SELECT DISTINCT taken_on AS d FROM progress_photos WHERE user_id=$USER",
            "SELECT DISTINCT substr(started_at,1,10) AS d FROM workouts WHERE user_id=$USER AND finished_at IS NOT NULL",
            "SELECT DISTINCT substr(checked_at,1,10) AS d FROM readiness_checks WHERE user_id=$USER",
            "SELECT DISTINCT substr(logged_at,1,10) AS d FROM water_logs WHERE user_id=$USER",
            "SELECT DISTINCT substr(eaten_at,1,10) AS d FROM meals WHERE user_id=$USER",
            "SELECT DISTINCT substr(started_at,1,10) AS d FROM cardio_sessions WHERE user_id=$USER",
            "SELECT DISTINCT substr(done_at,1,10) AS d FROM mobility_sessions WHERE user_id=$USER",
        )
        return q.flatMap { sql -> db.query(sql) { LocalDate.parse(it.str("d")) } }.toSet()
    }

    // -------------------------------------------------------------------------------------
    // Corpo, água, sono, refeições, cardio, mobilidade, fotos
    // -------------------------------------------------------------------------------------

    /** Uma medição por dia: registrar de novo no mesmo dia atualiza os campos informados. */
    fun addMeasurement(m: BodyMeasurement) = db.transaction {
        val existing = db.single("SELECT id FROM body_measurements WHERE user_id=$USER AND measured_on=?", listOf(m.date.toString())) { it.long("id") }
        if (existing == null) {
            db.execute("INSERT INTO body_measurements(user_id, measured_on, weight_kg, waist_cm, abdomen_cm, hip_cm) VALUES ($USER,?,?,?,?,?)",
                listOf(m.date.toString(), m.weightKg, m.waistCm, m.abdomenCm, m.hipCm))
        } else {
            db.execute("UPDATE body_measurements SET weight_kg=COALESCE(?, weight_kg), waist_cm=COALESCE(?, waist_cm), abdomen_cm=COALESCE(?, abdomen_cm), hip_cm=COALESCE(?, hip_cm) WHERE id=?",
                listOf(m.weightKg, m.waistCm, m.abdomenCm, m.hipCm, existing))
        }
    }

    fun measurements(): List<BodyMeasurement> = db.query("SELECT * FROM body_measurements WHERE user_id=$USER ORDER BY measured_on") {
        BodyMeasurement(LocalDate.parse(it.str("measured_on")), it.doubleOrNull("weight_kg"), it.doubleOrNull("waist_cm"), it.doubleOrNull("abdomen_cm"), it.doubleOrNull("hip_cm"))
    }

    fun addWater(ml: Int, at: LocalDateTime) = db.execute("INSERT INTO water_logs(user_id, logged_at, ml) VALUES ($USER,?,?)", listOf(at.toString(), ml))

    fun undoLastWater(date: LocalDate) =
        db.execute("DELETE FROM water_logs WHERE id = (SELECT id FROM water_logs WHERE user_id=$USER AND substr(logged_at,1,10)=? ORDER BY id DESC LIMIT 1)", listOf(date.toString()))

    fun waterByDay(from: LocalDate, to: LocalDate): Map<LocalDate, Int> =
        db.query("SELECT substr(logged_at,1,10) AS d, SUM(ml) AS ml FROM water_logs WHERE user_id=$USER AND substr(logged_at,1,10) BETWEEN ? AND ? GROUP BY d",
            listOf(from.toString(), to.toString())) { LocalDate.parse(it.str("d")) to it.int("ml") }.toMap()

    fun logSleep(nightOf: LocalDate, hours: Double, quality: Int) = db.transaction {
        db.execute("DELETE FROM sleep_logs WHERE user_id=$USER AND night_of=?", listOf(nightOf.toString()))
        db.execute("INSERT INTO sleep_logs(user_id, night_of, hours, quality) VALUES ($USER,?,?,?)", listOf(nightOf.toString(), hours, quality))
    }

    fun sleep(limit: Int = 30): List<SleepRow> = db.query("SELECT * FROM sleep_logs WHERE user_id=$USER ORDER BY night_of DESC LIMIT $limit") {
        SleepRow(it.long("id"), LocalDate.parse(it.str("night_of")), it.double("hours"), it.int("quality"))
    }

    fun logMeal(label: String?, items: List<MealItemRow>, at: LocalDateTime): Long = db.transaction {
        val id = db.insert("INSERT INTO meals(user_id, eaten_at, label) VALUES ($USER,?,?)", listOf(at.toString(), label))
        items.forEach {
            db.execute("INSERT INTO meal_items(meal_id, food_id, grams, kcal, protein_g, carbs_g, fat_g, fiber_g) VALUES (?,?,?,?,?,?,?,?)",
                listOf(id, it.foodId.value, it.grams, it.kcal, it.proteinG, it.carbsG, it.fatG, it.fiberG))
        }
        id
    }

    fun deleteMeal(id: Long) = db.execute("DELETE FROM meals WHERE id=?", listOf(id))

    fun mealsOn(date: LocalDate): List<MealRow> {
        val meals = db.query("SELECT * FROM meals WHERE user_id=$USER AND substr(eaten_at,1,10)=? ORDER BY eaten_at", listOf(date.toString())) {
            Triple(it.long("id"), LocalDateTime.parse(it.str("eaten_at")), it.strOrNull("label"))
        }
        return meals.map { (id, at, label) ->
            MealRow(id, at, label, db.query("SELECT * FROM meal_items WHERE meal_id=? ORDER BY id", listOf(id)) {
                MealItemRow(FoodId(it.str("food_id")), it.double("grams"), it.double("kcal"), it.doubleOrNull("protein_g"),
                    it.doubleOrNull("carbs_g"), it.doubleOrNull("fat_g"), it.doubleOrNull("fiber_g"))
            })
        }
    }

    fun logCardio(kind: String, minutes: Double, rpe: Int?, at: LocalDateTime) =
        db.execute("INSERT INTO cardio_sessions(user_id, started_at, kind, duration_min, rpe) VALUES ($USER,?,?,?,?)", listOf(at.toString(), kind, minutes, rpe))

    fun cardio(limit: Int = 30): List<CardioRow> = db.query("SELECT * FROM cardio_sessions WHERE user_id=$USER ORDER BY started_at DESC LIMIT $limit") {
        CardioRow(it.long("id"), LocalDateTime.parse(it.str("started_at")), it.str("kind"), it.double("duration_min"), it.intOrNull("rpe"))
    }

    fun deleteCardio(id: Long) = db.execute("DELETE FROM cardio_sessions WHERE id=?", listOf(id))

    fun logMobility(region: String, minutes: Double, at: LocalDateTime) =
        db.execute("INSERT INTO mobility_sessions(user_id, done_at, region, duration_min) VALUES ($USER,?,?,?)", listOf(at.toString(), region, minutes))

    fun mobility(limit: Int = 30): List<MobilityRow> = db.query("SELECT * FROM mobility_sessions WHERE user_id=$USER ORDER BY done_at DESC LIMIT $limit") {
        MobilityRow(it.long("id"), LocalDateTime.parse(it.str("done_at")), it.str("region"), it.double("duration_min"))
    }

    fun addPhoto(date: LocalDate, angle: String, uri: String) =
        db.execute("INSERT INTO progress_photos(user_id, taken_on, angle, file_uri) VALUES ($USER,?,?,?)", listOf(date.toString(), angle, uri))

    fun photos(): List<PhotoRow> = db.query("SELECT * FROM progress_photos WHERE user_id=$USER ORDER BY taken_on DESC, id DESC") {
        PhotoRow(it.long("id"), LocalDate.parse(it.str("taken_on")), it.str("angle"), it.str("file_uri"))
    }

    fun deletePhoto(id: Long) = db.execute("DELETE FROM progress_photos WHERE id=?", listOf(id))

    fun saveNutritionTargets(validFrom: LocalDate, kcal: Int, proteinMin: Int, proteinMax: Int, goal: EnergyGoal) {
        db.execute("DELETE FROM nutrition_targets WHERE user_id=$USER AND valid_from=?", listOf(validFrom.toString()))
        db.execute("INSERT INTO nutrition_targets(user_id, valid_from, kcal, protein_min_g, protein_max_g, energy_goal) VALUES ($USER,?,?,?,?,?)",
            listOf(validFrom.toString(), kcal, proteinMin, proteinMax, goal.name))
    }

    fun logEvent(kind: String, payloadJson: String?, at: LocalDateTime) =
        db.execute("INSERT INTO user_events(user_id, at, kind, payload_json) VALUES ($USER,?,?,?)", listOf(at.toString(), kind, payloadJson))

    /**
     * "Exportar meus dados": todas as tabelas do user.db em JSON (portabilidade, LGPD).
     * Genérico de propósito — tabela nova no schema entra na exportação sem código novo.
     */
    fun exportJson(exportedAt: LocalDateTime): String {
        val tables = db.query("SELECT name FROM sqlite_master WHERE type='table' AND name NOT LIKE 'sqlite_%' ORDER BY name") { it.str("name") }
        return buildJsonObject {
            put("app", JsonPrimitive("FitKingIA"))
            put("exported_at", JsonPrimitive(exportedAt.toString()))
            put("kb_content_version", JsonPrimitive(kb.meta["content_version"] ?: "?"))
            put("user_db_version", JsonPrimitive(UserDb.VERSION))
            for (t in tables) {
                val cols = db.query("PRAGMA table_info($t)") { it.str("name") }
                put(t, kotlinx.serialization.json.JsonArray(db.query("SELECT * FROM $t") { r ->
                    buildJsonObject { cols.forEach { c -> put(c, r.strOrNull(c)?.let(::JsonPrimitive) ?: kotlinx.serialization.json.JsonNull) } }
                }))
            }
        }.toString()
    }

    /** "Apagar meus dados": a cascata do schema remove tudo que pertence ao usuário. */
    fun deleteEverything() = db.transaction {
        db.execute("DELETE FROM users WHERE id=$USER")
    }

    companion object {
        const val USER = 1L
        const val PREF_MAX_DAYS = "max_training_days"
        const val PREF_SPLIT = "preferred_split"
        const val PREF_PRIORITIES = "priority_regions"
        const val PREF_PRIORITY_HINT = "priority_hint"
        const val PREF_SWEAT = "sweat_level"
        const val PREF_HOT = "hot_climate"
        const val PREF_BAR_KG = "bar_kg"
        const val PREF_PROFILE_PENDING = "profile_pending"

        private const val WORKOUT_SELECT =
            "SELECT w.*, ps.key AS session_key FROM workouts w LEFT JOIN program_sessions ps ON ps.id = w.program_session_id"
    }
}

/**
 * Criação e migração do user.db (PRAGMA user_version). Banco novo recebe o user.sql inteiro (já na
 * versão atual); banco antigo recebe só os passos que faltam — nunca se apaga dado do usuário.
 */
object UserDb {
    const val VERSION = 4

    fun migrate(db: SqlDatabase, schemaSql: String) {
        db.execute("PRAGMA foreign_keys = ON")
        val v = db.single("PRAGMA user_version") { it.int("user_version") } ?: 0
        if (v >= VERSION) return
        // Tudo numa transação só, inclusive o user_version (é transacional no SQLite): se o app morrer
        // no meio, o banco continua na versão antiga e a migração roda de novo no próximo início.
        db.transaction {
            if (v < 1) db.runScript(schemaSql)
            else {
                // v2: regiões priorizadas gravadas junto do programa. Idempotente por segurança.
                if (v < 2 && "priorities" !in columns(db, "programs"))
                    db.execute("ALTER TABLE programs ADD COLUMN priorities TEXT")
                // v3: treino próprio/recebido, superséries, exercícios personalizados, anotações e modo personal.
                if (v < 3) {
                    val pc = columns(db, "programs")
                    if ("source" !in pc) db.execute("ALTER TABLE programs ADD COLUMN source TEXT NOT NULL DEFAULT 'engine' CHECK (source IN ('engine','custom','imported'))")
                    for (c in listOf("name", "author", "notes")) if (c !in pc) db.execute("ALTER TABLE programs ADD COLUMN $c TEXT")
                    if ("superset" !in columns(db, "program_exercises")) db.execute("ALTER TABLE program_exercises ADD COLUMN superset TEXT")
                    // As tabelas novas vêm do próprio user.sql (uma fonte só para o esquema).
                    for (t in V3_TABLES) db.execute(createStatement(schemaSql, t).replaceFirst("CREATE TABLE ", "CREATE TABLE IF NOT EXISTS "))
                }
                // v4: nome do exercício como veio no plano colado e observações do dia (cardio).
                if (v < 4) {
                    if ("label" !in columns(db, "program_exercises")) db.execute("ALTER TABLE program_exercises ADD COLUMN label TEXT")
                    if ("notes" !in columns(db, "program_sessions")) db.execute("ALTER TABLE program_sessions ADD COLUMN notes TEXT")
                }
            }
            db.execute("PRAGMA user_version = $VERSION")
        }
    }

    private val V3_TABLES = listOf("custom_exercises", "exercise_notes", "coach_students", "coach_plans", "coach_reports")

    private fun columns(db: SqlDatabase, table: String) = db.query("PRAGMA table_info($table)") { it.str("name") }

    /** O "CREATE TABLE <nome> (...);" do esquema, sem os comentários. */
    internal fun createStatement(schemaSql: String, table: String): String {
        val start = schemaSql.indexOf("CREATE TABLE $table (")
        require(start >= 0) { "tabela $table não está no esquema" }
        val end = schemaSql.indexOf(");", start)
        return schemaSql.substring(start, end + 2).lines().joinToString("\n") { it.substringBefore("--").trimEnd() }
    }
}

package com.fitkingia.appcore

import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.ExerciseId
import kotlinx.serialization.json.*
import java.io.ByteArrayOutputStream
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Base64
import java.util.zip.Deflater
import java.util.zip.Inflater

/** Treino feito pelo aluno, no relatório que ele manda de volta ao personal. */
data class ReportWorkout(
    val date: LocalDate, val session: String, val perceived: String?,
    /** (exercício, nome, carga kg, repetições, RIR) — séries de trabalho, sem aquecimento. */
    val sets: List<ReportSet>,
)

data class ReportSet(val exerciseId: String, val name: String, val loadKg: Double, val reps: Int, val rir: Int?)

/** Relatório do aluno: o que foi feito num período, para o personal ver adesão e cargas. */
data class StudentReport(
    val student: String, val plan: String?, val from: LocalDate, val to: LocalDate,
    val planned: Int, val done: Int, val workouts: List<ReportWorkout>, val note: String? = null,
)

sealed interface SharedItem {
    data class Plan(val draft: PlanDraft, val customExercises: List<CustomExerciseDef>) : SharedItem
    data class Report(val report: StudentReport) : SharedItem
}

/**
 * Compartilhar sem servidor: plano e relatório viram um código de texto (JSON → deflate → base64 URL),
 * que vai por WhatsApp, e-mail ou arquivo e volta para o app por "Colar código" ou "Abrir com".
 * O texto em volta explica o que é; só o trecho `FK1P:`/`FK1R:` é lido.
 */
object ShareCodes {
    private const val PLAN = "FK1P:"
    private const val REPORT = "FK1R:"
    private val TOKEN = Regex("FK1([PR]):([A-Za-z0-9_-]+)")

    // --------------------------------------------------------------- plano
    fun planJson(draft: PlanDraft, kb: KnowledgeBase, custom: List<CustomExerciseDef>): JsonObject {
        val usedCustom = draft.days.flatMap { d -> d.items.map { it.exerciseId.value } }.toSet()
        return buildJsonObject {
            put("v", 1)
            put("name", draft.name)
            draft.author?.let { put("author", it) }
            draft.notes?.let { put("notes", it) }
            putJsonArray("days") {
                for (d in draft.days) addJsonObject {
                    put("key", d.key); put("name", d.name); d.day?.let { put("day", it.value) }
                    d.notes?.takeIf { it.isNotBlank() }?.let { put("notes", it) }
                    putJsonArray("items") {
                        for (i in d.items) addJsonObject {
                            put("id", i.exerciseId.value)
                            kb.exerciseOrNull(i.exerciseId)?.let { put("n", it.name) }
                            put("s", i.sets); putJsonArray("r") { add(i.repsMin); add(i.repsMax) }
                            put("rir", i.rir); put("rest", i.restSeconds)
                            i.superset?.let { put("ss", it) }; i.note?.let { put("note", it) }
                            if (i.holdMin != null) putJsonArray("h") { add(i.holdMin); add(i.holdMax ?: i.holdMin) }
                            i.label?.takeIf { it.isNotBlank() }?.let { put("l", it) }
                        }
                    }
                }
            }
            val defs = custom.filter { it.id in usedCustom }
            if (defs.isNotEmpty()) putJsonArray("custom") { defs.forEach { add(customJson(it)) } }
        }
    }

    fun planFrom(o: JsonObject, kb: KnowledgeBase): SharedItem.Plan {
        require((o["v"]?.jsonPrimitive?.intOrNull ?: 0) == 1) { "código de uma versão mais nova do app" }
        val custom = o["custom"]?.jsonArray.orEmpty().map { customFrom(it.jsonObject) }
        val customIds = custom.map { it.id }.toSet()
        val days = o["days"]!!.jsonArray.mapIndexed { idx, el ->
            val d = el.jsonObject
            PlanDay(
                d["key"]?.jsonPrimitive?.contentOrNull ?: "d${idx + 1}", d.str("name"),
                d["day"]?.jsonPrimitive?.intOrNull?.takeIf { it in 1..7 }?.let(DayOfWeek::of),
                d["items"]!!.jsonArray.map { it.jsonObject }.mapNotNull { i ->
                    // Exercício que não existe aqui (outra versão do banco): tenta pelo nome.
                    var id = ExerciseId(i.str("id"))
                    if (kb.exerciseOrNull(id) == null && id.value !in customIds) {
                        val byName = i["n"]?.jsonPrimitive?.contentOrNull?.let { n -> PlanText.match(n, kb)?.exercise?.id }
                        id = byName ?: return@mapNotNull null
                    }
                    val r = i["r"]?.jsonArray
                    val h = i["h"]?.jsonArray
                    PlanItem(
                        id, i.int("s"), r?.get(0)?.jsonPrimitive?.int ?: 8, r?.get(1)?.jsonPrimitive?.int ?: 12,
                        i["rir"]?.jsonPrimitive?.intOrNull ?: 2, i["rest"]?.jsonPrimitive?.intOrNull ?: 90,
                        i["ss"]?.jsonPrimitive?.contentOrNull, i["note"]?.jsonPrimitive?.contentOrNull,
                        h?.get(0)?.jsonPrimitive?.int, h?.get(1)?.jsonPrimitive?.int, i["l"]?.jsonPrimitive?.contentOrNull,
                    )
                }.toMutableList(),
                d["notes"]?.jsonPrimitive?.contentOrNull,
            )
        }.toMutableList()
        val draft = PlanDraft(
            o.str("name"), days, o["author"]?.jsonPrimitive?.contentOrNull, o["notes"]?.jsonPrimitive?.contentOrNull, PlanSource.IMPORTED,
        )
        return SharedItem.Plan(draft, custom)
    }

    private fun customJson(d: CustomExerciseDef) = buildJsonObject {
        put("id", d.id); put("name", d.name); put("pattern", d.pattern); put("mechanic", d.mechanic); put("load", d.loadType)
        putJsonArray("pri") { d.primary.forEach { add(it) } }
        putJsonArray("sec") { d.secondary.forEach { add(it) } }
        putJsonArray("eq") { d.equipment.forEach { add(it) } }
        put("lat", d.laterality); put("timed", d.timed); d.instructions?.let { put("how", it) }
    }

    private fun customFrom(o: JsonObject) = CustomExerciseDef(
        o.str("id"), o.str("name"), o.str("pattern"), o.str("mechanic"), o.str("load"),
        o["pri"]!!.jsonArray.map { it.jsonPrimitive.content }, o["sec"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content },
        o["eq"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }, o["lat"]?.jsonPrimitive?.contentOrNull ?: "BILATERAL",
        o["timed"]?.jsonPrimitive?.booleanOrNull ?: false, o["how"]?.jsonPrimitive?.contentOrNull,
    )

    // --------------------------------------------------------------- relatório
    fun reportJson(r: StudentReport): JsonObject = buildJsonObject {
        put("v", 1); put("student", r.student); r.plan?.let { put("plan", it) }
        put("from", r.from.toString()); put("to", r.to.toString()); put("planned", r.planned); put("done", r.done)
        r.note?.let { put("note", it) }
        putJsonArray("w") {
            for (w in r.workouts) addJsonObject {
                put("d", w.date.toString()); put("s", w.session); w.perceived?.let { put("p", it) }
                putJsonArray("sets") {
                    for (x in w.sets) addJsonArray { add(x.exerciseId); add(x.name); add(x.loadKg); add(x.reps); x.rir?.let { add(it) } ?: add(JsonNull) }
                }
            }
        }
    }

    fun reportFrom(o: JsonObject): StudentReport {
        require((o["v"]?.jsonPrimitive?.intOrNull ?: 0) == 1) { "código de uma versão mais nova do app" }
        return StudentReport(
            o.str("student"), o["plan"]?.jsonPrimitive?.contentOrNull, LocalDate.parse(o.str("from")), LocalDate.parse(o.str("to")),
            o.int("planned"), o.int("done"),
            o["w"]!!.jsonArray.map { it.jsonObject }.map { w ->
                ReportWorkout(
                    LocalDate.parse(w.str("d")), w.str("s"), w["p"]?.jsonPrimitive?.contentOrNull,
                    w["sets"]!!.jsonArray.map { it.jsonArray }.map { a ->
                        ReportSet(a[0].jsonPrimitive.content, a[1].jsonPrimitive.content, a[2].jsonPrimitive.double, a[3].jsonPrimitive.int, a.getOrNull(4)?.jsonPrimitive?.intOrNull)
                    },
                )
            },
            o["note"]?.jsonPrimitive?.contentOrNull,
        )
    }

    // --------------------------------------------------------------- texto
    fun planMessage(draft: PlanDraft, json: JsonObject): String =
        "🏋️ Plano \"${draft.name}\"${draft.author?.let { " de $it" } ?: ""} — ${draft.days.size} treino(s), ${draft.exerciseCount} exercícios.\n" +
            "Para abrir: instale o FitKingIA, toque em Meu treino › Receber treino e cole esta mensagem inteira.\n\n" +
            PLAN + pack(json)

    fun reportMessage(r: StudentReport, json: JsonObject): String =
        "📊 Relatório de treino de ${r.student}: ${r.done} de ${r.planned} treinos (${r.from} a ${r.to}).\n" +
            "Personal: no FitKingIA, Modo personal › Receber relatório e cole esta mensagem inteira.\n\n" +
            REPORT + pack(json)

    /** Lê o primeiro código que aparecer no texto colado (a mensagem inteira serve). */
    fun decode(text: String, kb: KnowledgeBase): SharedItem {
        val m = TOKEN.find(text.replace(Regex("\\s+"), "")) ?: throw IllegalArgumentException("Nenhum código do FitKingIA no texto colado.")
        val json = runCatching { Json.parseToJsonElement(unpack(m.groupValues[2])).jsonObject }
            .getOrElse { throw IllegalArgumentException("O código está incompleto ou foi alterado. Copie a mensagem inteira de novo.") }
        return if (m.groupValues[1] == "P") planFrom(json, kb) else SharedItem.Report(reportFrom(json))
    }

    fun pack(json: JsonObject): String {
        val input = json.toString().toByteArray(Charsets.UTF_8)
        val d = Deflater(Deflater.BEST_COMPRESSION)
        d.setInput(input); d.finish()
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!d.finished()) out.write(buf, 0, d.deflate(buf))
        d.end()
        return Base64.getUrlEncoder().withoutPadding().encodeToString(out.toByteArray())
    }

    fun unpack(code: String): String {
        val bytes = Base64.getUrlDecoder().decode(code)
        val inf = Inflater()
        inf.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        var guard = 0
        while (!inf.finished()) {
            val n = inf.inflate(buf)
            if (n == 0 && (inf.needsInput() || inf.needsDictionary())) throw IllegalArgumentException("código incompleto")
            out.write(buf, 0, n)
            require(out.size() < 2_000_000 && guard++ < 10_000) { "código grande demais" }
        }
        inf.end()
        return out.toString("UTF-8")
    }

    private fun JsonObject.str(k: String) = this[k]?.jsonPrimitive?.contentOrNull ?: throw IllegalArgumentException("campo $k ausente")
    private fun JsonObject.int(k: String) = this[k]?.jsonPrimitive?.intOrNull ?: throw IllegalArgumentException("campo $k ausente")
}

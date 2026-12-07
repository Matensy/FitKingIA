package com.fitkingia.appcore

import com.fitkingia.core.knowledge.Exercise
import com.fitkingia.core.knowledge.KnowledgeBase
import java.text.Normalizer
import java.time.DayOfWeek

/**
 * Lê um treino colado como texto — o jeito como ele costuma chegar do personal ou de uma ficha:
 *
 *     TREINO A - Peito e tríceps
 *     Supino reto 4x10
 *     Crucifixo inclinado 3x12-15 descanso 60s
 *     Tríceps corda + tríceps francês 3x12   (supersérie)
 *     Prancha 3x40s
 *
 * Linhas que parecem cabeçalho viram dias; linhas com "NxM" (ou "N séries de M") viram exercícios,
 * casados por nome/apelido com o banco. O que não casar volta em [Parsed.unresolved] para a pessoa
 * escolher o exercício ou criar um personalizado. Nada é inventado: séries, repetições e descanso
 * vêm do texto; o que faltar fica com o padrão (3 × 8–12, 90 s).
 */
object PlanText {
    data class Unresolved(val dayIndex: Int, val position: Int, val text: String, val item: PlanItem)
    data class Parsed(val draft: PlanDraft, val unresolved: List<Unresolved>, val ignored: List<String>)
    data class Match(val exercise: Exercise, val score: Double)

    private val SETS_REPS = Regex("""(\d{1,2})\s*(?:x|×|\*|series? de|séries? de)\s*(\d{1,3})(?:\s*(?:-|–|a|ate|/)\s*(\d{1,3}))?\s*(s|seg|segundos|")?""")
    private val FAILURE = Regex("""(\d{1,2})\s*(?:x|×)\s*(?:falha|max|máx)""")
    private val REST = Regex("""(?:descanso|desc\.?|intervalo|pausa)\s*:?\s*(\d{1,3})\s*(s|seg|segundos|min|m|'|")?""")
    private val RIR = Regex("""rir\s*:?\s*(\d)""")
    private val BULLET = Regex("""^\s*(?:[-•*·▪➤>]+|\d{1,2}\s*[.)-])\s*""")
    private val DAY_WORDS = mapOf(
        "segunda" to DayOfWeek.MONDAY, "terca" to DayOfWeek.TUESDAY, "quarta" to DayOfWeek.WEDNESDAY, "quinta" to DayOfWeek.THURSDAY,
        "sexta" to DayOfWeek.FRIDAY, "sabado" to DayOfWeek.SATURDAY, "domingo" to DayOfWeek.SUNDAY,
    )
    private val HEADER_WORDS = setOf("treino", "dia", "ficha", "sessao", "semana", "rotina", "a", "b", "c", "d", "e", "f") + DAY_WORDS.keys

    /** Palavras que não ajudam a achar o exercício. */
    private val STOP = setOf("de", "da", "do", "das", "dos", "com", "no", "na", "nos", "nas", "em", "o", "a", "e", "os", "as", "para", "pra", "ao", "um", "uma")

    /** Gírias de academia → termos do banco. */
    private val SYNONYMS = mapOf(
        "puxador" to "puxada", "pulley" to "puxada", "pulldown" to "puxada", "leg45" to "leg press", "legpress" to "leg press",
        "hack" to "hack", "biceps" to "rosca", "triceps" to "triceps", "abdomen" to "abdominal", "abs" to "abdominal",
        "panturrilhas" to "panturrilha", "gemeos" to "panturrilha", "elevacao pelvica" to "elevacao pelvica", "hipthrust" to "hip thrust",
        "sumo" to "sumo", "flexora" to "flexora", "extensora" to "extensora", "crossover" to "crucifixo polia", "peckdeck" to "voador",
        "cross" to "polia", "corda" to "polia", "barra" to "barra", "halter" to "halteres", "halteres" to "halteres",
    )

    /** Minúsculas e sem acento, mantendo pontuação ("4x8-10", "60''"). */
    private fun fold(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun tokens(s: String): List<String> {
        var n = " " + normalize(s) + " "
        for ((k, v) in SYNONYMS) n = n.replace(" $k ", " $v ")
        return n.trim().split(" ").filter { it.isNotEmpty() && it !in STOP }.map { stem(it) }
    }

    /** Plural/acento simples ("halteres"→"halter", "roscas"→"rosca"). */
    private fun stem(w: String) = when {
        w.length > 4 && w.endsWith("es") && !w.endsWith("ores") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") -> w.dropLast(1)
        else -> w
    }

    /** Melhor exercício do banco para um nome livre ("supino reto com halter"), ou null se nada casar bem. */
    fun match(name: String, kb: KnowledgeBase): Match? {
        val q = tokens(name).toSet()
        if (q.isEmpty()) return null
        var best: Match? = null
        for (ex in kb.exercises) {
            for (cand in listOf(ex.name) + ex.aliases) {
                val c = tokens(cand).toSet()
                if (c.isEmpty()) continue
                val common = (q intersect c).size.toDouble()
                if (common == 0.0) continue
                // Cobertura dos dois lados: "supino" sozinho casa com "supino reto com barra", mas perde de "supino reto".
                val score = common / c.size * 0.6 + common / q.size * 0.4 + if (normalize(cand) == normalize(name)) 1.0 else 0.0
                val adjusted = score + ex.staple * 0.01
                if (best == null || adjusted > best.score) best = Match(ex, adjusted)
            }
        }
        return best?.takeIf { it.score >= 0.55 }
    }

    fun parse(text: String, kb: KnowledgeBase, planName: String = "Treino colado"): Parsed {
        val draft = PlanDraft(name = planName)
        val unresolved = mutableListOf<Unresolved>()
        val ignored = mutableListOf<String>()
        var supersetLetter = 'A'

        fun currentDay(): PlanDay {
            if (draft.days.isEmpty()) draft.days += PlanDay(draft.newDayKey(), "Treino A")
            return draft.days.last()
        }

        for (raw in text.lines()) {
            val line = raw.replace(BULLET, "").trim()
            if (line.isEmpty()) continue
            val n = normalize(line)
            val f = fold(line)
            val sr = SETS_REPS.find(f)
            val failure = FAILURE.find(f)
            if (sr == null && failure == null) {
                if (looksLikeHeader(n, line)) {
                    val day = DAY_WORDS.entries.firstOrNull { (w, _) -> Regex("\\b$w\\b").containsMatchIn(n) }?.value
                    val name = line.trimEnd(':').trim().take(60)
                    // Cabeçalho antes do primeiro exercício substitui o "Treino A" automático vazio.
                    val last = draft.days.lastOrNull()
                    if (last != null && last.items.isEmpty()) { last.name = name; if (day != null) last.day = day }
                    else draft.days += PlanDay(draft.newDayKey(), name, day)
                } else {
                    // Linha só com o nome do exercício: entra com o padrão.
                    val m = match(line, kb)
                    if (m != null && line.length <= 60) currentDay().items += PlanItem(m.exercise.id)
                    else ignored += line
                }
                continue
            }
            // Exercício(s): "A + B 3x12" é supersérie.
            val namePart = line.substring(0, line.length.coerceAtMost(cut(line))).trim().trimEnd('-', ':', '–').trim()
            val names = namePart.split(Regex("\\s+\\+\\s+|\\s*\\+\\s*|\\s+e\\s+(?=[A-ZÁÉÍÓÚ])|\\s*/\\s*(?=[A-Za-zÁÉÍÓÚ]{3,})"))
                .map { it.trim() }.filter { it.isNotEmpty() }
            val sets = (sr?.groupValues?.get(1) ?: failure!!.groupValues[1]).toInt().coerceIn(Plans.SETS)
            val timed = sr?.groupValues?.get(4)?.isNotEmpty() == true
            val a = sr?.groupValues?.get(2)?.toIntOrNull()
            val b = sr?.groupValues?.get(3)?.toIntOrNull()
            val rest = REST.find(f)?.let { r ->
                val v = r.groupValues[1].toInt()
                if (r.groupValues[2] in setOf("min", "m", "'")) v * 60 else v
            }
            val rir = RIR.find(f)?.groupValues?.get(1)?.toInt()
            val ss = if (names.size > 1) (supersetLetter++).toString() else null
            for (nm in names.ifEmpty { listOf(namePart) }) {
                val item = PlanItem(
                    exerciseId = com.fitkingia.core.model.ExerciseId("?"), sets = sets,
                    repsMin = if (timed || a == null) 8 else a.coerceIn(Plans.REPS),
                    repsMax = if (timed || a == null) (if (failure != null) 15 else 12) else (b ?: a).coerceIn(Plans.REPS),
                    rir = rir ?: if (failure != null) 0 else 2, restSeconds = (rest ?: 90).coerceIn(Plans.REST), superset = ss,
                    holdMin = if (timed) a else null, holdMax = if (timed) (b ?: a) else null,
                    note = if (failure != null) "até a falha" else null,
                )
                val m = match(nm, kb)
                val day = currentDay()
                if (m != null) {
                    if (m.exercise.timed && item.holdMin == null) { item.holdMin = 20; item.holdMax = 45 }
                    day.items += item.copy(exerciseId = m.exercise.id)
                } else unresolved += Unresolved(draft.days.size - 1, day.items.size, nm, item)
            }
        }
        // Dias que ficaram vazios saem; os índices dos não resolvidos acompanham.
        val keep = draft.days.indices.filter { i -> draft.days[i].items.isNotEmpty() || unresolved.any { it.dayIndex == i } }
        val remap = keep.withIndex().associate { (newIdx, old) -> old to newIdx }
        draft.days = keep.map { draft.days[it] }.toMutableList()
        return Parsed(draft, unresolved.map { it.copy(dayIndex = remap.getValue(it.dayIndex)) }, ignored)
    }

    /** Onde termina o nome: antes do primeiro número de séries/repetições. */
    private fun cut(line: String): Int {
        val m = Regex("""\s\d{1,2}\s*(?:x|X|×|\*|s[ée]ries?)""").find(line) ?: Regex("""\d""").find(line)
        return m?.range?.first ?: line.length
    }

    private fun looksLikeHeader(n: String, raw: String): Boolean {
        val words = n.split(" ").filter { it.isNotEmpty() }
        if (words.isEmpty()) return false
        if (raw.endsWith(":")) return true
        if (words.first() in HEADER_WORDS && words.size <= 8) return true
        // Tudo em maiúsculas e curto ("PEITO E TRÍCEPS").
        return raw.length in 3..40 && raw == raw.uppercase() && raw.any { it.isLetter() }
    }
}

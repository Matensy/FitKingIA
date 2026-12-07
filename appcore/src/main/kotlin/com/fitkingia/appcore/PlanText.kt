package com.fitkingia.appcore

import com.fitkingia.core.knowledge.Exercise
import com.fitkingia.core.knowledge.KnowledgeBase
import com.fitkingia.core.model.ExerciseId
import com.fitkingia.core.program.ptCapitalized
import java.text.Normalizer
import java.time.DayOfWeek
import kotlin.math.roundToInt

/**
 * Lê um treino colado como texto, do jeito que ele chega do personal, de uma nota ou do WhatsApp:
 *
 *     Segunda-feira: Membros Inferiores (Quadríceps e Glúteos)
 *     - Leg Press 45º: 4 séries x 10 a 12 repetições
 *     - Cadeira Extensora: 3 a 4 séries de 8 repetições com carga máxima, depois desce para 60%…
 *     * Cardio 20 minutos esteira
 *
 *     TREINO A - Peito e tríceps
 *     1) Supino reto 4x8-10 descanso 60s
 *     Tríceps corda + tríceps francês 3x12   (supersérie)
 *     Prancha 3x40s
 *
 * O que o texto diz é o que fica: o nome de cada exercício é o do texto (o app só liga o nome a um
 * exercício do banco — pelo nome quando tem certeza, senão pelo tipo de movimento e pelo equipamento
 * citado, como palpite que a pessoa confere e troca no editor), as séries e repetições são as do texto
 * em qualquer forma ("4x10", "4 séries x 10 a 12 repetições", "3 a 4 séries de 8", "3 séries x 45
 * segundos a 1 minuto"), técnicas e recados viram a observação do exercício, e cardio vira observação
 * do dia. Nada é inventado: o que faltar fica com o padrão (3 × 8–12, 90 s).
 */
object PlanText {
    data class Unresolved(val dayIndex: Int, val position: Int, val text: String, val item: PlanItem)

    data class Parsed(
        val draft: PlanDraft,
        /** Nomes sem nenhuma pista do movimento (raro): a pessoa escolhe o exercício. */
        val unresolved: List<Unresolved>,
        val ignored: List<String>,
        /** Itens ligados por palpite (mesmo movimento, nome diferente): (dia, posição) para a tela destacar. */
        val guessed: Set<Pair<Int, Int>> = emptySet(),
    )

    data class Match(val exercise: Exercise, val score: Double)

    // ------------------------------------------------------------------ texto

    private val MARKS = Regex("\\p{M}+")
    private val INVISIBLE = Regex("[\\u00AD\\u200B-\\u200F\\u2028\\u2029\\u202A-\\u202E\\u2060-\\u2064\\uFEFF\\uFE0E\\uFE0F\\u20E3]")
    /** Marcadores no começo da linha: "-", "*", "•", "✅", "1)", "2.", "3 -", emoji… */
    private val LEAD = Regex("""^(?:[^\p{L}\p{N}("'¿¡]+|\d{1,2}\s*[.)]\s*|\d{1,2}\s*[-–—]\s+(?=\p{L}))+""")
    /** Negrito/itálico do WhatsApp em volta das palavras ("*TREINO A*", "_obs_"). */
    private val STYLE = Regex("""(?<=^|\s)[*_~]+(?=\S)|(?<=\S)[*_~]+(?=\s|$|[:.,;)])""")

    private fun clean(raw: String): String =
        raw.replace(INVISIBLE, "").replace(' ', ' ').replace('\t', ' ').replace(LEAD, "").replace(STYLE, "")
            .replace(Regex(" {2,}"), " ").trim()

    /** Minúsculas e sem acento, com o mesmo comprimento do original (os índices valem nos dois). */
    internal fun fold(s: String): String {
        val sb = StringBuilder(s.length)
        for (c in s) {
            val d = Normalizer.normalize(c.toString(), Normalizer.Form.NFD).replace(MARKS, "").lowercase()
            sb.append(if (d.length == 1) d[0] else c.lowercaseChar())
        }
        return sb.toString().replace('×', 'x')
    }

    fun normalize(s: String): String =
        Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(MARKS, "")
            .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()

    // ------------------------------------------------------------------ nomes → banco

    /** Palavras que não ajudam a achar o exercício. */
    private val STOP = setOf("de", "da", "do", "das", "dos", "com", "no", "na", "nos", "nas", "em", "o", "a", "e", "os", "as", "para", "pra", "ao",
        "um", "uma", "ou", "the", "with", "on", "por", "pelo", "pela")

    /** Gírias de academia → termos do banco (frases antes de palavras). */
    private val SYNONYMS = listOf(
        "lat pulldown" to "puxada", "peck deck" to "voador", "pec deck" to "voador", "peckdeck" to "voador", "leg 45" to "leg press 45", "legpress" to "leg press",
        "leg45" to "leg press 45", "pulley" to "puxada", "abdomen" to "abdominal", "abs" to "abdominal", "panturrilhas" to "panturrilha",
        "gemeos" to "panturrilha", "hipthrust" to "hip thrust", "crossover" to "crucifixo polia", "cross over" to "crucifixo polia",
        "corda" to "polia", "cabo" to "polia", "halter" to "halteres", "dumbbell" to "halteres", "aparelho" to "maquina",
    )

    /** Plural simples ("halteres"→"halter", "roscas"→"rosca"). */
    private fun stem(w: String) = when {
        w.length > 4 && w.endsWith("es") && !w.endsWith("ores") -> w.dropLast(2)
        w.length > 3 && w.endsWith("s") -> w.dropLast(1)
        else -> w
    }

    private fun tokens(s: String): List<String> {
        var n = " " + normalize(s) + " "
        for ((k, v) in SYNONYMS) n = n.replace(" $k ", " $v ")
        return n.trim().split(" ").filter { it.isNotEmpty() && it !in STOP }.map(::stem)
    }

    /**
     * Palavras que definem o movimento. Toda palavra destas no nome colado precisa estar no exercício do
     * banco, e o nome do banco não pode ter uma destas que o texto não tem ("Tríceps coice" não é
     * "Coice na polia" nem "Tríceps na polia"; "Crucifixo" não é "Crucifixo inverso").
     */
    private val DISTINCT = listOf(
        "agachamento", "leg", "prensa", "afundo", "passada", "avanco", "bulgaro", "extensora", "flexora", "stiff", "terra", "romeno",
        "elevacao", "pelvica", "ponte", "coice", "kickback", "abdutora", "abducao", "adutora", "aducao", "panturrilha", "supino",
        "crucifixo", "voador", "desenvolvimento", "militar", "remada", "puxada", "pulldown", "pullover", "rosca", "triceps", "frances",
        "testa", "mergulho", "paralela", "flexao", "prancha", "abdominal", "encolhimento", "swing", "hack", "sumo", "goblet", "martelo",
        "scott", "serrote", "cavalinho", "hiperextensao", "nordica", "nordico", "lenhador", "pallof", "fazendeiro", "face", "sissy", "step",
        "subida", "thrust", "fixa", "burpee", "concentrada", "arnold", "lateral", "frontal", "inverso",
        "invertido", "inclinado", "inclinada", "declinado", "declinada", "fechado", "fechada", "sentado", "sentada", "alta", "baixa",
        "curvada", "reverso", "unilateral", "squat", "deadlift", "curl", "row", "fly", "raise", "lunge", "crunch", "plank", "dip",
        "pushdown", "bridge", "shrug",
    ).map(::stem).toSet()

    /** Palavras de equipamento → equipamentos do banco que valem para elas. */
    private val EQUIPMENT_GROUPS: List<Pair<Regex, Set<String>>> = listOf(
        Regex("\\b(maquina|aparelho)\\b") to setOf("leg_press", "hack_squat", "leg_extension", "leg_curl", "calf_machine", "seated_calf_machine",
            "hip_abduction_machine", "hip_adduction_machine", "chest_press_machine", "pec_deck", "shoulder_press_machine", "seated_row_machine",
            "lat_pulldown", "smith_machine", "t_bar_row", "hip_thrust_machine", "glute_machine", "assisted_pull_up_machine"),
        Regex("\\b(polia|cabo|cross|crossover)\\b") to setOf("cable_station", "lat_pulldown"),
        Regex("\\b(halter|halteres|haltere|dumbbell)\\b") to setOf("dumbbells"),
        Regex("\\bbarra\\b") to setOf("barbell", "ez_bar", "smith_machine", "pull_up_bar", "low_bar", "t_bar_row"),
        Regex("\\b(smith|guiada)\\b") to setOf("smith_machine"),
        Regex("\\b(elastico|band|miniband|mini band)\\b") to setOf("resistance_bands", "mini_band"),
        Regex("\\bkettlebell\\b") to setOf("kettlebell"),
    )

    private fun stripParens(s: String) = s.replace(Regex("\\([^)]*\\)?"), " ").replace(Regex("\\s+"), " ").trim()

    /** O nome todo, o nome sem parênteses e o que está dentro deles ("Crucifixo na Máquina (Peck Deck)"). */
    private fun variants(name: String): List<String> {
        val out = linkedSetOf(name.trim(), stripParens(name))
        Regex("\\(([^)]*)\\)").findAll(name).forEach { out += it.groupValues[1].trim() }
        return out.filter { it.isNotBlank() }
    }

    /** Melhor exercício do banco para um nome livre ("supino reto com halter"), ou null se não houver certeza. */
    fun match(name: String, kb: KnowledgeBase): Match? {
        var best: Match? = null
        for (v in variants(name)) {
            val q = tokens(v).toSet()
            if (q.isEmpty()) continue
            val qd = q intersect DISTINCT
            val folded = fold(v)
            val groups = EQUIPMENT_GROUPS.filter { (r, _) -> r.containsMatchIn(folded) }.map { it.second }
            for (ex in kb.exercises) {
                val strings = (listOf(ex.name, stripParens(ex.name)) + ex.aliases).distinct()
                val all = strings.flatMap(::tokens).toSet()
                for (cand in strings) {
                    val c = tokens(cand).toSet()
                    if (c.isEmpty()) continue
                    val exact = c == q
                    if (!exact) {
                        if (qd.isEmpty() || !qd.all { it in all }) continue
                        if ((c intersect DISTINCT).any { it !in q }) continue
                        if (groups.any { g -> ex.equipment.none { it.value in g } }) continue
                    }
                    val common = (q intersect c).size.toDouble()
                    if (common == 0.0) continue
                    // Cobertura dos dois lados: "supino" sozinho casa com "supino reto com barra", mas perde de "supino reto".
                    val score = common / c.size * 0.6 + common / q.size * 0.4 + (if (exact) 1.0 else 0.0) + ex.staple * 0.01
                    if (best == null || score > best.score) best = Match(ex, score)
                }
            }
        }
        return best?.takeIf { it.score >= 0.55 }
    }

    // ------------------------------------------------------------------ séries, repetições, tempo

    private const val TIME_UNIT = """segundos?|seg(?![a-z])|s(?![a-z])|"|''|minutos?|min(?![a-z])|m(?![a-z])|'"""
    private const val UNIT = """(repeticoes|repeticao|reps?(?![a-z])|$TIME_UNIT)"""
    private const val SETS = """(?<![\d.,/])(\d{1,2})(?:\s*(?:a|-|–|ou)\s*(\d{1,2}))?\s*"""
    private val PYRAMID = Regex("""$SETS(?:x|\*|series?|sets?)(?:\s*(?:de|x))?\s*(\d{1,3}(?:\s*[/\-–,]\s*\d{1,3}){2,})""")
    private val COMBINED = Regex("""$SETS(?:x|\*|series?|sets?)(?:\s*(?:x|de|com|of))?\s*(\d{1,3})\s*$UNIT?(?:\s*(?:a|-|–|ate|/|~|ou)\s*(\d{1,3})\s*$UNIT?)?""")
    private val FAILURE = Regex("""$SETS(?:x|\*|series?|sets?)(?:\s*(?:de|x))?\s*(?:ate\s*(?:a\s*)?)?(?:falha|max|maximo|failure|amrap)""")
    private val SETS_ONLY = Regex("""$SETS(?:series|serie|sets?)(?![a-z])""")
    private val REPS_ONLY = Regex("""(?<![\d.,/%])(\d{1,3})(?:\s*(?:a|-|–|ate|/|ou)\s*(\d{1,3}))?\s*(?:repeticoes|repeticao|reps?)(?![a-z])""")
    private val TIME_ONLY = Regex("""(?<![\d.,/%])(\d{1,3})\s*($TIME_UNIT)(?:\s*(?:a|-|–|ate)\s*(\d{1,3})\s*($TIME_UNIT)?)?""")
    private val PYRAMID_TAIL = Regex("""(?<![\d.,/x])(\d{1,2}(?:\s*[/\-–]\s*\d{1,2}){2,})\s*(?:reps?|repeticoes)?\s*$""")
    private val REST = Regex("""\b(?:descanso|desc\.?|intervalo|pausa)(?:\s+(?:de|entre\s+(?:as\s+)?series(?:\s+de)?))?\s*:?\s*(\d{1,3})(?:\s*[:'h]\s*(\d{2}))?\s*(segundos?|seg(?![a-z])|s(?![a-z])|"|minutos?|min(?![a-z])|m(?![a-z])|')?""")
    private val RIR = Regex("""\brir\s*:?\s*(\d)""")
    private val RPE = Regex("""\brpe\s*:?\s*(\d{1,2})(?:[.,](5))?""")
    private val FAILURE_WORD = Regex("""\bfalha|\bfalhar|failure|amrap""")

    private fun isMinutes(u: String?) = u != null && (u.startsWith("min") || u == "m" || u == "'")
    private fun isTime(u: String?) = u != null && !u.startsWith("rep")
    private fun seconds(v: Int, u: String?) = if (isMinutes(u)) v * 60 else v

    /** O que o texto prescreve. [start]/[end] = trecho principal (onde o nome termina); [spans] = tudo que foi lido. */
    private class Presc(
        val sets: Int?, val repsMin: Int?, val repsMax: Int?, val holdMin: Int?, val holdMax: Int?,
        val failure: Boolean, val rest: Int?, val rir: Int?, val start: Int, val end: Int, val spans: List<IntRange>,
    )

    private fun prescription(f: String, timedHint: Boolean): Presc? {
        val spans = mutableListOf<IntRange>()
        var sets: Int? = null; var rMin: Int? = null; var rMax: Int? = null; var hMin: Int? = null; var hMax: Int? = null
        var start = -1; var end = -1
        fun setsOf(m: MatchResult) = maxOf(m.groupValues[1].toInt(), m.groupValues[2].toIntOrNull() ?: 0)

        val main = listOfNotNull(PYRAMID.find(f), COMBINED.find(f), FAILURE.find(f)).minWithOrNull(compareBy({ it.range.first }, { -it.range.last }))
        when {
            main == null -> {}
            main.value.let { PYRAMID.matches(it) } -> {
                val reps = Regex("\\d{1,3}").findAll(main.groupValues[3]).map { it.value.toInt() }.toList()
                sets = setsOf(main); rMin = reps.min(); rMax = reps.max()
            }
            COMBINED.matches(main.value) -> {
                sets = setsOf(main)
                val a = main.groupValues[3].toInt(); val u1 = main.groupValues[4].ifEmpty { null }
                val b = main.groupValues[5].toIntOrNull(); val u2 = main.groupValues[6].ifEmpty { null }
                if (isTime(u1) || isTime(u2)) {
                    hMin = seconds(a, u1 ?: u2); hMax = b?.let { seconds(it, u2 ?: u1) } ?: hMin
                } else {
                    rMin = minOf(a, b ?: a); rMax = maxOf(a, b ?: a)
                }
            }
            else -> sets = setsOf(main) // "3x até a falha"
        }
        if (main != null) { spans += main.range; start = main.range.first; end = main.range.last }
        if (sets == null) {
            // Séries e repetições em lugares diferentes: "4 séries. … faça de 8 a 10 repetições".
            SETS_ONLY.find(f)?.let { m -> sets = setsOf(m); spans += m.range; start = m.range.first; end = m.range.last }
            REPS_ONLY.find(f)?.let { m ->
                val a = m.groupValues[1].toInt(); val b = m.groupValues[2].toIntOrNull() ?: a
                rMin = minOf(a, b); rMax = maxOf(a, b); spans += m.range
                if (start < 0) { start = m.range.first; end = m.range.last }
            }
            if (rMin == null && timedHint) TIME_ONLY.find(f)?.let { m ->
                val u1 = m.groupValues[2]; val u2 = m.groupValues[4].ifEmpty { null }
                hMin = seconds(m.groupValues[1].toInt(), u1); hMax = m.groupValues[3].toIntOrNull()?.let { seconds(it, u2 ?: u1) } ?: hMin
                spans += m.range
                if (start < 0) { start = m.range.first; end = m.range.last }
            }
            if (sets == null && rMin == null && hMin == null) PYRAMID_TAIL.find(f)?.let { m ->
                val reps = Regex("\\d{1,2}").findAll(m.groupValues[1]).map { it.value.toInt() }.toList()
                sets = reps.size; rMin = reps.min(); rMax = reps.max(); spans += m.range; start = m.range.first; end = m.range.last
            }
        }
        if (sets == null && rMin == null && hMin == null) return null
        val rest = REST.find(f)?.let { m ->
            val v = m.groupValues[1].toInt(); val sec = m.groupValues[2].toIntOrNull(); val u = m.groupValues[3].ifEmpty { null }
            val total = when {
                sec != null -> v * 60 + sec
                u == null -> if (v <= 5) v * 60 else v
                else -> seconds(v, u)
            }
            // Pausa curta (10–20 s) no meio da série é técnica (rest-pause), não o descanso entre séries.
            total.takeIf { it >= 30 }?.also { spans += m.range }
        }
        val rir = RIR.find(f)?.let { spans += it.range; it.groupValues[1].toInt() }
            ?: RPE.find(f)?.let { m ->
                spans += m.range
                (10 - (m.groupValues[1].toInt() + if (m.groupValues[2].isNotEmpty()) 0.5 else 0.0)).roundToInt().coerceIn(Plans.RIR)
            }
        return Presc(sets, rMin, rMax, hMin, hMax, FAILURE_WORD.containsMatchIn(f), rest, rir, start, end, spans)
    }

    // ------------------------------------------------------------------ cabeçalhos, cardio, observações

    private val WEEKDAY_START = Regex("""^(segunda|terca|quarta|quinta|sexta|sabado|domingo|seg|ter|qua|qui|sex|sab|dom)(?:\s*-?\s*feira)?(?![a-z])\.?""")
    private val WEEKDAY_ANY = Regex("""\b(segunda|terca|quarta|quinta|sexta|sabado|domingo)\b""")
    private val DAYS = mapOf(
        "seg" to DayOfWeek.MONDAY, "ter" to DayOfWeek.TUESDAY, "qua" to DayOfWeek.WEDNESDAY, "qui" to DayOfWeek.THURSDAY,
        "sex" to DayOfWeek.FRIDAY, "sab" to DayOfWeek.SATURDAY, "dom" to DayOfWeek.SUNDAY,
    )
    private val HEADER_START = Regex("""^(?:treino|dia|ficha|sessao|rotina|workout|semana|parte|bloco|programa|plano)\b|^\d{1,2}\s*[ºo°]?\s*(?:dia|treino)\b|^[a-f](?:\s*[:)\-–.]|\s*$)""")
    private val GROUP_WORDS = setOf(
        "peito", "peitoral", "costas", "dorsal", "dorsais", "ombro", "ombros", "deltoide", "deltoides", "triceps", "biceps", "braco", "bracos",
        "antebraco", "perna", "pernas", "coxa", "coxas", "quadriceps", "posterior", "posteriores", "gluteo", "gluteos", "panturrilha",
        "panturrilhas", "abdomen", "abdominal", "abdominais", "core", "lombar", "inferiores", "inferior", "superiores", "superior", "membros",
        "full", "body", "corpo", "inteiro", "upper", "lower", "push", "pull", "legs", "empurrar", "puxar", "foco", "total", "isolacao",
        "trapezio", "cardio", "mobilidade",
    )
    private val REST_DAY = Regex("""^\(?\s*(descanso|folga|off|livre|recuperacao|repouso)\b""")
    private val CARDIO = Regex("""^(?:cardio|aerobico|aerobio|esteira|bike|bicicleta|ergometrica|escada|eliptico|transport|corrida|correr|caminhada|caminhar|spinning|hiit|natacao|pular corda|remo ergometro|simulador de escada)\b|\bcardio\b|\baerobic""")
    private val NOTE_START = Regex("""^(?:obs\.?|observac\w*|nota|dica|importante|lembrete|aquecimento|alongamento|mobilidade)\b""")
    private val SUPERSET_START = Regex("""^(?:(bi|tri)[\s-]?set|super\s?serie|conjugad[oa]|combinad[oa]|circuito)(?![a-z])\s*[:\-–]?\s*""")

    private data class Header(val name: String, val day: DayOfWeek?, val rest: Boolean)

    private fun header(line: String, f: String): Header? {
        WEEKDAY_START.find(f)?.let { m ->
            val day = DAYS.getValue(m.groupValues[1].take(3))
            var rest = line.substring(m.range.last + 1).trim().trim(':', '-', '–', '—', '.', ',', '|', ' ')
            if (rest.startsWith("(") && rest.endsWith(")") && rest.count { it == '(' } == 1) rest = rest.substring(1, rest.length - 1).trim()
            val name = rest.ifEmpty { line.substring(0, m.range.last + 1).trim().trimEnd('.', ':') }
            return Header(name, day, REST_DAY.containsMatchIn(fold(rest)))
        }
        val words = normalize(line).split(" ").filter { it.isNotEmpty() }
        if (words.isEmpty()) return null
        val isHeader = HEADER_START.containsMatchIn(f) || line.endsWith(":") ||
            (line.length in 2..60 && line == line.uppercase() && line.any { it.isLetter() } && words.size <= 8) ||
            (words.all { it in GROUP_WORDS || it in STOP } && words.any { it in GROUP_WORDS })
        if (!isHeader) return null
        val day = WEEKDAY_ANY.find(f)?.let { DAYS.getValue(it.groupValues[1].take(3)) }
        val name = line.trimEnd(':', ' ').trim().take(80)
        return Header(name, day, REST_DAY.containsMatchIn(fold(name)) && words.size <= 4)
    }

    // ------------------------------------------------------------------ palpite pelo tipo de movimento

    private class Kind(val pattern: String, val primary: List<String>, val secondary: List<String> = emptyList(), val compound: Boolean = false)

    /** Do mais específico para o mais geral ("tríceps coice" é tríceps; "coice lateral" é abdução). */
    private val KINDS: List<Pair<Regex, Kind>> = listOf(
        Regex("panturrilh|gemeo|soleo|\\bcalf") to Kind("calf_raise", listOf("calves")),
        Regex("prancha|plank|hollow") to Kind("anti_extension", listOf("abs"), listOf("obliques")),
        Regex("coice lateral|abducao|abdutora|gluteo medio|abertura de (perna|quadril)|elevacao lateral de perna|clamshell|concha") to
            Kind("hip_abduction", listOf("glutes")),
        Regex("adutora|aducao") to Kind("hip_adduction", listOf("adductors")),
        Regex("triceps|frances|\\btesta\\b|mergulho no banco") to Kind("elbow_extension", listOf("triceps")),
        Regex("rosca|biceps") to Kind("elbow_flexion", listOf("biceps"), listOf("forearms")),
        Regex("coice|kickback|elevacao pelvica|hip thrust|\\bponte\\b|extensao de quadril|pull through") to Kind("hip_extension", listOf("glutes"), listOf("hamstrings")),
        Regex("flexora|leg curl|nordic|flexao de joelho") to Kind("knee_flexion", listOf("hamstrings")),
        Regex("extensora|sissy|leg extension") to Kind("knee_extension", listOf("quads")),
        Regex("bulgaro|afundo|passada|avanco|lunge|\\bstep\\b|subida|recuo") to Kind("lunge", listOf("quads", "glutes"), listOf("adductors"), true),
        Regex("agachamento|squat|leg press|prensa|\\bhack\\b|pendulo|burpee") to Kind("squat", listOf("quads", "glutes"), listOf("adductors"), true),
        Regex("stiff|\\bterra\\b|\\brdl\\b|deadlift|good morning|bom dia|hiperextensao|extensao lombar|swing") to
            Kind("hinge", listOf("hamstrings", "glutes"), listOf("lower_back"), true),
        Regex("crucifixo invers|crucifixo invertido|voador invers|voador invertido|posterior de ombro|deltoide posterior|face pull|reverse fly|rear delt") to
            Kind("horizontal_abduction", listOf("rear_delts"), listOf("mid_back")),
        Regex("supino|chest press|bench|flexao de braco|\\bflexao\\b|paralela|mergulho") to Kind("horizontal_push", listOf("chest"), listOf("triceps", "front_delts"), true),
        Regex("crucifixo|voador|crossover|cross over|\\bfly\\b|peck|pec deck") to Kind("horizontal_adduction", listOf("chest"), listOf("front_delts")),
        Regex("remada alta|upright") to Kind("shoulder_abduction", listOf("side_delts"), listOf("traps")),
        Regex("elevacao lateral|lateral raise") to Kind("shoulder_abduction", listOf("side_delts")),
        Regex("elevacao frontal|front raise") to Kind("vertical_push", listOf("front_delts")),
        Regex("desenvolvimento|militar|arnold|overhead|shoulder press") to Kind("vertical_push", listOf("front_delts"), listOf("side_delts", "triceps"), true),
        Regex("encolhimento|shrug") to Kind("carry", listOf("traps"), listOf("forearms")),
        Regex("remada|serrote|cavalinho|\\brow\\b") to Kind("horizontal_pull", listOf("mid_back", "lats"), listOf("biceps", "rear_delts"), true),
        Regex("puxada|pulldown|pulley|barra fixa|pull ?up|chin ?up|pullover|graviton|gravitron") to Kind("vertical_pull", listOf("lats"), listOf("biceps"), true),
        Regex("abdominal|crunch|\\binfra\\b|\\bsupra\\b|elevacao de pernas|elevacao de joelhos|canivete|tesoura") to Kind("trunk_flexion", listOf("abs")),
        Regex("obliquo|russian|rotacao|lenhador|woodchop|pallof") to Kind("rotation", listOf("obliques"), listOf("abs")),
        Regex("antebraco|punho|wrist") to Kind("elbow_flexion", listOf("forearms")),
        Regex("fazendeiro|farmer|carregamento") to Kind("carry", listOf("forearms", "traps")),
        Regex("gluteo|glute") to Kind("hip_extension", listOf("glutes"), listOf("hamstrings")),
    )

    private fun kindOf(f: String): Kind? = KINDS.firstOrNull { (r, _) -> r.containsMatchIn(f) }?.second

    /**
     * Palpite quando o nome não bate com certeza ("Tríceps Coice na Polia", "Stiff na máquina"): o exercício
     * do banco com o mesmo tipo de movimento, preferindo o equipamento citado e as palavras em comum.
     * Null quando o nome não dá pista nenhuma do movimento.
     */
    fun guess(name: String, kb: KnowledgeBase): Match? {
        val f = fold(name)
        val kind = kindOf(fold(stripParens(name))) ?: kindOf(f) ?: return null
        val q = tokens(stripParens(name)).toSet().ifEmpty { tokens(name).toSet() }
        val groups = EQUIPMENT_GROUPS.filter { (r, _) -> r.containsMatchIn(f) }.map { it.second }
        return kb.exercises.asSequence()
            .filter { it.pattern.value == kind.pattern && !CustomExercises.isCustom(it.id) }
            .map { ex ->
                val all = (listOf(ex.name) + ex.aliases).flatMap(::tokens).toSet()
                val words = (q intersect all).size.toDouble() / q.size.coerceAtLeast(1)
                val equipment = if (groups.isNotEmpty() && groups.all { g -> ex.equipment.any { it.value in g } }) 0.5 else 0.0
                val muscles = if (ex.primaryMuscles.any { it.value in kind.primary }) 0.3 else 0.0
                Match(ex, words + equipment + muscles + ex.staple * 0.02)
            }
            .maxByOrNull { it.score }
    }

    // ------------------------------------------------------------------ leitura

    private fun splitOutsideParens(s: String, sep: Char): List<String> {
        val out = mutableListOf<String>()
        var depth = 0
        val cur = StringBuilder()
        for (c in s) {
            when {
                c == '(' -> { depth++; cur.append(c) }
                c == ')' -> { depth = (depth - 1).coerceAtLeast(0); cur.append(c) }
                c == sep && depth == 0 -> { out += cur.toString(); cur.clear() }
                else -> cur.append(c)
            }
        }
        out += cur.toString()
        return out.map { it.trim() }.filter { it.isNotEmpty() }
    }

    private fun cleanName(s: String) = s.trim().trim(':', '-', '–', '—', ',', '|', '.', ';', ' ', '*', '_').trim().take(80)

    private val FILLER = setOf("repeticoes", "repeticao", "reps", "rep", "series", "serie", "x", "de", "e", "com", "a", "as", "os", "o",
        "normais", "normal", "sets", "set", "cada", "da", "do", "em")

    /** Observação do exercício: o que sobra além de séries/repetições, como veio no texto. */
    private fun noteOf(detail: String, spans: List<IntRange>, offset: Int): String? {
        val remainder = buildString { detail.forEachIndexed { i, c -> append(if (spans.any { (i + offset) in it }) ' ' else c) } }
        fun meaningful(s: String) = normalize(s).split(" ").filter { it.isNotEmpty() && it !in FILLER && !it.all(Char::isDigit) }
        val words = meaningful(remainder)
        if (words.isEmpty()) return null
        // Só parênteses: "(cada perna)", "(Novo)".
        if (meaningful(remainder.replace(Regex("\\([^)]*\\)"), " ")).isEmpty())
            return Regex("\\(([^)]*)\\)").findAll(remainder).map { it.groupValues[1].trim() }.filter { meaningful(it).isNotEmpty() }
                .joinToString("; ").ifEmpty { null }
        if (words.size <= 6) return remainder.replace(Regex("\\s{2,}"), " ").trim(' ', ',', '.', ';', ':', '-', '–', '(', ')').ifEmpty { null }
        // Técnica (drop-set, rest-pause, isometria…): o texto inteiro, como o personal escreveu.
        return detail.trim().trimEnd('.', ' ').ifEmpty { null }
    }

    /** Separa "nome: detalhe", "nome - detalhe" ou "nome 4x10 …". Devolve o nome e onde começa o detalhe (-1 = sem detalhe). */
    private fun splitName(line: String, f: String, presc: Presc?): Pair<String, Int> {
        val colon = line.indices.firstOrNull { i ->
            line[i] == ':' && !(i > 0 && line[i - 1].isDigit() && i + 1 < line.length && line[i + 1].isDigit())
        }
        if (colon != null && colon > 0 && (presc == null || presc.start > colon) && prescription(f.substring(0, colon), false) == null)
            return line.substring(0, colon) to colon + 1
        if (presc != null) {
            Regex("""\s[-–—|]\s""").findAll(line).firstOrNull { it.range.first < presc.start }?.let { d ->
                if (prescription(f.substring(0, d.range.first), false) == null) return line.substring(0, d.range.first) to d.range.last + 1
            }
            if (presc.start > 0) return line.substring(0, presc.start) to presc.start
            // "4x10 Supino reto": a prescrição vem antes do nome.
            return line.substring(presc.end + 1) to 0
        }
        return line to -1
    }

    /** Observações do dia, uma por linha (sem as vazias). */
    fun noteLines(notes: String?): List<String> = notes?.lines()?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    /** A observação fala de cardio ("Cardio 20 minutos esteira", "Bike 30 min")? */
    fun mentionsCardio(note: String): Boolean = CARDIO.containsMatchIn(fold(note.trim()))

    /**
     * Para pré-preencher o registro de cardio a partir da observação: atividade (um dos nomes da tela de
     * cardio) e minutos, quando o texto diz. Esteira conta como caminhada (a pessoa troca se correu).
     */
    fun cardioPrefill(note: String): Pair<String?, Int?> {
        val f = fold(note)
        val kind = when {
            Regex("""\b(bike|bicicleta|ergometrica|spinning)""").containsMatchIn(f) -> "Bicicleta"
            Regex("""\bescada""").containsMatchIn(f) -> "Escada"
            Regex("""\b(eliptico|transport)""").containsMatchIn(f) -> "Elíptico"
            Regex("""\b(corrida|correr)""").containsMatchIn(f) -> "Corrida"
            Regex("""\bnatacao""").containsMatchIn(f) -> "Natação"
            Regex("""\bpular corda""").containsMatchIn(f) -> "Corda"
            Regex("""\b(caminhada|caminhar|esteira)""").containsMatchIn(f) -> "Caminhada"
            else -> null
        }
        val min = Regex("""(\d{1,3})\s*(?:a\s*\d{1,3}\s*)?(?:min|minutos?|')""").find(f)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..300 }
        return kind to min
    }

    fun parse(text: String, kb: KnowledgeBase, planName: String = "Treino colado"): Parsed {
        val draft = PlanDraft(name = planName)
        val unresolved = mutableListOf<Unresolved>()
        val ignored = mutableListOf<String>()
        val guessedItems = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<PlanItem, Boolean>())
        val restDays = mutableSetOf<String>()
        val planNotes = mutableListOf<String>()
        var supersetLetter = 'A'
        var groupLetter: String? = null
        var groupLeft = 0
        var defaultRest: Int? = null
        var lastItem: PlanItem? = null

        fun currentDay(): PlanDay {
            if (draft.days.isEmpty()) draft.days += PlanDay(draft.newDayKey(), "Treino A")
            return draft.days.last()
        }
        fun addNote(day: PlanDay?, note: String) {
            if (day == null) { planNotes += note; return }
            day.notes = listOfNotNull(day.notes, note).joinToString("\n")
        }

        for (raw in text.lines()) {
            var line = clean(raw)
            if (line.isEmpty() || line.all { !it.isLetterOrDigit() }) continue
            var f = fold(line)

            // Bi-set/tri-set: "Bi-set: Rosca direta + martelo 3x12" ou um cabeçalho para as próximas linhas.
            var groupHere = false
            SUPERSET_START.find(f)?.let { m ->
                line = line.substring(m.range.last + 1).trim(); f = fold(line)
                if (line.isEmpty()) {
                    groupLetter = (supersetLetter++).toString(); groupLeft = if (m.groupValues[1] == "tri") 3 else if (m.groupValues[1] == "bi") 2 else 99
                    return@let
                }
                groupHere = true
            }
            if (line.isEmpty()) continue

            val timedHint = Regex("prancha|plank|isometri").containsMatchIn(f)
            val presc = prescription(f, timedHint)

            if (presc == null) {
                header(line, f)?.let { h ->
                    draft.days += PlanDay(draft.newDayKey(), h.name, h.day)
                    // "Sábado: Cardio 40 minutos": dia só de cardio (fica como observação, não como treino vazio).
                    if (h.day != null && CARDIO.containsMatchIn(fold(h.name))) draft.days.last().let { it.notes = h.name; it.name = h.day.ptCapitalized() }
                    if (h.rest) restDays += draft.days.last().key
                    supersetLetter = 'A'; groupLetter = null; groupLeft = 0; lastItem = null
                    continue
                }
            }
            if (CARDIO.containsMatchIn(f) && (presc == null || !Regex("""\d\s*(x|series)""").containsMatchIn(f))) {
                addNote(draft.days.lastOrNull(), line); continue
            }
            if (NOTE_START.containsMatchIn(f)) { addNote(draft.days.lastOrNull(), line); continue }
            if (presc == null) {
                // Só o descanso ("Descanso entre séries: 60s"): vale para os próximos exercícios.
                REST.find(f)?.takeIf { it.range.first == 0 }?.let { m ->
                    prescriptionRest(m)?.let { defaultRest = it; continue }
                }
                // Continuação da linha anterior (texto quebrado em duas linhas).
                if (lastItem != null && (line.first().isLowerCase() || line.startsWith("("))) {
                    lastItem!!.note = listOfNotNull(lastItem!!.note, line).joinToString(" ")
                    continue
                }
            }

            // Exercício(s).
            val (rawName, detailStart) = splitName(line, f, presc)
            val name = cleanName(rawName)
            val nameTokens = tokens(name).toSet()
            if (name.isEmpty() || (presc == null && (nameTokens.size > 8 || (nameTokens intersect DISTINCT).isEmpty() && kindOf(fold(name)) == null))) {
                ignored += line; continue
            }
            val detail = if (detailStart >= 0) line.substring(detailStart) else ""
            val detailF = if (detailStart >= 0) f.substring(detailStart) else ""
            val p = if (detailStart >= 0) prescription(detailF, timedHint) ?: presc?.takeIf { detailStart == 0 } else null
            var note = when {
                detailStart < 0 -> null
                p == null -> detail.trim().trim(':', ' ').ifEmpty { null }
                else -> noteOf(detail, p.spans, 0)
            }
            if (note == null && p?.failure == true) note = "até a falha"
            val parts = splitOutsideParens(name, '+').map(::cleanName).filter { it.isNotEmpty() }
            val ss = when {
                parts.size > 1 || groupHere -> (supersetLetter++).toString()
                groupLeft > 0 -> groupLetter.also { if (--groupLeft == 0) groupLetter = null }
                else -> null
            }
            val sets = (p?.sets ?: 3).coerceIn(Plans.SETS)
            for (part in parts) {
                val day = currentDay()
                val timedText = p?.holdMin != null
                val item = PlanItem(
                    exerciseId = ExerciseId("?"), sets = sets,
                    repsMin = (p?.repsMin ?: 8).coerceIn(Plans.REPS), repsMax = (p?.repsMax ?: if (p?.failure == true) 15 else 12).coerceIn(Plans.REPS),
                    rir = p?.rir ?: if (p?.failure == true) 0 else 2, restSeconds = (p?.rest ?: defaultRest ?: 90).coerceIn(Plans.REST),
                    superset = ss, note = note, holdMin = p?.holdMin?.coerceIn(5, 3600), holdMax = p?.holdMax?.coerceIn(5, 3600),
                )
                if (item.repsMax < item.repsMin) item.repsMax = item.repsMin
                val sure = match(part, kb)
                val m = sure ?: guess(part, kb)
                if (m == null) {
                    unresolved += Unresolved(draft.days.size - 1, day.items.size, part, item)
                    continue
                }
                val ex = m.exercise
                if (ex.timed && item.holdMin == null) {
                    // "Prancha 3x30": o número é o tempo.
                    if (p?.repsMin != null && p.repsMin >= 10) { item.holdMin = p.repsMin; item.holdMax = p.repsMax } else { item.holdMin = 20; item.holdMax = 45 }
                }
                if (!ex.timed && item.holdMin != null) {
                    // Tempo num exercício que o app conta por repetições ("Agachamento isométrico 3x30s"): o tempo fica na observação.
                    val t = if (item.holdMax != null && item.holdMax != item.holdMin) "${item.holdMin}–${item.holdMax} s" else "${item.holdMin} s"
                    item.note = listOfNotNull("$t por série", item.note).joinToString(" · ")
                    item.holdMin = null; item.holdMax = null
                }
                if (part != ex.name) item.label = part
                day.items += item.copy(exerciseId = ex.id)
                lastItem = day.items.last()
                if (sure == null) guessedItems += day.items.last()
            }
        }

        // Dias vazios saem (resumo da semana no começo, descanso). O nome do resumo completa o do dia
        // ("Sexta-feira (Membros Superiores)" + "Sexta-feira: Membros Superiores (Costas, Bíceps…)").
        val days = draft.days
        for (d in days) if (d.items.isNotEmpty() && d.day != null) {
            days.firstOrNull { e ->
                e.items.isEmpty() && e.day == d.day && e.key !in restDays && e.name.length > d.name.length &&
                    fold(e.name).startsWith(fold(d.name))
            }?.let { d.name = it.name }
        }
        for (d in days) if (d.items.isEmpty() && d.notes != null && unresolved.none { it.dayIndex == days.indexOf(d) }) {
            planNotes += d.notes!!.lines().map { "${d.name}: $it" }
        }
        val keep = days.indices.filter { i -> days[i].items.isNotEmpty() || unresolved.any { it.dayIndex == i } }
        val remap = keep.withIndex().associate { (newIdx, old) -> old to newIdx }
        draft.days = keep.map { days[it] }.toMutableList()
        draft.days.forEachIndexed { i, d -> d.key = "d${i + 1}" }
        if (planNotes.isNotEmpty()) draft.notes = planNotes.joinToString("\n")
        val guessed = draft.days.flatMapIndexed { di, d -> d.items.indices.filter { d.items[it] in guessedItems }.map { di to it } }.toSet()
        return Parsed(draft, unresolved.map { it.copy(dayIndex = remap.getValue(it.dayIndex)) }, ignored, guessed)
    }

    private fun prescriptionRest(m: MatchResult): Int? {
        val v = m.groupValues[1].toInt(); val sec = m.groupValues[2].toIntOrNull(); val u = m.groupValues[3].ifEmpty { null }
        val total = when {
            sec != null -> v * 60 + sec
            u == null -> if (v <= 5) v * 60 else v
            else -> seconds(v, u)
        }
        return total.takeIf { it in Plans.REST }
    }
}

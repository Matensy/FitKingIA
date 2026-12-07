package com.fitkingia.app.screens

import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.ImageView
import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.Tab
import com.fitkingia.app.ui.*
import com.fitkingia.core.explain.Explanation
import com.fitkingia.core.knowledge.Exercise
import com.fitkingia.core.model.ClaimId
import com.fitkingia.core.model.Fmt
import com.fitkingia.core.progression.OneRepMax
import com.fitkingia.core.progression.PerformanceTrend
import com.fitkingia.core.progression.TrendDirection
import java.io.File

/** Progresso: números da semana no topo e três abas (treinos, força, corpo) para não empilhar tudo numa tela só. */
class ProgressScreen : Screen() {
    override val title = "Progresso"
    override val tab = Tab.PROGRESS
    private var view = 0
    override val page get() = view

    override fun build(root: LinearLayout) {
        val c = fit.consistency()
        root.statTiles(
            Triple("${c.weekDone}/${c.weekPlanned}", "treinos na semana", C.accent),
            Triple("${c.streak}", if (c.streak == 1) "dia seguido" else "dias seguidos", C.warning),
            Triple(c.last4WeeksPct?.let { "$it%" } ?: "—", "nas últimas 4 semanas", C.success),
        )
        root.segmented(listOf(0 to "Treinos", 1 to "Força", 2 to "Corpo"), view, bottom = 14) { view = it; main.refreshTop(this) }
        when (view) {
            0 -> trainingTab(root)
            1 -> strengthTab(root)
            else -> bodySection(root)
        }
    }

    private fun trainingTab(root: LinearLayout) {
        root.card {
            add(TrainingCalendar(context, fit.calendar()), bottom = 6)
            muted("Últimas 17 semanas · cor mais forte = mais séries no dia.", 12f)
        }
        root.buttonRow(
            Triple("📊 Relatório do mês", Btn.SECONDARY) { push(MonthReportScreen(java.time.YearMonth.from(fit.clock.now()))) },
            Triple("🗂 Exercícios", Btn.SECONDARY) { push(AllExercisesScreen()) },
        )

        val volume = fit.volumeWeek()
        if (volume.isNotEmpty()) {
            root.section("Séries da semana por músculo")
            root.card {
                volume.forEach { v ->
                    row(bottom = 2) {
                        val t = text(v.muscle.name, 14f, bottom = 0)
                        t.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                        text("${Fmt.num(v.doneSets)} / ${Fmt.num(v.plannedSets)}", 13f, C.muted, bottom = 0)
                    }
                    bar(if (v.plannedSets > 0) v.doneSets / v.plannedSets else 0.0, if (v.message != null && v.doneSets < v.expectedSoFar) C.warning else C.success, height = 6)
                }
                muted("Séries feitas / planejadas (indiretas contam 0,5).", 12f)
            }
            val notes = volume.mapNotNull { it.message }
            if (notes.isNotEmpty()) root.collapsible("Avisos do volume", "${notes.size} ${if (notes.size == 1) "aviso" else "avisos"}") { notes.forEach { explanation(it, 13f) } }
        }

        val prs = fit.records()
        root.section("Recordes pessoais")
        if (prs.isEmpty()) root.card { muted("Seus recordes aparecem aqui depois do segundo treino de cada exercício.") }
        else root.listCard {
            // Registros de versões antigas foram gravados com "NOVO PR".
            prs.take(10).forEachIndexed { i, r ->
                if (i > 0) hairline(52)
                listRow(r.description.removePrefix("🏆 NOVO RECORDE — ").removePrefix("🏆 NOVO PR — "), Dates.short(r.date),
                    leading = { addView(context.circle("🏆", tint(C.warning, 50), C.text, 38, 16f)) }, padV = 8)
            }
        }
    }

    private fun strengthTab(root: LinearLayout) {
        val trends = fit.trends().filter { it.second.e1rmBySession.isNotEmpty() }
        if (trends.isEmpty()) {
            root.card { muted("A força aparece aqui depois dos primeiros treinos registrados: o app estima sua carga máxima (1RM) a partir das séries.") }
            return
        }
        root.muted("1RM estimado de cada exercício. Toque para ver o histórico.", 13f)
        root.listCard {
            trends.forEachIndexed { i, (ex, t) ->
                if (i > 0) hairline(62)
                val (icon, color) = when (t.direction) {
                    TrendDirection.IMPROVING -> "↗" to C.success
                    TrendDirection.DECLINING -> "↘" to C.danger
                    TrendDirection.STABLE -> "→" to C.muted
                    else -> "·" to C.muted
                }
                exerciseRow(this, ex, detail = t.direction.label, thumbDp = 46, trailing = {
                    trailingText("~${Fmt.kg(t.e1rmBySession.last().second)}", C.text, 14f, bold = true)
                    trailingText("  $icon", color, 18f, bold = true)
                }) { push(ExerciseHistoryScreen(ex, t)) }
            }
        }
        root.card { explanation(fit.deloadAdvice().explanation, 13f) }
    }

    private fun bodySection(root: LinearLayout) {
        val b = fit.body()
        val tiles = listOfNotNull(
            b.latest?.weightKg?.let { Triple("${Fmt.num(it)} kg", "peso", C.text) },
            b.waists.lastOrNull()?.let { Triple("${Fmt.num(it.second)} cm", "cintura", C.text) },
            b.bmi?.let { Triple(Fmt.fixed(it.value, 1), "IMC · ${it.label}", C.text) },
        )
        if (tiles.isNotEmpty()) root.statTiles(*tiles.toTypedArray())
        root.button("＋  Registrar peso / cintura") { push(BodyLogScreen()) }
        if (b.weights.size >= 2) {
            root.card {
                label("Peso (pontos) e média móvel (linha azul)")
                add(LineChart(context, b.weights.map { Dates.short(it.date) }, b.weights.map { it.kg }, b.trend.movingAverage.map { it.second }), bottom = 8)
                b.trend.messages.forEach { explanation(it, 13f) }
            }
        } else if (tiles.isEmpty()) root.card { muted("Registre o peso de vez em quando para ver a tendência aqui. A cintura ajuda a ver o que a balança não mostra.") }
        if (b.bmi != null || b.waistToHeight != null) root.collapsible("O que esses números dizem") {
            b.waistToHeight?.let { kv("Cintura/altura", "${Fmt.fixed(it.value, 2)} · ${it.label}") }
            b.bmi?.let { explanation(it.explanation, 12f) }
            b.waistToHeight?.let { explanation(it.explanation, 12f) }
        }
        root.menuGroup { menuItem("📸", "Fotos de progresso", "Ficam só neste aparelho") { push(PhotosScreen()) } }
    }
}

class ExerciseHistoryScreen(private val ex: Exercise, private val t: PerformanceTrend) : Screen() {
    override val title get() = ex.name

    override fun build(root: LinearLayout) {
        root.text("${t.direction.label}${if (t.direction != TrendDirection.INSUFFICIENT_DATA) " (${Fmt.signed(t.pctPerSession, 1)}% por sessão)" else ""}", 16f, bold = true)
        if (t.e1rmBySession.size >= 2) root.add(LineChart(root.context, t.e1rmBySession.map { Dates.short(it.first) }, t.e1rmBySession.map { it.second }), bottom = 10)
        root.muted("1RM estimado pela equação de Epley a partir das suas séries (repetições + RIR). É uma aproximação.")
        fit.exerciseNote(ex.id)?.let { n -> root.card(stroke = C.fact) { text("📝 $n", 14f, bottom = 2) } }
        root.card {
            fit.exerciseLogs(ex.id).asReversed().take(30).forEach { l ->
                kv(Dates.short(l.date) + "/" + (l.date.year % 100), l.sets.joinToString(" · ") { if (ex.timed) "${it.reps} s" else "${Fmt.num(it.loadKg, 2)}×${it.reps}" })
            }
        }
        root.explanation(Explanation.fact(fit.kb.claim(ClaimId("e1rm_equations")).statement, listOf(ClaimId("e1rm_equations"))), 13f)
    }
}

/** Registro de peso e cintura por toques (começa no último valor). */
class BodyLogScreen : Screen() {
    override val title = "Peso e cintura"
    private var weight: Double? = null
    private var waist: Double? = null
    private var withWaist = false

    override fun build(root: LinearLayout) {
        val b = fit.body()
        val w = weight ?: b.weights.lastOrNull()?.kg ?: fit.profile()?.weightKg ?: 70.0
        weight = w
        root.label("Peso de hoje")
        root.stepper(Fmt.num(w), "kg", big = true, steps = listOf(
            "−1" to { weight = (w - 1).coerceAtLeast(30.0); refresh() }, "−0,1" to { weight = ((w - 0.1) * 10).let { Math.round(it) / 10.0 }; refresh() },
            "+0,1" to { weight = ((w + 0.1) * 10).let { Math.round(it) / 10.0 }; refresh() }, "+1" to { weight = w + 1; refresh() },
        ))
        root.chips(listOf(false to "Só o peso", true to "Também a cintura"), { it == withWaist }) { withWaist = it; refresh() }
        if (withWaist) {
            val c = waist ?: b.waists.lastOrNull()?.second ?: 85.0
            waist = c
            root.stepper(Fmt.num(c), "cm", big = true, steps = listOf(
                "−1" to { waist = c - 1; refresh() }, "−0,5" to { waist = c - 0.5; refresh() },
                "+0,5" to { waist = c + 0.5; refresh() }, "+1" to { waist = c + 1; refresh() },
            ))
        }
        root.button("Salvar") {
            fit.logBody(weight, if (withWaist) waist else null)
            main.toast("Registrado")
            pop()
        }
        root.muted("Dica: pese-se em condições parecidas (ao acordar, após ir ao banheiro). Oscilações de um dia para o outro são normais.")
        root.explanation(Explanation.fact(fit.kb.claim(ClaimId("glycogen_water")).statement, listOf(ClaimId("glycogen_water"))), 13f)
    }
}

/** Fotos de progresso: ficam no armazenamento privado do app, nunca saem do aparelho. */
class PhotosScreen : Screen() {
    override val title = "Fotos de progresso"
    private var angle = "front"

    override fun build(root: LinearLayout) {
        root.muted("Para comparar de verdade: mesma luz, mesma distância, mesma pose e roupa parecida. As fotos ficam só neste aparelho.", 14f)
        root.chips(listOf("front" to "Frente", "side" to "Lado", "back" to "Costas"), { it == angle }) { angle = it; refresh() }
        root.button("Adicionar foto da galeria") {
            main.pickImage { uri -> save(uri) }
        }
        val photos = fit.photos()
        if (photos.isEmpty()) root.muted("Nenhuma foto ainda.")
        val names = mapOf("front" to "Frente", "side" to "Lado", "back" to "Costas")
        for ((date, list) in photos.groupBy { it.date }) {
            root.label(Dates.long(date))
            root.row(bottom = 12) {
                list.forEach { p ->
                    val col = column(bottom = 0) {
                        val img = ImageView(context)
                        img.scaleType = ImageView.ScaleType.CENTER_CROP
                        decode(p.uri)?.let { img.setImageBitmap(it) }
                        addView(img, LinearLayout.LayoutParams(dp(100), dp(130)))
                        text("${names[p.angle] ?: p.angle}  ✕", 12f, C.muted, bottom = 0).setOnClickListener {
                            main.confirm("Apagar foto?", "A foto será removida do aparelho.", "Apagar", danger = true) {
                                File(p.uri).delete(); fit.deletePhoto(p.id); refresh()
                            }
                        }
                    }
                    col.layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(8) }
                }
            }
        }
    }

    private fun save(uri: Uri) {
        try {
            val dir = File(main.filesDir, "photos").also { it.mkdirs() }
            val f = File(dir, "${System.currentTimeMillis()}_$angle.jpg")
            main.contentResolver.openInputStream(uri)?.use { input -> f.outputStream().use { input.copyTo(it) } }
            fit.addPhoto(angle, f.absolutePath)
            refresh()
        } catch (e: Exception) {
            main.toast("Não foi possível salvar a foto")
        }
    }

    private fun decode(path: String) = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        var sample = 1
        while (o.outWidth / sample > 400 || o.outHeight / sample > 520) sample *= 2
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Exception) { null }
}

/** Helper: 1RM estimado de uma série. */
fun e1rmLine(load: Double, reps: Int, rir: Int?): OneRepMax.Estimate = OneRepMax.estimate(load, reps, rir)

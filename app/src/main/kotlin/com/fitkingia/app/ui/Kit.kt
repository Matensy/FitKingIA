package com.fitkingia.app.ui

import android.animation.LayoutTransition
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

// Peças do visual 0.5: cartão principal em degradê, listas limpas (miniatura + nome + detalhe), menu em grupo,
// pílulas roláveis, seção que abre e fecha sem redesenhar a tela e controle segmentado.

private val MEDIUM: Typeface get() = Typeface.create("sans-serif-medium", Typeface.BOLD)

/** Cartão de destaque (treino de hoje): degradê laranja, texto branco. */
fun ViewGroup.heroCard(
    colors: IntArray = intArrayOf(C.accent, C.accent2), bottom: Int = 14, onClick: (() -> Unit)? = null, block: LinearLayout.() -> Unit,
): LinearLayout {
    val c = if (onClick != null) PressableLayout(context) else LinearLayout(context)
    c.orientation = LinearLayout.VERTICAL
    val r = dp(24).toFloat()
    val bg = GradientDrawable(GradientDrawable.Orientation.TL_BR, colors).apply { setCornerRadius(r) }
    c.background = if (onClick != null) ripple(bg, r) else bg
    c.setPadding(dp(20), dp(20), dp(20), dp(18))
    if (onClick != null) { c.isClickable = true; c.setOnClickListener { Motion.noteTap(it); onClick() } }
    c.block()
    return add(c, bottom)
}

/** Botão claro para usar dentro do [heroCard]. */
fun ViewGroup.heroButton(label: String, bottom: Int = 0, onClick: () -> Unit): TextView {
    val b = PressableTextView(context)
    b.text = label
    b.gravity = Gravity.CENTER
    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    b.typeface = MEDIUM
    b.setTextColor(0xFF1B1B1F.toInt())
    b.setPadding(dp(16), dp(14), dp(16), dp(14))
    val r = dp(26).toFloat()
    b.background = ripple(rounded(Color.WHITE, r), r)
    b.isClickable = true
    b.contentDescription = label
    b.setOnClickListener { Motion.noteTap(it); onClick() }
    return add(b, bottom)
}

/** Texto branco (com transparência) para o [heroCard]. */
fun ViewGroup.onHero(s: CharSequence, size: Float = 14f, alpha: Int = 0xFF, bold: Boolean = false, bottom: Int = 4): TextView =
    text(s, size, (alpha shl 24) or 0xFFFFFF, bold = bold, bottom = bottom)

/** Título de seção com ação opcional à direita ("Exercícios ........ Ver tudo"). */
fun ViewGroup.section(title: String, action: String? = null, top: Int = 10, onAction: (() -> Unit)? = null): LinearLayout = row(bottom = 8) {
    (layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(top)
    val t = text(title, 18f, bold = true, bottom = 0)
    t.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
    if (action != null && onAction != null) {
        val a = text(action, 14f, C.accent, bold = true, bottom = 0)
        a.setPadding(dp(8), dp(6), 0, dp(6))
        a.isClickable = true
        a.contentDescription = action
        a.setOnClickListener { Motion.noteTap(it); onAction() }
    }
}

/** Círculo com letra ou emoji (dia "A", ícone do menu). */
fun Context.circle(label: String, bg: Int, fg: Int = C.text, sizeDp: Int = 40, textSp: Float = 16f, radiusDp: Int? = null): TextView {
    val t = TextView(this)
    t.text = label
    t.gravity = Gravity.CENTER
    t.setTextColor(fg)
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, textSp)
    t.typeface = MEDIUM
    t.background = rounded(bg, dp(radiusDp ?: sizeDp / 2).toFloat())
    t.layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    t.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
    return t
}

/** Cor translúcida de [color] (fundo de ícone, pílula ativa). */
fun tint(color: Int, alpha: Int = 40): Int = Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))

/**
 * Linha de lista: [leading] (miniatura, círculo), título, detalhe e [trailing] (valor, ›, ícones). A linha inteira é
 * o alvo do toque quando há [onClick].
 */
fun ViewGroup.listRow(
    title: CharSequence,
    detail: CharSequence? = null,
    leading: (LinearLayout.() -> Unit)? = null,
    trailing: (LinearLayout.() -> Unit)? = null,
    titleColor: Int = C.text,
    detailColor: Int = C.muted,
    bottom: Int = 0,
    padV: Int = 10,
    onClick: (() -> Unit)? = null,
): LinearLayout {
    val r = if (onClick != null) PressableLayout(context) else LinearLayout(context)
    r.orientation = LinearLayout.HORIZONTAL
    r.setGravity(Gravity.CENTER_VERTICAL)
    r.setPadding(0, dp(padV), 0, dp(padV))
    leading?.let { lead ->
        val box = LinearLayout(context)
        box.setGravity(Gravity.CENTER)
        box.lead()
        r.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(14) })
    }
    val col = LinearLayout(context)
    col.orientation = LinearLayout.VERTICAL
    col.text(title, 15f, titleColor, bold = true, bottom = if (detail != null) 2 else 0, maxLines = 3)
    if (detail != null) col.text(detail, 13f, detailColor, bottom = 0, maxLines = 3)
    r.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    trailing?.let { tr ->
        val box = LinearLayout(context)
        box.orientation = LinearLayout.HORIZONTAL
        box.setGravity(Gravity.CENTER_VERTICAL)
        box.tr()
        r.addView(box, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(10) })
    }
    if (onClick != null) {
        val rad = dp(14).toFloat()
        r.background = ripple(rounded(Color.TRANSPARENT, rad), rad)
        r.isClickable = true
        r.contentDescription = listOfNotNull(title, detail).joinToString(", ")
        r.setOnClickListener { Motion.noteTap(it); onClick() }
    }
    return add(r, bottom)
}

/** Linha fina entre itens de uma lista dentro de um cartão (recuada depois da miniatura). */
fun ViewGroup.hairline(indentDp: Int = 0) =
    add(View(context).apply { setBackgroundColor(C.stroke) }, bottom = 0).also {
        it.layoutParams.height = 1
        (it.layoutParams as? ViewGroup.MarginLayoutParams)?.leftMargin = dp(indentDp)
    }

/** Valor curto à direita de uma linha ("3 × 8", "›"). */
fun LinearLayout.trailingText(s: String, color: Int = C.muted, size: Float = 14f, bold: Boolean = false): TextView {
    val t = TextView(context)
    t.text = s
    t.setTextColor(color)
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, size)
    if (bold) t.typeface = MEDIUM
    addView(t)
    return t
}

/** Pequeno botão redondo de ícone (⇄ trocar, ⓘ, ✕). */
fun LinearLayout.iconButton(icon: String, description: String, sizeDp: Int = 38, color: Int = C.text, bg: Int = C.surface2, onClick: () -> Unit): TextView {
    val b = PressableTextView(context)
    b.text = icon
    b.gravity = Gravity.CENTER
    b.setTextColor(color)
    b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
    val r = dp(sizeDp / 2).toFloat()
    b.background = ripple(rounded(bg, r), r)
    b.isClickable = true
    b.contentDescription = description
    b.setOnClickListener { Motion.noteTap(it); onClick() }
    addView(b, LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply { marginStart = dp(6) })
    return b
}

/** Grupo de itens de menu num só cartão, separados por linhas finas. */
fun ViewGroup.menuGroup(title: String? = null, block: LinearLayout.() -> Unit): LinearLayout {
    if (title != null) text(title.uppercase(), 12f, C.muted, bold = true, bottom = 6).also { (it.layoutParams as? LinearLayout.LayoutParams)?.topMargin = dp(8) }
    val c = LinearLayout(context)
    c.orientation = LinearLayout.VERTICAL
    c.background = rounded(C.surface, dp(20).toFloat())
    c.setPadding(dp(14), dp(4), dp(14), dp(4))
    c.block()
    // Sem linha depois do último item.
    for (i in c.childCount - 1 downTo 0) {
        val v = c.getChildAt(i)
        if (v.tag == HAIRLINE) c.removeViewAt(i) else break
    }
    return add(c, 14)
}

private const val HAIRLINE = "hairline"

/** Item do [menuGroup]: ícone em quadrado colorido, nome, descrição curta e ›. */
fun LinearLayout.menuItem(icon: String, title: String, detail: String? = null, color: Int = C.accent, onClick: () -> Unit) {
    listRow(title, detail, leading = { addView(context.circle(icon, tint(color, 46), sizeDp = 38, textSp = 17f, radiusDp = 12)) },
        trailing = { trailingText("›", C.muted, 22f) }, padV = 10, onClick = onClick)
    add(View(context).apply { setBackgroundColor(C.stroke); tag = HAIRLINE }, bottom = 0).also {
        it.layoutParams.height = 1
        (it.layoutParams as LinearLayout.LayoutParams).leftMargin = dp(52)
    }
}

/** Pílula de ação ("⚡ Pouco tempo"); ativa fica laranja. */
class Pill(val label: String, val active: Boolean = false, val onClick: () -> Unit)

/** Pílulas lado a lado que rolam na horizontal (ajustes do dia, grupos musculares). */
fun ViewGroup.pillRow(pills: List<Pill>, bottom: Int = 12, small: Boolean = false): HorizontalScrollView {
    val hs = HorizontalScrollView(context)
    hs.isHorizontalScrollBarEnabled = false
    hs.overScrollMode = View.OVER_SCROLL_NEVER
    val row = LinearLayout(context)
    row.orientation = LinearLayout.HORIZONTAL
    pills.forEachIndexed { i, p ->
        val t = pill(context, p.label, p.active, small, p.onClick)
        row.addView(t, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { if (i > 0) leftMargin = dp(8) })
    }
    hs.addView(row)
    add(hs, bottom)
    // Mostra a pílula ativa (ex.: o grupo escolhido no fim da lista).
    val active = pills.indexOfFirst { it.active }
    if (active > 2) hs.post { row.getChildAt(active)?.let { hs.scrollTo((it.left - dp(16)).coerceAtLeast(0), 0) } }
    return hs
}

fun pill(ctx: Context, label: String, active: Boolean, small: Boolean = false, onClick: () -> Unit): TextView {
    val t = PressableTextView(ctx)
    t.isSelected = active
    t.text = label
    t.setTextSize(TypedValue.COMPLEX_UNIT_SP, if (small) 13f else 14f)
    t.typeface = MEDIUM
    t.setTextColor(if (active) C.onAccent else C.text)
    val h = ctx.dp(if (small) 12 else 14)
    val v = ctx.dp(if (small) 7 else 10)
    t.setPadding(h, v, h, v)
    val r = ctx.dp(22).toFloat()
    t.background = ripple(rounded(if (active) C.accent else C.surface2, r), r)
    t.isClickable = true
    t.contentDescription = label + if (active) " (ativo)" else ""
    t.setOnClickListener { Motion.noteTap(it); onClick() }
    return t
}

/** Controle segmentado (duas ou três opções lado a lado num trilho). */
fun <T> ViewGroup.segmented(options: List<Pair<T, String>>, selected: T, bottom: Int = 12, onTap: (T) -> Unit): LinearLayout {
    val track = LinearLayout(context)
    track.orientation = LinearLayout.HORIZONTAL
    track.setPadding(dp(4), dp(4), dp(4), dp(4))
    track.background = rounded(C.surface2, dp(22).toFloat())
    options.forEach { (v, label) ->
        val on = v == selected
        val t = PressableTextView(context)
        t.isSelected = on
        t.text = label
        t.gravity = Gravity.CENTER
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        t.typeface = MEDIUM
        t.setTextColor(if (on) C.onAccent else C.muted)
        t.setPadding(dp(8), dp(9), dp(8), dp(9))
        val r = dp(18).toFloat()
        t.background = ripple(rounded(if (on) C.accent else Color.TRANSPARENT, r), r)
        t.isClickable = true
        t.contentDescription = label + if (on) " (selecionado)" else ""
        t.setOnClickListener { Motion.noteTap(it); if (!on) onTap(v) }
        track.addView(t, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
    }
    return add(track, bottom)
}

/**
 * Seção que abre e fecha no lugar (sem redesenhar a tela, com animação de altura): "Ajustes de hoje",
 * "Passo a passo", "Análise do plano". O conteúdo é montado só na primeira abertura.
 */
fun ViewGroup.collapsible(
    title: String, detail: String? = null, open: Boolean = false, bottom: Int = 10, card: Boolean = true,
    block: LinearLayout.() -> Unit,
): LinearLayout {
    val outer = LinearLayout(context)
    outer.orientation = LinearLayout.VERTICAL
    if (card) {
        outer.background = rounded(C.surface, dp(20).toFloat())
        outer.setPadding(dp(16), dp(4), dp(16), dp(4))
    }
    if (Motion.on(context)) outer.layoutTransition = LayoutTransition().apply { enableTransitionType(LayoutTransition.CHANGING) }
    val body = LinearLayout(context)
    body.orientation = LinearLayout.VERTICAL
    body.setPadding(0, 0, 0, dp(8))
    var built = false
    lateinit var arrow: TextView
    val head = outer.listRow(title, detail, trailing = { arrow = trailingText(if (open) "⌃" else "⌄", C.muted, 18f) }, padV = 12) {}
    fun set(o: Boolean) {
        if (o && !built) { body.block(); built = true }
        body.visibility = if (o) View.VISIBLE else View.GONE
        arrow.text = if (o) "⌃" else "⌄"
        head.contentDescription = "$title, ${if (o) "aberto" else "fechado"}"
    }
    outer.addView(body)
    set(open)
    head.setOnClickListener { Motion.noteTap(it); set(body.visibility != View.VISIBLE) }
    return add(outer, bottom)
}

/** Quadradinhos de número (Progresso): valor grande e rótulo pequeno. */
fun ViewGroup.statTiles(vararg tiles: Triple<String, String, Int>, bottom: Int = 12): LinearLayout = row(bottom, Gravity.TOP) {
    tiles.forEachIndexed { i, (value, label, color) ->
        val c = LinearLayout(context)
        c.orientation = LinearLayout.VERTICAL
        c.background = rounded(C.surface, dp(18).toFloat())
        c.setPadding(dp(12), dp(14), dp(12), dp(12))
        c.text(value, 22f, color, bold = true, bottom = 2, maxLines = 1)
        c.text(label, 12f, C.muted, bottom = 0, maxLines = 2)
        c.contentDescription = "$label: $value"
        addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply { if (i > 0) leftMargin = dp(8) })
    }
}

/** Fundo arredondado para miniaturas (figura do exercício ou foto). */
fun thumbBackground(ctx: Context, radiusDp: Int = 14) = rounded(C.surface2, ctx.dp(radiusDp).toFloat())

/** Moldura que arredonda o conteúdo (foto) no API 21+. */
fun FrameLayout.roundClip(radiusDp: Int) {
    outlineProvider = object : android.view.ViewOutlineProvider() {
        override fun getOutline(view: View, outline: android.graphics.Outline) {
            outline.setRoundRect(0, 0, view.width, view.height, view.dp(radiusDp).toFloat())
        }
    }
    clipToOutline = true
}

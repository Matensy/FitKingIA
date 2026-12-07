package com.fitkingia.app.ui

import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/**
 * Lista que se reordena segurando e arrastando: toque longo no item (ou toque na alça ≡) levanta o item, ele segue
 * o dedo, os vizinhos abrem espaço e, ao soltar, [onMove] recebe (de, para). Perto da borda a tela rola sozinha.
 * Leitor de tela: cada item tem as ações "Mover para cima" e "Mover para baixo".
 *
 * Os filhos são só os itens (cada um com o próprio fundo e margem). Quem chama atualiza o modelo em [onMove]
 * e redesenha a tela.
 */
class DragList(context: Context, private val onMove: (from: Int, to: Int) -> Unit) : LinearLayout(context) {
    private var drag: View? = null
    private var from = -1
    private var to = -1
    private var startRawY = 0f
    private var startScroll = 0
    private var scroll: ScrollView? = null
    private var downRawY = 0f
    private val shift = HashMap<View, Float>()

    /** Está arrastando agora (testes). */
    val dragging: Boolean get() = drag != null

    init {
        orientation = VERTICAL
    }

    /**
     * Adiciona [item] (com margem inferior [bottom]). [handle], se houver, começa o arraste no primeiro toque; o item
     * inteiro começa com toque longo. [name] entra na descrição das ações de acessibilidade.
     */
    fun addItem(item: View, handle: View?, name: String, bottom: Int = 8) {
        addView(item, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = dp(bottom) })
        handle?.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> { begin(item, ev.rawY); true }
                MotionEvent.ACTION_MOVE -> { if (drag === item) moveTo(ev.rawY); true }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { if (drag === item) end(ev.actionMasked == MotionEvent.ACTION_CANCEL); true }
                else -> true
            }
        }
        item.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) downRawY = ev.rawY
            if (drag !== item) return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_MOVE -> moveTo(ev.rawY)
                MotionEvent.ACTION_UP -> end(false)
                MotionEvent.ACTION_CANCEL -> end(true)
            }
            true
        }
        item.isLongClickable = true
        item.setOnLongClickListener { begin(item, downRawY); true }
        item.setAccessibilityDelegate(object : AccessibilityDelegate() {
            override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
                super.onInitializeAccessibilityNodeInfo(host, info)
                val i = indexOfChild(host)
                if (i > 0) info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACTION_UP, "Mover $name para cima"))
                if (i in 0 until childCount - 1) info.addAction(AccessibilityNodeInfo.AccessibilityAction(ACTION_DOWN, "Mover $name para baixo"))
            }

            override fun performAccessibilityAction(host: View, action: Int, args: Bundle?): Boolean {
                val i = indexOfChild(host)
                return when (action) {
                    ACTION_UP -> { if (i > 0) post { onMove(i, i - 1) }; i > 0 }
                    ACTION_DOWN -> { if (i in 0 until childCount - 1) post { onMove(i, i + 1) }; i in 0 until childCount - 1 }
                    else -> super.performAccessibilityAction(host, action, args)
                }
            }
        })
    }

    private fun begin(item: View, rawY: Float) {
        if (drag != null) return
        drag = item
        from = indexOfChild(item)
        to = from
        startRawY = rawY
        scroll = findScroll()
        startScroll = scroll?.scrollY ?: 0
        shift.clear()
        item.isPressed = false
        item.parent?.requestDisallowInterceptTouchEvent(true)
        item.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        // Z maior: desenhado por cima dos vizinhos (o ViewGroup ordena o desenho por Z); a ordem real só muda no onMove.
        item.translationZ = dp(10).toFloat()
        if (Motion.on(context)) item.animate().scaleX(1.03f).scaleY(1.03f).alpha(0.96f).setDuration(140).start()
        else { item.scaleX = 1.03f; item.scaleY = 1.03f }
    }

    private fun findScroll(): ScrollView? {
        var p = parent
        while (p != null) {
            if (p is ScrollView) return p
            p = p.parent
        }
        return null
    }

    private fun moveTo(rawY: Float) {
        val d = drag ?: return
        scroll?.let { sv ->
            val loc = IntArray(2)
            sv.getLocationOnScreen(loc)
            val edge = dp(72)
            when {
                rawY < loc[1] + edge -> sv.scrollBy(0, -dp(14))
                rawY > loc[1] + sv.height - edge -> sv.scrollBy(0, dp(14))
            }
        }
        val dy = rawY - startRawY + ((scroll?.scrollY ?: 0) - startScroll)
        d.translationY = dy
        val center = d.top + dy + d.height / 2f
        val slot = d.height + (d.layoutParams as LayoutParams).let { it.topMargin + it.bottomMargin }
        var target = from
        for (i in 0 until childCount) {
            if (i == from) continue
            val c = getChildAt(i)
            val mid = c.top + c.height / 2f
            if (i < from && center < mid) target = minOf(target, i)
            if (i > from && center > mid) target = maxOf(target, i)
        }
        to = target
        for (i in 0 until childCount) {
            if (i == from) continue
            val c = getChildAt(i)
            val want = when {
                i in to until from -> slot.toFloat()
                i in (from + 1)..to -> -slot.toFloat()
                else -> 0f
            }
            if (shift[c] != want) {
                shift[c] = want
                if (Motion.on(context)) c.animate().translationY(want).setDuration(160).setInterpolator(Motion.easeOut).start()
                else c.translationY = want
            }
        }
    }

    private fun end(cancel: Boolean) {
        val d = drag ?: return
        val f = from
        val t = if (cancel) from else to
        // Para onde o item vai: a soma das alturas de quem abriu espaço.
        var final = 0f
        for (i in 0 until childCount) {
            if (i == f) continue
            val c = getChildAt(i)
            val h = c.height + (c.layoutParams as LayoutParams).let { it.topMargin + it.bottomMargin }
            if (i in t until f) final -= h
            if (i in (f + 1)..t) final += h
        }
        fun finish() {
            for (i in 0 until childCount) getChildAt(i).let { it.animate().cancel(); it.translationY = 0f }
            d.translationZ = 0f
            d.scaleX = 1f; d.scaleY = 1f; d.alpha = 1f
            drag = null
            shift.clear()
            // Depois do evento de toque: quem chama redesenha a tela (e remove esta lista).
            if (f != t) post { onMove(f, t) }
        }
        if (Motion.on(context) && !cancel) {
            d.animate().translationY(final).scaleX(1f).scaleY(1f).alpha(1f).setDuration(160).setInterpolator(Motion.easeOut)
                .withEndAction { finish() }.start()
        } else finish()
    }

    /** Move de [from] para [to] como se fosse arrastado (testes e acessibilidade). */
    fun move(from: Int, to: Int) {
        if (from == to || from !in 0 until childCount || to !in 0 until childCount) return
        post { onMove(from, to) }
    }

    companion object {
        private const val ACTION_UP = 0x7f0b0001
        private const val ACTION_DOWN = 0x7f0b0002

        /** Alça ≡ do item (alvo de 44 dp). */
        fun handle(ctx: Context, name: String): TextView = TextView(ctx).apply {
            text = "≡"
            gravity = Gravity.CENTER
            setTextColor(C.muted)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            contentDescription = "Arrastar $name"
            layoutParams = LayoutParams(ctx.dp(40), ctx.dp(44))
        }
    }
}

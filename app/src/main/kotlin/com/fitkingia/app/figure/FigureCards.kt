package com.fitkingia.app.figure

import android.widget.LinearLayout
import com.fitkingia.app.ui.Btn
import com.fitkingia.app.ui.add
import com.fitkingia.app.ui.button
import com.fitkingia.app.ui.card
import com.fitkingia.app.ui.label
import com.fitkingia.app.ui.muted
import com.fitkingia.core.knowledge.Exercise

// Peças prontas para as telas: cada tela só chama uma linha (as telas são editadas por várias frentes).

/** Card "Como fazer" com a ilustração animada do exercício (tela do exercício). */
fun LinearLayout.exerciseFigureCard(ex: Exercise): ExerciseFigureView {
    lateinit var view: ExerciseFigureView
    card {
        label("Como fazer")
        view = add(ExerciseFigureView(context, FigureMapping.motionFor(ex), description = ex.name), bottom = 6)
        // Com "remover animações" ligado a figura fica parada (início e fim): o texto não promete animação.
        muted(if (view.animated) "Ilustração animada — veja também as instruções abaixo"
            else "Início e fim do movimento — veja também as instruções abaixo", 12f)
    }
    return view
}

/**
 * Botão "Ver o movimento" / "Esconder o movimento" e, quando [shown], a ilustração logo abaixo
 * (tela do treino). O estado fica na tela; [onToggle] inverte e redesenha.
 */
fun LinearLayout.exerciseFigureToggle(ex: Exercise, shown: Boolean, onToggle: () -> Unit) {
    button(if (shown) "Esconder o movimento" else "👁 Ver o movimento", Btn.GHOST, onClick = onToggle)
    if (shown) card(bottom = 10) {
        val view = add(ExerciseFigureView(context, FigureMapping.motionFor(ex), heightDp = 200, description = ex.name), bottom = 2)
        muted(if (view.animated) "Toque na figura para pausar" else "Início à esquerda, fim à direita", 12f)
    }
}

/**
 * Miniatura parada do exercício (fim do movimento) para listas como o catálogo por grupo muscular: uma
 * figura animada por linha pesaria; a animação fica na tela do exercício.
 */
fun android.view.ViewGroup.exerciseThumb(ex: Exercise, sizeDp: Int = 92): ExerciseFigureView {
    val v = ExerciseFigureView(context, FigureMapping.motionFor(ex), heightDp = sizeDp, description = ex.name, interactive = false)
    v.fixedFrame = 1f
    val px = (sizeDp * context.resources.displayMetrics.density).toInt()
    addView(v, android.widget.LinearLayout.LayoutParams(px, px))
    return v
}

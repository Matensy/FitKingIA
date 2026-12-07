package com.fitkingia.app.figure

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import com.fitkingia.app.ui.Btn
import com.fitkingia.app.ui.add
import com.fitkingia.app.ui.button
import com.fitkingia.app.ui.card
import com.fitkingia.app.ui.dp
import com.fitkingia.app.ui.label
import com.fitkingia.app.ui.muted
import com.fitkingia.app.ui.roundClip
import com.fitkingia.app.ui.thumbBackground
import com.fitkingia.core.knowledge.Exercise

// Peças prontas para as telas: cada tela só chama uma linha (as telas são editadas por várias frentes).

/**
 * Card "Como fazer" com a ilustração animada do exercício (tela do exercício). Com [photo] (foto da própria
 * pessoa), a foto vem antes da ilustração.
 */
fun LinearLayout.exerciseFigureCard(ex: Exercise, photo: String? = null): ExerciseFigureView {
    photo?.let { p -> photoCard(p, ex.name) }
    lateinit var view: ExerciseFigureView
    card {
        label("Como fazer")
        view = add(ExerciseFigureView(context, FigureMapping.motionFor(ex), description = ex.name), bottom = 6)
        // Com "remover animações" ligado a figura fica parada (início e fim): o texto não promete animação.
        muted(if (view.animated) "Ilustração animada — toque para pausar" else "Início e fim do movimento", 12f)
    }
    return view
}

/** Foto própria em destaque (ocupa a largura, cantos arredondados). */
fun LinearLayout.photoCard(path: String, name: String, heightDp: Int = 220) {
    val bmp = ExercisePhotos.load(path, 900) ?: return
    val frame = FrameLayout(context)
    frame.background = thumbBackground(context, 20)
    frame.roundClip(20)
    val img = ImageView(context)
    img.scaleType = ImageView.ScaleType.CENTER_CROP
    img.setImageBitmap(bmp)
    img.contentDescription = "Sua foto: $name"
    frame.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    add(frame, bottom = 12).layoutParams.height = dp(heightDp)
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
 * Miniatura do exercício para listas: a foto da pessoa, se houver, senão a figura parada (fim do movimento) num
 * quadrado arredondado. Uma figura animada por linha pesaria; a animação fica na tela do exercício.
 */
fun ViewGroup.exerciseThumb(ex: Exercise, sizeDp: Int = 92, photo: String? = null): android.view.View {
    val px = (sizeDp * context.resources.displayMetrics.density).toInt()
    val frame = FrameLayout(context)
    frame.background = thumbBackground(context, if (sizeDp >= 72) 18 else 14)
    frame.roundClip(if (sizeDp >= 72) 18 else 14)
    val bmp = photo?.let { ExercisePhotos.load(it, px) }
    if (bmp != null) {
        val img = ImageView(context)
        img.scaleType = ImageView.ScaleType.CENTER_CROP
        img.setImageBitmap(bmp)
        img.contentDescription = "Sua foto: ${ex.name}"
        frame.addView(img, FrameLayout.LayoutParams(px, px))
    } else {
        val v = ExerciseFigureView(context, FigureMapping.motionFor(ex), heightDp = sizeDp, description = ex.name, interactive = false)
        v.fixedFrame = 1f
        frame.addView(v, FrameLayout.LayoutParams(px, px))
    }
    addView(frame, LinearLayout.LayoutParams(px, px))
    return frame
}

/** Fotos próprias dos exercícios: leitura reduzida (miniatura ou destaque) com cache em memória. */
object ExercisePhotos {
    private val cache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    fun load(path: String, maxPx: Int): Bitmap? {
        val key = "$path@$maxPx"
        cache.get(key)?.let { return it }
        return try {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            if (o.outWidth <= 0 || o.outHeight <= 0) return null
            var sample = 1
            while (o.outWidth / (sample * 2) >= maxPx && o.outHeight / (sample * 2) >= maxPx) sample *= 2
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.also { cache.put(key, it) }
        } catch (e: Exception) {
            null
        }
    }

    fun forget(path: String) {
        cache.snapshot().keys.filter { it.startsWith("$path@") }.forEach { cache.remove(it) }
    }
}

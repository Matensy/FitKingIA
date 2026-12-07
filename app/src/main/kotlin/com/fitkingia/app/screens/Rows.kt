package com.fitkingia.app.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.view.ViewGroup
import android.widget.LinearLayout
import com.fitkingia.app.Screen
import com.fitkingia.app.figure.ExercisePhotos
import com.fitkingia.app.figure.exerciseThumb
import com.fitkingia.app.ui.*
import com.fitkingia.core.knowledge.Exercise
import java.io.File

// Linhas de exercício do visual 0.5 (miniatura + nome + séries) e a foto própria de cada exercício.

/** Miniatura do exercício com a foto da pessoa, se ela pôs uma. */
fun Screen.thumb(parent: ViewGroup, ex: Exercise, sizeDp: Int = 56) = parent.exerciseThumb(ex, sizeDp, fit.exercisePhoto(ex.id))

/**
 * Linha de exercício: miniatura, nome (o da ficha, se houver), detalhe ("3 × 8–12") e o que vier à direita.
 * Usada no Hoje, no dia, no treino, no editor e no catálogo.
 */
fun Screen.exerciseRow(
    parent: ViewGroup, ex: Exercise, title: String = ex.name, detail: String? = null, thumbDp: Int = 56,
    titleColor: Int = C.text, detailColor: Int = C.muted, trailing: (LinearLayout.() -> Unit)? = null, onClick: (() -> Unit)? = null,
): LinearLayout = parent.listRow(title, detail, leading = { thumb(this, ex, thumbDp) }, trailing = trailing,
    titleColor = titleColor, detailColor = detailColor, padV = 8, onClick = onClick)

/** Cartão com uma lista de linhas separadas por linhas finas (o "corpo" das listas de exercícios). */
fun ViewGroup.listCard(bottom: Int = 12, block: LinearLayout.() -> Unit): LinearLayout {
    val c = LinearLayout(context)
    c.orientation = LinearLayout.VERTICAL
    c.background = rounded(C.surface, dp(20).toFloat())
    c.setPadding(dp(12), dp(4), dp(12), dp(4))
    c.block()
    return add(c, bottom)
}

/** "3 × 8–12" (ou "3 × 30–45 s"). */
fun setsText(sets: Int, target: String) = "$sets × $target"

/**
 * Foto própria: escolher da galeria (a máquina da sua academia, a sua execução), trocar ou remover. A foto
 * fica no armazenamento privado do app, reduzida, e aparece nas listas e no treino no lugar da ilustração.
 */
fun Screen.photoButtons(root: LinearLayout, ex: Exercise) {
    val current = fit.exercisePhoto(ex.id)
    if (current == null) {
        root.button("📷  Usar uma foto minha", Btn.SECONDARY) { main.pickImage { uri -> savePhoto(ex, uri) } }
        return
    }
    root.buttonRow(
        Triple("📷 Trocar foto", Btn.SECONDARY) { main.pickImage { uri -> savePhoto(ex, uri) } },
        Triple("Remover foto", Btn.GHOST) {
            main.confirm("Remover a foto?", "Volta a aparecer a ilustração do app.", "Remover") {
                ExercisePhotos.forget(current)
                File(current).delete()
                fit.setExercisePhoto(ex.id, null)
                refresh()
            }
        },
    )
}

private fun Screen.savePhoto(ex: Exercise, uri: Uri) {
    try {
        val dir = File(main.filesDir, "exercise_photos").also { it.mkdirs() }
        val f = File(dir, "${ex.id.value}_${System.currentTimeMillis()}.jpg")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        main.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 1080 && bounds.outHeight / (sample * 2) >= 1080) sample *= 2
        val bmp = main.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
            ?: run { main.toast("Não foi possível abrir a foto"); return }
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        fit.exercisePhoto(ex.id)?.let { old -> ExercisePhotos.forget(old); File(old).delete() }
        fit.setExercisePhoto(ex.id, f.absolutePath)
        main.toast("Foto salva")
        refresh()
    } catch (e: Exception) {
        main.toast("Não foi possível salvar a foto")
    }
}

/**
 * Motivos da troca em etiquetas curtas para a lista ("mesmo movimento · mesmos músculos"); o motivo completo
 * continua no motor e no "Por que isso?". Equipamento fica de fora (a lista já é do que dá para fazer).
 */
fun swapTags(reasons: List<String>): String = reasons.mapNotNull { r ->
    when {
        r.startsWith("mesmo padrão de movimento") -> "mesmo movimento"
        r.startsWith("padrão de movimento relacionado") -> "movimento parecido"
        r.startsWith("músculos principais em comum") -> "mesmos músculos"
        r.startsWith("substituição curada") -> "troca clássica"
        r == "exige menos estabilidade" -> "mais estável"
        r == "você já executou este exercício" -> "você já fez"
        r == "está entre seus favoritos" -> "favorito"
        r == "não exige equipamento" -> "sem equipamento"
        r.startsWith("usa equipamento disponível") -> null
        else -> r
    }
}.distinct().take(3).joinToString(" · ")

package com.guillermomontenegro.cleftone.render

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.res.ResourcesCompat
import com.guillermomontenegro.cleftone.R
import com.guillermomontenegro.cleftone.core.engrave.Prim
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayout
import com.guillermomontenegro.cleftone.core.engrave.TextAlign
import com.guillermomontenegro.cleftone.core.model.ElementRef

data class ScoreStyle(
    val ink: Int = 0xFF1B1B1F.toInt(),
    val muted: Int = 0xFF6E6E73.toInt(),
    val accent: Int = 0xFF1565C0.toInt(),
    val selectionFill: Int = 0x2E1565C0
)

/**
 * Dibuja un [ScoreLayout] sobre un Canvas nativo. Se usa tanto en pantalla (Compose)
 * como en la exportación a PNG y PDF.
 *
 * Coordenadas: el layout está en espacios de pentagrama; [staffSpacePx] los convierte a píxeles.
 */
object ScoreRenderer {

    @Volatile
    private var musicTypeface: Typeface? = null

    /** Carga la tipografía musical Bravura (SIL OFL) desde recursos. */
    fun loadTypeface(context: Context): Typeface {
        musicTypeface?.let { return it }
        val tf = runCatching { ResourcesCompat.getFont(context, R.font.bravura) }.getOrNull() ?: Typeface.DEFAULT
        musicTypeface = tf
        return tf
    }

    fun setTypeface(typeface: Typeface) {
        musicTypeface = typeface
    }

    fun draw(
        canvas: Canvas,
        layout: ScoreLayout,
        staffSpacePx: Float,
        style: ScoreStyle = ScoreStyle(),
        selected: ElementRef? = null
    ) {
        val s = staffSpacePx
        // En SMuFL 1 em = 4 espacios de pentagrama: el tamaño de texto del glifo es 4·ss.
        val em = s * 4f
        val glyphPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = musicTypeface ?: Typeface.DEFAULT
            textSize = em
            color = style.ink
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.FILL
            color = style.ink
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.style = Paint.Style.STROKE
            color = style.ink
            strokeCap = Paint.Cap.BUTT
        }
        val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.ink }

        if (selected != null) {
            val hit = layout.hitFor(selected)
            if (hit != null) {
                val rect = RectF(hit.x * s, hit.y * s, (hit.x + hit.w) * s, (hit.y + hit.h) * s)
                val r = 0.8f * s
                val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = style.selectionFill
                    this.style = Paint.Style.FILL
                }
                canvas.drawRoundRect(rect, r, r, fillPaint)
                val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = style.accent
                    this.style = Paint.Style.STROKE
                    strokeWidth = 0.14f * s
                }
                canvas.drawRoundRect(rect, r, r, borderPaint)
            }
        }

        for (p in layout.prims) {
            when (p) {
                is Prim.StaffLines -> {
                    val t = 0.13f * s
                    for (i in 0..4) {
                        val y = (p.yTop + i) * s
                        canvas.drawRect(p.x * s, y - t / 2f, (p.x + p.width) * s, y + t / 2f, fill)
                    }
                }
                is Prim.Rect -> canvas.drawRect(p.x * s, p.y * s, (p.x + p.w) * s, (p.y + p.h) * s, fill)
                is Prim.Stroke -> {
                    stroke.strokeWidth = maxOf(1f, p.width * s)
                    canvas.drawLine(p.x1 * s, p.y1 * s, p.x2 * s, p.y2 * s, stroke)
                }
                is Prim.Curve -> {
                    stroke.strokeWidth = maxOf(1f, p.width * s)
                    val path = android.graphics.Path()
                    path.moveTo(p.x1 * s, p.y1 * s)
                    path.cubicTo(p.cx1 * s, p.cy1 * s, p.cx2 * s, p.cy2 * s, p.x2 * s, p.y2 * s)
                    canvas.drawPath(path, stroke)
                }
                is Prim.Glyph -> {
                    glyphPaint.textSize = em
                    glyphPaint.color = style.ink
                    canvas.drawText(p.glyph.codepoint.toString(), p.x * s, p.y * s, glyphPaint)
                }
                is Prim.Text -> {
                    textPaint.textSize = p.size * s
                    textPaint.typeface = if (p.bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
                    textPaint.color = if (p.muted) style.muted else style.ink
                    textPaint.textAlign = when (p.align) {
                        TextAlign.LEFT -> Paint.Align.LEFT
                        TextAlign.CENTER -> Paint.Align.CENTER
                        TextAlign.RIGHT -> Paint.Align.RIGHT
                    }
                    canvas.drawText(p.text, p.x * s, p.y * s, textPaint)
                }
            }
        }
    }
}

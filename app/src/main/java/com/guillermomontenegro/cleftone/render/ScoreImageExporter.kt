package com.guillermomontenegro.cleftone.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayout
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayoutEngine
import com.guillermomontenegro.cleftone.core.model.ReadingNote
import com.guillermomontenegro.cleftone.core.model.Score
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

/** Exportación de la partitura grabada a PNG (imagen) y PDF (A4 paginado). */
object ScoreImageExporter {

    private const val PNG_PAGE_WIDTH_SS = 60f
    private const val ANNOTATION_INK = 0xFFB3261E.toInt()

    fun exportPng(
        score: Score,
        context: Context,
        widthPx: Int = 1800,
        annotations: List<ReadingNote> = emptyList()
    ): ByteArray {
        ScoreRenderer.loadTypeface(context)
        val params = ScoreLayoutEngine.Params(
            pageWidth = PNG_PAGE_WIDTH_SS,
            showHeader = true,
            topPadding = 2.2f,
            leftMargin = 2.2f,
            rightMargin = 2.2f,
            staffGap = 7.5f,
            systemGap = 7f
        )
        val layout = ScoreLayoutEngine.layout(score, params)
        var ss = widthPx / PNG_PAGE_WIDTH_SS
        val maxHeight = 7200f
        var heightPx = ceil((layout.height + 1.5f) * ss)
        if (heightPx > maxHeight) {
            ss = maxHeight / (layout.height + 1.5f)
            heightPx = maxHeight
        }
        val w = ceil(widthPx.toFloat()).toInt()
        val h = ceil(heightPx).toInt().coerceAtLeast(1)
        val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.WHITE)
        ScoreRenderer.draw(canvas, layout, ss, ScoreStyle())
        drawAnnotations(canvas, layout, ss, annotations)
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    fun exportPdf(
        score: Score,
        context: Context,
        annotations: List<ReadingNote> = emptyList()
    ): ByteArray {
        ScoreRenderer.loadTypeface(context)
        val pageW = 595
        val pageH = 842
        val margin = 36f
        val ss = 9.5f
        val pageWidthSs = pageW / ss
        val params = ScoreLayoutEngine.Params(
            pageWidth = pageWidthSs,
            showHeader = true,
            topPadding = margin / ss,
            leftMargin = margin / ss,
            rightMargin = margin / ss,
            staffGap = 7.5f,
            systemGap = 7f
        )
        val layout: ScoreLayout = ScoreLayoutEngine.layout(score, params)
        val availSs = (pageH - 2f * margin) / ss
        val doc = PdfDocument()
        val systems = layout.systems
        var idx = 0
        var pageNumber = 1
        var pageTop = 0f
        while (idx < systems.size || pageNumber == 1) {
            val limit = pageTop + availSs
            val startIdx = idx
            while (idx < systems.size && (systems[idx].bottom <= limit || idx == startIdx)) {
                idx++
            }
            val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, pageNumber).create()
            val page = doc.startPage(pageInfo)
            val canvas = page.canvas
            canvas.drawColor(Color.WHITE)
            canvas.save()
            canvas.translate(0f, margin - pageTop * ss)
            ScoreRenderer.draw(canvas, layout, ss, ScoreStyle())
            drawAnnotations(canvas, layout, ss, annotations)
            canvas.restore()
            doc.finishPage(page)
            pageNumber++
            if (idx < systems.size) {
                pageTop = systems[idx].top - 1.6f
            }
            if (pageNumber > 200) break
        }
        val out = ByteArrayOutputStream()
        doc.writeTo(out)
        doc.close()
        return out.toByteArray()
    }

    /**
     * Dibuja las anotaciones de Lectura (trazos y textos) sobre el layout exportado.
     * Los puntos de cada anotación están normalizados respecto de su compás, por lo que
     * se proyectan con los compases del layout de exportación.
     */
    private fun drawAnnotations(
        canvas: Canvas,
        layout: ScoreLayout,
        ss: Float,
        notes: List<ReadingNote>
    ) {
        if (notes.isEmpty()) return
        val boxes = layout.measureBoxes.associateBy { it.part to it.measureIndex }
        val strokeWidth = maxOf(1f, 0.248f * ss)
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ANNOTATION_INK
            style = Paint.Style.STROKE
            this.strokeWidth = strokeWidth
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ANNOTATION_INK
            style = Paint.Style.FILL
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ANNOTATION_INK
            textSize = 1.333f * ss
            typeface = Typeface.DEFAULT
        }
        val backing = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            alpha = 217
            style = Paint.Style.FILL
        }
        val pageWidthPx = layout.pageWidth * ss
        val pageHeightPx = layout.height * ss
        val maxTextWidth = pageWidthPx * 0.8f
        val lineHeight = text.fontSpacing
        val baselineOffset = -text.fontMetrics.top

        for (note in notes) {
            val box = boxes[note.part to note.measure] ?: continue
            val points = note.points.map { p ->
                (box.x0 + p.x * (box.x1 - box.x0)) * ss to (box.staffTop + p.y) * ss
            }
            if (points.isEmpty()) continue
            if (note.text.isEmpty()) {
                if (points.size == 1) {
                    canvas.drawCircle(points[0].first, points[0].second, strokeWidth / 2f, dot)
                } else {
                    val path = Path()
                    path.moveTo(points[0].first, points[0].second)
                    for (i in 1 until points.size) {
                        path.lineTo(points[i].first, points[i].second)
                    }
                    canvas.drawPath(path, stroke)
                }
            } else {
                val lines = wrapText(note.text, text, maxTextWidth)
                val blockWidth = lines.maxOfOrNull { text.measureText(it) } ?: 0f
                val blockHeight = lines.size * lineHeight
                val originX = points.first().first.coerceIn(0f, (pageWidthPx - blockWidth).coerceAtLeast(0f))
                val originY = points.first().second.coerceIn(0f, (pageHeightPx - blockHeight).coerceAtLeast(0f))
                canvas.drawRect(originX, originY, originX + blockWidth, originY + blockHeight, backing)
                lines.forEachIndexed { index, line ->
                    canvas.drawText(line, originX, originY + baselineOffset + index * lineHeight, text)
                }
            }
        }
    }

    private fun wrapText(text: String, paint: Paint, maxWidth: Float): List<String> {
        val lines = ArrayList<String>()
        for (paragraph in text.split('\n')) {
            if (paragraph.isEmpty()) {
                lines.add("")
                continue
            }
            var current = StringBuilder()
            for (word in paragraph.split(' ')) {
                val candidate = if (current.isEmpty()) word else "$current $word"
                if (current.isEmpty() || paint.measureText(candidate) <= maxWidth) {
                    current = StringBuilder(candidate)
                } else {
                    lines.add(current.toString())
                    current = StringBuilder(word)
                }
            }
            lines.add(current.toString())
        }
        return if (lines.isEmpty()) listOf("") else lines
    }
}

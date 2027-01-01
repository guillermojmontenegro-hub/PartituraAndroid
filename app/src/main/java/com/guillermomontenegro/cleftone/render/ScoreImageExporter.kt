package com.guillermomontenegro.cleftone.render

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfDocument
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayout
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayoutEngine
import com.guillermomontenegro.cleftone.core.model.Score
import java.io.ByteArrayOutputStream
import kotlin.math.ceil

/** Exportación de la partitura grabada a PNG (imagen) y PDF (A4 paginado). */
object ScoreImageExporter {

    private const val PNG_PAGE_WIDTH_SS = 60f

    fun exportPng(score: Score, context: Context, widthPx: Int = 1800): ByteArray {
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
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        bitmap.recycle()
        return out.toByteArray()
    }

    fun exportPdf(score: Score, context: Context): ByteArray {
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
}

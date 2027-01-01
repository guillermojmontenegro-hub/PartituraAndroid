package com.guillermomontenegro.cleftone.ui.pdf

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.guillermomontenegro.cleftone.core.model.PdfNote
import com.guillermomontenegro.cleftone.core.model.ReadingPoint
import com.guillermomontenegro.cleftone.ui.reader.Tool

private data class PlacedPdfNote(
    val index: Int, val path: List<Offset>, val text: TextLayoutResult?
) {
    fun hit(tap: Offset, radius: Float): Boolean {
        if (text != null) {
            val delta = tap - path.first()
            return delta.x in -radius..text.size.width + radius &&
                delta.y in -radius..text.size.height + radius
        }
        if ((path.first() - tap).getDistance() <= radius) return true
        for (i in 1 until path.size) {
            val a = path[i - 1]
            val v = path[i] - a
            val d = tap - a
            val t = ((d.x * v.x + d.y * v.y) / v.getDistanceSquared().coerceAtLeast(0.001f))
                .coerceIn(0f, 1f)
            if ((d - v * t).getDistance() <= radius) return true
        }
        return false
    }
}

/**
 * Capa de anotaciones superpuestas a una página de PDF: dibuja sobre la imagen
 * las notas de [page] y captura gestos según [tool] (lápiz, texto, borrador),
 * en espejo de la capa del lector de partituras. Las coordenadas se guardan
 * como fracción de la página, independientes de la escala de render; el
 * archivo PDF nunca se modifica.
 */
@Composable
internal fun pdfAnnotationLayer(
    page: Int,
    notes: List<PdfNote>,
    tool: Tool,
    onChange: (List<PdfNote>) -> Unit,
    onText: (PdfNote, Int?) -> Unit
): Modifier {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val ink = MaterialTheme.colorScheme.error
    val paper = MaterialTheme.colorScheme.surface
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge.copy(color = ink)
    val width = size.width.toFloat()
    val height = size.height.toFloat()
    val placed = remember(notes, page, size, style, measurer) {
        if (width <= 0f || height <= 0f) emptyList()
        else notes.mapIndexedNotNull { i, note ->
            if (note.page != page) return@mapIndexedNotNull null
            val path = note.points.map { Offset(it.x * width, it.y * height) }
            if (note.text.isEmpty()) PlacedPdfNote(i, path, null)
            else {
                val text = measurer.measure(
                    note.text, style,
                    constraints = Constraints(maxWidth = (width * 0.8f).toInt().coerceAtLeast(1))
                )
                val origin = Offset(
                    path.first().x.coerceIn(0f, (width - text.size.width).coerceAtLeast(0f)),
                    path.first().y.coerceIn(0f, (height - text.size.height).coerceAtLeast(0f))
                )
                PlacedPdfNote(i, listOf(origin), text)
            }
        }
    }
    val live = remember(page, tool) { mutableStateListOf<Offset>() }
    val currentNotes by rememberUpdatedState(notes)
    val currentPlaced by rememberUpdatedState(placed)
    val change by rememberUpdatedState(onChange)
    val editText by rememberUpdatedState(onText)

    fun anchor(path: List<Offset>): PdfNote? {
        if (size.width <= 0 || size.height <= 0) return null
        return PdfNote(page, path.map { ReadingPoint(it.x / size.width, it.y / size.height) })
    }

    val gestures = when (tool) {
        Tool.SCROLL -> Modifier
        Tool.PEN -> Modifier.pointerInput(page, tool, size) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                live.add(down.position)
                try {
                    while (true) {
                        val event = awaitPointerEvent()
                        val finger = event.changes.firstOrNull { it.id == down.id } ?: continue
                        if (finger.isConsumed || event.changes.any { it.id != down.id && it.pressed }) break
                        if (!finger.previousPressed) continue // Hover del lápiz, no fin de trazo.
                        finger.consume()
                        if ((finger.position - live.last()).getDistanceSquared() > 1f) live.add(finger.position)
                        if (!finger.pressed) {
                            anchor(live)?.let { change(currentNotes + it) }
                            break
                        }
                    }
                } finally {
                    live.clear()
                }
            }
        }
        Tool.TEXT, Tool.ERASE -> Modifier.pointerInput(page, tool, size) {
            detectTapGestures { tap ->
                val hit = currentPlaced.lastOrNull {
                    (tool == Tool.ERASE || it.text != null) && it.hit(tap, 10.dp.toPx())
                }
                if (tool == Tool.TEXT) {
                    if (hit != null) editText(currentNotes[hit.index], hit.index)
                    else anchor(listOf(tap))?.let { editText(it, null) }
                } else if (hit != null) {
                    change(currentNotes.filterIndexed { i, _ -> i != hit.index })
                }
            }
        }
    }
    return Modifier
        .onSizeChanged { size = it }
        .then(gestures)
        .drawWithContent {
            drawContent()
            val thickness = 2.6.dp.toPx()
            fun stroke(points: List<Offset>) {
                if (points.size == 1) drawCircle(ink, thickness / 2, points.first())
                else drawPoints(points, PointMode.Polygon, ink, thickness, StrokeCap.Round)
            }
            placed.forEach { item ->
                val text = item.text
                if (text == null) stroke(item.path)
                else {
                    val origin = item.path.first()
                    drawRect(paper.copy(alpha = 0.88f), origin, Size(text.size.width.toFloat(), text.size.height.toFloat()))
                    drawText(text, topLeft = origin)
                }
            }
            if (live.isNotEmpty()) stroke(live)
        }
}

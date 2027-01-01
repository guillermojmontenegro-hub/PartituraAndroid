package com.guillermomontenegro.cleftone.ui.reader

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.guillermomontenegro.cleftone.core.engrave.MeasureBox
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayout
import com.guillermomontenegro.cleftone.core.model.ReadingNote
import com.guillermomontenegro.cleftone.core.model.ReadingPoint

internal enum class Tool(val labelRes: Int) {
    SCROLL(com.guillermomontenegro.cleftone.R.string.reader_tool_scroll),
    PEN(com.guillermomontenegro.cleftone.R.string.reader_tool_pen),
    TEXT(com.guillermomontenegro.cleftone.R.string.reader_tool_text),
    ERASE(com.guillermomontenegro.cleftone.R.string.reader_tool_erase)
}

internal fun MeasureBox.anchor(point: Offset) =
    ReadingPoint((point.x - x0) / (x1 - x0).coerceAtLeast(0.01f), point.y - staffTop)

internal fun MeasureBox.project(point: ReadingPoint) =
    Offset(x0 + point.x * (x1 - x0), staffTop + point.y)

private data class PlacedNote(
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

@Composable
internal fun readingLayer(
    layout: ScoreLayout, ssDp: Float, minPaperHeight: Dp, notes: List<ReadingNote>, tool: Tool,
    onChange: (List<ReadingNote>) -> Unit, onText: (ReadingNote, Int?) -> Unit
): Modifier {
    val density = LocalDensity.current
    val scale = with(density) { ssDp.dp.toPx() }
    val height = maxOf(layout.height * scale, with(density) { minPaperHeight.toPx() })
    val ink = MaterialTheme.colorScheme.error
    val paper = MaterialTheme.colorScheme.surface
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge.copy(color = ink)
    val boxes = remember(layout) { layout.measureBoxes.associateBy { it.part to it.measureIndex } }
    val placed = remember(notes, boxes, scale, height, style, measurer) {
        notes.mapIndexedNotNull { i, note ->
            val box = boxes[note.part to note.measure] ?: return@mapIndexedNotNull null
            val path = note.points.map { box.project(it) * scale }
            if (note.text.isEmpty()) PlacedNote(i, path, null)
            else {
                val width = layout.pageWidth * scale
                val text = measurer.measure(note.text, style,
                    constraints = Constraints(maxWidth = (width * 0.8f).toInt()))
                val origin = Offset(
                    path.first().x.coerceIn(0f, (width - text.size.width).coerceAtLeast(0f)),
                    path.first().y.coerceIn(0f, (height - text.size.height).coerceAtLeast(0f))
                )
                PlacedNote(i, listOf(origin), text)
            }
        }
    }
    val live = remember(layout, scale, tool) { mutableStateListOf<Offset>() }
    val currentNotes by rememberUpdatedState(notes)
    val currentPlaced by rememberUpdatedState(placed)
    val change by rememberUpdatedState(onChange)
    val editText by rememberUpdatedState(onText)

    fun anchor(path: List<Offset>): ReadingNote? {
        val first = path.first() / scale
        val box = layout.measureAtNearest(first.x, first.y) ?: return null
        return ReadingNote(box.part, box.measureIndex, path.map { box.anchor(it / scale) })
    }

    val gestures = when (tool) {
        Tool.SCROLL -> Modifier
        Tool.PEN -> Modifier.pointerInput(layout, scale, tool) {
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
        Tool.TEXT, Tool.ERASE -> Modifier.pointerInput(layout, scale, tool) {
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
    return gestures.drawWithContent {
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

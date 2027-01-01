package com.guillermomontenegro.cleftone.ui.editor

import androidx.compose.foundation.gestures.detectTapGestures

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.toArgb
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.guillermomontenegro.cleftone.core.engrave.MeasureBox
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayout
import com.guillermomontenegro.cleftone.core.handwriting.Stroke as InkStroke
import com.guillermomontenegro.cleftone.core.handwriting.StrokePoint
import com.guillermomontenegro.cleftone.core.model.ElementRef
import com.guillermomontenegro.cleftone.render.ScoreRenderer
import com.guillermomontenegro.cleftone.render.ScoreStyle

/** Arrastre de una nota dentro de su compás: origen, compás y puntos inicial/final del toque. */
data class NoteDrag(
    val ref: ElementRef,
    val box: MeasureBox,
    val downX: Float,
    val downY: Float,
    val upX: Float,
    val upY: Float
)

/** Posición (en unidades de espacio de pentagrama) de la cabeza fantasma durante un arrastre. */
private data class DragGhost(val x: Float, val y: Float)

/**
 * "Hoja de papel" con la partitura grabada y la capa de tinta del lápiz.
 *
 * - En modos Leer/Editar: desplazamiento vertical con un dedo; en Editar un toque selecciona un
 *   elemento y tocar+arrastrar una nota la mueve dentro de su compás (altura y posición).
 * - En modo Lápiz: un dedo dibuja (los eventos se consumen para que no desplace la hoja); dos
 *   dedos desplazan (los eventos quedan libres para el scroll padre). Si el dedo cae sobre una
 *   nota existente, en vez de dibujar se arrastra la nota.
 */
@Composable
fun ScorePaper(
    layout: ScoreLayout,
    ssDp: Float,
    selected: ElementRef?,
    inkStrokes: List<InkStroke>,
    mode: EditorMode,
    onTapAt: (Float, Float) -> Unit,
    onStrokeFinished: (InkStroke) -> Unit,
    onNoteDrag: (NoteDrag) -> Unit,
    modifier: Modifier = Modifier,
    stamping: Boolean = false,
    paperOverlay: Modifier = Modifier,
    minPaperHeight: Dp = 0.dp
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val ink = colors.primary
    val scoreStyle = remember(colors) {
        ScoreStyle(
            ink = colors.onSurface.toArgb(),
            muted = colors.onSurfaceVariant.toArgb(),
            accent = ink.toArgb(),
            selectionFill = ink.copy(alpha = 0.22f).toArgb()
        )
    }
    val density = LocalDensity.current
    // Carga la tipografía musical Bravura una sola vez.
    remember(context) { ScoreRenderer.loadTypeface(context) }

    val ssPx = with(density) { ssDp.dp.toPx() }
    val slopPx = with(density) { 12.dp.toPx() }
    val heightDp = maxOf((layout.height * ssDp).dp, minPaperHeight)
    val scrollState = rememberScrollState()

    val currentOnTap by rememberUpdatedState(onTapAt)
    val currentOnStroke by rememberUpdatedState(onStrokeFinished)
    val currentOnNoteDrag by rememberUpdatedState(onNoteDrag)
    var live by remember { mutableStateOf<List<StrokePoint>>(emptyList()) }
    var dragGhost by remember { mutableStateOf<DragGhost?>(null) }

    LaunchedEffect(mode, stamping) {
        live = emptyList()
        dragGhost = null
    }

    val pointerModifier: Modifier = when (mode) {
        EditorMode.PENCIL -> if (stamping) Modifier.pointerInput(ssPx, layout) {
            detectTapGestures { currentOnTap(it.x / ssPx, it.y / ssPx) }
        } else Modifier.pointerInput(ssPx, layout, slopPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val downX = down.position.x
                val downY = down.position.y
                // Si el dedo cae sobre una nota existente, se arrastra en vez de dibujar tinta.
                val hit = layout.hitAt(downX / ssPx, downY / ssPx, 1.6f)
                if (hit != null && hit.draggable) {
                    var dragging = false
                    var upX = downX
                    var upY = downY
                    while (true) {
                        val event = awaitPointerEvent()
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) {
                            event.changes.firstOrNull { it.id == down.id }?.let {
                                upX = it.position.x
                                upY = it.position.y
                            }
                            break
                        }
                        val ch = pressed.firstOrNull { it.id == down.id } ?: break
                        if (ch.position == ch.previousPosition) continue
                        // Se consume desde el primer movimiento: el scroll padre no interfiere
                        // con el arrastre de la nota.
                        ch.consume()
                        val dx = ch.position.x - downX
                        val dy = ch.position.y - downY
                        if (!dragging && dx * dx + dy * dy < slopPx * slopPx) continue
                        dragging = true
                        dragGhost = DragGhost(ch.position.x / ssPx, ch.position.y / ssPx)
                        upX = ch.position.x
                        upY = ch.position.y
                    }
                    dragGhost = null
                    if (dragging) {
                        val box = layout.measureAt(hit.ref.part, downX / ssPx, downY / ssPx)
                        if (box != null) {
                            currentOnNoteDrag(
                                NoteDrag(hit.ref, box, downX / ssPx, downY / ssPx, upX / ssPx, upY / ssPx)
                            )
                        }
                    } else {
                        currentOnTap(downX / ssPx, downY / ssPx) // toque sobre la nota: seleccionarla
                    }
                    return@awaitEachGesture
                }
                val pts = ArrayList<StrokePoint>()
                pts.add(StrokePoint(downX / ssPx, downY / ssPx))
                live = ArrayList(pts)
                val downTime = down.uptimeMillis
                var endTime = downTime
                val activeId = down.id
                var multi = false
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) {
                        event.changes.firstOrNull { it.id == activeId }?.let { endTime = it.uptimeMillis }
                        break
                    }
                    if (pressed.size > 1) {
                        multi = true
                        break
                    }
                    val ch = pressed.firstOrNull { it.id == activeId } ?: break
                    if (ch.position != ch.previousPosition) {
                        ch.consume()
                        val sp = StrokePoint(ch.position.x / ssPx, ch.position.y / ssPx)
                        val last = pts.last()
                        val dx = sp.x - last.x
                        val dy = sp.y - last.y
                        if (dx * dx + dy * dy >= 0.0016f) {
                            pts.add(sp)
                            live = ArrayList(pts)
                            endTime = ch.uptimeMillis
                        }
                    }
                }
                live = emptyList()
                if (!multi && pts.size >= 2) {
                    currentOnStroke(InkStroke(pts.toList(), downTime, endTime))
                }
            }
        }
        EditorMode.EDIT -> Modifier.pointerInput(ssPx, layout, slopPx) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                val startX = down.position.x
                val startY = down.position.y
                val hit = layout.hitAt(startX / ssPx, startY / ssPx, 1.6f)
                val canDrag = hit != null && hit.draggable
                var dragging = false
                var aborted = false
                var upX = startX
                var upY = startY
                while (true) {
                    val event = awaitPointerEvent()
                    val pressed = event.changes.filter { it.pressed }
                    if (pressed.isEmpty()) {
                        event.changes.firstOrNull { it.id == down.id }?.let {
                            upX = it.position.x
                            upY = it.position.y
                        }
                        break
                    }
                    val ch = pressed.firstOrNull { it.id == down.id }
                    if (ch == null) {
                        // Segundo dedo: cancela el toque; si ya se arrastraba, se concreta igual.
                        if (!dragging) aborted = true
                        break
                    }
                    if (ch.position == ch.previousPosition) continue
                    if (canDrag) {
                        // Sobre una nota: se consume desde el primer movimiento para que el
                        // scroll padre no interfiera con el arrastre.
                        ch.consume()
                    }
                    val dx = ch.position.x - startX
                    val dy = ch.position.y - startY
                    if (!dragging) {
                        if (dx * dx + dy * dy < slopPx * slopPx) continue
                        if (canDrag) {
                            dragging = true
                        } else {
                            // Movimiento fuera de una nota: lo gestiona el scroll padre.
                            aborted = true
                            break
                        }
                    }
                    dragGhost = DragGhost(ch.position.x / ssPx, ch.position.y / ssPx)
                    upX = ch.position.x
                    upY = ch.position.y
                }
                dragGhost = null
                if (dragging && hit != null) {
                    val box = layout.measureAt(hit.ref.part, startX / ssPx, startY / ssPx)
                    if (box != null) {
                        currentOnNoteDrag(
                            NoteDrag(hit.ref, box, startX / ssPx, startY / ssPx, upX / ssPx, upY / ssPx)
                        )
                    }
                } else if (!aborted && !dragging) {
                    currentOnTap(upX / ssPx, upY / ssPx)
                }
            }
        }
        EditorMode.READ -> Modifier
    }

    Box(modifier.fillMaxSize().verticalScroll(scrollState)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(heightDp)
                .then(paperOverlay)
                .then(pointerModifier)
        ) {
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawColor(colors.surface.toArgb())
                ScoreRenderer.draw(
                    canvas = canvas.nativeCanvas,
                    layout = layout,
                    staffSpacePx = ssPx,
                    style = scoreStyle,
                    selected = if (mode != EditorMode.READ) selected else null
                )
            }
            val w = 2.1.dp.toPx()
            for (s in inkStrokes) drawInk(s.points, ssPx, w, ink)
            if (live.size >= 2) drawInk(live, ssPx, w, ink)
            dragGhost?.let { drawDragGhost(it, ssPx, ink) }
        }
    }
}

private fun DrawScope.drawInk(points: List<StrokePoint>, ssPx: Float, widthPx: Float, ink: Color) {
    if (points.size < 2) return
    val path = Path()
    path.moveTo(points[0].x * ssPx, points[0].y * ssPx)
    for (i in 1 until points.size) {
        path.lineTo(points[i].x * ssPx, points[i].y * ssPx)
    }
    drawPath(
        path = path,
        color = ink,
        style = DrawStroke(width = widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

/** Cabeza fantasma (tamaño de una negra) en la posición del dedo durante un arrastre. */
private fun DrawScope.drawDragGhost(ghost: DragGhost, ssPx: Float, ink: Color) {
    val hw = 0.59f * ssPx // mitad del ancho de la cabeza (1.18 unidades de espacio)
    val hh = 0.5f * ssPx  // mitad del alto (1.0 unidades de espacio)
    val rect = Rect(
        left = ghost.x * ssPx - hw,
        top = ghost.y * ssPx - hh,
        right = ghost.x * ssPx + hw,
        bottom = ghost.y * ssPx + hh
    )
    val path = Path().apply { addOval(rect) }
    drawPath(path = path, color = ink.copy(alpha = 0.30f))
    drawPath(
        path = path,
        color = ink.copy(alpha = 0.85f),
        style = DrawStroke(width = 2.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    )
}

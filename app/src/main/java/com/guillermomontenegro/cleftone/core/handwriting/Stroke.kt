package com.guillermomontenegro.cleftone.core.handwriting

import kotlin.math.hypot

/** Punto de un trazo de tinta. Coordenadas en "espacios de pentagrama" (ss). */
data class StrokePoint(val x: Float, val y: Float)

/**
 * Un trazo continuo del lápiz (de toque a dedo arriba).
 * Las coordenadas están en el mismo sistema que el layout de la partitura (1 unidad = 1 espacio).
 */
data class Stroke(
    val points: List<StrokePoint>,
    val startMs: Long = 0L,
    val endMs: Long = 0L
) {
    val minX: Float
    val maxX: Float
    val minY: Float
    val maxY: Float
    val width: Float
    val height: Float
    val centerX: Float
    val centerY: Float
    val start: StrokePoint
    val end: StrokePoint
    /** Longitud recorrida del trazo (suma de segmentos). */
    val length: Float

    init {
        var x0 = Float.POSITIVE_INFINITY
        var x1 = Float.NEGATIVE_INFINITY
        var y0 = Float.POSITIVE_INFINITY
        var y1 = Float.NEGATIVE_INFINITY
        var len = 0f
        var prev: StrokePoint? = null
        for (p in points) {
            if (p.x < x0) x0 = p.x
            if (p.x > x1) x1 = p.x
            if (p.y < y0) y0 = p.y
            if (p.y > y1) y1 = p.y
            prev?.let { len += hypot(p.x - it.x, p.y - it.y) }
            prev = p
        }
        if (points.isEmpty()) {
            x0 = 0f; x1 = 0f; y0 = 0f; y1 = 0f
        }
        minX = x0; maxX = x1; minY = y0; maxY = y1
        width = x1 - x0
        height = y1 - y0
        centerX = (x0 + x1) / 2f
        centerY = (y0 + y1) / 2f
        start = points.firstOrNull() ?: StrokePoint(0f, 0f)
        end = points.lastOrNull() ?: StrokePoint(0f, 0f)
        length = len
    }

    val endGap: Float get() = hypot(end.x - start.x, end.y - start.y)

    /** Indica si el trazo comienza y termina cerca uno del otro (lazo cerrado). */
    val isClosed: Boolean
        get() = points.size >= 4 && endGap <= 0.7f * maxOf(width, height, 0.2f)

    val boundingArea: Float get() = width * height

    fun translated(dx: Float, dy: Float): Stroke =
        copy(points = points.map { StrokePoint(it.x + dx, it.y + dy) })

    fun timeShift(ms: Long): Stroke = copy(startMs = startMs + ms, endMs = endMs + ms)

    companion object {
        /** Construye un trazo recto entre dos puntos. */
        fun line(x1: Float, y1: Float, x2: Float, y2: Float, startMs: Long = 0L, endMs: Long = 0L, steps: Int = 8): Stroke {
            val pts = (0..steps).map { i ->
                val t = i.toFloat() / steps
                StrokePoint(x1 + (x2 - x1) * t, y1 + (y2 - y1) * t)
            }
            return Stroke(pts, startMs, endMs)
        }

        /** Construye un trazo elíptico cerrado. */
        fun ellipse(
            cx: Float,
            cy: Float,
            rx: Float,
            ry: Float,
            startMs: Long = 0L,
            endMs: Long = 0L,
            steps: Int = 24,
            passes: Int = 1,
            jitter: Float = 0f
        ): Stroke {
            val pts = ArrayList<StrokePoint>()
            for (p in 0 until passes) {
                val from = if (p == 0) 0 else 1
                for (i in from..steps) {
                    val a = (i.toFloat() / steps) * (Math.PI * 2.0).toFloat()
                    val j = if (jitter > 0f) (((i * 37 + p * 11) % 7) / 7f - 0.5f) * jitter else 0f
                    pts.add(StrokePoint(cx + kotlin.math.cos(a) * (rx + j), cy + kotlin.math.sin(a) * (ry - j)))
                }
            }
            return Stroke(pts, startMs, endMs)
        }
    }
}

/**
 * Agrupa los trazos que forman un mismo símbolo: proximidad espacial y temporal.
 * Un símbolo manuscrito se dibuja casi siempre en menos de un segundo y con trazos contiguos.
 */
object StrokeGrouper {
    const val MAX_GAP_MS = 2500L
    const val MAX_GAP_SS = 0.65f

    fun group(strokes: List<Stroke>): List<List<Stroke>> {
        if (strokes.isEmpty()) return emptyList()
        val sorted = strokes.sortedBy { it.startMs }
        val groups = ArrayList<MutableList<Stroke>>()
        for (s in sorted) {
            var best: MutableList<Stroke>? = null
            var bestScore = Float.MAX_VALUE
            for (g in groups) {
                val lastEnd = g.maxOf { it.endMs }
                val timeGap = s.startMs - lastEnd
                if (timeGap < -100L || timeGap > MAX_GAP_MS) continue
                val gap = spatialGap(g, s)
                if (gap > MAX_GAP_SS) continue
                val score = gap + maxOf(0L, timeGap) / 500f
                if (score < bestScore) {
                    bestScore = score
                    best = g
                }
            }
            if (best != null) best.add(s) else groups.add(mutableListOf(s))
        }
        return groups
    }

    /** Distancia euclídea entre las cajas envolventes (0 si se tocan o solapan). */
    fun spatialGap(group: List<Stroke>, s: Stroke): Float {
        var x0 = Float.POSITIVE_INFINITY
        var x1 = Float.NEGATIVE_INFINITY
        var y0 = Float.POSITIVE_INFINITY
        var y1 = Float.NEGATIVE_INFINITY
        for (st in group) {
            if (st.minX < x0) x0 = st.minX
            if (st.maxX > x1) x1 = st.maxX
            if (st.minY < y0) y0 = st.minY
            if (st.maxY > y1) y1 = st.maxY
        }
        val dx = maxOf(0f, maxOf(x0 - s.maxX, s.minX - x1))
        val dy = maxOf(0f, maxOf(y0 - s.maxY, s.minY - y1))
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}

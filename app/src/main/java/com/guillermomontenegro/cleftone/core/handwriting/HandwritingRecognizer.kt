package com.guillermomontenegro.cleftone.core.handwriting

import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Step
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Reconocimiento heurístico de símbolos musicales dibujados a mano.
 *
 * El reconocedor es puro Kotlin (sin Android) para poder probarse en la JVM. Trabaja sobre
 * trazos ya agrupados y en coordenadas de "espacios de pentagrama": x hacia la derecha,
 * y hacia abajo, con la línea superior del pentagrama en [Context.staffTop].
 *
 * Heurísticas principales:
 *  - Cabeza de nota: ventana compacta y "redonda" del trazo. Puede ser un trazo entero (cabeza
 *    suelta o rellena) o una ventana al principio/final de un trazo compuesto (lazo + plica
 *    dibujados sin levantar el dedo). Lazo cerrado con poca tinta → hueca (blanca/redonda);
 *    garabato o varias vueltas → rellena (negra).
 *  - Plica: parte vertical del trazo restante (o un trazo aparte que nace en la cabeza).
 *  - Corchetes: prolongaciones cortas junto a la punta de la plica (en el mismo trazo o aparte);
 *    1 = corchea, 2 = semicorchea, 3 = fusa.
 *  - Silencios (solo si la forma es claramente un silencio): barra horizontal en la parte alta =
 *    redonda, en zona media = blanca; zigzag alto = negra, zigzag bajo/corto = corchea.
 *  - Alteraciones: dos verticales paralelas → sostenido (centradas) o becuadro (desplazadas);
 *    vertical con lazada pequeña abajo a la derecha → bemol.
 */
object HandwritingRecognizer {

    data class Context(
        val staffTop: Float,
        val clefBottomDiatonic: Int,
        val key: KeySignature,
        val pendingAlter: Int? = null
    )

    sealed interface Symbol {
        val x: Float
        data class Note(val duration: Duration, val pitch: Pitch, override val x: Float) : Symbol
        data class Rest(val duration: Duration, override val x: Float) : Symbol
        data class Accidental(val alter: Int, override val x: Float) : Symbol

        /**
         * Ligadura dibujada como arco: cubre horizontalmente de [x0] a [x1] (coordenadas
         * del pentagrama, x0 <= x1). [x] es el centro del arco.
         */
        data class Tie(val x0: Float, val x1: Float, override val x: Float) : Symbol
    }

    // ------------------------------------------------------------------ API

    fun recognize(strokes: List<Stroke>, ctx: Context): List<Symbol> {
        if (strokes.isEmpty()) return emptyList()
        val usable = strokes.filter { it.points.size >= 2 }
        if (usable.isEmpty()) return emptyList()
        val out = ArrayList<Symbol>()
        // Las ligaduras (arcos) se separan primero: no forman parte de ninguna figura.
        val arcs = usable.filter { isArc(it) }
        for (a in arcs) out.add(Symbol.Tie(a.minX, a.maxX, (a.minX + a.maxX) / 2f))
        val remaining = usable.filterNot { isArc(it) }.toMutableList()
        var guard = 0
        while (guard++ < 4) {
            val acc = findAccidental(remaining) ?: break
            remaining.removeAll { s -> acc.strokes.any { it === s } }
            out.add(Symbol.Accidental(acc.alter, acc.x))
        }
        recognizeMain(remaining, ctx)?.let { out.add(it) }
        return out
    }

    /** Reconoce un único símbolo principal (nota o silencio) a partir de los trazos restantes. */
    fun recognizeMain(strokes: List<Stroke>, ctx: Context): Symbol? {
        if (strokes.isEmpty()) return null
        val pick = pickHead(strokes)
        if (pick != null) {
            recognizeNote(strokes, pick, ctx)?.let { return it }
        }
        return recognizeRest(strokes, ctx)
    }

    // ------------------------------------------------------------------ cabeza de nota

    private data class Window(
        val strokeIdx: Int,
        val from: Int,
        val to: Int,
        val w: Float,
        val h: Float,
        val length: Float,
        val closed: Boolean
    ) {
        val area: Float get() = w * h
    }

    private data class HeadPick(
        val strokeIdx: Int,
        val head: Stroke,
        val tail: Stroke?, // parte restante del mismo trazo, ordenada desde la cabeza hacia fuera
        val closed: Boolean
    )

    private data class StemInfo(
        val up: Boolean,
        val baseX: Float,
        val baseY: Float,
        val tipX: Float,
        val tipY: Float,
        val flagsInStroke: Int
    )

    private fun pickHead(strokes: List<Stroke>): HeadPick? {
        var bestClosed: Pair<Window, Float>? = null
        var bestOpen: Pair<Window, Float>? = null
        var bestOther: Pair<Window, Float>? = null // ventanas en medio del trazo (poco frecuentes)
        for ((idx, s) in strokes.withIndex()) {
            val n = s.points.size
            if (n < 5) continue
            val pts = s.points
            val pre = FloatArray(n)
            for (i in 1 until n) pre[i] = pre[i - 1] + hypot(pts[i].x - pts[i - 1].x, pts[i].y - pts[i - 1].y)

            fun consider(i: Int, j: Int, w: Float, h: Float, other: Boolean) {
                if (!isHeadShape(w, h)) return
                val len = pre[j] - pre[i]
                val diag = hypot(w, h).coerceAtLeast(0.1f)
                if (len < 1.2f * diag) return
                val gap = hypot(pts[j].x - pts[i].x, pts[j].y - pts[i].y)
                val closed = (j - i + 1) >= 5 &&
                    gap <= 0.55f * maxOf(w, h, 0.2f) && gap <= 0.6f * minOf(w, h) + 0.15f
                val wnd = Window(idx, i, j, w, h, len, closed)
                if (closed) {
                    val cur = bestClosed
                    if (cur == null || wnd.area > cur.first.area + 1e-4f ||
                        (abs(wnd.area - cur.first.area) <= 1e-4f && wnd.length > cur.first.length)
                    ) bestClosed = wnd to 0f
                } else {
                    val aspect = h / maxOf(w, 0.1f)
                    val base = w * minOf(h, 1.0f)
                    val score = base / (1f + 3f * maxOf(0f, aspect - 1.25f))
                    val bucket = if (other) bestOther else bestOpen
                    if (bucket == null || score > bucket.second) {
                        if (other) bestOther = wnd to score else bestOpen = wnd to score
                    }
                }
            }

            // ventanas prefijo (cabeza al principio del trazo)
            var minX = pts[0].x; var maxX = pts[0].x; var minY = pts[0].y; var maxY = pts[0].y
            for (j in 0 until n) {
                val p = pts[j]
                if (p.x < minX) minX = p.x; if (p.x > maxX) maxX = p.x
                if (p.y < minY) minY = p.y; if (p.y > maxY) maxY = p.y
                if (j >= 4) consider(0, j, maxX - minX, maxY - minY, other = false)
            }
            // ventanas sufijo (cabeza al final del trazo)
            minX = pts[n - 1].x; maxX = pts[n - 1].x; minY = pts[n - 1].y; maxY = pts[n - 1].y
            for (i in n - 1 downTo 0) {
                val p = pts[i]
                if (p.x < minX) minX = p.x; if (p.x > maxX) maxX = p.x
                if (p.y < minY) minY = p.y; if (p.y > maxY) maxY = p.y
                if (n - i >= 5) consider(i, n - 1, maxX - minX, maxY - minY, other = false)
            }
        }
        val closed = bestClosed
        val open = bestOpen
        val chosen: Window = when {
            closed != null && (open == null || closed.first.area >= 0.5f * open.first.area) -> closed.first
            open != null -> open.first
            else -> bestOther?.first ?: return null
        }
        val src = strokes[chosen.strokeIdx]
        val pts = src.points
        val n = pts.size
        val headPts = pts.subList(chosen.from, chosen.to + 1).toList()
        val tail: Stroke? = when {
            chosen.from == 0 && chosen.to < n - 1 ->
                Stroke(pts.subList(chosen.to + 1, n).toList(), src.startMs, src.endMs)
            chosen.from > 0 && chosen.to == n - 1 ->
                Stroke(pts.subList(0, chosen.from).reversed(), src.startMs, src.endMs)
            else -> null
        }
        return HeadPick(chosen.strokeIdx, Stroke(headPts, src.startMs, src.endMs), tail, chosen.closed)
    }

    private fun isHeadShape(w: Float, h: Float): Boolean {
        if (w < 0.42f || w > 2.4f) return false
        if (h < 0.28f || h > 1.75f) return false
        return h <= 1.28f * w + 0.22f
    }

    /**
     * True si el trazo es una ligadura dibujada a mano: un arco bajo y esbelto que abarca
     * varias figuras. Debe distinguirse de cabezas de nota (compactas), barras de silencio
     * (rectas) y plicas (verticales).
     */
    private fun isArc(s: Stroke): Boolean {
        val pts = s.points
        if (pts.size < 6) return false
        val w = s.width
        val h = s.height
        if (w < 1.6f) return false          // la ligadura abarca varias figuras
        if (h > 1.4f) return false          // es un arco bajo
        if (w < 2.4f * h) return false      // esbelto: la anchura domina (evita cabezas y lazos)
        // El movimiento debe ser mayormente horizontal.
        var horiz = 0
        for (i in 1 until pts.size) {
            if (abs(pts[i].x - pts[i - 1].x) >= abs(pts[i].y - pts[i - 1].y)) horiz++
        }
        if (horiz < 0.7 * (pts.size - 1)) return false
        // Curvatura: el centro del arco se aparta de la recta que une los extremos
        // (una barra recta es un silencio, no una ligadura).
        val first = pts.first()
        val last = pts.last()
        val dx = last.x - first.x
        val dy = last.y - first.y
        val chord2 = dx * dx + dy * dy
        if (chord2 < 0.25f) return false
        var maxDev = 0f
        for (p in pts) {
            val t = ((p.x - first.x) * dx + (p.y - first.y) * dy) / chord2
            val px = first.x + t * dx
            val py = first.y + t * dy
            val dev = hypot(p.x - px, p.y - py)
            if (dev > maxDev) maxDev = dev
        }
        return maxDev >= 0.18f
    }

    // ------------------------------------------------------------------ notas

    private fun recognizeNote(strokes: List<Stroke>, pick: HeadPick, ctx: Context): Symbol? {
        val head = pick.head
        val yUp = (ctx.staffTop + 4f) - head.centerY
        val pitch = pitchAt(yUp, ctx)
        val hollow = isHollowPick(pick, strokes)

        var stem: StemInfo? = pick.tail?.let { analyzeStem(it.points) }
        var stemIdx = if (stem != null) pick.strokeIdx else -1
        if (stem == null) {
            var best: StemInfo? = null
            var bestScore = Float.NEGATIVE_INFINITY
            for ((i, s) in strokes.withIndex()) {
                if (i == pick.strokeIdx || isTinyDot(s) || s.height < 1.35f) continue
                val st = analyzeStem(externalStemPoints(s, head) ?: continue) ?: continue
                val ext = abs(st.tipY - st.baseY)
                val dx = maxOf(0f, maxOf(head.minX - st.baseX, st.baseX - head.maxX))
                val score = ext - 0.6f * dx
                if (score > bestScore) {
                    bestScore = score
                    best = st
                    stemIdx = i
                }
            }
            stem = best
        }

        if (stem == null) {
            // Sin plica solo es una redonda si la cabeza es un lazo cerrado o un garabato compacto.
            val w = maxOf(head.width, 0.2f)
            val h = maxOf(head.height, 0.2f)
            val compactScribble = h <= 1.35f * w && head.length >= 1.6f * (w + h) && w >= 0.5f
            if (!pick.closed && !compactScribble) return null
            return Symbol.Note(Duration(NoteType.WHOLE), pitch, head.centerX)
        }

        var flags = stem.flagsInStroke
        for ((i, s) in strokes.withIndex()) {
            if (i == pick.strokeIdx || i == stemIdx) continue
            if (isTinyDot(s)) continue
            if (isFlagNearTip(s, stem)) flags++
        }
        flags = flags.coerceIn(0, 3)

        val type: NoteType = when {
            flags >= 3 -> NoteType.THIRTY_SECOND
            flags == 2 -> NoteType.SIXTEENTH
            flags == 1 -> NoteType.EIGHTH
            hollow -> NoteType.HALF
            else -> NoteType.QUARTER
        }
        val dots = strokes.withIndex().count { (i, s) ->
            i != pick.strokeIdx && i != stemIdx && isTinyDot(s) &&
                s.centerX > head.maxX - 0.05f && s.centerX < head.maxX + 1.15f &&
                abs(s.centerY - head.centerY) <= 0.95f
        }
        val duration = Duration(type, if (dots > 0) 1 else 0)
        return Symbol.Note(duration, pitch, head.centerX)
    }

    /** Puntos de un trazo externo ordenados desde su extremo más cercano a la cabeza. */
    private fun externalStemPoints(s: Stroke, head: Stroke): List<StrokePoint>? {
        val pts = s.points
        if (pts.size < 2) return null
        fun boxDist(p: StrokePoint): Float {
            val dx = maxOf(0f, maxOf(head.minX - p.x, p.x - head.maxX))
            val dy = maxOf(0f, maxOf(head.minY - p.y, p.y - head.maxY))
            return hypot(dx, dy)
        }
        val dFirst = boxDist(pts.first())
        val dLast = boxDist(pts.last())
        val ordered = if (dLast < dFirst) pts.reversed() else pts
        if (minOf(dFirst, dLast) > 0.7f) return null
        return ordered
    }

    /** Analiza una polilínea que debería ser una plica (quizá con corchetes en el mismo trazo). */
    private fun analyzeStem(points: List<StrokePoint>): StemInfo? {
        if (points.size < 2) return null
        val base = points.first()
        var minY = base.y
        var maxY = base.y
        for (p in points) {
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        val upExt = base.y - minY
        val downExt = maxY - base.y
        val up = upExt >= downExt
        val ext = if (up) upExt else downExt
        if (ext < 1.35f) return null

        // Punta: primer punto que alcanza el extremo vertical en la dirección de la plica.
        var tipIdx = 0
        var tipY = base.y
        for (i in points.indices) {
            val y = points[i].y
            if ((up && y < tipY - 1e-4f) || (!up && y > tipY + 1e-4f)) {
                tipY = y
                tipIdx = i
            }
        }
        val tip = points[tipIdx]
        val drift = abs(tip.x - base.x)
        if (drift > 0.38f * ext + 0.35f) return null

        // La parte de la plica debe ser bastante recta (descarta zigzags y garabatos).
        var pathLen = 0f
        for (i in 1..tipIdx) pathLen += hypot(points[i].x - points[i - 1].x, points[i].y - points[i - 1].y)
        val straight = hypot(tip.x - base.x, tip.y - base.y)
        if (pathLen > 1.45f * straight + 0.35f) return null

        val flags = countFlagRuns(points, tipIdx, base, tip)
        return StemInfo(up, base.x, base.y, tip.x, tip.y, flags)
    }

    /** Cuenta corchetes continuados al final de la plica (puntos que se separan lateralmente de la recta). */
    private fun countFlagRuns(points: List<StrokePoint>, tipIdx: Int, base: StrokePoint, tip: StrokePoint): Int {
        val dy = tip.y - base.y
        val dx = tip.x - base.x
        var runs = 0
        var inRun = false
        var below = 0
        for (i in tipIdx + 1 until points.size) {
            val p = points[i]
            val lineX = if (abs(dy) > 1e-3f) base.x + dx * (p.y - base.y) / dy else tip.x
            val lateral = abs(p.x - lineX)
            val reach = abs(p.y - tip.y) <= 2.6f && hypot(p.x - tip.x, p.y - tip.y) <= 2.9f
            val on = reach && lateral >= 0.38f
            if (on) {
                if (!inRun) {
                    runs++
                    inRun = true
                }
                below = 0
            } else {
                below++
                if (below >= 2) inRun = false
            }
        }
        return runs.coerceAtMost(3)
    }

    private fun isFlagNearTip(s: Stroke, stem: StemInfo): Boolean {
        if (s.height > 2.9f || s.width > 2.9f) return false
        val touches = s.minX <= stem.tipX + 0.55f && s.maxX >= stem.tipX - 0.55f
        if (!touches) return false
        val cx = s.centerX
        val cy = s.centerY
        return if (stem.up) {
            cx >= stem.tipX - 0.8f && cx <= stem.tipX + 2.1f &&
                cy >= stem.tipY - 0.5f && cy <= stem.tipY + 2.4f
        } else {
            cx >= stem.tipX - 2.1f && cx <= stem.tipX + 0.8f &&
                cy >= stem.tipY - 2.4f && cy <= stem.tipY + 0.5f
        }
    }

    /** Cabeza hueca: lazo cerrado con poca tinta y sin otros trazos rellenándola. */
    private fun isHollowPick(pick: HeadPick, strokes: List<Stroke>): Boolean {
        if (!pick.closed) return false
        val head = pick.head
        val w = maxOf(head.width, 0.2f)
        val h = maxOf(head.height, 0.2f)
        val ratio = head.length / (w + h)
        if (ratio > 2.6f) return false
        // Si otro trazo con forma de cabeza se solapa con esta, es un relleno garabateado.
        val filled = strokes.withIndex().any { (i, s) ->
            if (i == pick.strokeIdx) return@any false
            if (!isHeadShape(s.width, s.height) || s.length < 1.2f * hypot(s.width, s.height)) return@any false
            val ox = minOf(head.maxX, s.maxX) - maxOf(head.minX, s.minX)
            val oy = minOf(head.maxY, s.maxY) - maxOf(head.minY, s.minY)
            if (ox <= 0f || oy <= 0f) return@any false
            val overlap = ox * oy
            val smaller = minOf(maxOf(s.width * s.height, 0.001f), maxOf(head.width * head.height, 0.001f))
            overlap >= 0.35f * smaller
        }
        return !filled
    }

    private fun pitchAt(yUp: Float, ctx: Context): Pitch {
        val raw = (yUp * 2f).roundToInt() + ctx.clefBottomDiatonic
        val diatonic = raw.coerceIn(ctx.clefBottomDiatonic - 12, ctx.clefBottomDiatonic + 14)
        val step = Step.entries[Math.floorMod(diatonic, 7)]
        val alter = ctx.pendingAlter ?: ctx.key.alterFor(step)
        return Pitch.fromDiatonic(diatonic, alter)
    }

    // ------------------------------------------------------------------ silencios

    private fun recognizeRest(strokes: List<Stroke>, ctx: Context): Symbol? {
        if (strokes.isEmpty()) return null
        // Un silencio no contiene cabezas de nota
        if (strokes.any { isHeadShape(it.width, it.height) && it.length >= 1.2f * hypot(it.width, it.height) }) {
            // se permite una lazada pequeña (p. ej. corchete redondeado), pero no blobs grandes
            val bigBlob = strokes.any { isHeadShape(it.width, it.height) && it.width >= 0.75f && it.height >= 0.55f }
            if (bigBlob) return null
        }
        val minX = strokes.minOf { it.minX }
        val maxX = strokes.maxOf { it.maxX }
        val minY = strokes.minOf { it.minY }
        val maxY = strokes.maxOf { it.maxY }
        val w = maxX - minX
        val h = maxY - minY
        val yUpCenter = (ctx.staffTop + 4f) - (minY + maxY) / 2f

        // --- Redonda / blanca: barra horizontal gruesa (todo el conjunto es bajo y ancho)
        val bar = strokes.maxByOrNull { it.length }
        val bars = strokes.filter { s ->
            s.width in 0.65f..2.6f && s.height <= 0.55f && s.height <= 0.45f * s.width &&
                s.length <= 1.6f * s.width + 0.3f
        }
        if (bars.isNotEmpty() && h <= 1.1f && strokes.size <= 3 && bar != null) {
            val main = bars.maxBy { it.width }
            val yUp = (ctx.staffTop + 4f) - main.centerY
            val type = if (yUp >= 2.4f) NoteType.WHOLE else NoteType.HALF
            return Symbol.Rest(Duration(type), main.centerX)
        }

        // --- Negra / corchea: trazo en zigzag (o gancho) vertical
        if (strokes.size > 3) return null
        val main = strokes.filter { !isTinyDot(it) }.maxByOrNull { it.length } ?: return null
        // No debe haber trazos "blob" que sugieran cabeza de nota
        if (strokes.any { it !== main && !isTinyDot(it) && isHeadShape(it.width, it.height) && it.height >= 0.5f }) return null
        if (main.height < 0.9f || main.height > 4.2f) return null
        if (main.width < 0.4f || main.width > 2.4f) return null
        if (w > 2.8f) return null
        val rev = xReversals(main)
        if (rev >= 2 && main.height >= 1.35f) {
            val type = if (yUpCenter >= 1.9f || main.height >= 2.3f) NoteType.QUARTER else NoteType.EIGHTH
            return Symbol.Rest(Duration(type), main.centerX)
        }
        if (rev >= 1 && main.height in 0.9f..2.3f && main.width >= 0.45f) {
            return Symbol.Rest(Duration(NoteType.EIGHTH), main.centerX)
        }
        // Corchea con puntito arriba a la izquierda (gancho + punto)
        val hasDot = strokes.any { s ->
            s !== main && isTinyDot(s) && s.centerX < main.centerX && s.centerY < main.centerY
        }
        if (hasDot && main.height in 0.9f..2.5f && main.width >= 0.45f) {
            return Symbol.Rest(Duration(NoteType.EIGHTH), main.centerX)
        }
        return null
    }

    /** Número de cambios de dirección horizontal apreciables del trazo (zigzag). */
    private fun xReversals(s: Stroke): Int {
        val pts = s.points
        var dir = 0
        var acc = 0f
        var reversals = 0
        for (i in 1 until pts.size) {
            val dx = pts[i].x - pts[i - 1].x
            if (abs(dx) < 1e-4f) continue
            val d = if (dx > 0) 1 else -1
            if (d == dir) {
                acc += abs(dx)
            } else {
                if (dir != 0 && acc >= 0.15f) reversals++
                dir = d
                acc = abs(dx)
            }
        }
        return reversals
    }

    // ------------------------------------------------------------------ alteraciones

    private data class AccidentalMatch(val alter: Int, val x: Float, val strokes: List<Stroke>)

    private fun findAccidental(strokes: List<Stroke>): AccidentalMatch? {
        val thinVerticals = strokes.filter { isThinVertical(it) }
        // --- Sostenido / becuadro: dos verticales finas paralelas próximas, sin cabezas al hombro
        val verticals = thinVerticals.filter { v ->
            v.height in 0.9f..3.1f && !touchesBlob(v, strokes)
        }
        for (i in verticals.indices) {
            for (j in i + 1 until verticals.size) {
                val a = verticals[i]
                val b = verticals[j]
                val hi = maxOf(a.height, b.height)
                val lo = minOf(a.height, b.height)
                if (lo < 0.8f * hi || lo < 1.0f) continue
                val gap = abs(a.centerX - b.centerX)
                if (gap < 0.18f || gap > 1.05f) continue
                val ov = minOf(a.maxY, b.maxY) - maxOf(a.minY, b.minY)
                if (ov < 0.55f * lo) continue
                val x0 = minOf(a.minX, b.minX) - 0.4f
                val x1 = maxOf(a.maxX, b.maxX) + 0.4f
                val y0 = minOf(a.minY, b.minY) - 0.35f
                val y1 = maxOf(a.maxY, b.maxY) + 0.35f
                val intruders = strokes.filter { s ->
                    s !== a && s !== b && bboxOverlaps(s, x0, y0, x1, y1)
                }
                // Solo se toleran pequeñas barras horizontales (travesaños del sostenido)
                if (intruders.any { !(it.height <= 0.4f && it.width <= 1.4f) }) continue
                val offset = abs(a.centerY - b.centerY)
                val alter = if (offset >= 0.35f && gap >= 0.35f) 0 else 1
                val x = (minOf(a.minX, b.minX) + maxOf(a.maxX, b.maxX)) / 2f
                return AccidentalMatch(alter, x, listOf(a, b) + intruders)
            }
        }
        // --- Bemol: vertical fina con lazada pequeña abajo a la derecha
        for (v in thinVerticals.filter { it.height in 1.0f..3.2f }.sortedByDescending { it.height }) {
            // Si hay una cabeza de nota a la izquierda de la plica, es una nota con plica.
            val hasHeadLeft = strokes.any { s ->
                s !== v && isHeadShape(s.width, s.height) &&
                    s.centerX < v.centerX - 0.05f && s.centerY <= v.centerY + 0.15f &&
                    s.maxX >= v.centerX - 0.45f
            }
            if (hasHeadLeft) continue
            val loop = strokes.filter { s ->
                s !== v && isCompactLoop(s) &&
                    s.centerX > v.centerX + 0.12f && s.centerX <= v.centerX + 1.35f &&
                    s.minX <= v.centerX + 0.45f &&
                    s.centerY >= v.centerY - 0.05f && s.centerY <= v.maxY + 0.4f &&
                    s.minY >= v.centerY - 0.75f
            }.minByOrNull { abs(it.centerX - v.centerX) + abs(it.centerY - v.maxY) }
            if (loop != null) {
                return AccidentalMatch(-1, v.centerX, listOf(v, loop))
            }
        }
        return null
    }

    // ------------------------------------------------------------------ geometría

    private fun isThinVertical(s: Stroke): Boolean =
        s.height >= 0.9f && s.width <= 0.55f && s.length <= 1.35f * s.height + 0.3f

    private fun touchesBlob(v: Stroke, strokes: List<Stroke>): Boolean =
        strokes.any { s ->
            s !== v && isHeadShape(s.width, s.height) &&
                s.length >= 1.2f * hypot(s.width, s.height) &&
                bboxOverlaps(s, v.minX - 0.2f, v.minY - 0.2f, v.maxX + 0.2f, v.maxY + 0.2f)
        }

    private fun isTinyDot(s: Stroke): Boolean =
        s.width <= 0.55f && s.height <= 0.55f && s.length <= 2.8f

    private fun isCompactLoop(s: Stroke): Boolean =
        s.width in 0.25f..1.45f && s.height in 0.25f..1.45f &&
            !isThinVertical(s) && s.length >= 1.0f * (s.width + s.height) * 0.75f

    private fun bboxOverlaps(s: Stroke, x0: Float, y0: Float, x1: Float, y1: Float): Boolean =
        s.maxX >= x0 && s.minX <= x1 && s.maxY >= y0 && s.minY <= y1

    @Suppress("unused")
    private fun dist(a: StrokePoint, b: StrokePoint) = hypot(a.x - b.x, a.y - b.y)
}

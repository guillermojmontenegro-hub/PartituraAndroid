package com.guillermomontenegro.cleftone.core.engrave

import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.ElementRef
import com.guillermomontenegro.cleftone.core.model.EffectiveAttributes
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreElement
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import kotlin.math.floor

enum class TextAlign { LEFT, CENTER, RIGHT }

/** Primitiva de dibujo en coordenadas de espacio de pentagrama (1 unidad = 1 espacio). */
sealed interface Prim {
    data class StaffLines(val x: Float, val yTop: Float, val width: Float) : Prim
    data class Rect(val x: Float, val y: Float, val w: Float, val h: Float) : Prim
    data class Stroke(val x1: Float, val y1: Float, val x2: Float, val y2: Float, val width: Float) : Prim
    data class Glyph(val glyph: GlyphInfo, val x: Float, val y: Float) : Prim
    data class Text(
        val text: String,
        val x: Float,
        val y: Float,
        val size: Float,
        val align: TextAlign = TextAlign.LEFT,
        val bold: Boolean = false,
        val muted: Boolean = false
    ) : Prim

    /** Curva bézier cúbica (ligaduras). [cx1]/[cy1] y [cx2]/[cy2] son los controles. */
    data class Curve(
        val x1: Float,
        val y1: Float,
        val cx1: Float,
        val cy1: Float,
        val cx2: Float,
        val cy2: Float,
        val x2: Float,
        val y2: Float,
        val width: Float = 0.11f
    ) : Prim
}

data class HitTarget(
    val ref: ElementRef,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    /** true si el elemento es una nota/acorde y por tanto se puede tocar y arrastrar. */
    val draggable: Boolean = false
) {
    val centerX: Float get() = x + w / 2f
    val centerY: Float get() = y + h / 2f
}

data class MeasureBox(
    val part: Int,
    val measureIndex: Int,
    val x0: Float,
    val x1: Float,
    val contentX0: Float,
    val contentX1: Float,
    val staffTop: Float,
    val ticksPerMeasure: Int,
    val clefBottomDiatonic: Int,
    val key: KeySignature
)

data class SystemBox(val top: Float, val bottom: Float)

data class ScoreLayout(
    val pageWidth: Float,
    val height: Float,
    val prims: List<Prim>,
    val hits: List<HitTarget>,
    val measureBoxes: List<MeasureBox>,
    val systems: List<SystemBox>
) {
    /** Elemento más cercano a un punto (en espacios de pentagrama), o null si está lejos. */
    fun hitAt(x: Float, y: Float, radius: Float = 1.4f): HitTarget? {
        var best: HitTarget? = null
        var bestD = Float.MAX_VALUE
        for (h in hits) {
            val dx = maxOf(h.x - x, 0f, x - (h.x + h.w))
            val dy = maxOf(h.y - y, 0f, y - (h.y + h.h))
            val outside = kotlin.math.hypot(dx, dy)
            val d = outside + 0.02f * kotlin.math.hypot(x - h.centerX, y - h.centerY)
            if (d < bestD) {
                bestD = d
                best = h
            }
        }
        return if (bestD <= radius) best else null
    }

    fun hitFor(ref: ElementRef): HitTarget? = hits.firstOrNull { it.ref == ref }

    /** Busca el compás de una parte cuya zona horizontal contiene [x] en el sistema de [y]. */
    fun measureAt(part: Int, x: Float, y: Float): MeasureBox? {
        val candidates = measureBoxes.filter { it.part == part }
        if (candidates.isEmpty()) return null
        // elegir la fila de pentagrama cuya banda vertical contiene y
        val row = candidates.minByOrNull { kotlin.math.abs((it.staffTop + 2f) - y) } ?: return null
        val staffTop = row.staffTop
        val inRow = candidates.filter { it.staffTop == staffTop }
        return inRow.firstOrNull { x >= it.x0 && x <= it.x1 }
            ?: inRow.minByOrNull { if (x < it.x0) it.x0 - x else x - it.x1 }
    }

    /**
     * Igual que [measureAt] pero sin fijar parte: elige la fila de pentagrama más cercana
     * a [y] y, dentro de ella, el compás que contiene [x]. Se usa para apuntar lápiz y
     * toques en partituras con varias líneas (una fila por parte).
     */
    fun measureAtNearest(x: Float, y: Float): MeasureBox? {
        if (measureBoxes.isEmpty()) return null
        val row = measureBoxes.minByOrNull { kotlin.math.abs((it.staffTop + 2f) - y) } ?: return null
        val inRow = measureBoxes.filter { it.staffTop == row.staffTop }
        return inRow.firstOrNull { x >= it.x0 && x <= it.x1 }
            ?: inRow.minByOrNull { if (x < it.x0) it.x0 - x else x - it.x1 }
    }
}

object ScoreLayoutEngine {
    const val STAFF_HEIGHT = 4f
    private const val KEY_ITEM = 1.05f
    private const val PAD_LEFT = 1.2f
    private const val PAD_RIGHT = 1.0f
    private const val ELEM_SPACE = 1.35f
    private const val MIN_CONTENT = 2.4f

    data class Params(
        val pageWidth: Float,
        val showHeader: Boolean = false,
        val topPadding: Float = 1.5f,
        val leftMargin: Float = 0.7f,
        val rightMargin: Float = 0.7f,
        val staffGap: Float = 7f,
        val systemGap: Float = 6.5f,
        val minMeasureContent: Float = MIN_CONTENT
    )

    private class Prefix(
        val clefX: Float?,
        val keyX: Float?,
        val timeX: Float?,
        val key: KeySignature,
        val time: TimeSignature,
        val total: Float
    )

    private fun digitGlyph(d: Char): GlyphInfo = when (d) {
        '0' -> GlyphMetrics.TIME_0; '1' -> GlyphMetrics.TIME_1; '2' -> GlyphMetrics.TIME_2
        '3' -> GlyphMetrics.TIME_3; '4' -> GlyphMetrics.TIME_4; '5' -> GlyphMetrics.TIME_5
        '6' -> GlyphMetrics.TIME_6; '7' -> GlyphMetrics.TIME_7; '8' -> GlyphMetrics.TIME_8
        else -> GlyphMetrics.TIME_9
    }

    private fun digitsWidth(text: String): Float = text.sumOf { (digitGlyph(it).width + 0.26f).toDouble() }.toFloat()

    private fun timeWidth(ts: TimeSignature): Float =
        maxOf(digitsWidth(ts.numerator.toString()), digitsWidth(ts.denominator.toString()))

    private fun keyWidth(key: KeySignature): Float = if (key.count == 0) 0f else key.count * KEY_ITEM + 0.35f

    private const val CLEF_ADVANCE = 3.35f

    private fun clefOriginYUp(clef: Clef): Float = when (clef) {
        Clef.TREBLE -> 1f
        Clef.BASS -> 3f
        Clef.ALTO -> 2f
        Clef.TENOR -> 3f
    }

    private fun clefGlyph(clef: Clef): GlyphInfo = when (clef) {
        Clef.TREBLE -> GlyphMetrics.G_CLEF
        Clef.BASS -> GlyphMetrics.F_CLEF
        Clef.ALTO, Clef.TENOR -> GlyphMetrics.C_CLEF
    }

    private fun restGlyph(t: NoteType): GlyphInfo = when (t) {
        NoteType.BREVE, NoteType.WHOLE -> GlyphMetrics.REST_WHOLE
        NoteType.HALF -> GlyphMetrics.REST_HALF
        NoteType.QUARTER -> GlyphMetrics.REST_QUARTER
        NoteType.EIGHTH -> GlyphMetrics.REST_8
        NoteType.SIXTEENTH -> GlyphMetrics.REST_16
        NoteType.THIRTY_SECOND -> GlyphMetrics.REST_32
    }

    private fun restOriginYUp(t: NoteType): Float = when (t) {
        NoteType.BREVE, NoteType.WHOLE -> 3f
        else -> 2f
    }

    private fun accidentalGlyph(alter: Int): GlyphInfo = when (alter) {
        2 -> GlyphMetrics.ACC_DOUBLE_SHARP
        1 -> GlyphMetrics.ACC_SHARP
        -2 -> GlyphMetrics.ACC_DOUBLE_FLAT
        -1 -> GlyphMetrics.ACC_FLAT
        else -> GlyphMetrics.ACC_NATURAL
    }

    private class Ctx(val prims: MutableList<Prim>, val hits: MutableList<HitTarget>) {
        fun glyph(g: GlyphInfo, x: Float, y: Float) {
            prims.add(Prim.Glyph(g, x, y))
        }
        fun rect(x: Float, y: Float, w: Float, h: Float) {
            prims.add(Prim.Rect(x, y, w, h))
        }
        fun stroke(x1: Float, y1: Float, x2: Float, y2: Float, w: Float) {
            prims.add(Prim.Stroke(x1, y1, x2, y2, w))
        }
    }

    fun layout(score: Score, params: Params): ScoreLayout {
        val prims = ArrayList<Prim>()
        val hits = ArrayList<HitTarget>()
        val measureBoxes = ArrayList<MeasureBox>()
        val systemBoxes = ArrayList<SystemBox>()
        val parts = score.parts
        val measureCount = parts.maxOfOrNull { it.measures.size } ?: 0

        if (parts.isEmpty() || measureCount == 0) {
            return ScoreLayout(params.pageWidth, params.topPadding + 1f, prims, hits, measureBoxes, systemBoxes)
        }
        val partCount = parts.size

        // Atributos efectivos por parte y compás
        val attrsByPart: List<List<EffectiveAttributes>> = parts.map { p ->
            val base = p.effectiveAttributes()
            val fallback = base.lastOrNull() ?: EffectiveAttributes(TimeSignature.COMMON, KeySignature(0), p.clef)
            List(measureCount) { mi -> base.getOrNull(mi) ?: fallback }
        }
        val refKey = attrsByPart[0].map { it.keySignature }
        val refTime = attrsByPart[0].map { it.timeSignature }

        fun timeChanged(mi: Int) = mi > 0 && attrsByPart.any { it[mi].timeSignature != it[mi - 1].timeSignature }
        fun keyChanged(mi: Int) = mi > 0 && attrsByPart.any { it[mi].keySignature != it[mi - 1].keySignature }
        fun clefChanged(mi: Int) = mi > 0 && attrsByPart.any { it[mi].clef != it[mi - 1].clef }

        // ---- Cabecera
        var contentTop = params.topPadding + 2.2f
        if (params.showHeader) {
            prims.add(Prim.Text(score.title, params.pageWidth / 2f, params.topPadding + 3.2f, 2.7f, TextAlign.CENTER, bold = true))
            if (score.composer.isNotBlank()) {
                prims.add(Prim.Text(score.composer, params.pageWidth - params.rightMargin, params.topPadding + 5.7f, 1.7f, TextAlign.RIGHT, muted = true))
            }
            contentTop = params.topPadding + 8.6f
        }

        // ---- Anchos mínimos por compás
        val minWidths = FloatArray(measureCount)
        for (mi in 0 until measureCount) {
            val n = parts.maxOf { p -> p.measures.getOrNull(mi)?.elements?.size ?: 0 }
            val content = maxOf(params.minMeasureContent, n * ELEM_SPACE)
            var w = PAD_LEFT + PAD_RIGHT + content
            if (mi > 0) {
                if (clefChanged(mi)) w += CLEF_ADVANCE
                if (keyChanged(mi)) w += keyWidth(refKey[mi])
                if (timeChanged(mi)) w += timeWidth(refTime[mi]) + 0.7f
            }
            minWidths[mi] = w
        }

        // ---- Reparto en sistemas
        val available = params.pageWidth - params.leftMargin - params.rightMargin
        val systems = ArrayList<MutableList<Int>>()
        var current = ArrayList<Int>()
        var used = 0f
        for (mi in 0 until measureCount) {
            val startExtra = if (current.isEmpty()) CLEF_ADVANCE + keyWidth(refKey[mi]) + timeWidth(refTime[mi]) + 0.7f else 0f
            val needed = minWidths[mi] + startExtra
            if (current.isNotEmpty() && used + needed > available + 0.01f) {
                systems.add(current)
                current = ArrayList()
                used = 0f
            }
            val add = if (current.isEmpty()) needed else minWidths[mi]
            current.add(mi)
            used += add
        }
        if (current.isNotEmpty()) systems.add(current)

        val ctx = Ctx(prims, hits)
        val contentEndX = params.pageWidth - params.rightMargin
        var sysTop = contentTop

        for (sys in systems) {
            val firstMi = sys.first()
            val prefixFirst = CLEF_ADVANCE + keyWidth(refKey[firstMi]) + timeWidth(refTime[firstMi]) + 0.7f
            val sumMin = sys.sumOf { minWidths[it].toDouble() }.toFloat()
            // El prefijo (clave+armadura+compás) del primer compás se reserva aparte;
            // el resto del ancho disponible se reparte de forma proporcional entre los compases.
            val measureAvail = available - prefixFirst
            val scale = if (sumMin <= 0f) 1f else (measureAvail / sumMin).coerceIn(0.9f, 1.8f)

            val below = FloatArray(partCount) { p ->
                if (parts[p].hairpins.any { it.start.measure <= sys.last() && it.end.measure >= firstMi }) 1.6f else 0f
            }
            var nextTop = sysTop
            val staffTops = FloatArray(partCount) { p ->
                var clearance = 0f
                for (mi in sys) {
                    val bottom = attrsByPart[p][mi].clef.bottomLineDiatonic
                    for (el in parts[p].measures.getOrNull(mi)?.elements.orEmpty()) {
                        if (el.marks.isEmpty()) continue
                        clearance = maxOf(clearance, placeMarks(el, bottom))
                    }
                }
                val top = nextTop + (clearance - 2f).coerceAtLeast(0f)
                nextTop = top + STAFF_HEIGHT + below[p] + params.staffGap
                top
            }
            val sysBottom = staffTops.last() + STAFF_HEIGHT
            // Incluye la reserva de signos en el inicio de página del PDF.
            systemBoxes.add(SystemBox(sysTop, sysBottom + below.last()))

            // Líneas de pentagrama
            val lineX = params.leftMargin
            // Línea de sistema (conecta los pentagramas al inicio)
            ctx.rect(lineX - 0.08f, staffTops.first(), 0.16f, sysBottom - staffTops.first())

            var cursor = params.leftMargin
            for ((posInSys, mi) in sys.withIndex()) {
                val isStart = posInSys == 0
                val w = (if (isStart) prefixFirst else 0f) + minWidths[mi] * scale
                val x0 = cursor
                val x1 = x0 + w

                val needClef = isStart || clefChanged(mi)
                val needKey = isStart || keyChanged(mi)
                val needTime = isStart || timeChanged(mi)
                val pxKey = refKey[mi]
                val pxTime = refTime[mi]
                var px = x0 + 0.15f
                val clefX = if (needClef) { val v = px; px += CLEF_ADVANCE; v } else null
                val keyX = if (needKey) { val v = px; px += keyWidth(pxKey); v } else null
                val timeX = if (needTime) { val v = px; px += timeWidth(pxTime) + 0.7f; v } else null
                val prefixWidth = px - x0

                for (p in 0 until partCount) {
                    val staffTop = staffTops[p]
                    val attrs = attrsByPart[p][mi]
                    if (clefX != null) {
                        drawClef(ctx, attrs.clef, clefX, staffTop)
                    }
                    if (keyX != null) {
                        drawKeySignature(ctx, attrs.keySignature, keyX, staffTop)
                    }
                    if (timeX != null) {
                        drawTimeSignature(ctx, attrs.timeSignature, timeX, staffTop)
                    }
                }

                // Zona de contenido
                val contentX0 = x0 + prefixWidth + PAD_LEFT * scale
                // Si el prefijo se dibuja en mitad del sistema, se suma al ancho ya reservado en minWidths
                val contentX1 = x1 - PAD_RIGHT * scale
                val tickCount = refTime[mi].ticksPerMeasure

                for (p in 0 until partCount) {
                    val staffTop = staffTops[p]
                    val attrs = attrsByPart[p][mi]
                    val elements = parts[p].measures.getOrNull(mi)?.elements.orEmpty()
                    measureBoxes.add(
                        MeasureBox(
                            part = p, measureIndex = mi, x0 = x0, x1 = x1,
                            contentX0 = contentX0, contentX1 = contentX1,
                            staffTop = staffTop, ticksPerMeasure = tickCount,
                            clefBottomDiatonic = attrs.clef.bottomLineDiatonic, key = attrs.keySignature
                        )
                    )
                    drawMeasureElements(
                        ctx, p, mi, elements, staffTop, contentX0, contentX1, tickCount,
                        attrs, parts[p], scale
                    )
                }

                // Barra de compás
                val isLastMeasureOfPiece = mi == measureCount - 1
                for (p in 0 until partCount) {
                    val staffTop = staffTops[p]
                    if (isLastMeasureOfPiece) {
                        // barra final: fina + gruesa
                        ctx.rect(x1 - 0.62f, staffTop, 0.16f, STAFF_HEIGHT)
                        ctx.rect(x1 - 0.42f, staffTop, 0.42f, STAFF_HEIGHT)
                    } else {
                        ctx.rect(x1 - 0.08f, staffTop, 0.16f, STAFF_HEIGHT)
                    }
                }
                cursor = x1
            }
            // Las líneas del pentagrama terminan en la última barra del sistema
            // (un último sistema con pocos compases no se estira hasta el borde).
            val lineW = cursor - lineX
            for (p in 0 until partCount) {
                prims.add(Prim.StaffLines(lineX, staffTops[p], lineW))
            }
            sysTop = sysBottom + below.last() + params.systemGap
        }

        // ---- Ligaduras: curvas bézier entre figuras ligadas (pasada final sobre las cajas)
        addTieCurves(prims, score, measureBoxes, parts)
        addRanges(score, measureBoxes, hits, prims)

        val height = sysTop - params.systemGap + 1.5f
        return ScoreLayout(
            pageWidth = params.pageWidth,
            height = height,
            prims = prims,
            hits = hits,
            measureBoxes = measureBoxes,
            systems = systemBoxes
        )
    }

    private fun addRanges(
        score: Score, boxes: List<MeasureBox>, hits: List<HitTarget>, prims: MutableList<Prim>
    ) {
        val byRef = hits.associateBy { it.ref }
        for ((pi, part) in score.parts.withIndex()) {
            val rows = boxes.filter { it.part == pi }.groupBy { it.staffTop }.values
            fun segments(start: Int, end: Int) = rows.mapNotNull { row ->
                val covered = row.filter { it.measureIndex in start..end }
                if (covered.isEmpty()) null else covered.first() to covered.last()
            }
            fun xAt(box: MeasureBox, tick: Int) = box.contentX0 +
                (box.contentX1 - box.contentX0) * (tick.toFloat() / box.ticksPerMeasure).coerceIn(0f, 1f)
            for (h in part.hairpins) {
                if (h.start.measure !in part.measures.indices || h.end.measure !in part.measures.indices) continue
                for ((first, last) in segments(h.start.measure, h.end.measure)) {
                    val x0 = if (first.measureIndex == h.start.measure) xAt(first, h.start.tick) else first.contentX0
                    val x1 = if (last.measureIndex == h.end.measure) xAt(last, h.end.tick) else last.x1 - 0.2f
                    if (x1 <= x0) continue
                    val y = first.staffTop + STAFF_HEIGHT + 0.9f
                    val a = if (h.crescendo) (if (first.measureIndex == h.start.measure) 0f else 0.35f) else 0.6f
                    val b = if (!h.crescendo) (if (last.measureIndex == h.end.measure) 0f else 0.35f) else 0.6f
                    prims.add(Prim.Stroke(x0, y - a, x1, y - b, 0.12f))
                    prims.add(Prim.Stroke(x0, y + a, x1, y + b, 0.12f))
                }
            }
            for ((start, end) in ScoreOps.slurRanges(part, pi)) {
                val origin = byRef[start] ?: continue
                val target = byRef[end] ?: continue
                for ((first, last) in segments(start.measure, end.measure)) {
                    val from = first.measureIndex == start.measure
                    val to = last.measureIndex == end.measure
                    val x0 = if (from) origin.centerX else first.contentX0
                    val x1 = if (to) target.centerX else last.x1 - 0.25f
                    if (x1 <= x0) continue
                    val y = first.staffTop - 0.45f
                    tieCurve(prims,
                        Triple(x0, if (from) minOf(y, origin.y - 0.35f) else y, -1f),
                        Triple(x1, if (to) minOf(y, target.y - 0.35f) else y, -1f))
                }
            }
        }
    }

    private fun drawClef(ctx: Ctx, clef: Clef, x: Float, staffTop: Float) {
        val glyph = clefGlyph(clef)
        val y = staffY(staffTop, clefOriginYUp(clef))
        ctx.glyph(glyph, x, y)
    }

    private fun drawKeySignature(ctx: Ctx, key: KeySignature, x: Float, staffTop: Float) {
        if (key.count == 0) return
        val glyph = if (key.fifths > 0) GlyphMetrics.ACC_SHARP else GlyphMetrics.ACC_FLAT
        val steps = key.stepsFromBottomLine
        for (i in steps.indices) {
            val yUp = steps[i] / 2f
            ctx.glyph(glyph, x + 0.1f + i * KEY_ITEM, staffY(staffTop, yUp))
        }
    }

    private fun drawTimeSignature(ctx: Ctx, ts: TimeSignature, x: Float, staffTop: Float) {
        val num = ts.numerator.toString()
        val den = ts.denominator.toString()
        val wNum = digitsWidth(num)
        val wDen = digitsWidth(den)
        val colW = maxOf(wNum, wDen)
        drawDigits(ctx, num, x + (colW - wNum) / 2f, staffY(staffTop, 3f))
        drawDigits(ctx, den, x + (colW - wDen) / 2f, staffY(staffTop, 1f))
    }

    private fun drawDigits(ctx: Ctx, text: String, x: Float, baselineY: Float) {
        var cx = x
        for (ch in text) {
            val g = digitGlyph(ch)
            ctx.glyph(g, cx - 0.1f, baselineY)
            cx += g.width + 0.26f
        }
    }

    /** Y de pantalla (hacia abajo) para una posición vertical [yUp] en espacios sobre la línea inferior. */
    private fun staffY(staffTop: Float, yUp: Float): Float = staffTop + (STAFF_HEIGHT - yUp)

    private fun drawMeasureElements(
        ctx: Ctx,
        partIdx: Int,
        measureIdx: Int,
        elements: List<ScoreElement>,
        staffTop: Float,
        contentX0: Float,
        contentX1: Float,
        ticks: Int,
        attrs: EffectiveAttributes,
        part: com.guillermomontenegro.cleftone.core.model.Part,
        scale: Float
    ) {
        val bottomDiatonic = attrs.clef.bottomLineDiatonic
        val key = attrs.keySignature
        val accState = HashMap<Int, Int>(8)
        var startTick = 0
        for ((elIdx, el) in elements.withIndex()) {
            val x = contentX0 + (startTick.toFloat() / ticks) * (contentX1 - contentX0)
            val ref = ElementRef(partIdx, measureIdx, elIdx)
            when (el) {
                is Rest -> drawRest(ctx, x, el.duration, staffTop, ref)
                is Note -> drawNoteGroup(ctx, x, listOf(el.pitch), el, staffTop, bottomDiatonic, key, accState, ref)
                is Chord -> drawNoteGroup(ctx, x, el.pitches, el, staffTop, bottomDiatonic, key, accState, ref)
            }
            startTick += el.ticks
        }
    }

    private fun drawRest(ctx: Ctx, x: Float, duration: Duration, staffTop: Float, ref: ElementRef) {
        val glyph = restGlyph(duration.type)
        val originX = x + 0.15f
        val originY = staffY(staffTop, restOriginYUp(duration.type))
        ctx.glyph(glyph, originX, originY)
        // puntillos
        val dots = duration.dots.coerceIn(0, 3)
        var dotX = originX + glyph.width + 0.3f
        repeat(dots) {
            ctx.glyph(GlyphMetrics.AUGMENTATION_DOT, dotX, staffY(staffTop, 2.5f))
            dotX += 0.55f
        }
        // El área de toque se ciñe al glifo para dejar libres los huecos del pentagrama
        // (tocar un hueco vacío inserta una figura en esa posición).
        val glyphTop = originY - glyph.ney - 0.15f
        val glyphBottom = originY - glyph.swy + 0.15f
        val left = minOf(x - 0.2f, originX + glyph.swx)
        val right = maxOf(dotX - 0.25f, originX + glyph.nex) + 0.25f
        val top = minOf(glyphTop, staffTop + 1.2f)
        val bottom = maxOf(glyphBottom, staffTop + 2.8f)
        ctx.hits.add(HitTarget(ref, left, top, right - left, bottom - top))
    }

    // La medición y el dibujo comparten los mismos límites de cabeza, plica y signos.
    private fun placeMarks(
        el: ScoreElement, bottom: Int, draw: (GlyphInfo, Float) -> Unit = { _, _ -> }
    ): Float {
        val pitches = when (el) {
            is Note -> listOf(el.pitch)
            is Chord -> el.pitches
            is Rest -> return 0f
        }
        val highest = (pitches.maxOf { it.diatonic } - bottom) / 2f
        val stemUp = el.duration.type !in listOf(NoteType.WHOLE, NoteType.BREVE) &&
            pitches.map { it.diatonic }.average() < bottom + 4
        var above = maxOf(0f, highest - STAFF_HEIGHT + if (stemUp) 3.7f else 0.8f)
        for (mark in el.marks.sortedBy { it.ordinal }) {
            val glyph = GlyphMetrics.mark(mark)
            above += 0.38f
            draw(glyph, above + glyph.swy)
            above += glyph.height
        }
        return above
    }

    private fun drawNoteGroup(
        ctx: Ctx,
        x: Float,
        rawPitches: List<Pitch>,
        el: ScoreElement,
        staffTop: Float,
        bottomDiatonic: Int,
        key: KeySignature,
        accState: MutableMap<Int, Int>,
        ref: ElementRef
    ) {
        val duration = el.duration
        val pitches = rawPitches.sortedBy { it.diatonic }
        val steps = pitches.map { it.diatonic - bottomDiatonic }
        val yUps = steps.map { it / 2f }
        val ys = yUps.map { staffY(staffTop, it) }

        val isWhole = duration.type == NoteType.WHOLE || duration.type == NoteType.BREVE
        val isHalf = duration.type == NoteType.HALF
        val headGlyph = when {
            isWhole -> GlyphMetrics.NOTEHEAD_WHOLE
            isHalf -> GlyphMetrics.NOTEHEAD_HALF
            else -> GlyphMetrics.NOTEHEAD_BLACK
        }
        val headWidth = headGlyph.nex - headGlyph.swx
        if (el.marks.isNotEmpty()) {
            placeMarks(el, bottomDiatonic) { glyph, offset ->
                ctx.glyph(glyph, x + (headWidth - glyph.width) / 2f - glyph.swx, staffTop - offset)
            }
        }

        // --- Alteraciones (a la izquierda de la cabeza)
        var accColRight = x - 0.25f
        var lastAccY = Float.NaN
        var anyAccidental = false
        for (i in pitches.indices) {
            val p = pitches[i]
            val stateKey = (p.step.ordinal shl 8) or (p.octave + 16)
            val expected = accState[stateKey] ?: key.alterFor(p.step)
            val y = ys[i]
            if (p.alter != expected) {
                accState[stateKey] = p.alter
                if (!lastAccY.isNaN() && kotlin.math.abs(y - lastAccY) < 1.1f) {
                    accColRight -= 1.0f
                }
                val g = accidentalGlyph(p.alter)
                ctx.glyph(g, accColRight - g.width + 0.1f, y)
                lastAccY = y
                anyAccidental = true
            }
        }

        // --- Líneas adicionales (según la posición en el pentagrama, independiente de la clave)
        for (i in yUps.indices) {
            val yUp = yUps[i]
            if (yUp < 0f) {
                val count = kotlin.math.floor(-yUp).toInt()
                for (k in 1..count) {
                    val ly = staffY(staffTop, -k.toFloat())
                    ctx.rect(x - 0.45f, ly - 0.08f, headWidth + 0.9f, 0.16f)
                }
            } else if (yUp > STAFF_HEIGHT) {
                val count = kotlin.math.floor(yUp).toInt() - STAFF_HEIGHT.toInt()
                for (k in 1..count) {
                    val ly = staffY(staffTop, STAFF_HEIGHT + k)
                    ctx.rect(x - 0.45f, ly - 0.08f, headWidth + 0.9f, 0.16f)
                }
            }
        }

        // --- Cabezas
        for (i in pitches.indices) {
            ctx.glyph(headGlyph, x, ys[i])
        }

        // --- Puntillos
        val dots = duration.dots.coerceIn(0, 3)
        if (dots > 0) {
            var dotX = x + headWidth + 0.3f
            val topStep = steps.last()
            val onLine = topStep % 2 == 0 // step par: la nota está sobre una línea
            val dotYUp = yUps.last() + if (onLine) 0.5f else 0f
            repeat(dots) {
                ctx.glyph(GlyphMetrics.AUGMENTATION_DOT, dotX, staffY(staffTop, dotYUp))
                dotX += 0.55f
            }
        }

        // --- Plica y corchetes
        run {
            if (!isWhole) {
                val avgYUp = yUps.average()
                val up = avgYUp < 2.0
                val topYUp = yUps.maxOrNull() ?: 0f
                val bottomYUp = yUps.minOrNull() ?: 0f
                val flagCount = when (duration.type) {
                    NoteType.EIGHTH -> 1
                    NoteType.SIXTEENTH -> 2
                    NoteType.THIRTY_SECOND -> 3
                    else -> 0
                }
                if (up) {
                    val stemX = x + headWidth
                    val baseYUp = bottomYUp + 0.168f
                    val tipYUp = maxOf(topYUp + 0.168f + 3.5f, 2.0f)
                    ctx.stroke(stemX, staffY(staffTop, baseYUp), stemX, staffY(staffTop, tipYUp), 0.12f)
                    if (flagCount > 0) {
                        val g = when (flagCount) {
                            1 -> GlyphMetrics.FLAG_8_UP
                            2 -> GlyphMetrics.FLAG_16_UP
                            else -> GlyphMetrics.FLAG_32_UP
                        }
                        ctx.glyph(g, stemX, staffY(staffTop, tipYUp - g.anchorY))
                    }
                } else {
                    val stemX = x
                    val baseYUp = topYUp - 0.168f
                    val tipYUp = minOf(bottomYUp - 0.168f - 3.5f, 2.0f)
                    ctx.stroke(stemX, staffY(staffTop, baseYUp), stemX, staffY(staffTop, tipYUp), 0.12f)
                    if (flagCount > 0) {
                        val g = when (flagCount) {
                            1 -> GlyphMetrics.FLAG_8_DOWN
                            2 -> GlyphMetrics.FLAG_16_DOWN
                            else -> GlyphMetrics.FLAG_32_DOWN
                        }
                        ctx.glyph(g, stemX, staffY(staffTop, tipYUp - g.anchorY))
                    }
                }
            }
        }

        // --- Zona sensible para tocar el elemento
        val minY = ys.minOrNull() ?: staffTop
        val maxY = ys.maxOrNull() ?: (staffTop + STAFF_HEIGHT)
        val top = maxOf(staffTop - 1.2f, minOf(minY, staffTop + 0.6f) - 1.0f)
        val bottom = minOf(staffTop + STAFF_HEIGHT + 1.2f, maxOf(maxY, staffTop + 3.4f) + 1.0f)
        val left = if (anyAccidental) accColRight - 1.1f else x - 0.5f
        val right = maxOf(
            x + headWidth + 0.9f + dots * 0.5f,
            x + headWidth + 2.0f // deja sitio a la plica y corchete
        )
        ctx.hits.add(HitTarget(ref, left, top, right - left, maxOf(1.6f, bottom - top), draggable = true))
    }

    // ---- Ligaduras ----

    private enum class TieSide { SOURCE, TARGET }

    /**
     * Ancla de una ligadura para una altura concreta ([diatonic]) sobre la cabeza de la figura
     * [index]: x fuera del borde de la cabeza (derecho en la fuente, izquierdo en el destino) y
     * y desplazada desde el centro de la cabeza hacia el lado de la curva (el opuesto a la
     * plica: notas bajas → abajo, notas altas → arriba), para que la curva no atraviese la
     * cabeza. Devuelve (x, y, dir) con dir +1 si la curva va por abajo y -1 si va por arriba
     * (coordenadas de pantalla, y creciente hacia abajo).
     */
    private fun tieAnchor(
        box: MeasureBox,
        elements: List<ScoreElement>,
        index: Int,
        side: TieSide,
        diatonic: Int
    ): Triple<Float, Float, Float>? {
        val el = elements.getOrNull(index) ?: return null
        if (el is Rest) return null
        var startTick = 0
        for (i in 0 until index) startTick += elements[i].ticks
        val span = box.contentX1 - box.contentX0
        val x = box.contentX0 + (startTick.toFloat() / box.ticksPerMeasure) * span
        val yUp = (diatonic - box.clefBottomDiatonic) / 2f
        val headGlyph = when (el.duration.type) {
            NoteType.BREVE, NoteType.WHOLE -> GlyphMetrics.NOTEHEAD_WHOLE
            NoteType.HALF -> GlyphMetrics.NOTEHEAD_HALF
            else -> GlyphMetrics.NOTEHEAD_BLACK
        }
        val headW = headGlyph.nex - headGlyph.swx
        // Lado opuesto a la plica (misma regla que drawNoteGroup: plica arriba si yUp < 2).
        val dir = if (yUp < 2f) 1f else -1f
        val ax = if (side == TieSide.SOURCE) x + headW + 0.12f else x - 0.12f
        // La cabeza mide ±0.5 espacios; el ancla queda 0.42 por fuera del centro, en el
        // borde de la cabeza y no en su eje.
        val ay = staffY(box.staffTop, yUp) + dir * 0.42f
        return Triple(ax, ay, dir)
    }

    /**
     * Pares de alturas (diatónica origen, diatónica destino) a ligar: una curva por cada
     * altura COMÚN a ambas figuras (en un acorde, cada voz ligada lleva su propia curva, no
     * solo la más aguda). Si no comparten ninguna altura, un único par con las alturas más
     * cercanas, para no perder la ligadura marcada por el usuario.
     */
    private fun tiePitchPairs(src: ScoreElement, tgt: ScoreElement): List<Pair<Int, Int>> {
        fun diatonics(el: ScoreElement): List<Int> = when (el) {
            is Note -> listOf(el.pitch.diatonic)
            is Chord -> el.pitches.map { it.diatonic }
            is Rest -> emptyList()
        }
        val s = diatonics(src).sorted()
        val t = diatonics(tgt).sorted()
        if (s.isEmpty() || t.isEmpty()) return emptyList()
        val common = s.filter { it in t }
        if (common.isNotEmpty()) return common.map { it to it }
        val best = s.flatMap { sd -> t.map { td -> Triple(sd, td, kotlin.math.abs(sd - td)) } }
            .minByOrNull { it.third } ?: return emptyList()
        return listOf(best.first to best.second)
    }

    /** Dibuja una curva de ligadura entre dos anclas (cada una con su propio lado). */
    private fun tieCurve(prims: MutableList<Prim>, src: Triple<Float, Float, Float>, tgt: Triple<Float, Float, Float>) {
        val dx = tgt.first - src.first
        val dist = kotlin.math.abs(dx)
        val bulge = (0.4f + dist * 0.09f).coerceIn(0.4f, 1.3f)
        prims.add(
            Prim.Curve(
                src.first, src.second,
                src.first + dx * 0.35f, src.second + src.third * bulge,
                tgt.first - dx * 0.35f, tgt.second + tgt.third * bulge,
                tgt.first, tgt.second
            )
        )
    }

    /**
     * Media de la ligadura que cruza un salto de sistema: arco corto desde el ancla hasta la
     * barra del borde del sistema ([toX] queda DENTRO del compás, junto a la barra).
     */
    private fun tieStub(prims: MutableList<Prim>, anchor: Triple<Float, Float, Float>, toX: Float) {
        val dx = toX - anchor.first
        val bulge = minOf(0.38f, maxOf(0.15f, kotlin.math.abs(dx) * 0.22f))
        prims.add(
            Prim.Curve(
                anchor.first, anchor.second,
                anchor.first + dx * 0.35f, anchor.second + anchor.third * bulge,
                toX - dx * 0.35f, anchor.second + anchor.third * bulge,
                toX, anchor.second
            )
        )
    }

    /**
     * Pasada final: por cada figura con [Note.tieToNext]/[Chord.tieToNext] genera la(s) curva(s)
     * de ligadura hacia su siguiente nota adyacente (una por altura común; cruza barreras de
     * compás). Si ambas cajas quedan en el mismo sistema se traza una curva completa; si hay
     * salto de sistema, dos mitades (una en cada barra).
     */
    private fun addTieCurves(
        prims: MutableList<Prim>,
        score: Score,
        measureBoxes: List<MeasureBox>,
        parts: List<com.guillermomontenegro.cleftone.core.model.Part>
    ) {
        for ((p, part) in parts.withIndex()) {
            part.measures.forEachIndexed { mi, measure ->
                measure.elements.forEachIndexed { idx, el ->
                    val isTied = (el is Note && el.tieToNext) || (el is Chord && el.tieToNext)
                    if (!isTied) return@forEachIndexed
                    val target = ScoreOps.nextNoteRef(score, ElementRef(p, mi, idx)) ?: return@forEachIndexed
                    val srcBox = measureBoxes.firstOrNull { it.part == p && it.measureIndex == mi } ?: return@forEachIndexed
                    val tgtBox = measureBoxes.firstOrNull { it.part == p && it.measureIndex == target.measure } ?: return@forEachIndexed
                    val tgtElements = parts[target.part].measures.getOrNull(target.measure)?.elements ?: return@forEachIndexed
                    val tgtEl = tgtElements.getOrNull(target.index) ?: return@forEachIndexed
                    for ((srcDiatonic, tgtDiatonic) in tiePitchPairs(el, tgtEl)) {
                        val src = tieAnchor(srcBox, measure.elements, idx, TieSide.SOURCE, srcDiatonic) ?: continue
                        val tgt = tieAnchor(tgtBox, tgtElements, target.index, TieSide.TARGET, tgtDiatonic) ?: continue
                        if (srcBox.staffTop == tgtBox.staffTop) {
                            tieCurve(prims, src, tgt)
                        } else {
                            // Salto de sistema: mitades dentro de cada barra, junto al borde.
                            tieStub(prims, src, srcBox.x1 - 0.05f)
                            tieStub(prims, tgt, tgtBox.x0 + 0.15f)
                        }
                    }
                }
            }
        }
    }
}

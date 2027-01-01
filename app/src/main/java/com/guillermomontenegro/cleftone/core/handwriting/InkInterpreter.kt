package com.guillermomontenegro.cleftone.core.handwriting

import com.guillermomontenegro.cleftone.core.engrave.MeasureBox
import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.ElementRef
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.ScoreElement

/**
 * Convierte los trazos del lápiz en notación e inserta el resultado en la partitura.
 *
 * - Agrupa los trazos por símbolo ([StrokeGrouper]).
 * - Reconoce cada grupo ([HandwritingRecognizer]).
 * - Notas y silencios se ubican por su X, cuantizada a semicorchea, sin pisar otras figuras.
 * - Un accidente reconocido queda "pendiente" y se aplica a la siguiente nota dibujada.
 */
object InkInterpreter {

    const val QUANTUM_TICKS = 120 // semicorchea

    data class Result(
        val score: Score,
        val ref: ElementRef?,
        val message: String,
        val pendingAlter: Int?,
        val inserted: Boolean,
        /** Arcos de ligadura reconocidos en el lote: rangos [x0, x1] en coordenadas del pentagrama. */
        val ties: List<Pair<Float, Float>> = emptyList()
    )

    fun interpret(
        score: Score,
        strokes: List<Stroke>,
        box: MeasureBox,
        pendingAlter: Int?,
        strings: UserStrings = UserStrings.Spanish
    ): Result {
        if (strokes.isEmpty()) {
            return Result(score, null, strings.inkDrawOnStaff(), pendingAlter, false)
        }
        var current = score
        var ref: ElementRef? = null
        var pending = pendingAlter
        var pendingIsAccidental = pendingAlter != null
        var inserted = false
        val messages = ArrayList<String>()
        val ties = ArrayList<Pair<Float, Float>>()

        val groups = StrokeGrouper.group(strokes)
        for (g in groups) {
            val ctx = HandwritingRecognizer.Context(
                staffTop = box.staffTop,
                clefBottomDiatonic = box.clefBottomDiatonic,
                key = box.key,
                pendingAlter = pending
            )
            val symbols = HandwritingRecognizer.recognize(g, ctx)
            if (symbols.isEmpty()) {
                messages.add(strings.inkNotRecognized())
                pending = null
                pendingIsAccidental = false
                continue
            }
            for (sym in symbols) {
                when (sym) {
                    is HandwritingRecognizer.Symbol.Tie -> {
                        // La ligadura se resuelve al final del lote (ver applyTies): las figuras
                        // a las que une pueden dibujarse en grupos posteriores.
                        ties.add(sym.x0 to sym.x1)
                    }
                    is HandwritingRecognizer.Symbol.Accidental -> {
                        pending = sym.alter
                        pendingIsAccidental = true
                        messages.add(strings.inkAccidental(sym.alter))
                    }
                    is HandwritingRecognizer.Symbol.Rest -> {
                        pending = null
                        pendingIsAccidental = false
                        if (sym.duration.ticks > box.ticksPerMeasure) {
                            messages.add(strings.inkRestTooLong(sym.duration.type))
                            continue
                        }
                        val tick = tickAt(sym.x, box, sym.duration.ticks)
                        val (newScore, newRef) = place(current, box, tick, Rest(sym.duration, drawn = true))
                        if (newRef == null) {
                            messages.add(strings.inkRestNoSpace())
                            continue
                        }
                        current = newScore
                        ref = newRef
                        inserted = true
                        messages.add(strings.inkRestPlaced(sym.duration.type))
                    }
                    is HandwritingRecognizer.Symbol.Note -> {
                        // Si el accidente se acaba de reconocer en este mismo grupo, el reconocedor
                        // de la nota aún no lo conocía: se aplica aquí (idempotente si ya venía en ctx).
                        val pitch = if (pending != null) sym.pitch.copy(alter = pending) else sym.pitch
                        pending = null
                        pendingIsAccidental = false
                        if (sym.duration.ticks > box.ticksPerMeasure) {
                            messages.add(strings.inkNoteTooLong(sym.duration.type))
                            continue
                        }
                        val tick = tickAt(sym.x, box, sym.duration.ticks)
                        val (newScore, newRef) = place(current, box, tick, Note(sym.duration, pitch))
                        if (newRef == null) {
                            messages.add(strings.inkNoteNoSpace())
                            continue
                        }
                        current = newScore
                        ref = newRef
                        inserted = true
                        messages.add(strings.inkNotePlaced(sym.duration.type, pitch))
                    }
                }
            }
        }
        // Si la última figura dibujada fue una alteración, queda pendiente para la próxima nota.
        val keepPending = if (pendingIsAccidental) pending else null
        return Result(current, ref, messages.joinToString(" · "), keepPending, inserted, ties)
    }

    /**
     * Resuelve una ligadura dibujada como arco de [x0] a [x1] (coordenadas del pentagrama,
     * que cruzan compases) usando TODAS las cajas [boxes] de la parte (una por compás, en
     * cualquier orden): empareja las figuras ADYACENTES en el tiempo — la siguiente figura
     * del mismo compás o la primera del compás siguiente, según [ScoreOps.nextNoteRef] —
     * cuyo rango de ticks solapa el rango del arco ampliado con [QUANTUM_TICKS] a cada
     * lado, y activa la ligadura de cada una hacia la siguiente. Las figuras separadas por
     * silencios no se ligan.
     *
     * La x de cada figura es exactamente proporcional a su tick dentro de su compás (mismo
     * mapeo que el layout), así que el arco se convierte a ticks con el mapeo de CADA
     * compás; esto permite arcos que empiezan en el último compás y terminan en el primero
     * del siguiente, que una resolución por un único compás rechazaba.
     *
     * Devuelve la partitura y la referencia de la última figura alcanzada por la ligadura (para
     * seleccionar el resultado); si el arco no cubre dos figuras adyacentes, devuelve la
     * partitura original con referencia null.
     */
    fun applyTies(score: Score, boxes: List<MeasureBox>, x0: Float, x1: Float): Pair<Score, ElementRef?> {
        if (boxes.isEmpty()) return score to null
        val partIdx = boxes.first().part
        val part = score.parts.getOrNull(partIdx) ?: return score to null
        val xLo = minOf(x0, x1)
        val xHi = maxOf(x0, x1)
        // Figuras (nota/acorde) cubiertas por el arco, en orden temporal global. En cada
        // compás el arco se convierte a ticks con el mapeo de ESE compás y se cubre toda
        // figura cuyo rango [start, end) solapa el arco: el extremo izquierdo es estricto
        // (el arco debe empezar DENTRO de la figura origen, no en la nota anterior que
        // termina en la misma frontera) y el derecho se amplía QUANTUM_TICKS (el arco
        // puede terminar justo antes de la cabeza destino). Así el arco se acepta aunque
        // la x dibujada no coincida exactamente con la x cuantizada del layout.
        val covered = ArrayList<ElementRef>()
        for (box in boxes.sortedBy { it.measureIndex }) {
            val span = box.contentX1 - box.contentX0
            if (span <= 0f) continue
            val measure = part.measures.getOrNull(box.measureIndex) ?: continue
            fun tickOf(x: Float): Int = ((x - box.contentX0) / span * box.ticksPerMeasure).toInt()
            val tLo = tickOf(xLo)
            val tHi = tickOf(xHi) + QUANTUM_TICKS
            var t = 0
            for ((idx, e) in measure.elements.withIndex()) {
                if ((e is Note || e is Chord) && t + e.ticks > tLo && t < tHi) {
                    covered.add(ElementRef(partIdx, box.measureIndex, idx))
                }
                t += e.ticks
            }
        }
        if (covered.size < 2) return score to null
        var cur = score
        var lastRef: ElementRef? = null
        for (i in 0 until covered.size - 1) {
            val refA = covered[i]
            val refB = covered[i + 1]
            // Solo adyacentes en el tiempo: nextNoteRef cruza barreras y devuelve null si
            // hay un silencio entre medias.
            if (ScoreOps.nextNoteRef(cur, refA) != refB) continue
            val el = ScoreOps.elementAt(cur, refA)
            val alreadyTied = when (el) {
                is Note -> el.tieToNext
                is Chord -> el.tieToNext
                else -> false
            }
            if (!alreadyTied) {
                val (ns, _) = ScoreOps.toggleTie(cur, refA)
                cur = ns
            }
            lastRef = refB
        }
        return cur to lastRef
    }

    private fun place(score: Score, box: MeasureBox, tick: Int, element: ScoreElement): Pair<Score, ElementRef?> {
        val measure = score.parts.getOrNull(box.part)?.measures?.getOrNull(box.measureIndex)
            ?: return score to null
        val occupied = ScoreOps.timeline(measure).any {
            (it.element !is Rest || it.element.drawn) &&
                it.start < tick + element.ticks && it.start + it.element.ticks > tick
        }
        return if (occupied) score to null else ScoreOps.putElement(score, box.part, box.measureIndex, tick, element)
    }

    /**
     * Tick de inserción cuantizado a semicorchea. La figura se
     * mantiene dentro del compás: si se dibujó hacia el final, se desplaza al último hueco
     * donde cabe completa.
     */
    fun tickAt(x: Float, box: MeasureBox, durationTicks: Int = 0): Int {
        val span = box.contentX1 - box.contentX0
        val maxTick = maxOf(0, box.ticksPerMeasure - durationTicks)
        if (span <= 0f) return 0
        val frac = ((x - box.contentX0) / span).coerceIn(0f, 0.999f)
        val raw = frac * box.ticksPerMeasure
        val q = ((raw + QUANTUM_TICKS / 2f) / QUANTUM_TICKS).toInt() * QUANTUM_TICKS
        return q.coerceIn(0, maxTick)
    }
}

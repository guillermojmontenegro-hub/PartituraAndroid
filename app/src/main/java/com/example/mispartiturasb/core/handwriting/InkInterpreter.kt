package com.example.mispartiturasb.core.handwriting

import com.example.mispartiturasb.core.engrave.MeasureBox
import com.example.mispartiturasb.core.model.Chord
import com.example.mispartiturasb.core.model.Duration
import com.example.mispartiturasb.core.model.ElementRef
import com.example.mispartiturasb.core.model.Measure
import com.example.mispartiturasb.core.model.Note
import com.example.mispartiturasb.core.model.Rest
import com.example.mispartiturasb.core.model.Score
import com.example.mispartiturasb.core.model.ScoreOps

/**
 * Convierte los trazos del lápiz en notación e inserta el resultado en la partitura.
 *
 * - Agrupa los trazos por símbolo ([StrokeGrouper]).
 * - Reconoce cada grupo ([HandwritingRecognizer]).
 * - Las notas se añaden SIEMPRE después de la última nota/acorde del compás indicado por [box]:
 *   nunca se crean silencios en el medio (los silencios de relleno que quedan detrás se
 *   sustituyen por la figura nueva). Los silencios dibujados sí se colocan en la posición
 *   horizontal trazada, cuantizada a semicorchea.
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
        pendingAlter: Int?
    ): Result {
        if (strokes.isEmpty()) {
            return Result(score, null, "Dibuja una figura sobre el pentagrama", pendingAlter, false)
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
                messages.add("No reconocido. Prueba a dibujar más grande o más despacio.")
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
                        messages.add(accidentalMessage(sym.alter))
                    }
                    is HandwritingRecognizer.Symbol.Rest -> {
                        pending = null
                        pendingIsAccidental = false
                        if (sym.duration.ticks > box.ticksPerMeasure) {
                            messages.add("Un silencio de ${sym.duration.type.label.lowercase()} no cabe en este compás")
                            continue
                        }
                        val tick = tickAt(sym.x, box, sym.duration.ticks)
                        val (newScore, newRef) = ScoreOps.putElement(
                            current, box.part, box.measureIndex, tick, Rest(sym.duration)
                        )
                        current = newScore
                        if (newRef != null) {
                            ref = newRef
                            inserted = true
                        }
                        messages.add("Silencio de ${sym.duration.type.label.lowercase()}")
                    }
                    is HandwritingRecognizer.Symbol.Note -> {
                        // Si el accidente se acaba de reconocer en este mismo grupo, el reconocedor
                        // de la nota aún no lo conocía: se aplica aquí (idempotente si ya venía en ctx).
                        val pitch = if (pending != null) sym.pitch.copy(alter = pending) else sym.pitch
                        pending = null
                        pendingIsAccidental = false
                        if (sym.duration.ticks > box.ticksPerMeasure) {
                            messages.add("Una figura de ${sym.duration.type.label.lowercase()} no cabe en este compás")
                            continue
                        }
                        // La figura se añade después de la última nota del compás: así nunca se
                        // fragmentan los silencios de relleno ni aparecen silencios en el medio.
                        val measure = current.parts.getOrNull(box.part)?.measures?.getOrNull(box.measureIndex)
                        val tick = appendTick(measure)
                        if (tick + sym.duration.ticks > box.ticksPerMeasure) {
                            messages.add("Después de la última figura ya no cabe en este compás")
                            continue
                        }
                        val (newScore, newRef) = ScoreOps.putElement(
                            current, box.part, box.measureIndex, tick, Note(sym.duration, pitch)
                        )
                        current = newScore
                        if (newRef != null) {
                            ref = newRef
                            inserted = true
                        }
                        messages.add("${sym.duration.type.label} ${pitch.displayName}")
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
        // la x dibujada no coincida exactamente con la x del layout (el lápiz coloca las
        // notas por append, no por x), y también cuando cruza la barra al compás siguiente.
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

    /**
     * Tick donde debe añadirse la próxima nota: justo después de la última nota/acorde del
     * compás (0 si todavía no hay ninguna). Los silencios posteriores quedan libres y la figura
     * nueva los sustituye, de modo que nunca se crean silencios en el medio.
     */
    private fun appendTick(measure: Measure?): Int {
        if (measure == null) return 0
        var end = 0
        var t = 0
        for (e in measure.elements) {
            if (e is Note || e is Chord) end = t + e.ticks
            t += e.ticks
        }
        return end
    }

    /**
     * Tick de inserción cuantizado a semicorchea (solo para silencios dibujados). La figura se
     * mantiene dentro del compás: si se dibujó hacia el final, se desplaza al último hueco
     * donde cabe completa.
     */
    private fun tickAt(x: Float, box: MeasureBox, durationTicks: Int): Int {
        val span = box.contentX1 - box.contentX0
        val maxTick = maxOf(0, box.ticksPerMeasure - durationTicks)
        if (span <= 0f) return 0
        val frac = ((x - box.contentX0) / span).coerceIn(0f, 0.999f)
        val raw = frac * box.ticksPerMeasure
        val q = ((raw + QUANTUM_TICKS / 2f) / QUANTUM_TICKS).toInt() * QUANTUM_TICKS
        return q.coerceIn(0, maxTick)
    }

    private fun accidentalMessage(alter: Int): String = when (alter) {
        1 -> "♯ Sostenido: dibuja ahora la nota a la derecha"
        2 -> "𝄪 Doble sostenido: dibuja ahora la nota"
        0 -> "♮ Becuadro: dibuja ahora la nota a la derecha"
        -1 -> "♭ Bemol: dibuja ahora la nota a la derecha"
        -2 -> "𝄫 Doble bemol: dibuja ahora la nota"
        else -> "Alteración reconocida"
    }

    @Suppress("unused")
    private fun durationName(d: Duration) = d.type.label
}

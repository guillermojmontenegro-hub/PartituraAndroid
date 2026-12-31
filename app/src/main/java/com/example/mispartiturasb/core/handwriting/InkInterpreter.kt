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
        val inserted: Boolean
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
        return Result(current, ref, messages.joinToString(" · "), keepPending, inserted)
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

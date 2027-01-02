package com.guillermomontenegro.cleftone.core.playback

import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.Part
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes

/** Nota de la secuencia de reproducción: altura MIDI y duración en ticks. */
data class NoteEvent(val midi: Int, val startTick: Int, val endTick: Int) {
    val durationTicks: Int get() = endTick - startTick
}

/**
 * Convierte una [Score] en una lista cronológica de eventos de sonido.
 *
 * - Cada parte se coloca desde el tick 0; los compases se alinean entre partes por índice.
 * - Un compás vacío ocupa un compás completo según su compás (silencio).
 * - Las ligaduras (tieToNext) se fusionan en una sola nota continua mientras la altura
 *   se mantenga; un silencio corta la ligadura pendiente.
 */
object ScoreSequencer {

    fun events(score: Score, ticksPerQuarter: Int = com.guillermomontenegro.cleftone.core.model.TICKS_PER_QUARTER): List<NoteEvent> {
        if (score.parts.isEmpty()) return emptyList()

        // Longitud de cada compás: lo que ocupan sus elementos o un compás completo si está vacío.
        val measureLengths = score.parts.map { part ->
            val attributes = part.effectiveAttributes()
            part.measures.mapIndexed { index, measure ->
                val sum = measure.elements.sumOf { it.ticks }
                if (sum > 0) sum else {
                    attributes.getOrNull(index)?.timeSignature?.ticksPerMeasure
                        ?: TimeSignature.COMMON.ticksPerMeasure
                }
            }
        }
        val measureCount = measureLengths.maxOfOrNull { it.size } ?: 0
        val measureStarts = IntArray(measureCount)
        var cursor = 0
        for (m in 0 until measureCount) {
            measureStarts[m] = cursor
            cursor += measureLengths.maxOfOrNull { it.getOrNull(m) ?: 0 } ?: 0
        }

        val all = ArrayList<NoteEvent>()
        for (part in score.parts) {
            all.addAll(partEvents(part, measureStarts))
        }
        all.sortWith(compareBy({ it.startTick }, { it.midi }))
        return all
    }

    private fun partEvents(part: Part, measureStarts: IntArray): List<NoteEvent> {
        val events = ArrayList<NoteEvent>()
        // Altura MIDI -> índice del evento abierto por ligadura.
        val pending = HashMap<Int, Int>()

        fun handlePitch(midi: Int, start: Int, end: Int, tieToNext: Boolean) {
            val open = pending[midi]
            if (open != null) {
                val current = events[open]
                events[open] = current.copy(endTick = end)
                if (tieToNext) pending[midi] = open else pending.remove(midi)
            } else {
                val index = events.size
                events.add(NoteEvent(midi, start, end))
                if (tieToNext) pending[midi] = index
            }
        }

        part.measures.forEachIndexed { measureIndex, measure ->
            var tick = measureStarts.getOrElse(measureIndex) { 0 }
            for (element in measure.elements) {
                val start = tick
                val end = start + element.ticks
                tick = end
                when (element) {
                    is Note -> handlePitch(element.pitch.midi, start, end, element.tieToNext)
                    is Chord -> element.pitches.forEach {
                        handlePitch(it.midi, start, end, element.tieToNext)
                    }
                    is Rest -> pending.clear()
                }
            }
        }
        return events
    }
}

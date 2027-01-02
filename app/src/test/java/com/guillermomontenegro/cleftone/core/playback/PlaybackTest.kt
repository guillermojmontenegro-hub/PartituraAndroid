package com.guillermomontenegro.cleftone.core.playback

import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.Measure
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Part
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.TICKS_PER_QUARTER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackTest {

    private val quarter = Duration(NoteType.QUARTER)
    private val c4 = Pitch(Step.C, 4)
    private val d4 = Pitch(Step.D, 4)

    private fun scoreOf(vararg measures: Measure) = Score(
        title = "Test",
        parts = listOf(Part(id = "P1", measures = measures.toList()))
    )

    @Test
    fun quarterNotesAreSequential() {
        val score = scoreOf(
            Measure(
                elements = listOf(
                    Note(quarter, c4),
                    Note(quarter, d4),
                    Rest(quarter),
                    Note(quarter, c4)
                )
            )
        )
        val events = ScoreSequencer.events(score)
        assertEquals(3, events.size)
        assertEquals(NoteEvent(60, 0, TICKS_PER_QUARTER), events[0])
        assertEquals(NoteEvent(62, TICKS_PER_QUARTER, 2 * TICKS_PER_QUARTER), events[1])
        assertEquals(NoteEvent(60, 3 * TICKS_PER_QUARTER, 4 * TICKS_PER_QUARTER), events[2])
    }

    @Test
    fun tiedNotesMergeIntoOneEvent() {
        val score = scoreOf(
            Measure(
                elements = listOf(
                    Note(quarter, c4, tieToNext = true),
                    Note(quarter, c4)
                )
            )
        )
        val events = ScoreSequencer.events(score)
        assertEquals(1, events.size)
        assertEquals(0, events[0].startTick)
        assertEquals(2 * TICKS_PER_QUARTER, events[0].endTick)
    }

    @Test
    fun restCutsPendingTie() {
        val score = scoreOf(
            Measure(
                elements = listOf(
                    Note(quarter, c4, tieToNext = true),
                    Rest(quarter),
                    Note(quarter, c4)
                )
            )
        )
        val events = ScoreSequencer.events(score)
        assertEquals(2, events.size)
        assertEquals(1 * TICKS_PER_QUARTER, events[0].endTick)
        assertEquals(2 * TICKS_PER_QUARTER, events[1].startTick)
    }

    @Test
    fun chordProducesParallelEvents() {
        val score = scoreOf(
            Measure(
                elements = listOf(
                    Chord(quarter, listOf(c4, Pitch(Step.E, 4)))
                )
            )
        )
        val events = ScoreSequencer.events(score)
        assertEquals(2, events.size)
        assertEquals(setOf(60, 64), events.map { it.midi }.toSet())
        assertTrue(events.all { it.startTick == 0 && it.endTick == TICKS_PER_QUARTER })
    }

    @Test
    fun emptyMeasureTakesFullBar() {
        val score = scoreOf(
            Measure(elements = List(4) { Note(quarter, c4) }),
            Measure(),
            Measure(elements = listOf(Note(quarter, d4)))
        )
        val events = ScoreSequencer.events(score)
        // 4 negras del primer compás + 1 del tercero.
        assertEquals(5, events.size)
        // El compás vacío en 4/4 ocupa 4 negras.
        assertEquals(8 * TICKS_PER_QUARTER, events.last().startTick)
    }

    @Test
    fun pianoSampleHasExpectedLengthAndAmplitude() {
        val sample = PianoSynth.synthesize(60)
        assertEquals((PianoSynth.SAMPLE_RATE * 2.6).toInt(), sample.size)
        val peak = sample.maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("La muestra debe tener señal audible (pico=$peak)", peak > 10000)
        // El final debe estar atenuado (cola de release).
        val tail = sample.takeLast(100).maxOf { kotlin.math.abs(it.toInt()) }
        assertTrue("La cola debe decaer", tail < peak / 4)
    }
}

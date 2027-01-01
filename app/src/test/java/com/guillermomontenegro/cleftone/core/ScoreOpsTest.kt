package com.guillermomontenegro.cleftone.core

import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.Measure
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Part
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreOpsTest {

    private fun newScore(measures: Int = 2): Score =
        ScoreOps.normalize(Score.createDefault("Test", measures))

    private fun notes(score: Score, mi: Int = 0) =
        score.parts[0].measures[mi].elements.filterIsInstance<Note>()

    private fun total(score: Score, mi: Int) = score.parts[0].measures[mi].elements.sumOf { it.ticks }

    @Test
    fun normalize_fills_measure_with_rests() {
        val s = newScore(2)
        assertEquals(2, s.parts[0].measures.size)
        assertEquals(1920, total(s, 0))
        assertEquals(1920, total(s, 1))
        assertTrue(s.parts[0].measures[0].elements.all { it is Rest })
    }

    @Test
    fun putElement_replaces_rest_at_slot() {
        val s = newScore(1)
        val q = Duration(NoteType.QUARTER)
        val (s1, ref) = ScoreOps.putElement(s, 0, 0, 480, Note(q, Pitch(Step.E, 4)))
        assertNotNull(ref)
        assertEquals(0, ref!!.part); assertEquals(0, ref.measure); assertEquals(1, ref.index)
        val els = s1.parts[0].measures[0].elements
        assertEquals(3, els.size)
        assertTrue(els[0] is Rest && els[0].ticks == 480)
        assertEquals(64, (els[1] as Note).pitch.midi)
        assertEquals(960, (els[2] as Rest).ticks)
        assertEquals(1920, total(s1, 0))
    }

    @Test
    fun putElement_with_longer_duration_ripples() {
        val s = newScore(1)
        val (s1, _) = ScoreOps.putElement(s, 0, 0, 960, Note(Duration(NoteType.HALF), Pitch(Step.G, 4)))
        val els = s1.parts[0].measures[0].elements
        // silencio de blanca (960) + blanca (960) = 1920
        assertTrue(els[0] is Rest)
        assertEquals(960, els[0].ticks)
        assertTrue(els[1] is Note)
        assertEquals(960, els[1].ticks)
        assertEquals(1920, total(s1, 0))
    }

    @Test
    fun putElement_overwrites_interval() {
        val s = newScore(1)
        val q = Duration(NoteType.QUARTER)
        // cuatro negras ocupan todo el compás
        var cur = s
        listOf(0, 480, 960, 1440).forEach { t ->
            cur = ScoreOps.putElement(cur, 0, 0, t, Note(q, Pitch(Step.C, 4))).first
        }
        assertEquals(4, notes(cur).size)
        // una blanca al inicio sobrescribe las dos primeras negras
        val (s2, ref) = ScoreOps.putElement(cur, 0, 0, 0, Note(Duration(NoteType.HALF), Pitch(Step.D, 4)))
        val m1 = s2.parts[0].measures[0].elements
        assertTrue(m1[0] is Note && m1[0].ticks == 960)
        assertEquals(62, (m1[0] as Note).pitch.midi)
        assertEquals(3, notes(s2).size)
        assertEquals(1920, total(s2, 0))
        assertNotNull(ref)
        assertEquals(0, ref!!.index)
    }

    @Test
    fun growing_last_note_spills_to_next_measure() {
        val s = newScore(1)
        val q = Duration(NoteType.QUARTER)
        var cur = s
        val refs = ArrayList<com.guillermomontenegro.cleftone.core.model.ElementRef>()
        listOf(0, 480, 960, 1440).forEach { t ->
            val (ns, r) = ScoreOps.putElement(cur, 0, 0, t, Note(q, Pitch(Step.C, 4)))
            cur = ns; refs.add(r!!)
        }
        // la última negra pasa a blanca: no cabe y salta al compás siguiente
        val (s2, _) = ScoreOps.setDuration(cur, refs[3], Duration(NoteType.HALF))
        assertEquals(3, notes(s2, 0).size)
        assertEquals(1920, total(s2, 0))
        assertTrue(s2.parts[0].measures.size >= 2)
        assertEquals(1, notes(s2, 1).size)
        assertEquals(960, notes(s2, 1)[0].ticks)
        assertEquals(1920, total(s2, 1))
    }

    @Test
    fun changeDuration_ripples_subsequent_events() {
        val s = newScore(1)
        var cur = s
        val refs = ArrayList<com.guillermomontenegro.cleftone.core.model.ElementRef>()
        listOf(0, 480, 960, 1440).forEach { t ->
            val (ns, r) = ScoreOps.putElement(cur, 0, 0, t, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4)))
            cur = ns; refs.add(r!!)
        }
        // alargar la primera negra a blanca: se convierte en silencio en el compás y empuja todo
        val (s2, newRef) = ScoreOps.setDuration(cur, refs[0], Duration(NoteType.HALF))
        assertEquals(1920, total(s2, 0))
        val m1 = s2.parts[0].measures[0].elements
        assertEquals(960, m1[0].ticks)
        assertTrue(m1[0] is Note)
        assertNotNull(newRef)
        // las otras tres notas siguen presentes entre compás 1 y 2
        val allNotes = s2.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>()
        assertEquals(4, allNotes.size)
    }

    @Test
    fun delete_element_leaves_rest() {
        val s = newScore(1)
        val (s1, ref) = ScoreOps.putElement(s, 0, 0, 480, Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4)))
        val s2 = ScoreOps.removeElement(s1, ref!!)
        assertEquals(1920, total(s2, 0))
        assertTrue(s2.parts[0].measures[0].elements.all { it is Rest })
        assertTrue(s2.parts[0].measures[0].elements.isNotEmpty())
    }

    @Test
    fun transpose_and_set_alter() {
        val s = newScore(1)
        val (s1, ref) = ScoreOps.putElement(s, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4)))
        val (s2, r2) = ScoreOps.transpose(s1, ref!!, 1, KeySignature(1))
        val n = ScoreOps.elementAt(s2, r2!!) as Note
        assertEquals(Step.D, n.pitch.step)
        assertEquals(4, n.pitch.octave)
        val (s3, _) = ScoreOps.setAlter(s2, r2, 1)
        val n2 = ScoreOps.elementAt(s3, r2) as Note
        assertEquals(1, n2.pitch.alter)
        assertEquals(63, n2.pitch.midi)
    }

    @Test
    fun set_time_signature_reflows() {
        val s = newScore(1)
        val (s1, _) = ScoreOps.putElement(s, 0, 0, 0, Note(Duration(NoteType.WHOLE), Pitch(Step.C, 4)))
        val s2 = ScoreOps.setTimeSignature(s1, 0, TimeSignature(2, 4))
        val attrs = s2.parts[0].effectiveAttributes()
        assertEquals(960, attrs[0].timeSignature.ticksPerMeasure)
        // la redonda ya no cabe en 2/4 y pasa al compás 2 (que queda en 2/4)
        assertEquals(960, s2.parts[0].measures[0].elements.sumOf { it.ticks })
        val allNotes = s2.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>()
        assertTrue(allNotes.isEmpty() || s2.parts[0].measures.size > 1)
    }

    @Test
    fun set_key_signature_targets_requested_measure() {
        val s = newScore(2)
        val s1 = ScoreOps.setKeySignature(s, 1, KeySignature(2))
        // el compás 0 conserva su armadura original (Do mayor)
        assertEquals(0, s1.parts[0].effectiveAttributes()[0].keySignature.fifths)
        // el compás 1 recibe la nueva armadura (Re mayor)
        assertEquals(2, s1.parts[0].effectiveAttributes()[1].keySignature.fifths)
    }

    @Test
    fun set_key_signature_creates_missing_measures() {
        val s = newScore(1)
        val s1 = ScoreOps.setKeySignature(s, 2, KeySignature(1))
        assertEquals(3, s1.parts[0].measures.size)
        assertEquals(1, s1.parts[0].measures[2].attributes?.keySignature?.fifths)
    }

    @Test
    fun decompose_is_exact_for_tuplet_gaps() {
        // residuos que dejan los t upletes 3:2 / 5:4 / 6:4 sobre las figuras del editor
        val tupletGaps = listOf(12, 20, 24, 27, 40, 48, 54, 72, 80, 96, 160, 192, 320, 384, 640)
        for (t in tupletGaps) {
            assertEquals("decompose($t) no es exacto", t, Duration.decompose(t).sumOf { it.ticks })
        }
    }

    @Test
    fun decompose_never_overfills_and_loss_is_bounded() {
        for (t in 1..2000) {
            val sum = Duration.decompose(t).sumOf { it.ticks }
            assertTrue("decompose($t) excedió: $sum", sum <= t)
            assertTrue("decompose($t) perdió demasiado: $sum", t - sum <= 60)
        }
    }

    @Test
    fun add_chord_tone_converts_note_and_sorts_pitches() {
        val s = newScore(1)
        val (s1, ref) = ScoreOps.putElement(s, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.G, 4)))
        val (s2, ref2) = ScoreOps.addChordTone(s1, ref!!, Pitch(Step.C, 5))
        val el = ScoreOps.elementAt(s2, ref2!!)
        assertTrue(el is Chord)
        val chord = el as Chord
        // ordenadas por altura diatónica: Sol4 (32) antes que Do5 (35)
        assertEquals(listOf(Step.G, Step.C), chord.pitches.map { it.step })
        assertEquals(480, chord.ticks)
        // una voz duplicada se ignora
        val (s3, _) = ScoreOps.addChordTone(s2, ref2, Pitch(Step.G, 4))
        assertEquals(2, (ScoreOps.elementAt(s3, ref2) as Chord).pitches.size)
    }

    @Test
    fun remove_chord_tone_falls_back_to_note_and_removes_last_voice() {
        val s = newScore(1)
        val (s1, _) = ScoreOps.putElement(
            s, 0, 0, 0,
            Chord(Duration(NoteType.HALF), listOf(Pitch(Step.C, 4), Pitch(Step.E, 4)))
        )
        val ref = com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0)
        val (s2, ref2) = ScoreOps.removeChordTone(s1, ref, 1)
        val el = ScoreOps.elementAt(s2, ref2!!)
        assertTrue(el is Note)
        assertEquals(Step.C, (el as Note).pitch.step)
        assertEquals(960, el.ticks)
        // un acorde de una sola voz (posible tras importar) se elimina completo
        val (sChord, _) = ScoreOps.putElement(
            newScore(1), 0, 0, 0,
            Chord(Duration(NoteType.HALF), listOf(Pitch(Step.C, 4)))
        )
        val refSingle = com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0)
        val (s3, ref3) = ScoreOps.removeChordTone(sChord, refSingle, 0)
        assertNull(ref3)
        assertTrue(s3.parts[0].measures[0].elements.all { it is Rest })
        assertEquals(1920, total(s3, 0))
    }

    @Test
    fun chords_round_trip() {
        val s = newScore(1)
        val (s1, _) = ScoreOps.putElement(
            s, 0, 0, 0,
            Chord(Duration(NoteType.HALF), listOf(Pitch(Step.C, 4), Pitch(Step.E, 4), Pitch(Step.G, 4)))
        )
        val c = s1.parts[0].measures[0].elements.filterIsInstance<Chord>().first()
        assertEquals(3, c.pitches.size)
        assertEquals(1920, total(s1, 0))
        assertEquals(960, (s1.parts[0].measures[0].elements.last() as Rest).ticks)
        // quitar el acorde deja silencio
        val idx = s1.parts[0].measures[0].elements.indexOf(c)
        val s2 = ScoreOps.removeElement(s1, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, idx))
        assertTrue(s2.parts[0].measures[0].elements.none { it is Chord })
        assertNull(s2.parts[0].measures[0].elements.filterIsInstance<Chord>().firstOrNull())
    }

    @Test
    fun normalize_keeps_measure_completion_across_parts() {
        val s = Score(
            title = "Dos partes",
            parts = listOf(
                Part("P1", "Voz", listOf(Measure(listOf(Note(Duration(NoteType.WHOLE), Pitch(Step.C, 5)))))),
                Part("P2", "Bajo", listOf(Measure(), Measure()), clef = com.guillermomontenegro.cleftone.core.model.Clef.BASS)
            )
        )
        val n = ScoreOps.normalize(s)
        assertEquals(2, n.parts[0].measures.size)
        assertEquals(2, n.parts[1].measures.size)
        assertEquals(1920, n.parts[0].measures[1].elements.sumOf { it.ticks })
    }

    @Test
    fun moveElement_reorders_without_creating_rests() {
        val s = newScore(1)
        val q = Duration(NoteType.QUARTER)
        var cur = s
        listOf(Pitch(Step.C, 4), Pitch(Step.D, 4), Pitch(Step.E, 4), Pitch(Step.F, 4)).forEachIndexed { i, p ->
            cur = ScoreOps.putElement(cur, 0, 0, i * 480, Note(q, p)).first
        }
        assertEquals(4, notes(cur).size)
        // mueve la última nota (F4) al inicio cambiándola a Sol4
        val (s2, ref) = ScoreOps.moveElement(
            cur, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 3), 0,
            Note(q, Pitch(Step.G, 4))
        )
        assertNotNull(ref)
        assertEquals(0, ref!!.index)
        val els = s2.parts[0].measures[0].elements
        assertEquals(4, els.size) // no se crean silencios
        assertTrue(els.all { it is Note })
        assertEquals(67, (els[0] as Note).pitch.midi)
        assertEquals(60, (els[1] as Note).pitch.midi)
        assertEquals(62, (els[2] as Note).pitch.midi)
        assertEquals(64, (els[3] as Note).pitch.midi)
        assertEquals(1920, total(s2, 0))
    }

    @Test
    fun moveElement_clamps_target_index_and_keeps_filler_rest() {
        val s = newScore(1)
        val q = Duration(NoteType.QUARTER)
        var cur = s
        listOf(Pitch(Step.C, 4), Pitch(Step.D, 4)).forEachIndexed { i, p ->
            cur = ScoreOps.putElement(cur, 0, 0, i * 480, Note(q, p)).first
        }
        // objetivo negativo: se ajusta al inicio de la secuencia
        val (s2, ref) = ScoreOps.moveElement(
            cur, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1), -5,
            Note(q, Pitch(Step.E, 4))
        )
        assertNotNull(ref)
        assertEquals(0, ref!!.index)
        val els = s2.parts[0].measures[0].elements
        assertEquals(64, (els[0] as Note).pitch.midi)
        assertEquals(60, (els[1] as Note).pitch.midi)
        // el relleno de silencios se queda al final del compás (nunca entre las notas)
        val filler = els.drop(2)
        assertTrue(filler.all { it is Rest })
        assertEquals(960, filler.sumOf { it.ticks })
        assertEquals(1920, total(s2, 0))
    }

    @Test
    fun movePitch_applies_key_signature_only_when_unaltered() {
        // Sin alteración propia: se aplica la armadura (Sol mayor; Re no lleva alteración)
        val toD = ScoreOps.movePitch(Pitch(Step.E, 4), -1, KeySignature(1))
        assertEquals(Step.D, toD.step)
        assertEquals(0, toD.alter)
        // En Do# mayor (5 sostenidos) la misma nota bajaría a Re#... comprobamos Fa#:
        val toFs = ScoreOps.movePitch(Pitch(Step.G, 4), -1, KeySignature(1))
        assertEquals(Step.F, toFs.step)
        assertEquals(1, toFs.alter) // Fa# en Sol mayor
        // Con alteración propia: se conserva
        val sharp = ScoreOps.movePitch(Pitch(Step.C, 4, 1), 1, KeySignature(0))
        assertEquals(Step.D, sharp.step)
        assertEquals(1, sharp.alter)
        assertEquals(63, sharp.midi)
    }

    // ---- fusión de silencios contiguos ----

    @Test
    fun contiguous_rests_are_merged_into_fewest_symbols() {
        // Ejemplo del usuario: corchea + corchea + semicorchea (600) -> negra + semicorchea
        val measure = Measure(
            elements = listOf(
                Rest(Duration(NoteType.EIGHTH)),
                Rest(Duration(NoteType.EIGHTH)),
                Rest(Duration(NoteType.SIXTEENTH)),
                Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4)),
                Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4)),
                Note(Duration(NoteType.EIGHTH), Pitch(Step.G, 4)),
                Note(Duration(NoteType.SIXTEENTH), Pitch(Step.B, 4))
            )
        )
        val s = Score(parts = listOf(Part(measures = listOf(measure))))
        val els = ScoreOps.normalize(s).parts[0].measures[0].elements
        // 600 (silencios) + 480 + 480 + 240 + 120 = 1920; el tramo inicial se fusiona
        // en negra + semicorchea y las notas quedan intactas
        assertEquals(listOf(480, 120, 480, 480, 240, 120), els.map { it.ticks })
        assertTrue(els[0] is Rest && els[1] is Rest)
        assertEquals(0, (els[0] as Rest).duration.dots)
        assertEquals(0, (els[1] as Rest).duration.dots)
    }

    @Test
    fun rest_run_merges_into_single_dotted_symbol() {
        // El relleno de 1440 que decompose separa en blanca + negra se unifica en una sola
        // blanca con punto (la menor cantidad de símbolos para ese total)
        val s = newScore(1)
        val (s1, _) = ScoreOps.putElement(s, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4)))
        val els = s1.parts[0].measures[0].elements
        assertEquals(2, els.size)
        assertTrue(els[1] is Rest)
        assertEquals(1440, els[1].ticks)
        assertEquals(1, (els[1] as Rest).duration.dots)
    }

    @Test
    fun put_element_target_ref_survives_rest_merging() {
        val s = newScore(1)
        val (s1, _) = ScoreOps.putElement(s, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4)))
        // un silencio de corchea parte el relleno; el tramo resultante se fusiona en un solo símbolo
        val (s2, ref) = ScoreOps.putElement(s1, 0, 0, 480, Rest(Duration(NoteType.EIGHTH)))
        assertNotNull(ref)
        assertEquals(1, ref!!.index) // la referencia apunta al silencio fusionado, no al trozo original
        val el = ScoreOps.elementAt(s2, ref)
        assertTrue(el is Rest)
        assertEquals(1440, el!!.ticks)
        assertEquals(2, s2.parts[0].measures[0].elements.size)
    }

    @Test
    fun move_element_merges_rests_made_adjacent_by_reordering() {
        val measure = Measure(
            elements = listOf(
                Rest(Duration(NoteType.QUARTER)),
                Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4)),
                Rest(Duration(NoteType.QUARTER)),
                Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4))
            )
        )
        val s = Score(parts = listOf(Part(measures = listOf(measure))))
        // mueve la primera negra al final: los dos silencios quedan contiguos -> una blanca
        val (s2, ref) = ScoreOps.moveElement(
            s, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1), 3,
            Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4))
        )
        val els = s2.parts[0].measures[0].elements
        assertEquals(3, els.size)
        assertTrue(els[0] is Rest)
        assertEquals(960, els[0].ticks)
        assertEquals(1920, els.sumOf { it.ticks })
        assertNotNull(ref)
        assertEquals(2, ref!!.index) // la nota movida quedó en el tick 1440
        assertTrue(ScoreOps.elementAt(s2, ref) is Note)
    }

    @Test
    fun unrepresentable_rest_runs_are_left_untouched() {
        // 40 ticks solo es representable como tuplet: un tramo con residuos se conserva intacto
        val tuplet40 = Duration(NoteType.THIRTY_SECOND, 0, 3, 2) // 60 * 2 / 3 = 40
        assertEquals(40, tuplet40.ticks)
        val measure = Measure(
            elements = listOf(
                Rest(tuplet40),
                Rest(tuplet40),
                Note(Duration(NoteType.HALF), Pitch(Step.C, 4)),
                Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4)),
                Note(Duration(NoteType.QUARTER, 0, 6, 5), Pitch(Step.G, 4)) // 480 * 5 / 6 = 400
            )
        )
        val s = Score(parts = listOf(Part(measures = listOf(measure))))
        val els = ScoreOps.normalize(s).parts[0].measures[0].elements
        // 80 no es representable con duraciones estándar: el tramo no se toca
        assertEquals(listOf(40, 40, 960, 480, 400), els.map { it.ticks })
    }

    // ---- Ligaduras ----

    /** Compás con dos negras contiguas (Do4 en 0, Mi4 en 480) y relleno de blanca. */
    private fun scoreWithTwoAdjacentNotes(): Score {
        val q = Duration(NoteType.QUARTER)
        var s = ScoreOps.normalize(Score.createDefault("Test", 1))
        s = ScoreOps.putElement(s, 0, 0, 0, Note(q, Pitch(Step.C, 4))).first
        s = ScoreOps.putElement(s, 0, 0, 480, Note(q, Pitch(Step.E, 4))).first
        return s
    }

    @Test
    fun toggle_tie_links_adjacent_notes_and_is_reversible() {
        val s = scoreWithTwoAdjacentNotes()
        val ref = com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0)
        // La primera nota liga con la segunda (adyacente).
        val (s1, _) = ScoreOps.toggleTie(s, ref)
        assertTrue((ScoreOps.elementAt(s1, ref) as Note).tieToNext)
        // La segunda figura recibe la ligadura: es un tie stop.
        val second = com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1)
        assertTrue(ScoreOps.isTieStop(s1, second))
        // Deshacer: vuelve a estado normal.
        val (s2, _) = ScoreOps.toggleTie(s1, ref)
        assertFalse((ScoreOps.elementAt(s2, ref) as Note).tieToNext)
        assertFalse(ScoreOps.isTieStop(s2, second))
    }

    @Test
    fun tie_does_not_cross_a_rest() {
        // Do4 en 0, silencio en 480, Mi4 en 960: no hay figura siguiente adyacente a la 1ª
        // ni anterior a la 2ª, así que ninguna ligadura puede unirlas.
        val q = Duration(NoteType.QUARTER)
        var s = ScoreOps.normalize(Score.createDefault("Test", 1))
        s = ScoreOps.putElement(s, 0, 0, 0, Note(q, Pitch(Step.C, 4))).first
        s = ScoreOps.putElement(s, 0, 0, 960, Note(q, Pitch(Step.E, 4))).first
        val first = com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0)
        val second = com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 2)
        assertNull(ScoreOps.nextNoteRef(s, first))
        assertNull(ScoreOps.prevNoteRef(s, second))
        assertFalse(ScoreOps.isTieStop(s, second))
    }

    @Test
    fun tie_can_cross_a_barline_between_last_and_first_note() {
        // Compás 0: silencio + Mi4 blanca en 960 (última figura, sin relleno detrás).
        // Compás 1: Sol4 negra en 0 (primera figura).
        var s = ScoreOps.normalize(Score.createDefault("Test", 2))
        s = ScoreOps.putElement(s, 0, 0, 960, Note(Duration(NoteType.HALF), Pitch(Step.E, 4))).first
        s = ScoreOps.putElement(s, 0, 1, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.G, 4))).first
        val lastOfFirst = com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1)
        val next = ScoreOps.nextNoteRef(s, lastOfFirst)
        assertNotNull(next)
        assertEquals(1, next!!.measure)
        assertEquals(0, next.index)
        val (s1, _) = ScoreOps.toggleTie(s, lastOfFirst)
        assertTrue(ScoreOps.isTieStop(s1, next))
    }

    @Test
    fun tie_on_a_chord_is_supported() {
        val s = ScoreOps.normalize(Score.createDefault("Test", 1))
        val half = Duration(NoteType.HALF)
        var sc = ScoreOps.putElement(
            s, 0, 0, 0,
            Chord(half, listOf(Pitch(Step.C, 4), Pitch(Step.E, 4)))
        ).first
        sc = ScoreOps.putElement(sc, 0, 0, 960, Note(half, Pitch(Step.G, 4))).first
        val ref = com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0)
        val (s1, _) = ScoreOps.toggleTie(sc, ref)
        val chord = ScoreOps.elementAt(s1, ref) as Chord
        assertTrue(chord.tieToNext)
        assertTrue(ScoreOps.isTieStop(s1, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1)))
    }
}

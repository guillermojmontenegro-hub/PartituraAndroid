package com.example.mispartiturasb.ui.editor

import com.example.mispartiturasb.core.engrave.MeasureBox
import com.example.mispartiturasb.core.model.Chord
import com.example.mispartiturasb.core.model.Duration
import com.example.mispartiturasb.core.model.ElementRef
import com.example.mispartiturasb.core.model.KeySignature
import com.example.mispartiturasb.core.model.Note
import com.example.mispartiturasb.core.model.NoteType
import com.example.mispartiturasb.core.model.Pitch
import com.example.mispartiturasb.core.model.Rest
import com.example.mispartiturasb.core.model.Score
import com.example.mispartiturasb.core.model.ScoreOps
import com.example.mispartiturasb.core.model.Step
import com.example.mispartiturasb.core.model.effectiveAttributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class EditorStateTest {

    private val box = MeasureBox(
        part = 0, measureIndex = 0,
        x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
        staffTop = 0f, ticksPerMeasure = 1920,
        clefBottomDiatonic = 30, key = KeySignature(0)
    )

    private fun freshState(): EditorState =
        EditorState(ScoreOps.normalize(Score.createDefault("Test", 1)))

    private fun totalTicks(state: EditorState, measure: Int = 0): Int =
        state.score.parts[0].measures[measure].elements.sumOf { it.ticks }

    @Test
    fun insert_note_at_staff_position_replaces_rest_and_selects_it() {
        val state = freshState()
        // x en el centro del compás -> tick 960; y=2 -> yUp=2 -> B4 (diatónico 34)
        val changed = state.insertAt(box, 22f, 2f)
        assertTrue(changed)
        val m = state.score.parts[0].measures[0]
        assertEquals(1920, m.elements.sumOf { it.ticks })
        val note = m.elements.filterIsInstance<Note>().single()
        assertEquals(NoteType.QUARTER, note.duration.type)
        assertEquals(Step.B, note.pitch.step)
        assertEquals(4, note.pitch.octave)
        assertEquals(0, note.pitch.alter)
        // empieza en tick 960: antes hay 960 ticks de silencio
        var cursor = 0
        var start = -1
        for (e in m.elements) {
            if (e is Note) { start = cursor; break }
            cursor += e.ticks
        }
        assertEquals(960, start)
        val sel = state.currentElement()
        assertTrue(sel is Note)
        assertEquals(note, sel)
    }

    @Test
    fun insert_note_applies_key_signature_alteration() {
        val state = EditorState(
            ScoreOps.normalize(
                Score.createDefault("Test", 1).let { sc ->
                    sc.copy(parts = sc.parts.map { p ->
                        p.copy(measures = p.measures.mapIndexed { i, m ->
                            if (i == 0) {
                                m.copy(attributes = (m.attributes ?: com.example.mispartiturasb.core.model.MeasureAttributes()).copy(keySignature = KeySignature(1)))
                            } else m
                        })
                    })
                }
            )
        )
        // F4 (diatónico 31) -> yUp = 0.5 -> y = 3.5; en Sol mayor debe salir Fa♯4
        state.insertAt(box.copy(key = KeySignature(1)), 10f, 3.5f)
        val note = state.score.parts[0].measures[0].elements.filterIsInstance<Note>().single()
        assertEquals(Step.F, note.pitch.step)
        assertEquals(1, note.pitch.alter)
    }

    @Test
    fun insert_half_note_splits_rest_and_keeps_measure_full() {
        val state = freshState()
        state.newFigureType = NoteType.HALF
        state.insertAt(box, 4f, 2f) // inicio del compás
        val els = state.score.parts[0].measures[0].elements
        assertEquals(1920, els.sumOf { it.ticks })
        assertEquals(NoteType.HALF, els.first().duration.type)
        assertTrue(els.first() is Note)
        assertEquals(NoteType.HALF, els.last().duration.type)
        assertTrue(els.last() is Rest)
    }

    @Test
    fun dotted_new_figure_is_inserted_with_dot() {
        val state = freshState()
        state.chooseNewFigureType(NoteType.EIGHTH)
        state.toggleNewDot()
        assertEquals(360, state.newDuration().ticks)
        state.insertAt(box, 4f, 2f)
        val els = state.score.parts[0].measures[0].elements
        val note = els.first() as Note
        assertEquals(NoteType.EIGHTH, note.duration.type)
        assertEquals(1, note.duration.dots)
        assertEquals(1920, els.sumOf { it.ticks })
    }

    @Test
    fun whole_figure_does_not_accept_dot() {
        val state = freshState()
        state.chooseNewFigureType(NoteType.WHOLE)
        state.toggleNewDot()
        assertEquals(0, state.newDots)
        assertEquals(1920, state.newDuration().ticks)
    }

    @Test
    fun insert_rest_replaces_silence() {
        val state = freshState()
        state.newIsRest = true
        state.newFigureType = NoteType.QUARTER
        state.insertAt(box, 22f, 2f)
        val els = state.score.parts[0].measures[0].elements
        assertTrue(els.all { it is Rest })
        assertEquals(1920, els.sumOf { it.ticks })
        assertTrue(state.currentElement() is Rest)
    }

    @Test
    fun convert_selected_rest_to_note_and_back() {
        val state = freshState()
        // el compás empieza con un silencio de redonda (1920)
        state.select(ElementRef(0, 0, 0))
        assertTrue(state.currentElement() is Rest)
        state.convertSelectedToNote()
        val note = state.currentElement() as Note
        assertEquals(1920, note.ticks)
        assertEquals(Step.B, note.pitch.step) // línea central en clave de Sol
        assertEquals(4, note.pitch.octave)
        assertEquals(1920, totalTicks(state))

        state.convertSelectedToRest()
        val rest = state.currentElement() as Rest
        assertEquals(1920, rest.ticks)
        assertTrue(state.selected != null)
    }

    @Test
    fun convert_rest_uses_last_selected_note_pitch() {
        val state = freshState()
        // inserta una negra (Sol4) en tick 0
        state.insertAt(box, 4f, 3f) // yUp=1 -> G4 (diatónico 32)
        val g4 = state.currentElement() as Note
        assertEquals(Step.G, g4.pitch.step)
        // selecciona el silencio restante (segundo elemento) y conviértelo
        val restIdx = state.score.parts[0].measures[0].elements.indexOfFirst { it is Rest }
        state.select(ElementRef(0, 0, restIdx))
        val rest = state.currentElement() as? Rest
        assertNotNull(rest)
        val restTicks = rest!!.ticks
        state.convertSelectedToNote()
        val converted = state.currentElement() as Note
        assertEquals(Step.G, converted.pitch.step)
        assertEquals(4, converted.pitch.octave)
        assertEquals(restTicks, converted.ticks)
        assertEquals(1920, totalTicks(state))
    }

    @Test
    fun edit_selected_note_pitch_alter_duration_octave() {
        val state = freshState()
        state.insertAt(box, 4f, 3f) // negra Sol4
        state.setAlterSelected(1)
        assertEquals(1, (state.currentElement() as Note).pitch.alter)
        state.transposeSelected(1) // -> La♯? La con alter 1 conservado
        val raised = state.currentElement() as Note
        assertEquals(Step.A, raised.pitch.step)
        assertEquals(1, raised.pitch.alter)
        state.transposeSelected(7) // +8ª -> La♯5
        assertEquals(5, (state.currentElement() as Note).pitch.octave)
        state.setDurationSelected(NoteType.EIGHTH)
        assertEquals(NoteType.EIGHTH, (state.currentElement() as Note).duration.type)
        assertEquals(1920, totalTicks(state))
        state.toggleDotSelected()
        assertEquals(1, (state.currentElement() as Note).duration.dots)
        assertEquals(1920, totalTicks(state))
    }

    @Test
    fun insert_after_duration_overflow_is_rejected_and_undo_restores() {
        val state = freshState()
        state.newFigureType = NoteType.WHOLE
        // 3/8 (720 ticks): una redonda (1920) no cabe
        val smallBox = box.copy(ticksPerMeasure = 720)
        val before = state.score
        val changed = state.insertAt(smallBox, 10f, 2f)
        assertFalse(changed)
        assertEquals(before, state.score)
        assertTrue(state.message?.contains("no cabe") == true)

        // inserción válida + deshacer
        state.insertAt(box, 22f, 2f)
        assertTrue(state.score != before)
        assertTrue(state.canUndo)
        state.undo()
        assertEquals(before, state.score)
        assertTrue(state.canRedo)
        state.redo()
        assertTrue(state.score != before)
    }

    @Test
    fun deleting_note_refills_with_rest() {
        val state = freshState()
        state.insertAt(box, 22f, 2f) // negra en tick 960
        state.deleteSelected()
        val els = state.score.parts[0].measures[0].elements
        assertTrue(els.all { it is Rest })
        assertEquals(1920, els.sumOf { it.ticks })
        assertEquals(null, state.selected)
    }

    @Test
    fun tuplet_applied_and_cleared_on_selected_note() {
        val state = freshState()
        state.insertAt(box, 4f, 3f) // negra Sol4 en tick 0
        state.setTupletSelected(3, 2)
        val n = state.currentElement() as Note
        assertTrue(n.duration.isTuplet)
        assertEquals(3, n.duration.actualNotes)
        assertEquals(2, n.duration.normalNotes)
        assertEquals(320, n.ticks) // 480 * 2 / 3
        assertEquals(1920, totalTicks(state))
        state.clearTupletSelected()
        val n2 = state.currentElement() as Note
        assertFalse(n2.duration.isTuplet)
        assertEquals(480, n2.ticks)
        assertEquals(1920, totalTicks(state))
    }

    @Test
    fun chord_tone_added_and_removed_via_state() {
        val state = freshState()
        state.insertAt(box, 4f, 3f) // negra Sol4
        state.addChordToneSelected()
        val chord = state.currentElement() as Chord
        // tercera diatónica sobre Sol4 = Si4 (Do mayor, sin alteración)
        assertEquals(2, chord.pitches.size)
        assertEquals(Step.G, chord.pitches[0].step)
        assertEquals(Step.B, chord.pitches[1].step)
        assertEquals(0, chord.pitches[1].alter)
        assertEquals(480, chord.ticks)
        state.removeChordToneSelected(1)
        val back = state.currentElement()
        assertTrue(back is Note)
        assertEquals(Step.G, (back as Note).pitch.step)
    }

    @Test
    fun set_metadata_updates_title_and_composer() {
        val state = freshState()
        state.setMetadata("Sinfonía nº 1", "  Beethoven ")
        assertEquals("Sinfonía nº 1", state.score.title)
        assertEquals("Beethoven", state.score.composer)
        assertTrue(state.canUndo)
        state.undo()
        assertEquals("Test", state.score.title)
        assertEquals("", state.score.composer)
    }

    @Test
    fun selection_tracking_reports_measure_and_key() {
        val state = freshState()
        assertEquals(null, state.selectedMeasureIndex())
        state.select(ElementRef(0, 0, 0))
        assertEquals(0, state.selectedMeasureIndex())
        assertEquals(0, state.keyAtSelected().fifths)
    }

    // ------------------------------------------------------------------ arrastre de notas

    /** Compás con Dos negras (Do4 en 0, Mi4 en 480) y relleno de una blanca (960) al final. */
    private fun stateWithTwoNotes(): EditorState {
        val q = Duration(NoteType.QUARTER)
        var sc = ScoreOps.normalize(Score.createDefault("Test", 1))
        sc = ScoreOps.putElement(sc, 0, 0, 0, Note(q, Pitch(Step.C, 4))).first
        sc = ScoreOps.putElement(sc, 0, 0, 480, Note(q, Pitch(Step.E, 4))).first
        return EditorState(sc)
    }

    @Test
    fun dragMove_retones_and_repositions_note_within_measure() {
        val state = stateWithTwoNotes()
        // Arrastra la primera nota (Do4) hacia el final (x=30 -> tick ~1387) y sube la altura
        // a y=0 (yUp=4 -> Fa5). El silencio de relleno debe quedarse al final.
        val moved = state.dragMove(box, ElementRef(0, 0, 0), downY = 3f, x = 30f, y = 0f)
        assertTrue(moved)
        val els = state.score.parts[0].measures[0].elements
        // 2 notas + el relleno unificado en un solo silencio (blanca): arrastrar no crea ni destruye nada
        assertEquals(3, els.size)
        assertEquals(1920, els.sumOf { it.ticks })
        assertEquals(64, (els[0] as Note).pitch.midi) // Mi4 ahora va primero
        val movedNote = els[1] as Note
        assertEquals(Step.F, movedNote.pitch.step)
        assertEquals(5, movedNote.pitch.octave)
        assertEquals(77, movedNote.pitch.midi)
        // el relleno (un solo silencio fusionado) se mantiene al final del compás
        val filler = els.drop(2)
        assertTrue(filler.all { it is Rest })
        assertEquals(960, filler.sumOf { it.ticks })
        // la selección sigue a la nota movida
        assertEquals(ElementRef(0, 0, 1), state.selected)
    }

    @Test
    fun dragMove_transposes_chord_by_grabbed_voice() {
        val q = Duration(NoteType.QUARTER)
        var sc = ScoreOps.normalize(Score.createDefault("Test", 1))
        sc = ScoreOps.putElement(
            sc, 0, 0, 0,
            Chord(q, listOf(Pitch(Step.C, 4), Pitch(Step.E, 4)))
        ).first
        sc = ScoreOps.putElement(sc, 0, 0, 480, Note(q, Pitch(Step.G, 4))).first
        val state = EditorState(sc)
        // Agarra la voz grave (Do4, y=5 -> yUp=-1) y arrastra a y=1 (yUp=3 -> Re5):
        // todo el acorde sube 8 grados diatónicos -> Re5 + Fa5
        val moved = state.dragMove(box, ElementRef(0, 0, 0), downY = 5f, x = 22f, y = 1f)
        assertTrue(moved)
        val els = state.score.parts[0].measures[0].elements
        val chord = els.filterIsInstance<Chord>().single()
        assertEquals(2, chord.pitches.size)
        assertEquals(Step.D, chord.pitches[0].step)
        assertEquals(5, chord.pitches[0].octave)
        assertEquals(Step.F, chord.pitches[1].step)
        assertEquals(5, chord.pitches[1].octave)
        assertEquals(74, chord.pitches[0].midi)
        assertEquals(77, chord.pitches[1].midi)
        assertEquals(1920, els.sumOf { it.ticks })
    }

    @Test
    fun dragMove_on_rest_is_rejected_and_score_untouched() {
        val state = freshState()
        val before = state.score
        val moved = state.dragMove(box, ElementRef(0, 0, 0), downY = 2f, x = 22f, y = 1f)
        assertFalse(moved)
        assertEquals(before, state.score)
        assertFalse(state.canUndo)
    }

    @Test
    fun dragMove_is_undoable() {
        val state = stateWithTwoNotes()
        assertTrue(state.dragMove(box, ElementRef(0, 0, 0), downY = 3f, x = 30f, y = 0f))
        assertTrue(state.canUndo)
        state.undo()
        val els = state.score.parts[0].measures[0].elements
        assertEquals(60, (els[0] as Note).pitch.midi) // Do4 recovered
        assertEquals(64, (els[1] as Note).pitch.midi)
    }

    // ------------------------------------------------------------------ ligaduras

    @Test
    fun tie_toggle_on_source_and_removal_from_receiver() {
        val state = stateWithTwoNotes()
        state.select(ElementRef(0, 0, 0))
        assertEquals(TieState.NONE, state.tieStateSelected())
        assertTrue(state.canToggleTieSelected()) // hay una nota siguiente adyacente
        state.toggleTieSelected()
        assertEquals(TieState.START, state.tieStateSelected())
        assertTrue((state.score.parts[0].measures[0].elements[0] as Note).tieToNext)
        assertTrue(state.message?.contains("Ligadura agregada") == true)
        // La segunda figura recibe la ligadura.
        state.select(ElementRef(0, 0, 1))
        assertEquals(TieState.STOP, state.tieStateSelected())
        // Alternar desde la que RECIBE elimina la ligadura de la nota origen.
        state.toggleTieSelected()
        assertFalse((state.score.parts[0].measures[0].elements[0] as Note).tieToNext)
        assertEquals(TieState.NONE, state.tieStateSelected())
        assertTrue(state.canUndo)
    }

    @Test
    fun tie_without_adjacent_next_note_is_rejected_with_message() {
        val state = freshState()
        state.insertAt(box, 4f, 3f) // única negra (Sol4); lo que sigue es silencio de relleno
        assertEquals(TieState.NONE, state.tieStateSelected())
        assertFalse(state.canToggleTieSelected())
        state.toggleTieSelected()
        assertTrue(state.message?.contains("No hay una nota siguiente") == true)
        assertFalse((state.score.parts[0].measures[0].elements.first() as Note).tieToNext)
    }

    @Test
    fun tie_can_cross_a_barline_through_state() {
        val q = Duration(NoteType.QUARTER)
        var sc = ScoreOps.normalize(Score.createDefault("Test", 2))
        // Compás 0 completo con 4 negras; compás 1 empieza con una negra.
        listOf(Step.C, Step.E, Step.G, Step.B).forEachIndexed { i, step ->
            sc = ScoreOps.putElement(sc, 0, 0, i * 480, Note(q, Pitch(step, 4))).first
        }
        sc = ScoreOps.putElement(sc, 0, 1, 0, Note(q, Pitch(Step.C, 5))).first
        val state = EditorState(sc)
        state.select(ElementRef(0, 0, 3)) // última nota del compás 0
        assertTrue(state.canToggleTieSelected()) // destino: primera nota del compás 1
        state.toggleTieSelected()
        assertEquals(TieState.START, state.tieStateSelected())
        state.select(ElementRef(0, 1, 0))
        assertEquals(TieState.STOP, state.tieStateSelected())
    }

    @Test
    fun tie_on_rest_is_not_offered() {
        val state = freshState()
        state.select(ElementRef(0, 0, 0)) // silencio de redonda
        assertEquals(TieState.NONE, state.tieStateSelected())
        assertFalse(state.canToggleTieSelected())
    }
}

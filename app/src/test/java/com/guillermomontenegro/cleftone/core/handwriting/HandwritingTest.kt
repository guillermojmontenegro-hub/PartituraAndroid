package com.guillermomontenegro.cleftone.core.handwriting

import com.guillermomontenegro.cleftone.core.engrave.MeasureBox
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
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

class HandwritingTest {

    // Staff: línea superior en y=0, línea inferior en y=4 (1 unidad = 1 espacio).
    // Clave de Sol: línea inferior = E4 (diatónico 30).
    private val staffTop = 0f
    private val bottomDiatonic = 30

    private fun ctx(pending: Int? = null, key: KeySignature = KeySignature(0)) =
        HandwritingRecognizer.Context(staffTop, bottomDiatonic, key, pending)

    /** Y de pantalla para una nota sobre un grado diatónico (30 = E4 en línea inferior). */
    private fun yOf(diatonic: Int, top: Float = staffTop): Float = top + 4f - (diatonic - bottomDiatonic) / 2f

    private fun filledHead(cx: Float, cy: Float, t0: Long = 0, t1: Long = 200): Stroke =
        Stroke.ellipse(cx, cy, 0.55f, 0.4f, t0, t1, steps = 18, passes = 3, jitter = 0.05f)

    private fun hollowHead(cx: Float, cy: Float, rx: Float = 0.58f, ry: Float = 0.42f, t0: Long = 0, t1: Long = 200): Stroke =
        Stroke.ellipse(cx, cy, rx, ry, t0, t1, steps = 28)

    private fun upStem(x: Float, headCy: Float, t0: Long = 220, t1: Long = 420): Stroke =
        Stroke.line(x + 0.58f, headCy + 0.25f, x + 0.58f, headCy - 2.9f, t0, t1)

    private fun downStem(x: Float, headCy: Float, t0: Long = 220, t1: Long = 420): Stroke =
        Stroke.line(x - 0.58f, headCy - 0.25f, x - 0.58f, headCy + 2.9f, t0, t1)

    private fun flagUp(x: Float, headCy: Float, t0: Long = 450, t1: Long = 600): Stroke {
        val sx = x + 0.58f
        val tip = headCy - 2.9f
        val pts = (0..10).map { i ->
            val t = i / 10f
            StrokePoint(sx + 0.75f * t, tip + 1.2f * t * t)
        }
        return Stroke(pts, t0, t1)
    }

    // ------------------------------------------------------------------ notas

    @Test
    fun quarter_note_up_stem_on_g4() {
        val x = 5f
        val y = yOf(32) // G4: segundo espacio desde abajo? G4 está sobre la 2ª línea -> diatónico 32
        val strokes = listOf(filledHead(x, y), upStem(x, y))
        val symbols = HandwritingRecognizer.recognize(strokes, ctx())
        assertEquals(1, symbols.size)
        val n = symbols[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.QUARTER, n.duration.type)
        assertEquals(Step.G, n.pitch.step)
        assertEquals(4, n.pitch.octave)
        assertEquals(0, n.pitch.alter)
    }

    @Test
    fun half_note_hollow_head() {
        val x = 6f
        val y = yOf(30) // E4 sobre la línea inferior
        val strokes = listOf(hollowHead(x, y), upStem(x, y))
        val n = HandwritingRecognizer.recognize(strokes, ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.HALF, n.duration.type)
        assertEquals(64, n.pitch.midi)
    }

    @Test
    fun whole_note_without_stem() {
        val x = 5f
        val y = yOf(32)
        val strokes = listOf(hollowHead(x, y, rx = 0.8f, ry = 0.42f))
        val n = HandwritingRecognizer.recognize(strokes, ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.WHOLE, n.duration.type)
        assertEquals(67, n.pitch.midi)
    }

    @Test
    fun eighth_and_sixteenth_notes_by_flags() {
        val x = 5f
        val y = yOf(32)
        val eighth = listOf(filledHead(x, y), upStem(x, y), flagUp(x, y, 450, 600))
        val n1 = HandwritingRecognizer.recognize(eighth, ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.EIGHTH, n1.duration.type)

        val sixteenth = listOf(
            filledHead(x, y), upStem(x, y),
            flagUp(x, y, 450, 560),
            flagUp(x, y, 580, 680)
        )
        val n2 = HandwritingRecognizer.recognize(sixteenth, ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.SIXTEENTH, n2.duration.type)
    }

    @Test
    fun down_stem_note_with_flag() {
        val x = 5f
        val y = yOf(34) // B4
        val sx = x - 0.58f
        val tip = y + 2.9f
        val flagPts = (0..10).map { i ->
            val t = i / 10f
            StrokePoint(sx - 0.75f * t, tip - 1.2f * t * t)
        }
        val strokes = listOf(filledHead(x, y), downStem(x, y), Stroke(flagPts, 450, 600))
        val n = HandwritingRecognizer.recognize(strokes, ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.EIGHTH, n.duration.type)
        assertEquals(71, n.pitch.midi) // B4
    }

    @Test
    fun dotted_quarter_note() {
        val x = 5f
        val y = yOf(32)
        val dot = Stroke.ellipse(x + 1.35f, y, 0.12f, 0.12f, 210, 240, steps = 8)
        val strokes = listOf(filledHead(x, y), upStem(x, y), dot)
        val n = HandwritingRecognizer.recognize(strokes, ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.QUARTER, n.duration.type)
        assertEquals(1, n.duration.dots)
        assertEquals(720, n.duration.ticks)
    }

    @Test
    fun snaps_to_staff_lines_and_spaces() {
        // Cabeza ligeramente desviada de un espacio (F4, diatónico 31 -> yUp 0.5, entre línea y espacio?)
        // F4 es diatónico 31 = yUp 0.5: espacio entre línea 1 (E4) y línea 2 (G4) -> y = 3.5
        val x = 5f
        val y = staffTop + 4f - 0.5f + 0.12f // un pelín baja
        val strokes = listOf(filledHead(x, y), upStem(x, y))
        val n = HandwritingRecognizer.recognize(strokes, ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(Step.F, n.pitch.step)
        assertEquals(4, n.pitch.octave)
    }

    // ------------------------------------------------------------------ silencios

    @Test
    fun whole_and_half_rests_by_height() {
        val wholeBar = Stroke.line(5f, 1.0f, 6.2f, 1.0f, 0, 200) // yUp = 3
        val w = HandwritingRecognizer.recognize(listOf(wholeBar), ctx())[0] as HandwritingRecognizer.Symbol.Rest
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.WHOLE, w.duration.type)

        val halfBar = Stroke.line(5f, 3.0f, 6.2f, 3.0f, 0, 200) // yUp = 1
        val h = HandwritingRecognizer.recognize(listOf(halfBar), ctx())[0] as HandwritingRecognizer.Symbol.Rest
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.HALF, h.duration.type)
    }

    private fun zigzag(cx: Float, cy: Float, height: Float, width: Float = 0.9f, t0: Long = 0, t1: Long = 300): Stroke {
        val top = cy - height / 2f
        val bot = cy + height / 2f
        val raw = listOf(
            0f to 0f, 0.8f to 0.18f, 0.15f to 0.42f, 0.85f to 0.66f, 0.2f to 1f
        )
        val pts = ArrayList<StrokePoint>()
        for ((i, pt) in raw.withIndex()) {
            val (fx, fy) = pt
            val tx = cx + (fx - 0.45f) * width
            val ty = top + fy * (bot - top)
            if (i > 0) {
                val (px, py) = raw[i - 1]
                val steps = 4
                for (k in 1..steps) {
                    val u = k / steps.toFloat()
                    pts.add(StrokePoint(
                        cx + ((px + (fx - px) * u) - 0.45f) * width,
                        top + (py + (fy - py) * u) * (bot - top)
                    ))
                }
            } else pts.add(StrokePoint(tx, ty))
        }
        return Stroke(pts, t0, t1)
    }

    @Test
    fun quarter_and_eighth_rests_by_zigzag_position() {
        // Centro alto (yUp ~ 2.6) -> negra
        val high = zigzag(5f, staffTop + 4f - 2.6f, 2.2f)
        val q = HandwritingRecognizer.recognize(listOf(high), ctx())[0] as HandwritingRecognizer.Symbol.Rest
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.QUARTER, q.duration.type)

        // Centro bajo (yUp ~ 1.2) -> corchea
        val low = zigzag(5f, staffTop + 4f - 1.2f, 1.5f)
        val e = HandwritingRecognizer.recognize(listOf(low), ctx())[0] as HandwritingRecognizer.Symbol.Rest
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.EIGHTH, e.duration.type)
    }

    // ------------------------------------------------------------------ alteraciones

    private fun flatStrokes(x: Float, t0: Long = 0): List<Stroke> {
        val stem = Stroke.line(x, 0.9f, x, 2.9f, t0, t0 + 150)
        val loop = Stroke.ellipse(x + 0.55f, 2.4f, 0.35f, 0.32f, t0 + 170, t0 + 320, steps = 18)
        return listOf(stem, loop)
    }

    @Test
    fun flat_is_recognized_as_standalone_symbol() {
        val symbols = HandwritingRecognizer.recognize(flatStrokes(5f), ctx())
        assertEquals(1, symbols.size)
        val a = symbols[0] as HandwritingRecognizer.Symbol.Accidental
        assertEquals(-1, a.alter)
    }

    @Test
    fun sharp_and_natural_by_parallel_verticals() {
        val sharp = listOf(
            Stroke.line(5f, 1.0f, 5f, 3.0f, 0, 150),
            Stroke.line(5.55f, 1.0f, 5.55f, 3.0f, 180, 340),
            Stroke.line(4.8f, 1.6f, 5.75f, 1.5f, 360, 460),
            Stroke.line(4.8f, 2.4f, 5.75f, 2.3f, 480, 580)
        )
        val s = HandwritingRecognizer.recognize(sharp, ctx())
        assertEquals(1, s.size)
        assertEquals(1, (s[0] as HandwritingRecognizer.Symbol.Accidental).alter)

        val natural = listOf(
            Stroke.line(5f, 0.7f, 5f, 2.7f, 0, 150),
            Stroke.line(5.5f, 1.3f, 5.5f, 3.3f, 180, 340)
        )
        val n = HandwritingRecognizer.recognize(natural, ctx())
        assertEquals(1, n.size)
        assertEquals(0, (n[0] as HandwritingRecognizer.Symbol.Accidental).alter)
    }

    @Test
    fun flat_then_note_in_same_group_applies_alteration() {
        val strokes = flatStrokes(5f) + run {
            val x = 6.6f
            val y = yOf(32)
            listOf(filledHead(x, y, 400, 560), upStem(x, y, 580, 760))
        }
        // Comprobamos que se agrupan como un solo símbolo compuesto
        assertEquals(1, StrokeGrouper.group(strokes).size)
        val symbols = HandwritingRecognizer.recognize(strokes, ctx())
        assertEquals(2, symbols.size)
        assertTrue(symbols[0] is HandwritingRecognizer.Symbol.Accidental)
        val n = symbols[1] as HandwritingRecognizer.Symbol.Note
        // El reconocedor reconoce el grupo entero; la altura alterada la aplica InkInterpreter vía pendiente.
        assertEquals(Step.G, n.pitch.step)
    }

    // ------------------------------------------------------------------ agrupación e interpretación

    @Test
    fun grouper_merges_symbol_strokes_and_separates_far_ones() {
        val x = 5f
        val y = yOf(32)
        val note = listOf(filledHead(x, y, 0, 200), upStem(x, y, 220, 400))
        assertEquals(1, StrokeGrouper.group(note).size)

        val later = filledHead(12f, y, 2000, 2200)
        val groups = StrokeGrouper.group(note + later)
        assertEquals(2, groups.size)
        assertEquals(2, groups[0].size)
        assertEquals(1, groups[1].size)
    }

    @Test
    fun interpreter_places_a_note_in_the_middle_of_an_empty_measure() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
            staffTop = staffTop, ticksPerMeasure = 1920,
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
        )
        val x = 22f
        val y = yOf(32)
        val strokes = listOf(filledHead(x, y, 0, 200), upStem(x, y, 220, 420))
        val res = InkInterpreter.interpret(score, strokes, box, null)
        assertTrue(res.inserted)
        assertNotNull(res.ref)
        assertEquals("Negra Sol4", res.message)
        val m = res.score.parts[0].measures[0]
        assertEquals(960, ScoreOps.timeline(m).single { it.element is Note }.start)
        val notes = m.elements.filterIsInstance<Note>()
        assertEquals(1, notes.size)
        assertEquals(67, notes[0].pitch.midi)
        assertEquals(480, notes[0].ticks)
        // el compás sigue completo
        assertEquals(1920, m.elements.sumOf { it.ticks })
        assertEquals(listOf(960, 480, 480), m.elements.map { it.ticks })
        assertNull(res.pendingAlter)
    }

    @Test
    fun drawn_notes_keep_a_handwritten_rest_between_them() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
            staffTop = staffTop, ticksPerMeasure = 1920,
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
        )
        val y1 = yOf(32)
        val r1 = InkInterpreter.interpret(
            score, listOf(filledHead(8f, y1), upStem(8f, y1, 220, 420)), box, null
        )
        assertTrue(r1.inserted)
        val rest = InkInterpreter.interpret(r1.score, listOf(zigzag(22f, staffTop + 1.4f, 2.2f)), box, null)
        assertTrue(rest.inserted)
        val y2 = yOf(30)
        val r2 = InkInterpreter.interpret(
            rest.score, listOf(filledHead(35f, y2), upStem(35f, y2, 220, 420)), box, null
        )
        assertTrue(r2.inserted)
        val m = r2.score.parts[0].measures[0]
        assertEquals(1920, m.elements.sumOf { it.ticks })
        val notes = m.elements.filterIsInstance<Note>()
        assertEquals(2, notes.size)
        assertEquals(NoteType.QUARTER, notes[0].duration.type)
        assertEquals(67, notes[0].pitch.midi)
        assertEquals(64, notes[1].pitch.midi)
        val timeline = ScoreOps.timeline(m)
        assertEquals(listOf(240, 1440), timeline.filter { it.element is Note }.map { it.start })
        val drawn = timeline.single { (it.element as? com.guillermomontenegro.cleftone.core.model.Rest)?.drawn == true }
        assertEquals(960, drawn.start)
        assertEquals(480, drawn.element.ticks)
        val overlap = InkInterpreter.interpret(r2.score,
            listOf(filledHead(22f, y2), upStem(22f, y2, 220, 420)), box, null)
        assertFalse(overlap.inserted)
        assertEquals(r2.score, overlap.score)
    }

    @Test
    fun note_is_rejected_when_no_room_after_the_last_one() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 28f, contentX0 = 4f, contentX1 = 28f,
            staffTop = staffTop, ticksPerMeasure = 1440, // 3/4
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
        )
        val q = Duration(NoteType.QUARTER)
        // Tres negras llenan el compás de 3/4
        var cur = score
        listOf(Step.C, Step.D, Step.E).forEachIndexed { i, step ->
            cur = ScoreOps.putElement(cur, 0, 0, i * 480, Note(q, Pitch(step, 4))).first
        }
        assertEquals(3, cur.parts[0].measures[0].elements.filterIsInstance<Note>().size)
        // Una negra dibujada adicionalmente ya no cabe después de la última
        val y = yOf(32)
        val res = InkInterpreter.interpret(
            cur, listOf(filledHead(10f, y, 0, 200), upStem(10f, y, 220, 420)), box, null
        )
        assertFalse(res.inserted)
        assertTrue(res.message.contains("ya no cabe"))
        assertEquals(cur, res.score)
    }

    @Test
    fun interpreter_holds_pending_accidental_for_next_note() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
            staffTop = staffTop, ticksPerMeasure = 1920,
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(1) // Sol mayor: F#
        )
        // 1) Dibuja un becuadro (natural) -> queda pendiente
        val natural = listOf(
            Stroke.line(8f, 0.7f, 8f, 2.7f, 0, 150),
            Stroke.line(8.5f, 1.3f, 8.5f, 3.3f, 180, 340)
        )
        val r1 = InkInterpreter.interpret(score, natural, box, null)
        assertFalse(r1.inserted)
        assertEquals(0, r1.pendingAlter)
        assertTrue(r1.message.contains("Becuadro"))

        // 2) Dibuja una nota Fa (fdiático 31 -> F4) cerca del inicio
        val x = 16f // tick 720 aprox
        val y = yOf(31)
        val note = listOf(filledHead(x, y, 0, 200), upStem(x, y, 220, 420))
        val r2 = InkInterpreter.interpret(r1.score, note, box, r1.pendingAlter)
        assertTrue(r2.inserted)
        assertNull(r2.pendingAlter)
        val inserted = r2.score.parts[0].measures[0].elements.filterIsInstance<Note>().single()
        assertEquals(Step.F, inserted.pitch.step)
        assertEquals(0, inserted.pitch.alter) // natural anula el Fa# de la armadura
        assertEquals(65, inserted.pitch.midi)
    }

    @Test
    fun flat_and_note_drawn_together_are_altered_by_interpreter() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
            staffTop = staffTop, ticksPerMeasure = 1920,
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
        )
        val x = 6.6f
        val y = yOf(32)
        val strokes = flatStrokes(5f) + listOf(
            filledHead(x, y, 400, 560),
            upStem(x, y, 580, 760)
        )
        val res = InkInterpreter.interpret(score, strokes, box, null)
        assertTrue(res.inserted)
        assertTrue(res.message.contains("Bemol"))
        val note = res.score.parts[0].measures[0].elements.filterIsInstance<Note>().single()
        assertEquals(Step.G, note.pitch.step)
        assertEquals(-1, note.pitch.alter)
        assertEquals(66, note.pitch.midi) // Sol bemol 4
        assertNull(res.pendingAlter)
    }

    @Test
    fun figure_that_does_not_fit_the_measure_is_reported() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 28f, contentX0 = 4f, contentX1 = 28f,
            staffTop = staffTop, ticksPerMeasure = 1440, // 3/4
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
        )
        val x = 10f
        val y = yOf(32)
        val redonda = listOf(hollowHead(x, y, rx = 0.8f, ry = 0.42f))
        val res = InkInterpreter.interpret(score, redonda, box, null)
        assertFalse(res.inserted)
        assertTrue(res.message.contains("no cabe"))
        assertEquals(score, res.score)
    }

    @Test
    fun interpreter_inserts_rest() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
            staffTop = staffTop, ticksPerMeasure = 1920,
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
        )
        val bar = Stroke.line(20f, 1.0f, 21.2f, 1.0f, 0, 200) // silencio de redonda
        val res = InkInterpreter.interpret(score, listOf(bar), box, null)
        assertTrue(res.inserted)
        assertEquals("Silencio de redonda", res.message)
        // la redonda ocupa todo el compás y el resto de silencios de relleno desaparece
        assertEquals(1920, res.score.parts[0].measures[0].elements.sumOf { it.ticks })
        assertTrue(res.score.parts[0].measures[0].elements.any { it is com.guillermomontenegro.cleftone.core.model.Rest })
    }

    @Test
    fun unrecognized_ink_reports_message_and_keeps_score() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
            staffTop = staffTop, ticksPerMeasure = 1920,
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
        )
        val scribble = Stroke.line(20f, 2.0f, 20.2f, 2.1f, 0, 100)
        val res = InkInterpreter.interpret(score, listOf(scribble), box, null)
        assertFalse(res.inserted)
        assertTrue(res.message.contains("No reconocido"))
        assertEquals(score, res.score)
    }

    @Test
    fun usage_with_effective_attributes() {
        // verificación simple de integración con el modelo
        val score = ScoreOps.normalize(Score.createDefault("T", 1))
        val attrs = score.parts[0].effectiveAttributes()[0]
        assertEquals(TimeSignature.COMMON, attrs.timeSignature)
    }

    // ------------------------------------------------------------------ trazos realistas de dedo

    /** Lazo(s) de la cabeza seguidos de la plica (y opcionalmente un corchete) en un solo trazo. */
    private fun singleStrokeNote(
        x: Float,
        cy: Float,
        passes: Int = 1,
        rx: Float = 0.58f,
        ry: Float = 0.42f,
        stem: Boolean = true,
        flag: Boolean = false
    ): Stroke {
        val pts = ArrayList<StrokePoint>()
        for (p in 0 until passes) {
            val from = if (p == 0) 0 else 1
            for (i in from..28) {
                val a = (i.toFloat() / 28) * (Math.PI * 2.0).toFloat()
                pts.add(StrokePoint(x + kotlin.math.cos(a) * rx, cy + kotlin.math.sin(a) * ry))
            }
        }
        if (stem) {
            val sx = x + rx
            val tip = cy - 3.0f
            val steps = 12
            for (i in 1..steps) {
                val t = i.toFloat() / steps
                pts.add(StrokePoint(sx, cy + (tip - cy) * t))
            }
            if (flag) {
                for (i in 1..8) {
                    val t = i / 8f
                    pts.add(StrokePoint(sx + 0.75f * t, tip + 1.2f * t * t))
                }
            }
        }
        return Stroke(pts, 0, 400)
    }

    @Test
    fun single_stroke_quarter_note_loop_and_stem() {
        val x = 5f
        val y = yOf(32)
        val n = HandwritingRecognizer.recognize(listOf(singleStrokeNote(x, y, passes = 2)), ctx())[0]
            as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.QUARTER, n.duration.type)
        assertEquals(Step.G, n.pitch.step)
        assertEquals(4, n.pitch.octave)
    }

    @Test
    fun single_stroke_half_note_hollow_loop_and_stem() {
        val x = 5f
        val y = yOf(30) // E4
        val n = HandwritingRecognizer.recognize(listOf(singleStrokeNote(x, y, passes = 1)), ctx())[0]
            as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.HALF, n.duration.type)
        assertEquals(Step.E, n.pitch.step)
        assertEquals(4, n.pitch.octave)
    }

    @Test
    fun single_stroke_eighth_with_continuous_flag() {
        val x = 5f
        val y = yOf(32)
        val n = HandwritingRecognizer.recognize(listOf(singleStrokeNote(x, y, passes = 2, flag = true)), ctx())[0]
            as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.EIGHTH, n.duration.type)
    }

    @Test
    fun single_stroke_whole_note_hollow_loop_without_stem() {
        val x = 5f
        val y = yOf(32)
        val n = HandwritingRecognizer.recognize(listOf(singleStrokeNote(x, y, passes = 1, stem = false)), ctx())[0]
            as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.WHOLE, n.duration.type)
    }

    @Test
    fun stem_first_then_head_is_recognized() {
        val x = 5f
        val y = yOf(32)
        val pts = ArrayList<StrokePoint>()
        val sx = x + 0.58f
        for (i in 0..12) {
            val t = i / 12f
            pts.add(StrokePoint(sx, y - 2.9f + (y - (y - 2.9f)) * t))
        }
        for (pass in 0..1) {
            for (i in 0..28) {
                if (pass == 1 && i == 0) continue
                val a = (i.toFloat() / 28) * (Math.PI * 2.0).toFloat()
                pts.add(StrokePoint(x + kotlin.math.cos(a) * 0.58f, y + kotlin.math.sin(a) * 0.42f))
            }
        }
        val s = Stroke(pts, 0, 500)
        val n = HandwritingRecognizer.recognize(listOf(s), ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.QUARTER, n.duration.type)
        assertEquals(Step.G, n.pitch.step)
    }

    @Test
    fun scribbled_filled_head_with_separate_stem_is_a_note_not_a_rest() {
        val x = 5f
        val y = yOf(32)
        val fillPts = ArrayList<StrokePoint>()
        // garabato en zigzag dentro de la cabeza (0.9 ss de ancho, 0.6 ss de alto)
        for (k in 0..6) {
            val y = y - 0.3f + k * 0.1f
            val from = if (k % 2 == 0) x - 0.45f else x + 0.45f
            val to = if (k % 2 == 0) x + 0.45f else x - 0.45f
            for (s in 0..6) {
                val t = s / 6f
                fillPts.add(StrokePoint(from + (to - from) * t, y + 0.02f * t * t))
            }
        }
        val scribble = Stroke(fillPts, 0, 250)
        val stem = Stroke.line(x + 0.5f, y + 0.1f, x + 0.5f, y - 2.9f, 280, 450)
        val syms = HandwritingRecognizer.recognize(listOf(scribble, stem), ctx())
        assertEquals(1, syms.size)
        val n = syms[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.QUARTER, n.duration.type)
        assertEquals(Step.G, n.pitch.step)
    }

    @Test
    fun lone_vertical_stroke_is_not_mistaken_for_a_rest() {
        val stem = Stroke.line(5f, 0.5f, 5.05f, 3.7f, 0, 300)
        assertTrue(HandwritingRecognizer.recognize(listOf(stem), ctx()).isEmpty())
    }

    @Test
    fun diagonal_slash_is_not_mistaken_for_a_rest_or_note() {
        val slash = Stroke.line(5f, 0.6f, 6.2f, 3.4f, 0, 300)
        assertTrue(HandwritingRecognizer.recognize(listOf(slash), ctx()).isEmpty())
    }

    @Test
    fun grouper_merges_slowly_drawn_head_and_stem() {
        val x = 5f
        val y = yOf(32)
        val strokes = listOf(
            filledHead(x, y, 0, 200),
            upStem(x, y, 2000, 2200)
        )
        assertEquals(1, StrokeGrouper.group(strokes).size)
        val n = HandwritingRecognizer.recognize(strokes, ctx())[0] as HandwritingRecognizer.Symbol.Note
        assertEquals(com.guillermomontenegro.cleftone.core.model.NoteType.QUARTER, n.duration.type)
    }

    @Test
    fun interpreter_inserts_single_stroke_note() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 2))
        val box = MeasureBox(
            part = 0, measureIndex = 0,
            x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
            staffTop = staffTop, ticksPerMeasure = 1920,
            clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
        )
        val x = 22f
        val y = yOf(32)
        val res = InkInterpreter.interpret(score, listOf(singleStrokeNote(x, y, passes = 2)), box, null)
        assertTrue(res.inserted)
        assertEquals("Negra Sol4", res.message)
        val notes = res.score.parts[0].measures[0].elements.filterIsInstance<Note>()
        assertEquals(1, notes.size)
        assertEquals(67, notes[0].pitch.midi)
    }

    // ------------------------------------------------------------------ ligaduras (arcos)

    /**
     * Arco dibujado a mano de [x0] a [x1]: parabólica suave, esbelta y mayormente horizontal,
     * como traza un usuario al ligar dos figuras.
     */
    private fun handArc(x0: Float, x1: Float, yBase: Float = 2.0f, t0: Long = 0, t1: Long = 400): Stroke {
        val steps = 7
        val pts = (0..steps).map { i ->
            val t = i.toFloat() / steps
            val u = 2f * t - 1f // -1..1
            StrokePoint(x0 + (x1 - x0) * t, yBase + 0.55f * u * u)
        }
        return Stroke(pts, t0, t1)
    }

    private fun tieBox(): MeasureBox = MeasureBox(
        part = 0, measureIndex = 0,
        x0 = 4f, x1 = 40f, contentX0 = 4f, contentX1 = 40f,
        staffTop = staffTop, ticksPerMeasure = 1920,
        clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
    )

    /** X de pantalla para un tick dado (mapeo proporcional del layout). */
    private fun xOfTick(tick: Int): Float = 4f + tick / 1920f * 36f

    @Test
    fun arc_stroke_is_recognized_as_tie() {
        val syms = HandwritingRecognizer.recognize(listOf(handArc(5f, 19f)), ctx())
        assertEquals(1, syms.size)
        val tie = syms[0] as HandwritingRecognizer.Symbol.Tie
        assertEquals(5f, tie.x0, 0.001f)
        assertEquals(19f, tie.x1, 0.001f)
        assertEquals(12f, tie.x, 0.001f)
    }

    @Test
    fun straight_bar_is_not_a_tie() {
        // Una barra recta (silencio u otro trazo) no debe reconocerse como ligadura:
        // la ligadura exige curvatura visible respecto a la recta de sus extremos.
        val bar = Stroke.line(5f, 2f, 19f, 2f, 0, 400)
        val syms = HandwritingRecognizer.recognize(listOf(bar), ctx())
        assertFalse(syms.any { it is HandwritingRecognizer.Symbol.Tie })
    }

    @Test
    fun note_heads_and_stems_are_not_ties() {
        val x = 8f
        val y = yOf(32)
        val syms = HandwritingRecognizer.recognize(listOf(filledHead(x, y), upStem(x, y)), ctx())
        assertFalse(syms.any { it is HandwritingRecognizer.Symbol.Tie })
        assertTrue(syms.any { it is HandwritingRecognizer.Symbol.Note })
    }

    @Test
    fun apply_ties_links_two_adjacent_notes_under_the_arc() {
        var score = ScoreOps.normalize(Score.createDefault("Test", 1))
        score = ScoreOps.putElement(score, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4))).first
        score = ScoreOps.putElement(score, 0, 0, 480, Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4))).first
        val box = tieBox()
        // Arco de tick 0 a tick 480 (x = 4 y x = 13).
        val (tied, ref) = InkInterpreter.applyTies(score, listOf(box), xOfTick(0), xOfTick(480))
        assertNotNull(ref)
        assertEquals(1, ref!!.index)
        val els = tied.parts[0].measures[0].elements
        assertTrue((els[0] as Note).tieToNext)
        assertTrue(ScoreOps.isTieStop(tied, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1)))
        // Idempotente: volver a aplicar sobre el mismo arco no duplica ligaduras.
        val (tied2, ref2) = InkInterpreter.applyTies(tied, listOf(box), xOfTick(0), xOfTick(480))
        assertNotNull(ref2)
        val first = ScoreOps.elementAt(tied2, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0))
        assertTrue((first as Note).tieToNext)
        assertEquals(tied.parts[0].measures[0].elements.size, tied2.parts[0].measures[0].elements.size)
    }

    @Test
    fun apply_ties_does_not_link_across_a_rest() {
        // Negra en 0, silencio en 480, negra en 960: el arco las cubre pero no son adyacentes.
        var score = ScoreOps.normalize(Score.createDefault("Test", 1))
        score = ScoreOps.putElement(score, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4))).first
        score = ScoreOps.putElement(score, 0, 0, 960, Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4))).first
        val box = tieBox()
        val (tied, ref) = InkInterpreter.applyTies(score, listOf(box), xOfTick(0), xOfTick(960))
        assertNull(ref)
        val first = ScoreOps.elementAt(tied, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0))
        assertFalse((first as Note).tieToNext)
    }

    @Test
    fun apply_ties_with_arc_over_a_single_note_does_nothing() {
        var score = ScoreOps.normalize(Score.createDefault("Test", 1))
        score = ScoreOps.putElement(score, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4))).first
        score = ScoreOps.putElement(score, 0, 0, 480, Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4))).first
        val box = tieBox()
        // Arco corto: solo cubre la primera negra (tick 300 + margen 120 < 480).
        val (tied, ref) = InkInterpreter.applyTies(score, listOf(box), xOfTick(0), xOfTick(300))
        assertNull(ref)
        val first = ScoreOps.elementAt(tied, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0))
        assertFalse((first as Note).tieToNext)
    }

    private fun tieBox1(): MeasureBox = MeasureBox(
        part = 0, measureIndex = 1,
        x0 = 40f, x1 = 76f, contentX0 = 44f, contentX1 = 76f,
        staffTop = staffTop, ticksPerMeasure = 1920,
        clefBottomDiatonic = bottomDiatonic, key = KeySignature(0)
    )

    /** X de pantalla para un tick dado dentro de [box] (mapeo proporcional del layout). */
    private fun xOfTickIn(box: MeasureBox, tick: Int): Float =
        box.contentX0 + tick / box.ticksPerMeasure.toFloat() * (box.contentX1 - box.contentX0)

    /** Compás 0 lleno de negras (última en tick 1440) y compás 1 con una negra en tick 0. */
    private fun twoMeasureScore(): com.guillermomontenegro.cleftone.core.model.Score {
        var s = ScoreOps.normalize(Score.createDefault("Test", 2))
        s = ScoreOps.putElement(s, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4))).first
        s = ScoreOps.putElement(s, 0, 0, 480, Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4))).first
        s = ScoreOps.putElement(s, 0, 0, 960, Note(Duration(NoteType.QUARTER), Pitch(Step.G, 4))).first
        s = ScoreOps.putElement(s, 0, 0, 1440, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 5))).first
        s = ScoreOps.putElement(s, 0, 1, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 5))).first
        return s
    }

    @Test
    fun apply_ties_accepts_an_arc_between_measures() {
        val score = twoMeasureScore()
        val box0 = tieBox()
        val box1 = tieBox1()
        // Arco de la última negra del compás 0 (tick 1440) a la primera del compás 1 (tick 0).
        val (tied, ref) = InkInterpreter.applyTies(
            score, listOf(box0, box1), xOfTickIn(box0, 1440), xOfTickIn(box1, 0)
        )
        assertNotNull(ref)
        assertEquals(com.guillermomontenegro.cleftone.core.model.ElementRef(0, 1, 0), ref)
        val lastOfFirst = ScoreOps.elementAt(tied, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 3))
        assertTrue((lastOfFirst as Note).tieToNext)
        assertTrue(ScoreOps.isTieStop(tied, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 1, 0)))
        // Las negras anteriores no se ligan: el arco solo cubre el par fronterizo.
        val prev = ScoreOps.elementAt(tied, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 2))
        assertFalse((prev as Note).tieToNext)
    }

    @Test
    fun apply_ties_does_not_cross_a_rest_at_the_start_of_the_next_measure() {
        var score = twoMeasureScore()
        // Sustituir el inicio del compás 1 por un silencio: la negra queda en tick 480.
        score = ScoreOps.putElement(score, 0, 1, 0, Rest(Duration(NoteType.QUARTER))).first
        score = ScoreOps.putElement(score, 0, 1, 480, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 5))).first
        val box0 = tieBox()
        val box1 = tieBox1()
        val (tied, ref) = InkInterpreter.applyTies(
            score, listOf(box0, box1), xOfTickIn(box0, 1440), xOfTickIn(box1, 480)
        )
        assertNull(ref)
        val lastOfFirst = ScoreOps.elementAt(tied, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 3))
        assertFalse((lastOfFirst as Note).tieToNext)
    }

    @Test
    fun interpret_reports_ties_and_apply_ties_links_the_drawn_notes() {
        val score = ScoreOps.normalize(Score.createDefault("Test", 1))
        val box = tieBox()
        val y = yOf(32)
        val strokes = listOf(
            filledHead(box.contentX0, y, 0, 200), upStem(box.contentX0, y, 220, 420),
            filledHead(box.contentX0 + (box.contentX1 - box.contentX0) / 4f, y, 500, 700),
            upStem(box.contentX0 + (box.contentX1 - box.contentX0) / 4f, y, 720, 920),
            // Arco debajo del pentagrama: queda en su propio grupo (lejos de las cabezas).
            handArc(box.contentX0, box.contentX0 + (box.contentX1 - box.contentX0) / 4f,
                yBase = 4.6f, t0 = 1000, t1 = 1400)
        )
        val res = InkInterpreter.interpret(score, strokes, box, null)
        assertTrue(res.inserted)
        assertEquals(1, res.ties.size)
        // Flujo de commitInk: aplicar cada ligadura reconocida sobre el resultado.
        var cur = res.score
        var lastRef: com.guillermomontenegro.cleftone.core.model.ElementRef? = null
        for ((x0, x1) in res.ties) {
            val (ns, r) = InkInterpreter.applyTies(cur, listOf(box), x0, x1)
            cur = ns
            lastRef = r
        }
        assertNotNull(lastRef)
        val els = cur.parts[0].measures[0].elements
        assertEquals(2, els.filterIsInstance<Note>().size)
        assertTrue((els[0] as Note).tieToNext)
        assertTrue(ScoreOps.isTieStop(cur, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1)))
    }
}

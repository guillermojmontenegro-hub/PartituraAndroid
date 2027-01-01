package com.guillermomontenegro.cleftone.core

import com.guillermomontenegro.cleftone.core.io.AbcCodec
import com.guillermomontenegro.cleftone.core.io.LilyPondCodec
import com.guillermomontenegro.cleftone.core.io.MeiCodec
import com.guillermomontenegro.cleftone.core.io.MidiCodec
import com.guillermomontenegro.cleftone.core.io.MusicXmlCodec
import com.guillermomontenegro.cleftone.core.io.Samples
import com.guillermomontenegro.cleftone.core.io.ScoreCodecs
import com.guillermomontenegro.cleftone.core.io.ScoreFormat
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreCodecTest {

    private fun loadSample(id: String): Score {
        val s = Samples.score(id)
        assertNotNull("La muestra $id debe cargar", s)
        return s!!
    }

    private fun assertMeasuresComplete(score: Score, label: String) {
        for (part in score.parts) {
            val attrs = part.effectiveAttributes()
            part.measures.forEachIndexed { mi, m ->
                val sum = m.elements.sumOf { it.ticks }
                assertEquals("$label: compás $mi de ${part.name} incompleto", attrs[mi].timeSignature.ticksPerMeasure, sum)
            }
        }
    }

    @Test
    fun samples_load_and_are_complete() {
        for (sample in Samples.all) {
            val score = Samples.score(sample.id)
            assertNotNull("Muestra ${sample.id} nula", score)
            assertTrue("Muestra ${sample.id} sin partes", score!!.parts.isNotEmpty())
            assertMeasuresComplete(score, sample.id)
        }
    }

    @Test
    fun ode_to_joy_first_measure() {
        val score = loadSample("oda")
        val part = score.parts.first()
        assertEquals(8, part.measures.size)
        val notes = part.measures.first().elements.filterIsInstance<Note>()
        assertEquals(4, notes.size)
        assertEquals(listOf(64, 64, 65, 67), notes.map { it.pitch.midi })
        assertEquals(listOf(480, 480, 480, 480), notes.map { it.ticks })
        // cuarto compás: E3/2 D/2 D2
        val m4 = part.measures[3].elements.filterIsInstance<Note>()
        assertEquals(listOf(720, 240, 960), m4.map { it.ticks })
        assertEquals(listOf(64, 62, 62), m4.map { it.pitch.midi })
    }

    @Test
    fun arpeggio_in_g_uses_f_sharp_from_key() {
        val score = loadSample("arpegios")
        val part = score.parts.first()
        val all = part.measures.flatMap { it.elements }.filterIsInstance<Note>()
        assertTrue(all.any { it.pitch.step == Step.F && it.pitch.alter == 1 })
        // g8 al final = redonda
        assertEquals(1920, part.measures.last().elements.last().ticks)
    }

    @Test
    fun musicxml_roundtrip_preserves_content() {
        val score = loadSample("oda")
        val xml = MusicXmlCodec.encode(score)
        val back = MusicXmlCodec.decode(xml, "oda.musicxml")
        assertEquals(score.title, back.title)
        assertEquals(score.parts.size, back.parts.size)
        val a = score.parts[0].measures.flatMap { it.elements }
        val b = back.parts[0].measures.flatMap { it.elements }
        assertEquals(a.size, b.size)
        assertEquals(
            a.filterIsInstance<Note>().map { it.pitch.midi to it.ticks },
            b.filterIsInstance<Note>().map { it.pitch.midi to it.ticks }
        )
        assertMeasuresComplete(back, "musicxml")
    }

    @Test
    fun mxl_roundtrip_and_detection() {
        val score = loadSample("escala")
        val mxl = MusicXmlCodec.encodeMxl(score)
        assertEquals(ScoreFormat.MXL, ScoreCodecs.detectImportFormat(mxl, null))
        val back = ScoreCodecs.decode(mxl, null)
        assertEquals(score.parts[0].measures.size, back.parts[0].measures.size)
        assertEquals(
            score.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi },
            back.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi }
        )
        // ScoreCodecs.encode debe producir un ZIP real para MXL (no XML plano).
        val viaCodecs = ScoreCodecs.encode(score, ScoreFormat.MXL)
        assertEquals('P'.code.toByte(), viaCodecs[0])
        assertEquals('K'.code.toByte(), viaCodecs[1])
        assertEquals(ScoreFormat.MXL, ScoreCodecs.detectImportFormat(viaCodecs, null))
        assertEquals(
            score.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi },
            ScoreCodecs.decode(viaCodecs, null).parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi }
        )
    }

    @Test
    fun musicxml_parses_chord_rest_and_accidental() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <score-partwise version="4.0">
              <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
              <part id="P1">
                <measure number="1">
                  <attributes>
                    <divisions>480</divisions>
                    <key><fifths>0</fifths></key>
                    <time><beats>4</beats><beat-type>4</beat-type></time>
                    <clef><sign>G</sign><line>2</line></clef>
                  </attributes>
                  <note><pitch><step>C</step><octave>4</octave></pitch><duration>480</duration><type>quarter</type></note>
                  <note><chord/><pitch><step>E</step><octave>4</octave></pitch><duration>480</duration><type>quarter</type></note>
                  <note><chord/><pitch><step>G</step><octave>4</octave></pitch><duration>480</duration><type>quarter</type></note>
                  <note><pitch><step>F</step><alter>1</alter><octave>4</octave></pitch><duration>480</duration><type>quarter</type></note>
                  <note><rest/><duration>960</duration><type>half</type></note>
                </measure>
              </part>
            </score-partwise>
        """.trimIndent()
        val score = MusicXmlCodec.decode(xml.toByteArray(), "chord.xml")
        val part = score.parts.first()
        assertEquals("Piano", part.name)
        val elements = part.measures.first().elements
        assertEquals(1920, elements.sumOf { it.ticks })
        val chord = elements[0] as com.guillermomontenegro.cleftone.core.model.Chord
        assertEquals(listOf(60, 64, 67), chord.pitches.map { it.midi })
        val fSharp = elements[1] as Note
        assertEquals(66, fSharp.pitch.midi)
        assertEquals(1, fSharp.pitch.alter)
        assertTrue(elements[2] is Rest)
        assertEquals(960, elements[2].ticks)
    }

    @Test
    fun midi_roundtrip() {
        val score = loadSample("oda")
        val midi = MidiCodec.encode(score)
        assertTrue(midi.size > 30)
        assertEquals("MThd", String(midi, 0, 4, Charsets.ISO_8859_1))
        assertEquals(ScoreFormat.MIDI, ScoreCodecs.detectImportFormat(midi, null))
        val back = MidiCodec.decode(midi, "oda.mid")
        val pitches = back.parts.flatMap { it.measures }.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi }
        val expected = score.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi }
        assertEquals(expected, pitches)
        assertMeasuresComplete(back, "midi")
    }

    @Test
    fun midi_roundtrip_with_chord() {
        val score = Score(
            title = "Acorde",
            parts = listOf(
                com.guillermomontenegro.cleftone.core.model.Part(
                    "P1", "Voz",
                    listOf(
                        com.guillermomontenegro.cleftone.core.model.Measure(
                            listOf(
                                com.guillermomontenegro.cleftone.core.model.Chord(
                                    com.guillermomontenegro.cleftone.core.model.Duration(com.guillermomontenegro.cleftone.core.model.NoteType.WHOLE),
                                    listOf(Pitch(Step.C, 4), Pitch(Step.E, 4), Pitch(Step.G, 4))
                                )
                            )
                        )
                    )
                )
            )
        )
        val back = MidiCodec.decode(MidiCodec.encode(score), null)
        val chord = back.parts[0].measures[0].elements.filterIsInstance<com.guillermomontenegro.cleftone.core.model.Chord>().firstOrNull()
        assertNotNull(chord)
        assertEquals(listOf(60, 64, 67), chord!!.pitches.map { it.midi })
    }

    @Test
    fun abc_roundtrip() {
        val score = loadSample("escala")
        val abc = AbcCodec.encode(score)
        val text = abc.toString(Charsets.UTF_8)
        assertTrue(text.contains("K:C"))
        assertTrue(text.contains("L:1/8"))
        val back = AbcCodec.decode(abc, "escala.abc")
        val a = score.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi to it.ticks }
        val b = back.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi to it.ticks }
        assertEquals(a, b)
        assertMeasuresComplete(back, "abc")
    }

    @Test
    fun abc_handles_accidentals_octaves_and_rests() {
        val abc = """
            X:1
            T:Prueba
            M:4/4
            L:1/4
            K:G
            ^F _B =C c' | C, z2 z |]
        """.trimIndent()
        val score = AbcCodec.decode(abc.toByteArray(), "t.abc")
        val els = score.parts[0].measures[0].elements
        val n0 = els[0] as Note
        assertEquals(Step.F, n0.pitch.step); assertEquals(1, n0.pitch.alter); assertEquals(4, n0.pitch.octave)
        val n1 = els[1] as Note
        assertEquals(Step.B, n1.pitch.step); assertEquals(-1, n1.pitch.alter)
        val n2 = els[2] as Note
        assertEquals(0, n2.pitch.alter) // =C natural pese a la armadura de Sol
        val n3 = els[3] as Note
        assertEquals(Step.C, n3.pitch.step); assertEquals(6, n3.pitch.octave) // c'
        assertEquals(2, score.parts[0].measures.size)
        val els2 = score.parts[0].measures[1].elements
        val n4 = els2[0] as Note
        assertEquals(3, n4.pitch.octave) // ,C = C3
        assertEquals(2, els2.count { it is Rest })
        assertEquals(1920, els2.sumOf { it.ticks })
    }

    @Test
    fun mei_roundtrip() {
        val score = loadSample("oda")
        val mei = MeiCodec.encode(score)
        assertTrue(mei.toString(Charsets.UTF_8).contains("<mei"))
        assertEquals(ScoreFormat.MEI, ScoreCodecs.detectImportFormat(mei, null))
        val back = MeiCodec.decode(mei, "oda.mei")
        val a = score.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi to it.ticks }
        val b = back.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().map { it.pitch.midi to it.ticks }
        assertEquals(a, b)
        assertMeasuresComplete(back, "mei")
    }

    @Test
    fun lilypond_export_smoke() {
        val ly = LilyPondCodec.encode(loadSample("oda")).toString(Charsets.UTF_8)
        assertTrue(ly.contains("\\version"))
        assertTrue(ly.contains("\\time 4/4"))
        assertTrue(ly.contains("\\key c \\major"))
        assertTrue(ly.contains("e'4"))
        assertTrue(ly.contains("\\clef treble"))
    }

    @Test
    fun musicxml_roundtrip_preserves_composer() {
        val score = loadSample("oda").copy(title = "Oda a la alegría", composer = "L. v. Beethoven")
        val back = MusicXmlCodec.decode(MusicXmlCodec.encode(score), "oda.musicxml")
        assertEquals("Oda a la alegría", back.title)
        assertEquals("L. v. Beethoven", back.composer)
    }

    @Test
    fun musicxml_roundtrip_preserves_tuplet() {
        val base = ScoreOps.normalize(Score.createDefault("Tuplet", 1))
        val tupletEighth = Duration(NoteType.EIGHTH, 0, 3, 2) // 3 corcheas en el tiempo de 2 = 160 ticks
        val (s1, _) = ScoreOps.putElement(base, 0, 0, 0, Note(tupletEighth, Pitch(Step.C, 4)))
        val xml = MusicXmlCodec.encode(s1)
        val text = xml.toString(Charsets.UTF_8)
        assertTrue(text.contains("<actual-notes>3</actual-notes>"))
        assertTrue(text.contains("<normal-notes>2</normal-notes>"))
        val back = MusicXmlCodec.decode(xml, "tuplet.musicxml")
        val note = back.parts[0].measures[0].elements.filterIsInstance<Note>().first()
        assertTrue(note.duration.isTuplet)
        assertEquals(3, note.duration.actualNotes)
        assertEquals(2, note.duration.normalNotes)
        assertEquals(160, note.ticks)
    }

    @Test
    fun lilypond_export_includes_tuplet_directive() {
        val base = ScoreOps.normalize(Score.createDefault("Tuplet", 1))
        val (s1, _) = ScoreOps.putElement(
            base, 0, 0, 0,
            Note(Duration(NoteType.EIGHTH, 0, 3, 2), Pitch(Step.C, 4))
        )
        val ly = LilyPondCodec.encode(s1).toString(Charsets.UTF_8)
        assertTrue(ly.contains("\\tuplet 3/2"))
    }

    @Test
    fun detect_formats() {
        val oda = loadSample("oda")
        assertEquals(ScoreFormat.MUSICXML, ScoreCodecs.detectImportFormat(MusicXmlCodec.encode(oda), "x.xml"))
        assertEquals(ScoreFormat.ABC, ScoreCodecs.detectImportFormat(AbcCodec.encode(oda), null))
        assertEquals(ScoreFormat.MIDI, ScoreCodecs.detectImportFormat(MidiCodec.encode(oda), null))
        assertEquals(ScoreFormat.MEI, ScoreCodecs.detectImportFormat(MeiCodec.encode(oda), null))
    }

    // ------------------------------------------------------------------ ligaduras

    /** Compás 4/4: Do4 ligada a Mi4, con relleno de una blanca. */
    private fun scoreWithTie(): Score {
        var s = ScoreOps.normalize(Score.createDefault("Ligadura", 1))
        s = ScoreOps.putElement(s, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4))).first
        s = ScoreOps.putElement(s, 0, 0, 480, Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4))).first
        return ScoreOps.toggleTie(s, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0)).first
    }

    /** Cadena Do4 - Mi4 - Sol4: la nota del medio recibe y envía ligadura. */
    private fun scoreWithChainedTie(): Score {
        var s = ScoreOps.normalize(Score.createDefault("Cadena", 1))
        s = ScoreOps.putElement(s, 0, 0, 0, Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4))).first
        s = ScoreOps.putElement(s, 0, 0, 480, Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4))).first
        s = ScoreOps.putElement(s, 0, 0, 960, Note(Duration(NoteType.QUARTER), Pitch(Step.G, 4))).first
        s = ScoreOps.toggleTie(s, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 0)).first
        return ScoreOps.toggleTie(s, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1)).first
    }

    @Test
    fun musicxml_tie_roundtrip() {
        val score = scoreWithTie()
        val xml = MusicXmlCodec.encode(score)
        val text = xml.toString(Charsets.UTF_8)
        assertTrue(text.contains("<tie type=\"start\"/>"))
        val back = MusicXmlCodec.decode(xml, "ligadura.musicxml")
        val els = back.parts[0].measures[0].elements
        assertEquals(3, els.size) // Do4, Mi4, blanca de relleno
        assertTrue((els[0] as Note).tieToNext)
        assertTrue(ScoreOps.isTieStop(back, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 1)))
        assertFalse((els[1] as Note).tieToNext)
    }

    @Test
    fun musicxml_chained_tie_roundtrip() {
        val score = scoreWithChainedTie()
        val xml = MusicXmlCodec.encode(score)
        val text = xml.toString(Charsets.UTF_8)
        // La nota intermedia recibe y envía: la convención MusicXML escribe stop antes de start.
        val stopIdx = text.indexOf("<tie type=\"stop\"/>")
        val lastStartIdx = text.lastIndexOf("<tie type=\"start\"/>")
        assertTrue(stopIdx >= 0)
        assertTrue(stopIdx < lastStartIdx)
        val back = MusicXmlCodec.decode(xml, "cadena.musicxml")
        val els = back.parts[0].measures[0].elements
        assertEquals(4, els.size)
        assertTrue((els[0] as Note).tieToNext) // Do4 -> Mi4
        assertTrue((els[1] as Note).tieToNext) // Mi4 -> Sol4 (recibe y envía)
        assertTrue(ScoreOps.isTieStop(back, com.guillermomontenegro.cleftone.core.model.ElementRef(0, 0, 2)))
        assertFalse((els[2] as Note).tieToNext)
    }

    @Test
    fun abc_export_marks_ties_with_hyphen() {
        val abc = AbcCodec.encode(scoreWithTie())
        val text = abc.toString(Charsets.UTF_8)
        // El sufijo "-" va pegado al token de la figura origen (Do4 negra con L:1/8 = C2).
        assertTrue(text.contains("C2- "))
        // El decodificador de ABC ignora el marcador: el contenido musical no se rompe.
        val back = AbcCodec.decode(abc, "ligadura.abc")
        val els = back.parts[0].measures[0].elements
        assertEquals(1920, els.sumOf { it.ticks })
        assertFalse((els[0] as Note).tieToNext) // ABC: solo exportación de ligaduras
    }

    @Test
    fun mei_export_uses_tie_attributes() {
        val mei = MeiCodec.encode(scoreWithTie()).toString(Charsets.UTF_8)
        assertTrue(mei.contains("tie=\"i\"")) // inicio
        assertTrue(mei.contains("tie=\"t\"")) // fin
        // Cadena: la figura intermedia encadena con tie="m".
        val chained = MeiCodec.encode(scoreWithChainedTie()).toString(Charsets.UTF_8)
        assertTrue(chained.contains("tie=\"m\""))
    }

    @Test
    fun lilypond_export_appends_tilde_to_first_note_of_pair() {
        val ly = LilyPondCodec.encode(scoreWithTie()).toString(Charsets.UTF_8)
        // "~" sobre la primera nota de la ligadura (Do4 negra = c'4 en LilyPond).
        assertTrue(ly.contains("c'4~"))
        assertFalse(ly.contains("e'4~")) // la figura que recibe no lleva "~"
    }
}

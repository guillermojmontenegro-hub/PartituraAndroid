package com.guillermomontenegro.cleftone.core

import com.guillermomontenegro.cleftone.core.io.MusicXmlCodec
import com.guillermomontenegro.cleftone.core.io.ScoreCodecs
import com.guillermomontenegro.cleftone.core.io.ScoreFormat
import com.guillermomontenegro.cleftone.core.io.ScoreFormatException
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class MuseScoreCodecTest {
    private val scoreXml = """
        <?xml version="1.0" encoding="UTF-8"?>
        <museScore version="4.00">
          <Score>
            <metaTag name="workTitle">Dúo</metaTag>
            <metaTag name="composer">Ana</metaTag>
            <Part><Staff id="1"/><Staff id="2"><defaultClef>F</defaultClef></Staff><trackName>Piano</trackName></Part>
            <Staff id="1">
              <Measure>
                <voice>
                  <TimeSig><sigN>3</sigN><sigD>4</sigD></TimeSig>
                  <KeySig><accidental>-2</accidental></KeySig>
                  <Chord><durationType>quarter</durationType><dots>1</dots>
                    <Note><pitch>70</pitch><tpc>12</tpc></Note>
                    <Note><pitch>74</pitch><tpc>16</tpc></Note>
                  </Chord>
                  <Rest><durationType>quarter</durationType><dots>1</dots></Rest>
                </voice>
                <voice>
                  <Chord><durationType>half</durationType><dots>1</dots><Note><pitch>60</pitch><tpc>14</tpc></Note></Chord>
                </voice>
              </Measure>
            </Staff>
            <Staff id="2">
              <Measure><voice><Rest><durationType>measure</durationType></Rest></voice></Measure>
            </Staff>
          </Score>
        </museScore>
    """.trimIndent()

    @Test fun readsMscxAndRetainsNotesAfterMusicXmlStorage() {
        val score = ScoreCodecs.decode(scoreXml.toByteArray(), "duo.MSCX")
        assertEquals("Dúo", score.title)
        assertEquals("Ana", score.composer)
        assertEquals(3, score.parts.size)
        val chord = score.parts[0].measures.single().elements.first() as Chord
        assertEquals(listOf(Pitch(Step.B, 4, -1), Pitch(Step.D, 5)), chord.pitches)
        assertEquals(720, chord.ticks)
        assertTrue(score.parts[0].measures.single().elements.last() is Rest)
        assertEquals(60, (score.parts[1].measures.single().elements.first() as Note).pitch.midi)
        assertEquals(Clef.BASS, score.parts[2].clef)
        assertEquals(TimeSignature(3, 4), score.parts[2].measures.single().attributes?.timeSignature)
        assertEquals(1440, score.parts[2].measures.single().elements.sumOf { it.ticks })

        val saved = MusicXmlCodec.decode(MusicXmlCodec.encode(score))
        assertEquals(chord.pitches, (saved.parts[0].measures.single().elements.first() as Chord).pitches)
    }

    @Test fun findsMscxInCompressedScoreEvenWithoutExtension() {
        val bytes = zip(
            "other.mscx" to "<not-a-score/>",
            "META-INF/container.xml" to """<container><rootfiles><rootfile full-path="Duo.MSCX"/></rootfiles></container>""",
            "Duo.MSCX" to scoreXml
        )
        assertEquals(ScoreFormat.MUSESCORE, ScoreCodecs.detectImportFormat(bytes, "download"))
        assertEquals("Dúo", ScoreCodecs.decode(bytes, "duo.mscz").title)
        assertEquals(ScoreFormat.MUSESCORE, ScoreCodecs.detectImportFormat(scoreXml.toByteArray(), "duo.xml"))
        assertFalse(ScoreCodecs.exportable().contains(ScoreFormat.MUSESCORE))
    }

    @Test fun doesNotMistakeOtherDocumentsForScores() {
        assertNull(ScoreCodecs.detectImportFormat(zip("readme.txt" to "hello"), "document.zip"))
        assertNull(ScoreCodecs.detectImportFormat("%PDF-1.7".toByteArray(), "document.pdf"))
    }

    @Test(expected = ScoreFormatException::class)
    fun rejectsMsczWithoutScore() {
        ScoreCodecs.decode(zip("readme.txt" to "hello"), "missing.mscz")
    }

    @Test(expected = ScoreFormatException::class)
    fun rejectsMscxWithDoctype() {
        val xml = scoreXml.replace("<museScore", "<!DOCTYPE museScore><museScore")
        ScoreCodecs.decode(xml.toByteArray(), "doctype.mscx")
    }

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((path, content) in entries) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }
}

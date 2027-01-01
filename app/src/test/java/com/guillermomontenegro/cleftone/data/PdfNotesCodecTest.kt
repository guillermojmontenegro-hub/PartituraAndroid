package com.guillermomontenegro.cleftone.data

import com.guillermomontenegro.cleftone.core.model.PdfNote
import com.guillermomontenegro.cleftone.core.model.ReadingPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream

class PdfNotesCodecTest {

    @Test
    fun round_trips_pen_and_text_notes() {
        val notes = listOf(
            PdfNote(0, listOf(ReadingPoint(0.1f, 0.2f), ReadingPoint(0.3f, 0.4f), ReadingPoint(0.5f, 0.25f))),
            PdfNote(2, listOf(ReadingPoint(0.75f, 0.5f)), text = "Revisar compás 12"),
            PdfNote(2, listOf(ReadingPoint(0f, 0f)), text = "")
        )
        val out = ByteArrayOutputStream()
        PdfNotesCodec.write(notes, out)
        val restored = PdfNotesCodec.read(ByteArrayInputStream(out.toByteArray()))
        assertEquals(notes, restored)
    }

    @Test
    fun round_trips_empty_list() {
        val out = ByteArrayOutputStream()
        PdfNotesCodec.write(emptyList(), out)
        val restored = PdfNotesCodec.read(ByteArrayInputStream(out.toByteArray()))
        assertTrue(restored.isEmpty())
    }

    @Test
    fun rejects_unknown_version() {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply {
            writeInt(99)
            writeInt(0)
            flush()
        }
        var threw = false
        try {
            PdfNotesCodec.read(ByteArrayInputStream(out.toByteArray()))
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }
}

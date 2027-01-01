package com.guillermomontenegro.cleftone.ui.reader

import androidx.compose.ui.geometry.Offset
import com.guillermomontenegro.cleftone.core.engrave.MeasureBox
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.ReadingNote
import com.guillermomontenegro.cleftone.core.model.ReadingPoint
import com.guillermomontenegro.cleftone.data.ReadingNotesCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

class ReadingNotesTest {
    private val box = MeasureBox(1, 3, 10f, 30f, 12f, 29f, 4f, 1920, 30, KeySignature())
    private val text = ReadingNote(1, 3, listOf(ReadingPoint(0.5f, -1.5f)), "Más suave · ♩ = 72")
    private val line = ReadingNote(0, 2, listOf(ReadingPoint(0f, 1f), ReadingPoint(1.1f, 3.5f)))

    private fun encode(notes: List<ReadingNote>) = ByteArrayOutputStream().apply {
        ReadingNotesCodec.write(notes, this)
    }.toByteArray()

    @Test
    fun text_and_strokes_round_trip_preserves_order_staff_and_measure() {
        val notes = listOf(text, line, line.copy(points = line.points.take(1)))
        assertEquals(notes, ReadingNotesCodec.read(encode(notes).inputStream()))
    }

    @Test
    fun deleting_last_annotation_persists_empty_list() {
        assertTrue(ReadingNotesCodec.read(encode(emptyList()).inputStream()).isEmpty())
    }

    @Test
    fun truncated_data_is_not_treated_as_empty() {
        val bytes = encode(listOf(text, line))
        assertTrue(runCatching { ReadingNotesCodec.read(bytes.dropLast(1).toByteArray().inputStream()) }.isFailure)
    }

    @Test
    fun annotation_follows_measure_after_wrap_and_zoom() {
        val position = Offset(20f, 2.5f)
        val anchor = box.anchor(position)
        assertEquals(text.points.single(), anchor)
        assertEquals(position, box.project(anchor))
        val wrapped = box.copy(x0 = 2f, x1 = 14f, staffTop = 28f)
        assertEquals(Offset(8f, 26.5f), wrapped.project(anchor))
    }
}

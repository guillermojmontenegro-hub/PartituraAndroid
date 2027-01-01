package com.guillermomontenegro.cleftone.core

import com.guillermomontenegro.cleftone.core.model.PdfNote
import com.guillermomontenegro.cleftone.core.model.ReadingPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfNoteTest {

    @Test
    fun keeps_page_and_points() {
        val note = PdfNote(3, listOf(ReadingPoint(0.25f, 0.5f)), text = "hola")
        assertEquals(3, note.page)
        assertEquals(listOf(ReadingPoint(0.25f, 0.5f)), note.points)
        assertEquals("hola", note.text)
    }

    @Test
    fun rejects_negative_page() {
        var threw = false
        try {
            PdfNote(-1, listOf(ReadingPoint(0f, 0f)))
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun rejects_empty_points() {
        var threw = false
        try {
            PdfNote(0, emptyList())
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }

    @Test
    fun rejects_non_finite_points() {
        var threw = false
        try {
            PdfNote(0, listOf(ReadingPoint(Float.NaN, 0f)))
        } catch (e: IllegalArgumentException) {
            threw = true
        }
        assertTrue(threw)
    }
}

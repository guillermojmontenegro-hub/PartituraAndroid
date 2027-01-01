package com.guillermomontenegro.cleftone.core

import com.guillermomontenegro.cleftone.core.io.PdfSupport
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PdfSupportTest {

    @Test
    fun detects_pdf_by_magic_bytes() {
        assertTrue(PdfSupport.isPdf("%PDF-1.7\n1 0 obj\n<<>>\nendobj".toByteArray()))
    }

    @Test
    fun rejects_non_pdf_content() {
        assertFalse(PdfSupport.isPdf("Not a PDF".toByteArray()))
        assertFalse(PdfSupport.isPdf(ByteArray(0)))
        assertFalse(PdfSupport.isPdf(byteArrayOf('%'.code.toByte(), 'P'.code.toByte())))
    }

    @Test
    fun detects_pdf_file_on_disk() {
        val file = File.createTempFile("partitura", ".pdf")
        try {
            file.writeBytes("%PDF-1.4\ntrailer".toByteArray())
            assertTrue(PdfSupport.isPdf(file))
        } finally {
            file.delete()
        }
    }

    @Test
    fun rejects_missing_file() {
        assertFalse(PdfSupport.isPdf(File("/nonexistent/partitura.pdf")))
    }
}
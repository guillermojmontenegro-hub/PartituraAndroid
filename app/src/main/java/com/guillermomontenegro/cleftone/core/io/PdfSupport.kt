package com.guillermomontenegro.cleftone.core.io

import java.io.File
import java.io.RandomAccessFile

/**
 * Los PDF son documentos de solo lectura: nunca se convierten en un [com.guillermomontenegro.cleftone.core.model.Score],
 * por lo que quedan fuera del sistema de códecs ([ScoreCodecs.detectImportFormat] no los reconoce
 * a propósito) y se detectan aparte, por sus bytes mágicos `%PDF`.
 */
object PdfSupport {

    /** Detecta un PDF por su cabecera `%PDF`, ignorando la extensión del nombre. */
    fun isPdf(bytes: ByteArray): Boolean =
        bytes.size >= 4 &&
            bytes[0] == '%'.code.toByte() &&
            bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() &&
            bytes[3] == 'F'.code.toByte()

    /** Lee los primeros bytes de [file] en disco y decide si es un PDF. */
    fun isPdf(file: File): Boolean = runCatching {
        RandomAccessFile(file, "r").use { raf ->
            val head = ByteArray(4)
            val read = raf.read(head)
            read >= head.size && isPdf(head)
        }
    }.getOrDefault(false)
}
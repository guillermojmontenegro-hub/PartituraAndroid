package com.example.mispartiturasb.core.io

import com.example.mispartiturasb.core.model.Score

/** Formatos de partitura soportados para lectura y/o escritura. */
enum class ScoreFormat(
    val label: String,
    val extension: String,
    val mime: String,
    val canImport: Boolean,
    val canExport: Boolean
) {
    MUSICXML("MusicXML", "musicxml", "application/xml", true, true),
    MXL("MusicXML comprimido", "mxl", "application/vnd.recordare.musicxml", true, true),
    MIDI("MIDI", "mid", "audio/midi", true, true),
    ABC("ABC", "abc", "text/vnd.abc", true, true),
    MEI("MEI", "mei", "application/xml", true, true),
    LILYPOND("LilyPond", "ly", "text/plain", false, true),
    PDF("PDF", "pdf", "application/pdf", false, true),
    PNG("Imagen PNG", "png", "image/png", false, true);

    val isRaster: Boolean get() = this == PDF || this == PNG
}

/** Un códec transforma entre el modelo [Score] y un formato de archivo. */
interface ScoreCodec {
    val format: ScoreFormat
    fun encode(score: Score): ByteArray
    fun decode(bytes: ByteArray, fileName: String? = null): Score
}

class ScoreFormatException(message: String, cause: Throwable? = null) : Exception(message, cause)

object ScoreCodecs {

    fun codecFor(format: ScoreFormat): ScoreCodec? = when (format) {
        ScoreFormat.MUSICXML, ScoreFormat.MXL -> MusicXmlCodec
        ScoreFormat.MIDI -> MidiCodec
        ScoreFormat.ABC -> AbcCodec
        ScoreFormat.MEI -> MeiCodec
        ScoreFormat.LILYPOND -> LilyPondCodec
        ScoreFormat.PDF, ScoreFormat.PNG -> null
    }

    fun exportable(): List<ScoreFormat> = ScoreFormat.entries.filter { it.canExport }
    fun importable(): List<ScoreFormat> = ScoreFormat.entries.filter { it.canImport }

    /** Codifica a un formato de texto/estructura (no PDF/PNG, que dependen de Android). */
    fun encode(score: Score, format: ScoreFormat): ByteArray {
        val codec = codecFor(format) ?: throw ScoreFormatException("El formato ${format.label} se exporta desde la capa de renderizado")
        // MXL necesita el empaquetado ZIP; el códec genérico produce XML plano.
        return if (format == ScoreFormat.MXL) MusicXmlCodec.encodeMxl(score) else codec.encode(score)
    }

    /** Detecta el formato de un archivo a partir de su nombre y de su contenido. */
    fun detectImportFormat(bytes: ByteArray, fileName: String?): ScoreFormat? {
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        when (ext) {
            "mxl" -> return ScoreFormat.MXL
            "xml", "musicxml" -> return ScoreFormat.MUSICXML
            "mid", "midi" -> return ScoreFormat.MIDI
            "abc" -> return ScoreFormat.ABC
            "mei" -> return ScoreFormat.MEI
        }
        // Sondeo por contenido
        if (bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) {
            val entries = runCatching { unzipAll(bytes) }.getOrNull() ?: return null
            val hasScore = entries.values.any {
                val head = it.toString(Charsets.UTF_8)
                head.contains("<score-partwise") || head.contains("<score-timewise")
            }
            return if (hasScore) ScoreFormat.MXL else null
        }
        if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "MThd") return ScoreFormat.MIDI
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
        if (head.contains("<score-partwise") || head.contains("<score-timewise")) return ScoreFormat.MUSICXML
        if (head.contains("<mei", ignoreCase = true)) return ScoreFormat.MEI
        val text = String(bytes, Charsets.UTF_8)
        if (Regex("(?m)^\\s*K:\\s*\\S").containsMatchIn(text) &&
            (Regex("(?m)^\\s*X:").containsMatchIn(text) || Regex("(?m)^\\s*T:").containsMatchIn(text))
        ) return ScoreFormat.ABC
        return null
    }

    fun decode(bytes: ByteArray, fileName: String? = null): Score {
        val format = detectImportFormat(bytes, fileName)
            ?: throw ScoreFormatException("No se reconoce el formato del archivo")
        val codec = codecFor(format) ?: throw ScoreFormatException("Formato sin lector: ${format.label}")
        return try {
            codec.decode(bytes, fileName)
        } catch (e: ScoreFormatException) {
            throw e
        } catch (e: Exception) {
            throw ScoreFormatException("Archivo ${format.label} inválido: ${e.message ?: e.javaClass.simpleName}", e)
        }
    }

    /** Devuelve la primera entrada distinta de directorios dentro de un ZIP. */
    internal fun unzipFirstEntry(bytes: ByteArray): ByteArray? = unzipAll(bytes).values.firstOrNull()
}

/** Descomprime todas las entradas de un ZIP (nombre -> bytes), ignorando directorios. */
internal fun unzipAll(bytes: ByteArray): Map<String, ByteArray> {
    val out = LinkedHashMap<String, ByteArray>()
    java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zip ->
        while (true) {
            val entry = zip.nextEntry ?: break
            if (!entry.isDirectory) {
                out[entry.name] = zip.readBytes()
            }
            zip.closeEntry()
        }
    }
    return out
}

internal fun escapeXml(s: String): String = buildString(s.length) {
    for (c in s) {
        when (c) {
            '&' -> append("&amp;")
            '<' -> append("&lt;")
            '>' -> append("&gt;")
            '"' -> append("&quot;")
            '\'' -> append("&apos;")
            else -> append(c)
        }
    }
}

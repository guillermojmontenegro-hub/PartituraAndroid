package com.guillermomontenegro.cleftone.core.io

import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.model.Score

/** Formatos de partitura soportados para lectura y/o escritura. */
enum class ScoreFormat(
    val labelRes: Int,
    val extension: String,
    val mime: String,
    val canImport: Boolean,
    val canExport: Boolean
) {
    MUSICXML(com.guillermomontenegro.cleftone.R.string.format_musicxml, "musicxml", "application/xml", true, true),
    MXL(com.guillermomontenegro.cleftone.R.string.format_mxl, "mxl", "application/vnd.recordare.musicxml", true, true),
    MIDI(com.guillermomontenegro.cleftone.R.string.format_midi, "mid", "audio/midi", true, true),
    ABC(com.guillermomontenegro.cleftone.R.string.format_abc, "abc", "text/vnd.abc", true, true),
    MEI(com.guillermomontenegro.cleftone.R.string.format_mei, "mei", "application/xml", true, true),
    MUSESCORE(com.guillermomontenegro.cleftone.R.string.format_musescore, "mscz", "application/octet-stream", true, false),
    LILYPOND(com.guillermomontenegro.cleftone.R.string.format_lilypond, "ly", "text/plain", false, true),
    PDF(com.guillermomontenegro.cleftone.R.string.format_pdf, "pdf", "application/pdf", false, true),
    PNG(com.guillermomontenegro.cleftone.R.string.format_png, "png", "image/png", false, true);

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
        ScoreFormat.MUSESCORE -> MuseScoreCodec
        ScoreFormat.LILYPOND -> LilyPondCodec
        ScoreFormat.PDF, ScoreFormat.PNG -> null
    }

    fun exportable(): List<ScoreFormat> = ScoreFormat.entries.filter { it.canExport }
    fun importable(): List<ScoreFormat> = ScoreFormat.entries.filter { it.canImport }

    /** Codifica a un formato de texto/estructura (no PDF/PNG, que dependen de Android). */
    fun encode(score: Score, format: ScoreFormat, strings: UserStrings = UserStrings.Spanish): ByteArray {
        val codec = codecFor(format) ?: throw ScoreFormatException(strings.codecExportOnly(format))
        // MXL necesita el empaquetado ZIP; el códec genérico produce XML plano.
        return if (format == ScoreFormat.MXL) MusicXmlCodec.encodeMxl(score) else codec.encode(score)
    }

    private val museScoreRoot = Regex("<museScore(?=[\\s>])")

    /** Detecta el formato de un archivo a partir de su nombre y de su contenido. */
    fun detectImportFormat(bytes: ByteArray, fileName: String?): ScoreFormat? {
        val head = String(bytes, 0, minOf(bytes.size, 4096), Charsets.UTF_8)
        if (museScoreRoot.containsMatchIn(head)) return ScoreFormat.MUSESCORE
        val ext = fileName?.substringAfterLast('.', "")?.lowercase().orEmpty()
        when (ext) {
            "mscx", "mscz" -> return ScoreFormat.MUSESCORE
            "mxl" -> return ScoreFormat.MXL
            "xml", "musicxml" -> return ScoreFormat.MUSICXML
            "mid", "midi" -> return ScoreFormat.MIDI
            "abc" -> return ScoreFormat.ABC
            "mei" -> return ScoreFormat.MEI
        }
        // Sondeo por contenido
        if (isScoreZip(bytes)) {
            val entries = unzipAll(bytes)
            if (entries.keys.any { it.endsWith(".mscx", ignoreCase = true) }) return ScoreFormat.MUSESCORE
            val hasScore = entries.values.any {
                val head = it.toString(Charsets.UTF_8)
                head.contains("<score-partwise") || head.contains("<score-timewise")
            }
            return if (hasScore) ScoreFormat.MXL else null
        }
        if (bytes.size >= 4 && String(bytes, 0, 4, Charsets.ISO_8859_1) == "MThd") return ScoreFormat.MIDI
        if (head.contains("<score-partwise") || head.contains("<score-timewise")) return ScoreFormat.MUSICXML
        if (head.contains("<mei", ignoreCase = true)) return ScoreFormat.MEI
        val text = String(bytes, Charsets.UTF_8)
        if (Regex("(?m)^\\s*K:\\s*\\S").containsMatchIn(text) &&
            (Regex("(?m)^\\s*X:").containsMatchIn(text) || Regex("(?m)^\\s*T:").containsMatchIn(text))
        ) return ScoreFormat.ABC
        return null
    }

    fun decode(bytes: ByteArray, fileName: String? = null, strings: UserStrings = UserStrings.Spanish): Score {
        val format = detectImportFormat(bytes, fileName)
            ?: throw ScoreFormatException(strings.codecUnknownFormat())
        val codec = codecFor(format) ?: throw ScoreFormatException(strings.codecNoReader(format))
        return try {
            codec.decode(bytes, fileName)
        } catch (e: ScoreFormatException) {
            throw e
        } catch (e: Exception) {
            throw ScoreFormatException(strings.codecInvalid(format, e.message ?: e.javaClass.simpleName), e)
        }
    }

    /** Devuelve la primera entrada distinta de directorios dentro de un ZIP. */
    internal fun unzipFirstEntry(bytes: ByteArray): ByteArray? = unzipAll(bytes).values.firstOrNull()
}

internal fun isScoreZip(bytes: ByteArray): Boolean =
    bytes.size >= 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

/** Lee las entradas sin extraerlas al disco y limita el tamaño descomprimido acumulado. */
internal fun unzipAll(bytes: ByteArray, strings: UserStrings = UserStrings.Spanish): Map<String, ByteArray> {
    val out = LinkedHashMap<String, ByteArray>()
    java.util.zip.ZipInputStream(java.io.ByteArrayInputStream(bytes)).use { zip ->
        var remaining = 64 * 1024 * 1024
        var count = 0
        val buffer = ByteArray(8192)
        while (true) {
            val entry = zip.nextEntry ?: break
            if (++count > 2048) throw ScoreFormatException(strings.codecZipTooMany())
            val content = java.io.ByteArrayOutputStream()
            while (true) {
                val n = zip.read(buffer)
                if (n < 0) break
                remaining -= n
                if (remaining < 0) throw ScoreFormatException(strings.codecZipTooLarge())
                if (!entry.isDirectory) content.write(buffer, 0, n)
            }
            if (!entry.isDirectory) out[entry.name] = content.toByteArray()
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

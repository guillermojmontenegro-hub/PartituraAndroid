package com.guillermomontenegro.cleftone.core.io

import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes

/** Exportación a LilyPond (solo escritura; la lectura de .ly no está soportada). */
object LilyPondCodec : ScoreCodec {
    override val format = ScoreFormat.LILYPOND

    override fun decode(bytes: ByteArray, fileName: String?): Score =
        throw ScoreFormatException(UserStrings.Spanish.lilypondNotSupported())

    override fun encode(score: Score): ByteArray = buildString {
        append("\\version \"2.24.0\"\n\n")
        append("\\header {\n")
        append("  title = \"").append(lpString(score.title)).append("\"\n")
        if (score.composer.isNotBlank()) append("  composer = \"").append(lpString(score.composer)).append("\"\n")
        append("}\n\n")
        append("\\score {\n")
        if (score.parts.size > 1) append("  <<\n")
        score.parts.forEach { part ->
            append("  \\new Staff {\n")
            append("    \\with { instrumentName = \"").append(lpString(part.name)).append("\" }\n")
            val attrs = part.effectiveAttributes()
            val first = attrs.firstOrNull()
            append("    \\clef ").append(clefName(first?.clef ?: part.clef)).append("\n")
            if (first != null) {
                append("    \\key ").append(KeySignature.name(first.keySignature.fifths)).append(" \\major\n")
                append("    \\time ").append(first.timeSignature.numerator).append("/")
                    .append(first.timeSignature.denominator).append("\n")
            }
            append("    ")
            part.measures.forEachIndexed { mi, measure ->
                val eff = attrs.getOrNull(mi) ?: return@forEachIndexed
                val prev = attrs.getOrNull(mi - 1)
                if (mi > 0 && prev != null) {
                    if (eff.timeSignature != prev.timeSignature) {
                        append("\\time ").append(eff.timeSignature.numerator).append("/").append(eff.timeSignature.denominator).append(" ")
                    }
                    if (eff.keySignature != prev.keySignature) {
                        append("\\key ").append(KeySignature.name(eff.keySignature.fifths)).append(" \\major ")
                    }
                }
                for (el in measure.elements) {
                    val key = eff.keySignature
                    when (el) {
                        is Rest -> append("r").append(lpDuration(el.duration))
                        is Note -> append(lpPitch(el.pitch, key)).append(lpDuration(el.duration))
                        is Chord -> {
                            append("<")
                            el.pitches.forEach { append(lpPitch(it, key)).append(" ") }
                            append(">").append(lpDuration(el.duration))
                        }
                    }
                    // El "~" se añade a la primera nota de la ligadura (LilyPond lo prolonga
                    // incluso a través de una barrera de compás).
                    val tied = when (el) {
                        is Note -> el.tieToNext
                        is Chord -> el.tieToNext
                        else -> false
                    }
                    if (tied) append("~")
                    append(" ")
                }
                append("| ")
                if ((mi + 1) % 4 == 0) append("\n    ")
            }
            append("\n  }\n")
        }
        if (score.parts.size > 1) append("  >>\n")
        append("  \\layout { }\n")
        append("}\n")
    }.toByteArray(Charsets.UTF_8)

    private fun lpString(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")

    private fun clefName(c: Clef): String = when (c) {
        Clef.TREBLE -> "treble"; Clef.BASS -> "bass"; Clef.ALTO -> "alto"; Clef.TENOR -> "tenor"
    }

    private fun lpPitch(p: Pitch, key: KeySignature): String {
        val sb = StringBuilder()
        sb.append(p.step.name.lowercase())
        val expected = key.alterFor(p.step)
        when (p.alter) {
            2 -> sb.append("isis")
            1 -> sb.append("is")
            -1 -> sb.append("es")
            -2 -> sb.append("eses")
            0 -> if (expected != 0) sb.append("natural")
        }
        val marks = p.octave - 3
        if (marks > 0) repeat(marks) { sb.append('\'') } else repeat(-marks) { sb.append(',') }
        return sb.toString()
    }

    private fun lpDuration(d: Duration): String {
        val base = when (d.type) {
            NoteType.BREVE -> "\\breve"
            NoteType.WHOLE -> "1"
            NoteType.HALF -> "2"
            NoteType.QUARTER -> "4"
            NoteType.EIGHTH -> "8"
            NoteType.SIXTEENTH -> "16"
            NoteType.THIRTY_SECOND -> "32"
        }
        val core = base + ".".repeat(d.dots.coerceIn(0, 3))
        return if (d.isTuplet) "\\tuplet ${d.actualNotes}/${d.normalNotes} { $core }" else core
    }
}

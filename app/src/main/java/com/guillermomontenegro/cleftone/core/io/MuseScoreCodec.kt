package com.guillermomontenegro.cleftone.core.io

import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.Measure
import com.guillermomontenegro.cleftone.core.model.MeasureAttributes
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Part
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreElement
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.TICKS_PER_QUARTER
import org.w3c.dom.Element
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import javax.xml.parsers.DocumentBuilderFactory

/** Importa la notación básica de MuseScore 3/4. Cada voz se guarda como una parte editable. */
object MuseScoreCodec : ScoreCodec {
    override val format = ScoreFormat.MUSESCORE

    override fun encode(score: Score): ByteArray =
        throw ScoreFormatException(UserStrings.Spanish.museScoreImportOnly())

    override fun decode(bytes: ByteArray, fileName: String?): Score {
        val strings = UserStrings.Spanish
        val root = parseXml(if (isScoreZip(bytes)) extractScore(bytes, strings) else bytes, strings)
        if (root.tagName != "museScore") {
            throw ScoreFormatException(strings.museScoreNoDocument())
        }
        val score = root.child("Score") ?: throw ScoreFormatException(strings.museScoreNoScore())
        val metadata = score.children("metaTag").associate { it.getAttribute("name") to it.textContent.trim() }
        val definitions = score.children("Part").flatMap { part ->
            val name = part.childText("trackName")?.takeIf { it.isNotBlank() }
                ?: part.child("Instrument")?.childText("longName")
            part.children("Staff").map { it.getAttribute("id") to (name to parseClef(it.childText("defaultClef"))) }
        }.toMap()
        val staffs = score.children("Staff").filter { it.child("Measure") != null }
        if (staffs.isEmpty()) throw ScoreFormatException(strings.museScoreNoMeasures())

        // Algunos archivos solo escriben cambios de compás y armadura en el primer pentagrama.
        val globalMeasures = staffs.first().children("Measure")
        val parts = staffs.flatMapIndexed { staffIndex, staff ->
            val measures = staff.children("Measure")
            val id = staff.getAttribute("id")
            val (name, defaultClef) = definitions[id] ?: (null to null)
            val voiceCount = measures.maxOf { it.children("voice").size }.coerceAtLeast(1)
            (0 until voiceCount).map { voiceIndex ->
                var time = TimeSignature.COMMON
                var key = KeySignature()
                Part(
                    id = "P${staffIndex + 1}V${voiceIndex + 1}",
                    name = (name?.takeIf { it.isNotBlank() } ?: "Pentagrama ${staffIndex + 1}") +
                        if (voiceIndex == 0) "" else " · Voz ${voiceIndex + 1}",
                    clef = defaultClef ?: Clef.TREBLE,
                    measures = measures.mapIndexed { index, measure ->
                        val global = globalMeasures.getOrNull(index)
                        fun attribute(tag: String): Element? =
                            primaryAttribute(measure, tag) ?: global?.let { primaryAttribute(it, tag) }
                        val timeChange = attribute("TimeSig")?.let {
                            val n = it.childText("sigN")?.toIntOrNull()
                            val d = it.childText("sigD")?.toIntOrNull()
                            if (n == null || d == null || n !in 1..128 || d !in 1..128) {
                                throw ScoreFormatException(strings.museScoreBadMeasure())
                            }
                            TimeSignature(n, d)
                        }
                        val keyChange = attribute("KeySig")?.childText("accidental")?.toIntOrNull()
                            ?.takeIf { it in -7..7 }?.let(::KeySignature)
                        val clef = primaryAttribute(measure, "Clef")?.let {
                            parseClef(it.childText("concertClefType") ?: it.childText("subtype"))
                        }
                        time = timeChange ?: time
                        key = keyChange ?: key
                        val voice = measure.children("voice").getOrNull(voiceIndex)
                            ?: measure.takeIf { voiceIndex == 0 && it.child("voice") == null }
                        Measure(
                            elements = if (voice == null) emptyList() else readVoice(voice, time, key),
                            attributes = MeasureAttributes(timeChange, keyChange, clef)
                        )
                    }
                )
            }
        }
        return Score(
            title = metadata["workTitle"]?.takeIf { it.isNotBlank() }
                ?: metadata["movementTitle"]?.takeIf { it.isNotBlank() }
                ?: fileName?.substringBeforeLast('.')?.takeIf { it.isNotBlank() } ?: "Sin título",
            composer = metadata["composer"].orEmpty(),
            parts = parts
        )
    }

    private fun extractScore(bytes: ByteArray, strings: UserStrings = UserStrings.Spanish): ByteArray {
        val entries = unzipAll(bytes, strings)
        val designated = entries["META-INF/container.xml"]?.let { manifest ->
            parseXml(manifest).child("rootfiles")?.children("rootfile")
                ?.map { it.getAttribute("full-path") }
                ?.firstOrNull { it.endsWith(".mscx", ignoreCase = true) && it in entries }
        }
        val path = designated ?: entries.keys.firstOrNull {
            it.endsWith(".mscx", ignoreCase = true) && !it.startsWith("META-INF/")
        }
        return path?.let { entries[it] } ?: throw ScoreFormatException(strings.museScoreNoMscx())
    }

    private fun parseXml(bytes: ByteArray, strings: UserStrings = UserStrings.Spanish): Element {
        // MuseScore escribe UTF-8. Se rechaza el DTD incluso en analizadores sin el feature de Xerces.
        val xml = bytes.toString(Charsets.UTF_8).removePrefix("\uFEFF")
        if ("<!DOCTYPE" in xml) throw ScoreFormatException(strings.museScoreNoDoctype())
        return DocumentBuilderFactory.newInstance().apply {
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        }.newDocumentBuilder().apply {
            setEntityResolver { _, _ -> throw SAXException("No se permiten entidades externas") }
        }.parse(InputSource(xml.reader())).documentElement
    }

    private fun primaryAttribute(measure: Element, tag: String): Element? =
        (measure.child("voice") ?: measure).child(tag)

    private fun parseClef(value: String?): Clef? = when (value) {
        "G", "G8va", "G8vb", "0" -> Clef.TREBLE
        "F", "F8va", "F8vb", "1" -> Clef.BASS
        "C3", "2" -> Clef.ALTO
        "C4", "3" -> Clef.TENOR
        else -> null
    }

    private fun readVoice(voice: Element, time: TimeSignature, key: KeySignature, strings: UserStrings = UserStrings.Spanish): List<ScoreElement> {
        var tuplet: Pair<Int, Int>? = null
        return buildList {
            for (element in voice.children()) {
                when (element.tagName) {
                    "Tuplet" -> {
                        val actual = element.childText("actualNotes")?.toIntOrNull()
                        val normal = element.childText("normalNotes")?.toIntOrNull()
                        if (tuplet != null || actual == null || normal == null || actual !in 1..64 || normal !in 1..64) {
                            throw ScoreFormatException(strings.museScoreIrregularGroup())
                        }
                        tuplet = actual to normal
                    }
                    "endTuplet" -> tuplet = null
                    "location" -> {
                        val fraction = element.childText("fractions") ?: "0/1"
                        val numerator = fraction.substringBefore('/').toLongOrNull()
                        val denominator = fraction.substringAfter('/', "").toIntOrNull()
                        if (numerator == null || denominator == null ||
                            numerator !in 0L..1_000_000L || denominator <= 0 ||
                            element.children().any { it.tagName != "fractions" && it.textContent.trim() != "0" }
                        ) throw ScoreFormatException(strings.museScoreVoiceOffset())
                        val ticks = numerator * (TICKS_PER_QUARTER * 4) / denominator
                        if (ticks > time.ticksPerMeasure) throw ScoreFormatException(strings.museScoreVoiceOffsetInvalid())
                        addAll(Duration.decompose(ticks.toInt()).map { Rest(it) })
                    }
                    "tick" -> throw ScoreFormatException(strings.museScoreVoiceOffset())
                    "Rest", "Chord" -> {
                        if (element.child("grace") != null ||
                            element.children().any { it.tagName in graceTypes }) continue
                        if (element.tagName == "Rest" && element.childText("durationType") == "measure") {
                            addAll(Duration.decompose(time.ticksPerMeasure).map { Rest(it, drawn = true) })
                            continue
                        }
                        val type = when (val name = element.childText("durationType")) {
                            "breve" -> NoteType.BREVE
                            "whole" -> NoteType.WHOLE
                            "half" -> NoteType.HALF
                            "quarter" -> NoteType.QUARTER
                            "eighth" -> NoteType.EIGHTH
                            "16th" -> NoteType.SIXTEENTH
                            "32nd" -> NoteType.THIRTY_SECOND
                            else -> throw ScoreFormatException(strings.museScoreBadFigure(name.orEmpty()))
                        }
                        val dots = (element.childText("dots")?.toIntOrNull() ?: 0).coerceIn(0, 3)
                        val duration = Duration(type, dots, tuplet?.first ?: 1, tuplet?.second ?: 1)
                        if (element.tagName == "Rest") {
                            add(Rest(duration, drawn = true))
                        } else {
                            val notes = element.children("Note")
                            if (notes.isEmpty()) throw ScoreFormatException(strings.museScoreChordNoNotes())
                            val pitches = notes.map { decodePitch(it, key) }
                            val tied = notes.any { note ->
                                note.child("Tie") != null || note.children("Spanner").any {
                                    it.getAttribute("type") == "Tie" && it.child("next") != null
                                }
                            }
                            add(if (pitches.size == 1) Note(duration, pitches.single(), tieToNext = tied)
                                else Chord(duration, pitches, tieToNext = tied))
                        }
                    }
                }
            }
        }
    }

    private fun decodePitch(note: Element, key: KeySignature, strings: UserStrings = UserStrings.Spanish): Pitch {
        val midi = note.childText("pitch")?.toIntOrNull()?.takeIf { it in 0..127 }
            ?: throw ScoreFormatException(strings.museScoreBadPitch())
        val tpc = note.childText("tpc")?.toIntOrNull()?.takeIf { it in 0..34 }
        if (tpc != null) {
            for (step in Step.entries) {
                val delta = tpc - naturalTpcs[step.ordinal]
                if (delta % 7 != 0) continue
                val alter = delta / 7
                val natural = midi - step.semitones - alter
                if (natural % 12 == 0) return Pitch(step, natural / 12 - 1, alter)
            }
        }
        return Pitch.fromMidi(midi, preferFlats = key.fifths < 0)
    }

    private val naturalTpcs = intArrayOf(14, 16, 18, 13, 15, 17, 19)
    private val graceTypes = setOf("acciaccatura", "appoggiatura", "grace4", "grace16", "grace32",
        "grace8after", "grace16after", "grace32after")
}

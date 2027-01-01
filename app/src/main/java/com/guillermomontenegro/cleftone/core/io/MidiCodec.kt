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
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.TICKS_PER_QUARTER
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt

/** Lectura y escritura de archivos MIDI estándar (Standard MIDI File, formatos 0 y 1). */
object MidiCodec : ScoreCodec {
    override val format = ScoreFormat.MIDI

    private const val QUANT_GRID = 120 // semicorchea en ticks internos (480 por negra)

    // ------------------------------------------------------------------ decode

    private class NoteSpan(val start: Int, val end: Int, val pitch: Int, val channel: Int)

    private class TrackData(
        val nameBuilder: StringBuilder = StringBuilder(),
        val notes: MutableList<NoteSpan> = ArrayList()
    )

    override fun decode(bytes: ByteArray, fileName: String?): Score {
        val strings = UserStrings.Spanish
        if (bytes.size < 14 || String(bytes, 0, 4, Charsets.ISO_8859_1) != "MThd") {
            throw ScoreFormatException(strings.midiNotMidi())
        }
        val r = ByteReader(bytes)
        r.skip(4)
        r.readInt32() // longitud de cabecera
        r.readInt16() // formato
        val ntrks = r.readInt16()
        val division = r.readInt16()
        if (division and 0x8000 != 0) throw ScoreFormatException(strings.midiSmpte())
        if (division <= 0) throw ScoreFormatException(strings.midiBadDivision())

        var timeSig = TimeSignature.COMMON
        var key = KeySignature(0)
        val tracks = ArrayList<TrackData>()

        repeat(ntrks) {
            if (r.remaining < 8) return@repeat
            val chunkId = r.readAscii(4)
            val chunkLen = r.readInt32()
            val end = minOf(r.pos + chunkLen, bytes.size)
            if (chunkId != "MTrk") {
                r.pos = end
                return@repeat
            }
            val td = TrackData()
            var tick = 0
            var runningStatus = 0
            val active = HashMap<Int, Int>() // (canal<<8 | nota) -> tick de inicio
            while (r.pos < end) {
                val delta = r.readVlq()
                tick += delta
                if (r.pos >= end) break
                var status = r.readByte()
                if (status < 0x80) {
                    // running status
                    r.pos -= 1
                    status = runningStatus
                } else if (status < 0xF0) {
                    runningStatus = status
                }
                when {
                    status == 0xFF -> {
                        val type = r.readByte()
                        val len = r.readVlq()
                        val data = r.readBytes(len)
                        when (type) {
                            0x03 -> if (td.nameBuilder.isEmpty()) td.nameBuilder.append(String(data, Charsets.UTF_8).trim())
                            0x58 -> if (data.size >= 2) {
                                val nn = data[0].toInt() and 0xFF
                                val dd = data[1].toInt() and 0xFF
                                if (nn > 0 && dd in 0..6) timeSig = TimeSignature(nn, 1 shl dd)
                            }
                            0x59 -> if (data.isNotEmpty()) {
                                key = KeySignature(data[0].toInt())
                            }
                        }
                    }
                    status == 0xF0 || status == 0xF7 -> {
                        val len = r.readVlq()
                        r.skip(len)
                    }
                    status in 0x80..0xEF -> {
                        val type = status and 0xF0
                        val channel = status and 0x0F
                        when (type) {
                            0x80, 0x90 -> {
                                val note = r.readByte().toInt() and 0x7F
                                val vel = r.readByte().toInt() and 0x7F
                                val keyId = (channel shl 8) or note
                                if (type == 0x90 && vel > 0) {
                                    active[keyId] = tick
                                } else {
                                    val start = active.remove(keyId)
                                    if (start != null && channel != 9) {
                                        td.notes.add(NoteSpan(start, tick, note, channel))
                                    }
                                }
                            }
                            0xA0, 0xB0, 0xE0 -> r.skip(2)
                            0xC0, 0xD0 -> r.skip(1)
                        }
                    }
                    else -> r.pos = end
                }
            }
            tracks.add(td)
            r.pos = end
        }

        val ticksPerQuarter = division.toDouble()
        fun toInternal(t: Int): Int = (t * TICKS_PER_QUARTER / ticksPerQuarter).roundToInt()
        fun quantize(t: Int): Int = (t / QUANT_GRID.toDouble()).roundToInt() * QUANT_GRID

        val measureTicks = timeSig.ticksPerMeasure
        val usable = tracks.filter { it.notes.isNotEmpty() }
        if (usable.isEmpty()) throw ScoreFormatException(strings.midiNoNotes())

        val parts = usable.mapIndexed { idx, td ->
            val events = HashMap<Int, HashMap<Int, ScoreElement>>() // compás -> (offset -> elemento)
            var maxMeasure = 0
            // agrupar notas simultáneas en acordes
            val grouped = td.notes.groupBy { quantize(toInternal(it.start)) }
            for ((qStart, spans) in grouped.toSortedMap()) {
                val start = maxOf(0, qStart)
                val durRaw = spans.maxOf { maxOf(QUANT_GRID, quantize(toInternal(it.end - it.start))) }
                val measureIdx = start / measureTicks
                val offset = start % measureTicks
                maxMeasure = maxOf(maxMeasure, measureIdx)
                val dur = Duration.fromTicks(durRaw)
                val pitches = spans.map { Pitch.fromMidi(it.pitch, preferFlats = key.fifths < 0) }
                    .distinctBy { it.diatonic }
                    .sortedBy { it.diatonic }
                val element: ScoreElement = if (pitches.size == 1) Note(dur, pitches[0]) else Chord(dur, pitches)
                val slot = events.getOrPut(measureIdx) { HashMap() }
                if (!slot.containsKey(offset)) slot[offset] = element
            }
            val measures = (0..maxMeasure).map { mi ->
                val slot = events[mi] ?: HashMap()
                Measure(
                    elements = packEvents(slot, measureTicks),
                    attributes = if (mi == 0) MeasureAttributes(
                        timeSignature = timeSig,
                        keySignature = key,
                        clef = Clef.TREBLE
                    ) else null
                )
            }
            val name = td.nameBuilder.toString().ifBlank { "Pista ${idx + 1}" }
            Part(id = "P${idx + 1}", name = name, measures = measures, clef = Clef.TREBLE)
        }
        return ScoreOps.normalize(Score(title = "MIDI importado", parts = parts))
    }

    private fun packEvents(slots: Map<Int, ScoreElement>, measureTicks: Int): List<ScoreElement> {
        val out = ArrayList<ScoreElement>()
        var cursor = 0
        for ((start, el) in slots.toSortedMap()) {
            if (start < cursor || start >= measureTicks) continue
            if (start > cursor) {
                Duration.decompose(start - cursor).forEach { out.add(Rest(it)) }
                cursor = start
            }
            out.add(el)
            cursor = start + el.ticks
        }
        if (cursor < measureTicks) Duration.decompose(measureTicks - cursor).forEach { out.add(Rest(it)) }
        return out
    }

    // ------------------------------------------------------------------ encode

    private class RawEvent(val tick: Int, val priority: Int, val bytes: ByteArray)

    override fun encode(score: Score): ByteArray {
        val division = TICKS_PER_QUARTER
        val out = ByteArrayOutputStream()
        fun writeShort(v: Int) {
            out.write((v shr 8) and 0xFF); out.write(v and 0xFF)
        }
        out.write("MThd".toByteArray(Charsets.ISO_8859_1))
        writeInt32To(out, 6); writeShort(1); writeShort(score.parts.size + 1); writeShort(division)

        // Pista 0: tempo, métrica y armadura
        val metaEvents = ArrayList<RawEvent>()
        val firstAttr = score.parts.firstOrNull()?.effectiveAttributes()?.firstOrNull()
        val ts = firstAttr?.timeSignature ?: TimeSignature.COMMON
        val key = firstAttr?.keySignature ?: KeySignature(0)
        metaEvents.add(RawEvent(0, 0, byteArrayOf(0xFF.toByte(), 0x51, 0x03, 0x07, 0xA1.toByte(), 0x20))) // 120 bpm
        metaEvents.add(
            RawEvent(
                0, 0, byteArrayOf(
                    0xFF.toByte(), 0x58, 0x04, ts.numerator.toByte(), (log2(ts.denominator)).toByte(), 24, 8
                )
            )
        )
        metaEvents.add(RawEvent(0, 0, byteArrayOf(0xFF.toByte(), 0x59, 0x02, key.fifths.toByte(), 0)))
        writeTrack(out, metaEvents)

        score.parts.forEachIndexed { pi, part ->
            val channel = when {
                pi >= 16 -> pi % 16
                pi % 16 == 9 -> 10 // evitar canal de percusión
                else -> pi % 16
            }
            val events = ArrayList<RawEvent>()
            val nameBytes = part.name.toByteArray(Charsets.UTF_8)
            val nm = ByteArrayOutputStream()
            nm.write(0xFF); nm.write(0x03); writeVlq(nm, nameBytes.size); nm.write(nameBytes)
            events.add(RawEvent(0, 0, nm.toByteArray()))
            events.add(RawEvent(0, 1, byteArrayOf((0xC0 or channel).toByte(), 0x00))) // piano

            var tick = 0
            for (measure in part.measures) {
                for (el in measure.elements) {
                    val end = tick + el.ticks - 1
                    when (el) {
                        is Rest -> Unit
                        is Note -> addNoteEvents(events, channel, tick, end, listOf(el.pitch))
                        is Chord -> addNoteEvents(events, channel, tick, end, el.pitches)
                    }
                    tick += el.ticks
                }
            }
            writeTrack(out, events)
        }
        return out.toByteArray()
    }

    private fun addNoteEvents(events: MutableList<RawEvent>, channel: Int, start: Int, end: Int, pitches: List<Pitch>) {
        for (p in pitches) {
            val midi = p.midi.coerceIn(0, 127)
            events.add(RawEvent(start, 2, byteArrayOf((0x90 or channel).toByte(), midi.toByte(), 80)))
            events.add(RawEvent(maxOf(start, end), 0, byteArrayOf((0x80 or channel).toByte(), midi.toByte(), 0)))
        }
    }

    private fun writeTrack(out: ByteArrayOutputStream, events: List<RawEvent>) {
        val sorted = events.sortedWith(compareBy<RawEvent> { it.tick }.thenBy { it.priority })
        val body = ByteArrayOutputStream()
        var last = 0
        for (e in sorted) {
            writeVlq(body, e.tick - last)
            body.write(e.bytes)
            last = e.tick
        }
        // fin de pista
        writeVlq(body, 0)
        body.write(0xFF); body.write(0x2F); body.write(0x00)
        val data = body.toByteArray()
        out.write("MTrk".toByteArray(Charsets.ISO_8859_1))
        writeInt32To(out, data.size)
        out.write(data)
    }

    private fun log2(v: Int): Int {
        var n = v; var r = 0
        while (n > 1) { n = n shr 1; r++ }
        return r
    }

    private fun writeInt32To(out: ByteArrayOutputStream, v: Int) {
        out.write((v shr 24) and 0xFF); out.write((v shr 16) and 0xFF)
        out.write((v shr 8) and 0xFF); out.write(v and 0xFF)
    }

    private fun writeVlq(out: ByteArrayOutputStream, value: Int) {
        var v = value.coerceAtLeast(0)
        val buf = IntArray(5)
        var n = 0
        buf[n++] = v and 0x7F
        v = v ushr 7
        while (v > 0) { buf[n++] = (v and 0x7F) or 0x80; v = v ushr 7 }
        for (i in n - 1 downTo 0) out.write(buf[i])
    }

    // ------------------------------------------------------------------ ByteReader

    private class ByteReader(private val data: ByteArray) {
        var pos = 0
        val remaining: Int get() = data.size - pos
        fun readByte(): Int = data[pos++].toInt() and 0xFF
        fun skip(n: Int) { pos = minOf(data.size, pos + n) }
        fun readInt16(): Int = (readByte() shl 8) or readByte()
        fun readInt32(): Int = (readByte() shl 24) or (readByte() shl 16) or (readByte() shl 8) or readByte()
        fun readAscii(n: Int): String {
            val s = String(data, pos, minOf(n, remaining), Charsets.ISO_8859_1)
            pos += n
            return s
        }
        fun readBytes(n: Int): ByteArray {
            val len = minOf(n, remaining).coerceAtLeast(0)
            val out = data.copyOfRange(pos, pos + len)
            pos += len
            return out
        }
        fun readVlq(): Int {
            var v = 0
            while (pos < data.size) {
                val b = readByte()
                v = (v shl 7) or (b and 0x7F)
                if (b and 0x80 == 0) break
            }
            return v
        }
    }
}

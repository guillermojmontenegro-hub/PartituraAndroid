package com.guillermomontenegro.cleftone.core.io

import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.ElementRef
import com.guillermomontenegro.cleftone.core.model.Hairpin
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
import com.guillermomontenegro.cleftone.core.model.ScoreMark
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.ScorePosition
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.TICKS_PER_QUARTER
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.abs
import kotlin.math.roundToInt

/** Lectura y escritura de MusicXML (score-partwise) y de MusicXML comprimido (.mxl). */
object MusicXmlCodec : ScoreCodec {
    override val format = ScoreFormat.MUSICXML

    // ------------------------------------------------------------------ decode

    override fun decode(bytes: ByteArray, fileName: String?): Score {
        val strings = UserStrings.Spanish
        val xml = if (isZip(bytes)) extractMxl(bytes, strings) else bytes
        val doc = parseXml(xml, strings)
        val root = doc.documentElement
        if (root.tagName != "score-partwise") {
            throw ScoreFormatException(strings.xmlNotPartwise())
        }
        val partNames = HashMap<String, String>()
        root.child("part-list")?.children("score-part")?.forEach { sp ->
            val id = sp.attribute("id")
            partNames[id] = sp.childText("part-name") ?: id
        }
        val title = root.child("work")?.childText("work-title")?.takeIf { it.isNotBlank() }
            ?: root.childText("movement-title")?.takeIf { it.isNotBlank() }
            ?: "Sin título"
        val composer = root.child("identification")?.children("creator")
            ?.firstOrNull { it.attribute("type") == "composer" }?.textContent?.trim().orEmpty()

        val parts = ArrayList<Part>()
        for (partEl in root.children("part")) {
            val id = partEl.attribute("id")
            parts += parsePart(partEl, partNames[id] ?: "Parte", id)
        }
        if (parts.isEmpty()) throw ScoreFormatException(strings.xmlNoParts())

        // La métrica y la armadura son globales: se copian de la primera parte al resto.
        val synced = parts.mapIndexed { idx, p ->
            if (idx == 0) p else p.copy(
                measures = p.measures.mapIndexed { mi, m ->
                    val ref = parts[0].measures.getOrNull(mi)?.attributes
                    if (ref == null) m else {
                        val a = m.attributes ?: MeasureAttributes()
                        m.copy(
                            attributes = a.copy(
                                timeSignature = a.timeSignature ?: ref.timeSignature,
                                keySignature = a.keySignature ?: ref.keySignature
                            )
                        )
                    }
                }
            )
        }
        // La importación respeta la notación original: no se fusionan silencios contiguos.
        return ScoreOps.normalize(
            Score(title = title, composer = composer, parts = synced),
            mergeRests = false
        )
    }

    private fun isZip(bytes: ByteArray): Boolean =
        bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()

    private fun extractMxl(bytes: ByteArray, strings: UserStrings = UserStrings.Spanish): ByteArray {
        val entries = unzipAll(bytes, strings)
        val container = entries["META-INF/container.xml"]?.toString(Charsets.UTF_8)
        val rootPath = container?.let {
            Regex("full-path=\"([^\"]+)\"").find(it)?.groupValues?.get(1)
        }
        val chosen = rootPath?.let { entries[it] }
            ?: entries.entries.firstOrNull { it.key.endsWith(".xml") || it.key.endsWith(".musicxml") }?.value
            ?: entries.values.firstOrNull { it.toString(Charsets.UTF_8).contains("<score-partwise") }
        return chosen ?: throw ScoreFormatException(strings.mxlNoMusicXml())
    }

    private fun parseXml(bytes: ByteArray, strings: UserStrings = UserStrings.Spanish) = try {
        // Se elimina la declaración DOCTYPE (con posible subconjunto interno) para no depender de DTDs externos.
        var text = String(bytes, Charsets.UTF_8)
        if (text.startsWith("\uFEFF")) text = text.substring(1)
        text = text.replace(Regex("(?s)<!DOCTYPE[^>]*(\\[[^\\]]*\\])?\\s*>"), "")
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        factory.newDocumentBuilder().parse(ByteArrayInputStream(text.toByteArray(Charsets.UTF_8)))
    } catch (e: Exception) {
        throw ScoreFormatException(strings.xmlBadFormat(e.message.orEmpty()), e)
    }

    private class Acc {
        val byStart = LinkedHashMap<Int, ScoreElement>()
        var attributes: MeasureAttributes? = null
    }

    private class PartState(
        val id: String,
        val name: String,
        val staffCount: Int
    ) {
        var divisions: Int = 1
        var time = TimeSignature.COMMON
        var key = KeySignature(0)
        val clefs = HashMap<Int, Clef>()
        var cursor: Int = 0
        val lastStart = HashMap<Int, Int>()
        val measures = HashMap<Int, ArrayList<Acc>>()
        /** Ubicación (compás, pentagrama, inicio) de la última nota con altura colocada. */
        var lastPitched: Triple<Int, Int, Int>? = null
    }

    private fun parsePart(partEl: Element, partName: String, partId: String): List<Part> {
        // Primero sondeamos cuántos pentagramas (staves) declara la parte.
        var staves = 1
        partEl.children("measure").forEach { m ->
            m.children("attributes").forEach { a ->
                a.childText("staves")?.toIntOrNull()?.let { staves = maxOf(staves, it) }
                a.children("clef").forEach { c ->
                    c.attribute("number").toIntOrNull()?.let { staves = maxOf(staves, it) }
                }
            }
        }
        val state = PartState(partId.ifBlank { "P1" }, partName, staves)
        val openHairpins = HashMap<Pair<Int, Int>, Pair<ScorePosition, Boolean>>()
        val hairpins = HashMap<Int, MutableList<Hairpin>>()
        var measureIndex = 0
        for (measureEl in partEl.children("measure")) {
            for (s in 1..state.staffCount) accFor(state, measureIndex, s)
            state.cursor = 0
            state.lastStart.clear()
            for (child in measureEl.children()) {
                when (child.tagName) {
                    "attributes" -> handleAttributes(state, child, measureIndex)
                    "note" -> handleNote(state, child, measureIndex)
                    "direction" -> {
                        val staff = child.childText("staff")?.toIntOrNull() ?: 1
                        val offset = child.childText("offset")?.toDoubleOrNull() ?: 0.0
                        val tick = state.cursor + (offset * TICKS_PER_QUARTER / state.divisions).roundToInt()
                        val position = ScorePosition(measureIndex, tick.coerceAtLeast(0))
                        for (wedge in child.children("direction-type").flatMap { it.children("wedge") }) {
                            val key = staff to (wedge.attribute("number").toIntOrNull() ?: 1)
                            when (wedge.attribute("type")) {
                                "crescendo" -> openHairpins[key] = position to true
                                "diminuendo" -> openHairpins[key] = position to false
                                "stop" -> openHairpins.remove(key)?.let { (start, cresc) ->
                                    if (start < position) hairpins.getOrPut(staff) { ArrayList() }
                                        .add(Hairpin(start, position, cresc))
                                }
                            }
                        }
                    }
                    "backup" -> {
                        val d = child.childText("duration")?.toDoubleOrNull() ?: 0.0
                        state.cursor -= (d * TICKS_PER_QUARTER / state.divisions).roundToInt()
                    }
                    "forward" -> {
                        val d = child.childText("duration")?.toDoubleOrNull() ?: 0.0
                        state.cursor += (d * TICKS_PER_QUARTER / state.divisions).roundToInt()
                    }
                }
            }
            measureIndex++
        }
        val count = measureIndex
        return (1..state.staffCount).map { staff ->
            val clef = state.clefs[staff] ?: if (staff == 1) Clef.TREBLE else Clef.BASS
            val measures = (0 until count).map { mi ->
                val acc = accFor(state, mi, staff)
                packMeasure(acc)
            }
            Part(
                id = if (state.staffCount == 1) state.id else "${state.id}_$staff",
                name = if (state.staffCount == 1) state.name else "${state.name} ($staff)",
                measures = measures,
                clef = clef,
                hairpins = hairpins[staff].orEmpty().sortedBy { it.start }
            )
        }
    }

    private fun accFor(state: PartState, measureIndex: Int, staff: Int): Acc {
        val list = state.measures.getOrPut(measureIndex) { ArrayList() }
        while (list.size < staff) list.add(Acc())
        return list[staff - 1]
    }

    private fun handleAttributes(state: PartState, attrsEl: Element, measureIndex: Int) {
        var time: TimeSignature? = null
        var key: KeySignature? = null
        var staff1Clef: Clef? = null
        attrsEl.childText("divisions")?.toIntOrNull()?.let { if (it > 0) state.divisions = it }
        attrsEl.child("key")?.let { k ->
            k.childText("fifths")?.toIntOrNull()?.let {
                state.key = KeySignature(it)
                key = state.key
            }
        }
        attrsEl.child("time")?.let { t ->
            val beats = t.childText("beats")?.toIntOrNull()
            val type = t.childText("beat-type")?.toIntOrNull()
            if (beats != null && type != null && beats > 0 && type > 0) {
                state.time = TimeSignature(beats, type)
                time = state.time
            }
        }
        attrsEl.children("clef").forEach { c ->
            val number = c.attribute("number").toIntOrNull() ?: 1
            val sign = c.childText("sign") ?: return@forEach
            val line = c.childText("line")?.toIntOrNull() ?: 0
            val clef = Clef.fromMusicXml(sign, line)
            state.clefs.putIfAbsent(number, clef)
            if (number == 1) staff1Clef = clef
        }
        val acc = accFor(state, measureIndex, 1)
        if (time != null || key != null || staff1Clef != null) {
            val old = acc.attributes ?: MeasureAttributes()
            acc.attributes = old.copy(
                timeSignature = time ?: old.timeSignature,
                keySignature = key ?: old.keySignature,
                clef = staff1Clef ?: old.clef
            )
        }
        // cambios de clave de pentagramas secundarios
        attrsEl.children("clef").forEach { c ->
            val number = c.attribute("number").toIntOrNull() ?: 1
            if (number > 1) {
                val sign = c.childText("sign") ?: return@forEach
                val line = c.childText("line")?.toIntOrNull() ?: 0
                val acc2 = accFor(state, measureIndex, number)
                val old = acc2.attributes ?: MeasureAttributes()
                acc2.attributes = old.copy(clef = Clef.fromMusicXml(sign, line))
            }
        }
    }

    private fun handleNote(state: PartState, noteEl: Element, measureIndex: Int) {
        val staff = noteEl.childText("staff")?.toIntOrNull()?.coerceIn(1, state.staffCount) ?: 1
        val acc = accFor(state, measureIndex, staff)
        val isChord = noteEl.child("chord") != null
        val isRest = noteEl.child("rest") != null
        val explicitTicks = noteEl.childText("duration")?.toDoubleOrNull()
            ?.let { (it * TICKS_PER_QUARTER / state.divisions).roundToInt() }
        val dots = noteEl.children("dot").size
        val typeStr = noteEl.childText("type")
        val tm = noteEl.child("time-modification")
        val actual = tm?.childText("actual-notes")?.toIntOrNull() ?: 1
        val normal = tm?.childText("normal-notes")?.toIntOrNull() ?: 1
        val duration = buildDuration(typeStr, dots, actual, normal, explicitTicks)
        val advance = explicitTicks ?: duration.ticks

        val pitch = if (isRest) null else parsePitch(noteEl)
        val start = if (isChord) (state.lastStart[staff] ?: state.cursor) else state.cursor
        if (!isChord) state.lastStart[staff] = start
        if (!isChord) state.cursor += advance

        // Ligaduras: <tie type="start"> sale de esta nota; <tie type="stop"> llega de la anterior.
        val tieStart = noteEl.children("tie").any { it.attribute("type") == "start" }
        val tieStop = noteEl.children("tie").any { it.attribute("type") == "stop" }

        val marks = noteEl.children("notations").flatMap { notation ->
            ScoreMark.entries.filter { mark ->
                val parent = if (mark.group.isEmpty()) notation else notation.child(mark.group)
                parent?.child(mark.xml) != null
            }
        }.toSet()
        val slurs = noteEl.children("notations").flatMap { it.children("slur") }
        val slurStart = slurs.any { it.attribute("type") == "start" }
        val slurStop = slurs.any { it.attribute("type") == "stop" }
        val element: ScoreElement = if (pitch == null) Rest(duration, noteEl.attribute("id").startsWith("mpb-drawn-rest-"))
        else Note(duration, pitch, tieStart, slurStart, slurStop, marks)
        val existing = acc.byStart[start]
        when {
            existing == null -> acc.byStart[start] = element
            pitch != null && existing is Note && existing.ticks == duration.ticks -> {
                acc.byStart[start] = Chord(
                    duration,
                    listOf(existing.pitch, pitch).sortedBy { it.diatonic },
                    existing.tieToNext || tieStart, existing.slurStart || slurStart,
                    existing.slurStop || slurStop, existing.marks + marks
                )
            }
            pitch != null && existing is Rest && existing.ticks == duration.ticks -> acc.byStart[start] = element
            pitch != null && existing is Chord && existing.ticks == duration.ticks -> {
                if (existing.pitches.none { it.diatonic == pitch.diatonic }) {
                    acc.byStart[start] = existing.copy(pitches = (existing.pitches + pitch).sortedBy { it.diatonic },
                        marks = existing.marks + marks, slurStart = existing.slurStart || slurStart,
                        slurStop = existing.slurStop || slurStop)
                }
            }
            else -> Unit // otra voz solapada: se conserva el primer evento
        }
        if (!isChord && pitch != null) {
            if (tieStop) {
                // La nota anterior (mismo pentagrama, posiblemente del compás previo) queda ligada a ésta.
                val prev = state.lastPitched
                if (prev != null && prev.second == staff) {
                    val prevAcc = state.measures[prev.first]?.getOrNull(prev.second - 1)
                    when (val prevEl = prevAcc?.byStart?.get(prev.third)) {
                        is Note -> prevAcc!!.byStart[prev.third] = prevEl.copy(tieToNext = true)
                        is Chord -> prevAcc!!.byStart[prev.third] = prevEl.copy(tieToNext = true)
                        else -> Unit
                    }
                }
            }
            state.lastPitched = Triple(measureIndex, staff, start)
        }
    }

    private fun parsePitch(noteEl: Element): Pitch? {
        val pitchEl = noteEl.child("pitch") ?: return null
        val step = when (pitchEl.childText("step")?.uppercase()) {
            "C" -> Step.C; "D" -> Step.D; "E" -> Step.E; "F" -> Step.F
            "G" -> Step.G; "A" -> Step.A; "B" -> Step.B; else -> return null
        }
        val octave = pitchEl.childText("octave")?.toIntOrNull() ?: return null
        val alter = pitchEl.childText("alter")?.toDoubleOrNull()?.roundToInt() ?: 0
        return Pitch(step, octave, alter)
    }

    private fun buildDuration(typeStr: String?, dots: Int, actual: Int, normal: Int, explicitTicks: Int?): Duration {
        val type = when (typeStr?.lowercase()) {
            "breve" -> NoteType.BREVE
            "whole" -> NoteType.WHOLE
            "half" -> NoteType.HALF
            "quarter" -> NoteType.QUARTER
            "eighth" -> NoteType.EIGHTH
            "16th" -> NoteType.SIXTEENTH
            "32nd", "64th", "128th" -> NoteType.THIRTY_SECOND
            else -> null
        }
        if (type != null) {
            val d = Duration(type, dots.coerceIn(0, 3), actual, normal)
            if (explicitTicks == null || explicitTicks <= 0) return d
            return if (abs(d.ticks - explicitTicks) <= maxOf(8, type.baseTicks / 16)) d
            else Duration.fromTicks(explicitTicks)
        }
        return explicitTicks?.let { Duration.fromTicks(it) } ?: Duration(NoteType.QUARTER)
    }

    private fun packMeasure(acc: Acc): Measure {
        val out = ArrayList<ScoreElement>()
        var cursor = 0
        for ((start, el) in acc.byStart.toSortedMap()) {
            if (start < cursor) continue
            if (start > cursor) {
                Duration.decompose(start - cursor).forEach { out.add(Rest(it)) }
                cursor = start
            }
            out.add(el)
            cursor = start + el.ticks
        }
        return Measure(elements = out, attributes = acc.attributes)
    }

    // ------------------------------------------------------------------ encode

    override fun encode(score: Score): ByteArray = encodeXml(score).toByteArray(Charsets.UTF_8)

    fun encodeMxl(score: Score): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zip ->
            zip.putNextEntry(ZipEntry("META-INF/container.xml"))
            zip.write(
                """<?xml version="1.0" encoding="UTF-8"?>
<container><rootfiles><rootfile full-path="score.musicxml" media-type="application/vnd.recordare.musicxml+xml"/></rootfiles></container>""".trimIndent().toByteArray(Charsets.UTF_8)
            )
            zip.closeEntry()
            zip.putNextEntry(ZipEntry("score.musicxml"))
            zip.write(encodeXml(score).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
        }
        return baos.toByteArray()
    }

    private fun encodeXml(score: Score): String {
        val sb = StringBuilder(8192)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<score-partwise version=\"4.0\">\n")
        sb.append("  <work><work-title>").append(escapeXml(score.title)).append("</work-title></work>\n")
        if (score.composer.isNotBlank()) {
            sb.append("  <identification><creator type=\"composer\">").append(escapeXml(score.composer))
                .append("</creator><encoding><software>Cleftone</software></encoding></identification>\n")
        }
        sb.append("  <part-list>\n")
        score.parts.forEachIndexed { i, p ->
            val id = partId(i)
            sb.append("    <score-part id=\"").append(id).append("\"><part-name>")
                .append(escapeXml(p.name)).append("</part-name></score-part>\n")
        }
        sb.append("  </part-list>\n")

        score.parts.forEachIndexed { pi, part ->
            sb.append("  <part id=\"").append(partId(pi)).append("\">\n")
            val attrs = part.effectiveAttributes()
            val wedges = part.hairpins.filter {
                it.start < it.end && it.start.measure in part.measures.indices && it.end.measure in part.measures.indices
            }.flatMapIndexed { i, h ->
                val number = i % 16 + 1
                listOf(Triple(h.start, if (h.crescendo) "crescendo" else "diminuendo", number),
                    Triple(h.end, "stop", number))
            }.groupBy { it.first.measure }
            part.measures.forEachIndexed { mi, measure ->
                val eff = attrs.getOrNull(mi)
                val prev = attrs.getOrNull(mi - 1)
                sb.append("    <measure number=\"").append(mi + 1).append("\">\n")
                if (mi == 0 || (eff != null && prev != null && (eff.timeSignature != prev.timeSignature ||
                            eff.keySignature != prev.keySignature || eff.clef != prev.clef))
                ) {
                    sb.append("      <attributes>\n")
                    if (mi == 0) sb.append("        <divisions>").append(TICKS_PER_QUARTER).append("</divisions>\n")
                    if (eff != null && (mi == 0 || prev == null || eff.keySignature != prev.keySignature)) {
                        sb.append("        <key><fifths>").append(eff.keySignature.fifths).append("</fifths></key>\n")
                    }
                    if (eff != null && (mi == 0 || prev == null || eff.timeSignature != prev.timeSignature)) {
                        sb.append("        <time><beats>").append(eff.timeSignature.numerator)
                            .append("</beats><beat-type>").append(eff.timeSignature.denominator)
                            .append("</beat-type></time>\n")
                    }
                    if (eff != null && (mi == 0 || prev == null || eff.clef != prev.clef)) {
                        appendClef(sb, eff.clef)
                    }
                    sb.append("      </attributes>\n")
                }
                for ((position, type, number) in wedges[mi].orEmpty().sortedWith(
                    compareBy({ it.first.tick }, { it.second != "stop" })
                )) {
                    sb.append("      <direction placement=\"below\"><direction-type><wedge type=\"")
                        .append(type).append("\" number=\"").append(number)
                        .append("\"/></direction-type><offset>").append(position.tick).append("</offset></direction>\n")
                }
                for ((ei, el) in measure.elements.withIndex()) {
                    val tieStart = when (el) {
                        is Note -> el.tieToNext
                        is Chord -> el.tieToNext
                        else -> false
                    }
                    val tieStop = ScoreOps.isTieStop(score, ElementRef(pi, mi, ei))
                    when (el) {
                        is Rest -> appendNote(sb, null, el.duration, chord = false,
                            id = if (el.drawn) "mpb-drawn-rest-$pi-$mi-$ei" else null)
                        is Note -> appendNote(sb, el.pitch, el.duration, chord = false, tieStart = tieStart,
                            tieStop = tieStop, marks = el.marks, slurStart = el.slurStart, slurStop = el.slurStop)
                        is Chord -> el.pitches.forEachIndexed { k, pitch ->
                            appendNote(sb, pitch, el.duration, chord = k > 0, tieStart = tieStart,
                                tieStop = tieStop, marks = el.marks, slurStart = el.slurStart, slurStop = el.slurStop)
                        }
                    }
                }
                if (mi == part.measures.size - 1) {
                    sb.append("      <barline location=\"right\"><bar-style>light-heavy</bar-style></barline>\n")
                }
                sb.append("    </measure>\n")
            }
            sb.append("  </part>\n")
        }
        sb.append("</score-partwise>\n")
        return sb.toString()
    }

    private fun partId(index: Int): String = "P${index + 1}"

    private fun appendClef(sb: StringBuilder, clef: Clef) {
        val (sign, line) = when (clef) {
            Clef.TREBLE -> "G" to 2
            Clef.BASS -> "F" to 4
            Clef.ALTO -> "C" to 3
            Clef.TENOR -> "C" to 4
        }
        sb.append("        <clef><sign>").append(sign).append("</sign><line>").append(line).append("</line></clef>\n")
    }

    private fun appendNote(
        sb: StringBuilder,
        pitch: Pitch?,
        d: Duration,
        chord: Boolean,
        tieStart: Boolean = false,
        tieStop: Boolean = false,
        marks: Set<ScoreMark> = emptySet(),
        slurStart: Boolean = false,
        slurStop: Boolean = false,
        id: String? = null
    ) {
        if (id == null) sb.append("      <note>\n") else sb.append("      <note id=\"$id\">\n")
        if (chord) sb.append("        <chord/>\n")
        if (pitch == null) {
            sb.append("        <rest/>\n")
        } else {
            sb.append("        <pitch><step>").append(pitch.step.name).append("</step>")
            if (pitch.alter != 0) sb.append("<alter>").append(pitch.alter).append("</alter>")
            sb.append("<octave>").append(pitch.octave).append("</octave></pitch>\n")
        }
        sb.append("        <duration>").append(d.ticks).append("</duration>\n")
        // <tie> va justo después de <duration>; si la nota recibe y envía ligadura,
        // la convención MusicXML es escribir primero el stop y luego el start.
        if (tieStop) sb.append("        <tie type=\"stop\"/>\n")
        if (tieStart) sb.append("        <tie type=\"start\"/>\n")
        sb.append("        <voice>1</voice>\n")
        sb.append("        <type>").append(typeName(d.type)).append("</type>\n")
        repeat(d.dots.coerceIn(0, 3)) { sb.append("        <dot/>\n") }
        if (d.isTuplet) {
            sb.append("        <time-modification><actual-notes>").append(d.actualNotes)
                .append("</actual-notes><normal-notes>").append(d.normalNotes).append("</normal-notes></time-modification>\n")
        }
        if (!chord && (marks.isNotEmpty() || slurStart || slurStop)) {
            sb.append("        <notations>")
            if (slurStop) sb.append("<slur type=\"stop\" number=\"1\"/>")
            if (slurStart) sb.append("<slur type=\"start\" number=\"1\"/>")
            for ((group, items) in marks.groupBy { it.group }) {
                if (group.isNotEmpty()) sb.append("<$group>")
                items.forEach { sb.append("<${it.xml}/>") }
                if (group.isNotEmpty()) sb.append("</$group>")
            }
            sb.append("</notations>\n")
        }
        sb.append("      </note>\n")
    }

    private fun typeName(t: NoteType): String = when (t) {
        NoteType.BREVE -> "breve"
        NoteType.WHOLE -> "whole"
        NoteType.HALF -> "half"
        NoteType.QUARTER -> "quarter"
        NoteType.EIGHTH -> "eighth"
        NoteType.SIXTEENTH -> "16th"
        NoteType.THIRTY_SECOND -> "32nd"
    }
}

// ---------------------------------------------------------------- DOM helpers

internal fun Element.children(): List<Element> {
    val out = ArrayList<Element>()
    val nodes = childNodes
    for (i in 0 until nodes.length) {
        val n = nodes.item(i)
        if (n is Element) out.add(n)
    }
    return out
}

internal fun Element.children(name: String): List<Element> = children().filter { it.tagName == name }

internal fun Element.child(name: String): Element? = children().firstOrNull { it.tagName == name }

internal fun Element.childText(name: String): String? = child(name)?.textContent?.trim()

internal fun Element.attribute(name: String): String = getAttribute(name)?.trim().orEmpty()

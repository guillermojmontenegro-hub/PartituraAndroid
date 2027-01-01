package com.guillermomontenegro.cleftone.core.io

import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.ElementRef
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
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import org.w3c.dom.Element
import org.w3c.dom.NodeList
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

/** Lectura y escritura de MEI (Music Encoding Initiative, subconjunto de notas, silencios y acordes). */
object MeiCodec : ScoreCodec {
    override val format = ScoreFormat.MEI

    // ------------------------------------------------------------------ decode

    override fun decode(bytes: ByteArray, fileName: String?): Score {
        val strings = UserStrings.Spanish
        val doc = try {
            val f = DocumentBuilderFactory.newInstance()
            f.isNamespaceAware = false
            f.newDocumentBuilder().parse(ByteArrayInputStream(bytes))
        } catch (e: Exception) {
            throw ScoreFormatException(strings.meiBadFormat(e.message.orEmpty()), e)
        }
        val root = doc.documentElement
        if (root.tagName.lowercase() != "mei") throw ScoreFormatException(strings.meiNotMei())
        val title = all(root, "title").firstOrNull()?.textContent?.trim()?.ifBlank { null } ?: "Sin título"
        val composer = all(root, "persName").firstOrNull { it.attribute("role").contains("composer", true) }
            ?.textContent?.trim().orEmpty()
        val scoreEl = all(root, "score").firstOrNull() ?: throw ScoreFormatException(strings.meiNoScore())
        val scoreDef = all(scoreEl, "scoreDef").firstOrNull()
        var time = TimeSignature.COMMON
        var key = KeySignature(0)
        val staffDefs = ArrayList<Pair<Int, Clef>>()
        if (scoreDef != null) {
            scoreDef.attribute("meter.count").toIntOrNull()?.let { n ->
                scoreDef.attribute("meter.unit").toIntOrNull()?.let { u -> if (n > 0 && u > 0) time = TimeSignature(n, u) }
            }
            scoreDef.attribute("key.sig").toDoubleOrNull()?.let { key = KeySignature(it.toInt()) }
            for (sd in all(scoreDef, "staffDef")) {
                val n = sd.attribute("n").toIntOrNull() ?: continue
                val shape = sd.attribute("clef.shape").ifBlank { "G" }
                val line = sd.attribute("clef.line").toIntOrNull() ?: 0
                staffDefs.add(n to Clef.fromMusicXml(shape, line))
            }
        }
        val maxStaff = maxOf(staffDefs.maxOfOrNull { it.first } ?: 1, 1)
        val clefByStaff = staffDefs.toMap()
        val measuresByStaff = (1..maxStaff).associateWith { ArrayList<Measure>() }.toMutableMap()
        val measureEls = all(scoreEl, "measure")
        var mi = 0
        for (mEl in measureEls) {
            mi++
            val staffEls = all(mEl, "staff")
            for (st in staffEls) {
                val n = st.attribute("n").toIntOrNull() ?: 1
                if (n !in 1..maxStaff) continue
                val layer = all(st, "layer").firstOrNull() ?: st
                val elements = ArrayList<ScoreElement>()
                for (child in layer.children()) {
                    when (child.tagName.lowercase()) {
                        "note" -> parseMeiNote(child)?.let { elements.add(it) }
                        "rest" -> elements.add(Rest(parseMeiDuration(child)))
                        "chord" -> {
                            val dur = parseMeiDuration(child)
                            val pitches = all(child, "note").mapNotNull { parseMeiPitch(it) }
                            if (pitches.size == 1) elements.add(Note(dur, pitches[0]))
                            else if (pitches.size > 1) elements.add(Chord(dur, pitches.sortedBy { it.diatonic }))
                        }
                        "mrest" -> { /* compás completo de silencio: lo rellena normalize */ }
                        "space" -> elements.add(Rest(parseMeiDuration(child)))
                    }
                }
                val attrs = if (mi == 1) MeasureAttributes(time, key, clefByStaff[n] ?: Clef.TREBLE) else null
                measuresByStaff.getValue(n).add(Measure(elements, attrs))
            }
        }
        val parts = (1..maxStaff).map { n ->
            val clef = clefByStaff[n] ?: if (n == 1) Clef.TREBLE else Clef.BASS
            Part(
                id = "P$n",
                name = if (maxStaff == 1) "Voz" else "Pentagrama $n",
                measures = measuresByStaff.getValue(n),
                clef = clef
            )
        }
        // La importación respeta la notación original: no se fusionan silencios contiguos.
        return ScoreOps.normalize(
            Score(title = title, composer = composer, parts = parts),
            mergeRests = false
        )
    }

    private fun parseMeiPitch(note: Element): Pitch? {
        val step = when (note.attribute("pname").lowercase()) {
            "c" -> Step.C; "d" -> Step.D; "e" -> Step.E; "f" -> Step.F
            "g" -> Step.G; "a" -> Step.A; "b" -> Step.B; else -> return null
        }
        val oct = note.attribute("oct").toIntOrNull() ?: 4
        val alter = when (note.attribute("accid").lowercase()) {
            "s" -> 1; "f" -> -1; "ss", "x" -> 2; "ff" -> -2; "n", "" -> 0; else -> 0
        }
        return Pitch(step, oct, alter)
    }

    private fun parseMeiDuration(el: Element): Duration {
        val type = when (el.attribute("dur").lowercase()) {
            "long", "maxima", "breve", "0" -> NoteType.BREVE
            "1" -> NoteType.WHOLE
            "2" -> NoteType.HALF
            "4" -> NoteType.QUARTER
            "8" -> NoteType.EIGHTH
            "16" -> NoteType.SIXTEENTH
            "32", "64", "128" -> NoteType.THIRTY_SECOND
            else -> NoteType.QUARTER
        }
        val dots = el.attribute("dots").toIntOrNull() ?: if (el.attribute("dot") == "true") 1 else 0
        val num = el.attribute("num").toIntOrNull()
        val numbase = el.attribute("numbase").toIntOrNull()
        return if (num != null && numbase != null && num > 0 && numbase > 0) {
            Duration(type, dots, num, numbase)
        } else Duration(type, dots)
    }

    private fun parseMeiNote(el: Element): Note? {
        val p = parseMeiPitch(el) ?: return null
        return Note(parseMeiDuration(el), p)
    }

    // ------------------------------------------------------------------ encode

    override fun encode(score: Score): ByteArray {
        val sb = StringBuilder(4096)
        sb.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
        sb.append("<mei xmlns=\"http://www.music-encoding.org/ns/mei\" meiversion=\"5.0\">\n")
        sb.append("  <meiHead>\n    <fileDesc>\n      <titleStmt>\n")
        sb.append("        <title>").append(escapeXml(score.title)).append("</title>\n")
        if (score.composer.isNotBlank()) {
            sb.append("        <respStmt><persName role=\"composer\">").append(escapeXml(score.composer)).append("</persName></respStmt>\n")
        }
        sb.append("      </titleStmt>\n      <pubStmt/>\n    </fileDesc>\n  </meiHead>\n")
        sb.append("  <music>\n    <body>\n      <mdiv>\n        <score>\n")
        val firstAttrs = score.parts.firstOrNull()?.effectiveAttributes()?.firstOrNull()
        val time = firstAttrs?.timeSignature ?: TimeSignature.COMMON
        val key = firstAttrs?.keySignature ?: KeySignature(0)
        sb.append("          <scoreDef meter.count=\"").append(time.numerator).append("\" meter.unit=\"")
            .append(time.denominator).append("\" key.sig=\"").append(key.fifths).append("\">\n")
        sb.append("            <staffGrp>\n")
        score.parts.forEachIndexed { i, part ->
            val clef = part.effectiveAttributes().firstOrNull()?.clef ?: part.clef
            sb.append("              <staffDef n=\"").append(i + 1).append("\" lines=\"5\" clef.shape=\"")
                .append(clefShape(clef)).append("\" clef.line=\"").append(clefLine(clef)).append("\" label=\"")
                .append(escapeXml(part.name)).append("\"/>\n")
        }
        sb.append("            </staffGrp>\n          </scoreDef>\n          <section>\n")
        val maxMeasures = score.parts.maxOfOrNull { it.measures.size } ?: 0
        val allAttrs = score.parts.map { it.effectiveAttributes() }
        for (mi in 0 until maxMeasures) {
            sb.append("            <measure n=\"").append(mi + 1).append("\">\n")
            score.parts.forEachIndexed { pi, part ->
                sb.append("              <staff n=\"").append(pi + 1).append("\">\n")
                sb.append("                <layer n=\"1\">\n")
                val measure = part.measures.getOrNull(mi)
                val eff = allAttrs[pi].getOrNull(mi)
                val prev = allAttrs[pi].getOrNull(mi - 1)
                if (measure != null) {
                    if (mi > 0 && eff != null && prev != null &&
                        (eff.timeSignature != prev.timeSignature || eff.keySignature != prev.keySignature)
                    ) {
                        sb.append("                  <scoreDef meter.count=\"").append(eff.timeSignature.numerator)
                            .append("\" meter.unit=\"").append(eff.timeSignature.denominator)
                            .append("\" key.sig=\"").append(eff.keySignature.fifths).append("\"/>\n")
                    }
                    for ((ei, el) in measure.elements.withIndex()) {
                        // tie="i" inicia la ligadura; tie="t" la termina (pares adyacentes).
                        val tieStart = when (el) {
                            is Note -> el.tieToNext
                            is Chord -> el.tieToNext
                            else -> false
                        }
                        val tieStop = ScoreOps.isTieStop(score, ElementRef(pi, mi, ei))
                        val tieAttr = when {
                            tieStart && tieStop -> " tie=\"m\""
                            tieStart -> " tie=\"i\""
                            tieStop -> " tie=\"t\""
                            else -> ""
                        }
                        when (el) {
                            is Rest -> sb.append("                  <rest dur=\"").append(meiDur(el.duration.type))
                                .append("\"").append(meiDots(el.duration)).append("/>\n")
                            is Note -> sb.append("                  ").append(meiNote(el.duration, el.pitch, tieAttr)).append("\n")
                            is Chord -> {
                                sb.append("                  <chord dur=\"").append(meiDur(el.duration.type)).append("\"")
                                    .append(meiDots(el.duration)).append(">")
                                el.pitches.forEach { p ->
                                    sb.append("<note pname=\"").append(p.step.name.lowercase()).append("\" oct=\"")
                                        .append(p.octave).append("\"").append(meiAccid(p)).append(tieAttr).append("/>")
                                }
                                sb.append("</chord>\n")
                            }
                        }
                    }
                }
                sb.append("                </layer>\n              </staff>\n")
            }
            sb.append("            </measure>\n")
        }
        sb.append("          </section>\n        </score>\n      </mdiv>\n    </body>\n  </music>\n</mei>\n")
        return sb.toString().toByteArray(Charsets.UTF_8)
    }

    private fun meiNote(d: Duration, p: Pitch, tieAttr: String = ""): String =
        "<note pname=\"${p.step.name.lowercase()}\" oct=\"${p.octave}\" dur=\"${meiDur(d.type)}\"${meiDots(d)}${meiAccid(p)}$tieAttr/>"

    private fun meiAccid(p: Pitch): String = when (p.alter) {
        1 -> " accid=\"s\""
        2 -> " accid=\"ss\""
        -1 -> " accid=\"f\""
        -2 -> " accid=\"ff\""
        else -> ""
    }

    private fun meiDots(d: Duration): String {
        val sb = StringBuilder()
        if (d.dots > 0) sb.append(" dots=\"").append(d.dots).append("\"")
        if (d.isTuplet) sb.append(" num=\"").append(d.actualNotes).append("\" numbase=\"").append(d.normalNotes).append("\"")
        return sb.toString()
    }

    private fun meiDur(t: NoteType): String = when (t) {
        NoteType.BREVE -> "long"
        NoteType.WHOLE -> "1"
        NoteType.HALF -> "2"
        NoteType.QUARTER -> "4"
        NoteType.EIGHTH -> "8"
        NoteType.SIXTEENTH -> "16"
        NoteType.THIRTY_SECOND -> "32"
    }

    private fun clefShape(c: Clef): String = when (c) {
        Clef.TREBLE -> "G"; Clef.BASS -> "F"; Clef.ALTO, Clef.TENOR -> "C"
    }

    private fun clefLine(c: Clef): Int = when (c) {
        Clef.TREBLE -> 2; Clef.BASS -> 4; Clef.ALTO -> 3; Clef.TENOR -> 4
    }

    private fun all(root: Element, tag: String): List<Element> {
        val list = root.getElementsByTagName(tag)
        val out = ArrayList<Element>(list.length)
        for (i in 0 until list.length) (list.item(i) as? Element)?.let { out.add(it) }
        return out
    }

    @Suppress("unused")
    private fun NodeList.toElements(): List<Element> = (0 until length).mapNotNull { item(it) as? Element }
}

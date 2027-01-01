package com.guillermomontenegro.cleftone.core.io

import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.Measure
import com.guillermomontenegro.cleftone.core.model.MeasureAttributes
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.Part
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreElement
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.TICKS_PER_QUARTER
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import kotlin.math.roundToInt

/** Lectura y escritura de notación ABC (subconjunto melódico: notas, silencios, acordes y compases). */
object AbcCodec : ScoreCodec {
    override val format = ScoreFormat.ABC

    // ------------------------------------------------------------------ decode

    private class VoiceBuilder(val id: String) {
        val measures = ArrayList<Measure>()
        var elements = ArrayList<ScoreElement>()
        var pendingAttrs: MeasureAttributes? = null
        var currentTime = TimeSignature.COMMON
        var pendingTime: TimeSignature? = null
        val accidentals = HashMap<String, Int>()
    }

    override fun decode(bytes: ByteArray, fileName: String?): Score {
        val text = String(bytes, Charsets.UTF_8)
        var title = "Sin título"
        var composer = ""
        var key = KeySignature(0)
        var time = TimeSignature.COMMON
        var unitTicks = TICKS_PER_QUARTER * 4 / 8 // L:1/8 por defecto
        var currentKey = key
        var bodyStarted = false
        val voices = LinkedHashMap<String, VoiceBuilder>()
        var currentVoiceId = ""
        fun voice(): VoiceBuilder = voices.getOrPut(currentVoiceId) { VoiceBuilder(currentVoiceId) }
        var sawAnyVoiceField = false
        var music = StringBuilder()

        // Primera pasada: cabecera hasta K: y cuerpo (hasta el siguiente X:)
        val lines = text.split('\n')
        val body = StringBuilder()
        for (raw in lines) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("%")) continue
            if (line.startsWith("X:") && bodyStarted) break // segunda melodía: se ignora
            if (line.length >= 2 && line[1] == ':' && line[0].isLetter()) {
                val field = line[0].uppercaseChar()
                val value = line.substring(2).trim()
                when (field) {
                    'T' -> if (title == "Sin título") title = value
                    'C' -> if (composer.isBlank()) composer = value
                    'M' -> {
                        val ts = parseMeter(value)
                        if (ts != null) {
                            time = ts
                            if (bodyStarted) voice().pendingTime = ts
                        }
                    }
                    'L' -> {
                        val ticks = parseUnitLength(value)
                        if (ticks != null) unitTicks = ticks
                    }
                    'K' -> {
                        key = parseKey(value)
                        currentKey = key
                        if (!bodyStarted) {
                            bodyStarted = true
                        } else {
                            voice().pendingAttrs = (voice().pendingAttrs ?: MeasureAttributes()).copy(keySignature = key)
                        }
                    }
                    'V' -> {
                        if (bodyStarted) {
                            sawAnyVoiceField = true
                            currentVoiceId = value.substringBefore(' ').trim()
                            voice()
                        }
                    }
                    else -> Unit // campos no musicales (Q, W, w, O, R, N, ...): se ignoran
                }
                continue // cualquier línea de campo queda fuera del cuerpo musical
            }
            if (bodyStarted) body.append(line).append('\n')
        }
        if (!bodyStarted) throw ScoreFormatException(UserStrings.Spanish.abcNoKey())

        // Segunda pasada: música
        val parser = BodyParser(body.toString(), unitTicks, time, currentKey, voices, ::voice)
        parser.parse()

        val parts = voices.values.mapIndexed { i, vb ->
            // cerrar compases pendientes
            if (vb.elements.isNotEmpty()) flushMeasure(vb)
            vb.accidentals.clear()
            val measures = vb.measures.ifEmpty { listOf(Measure(attributes = MeasureAttributes(time, key, Clef.TREBLE))) }
            Part(
                id = "P${i + 1}",
                name = if (voices.size == 1 || vb.id.isBlank()) "Voz" else "Voz ${vb.id}",
                measures = measures,
                clef = Clef.TREBLE
            )
        }
        if (parts.isEmpty()) throw ScoreFormatException(UserStrings.Spanish.abcNoNotes())
        // La importación respeta la notación original: no se fusionan silencios contiguos.
        return ScoreOps.normalize(
            Score(title = title, composer = composer, parts = parts),
            mergeRests = false
        )
    }

    private fun flushMeasure(vb: VoiceBuilder) {
        if (vb.elements.isEmpty() && vb.pendingAttrs == null && vb.pendingTime == null) return
        val ts = vb.currentTime
        val ticks = ts.ticksPerMeasure
        val fit = ArrayList<ScoreElement>()
        var overflow = ArrayList<ScoreElement>()
        var cur = 0
        for (e in vb.elements) {
            if (cur + e.ticks <= ticks) {
                fit.add(e); cur += e.ticks
            } else {
                overflow.add(e)
            }
        }
        if (cur < ticks) Duration.decompose(ticks - cur).forEach { fit.add(Rest(it)) }
        val attrs = vb.pendingAttrs?.copy(timeSignature = vb.pendingTime ?: vb.pendingAttrs?.timeSignature)
            ?: vb.pendingTime?.let { MeasureAttributes(timeSignature = it) }
        vb.measures.add(Measure(fit, attrs))
        vb.pendingTime?.let { vb.currentTime = it }
        vb.pendingTime = null
        vb.pendingAttrs = null
        vb.elements = overflow
        vb.accidentals.clear()
    }

    private fun parseMeter(v: String): TimeSignature? {
        val t = v.trim()
        if (t.equals("C", true)) return TimeSignature(4, 4)
        if (t.equals("C|", true)) return TimeSignature(2, 2)
        val m = Regex("^(\\d+)\\s*/\\s*(\\d+)$").find(t) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        val d = m.groupValues[2].toIntOrNull() ?: return null
        if (n <= 0 || d <= 0) return null
        return TimeSignature(n, d)
    }

    private fun parseUnitLength(v: String): Int? {
        val m = Regex("^(\\d+)\\s*/\\s*(\\d+)$").find(v.trim()) ?: return null
        val n = m.groupValues[1].toIntOrNull() ?: return null
        val d = m.groupValues[2].toIntOrNull() ?: return null
        if (n <= 0 || d <= 0) return null
        return (TICKS_PER_QUARTER * 4.0 * n / d).roundToInt()
    }

    private fun parseKey(v: String): KeySignature {
        val t = v.trim().substringBefore(' ').substringBefore('"')
        val m = Regex("^([A-Ga-g])([#b]?)(.*)$").find(t) ?: return KeySignature(0)
        val letter = m.groupValues[1].uppercase()
        val acc = when (m.groupValues[2]) { "#" -> 1; "b" -> -1; else -> 0 }
        val mode = m.groupValues[3].lowercase()
        val majorFifths = when (letter) {
            "C" -> 0; "G" -> 1; "D" -> 2; "A" -> 3; "E" -> 4; "B" -> 5; "F" -> -1; else -> 0
        } + 7 * acc
        val fifths = when {
            mode.startsWith("m") && !mode.startsWith("maj") && !mode.startsWith("mix") -> majorFifths - 3
            mode.startsWith("mix") -> majorFifths - 1
            mode.startsWith("dor") -> majorFifths - 2
            mode.startsWith("phr") -> majorFifths - 3
            mode.startsWith("lyd") -> majorFifths + 1
            mode.startsWith("loc") -> majorFifths - 5
            else -> majorFifths
        }
        return KeySignature(fifths.coerceIn(-7, 7))
    }

    private class BodyParser(
        private val s: String,
        private var unitTicks: Int,
        initialTime: TimeSignature,
        private var key: KeySignature,
        private val voices: Map<String, VoiceBuilder>,
        private val voice: () -> VoiceBuilder
    ) {
        private var i = 0
        private val measureTokens = StringBuilder()

        init {
            voice().currentTime = initialTime
        }

        fun parse() {
            while (i < s.length) {
                val c = s[i]
                when {
                    c == '%' -> { while (i < s.length && s[i] != '\n') i++ }
                    c == '\n' || c == ' ' || c == '\t' || c == '\r' -> i++
                    c == '|' || c == ':' -> {
                        // barra (posiblemente compuesta)
                        if (c == '|' && i + 1 < s.length && (s[i + 1] == ']' || s[i + 1] == '|' || s[i + 1] == ':')) i++
                        if (c == ':' && i + 1 < s.length && (s[i + 1] == '|' || s[i + 1] == ':')) i++
                        i++
                        flushMeasure(voice())
                        // si no había contenido ni attrs pendientes, flushMeasure no debe crear compás vacío
                    }
                    c == '[' -> {
                        // ¿campo inline [K:...], [M:...], [L:...] o acorde [CEG]?
                        val close = s.indexOf(']', i)
                        if (close < 0) { i++; continue }
                        val inner = s.substring(i + 1, close)
                        val fieldMatch = Regex("^([A-Za-z]):(.*)$").find(inner)
                        if (fieldMatch != null) {
                            val f = fieldMatch.groupValues[1].uppercase()
                            val v = fieldMatch.groupValues[2].trim()
                            when (f) {
                                "K" -> { key = parseKey(v); voice().pendingAttrs = (voice().pendingAttrs ?: MeasureAttributes()).copy(keySignature = key); voice().accidentals.clear() }
                                "M" -> parseMeter(v)?.let { voice().pendingTime = it }
                                "L" -> parseUnitLength(v)?.let { unitTicks = it }
                            }
                            i = close + 1
                            continue
                        }
                        val (chord, next) = parseChord(i, close)
                        if (chord != null) add(chord.first to chord.second)
                        i = next
                    }
                    c == 'z' || c == 'x' -> {
                        i++
                        val (num, den) = parseLength()
                        val ticks = lengthTicks(num, den)
                        voice().elements.add(Rest(Duration.fromTicks(ticks)))
                    }
                    c in 'A'..'G' || c in 'a'..'g' -> {
                        val (pitch, next) = parsePitchAt(i, null)
                        i = next
                        val (num, den) = parseLength()
                        val ticks = lengthTicks(num, den)
                        voice().elements.add(Note(Duration.fromTicks(ticks), pitch))
                    }
                    c == '^' || c == '_' || c == '=' -> {
                        // alteración suelta: aplica a la siguiente nota
                        val (alter, next) = parseAccidental(i)
                        if (next < s.length && (s[next] in 'A'..'G' || s[next] in 'a'..'g')) {
                            val (pitch, after) = parsePitchAt(next, alter)
                            i = after
                            val (num, den) = parseLength()
                            voice().elements.add(Note(Duration.fromTicks(lengthTicks(num, den)), pitch))
                        } else {
                            i = next
                        }
                    }
                    c == '{' -> { // grace notes: se omiten
                        val close = s.indexOf('}', i)
                        i = if (close < 0) s.length else close + 1
                    }
                    c == '!' || c == '+' -> { // decoración !trill!
                        val close = s.indexOf(c, i + 1)
                        i = if (close < 0) i + 1 else close + 1
                    }
                    c == '"' -> { // acorde/letra entre comillas
                        val close = s.indexOf('"', i + 1)
                        i = if (close < 0) i + 1 else close + 1
                    }
                    c == '(' || c == ')' || c == '-' || c == '>' || c == '<' || c == '.' || c == '~' || c == 'u' || c == 'v' -> i++
                    else -> i++
                }
            }
        }

        private fun add(pitched: Pair<Pitch, Int>?) {
            if (pitched == null) return
            val (p, ticks) = pitched
            voice().elements.add(Note(Duration.fromTicks(ticks), p))
        }

        private fun lengthTicks(num: Int, den: Int): Int = (unitTicks * num.toDouble() / den).roundToInt().coerceAtLeast(1)

        private fun parseAccidental(start: Int): Pair<Int, Int> {
            var j = start
            var alter = 0
            when (s[j]) {
                '^' -> { alter = 1; j++; if (j < s.length && s[j] == '^') { alter = 2; j++ } }
                '_' -> { alter = -1; j++; if (j < s.length && s[j] == '_') { alter = -2; j++ } }
                '=' -> { alter = 0; j++ }
            }
            return alter to j
        }

        /** Lee una nota (con alteración opcional ya consumida) en [start]. */
        private fun parsePitchAt(start: Int, visibleAlter: Int?): Pair<Pitch, Int> {
            val letter = s[start].lowercaseChar()
            val step = when (letter) { 'c' -> Step.C; 'd' -> Step.D; 'e' -> Step.E; 'f' -> Step.F; 'g' -> Step.G; 'a' -> Step.A; else -> Step.B }
            var octave = if (s[start].isUpperCase()) 4 else 5
            var j = start + 1
            while (j < s.length) {
                if (s[j] == ',') { octave--; j++ }
                else if (s[j] == '\'') { octave++; j++ }
                else break
            }
            val vb = voice()
            val accKey = "${step.name}$octave"
            val base = vb.accidentals[accKey] ?: key.alterFor(step)
            val alter = if (visibleAlter != null) {
                vb.accidentals[accKey] = visibleAlter
                visibleAlter
            } else base
            return Pitch(step, octave, alter) to j
        }

        private fun parseLength(): Pair<Int, Int> {
            var num = 0
            var hasNum = false
            while (i < s.length && s[i].isDigit()) { num = num * 10 + (s[i] - '0'); i++; hasNum = true }
            var slashes = 0
            var den = 1
            var hasExplicitDen = false
            while (i < s.length && s[i] == '/') {
                slashes++; i++
                var d = 0
                var hasD = false
                while (i < s.length && s[i].isDigit()) { d = d * 10 + (s[i] - '0'); i++; hasD = true }
                if (hasD) { den = d; hasExplicitDen = true; break }
            }
            if (!hasExplicitDen && slashes > 0) den = 1 shl slashes.coerceAtMost(10)
            if (!hasNum) num = 1
            if (den <= 0) den = 1
            return num to den
        }

        /** Parsea un acorde [..]; devuelve (altura, ticks) del último elemento o null. */
        private fun parseChord(start: Int, close: Int): Pair<Pair<Pitch, Int>?, Int> {
            val inner = s.substring(start + 1, close)
            // longitudes dentro de un acorde ABC: se permite una sola tras el corchete
            var next = close + 1
            // i debe quedar en next para parseLength
            i = next
            val (num, den) = parseLength()
            next = i
            val ticks = lengthTicks(num, den)
            val pitches = ArrayList<Pitch>()
            var j = 0
            val vb = voice()
            while (j < inner.length) {
                val ch = inner[j]
                if (ch == ' ') { j++; continue }
                var alter: Int? = null
                if (ch == '^' || ch == '_' || ch == '=') {
                    var cnt = 1
                    while (j + cnt < inner.length && inner[j + cnt] == ch) cnt++
                    alter = when (ch) { '^' -> cnt; '_' -> -cnt; else -> 0 }
                    j += cnt
                }
                if (j < inner.length && (inner[j] in 'A'..'G' || inner[j] in 'a'..'g')) {
                    val upper = inner[j].isUpperCase()
                    val step = when (inner[j].lowercaseChar()) { 'c' -> Step.C; 'd' -> Step.D; 'e' -> Step.E; 'f' -> Step.F; 'g' -> Step.G; 'a' -> Step.A; else -> Step.B }
                    var oct = if (upper) 4 else 5
                    j++
                    while (j < inner.length && (inner[j] == ',' || inner[j] == '\'')) {
                        if (inner[j] == ',') oct-- else oct++
                        j++
                    }
                    val keyAcc = "${step.name}$oct"
                    val base = vb.accidentals[keyAcc] ?: key.alterFor(step)
                    val finalAlter = if (alter != null) { vb.accidentals[keyAcc] = alter; alter } else base
                    pitches.add(Pitch(step, oct, finalAlter))
                } else if (ch.isDigit() || ch == '/') {
                    // longitud dentro del acorde: se ignora (se usa la del corchete)
                    while (j < inner.length && (inner[j].isDigit() || inner[j] == '/')) j++
                } else j++
            }
            if (pitches.isEmpty()) return null to next
            val p = pitches.sortedBy { it.diatonic }
            if (p.size == 1) voice().elements.add(Note(Duration.fromTicks(ticks), p[0]))
            else voice().elements.add(Chord(Duration.fromTicks(ticks), p))
            return null to next
        }
    }

    // ------------------------------------------------------------------ encode

    private fun abcKeyName(fifths: Int): String =
        arrayOf("Cb", "Gb", "Db", "Ab", "Eb", "Bb", "F", "C", "G", "D", "A", "E", "B", "F#", "C#")[(fifths.coerceIn(-7, 7) + 7)]

    override fun encode(score: Score): ByteArray = buildString {
        val firstAttrs = score.parts.firstOrNull()?.let { p ->
            (0 until p.measures.size).map { p.effectiveAttributes().getOrNull(it) }
        } ?: emptyList()
        val ts = firstAttrs.firstOrNull()?.timeSignature ?: TimeSignature.COMMON
        val key = firstAttrs.firstOrNull()?.keySignature ?: KeySignature(0)
        append("X:1\n")
        append("T:").append(score.title.replace('\n', ' ')).append('\n')
        if (score.composer.isNotBlank()) append("C:").append(score.composer.replace('\n', ' ')).append('\n')
        append("M:").append(ts.numerator).append("/").append(ts.denominator).append("\n")
        append("L:1/8\n")
        append("K:").append(abcKeyName(key.fifths)).append("\n")
        score.parts.forEachIndexed { pi, part ->
            if (score.parts.size > 1) {
                append("V:").append(pi + 1).append("\n")
            }
            val attrs = part.effectiveAttributes()
            val state = HashMap<String, Int>()
            var lineLen = 0
            part.measures.forEachIndexed { mi, measure ->
                if (mi > 0) append(" | ")
                val eff = attrs.getOrNull(mi) ?: return@forEachIndexed
                if (mi > 0) state.clear()
                for (el in measure.elements) {
                    val token = when (el) {
                        is Rest -> "z" + lengthSuffix(el.ticks)
                        is Note -> {
                            val effKey = eff.keySignature
                            pitchToken(el.pitch, effKey, state) + lengthSuffix(el.ticks)
                        }
                        is Chord -> "[" + el.pitches.joinToString("") { pitchToken(it, eff.keySignature, state) } + "]" + lengthSuffix(el.ticks)
                    }
                    // En ABC, el sufijo "-" liga la figura con la siguiente.
                    val tied = when (el) {
                        is Note -> el.tieToNext
                        is Chord -> el.tieToNext
                        else -> false
                    }
                    append(token).append(if (tied) "- " else " ")
                    lineLen += token.length + 1 + if (tied) 1 else 0
                }
                if (lineLen > 60) { append("\n"); lineLen = 0 }
            }
            append(" |]\n")
        }
    }.toByteArray(Charsets.UTF_8)

    private fun lengthSuffix(ticks: Int): String {
        val unit = TICKS_PER_QUARTER / 2 // L:1/8
        val g = gcd(ticks, unit)
        val n = ticks / g
        val d = unit / g
        return when {
            d == 1 && n == 1 -> ""
            d == 1 -> "$n"
            n == 1 && d == 2 -> "/"
            n == 1 && d == 4 -> "//"
            else -> "$n/$d"
        }
    }

    private fun gcd(a: Int, b: Int): Int {
        var x = kotlin.math.abs(a); var y = kotlin.math.abs(b)
        while (y != 0) { val t = x % y; x = y; y = t }
        return if (x == 0) 1 else x
    }

    private fun pitchToken(p: Pitch, key: KeySignature, state: MutableMap<String, Int>): String {
        val sb = StringBuilder()
        val stateKey = "${p.step.name}${p.octave}"
        val expected = state[stateKey] ?: key.alterFor(p.step)
        if (p.alter != expected) {
            when (p.alter) {
                2 -> sb.append("^^")
                1 -> sb.append("^")
                0 -> sb.append("=")
                -1 -> sb.append("_")
                -2 -> sb.append("__")
            }
            state[stateKey] = p.alter
        }
        val letter = p.step.name.lowercase()[0]
        if (p.octave <= 4) {
            sb.append(letter.uppercaseChar())
            repeat(4 - p.octave) { sb.append(',') }
        } else {
            sb.append(letter)
            repeat(p.octave - 5) { sb.append('\'') }
        }
        return sb.toString()
    }
}

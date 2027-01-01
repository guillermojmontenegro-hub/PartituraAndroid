package com.guillermomontenegro.cleftone.core.model

import kotlin.math.roundToInt

/** Resolución interna: pulsos (ticks) por negra. */
const val TICKS_PER_QUARTER = 480

enum class Step(val semitones: Int) {
    C(0), D(2), E(4), F(5), G(7), A(9), B(11)
}

/**
 * Altura de una nota escrita. [alter] es la alteración *sonora* en semitonos respecto de la
 * nota natural (-2 doble bemol … +2 doble sostenido). La armadura solo afecta a la grafía.
 */
data class Pitch(val step: Step, val octave: Int, val alter: Int = 0) {
    /** Índice diatónico: C0 = 0, D0 = 1, … B0 = 6, C1 = 7. */
    val diatonic: Int get() = octave * 7 + step.ordinal
    val midi: Int get() = 12 * (octave + 1) + step.semitones + alter
    val isBlackKey: Boolean get() {
        val pc = ((step.semitones + alter) % 12 + 12) % 12
        return pc == 1 || pc == 3 || pc == 6 || pc == 8 || pc == 10
    }

    /** Nombre legible, p. ej. "Do♯4". */
    val displayName: String
        get() {
            val base = when (step) {
                Step.C -> "Do"; Step.D -> "Re"; Step.E -> "Mi"; Step.F -> "Fa"
                Step.G -> "Sol"; Step.A -> "La"; Step.B -> "Si"
            }
            val acc = when {
                alter > 0 -> "♯".repeat(alter)
                alter < 0 -> "♭".repeat(-alter)
                else -> ""
            }
            return "$base$acc$octave"
        }

    companion object {
        fun fromDiatonic(diatonic: Int, alter: Int = 0): Pitch =
            Pitch(Step.entries[Math.floorMod(diatonic, 7)], Math.floorDiv(diatonic, 7), alter)

        /** Altura de la nota en una posición vertical del pentagrama (yUp en espacios desde la línea inferior). */
        fun fromStaffY(yUp: Float, clefBottomDiatonic: Int, key: KeySignature, alterOverride: Int? = null): Pitch {
            val raw = (yUp * 2f).roundToInt() + clefBottomDiatonic
            val diatonic = raw.coerceIn(clefBottomDiatonic - 10, clefBottomDiatonic + 13)
            val step = Step.entries[Math.floorMod(diatonic, 7)]
            return Pitch.fromDiatonic(diatonic, alterOverride ?: key.alterFor(step))
        }

        private val SHARP_SPELLING = arrayOf(
            Step.C to 0, Step.C to 1, Step.D to 0, Step.D to 1, Step.E to 0, Step.F to 0,
            Step.F to 1, Step.G to 0, Step.G to 1, Step.A to 0, Step.A to 1, Step.B to 0
        )
        private val FLAT_SPELLING = arrayOf(
            Step.C to 0, Step.D to -1, Step.D to 0, Step.E to -1, Step.E to 0, Step.F to 0,
            Step.G to -1, Step.G to 0, Step.A to -1, Step.A to 0, Step.B to -1, Step.B to 0
        )

        fun fromMidi(midi: Int, preferFlats: Boolean = false): Pitch {
            val pc = ((midi % 12) + 12) % 12
            val (step, alter) = if (preferFlats) FLAT_SPELLING[pc] else SHARP_SPELLING[pc]
            val octave = Math.floorDiv(midi, 12) - 1
            return Pitch(step, octave, alter)
        }
    }
}

enum class NoteType(val baseTicks: Int, val labelRes: Int) {
    BREVE(3840, com.guillermomontenegro.cleftone.R.string.note_type_breve),
    WHOLE(1920, com.guillermomontenegro.cleftone.R.string.note_type_whole),
    HALF(960, com.guillermomontenegro.cleftone.R.string.note_type_half),
    QUARTER(480, com.guillermomontenegro.cleftone.R.string.note_type_quarter),
    EIGHTH(240, com.guillermomontenegro.cleftone.R.string.note_type_eighth),
    SIXTEENTH(120, com.guillermomontenegro.cleftone.R.string.note_type_sixteenth),
    THIRTY_SECOND(60, com.guillermomontenegro.cleftone.R.string.note_type_thirty_second)
}

data class Duration(
    val type: NoteType,
    val dots: Int = 0,
    val actualNotes: Int = 1,
    val normalNotes: Int = 1
) {
    val ticks: Int
        get() {
            var total = type.baseTicks
            var add = type.baseTicks
            repeat(dots.coerceIn(0, 3)) {
                add /= 2
                total += add
            }
            if (actualNotes != normalNotes && actualNotes > 0) {
                total = total * normalNotes / actualNotes
            }
            return total
        }

    val isTuplet: Boolean get() = actualNotes != normalNotes

    companion object {
        fun fromTicks(ticks: Int): Duration {
            val candidates = NoteType.entries.flatMap { t -> (0..2).map { d -> Duration(t, d) } }
            return candidates.minByOrNull { kotlin.math.abs(it.ticks - ticks) } ?: Duration(NoteType.QUARTER)
        }

        /** Máxima cantidad de voces para un silencio t uplet usado como fallback. */
        private const val MAX_TUPLET_SPLIT = 16

        /** Descompone un número de ticks en duraciones estándar (de mayor a menor). */
        fun decompose(ticks: Int): List<Duration> {
            val out = ArrayList<Duration>()
            var rest = ticks
            while (rest > 0) {
                val fit = NoteType.entries.sortedByDescending { it.baseTicks }
                    .flatMap { t -> (0..2).map { d -> Duration(t, d) } }
                    .firstOrNull { it.ticks <= rest }
                if (fit != null) {
                    out.add(fit)
                    rest -= fit.ticks
                    continue
                }
                // El residuo ya no llena una fusa (p. ej. 40 ticks tras un t uplet
                // 3:2). Se usa un silencio t uplet que lo represente exacto
                // (160 = corchea 3:2; 96 = semicorchea 5:4; …).
                val split = tupletRestFor(rest) ?: break
                out.add(split)
                rest -= split.ticks
            }
            return out
        }

        /** Silencio t uplet que dura exactamente [ticks], o null si no es representable. */
        fun tupletRestFor(ticks: Int): Duration? {
            if (ticks <= 0) return null
            val bases = NoteType.entries.flatMap { t -> (0..2).map { d -> Duration(t, d) } }
                .filter { it.ticks > ticks }
                .distinctBy { it.ticks }
            for (actual in 2..MAX_TUPLET_SPLIT) {
                for (base in bases) {
                    val num = ticks.toLong() * actual
                    if (num % base.ticks != 0L) continue
                    val normal = (num / base.ticks).toInt()
                    if (normal <= 0 || normal > MAX_TUPLET_SPLIT) continue
                    return Duration(base.type, base.dots, actual, normal)
                }
            }
            return null
        }
    }
}

enum class ScoreMark(val labelRes: Int, val xml: String, val group: String) {
    STACCATO(com.guillermomontenegro.cleftone.R.string.mark_staccato, "staccato", "articulations"),
    TENUTO(com.guillermomontenegro.cleftone.R.string.mark_tenuto, "tenuto", "articulations"),
    ACCENT(com.guillermomontenegro.cleftone.R.string.mark_accent, "accent", "articulations"),
    MARCATO(com.guillermomontenegro.cleftone.R.string.mark_marcato, "strong-accent", "articulations"),
    TRILL(com.guillermomontenegro.cleftone.R.string.mark_trill, "trill-mark", "ornaments"),
    TURN(com.guillermomontenegro.cleftone.R.string.mark_turn, "turn", "ornaments"),
    FERMATA(com.guillermomontenegro.cleftone.R.string.mark_fermata, "fermata", "")
}

sealed interface ScoreElement {
    val marks: Set<ScoreMark> get() = emptySet()
    val duration: Duration
    val ticks: Int get() = duration.ticks
}

data class Note(
    override val duration: Duration,
    val pitch: Pitch,
    val tieToNext: Boolean = false,
    val slurStart: Boolean = false,
    val slurStop: Boolean = false,
    override val marks: Set<ScoreMark> = emptySet()
) : ScoreElement

data class Chord(
    override val duration: Duration,
    val pitches: List<Pitch>,
    val tieToNext: Boolean = false,
    val slurStart: Boolean = false,
    val slurStop: Boolean = false,
    override val marks: Set<ScoreMark> = emptySet()
) : ScoreElement {
    init {
        require(pitches.isNotEmpty()) { "Acorde vacío" }
    }
}
data class Rest(override val duration: Duration, val drawn: Boolean = false) : ScoreElement

/** Referencia estable a un elemento dentro de una partitura. */
data class ElementRef(val part: Int, val measure: Int, val index: Int)

enum class Clef(val bottomLineDiatonic: Int, val labelRes: Int) {
    TREBLE(4 * 7 + Step.E.ordinal, com.guillermomontenegro.cleftone.R.string.clef_treble),
    BASS(2 * 7 + Step.G.ordinal, com.guillermomontenegro.cleftone.R.string.clef_bass),
    ALTO(3 * 7 + Step.F.ordinal, com.guillermomontenegro.cleftone.R.string.clef_alto),
    TENOR(3 * 7 + Step.D.ordinal, com.guillermomontenegro.cleftone.R.string.clef_tenor);

    companion object {
        fun fromMusicXml(sign: String, line: Int): Clef = when (sign.uppercase()) {
            "G" -> TREBLE
            "F" -> BASS
            "C" -> if (line == 4) TENOR else ALTO
            else -> TREBLE
        }
    }
}

data class KeySignature(val fifths: Int = 0) {
    private val alterByStep: IntArray = IntArray(7) { step ->
        val sharps = intArrayOf(Step.F.ordinal, Step.C.ordinal, Step.G.ordinal, Step.D.ordinal, Step.A.ordinal, Step.E.ordinal, Step.B.ordinal)
        val flats = intArrayOf(Step.B.ordinal, Step.E.ordinal, Step.A.ordinal, Step.D.ordinal, Step.G.ordinal, Step.C.ordinal, Step.F.ordinal)
        when {
            fifths > 0 -> if (sharps.take(fifths.coerceAtMost(7)).contains(step)) 1 else 0
            fifths < 0 -> if (flats.take((-fifths).coerceAtMost(7)).contains(step)) -1 else 0
            else -> 0
        }
    }

    /** Alteración esperada por la armadura para un grado natural. */
    fun alterFor(step: Step): Int = alterByStep[step.ordinal]

    /** Número de alteraciones de la armadura. */
    val count: Int get() = kotlin.math.abs(fifths)

    /** Orden de colocación de los glifos (pasos respecto de la línea inferior, patrón de clave de Sol). */
    val stepsFromBottomLine: IntArray
        get() {
            val sharps = intArrayOf(8, 5, 9, 6, 3, 7, 4)
            val flats = intArrayOf(4, 7, 3, 6, 2, 5, 1)
            return when {
                fifths > 0 -> sharps.take(fifths.coerceAtMost(7)).toIntArray()
                fifths < 0 -> flats.take((-fifths).coerceAtMost(7)).toIntArray()
                else -> IntArray(0)
            }
        }

    companion object {
        private val NAMES = arrayOf(
            "ces", "ges", "des", "as", "es", "bes", "f",
            "c", "g", "d", "a", "e", "b", "fis", "cis"
        )

        /** Nombre LilyPond / ABC de la tonalidad. */
        fun name(fifths: Int): String = NAMES[(fifths.coerceIn(-7, 7) + 7)]
    }
}

data class TimeSignature(val numerator: Int = 4, val denominator: Int = 4) {
    val ticksPerMeasure: Int get() = numerator * TICKS_PER_QUARTER * 4 / denominator
    val label: String get() = "$numerator/$denominator"

    companion object {
        val COMMON = TimeSignature(4, 4)
    }
}

data class MeasureAttributes(
    val timeSignature: TimeSignature? = null,
    val keySignature: KeySignature? = null,
    val clef: Clef? = null
)

data class Measure(
    val elements: List<ScoreElement> = emptyList(),
    val attributes: MeasureAttributes? = null
)

data class Part(
    val id: String = "P1",
    val name: String = "Voz",
    val measures: List<Measure> = emptyList(),
    val clef: Clef = Clef.TREBLE,
    val hairpins: List<Hairpin> = emptyList()
)

data class ScorePosition(val measure: Int, val tick: Int) : Comparable<ScorePosition> {
    override fun compareTo(other: ScorePosition): Int =
        compareValuesBy(this, other, ScorePosition::measure, ScorePosition::tick)
}

data class Hairpin(val start: ScorePosition, val end: ScorePosition, val crescendo: Boolean)

data class Score(
    val title: String = "Sin título",
    val composer: String = "",
    val parts: List<Part> = emptyList()
) {
    companion object {
        fun createDefault(title: String = "Nueva partitura", measures: Int = 4): Score =
            Score(
                title = title,
                parts = listOf(
                    Part(
                        id = "P1",
                        name = "Voz",
                        measures = List(measures) { Measure() },
                        clef = Clef.TREBLE
                    )
                )
            )
    }
}

/** Atributos efectivos de un compás (resueltos a partir de los cambios anteriores). */
data class EffectiveAttributes(
    val timeSignature: TimeSignature,
    val keySignature: KeySignature,
    val clef: Clef
)

fun Part.effectiveAttributes(): List<EffectiveAttributes> {
    var time = TimeSignature.COMMON
    var key = KeySignature(0)
    var clefValue = clef
    return measures.map { m ->
        m.attributes?.let { a ->
            a.timeSignature?.let { time = it }
            a.keySignature?.let { key = it }
            a.clef?.let { clefValue = it }
        }
        EffectiveAttributes(time, key, clefValue)
    }
}

fun Part.measureTicks(index: Int): Int =
    effectiveAttributes().getOrNull(index)?.timeSignature?.ticksPerMeasure
        ?: TimeSignature.COMMON.ticksPerMeasure

fun Score.isUsable(): Boolean = parts.isNotEmpty() && parts.all { it.measures.isNotEmpty() }

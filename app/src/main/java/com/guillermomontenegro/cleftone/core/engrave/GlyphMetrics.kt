package com.guillermomontenegro.cleftone.core.engrave

import com.guillermomontenegro.cleftone.core.model.ScoreMark

/**
 * Métricas de los glifos SMuFL usados, tomadas de Bravura (Steinberg, SIL OFL 1.1).
 * Coordenadas en espacios de pentagrama; Y crece hacia arriba, con origen en la línea base
 * izquierda del glifo. [swx], [swy] = esquina inferior izquierda del contorno; [nex], [ney] = superior derecha.
 */
data class GlyphInfo(
    val codepoint: Char,
    val swx: Float,
    val swy: Float,
    val nex: Float,
    val ney: Float,
    val anchorX: Float = 0f,
    val anchorY: Float = 0f,
) {
    val width: Float get() = nex - swx
    val height: Float get() = ney - swy
}

object GlyphMetrics {
    private val marks = mapOf(
        ScoreMark.STACCATO to GlyphInfo('\uE4A2', 0f, 0f, 0.336f, 0.336f),
        ScoreMark.TENUTO to GlyphInfo('\uE4A4', -0.004f, 0f, 1.352f, 0.192f),
        ScoreMark.ACCENT to GlyphInfo('\uE4A0', 0f, 0.004f, 1.356f, 0.98f),
        ScoreMark.MARCATO to GlyphInfo('\uE4AC', -0.004f, -0.004f, 0.94f, 1.012f),
        ScoreMark.TRILL to GlyphInfo('\uE566', 0f, -0.04f, 2.084f, 1.56f),
        ScoreMark.TURN to GlyphInfo('\uE567', 0f, 0f, 1.84f, 0.872f),
        ScoreMark.FERMATA to GlyphInfo('\uE4C0', 0.012f, -0.012f, 2.42f, 1.316f)
    )

    fun mark(mark: ScoreMark): GlyphInfo = marks.getValue(mark)

    val G_CLEF = GlyphInfo('\uE050', 0.0f, -2.632f, 2.684f, 4.392f, 0.0f, 0.0f) // gClef 
    val F_CLEF = GlyphInfo('\uE062', -0.02f, -2.54f, 2.736f, 1.048f, 0.0f, 0.0f) // fClef 
    val C_CLEF = GlyphInfo('\uE05C', 0.0f, -2.024f, 2.796f, 2.024f, 0.0f, 0.0f) // cClef 
    val TIME_0 = GlyphInfo('\uE080', 0.08f, -1.0f, 1.8f, 1.004f, 0.0f, 0.0f) // timeSig0 
    val TIME_1 = GlyphInfo('\uE081', 0.08f, -1.0f, 1.256f, 1.004f, 0.0f, 0.0f) // timeSig1 
    val TIME_2 = GlyphInfo('\uE082', 0.08f, -1.028f, 1.704f, 1.016f, 0.0f, 0.0f) // timeSig2 
    val TIME_3 = GlyphInfo('\uE083', 0.08f, -1.004f, 1.604f, 0.996f, 0.0f, 0.0f) // timeSig3 
    val TIME_4 = GlyphInfo('\uE084', 0.08f, -1.0f, 1.8f, 1.004f, 0.0f, 0.0f) // timeSig4 
    val TIME_5 = GlyphInfo('\uE085', 0.08f, -1.004f, 1.532f, 0.984f, 0.0f, 0.0f) // timeSig5 
    val TIME_6 = GlyphInfo('\uE086', 0.08f, -0.996f, 1.656f, 1.004f, 0.0f, 0.0f) // timeSig6 
    val TIME_7 = GlyphInfo('\uE087', 0.08f, -1.0f, 1.684f, 0.996f, 0.0f, 0.0f) // timeSig7 
    val TIME_8 = GlyphInfo('\uE088', 0.08f, -1.036f, 1.664f, 1.036f, 0.0f, 0.0f) // timeSig8 
    val TIME_9 = GlyphInfo('\uE089', 0.08f, -0.996f, 1.656f, 1.004f, 0.0f, 0.0f) // timeSig9 
    val TIME_COMMON = GlyphInfo('\uE08A', 0.02f, -0.996f, 1.696f, 1.004f, 0.0f, 0.0f) // timeSigCommon 
    val NOTEHEAD_WHOLE = GlyphInfo('\uE0A2', 0.0f, -0.5f, 1.688f, 0.5f, 0.0f, 0.0f) // noteheadWhole 
    val NOTEHEAD_HALF = GlyphInfo('\uE0A3', 0.0f, -0.5f, 1.18f, 0.5f, 1.18f, 0.168f) // noteheadHalf stemUpSE
    val NOTEHEAD_BLACK = GlyphInfo('\uE0A4', 0.0f, -0.5f, 1.18f, 0.5f, 1.18f, 0.168f) // noteheadBlack stemUpSE
    val FLAG_8_UP = GlyphInfo('\uE240', 0.0f, -3.24f, 1.056f, 0.036f, 0.0f, -0.04f) // flag8thUp stemUpNW
    val FLAG_8_DOWN = GlyphInfo('\uE241', 0.0f, -0.056f, 1.224f, 3.232f, 0.0f, 0.132f) // flag8thDown stemDownSW
    val FLAG_16_UP = GlyphInfo('\uE242', 0.0f, -3.252f, 1.116f, 0.008f, 0.0f, -0.088f) // flag16thUp stemUpNW
    val FLAG_16_DOWN = GlyphInfo('\uE243', 0.0f, -0.036f, 1.164f, 3.248026f, 0.0f, 0.128f) // flag16thDown stemDownSW
    val FLAG_32_UP = GlyphInfo('\uE244', 0.0f, -3.248f, 1.044f, 0.596f, 0.0f, 0.376f) // flag32ndUp stemUpNW
    val FLAG_32_DOWN = GlyphInfo('\uE245', 0.0f, -0.688f, 1.092f, 3.248f, 0.0f, -0.448f) // flag32ndDown stemDownSW
    val ACC_FLAT = GlyphInfo('\uE260', 0.0f, -0.7f, 0.904f, 1.756f, 0.0f, 0.0f) // accidentalFlat 
    val ACC_NATURAL = GlyphInfo('\uE261', 0.0f, -1.34f, 0.672f, 1.364f, 0.0f, 0.0f) // accidentalNatural 
    val ACC_SHARP = GlyphInfo('\uE262', 0.0f, -1.392f, 0.996f, 1.4f, 0.0f, 0.0f) // accidentalSharp 
    val ACC_DOUBLE_SHARP = GlyphInfo('\uE263', 0.0f, -0.5f, 0.988f, 0.508f, 0.0f, 0.0f) // accidentalDoubleSharp 
    val ACC_DOUBLE_FLAT = GlyphInfo('\uE264', 0.0f, -0.7f, 1.644f, 1.748f, 0.0f, 0.0f) // accidentalDoubleFlat 
    val REST_WHOLE = GlyphInfo('\uE4E3', 0.0f, -0.54f, 1.128f, 0.036f, 0.0f, 0.0f) // restWhole 
    val REST_HALF = GlyphInfo('\uE4E4', 0.0f, -0.008f, 1.128f, 0.568f, 0.0f, 0.0f) // restHalf 
    val REST_QUARTER = GlyphInfo('\uE4E5', 0.004f, -1.5f, 1.08f, 1.492f, 0.0f, 0.0f) // restQuarter 
    val REST_8 = GlyphInfo('\uE4E6', 0.0f, -1.004f, 0.988f, 0.696f, 0.0f, 0.0f) // rest8th 
    val REST_16 = GlyphInfo('\uE4E7', 0.0f, -2.0f, 1.28f, 0.716f, 0.0f, 0.0f) // rest16th 
    val REST_32 = GlyphInfo('\uE4E8', 0.0f, -2.0f, 1.452f, 1.704f, 0.0f, 0.0f) // rest32nd 
    val AUGMENTATION_DOT = GlyphInfo('\uE1E7', 0.0f, -0.2f, 0.4f, 0.2f, 0.0f, 0.0f) // augmentationDot 
}

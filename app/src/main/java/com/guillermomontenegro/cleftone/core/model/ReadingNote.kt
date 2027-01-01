package com.guillermomontenegro.cleftone.core.model

/** X es una fracción del compás; Y son espacios desde la primera línea del pentagrama. */
data class ReadingPoint(val x: Float, val y: Float)

data class ReadingNote(
    val part: Int,
    val measure: Int,
    val points: List<ReadingPoint>,
    val text: String = ""
) {
    init {
        require(part >= 0 && measure >= 0 && points.isNotEmpty())
        require(points.all { it.x.isFinite() && it.y.isFinite() })
    }
}

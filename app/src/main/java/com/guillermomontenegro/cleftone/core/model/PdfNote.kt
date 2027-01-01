package com.guillermomontenegro.cleftone.core.model

/**
 * Anotación superpuesta sobre una página de PDF. A diferencia de [ReadingNote]
 * (atada a compás y pentagrama de una partitura), sus puntos son fracciones del
 * tamaño de la página (0..1), de modo que sobreviven a cualquier escala de
 * renderizado. El archivo PDF nunca se modifica: estas notas viven aparte.
 */
data class PdfNote(
    val page: Int,
    val points: List<ReadingPoint>,
    val text: String = ""
) {
    init {
        require(page >= 0 && points.isNotEmpty())
        require(points.all { it.x.isFinite() && it.y.isFinite() })
    }
}

package com.guillermomontenegro.cleftone.core.io

import com.guillermomontenegro.cleftone.core.model.Score

/** Partituras de ejemplo incorporadas (en notación ABC, se leen con [AbcCodec]). */
object Samples {

    data class Sample(val id: String, val title: String, val subtitle: String, val abc: String)

    val all: List<Sample> = listOf(
        Sample(
            id = "escala",
            title = "Escala de Do mayor",
            subtitle = "Ejercicio · 6 compases",
            abc = """
                X:1
                T:Escala de Do mayor
                M:4/4
                L:1/4
                K:C
                C D E F | G A B c | c2 B2 | A2 G2 | F2 E2 | D2 C2 |]
            """.trimIndent()
        ),
        Sample(
            id = "oda",
            title = "Oda a la Alegría",
            subtitle = "L. van Beethoven · 8 compases",
            abc = """
                X:1
                T:Oda a la Alegría
                C:Ludwig van Beethoven
                M:4/4
                L:1/4
                K:C
                E E F G | G F E D | C C D E | E3/2 D/2 D2 | E E F G | G F E D | C C D E | D3/2 C/2 C2 |]
            """.trimIndent()
        ),
        Sample(
            id = "noche",
            title = "Noche de Paz (inicio)",
            subtitle = "Tradicional · 3/4",
            abc = """
                X:1
                T:Noche de Paz
                C:Joseph Mohr / Franz Gruber
                M:3/4
                L:1/4
                K:C
                G3/2 A/2 G | E3 | G3/2 A/2 G | E3 | C3/2 D/2 E | C3/2 D/2 E | E3/2 F/2 G | G3 |]
            """.trimIndent()
        ),
        Sample(
            id = "arpegios",
            title = "Arpegios en Sol",
            subtitle = "Ejercicio · armadura de Sol mayor",
            abc = """
                X:1
                T:Arpegios en Sol
                M:4/4
                L:1/8
                K:G
                G B d g | d B G2 | c e g c' | g e c2 | D F A d | A F D2 | G B d g | g8 |]
            """.trimIndent()
        )
    )

    fun byId(id: String): Sample? = all.firstOrNull { it.id == id }

    fun score(id: String): Score? = byId(id)?.let { runCatching { AbcCodec.decode(it.abc.toByteArray(Charsets.UTF_8), "${it.id}.abc") }.getOrNull() }
}

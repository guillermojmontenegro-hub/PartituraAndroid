package com.guillermomontenegro.cleftone.core.i18n

import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.io.ScoreFormat
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Step

/**
 * Textos dirigidos al usuario que produce código no composable (estado del editor,
 * intérprete de tinta, códecs de archivo). [Spanish] es la implementación por defecto:
 * el código puro y las pruebas unitarias siguen funcionando sin recursos Android.
 * La UI pasa la variante localizada construida desde resources
 * (ver `ResourceUserStrings` en `ui/i18n`).
 *
 * Los nombres de figuras, tonalidades, claves y formatos se reciben como IDs de
 * recurso (@StringRes) para que el provider no dependa de los enums del modelo:
 * los tests y el código puro usan [Spanish], que resuelve los mismos IDs desde
 * el propio provider.
 *
 * Los mensajes interpolan nombres de figuras/alturas mediante [noteType], [pitchName]
 * y [noteTypeLower], de modo que cada idioma conserva su propio orden natural.
 */
interface UserStrings {

    // ---------------------------------------------------------------- nombres

    /** Nombre de la figura, p. ej. "Negra" / "Quarter". */
    fun noteType(type: NoteType): String

    /** Nombre de la figura en minúsculas para mensajes de silencios, p. ej. "redonda". */
    fun noteTypeLower(type: NoteType): String

    /** Nombre legible de una altura, p. ej. "Sol♯4" / "G♯4". */
    fun pitchName(pitch: Pitch): String

    /** Nombre del formato de archivo, p. ej. "MusicXML comprimido". */
    fun formatName(format: ScoreFormat): String

    /** Nombre de la tonalidad según sus alteraciones, p. ej. 1 -> "Sol" / "G". */
    fun keyName(fifths: Int): String

    // -------------------------------------------------- intérprete de tinta

    fun inkDrawOnStaff(): String
    fun inkNotRecognized(): String
    fun inkRestTooLong(type: NoteType): String
    fun inkRestNoSpace(): String
    fun inkRestPlaced(type: NoteType): String
    fun inkNoteTooLong(type: NoteType): String
    fun inkNoteNoSpace(): String
    fun inkNotePlaced(type: NoteType, pitch: Pitch): String
    fun inkAccidental(alter: Int): String

    // --------------------------------------------------------------- editor

    fun edTapLaterFinal(): String
    fun edDynamicExists(): String
    fun edTieDurationHeight(): String
    fun edPhraseTieExists(): String
    fun edTypeTooLong(type: NoteType, beats: Int): String
    fun edDotTooLong(): String
    fun edWholeNoDot(): String
    fun edConvertedToNote(pitch: Pitch): String
    fun edConvertedToRest(): String
    fun edDurationTooLong(type: NoteType): String
    fun edNoteInserted(type: NoteType, pitch: Pitch): String
    fun edRestInserted(type: NoteType): String
    fun edNoteMoved(type: NoteType, pitch: Pitch): String
    fun edChordMoved(): String
    fun edMinOneMeasure(): String
    fun edTupletTooLong(actual: Int, normal: Int): String
    fun edTupletApplied(actual: Int, normal: Int): String
    fun edTupletRemoved(): String
    fun edRestsNoChords(): String
    fun edChordMaxVoices(): String
    fun edChordVoiceAdded(pitch: Pitch): String
    fun edChordVoiceRemoved(): String
    fun edTiesNeedNotes(): String
    fun edTieIncomingRemoved(): String
    fun edNoNextNote(): String
    fun edTieAdded(): String
    fun edTieOutgoingRemoved(): String

    // ---------------------------------------------------------- descripción

    fun edDescribeNote(type: NoteType, pitch: Pitch, dots: Int): String
    fun edDescribeChord(count: Int, pitches: String, dots: Int): String
    fun edDescribeRest(type: NoteType, dots: Int): String

    /** Texto de puntillos con espacio inicial: "" si no hay, " con puntillo", " con N puntillos". */
    fun edDotsText(dots: Int): String

    // -------------------------------------------------------------- códecs

    fun codecExportOnly(format: ScoreFormat): String
    fun codecUnknownFormat(): String
    fun codecNoReader(format: ScoreFormat): String
    fun codecInvalid(format: ScoreFormat, detail: String): String
    fun codecZipTooMany(): String
    fun codecZipTooLarge(): String

    fun museScoreImportOnly(): String
    fun museScoreNoDocument(): String
    fun museScoreNoScore(): String
    fun museScoreNoMeasures(): String
    fun museScoreBadMeasure(): String
    fun museScoreNoMscx(): String
    fun museScoreNoDoctype(): String
    fun museScoreIrregularGroup(): String
    fun museScoreVoiceOffset(): String
    fun museScoreVoiceOffsetInvalid(): String
    fun museScoreBadFigure(name: String): String
    fun museScoreChordNoNotes(): String
    fun museScoreBadPitch(): String

    fun meiBadFormat(detail: String): String
    fun meiNotMei(): String
    fun meiNoScore(): String

    fun abcNoKey(): String
    fun abcNoNotes(): String

    fun midiNotMidi(): String
    fun midiSmpte(): String
    fun midiBadDivision(): String
    fun midiNoNotes(): String

    fun xmlNotPartwise(): String
    fun xmlNoParts(): String
    fun mxlNoMusicXml(): String
    fun xmlBadFormat(detail: String): String

    fun lilypondNotSupported(): String

    // ----------------------------------------------- documentos importados

    fun idocPrepareFailed(): String
    fun idocReadFailed(): String
    fun idocSaveFailed(): String
    fun idocDeleteFailed(): String

    companion object {
        /** Implementación en español: valor por defecto para código puro y pruebas. */
        val Spanish: UserStrings = SpanishUserStrings
    }
}

/**
 * Textos exactos en español (rioplatense con voseo, como el original).
 * Los nombres provienen de este mismo provider (no de los enums) para que
 * el provider sea agnóstico del modelo y testeable sin resources.
 */
private object SpanishUserStrings : UserStrings {

    private val noteTypeNames = mapOf(
        NoteType.BREVE to "Breve", NoteType.WHOLE to "Redonda", NoteType.HALF to "Blanca",
        NoteType.QUARTER to "Negra", NoteType.EIGHTH to "Corchea",
        NoteType.SIXTEENTH to "Semicorchea", NoteType.THIRTY_SECOND to "Fusa"
    )
    private val pitchStepNames = mapOf(
        Step.C to "Do", Step.D to "Re", Step.E to "Mi", Step.F to "Fa",
        Step.G to "Sol", Step.A to "La", Step.B to "Si"
    )

    override fun noteType(type: NoteType): String = noteTypeNames[type] ?: type.name
    override fun noteTypeLower(type: NoteType): String = noteType(type).lowercase()
    override fun pitchName(pitch: Pitch): String = pitch.displayName

    override fun formatName(format: ScoreFormat): String = when (format) {
        ScoreFormat.MUSICXML -> "MusicXML"
        ScoreFormat.MXL -> "MusicXML comprimido"
        ScoreFormat.MIDI -> "MIDI"
        ScoreFormat.ABC -> "ABC"
        ScoreFormat.MEI -> "MEI"
        ScoreFormat.MUSESCORE -> "MuseScore"
        ScoreFormat.LILYPOND -> "LilyPond"
        ScoreFormat.PDF -> "PDF"
        ScoreFormat.PNG -> "Imagen PNG"
    }

    override fun keyName(fifths: Int): String = when (fifths) {
        0 -> "Do"; 1 -> "Sol"; 2 -> "Re"; 3 -> "La"; 4 -> "Mi"; 5 -> "Si"
        6 -> "Fa♯"; 7 -> "Do♯"
        -1 -> "Fa"; -2 -> "Si♭"; -3 -> "Mi♭"; -4 -> "La♭"; -5 -> "Re♭"
        -6 -> "Sol♭"; -7 -> "Do♭"
        else -> fifths.toString()
    }

    // -------------------------------------------------- intérprete de tinta

    override fun inkDrawOnStaff(): String = "Dibuja una figura sobre el pentagrama"

    override fun inkNotRecognized(): String =
        "No reconocido. Prueba a dibujar más grande o más despacio."

    override fun inkRestTooLong(type: NoteType): String =
        "Un silencio de ${noteTypeLower(type)} no cabe en este compás"

    override fun inkRestNoSpace(): String =
        "El silencio no cabe ahí: dibújalo en un hueco libre"

    override fun inkRestPlaced(type: NoteType): String = "Silencio de ${noteTypeLower(type)}"

    override fun inkNoteTooLong(type: NoteType): String =
        "Una figura de ${noteTypeLower(type)} no cabe en este compás"

    override fun inkNoteNoSpace(): String =
        "La nota ya no cabe ahí: dibújala en un hueco libre"

    override fun inkNotePlaced(type: NoteType, pitch: Pitch): String =
        "${noteType(type)} ${pitchName(pitch)}"

    override fun inkAccidental(alter: Int): String = when (alter) {
        1 -> "♯ Sostenido: dibuja ahora la nota a la derecha"
        2 -> "𝄪 Doble sostenido: dibuja ahora la nota"
        0 -> "♮ Becuadro: dibuja ahora la nota a la derecha"
        -1 -> "♭ Bemol: dibuja ahora la nota a la derecha"
        -2 -> "𝄫 Doble bemol: dibuja ahora la nota"
        else -> "Alteración reconocida"
    }

    // --------------------------------------------------------------- editor

    override fun edTapLaterFinal(): String = "Tocá un final posterior en el mismo pentagrama"
    override fun edDynamicExists(): String = "Ya hay una dinámica en ese tramo"
    override fun edTieDurationHeight(): String =
        "La ligadura de duración requiere figuras adyacentes de la misma altura"
    override fun edPhraseTieExists(): String = "Ya hay una ligadura de frase en ese tramo"

    override fun edTypeTooLong(type: NoteType, beats: Int): String =
        "${noteType(type)} no cabe en este compás ($beats pulsos de 4/4)"

    override fun edDotTooLong(): String = "Con puntillo no cabe en este compás"
    override fun edWholeNoDot(): String = "La redonda no admite puntillo"
    override fun edConvertedToNote(pitch: Pitch): String = "Convertido en nota: ${pitchName(pitch)}"
    override fun edConvertedToRest(): String = "Convertido en silencio"
    override fun edDurationTooLong(type: NoteType): String =
        "${noteType(type)} no cabe en este compás"

    override fun edNoteInserted(type: NoteType, pitch: Pitch): String =
        "${noteType(type)} ${pitchName(pitch)} insertada"

    override fun edRestInserted(type: NoteType): String =
        "Silencio de ${noteTypeLower(type)} insertado"

    override fun edNoteMoved(type: NoteType, pitch: Pitch): String =
        "${noteType(type)} ${pitchName(pitch)} movida"

    override fun edChordMoved(): String = "Acorde movido"
    override fun edMinOneMeasure(): String = "La partitura debe tener al menos un compás"
    override fun edTupletTooLong(actual: Int, normal: Int): String =
        "El t uplet $actual:$normal no cabe en este compás"
    override fun edTupletApplied(actual: Int, normal: Int): String =
        "T uplet $actual:$normal aplicado"
    override fun edTupletRemoved(): String = "T uplet retirado"
    override fun edRestsNoChords(): String = "Los silencios no admiten acordes"
    override fun edChordMaxVoices(): String = "Máximo de 5 voces por acorde"
    override fun edChordVoiceAdded(pitch: Pitch): String =
        "Voz ${pitchName(pitch)} agregada al acorde"
    override fun edChordVoiceRemoved(): String = "Voz retirada del acorde"
    override fun edTiesNeedNotes(): String = "Las ligaduras aplican a notas y acordes"
    override fun edTieIncomingRemoved(): String = "Ligadura entrante eliminada"
    override fun edNoNextNote(): String = "No hay una nota siguiente adyacente para ligar"
    override fun edTieAdded(): String = "Ligadura agregada hacia la siguiente nota"
    override fun edTieOutgoingRemoved(): String = "Ligadura saliente eliminada"

    // ---------------------------------------------------------- descripción

    override fun edDescribeNote(type: NoteType, pitch: Pitch, dots: Int): String =
        "${noteType(type)} ${pitchName(pitch)}${edDotsText(dots)}"

    override fun edDescribeChord(count: Int, pitches: String, dots: Int): String =
        "Acorde ($count notas) $pitches${edDotsText(dots)}"

    override fun edDescribeRest(type: NoteType, dots: Int): String =
        "Silencio de ${noteTypeLower(type)}${edDotsText(dots)}"

    override fun edDotsText(dots: Int): String {
        if (dots <= 0) return ""
        return if (dots == 1) " con puntillo" else " con $dots puntillos"
    }

    // -------------------------------------------------------------- códecs

    override fun codecExportOnly(format: ScoreFormat): String =
        "El formato ${formatName(format)} se exporta desde la capa de renderizado"

    override fun codecUnknownFormat(): String = "No se reconoce el formato del archivo"

    override fun codecNoReader(format: ScoreFormat): String =
        "Formato sin lector: ${formatName(format)}"

    override fun codecInvalid(format: ScoreFormat, detail: String): String =
        "Archivo ${formatName(format)} inválido: $detail"

    override fun codecZipTooMany(): String = "El ZIP contiene demasiadas entradas"
    override fun codecZipTooLarge(): String = "El contenido descomprimido es demasiado grande"

    override fun museScoreImportOnly(): String = "MuseScore solo está disponible para importar"
    override fun museScoreNoDocument(): String =
        "El archivo no contiene un documento MuseScore válido"
    override fun museScoreNoScore(): String = "El archivo no contiene una partitura"
    override fun museScoreNoMeasures(): String = "La partitura MuseScore no contiene compases"
    override fun museScoreBadMeasure(): String = "Compás MuseScore inválido"
    override fun museScoreNoMscx(): String = "El archivo .mscz no contiene una partitura .mscx"
    override fun museScoreNoDoctype(): String = "No se permiten declaraciones DOCTYPE"
    override fun museScoreIrregularGroup(): String = "Grupo irregular MuseScore no compatible"
    override fun museScoreVoiceOffset(): String = "Desplazamiento de voz MuseScore no compatible"
    override fun museScoreVoiceOffsetInvalid(): String = "Desplazamiento de voz inválido"
    override fun museScoreBadFigure(name: String): String =
        "Figura MuseScore no compatible: $name"
    override fun museScoreChordNoNotes(): String = "Acorde MuseScore sin notas"
    override fun museScoreBadPitch(): String = "Altura MuseScore inválida"

    override fun meiBadFormat(detail: String): String = "MEI mal formado: $detail"
    override fun meiNotMei(): String = "No es un archivo MEI"
    override fun meiNoScore(): String = "MEI sin <score>"

    override fun abcNoKey(): String = "ABC sin campo K:"
    override fun abcNoNotes(): String = "ABC sin notas"

    override fun midiNotMidi(): String = "No es un archivo MIDI"
    override fun midiSmpte(): String = "MIDI con división SMPTE no soportado"
    override fun midiBadDivision(): String = "División MIDI inválida"
    override fun midiNoNotes(): String = "El MIDI no contiene notas"

    override fun xmlNotPartwise(): String = "Solo se admite MusicXML score-partwise"
    override fun xmlNoParts(): String = "El archivo no contiene partes"
    override fun mxlNoMusicXml(): String = "El archivo .mxl no contiene MusicXML"
    override fun xmlBadFormat(detail: String): String = "XML mal formado: $detail"

    override fun lilypondNotSupported(): String =
        "La importación de LilyPond no está soportada; convierta el archivo a MusicXML"

    // ----------------------------------------------- documentos importados

    override fun idocPrepareFailed(): String = "No se pudo preparar la copia local"
    override fun idocReadFailed(): String = "No se pudo leer el archivo"
    override fun idocSaveFailed(): String = "No se pudo guardar la copia local"
    override fun idocDeleteFailed(): String = "No se pudo borrar el archivo"
}
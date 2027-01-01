package com.guillermomontenegro.cleftone.ui.i18n

import android.content.res.Resources
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.guillermomontenegro.cleftone.R
import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.io.ScoreFormat
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Step

/** Recursos compartidos para nombres de notas y tonalidades. */
internal fun stepRes(step: Step): Int = when (step) {
    Step.C -> R.string.step_c
    Step.D -> R.string.step_d
    Step.E -> R.string.step_e
    Step.F -> R.string.step_f
    Step.G -> R.string.step_g
    Step.A -> R.string.step_a
    Step.B -> R.string.step_b
}

/** Tonalidad mayor según sus alteraciones:(grados, alteración del grado base). */
internal val KEY_STEPS: Map<Int, Pair<Step, Int>> = mapOf(
    0 to (Step.C to 0), 1 to (Step.G to 0), 2 to (Step.D to 0), 3 to (Step.A to 0),
    4 to (Step.E to 0), 5 to (Step.B to 0), 6 to (Step.F to 1), 7 to (Step.C to 1),
    -1 to (Step.F to 0), -2 to (Step.B to -1), -3 to (Step.E to -1), -4 to (Step.A to -1),
    -5 to (Step.D to -1), -6 to (Step.G to -1), -7 to (Step.C to -1)
)

internal fun accidentalSuffix(alter: Int): String = when {
    alter > 0 -> "♯".repeat(alter)
    alter < 0 -> "♭".repeat(-alter)
    else -> ""
}

/** Nombre localizado de una altura, p. ej. "Sol♯4" / "G♯4". */
@Composable
fun pitchLabel(pitch: Pitch): String =
    stringResource(stepRes(pitch.step)) + accidentalSuffix(pitch.alter) + pitch.octave

/** Nombre localizado de una tonalidad mayor según sus alteraciones. */
@Composable
fun keyLabel(fifths: Int): String {
    val (step, alter) = KEY_STEPS[fifths] ?: return fifths.toString()
    return stringResource(stepRes(step)) + accidentalSuffix(alter)
}

/**
 * [UserStrings] localizado con los recursos Android. La UI lo pasa al código no
 * composable (EditorState, InkInterpreter, códecs, documentos importados) para
 * que sus mensajes sigan el idioma del sistema.
 */
class ResourceUserStrings(private val res: Resources) : UserStrings {

    /** Texto arbitrario de recursos para contextos no composable (lambda, hilo). */
    fun text(id: Int, vararg args: Any): String = res.getString(id, *args)

    private fun noteTypeRes(type: NoteType): Int = when (type) {
        NoteType.BREVE -> R.string.note_type_breve
        NoteType.WHOLE -> R.string.note_type_whole
        NoteType.HALF -> R.string.note_type_half
        NoteType.QUARTER -> R.string.note_type_quarter
        NoteType.EIGHTH -> R.string.note_type_eighth
        NoteType.SIXTEENTH -> R.string.note_type_sixteenth
        NoteType.THIRTY_SECOND -> R.string.note_type_thirty_second
    }

    private fun formatRes(format: ScoreFormat): Int = when (format) {
        ScoreFormat.MUSICXML -> R.string.format_musicxml
        ScoreFormat.MXL -> R.string.format_mxl
        ScoreFormat.MIDI -> R.string.format_midi
        ScoreFormat.ABC -> R.string.format_abc
        ScoreFormat.MEI -> R.string.format_mei
        ScoreFormat.MUSESCORE -> R.string.format_musescore
        ScoreFormat.LILYPOND -> R.string.format_lilypond
        ScoreFormat.PDF -> R.string.format_pdf
        ScoreFormat.PNG -> R.string.format_png
    }

    override fun noteType(type: NoteType): String = res.getString(noteTypeRes(type))
    override fun noteTypeLower(type: NoteType): String = noteType(type).lowercase()

    override fun pitchName(pitch: Pitch): String =
        res.getString(stepRes(pitch.step)) + accidentalSuffix(pitch.alter) + pitch.octave

    override fun formatName(format: ScoreFormat): String = res.getString(formatRes(format))

    override fun keyName(fifths: Int): String {
        val (step, alter) = KEY_STEPS[fifths] ?: return fifths.toString()
        return res.getString(stepRes(step)) + accidentalSuffix(alter)
    }

    // -------------------------------------------------- intérprete de tinta

    override fun inkDrawOnStaff(): String = res.getString(R.string.ink_draw_on_staff)

    override fun inkNotRecognized(): String = res.getString(R.string.ink_not_recognized)

    override fun inkRestTooLong(type: NoteType): String =
        res.getString(R.string.ink_rest_too_long, noteTypeLower(type))

    override fun inkRestNoSpace(): String = res.getString(R.string.ink_rest_no_space)

    override fun inkRestPlaced(type: NoteType): String =
        res.getString(R.string.ink_rest_placed, noteTypeLower(type))

    override fun inkNoteTooLong(type: NoteType): String =
        res.getString(R.string.ink_note_too_long, noteTypeLower(type))

    override fun inkNoteNoSpace(): String = res.getString(R.string.ink_note_no_space)

    override fun inkNotePlaced(type: NoteType, pitch: Pitch): String =
        res.getString(R.string.ink_note_placed, noteType(type), pitchName(pitch))

    override fun inkAccidental(alter: Int): String = when (alter) {
        1 -> res.getString(R.string.ink_acc_sharp)
        2 -> res.getString(R.string.ink_acc_double_sharp)
        0 -> res.getString(R.string.ink_acc_natural)
        -1 -> res.getString(R.string.ink_acc_flat)
        -2 -> res.getString(R.string.ink_acc_double_flat)
        else -> res.getString(R.string.ink_acc_other)
    }

    // --------------------------------------------------------------- editor

    override fun edTapLaterFinal(): String = res.getString(R.string.ed_tap_later_final)
    override fun edDynamicExists(): String = res.getString(R.string.ed_dynamic_exists)
    override fun edTieDurationHeight(): String = res.getString(R.string.ed_tie_duration_height)
    override fun edPhraseTieExists(): String = res.getString(R.string.ed_phrase_tie_exists)

    override fun edTypeTooLong(type: NoteType, beats: Int): String =
        res.getString(R.string.ed_type_too_long, noteType(type), beats)

    override fun edDotTooLong(): String = res.getString(R.string.ed_dot_too_long)
    override fun edWholeNoDot(): String = res.getString(R.string.ed_whole_no_dot)

    override fun edConvertedToNote(pitch: Pitch): String =
        res.getString(R.string.ed_converted_to_note, pitchName(pitch))

    override fun edConvertedToRest(): String = res.getString(R.string.ed_converted_to_rest)

    override fun edDurationTooLong(type: NoteType): String =
        res.getString(R.string.ed_duration_too_long, noteType(type))

    override fun edNoteInserted(type: NoteType, pitch: Pitch): String =
        res.getString(R.string.ed_note_inserted, noteType(type), pitchName(pitch))

    override fun edRestInserted(type: NoteType): String =
        res.getString(R.string.ed_rest_inserted, noteTypeLower(type))

    override fun edNoteMoved(type: NoteType, pitch: Pitch): String =
        res.getString(R.string.ed_note_moved, noteType(type), pitchName(pitch))

    override fun edChordMoved(): String = res.getString(R.string.ed_chord_moved)
    override fun edMinOneMeasure(): String = res.getString(R.string.ed_min_one_measure)

    override fun edTupletTooLong(actual: Int, normal: Int): String =
        res.getString(R.string.ed_tuplet_too_long, actual, normal)

    override fun edTupletApplied(actual: Int, normal: Int): String =
        res.getString(R.string.ed_tuplet_applied, actual, normal)

    override fun edTupletRemoved(): String = res.getString(R.string.ed_tuplet_removed)
    override fun edRestsNoChords(): String = res.getString(R.string.ed_rests_no_chords)
    override fun edChordMaxVoices(): String = res.getString(R.string.ed_chord_max_voices)

    override fun edChordVoiceAdded(pitch: Pitch): String =
        res.getString(R.string.ed_chord_voice_added, pitchName(pitch))

    override fun edChordVoiceRemoved(): String = res.getString(R.string.ed_chord_voice_removed)
    override fun edTiesNeedNotes(): String = res.getString(R.string.ed_ties_need_notes)
    override fun edTieIncomingRemoved(): String = res.getString(R.string.ed_tie_incoming_removed)
    override fun edNoNextNote(): String = res.getString(R.string.ed_no_next_note)
    override fun edTieAdded(): String = res.getString(R.string.ed_tie_added)
    override fun edTieOutgoingRemoved(): String = res.getString(R.string.ed_tie_outgoing_removed)

    // ---------------------------------------------------------- descripción

    override fun edDescribeNote(type: NoteType, pitch: Pitch, dots: Int): String =
        res.getString(R.string.ed_describe_note, noteType(type), pitchName(pitch), edDotsText(dots))

    override fun edDescribeChord(count: Int, pitches: String, dots: Int): String =
        res.getString(R.string.ed_describe_chord, count, pitches, edDotsText(dots))

    override fun edDescribeRest(type: NoteType, dots: Int): String =
        res.getString(R.string.ed_describe_rest, noteTypeLower(type), edDotsText(dots))

    override fun edDotsText(dots: Int): String {
        if (dots <= 0) return ""
        return if (dots == 1) res.getString(R.string.ed_dots_one)
        else res.getString(R.string.ed_dots_many, dots)
    }

    // -------------------------------------------------------------- códecs

    override fun codecExportOnly(format: ScoreFormat): String =
        res.getString(R.string.codec_export_only, formatName(format))

    override fun codecUnknownFormat(): String = res.getString(R.string.codec_unknown_format)

    override fun codecNoReader(format: ScoreFormat): String =
        res.getString(R.string.codec_no_reader, formatName(format))

    override fun codecInvalid(format: ScoreFormat, detail: String): String =
        res.getString(R.string.codec_invalid, formatName(format), detail)

    override fun codecZipTooMany(): String = res.getString(R.string.codec_zip_too_many)
    override fun codecZipTooLarge(): String = res.getString(R.string.codec_zip_too_large)

    override fun museScoreImportOnly(): String = res.getString(R.string.ms_import_only)
    override fun museScoreNoDocument(): String = res.getString(R.string.ms_no_document)
    override fun museScoreNoScore(): String = res.getString(R.string.ms_no_score)
    override fun museScoreNoMeasures(): String = res.getString(R.string.ms_no_measures)
    override fun museScoreBadMeasure(): String = res.getString(R.string.ms_bad_measure)
    override fun museScoreNoMscx(): String = res.getString(R.string.ms_no_mscx)
    override fun museScoreNoDoctype(): String = res.getString(R.string.ms_no_doctype)
    override fun museScoreIrregularGroup(): String = res.getString(R.string.ms_irregular_group)
    override fun museScoreVoiceOffset(): String = res.getString(R.string.ms_voice_offset)
    override fun museScoreVoiceOffsetInvalid(): String = res.getString(R.string.ms_voice_offset_invalid)

    override fun museScoreBadFigure(name: String): String =
        res.getString(R.string.ms_bad_figure, name)

    override fun museScoreChordNoNotes(): String = res.getString(R.string.ms_chord_no_notes)
    override fun museScoreBadPitch(): String = res.getString(R.string.ms_bad_pitch)

    override fun meiBadFormat(detail: String): String = res.getString(R.string.mei_bad_format, detail)
    override fun meiNotMei(): String = res.getString(R.string.mei_not_mei)
    override fun meiNoScore(): String = res.getString(R.string.mei_no_score)

    override fun abcNoKey(): String = res.getString(R.string.abc_no_key)
    override fun abcNoNotes(): String = res.getString(R.string.abc_no_notes)

    override fun midiNotMidi(): String = res.getString(R.string.midi_not_midi)
    override fun midiSmpte(): String = res.getString(R.string.midi_smpte)
    override fun midiBadDivision(): String = res.getString(R.string.midi_bad_division)
    override fun midiNoNotes(): String = res.getString(R.string.midi_no_notes)

    override fun xmlNotPartwise(): String = res.getString(R.string.xml_not_partwise)
    override fun xmlNoParts(): String = res.getString(R.string.xml_no_parts)
    override fun mxlNoMusicXml(): String = res.getString(R.string.mxl_no_musicxml)
    override fun xmlBadFormat(detail: String): String = res.getString(R.string.xml_bad_format, detail)

    override fun lilypondNotSupported(): String = res.getString(R.string.ly_not_supported)

    // ----------------------------------------------- documentos importados

    override fun idocPrepareFailed(): String = res.getString(R.string.idoc_prepare_failed)
    override fun idocReadFailed(): String = res.getString(R.string.idoc_read_failed)
    override fun idocSaveFailed(): String = res.getString(R.string.idoc_save_failed)
    override fun idocDeleteFailed(): String = res.getString(R.string.idoc_delete_failed)
}
package com.guillermomontenegro.cleftone.ui.editor

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.vector.ImageVector
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.ElementRef
import com.guillermomontenegro.cleftone.core.model.Hairpin
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreElement
import com.guillermomontenegro.cleftone.core.model.ScoreMark
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.ScorePosition
import com.guillermomontenegro.cleftone.core.model.Step
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import com.guillermomontenegro.cleftone.core.engrave.MeasureBox
import com.guillermomontenegro.cleftone.core.i18n.UserStrings

enum class EditorMode(val labelRes: Int, val icon: ImageVector) {
    READ(com.guillermomontenegro.cleftone.R.string.editor_mode_read, Icons.Default.Visibility),
    EDIT(com.guillermomontenegro.cleftone.R.string.editor_mode_edit, Icons.Default.Edit),
    PENCIL(com.guillermomontenegro.cleftone.R.string.editor_mode_pencil, Icons.Default.Brush)
}

/** Participación de una figura seleccionada en una ligadura. */
enum class TieState { NONE, START, STOP, BOTH }

enum class PencilSpan(val labelRes: Int, val needsNote: Boolean = false) {
    CRESCENDO(com.guillermomontenegro.cleftone.R.string.pencil_span_crescendo),
    DIMINUENDO(com.guillermomontenegro.cleftone.R.string.pencil_span_diminuendo),
    SLUR(com.guillermomontenegro.cleftone.R.string.pencil_span_slur, true),
    TIE(com.guillermomontenegro.cleftone.R.string.pencil_span_tie, true)
}

data class PencilEndpoint(val part: Int, val position: ScorePosition, val note: ElementRef? = null)

/** Estado de edición de una partitura: score inmutable + selección + historial deshacer/rehacer. */
class EditorState(initial: Score, strings: UserStrings = UserStrings.Spanish) {

    var score by mutableStateOf(initial)
        private set
    var selected by mutableStateOf<ElementRef?>(null)
    var mode by mutableStateOf(EditorMode.EDIT)
    var pencilMark by mutableStateOf<ScoreMark?>(null)
    var pencilSpan by mutableStateOf<PencilSpan?>(null)
        private set
    var pencilStart by mutableStateOf<PencilEndpoint?>(null)
        private set

    fun choosePencilSpan(span: PencilSpan?) {
        pencilSpan = span
        pencilStart = null
        if (span != null) pencilMark = null
    }

    fun placePencilEndpoint(endpoint: PencilEndpoint) {
        val tool = pencilSpan ?: return
        val start = pencilStart
        if (start == null) {
            pencilStart = endpoint
            endpoint.note?.let { select(it) }
            return
        }
        if (start.part != endpoint.part || start.position >= endpoint.position) {
            message = strings.edTapLaterFinal()
            return
        }
        val part = score.parts[start.part]
        val updated = when (tool) {
            PencilSpan.CRESCENDO, PencilSpan.DIMINUENDO -> {
                val h = Hairpin(start.position, endpoint.position, tool == PencilSpan.CRESCENDO)
                if (h in part.hairpins) part.copy(hairpins = part.hairpins - h)
                else if (part.hairpins.any { it.start < h.end && it.end > h.start }) {
                    message = strings.edDynamicExists()
                    return
                } else part.copy(hairpins = (part.hairpins + h).sortedBy { it.start })
            }
            PencilSpan.TIE -> {
                val from = start.note ?: return
                val target = endpoint.note ?: return
                fun pitches(ref: ElementRef) = when (val el = ScoreOps.elementAt(score, ref)) {
                    is Note -> setOf(el.pitch)
                    is Chord -> el.pitches.toSet()
                    else -> emptySet()
                }
                val sources = ArrayList<ElementRef>()
                var current = from
                while (current != target) {
                    val next = ScoreOps.nextNoteRef(score, current)
                    if (next == null || ScorePosition(next.measure, next.index) > ScorePosition(target.measure, target.index)
                        || pitches(current) != pitches(next)) {
                        message = strings.edTieDurationHeight()
                        return
                    }
                    sources.add(current)
                    current = next
                }
                val remove = sources.all { ScoreOps.elementAt(score, it)?.let(::outgoingTie) == true }
                val targets = sources.groupBy({ it.measure }, { it.index }).mapValues { it.value.toSet() }
                part.copy(measures = part.measures.mapIndexed { mi, measure ->
                    val indices = targets[mi]
                    if (indices == null) measure else measure.copy(elements = measure.elements.mapIndexed { i, el ->
                        if (i !in indices) el else when (el) {
                            is Note -> el.copy(tieToNext = !remove)
                            is Chord -> el.copy(tieToNext = !remove)
                            is Rest -> el
                        }
                    })
                })
            }
            PencilSpan.SLUR -> {
                val from = start.note ?: return
                val target = endpoint.note ?: return
                val offsets = ScoreOps.slurRanges(part, start.part)
                val pair = from to target
                val remove = pair in offsets
                fun ElementRef.order() = ScorePosition(measure, index)
                if (!remove && offsets.any { (a, b) -> a.order() < target.order() && b.order() > from.order() }) {
                    message = strings.edPhraseTieExists()
                    return
                }
                part.copy(measures = part.measures.mapIndexed { mi, measure ->
                    if (mi != from.measure && mi != target.measure) measure else measure.copy(
                        elements = measure.elements.mapIndexed { i, el ->
                            val atStart = mi == from.measure && i == from.index
                            val atEnd = mi == target.measure && i == target.index
                            when (el) {
                                is Note -> if (atStart || atEnd) el.copy(
                                    slurStart = if (atStart) !remove else el.slurStart,
                                    slurStop = if (atEnd) !remove else el.slurStop
                                ) else el
                                is Chord -> if (atStart || atEnd) el.copy(
                                    slurStart = if (atStart) !remove else el.slurStart,
                                    slurStop = if (atEnd) !remove else el.slurStop
                                ) else el
                                is Rest -> el
                            }
                        }
                    )
                })
            }
        }
        pencilStart = null
        recordChange(score.copy(parts = score.parts.mapIndexed { i, p -> if (i == start.part) updated else p }), endpoint.note)
    }

    fun toggleMark(mark: ScoreMark, ref: ElementRef? = selected) {
        if (ref == null) return
        val el = ScoreOps.elementAt(score, ref) ?: return
        if (el is Rest) return
        val marks = if (mark in el.marks) el.marks - mark else el.marks + mark
        val (updated, target) = ScoreOps.updateElement(score, ref) {
            when (it) {
                is Note -> it.copy(marks = marks)
                is Chord -> it.copy(marks = marks)
                is Rest -> it
            }
        }
        recordChange(updated, target)
    }
    /** Alteración dibujada con el lápiz que se aplicará a la próxima nota. */
    var pendingAlter by mutableStateOf<Int?>(null)
    /** Figura elegida en Editar para insertar al tocar un hueco del pentagrama. */
    var newFigureType by mutableStateOf(NoteType.QUARTER)
    var newDots by mutableStateOf(0)
        private set
    /** Si true, la inserción en el pentagrama crea un silencio en vez de una nota. */
    var newIsRest by mutableStateOf(false)
    /** Última altura usada: se recuerda al seleccionar/editar notas y al convertir silencios. */
    var lastPitch by mutableStateOf<Pitch?>(null)
    var zoom by mutableStateOf(1f)
    var message by mutableStateOf<String?>(null)
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    private val strings: UserStrings = strings
    private val undoStack = ArrayList<Pair<Score, ElementRef?>>()
    private val redoStack = ArrayList<Pair<Score, ElementRef?>>()

    private fun validRef(sc: Score, ref: ElementRef?): ElementRef? =
        ref?.takeIf { ScoreOps.elementAt(sc, it) != null }

    fun recordChange(newScore: Score, newRef: ElementRef? = selected) {
        if (newScore == score) {
            selected = validRef(newScore, newRef)
            syncLastPitch()
            return
        }
        undoStack.add(score to selected)
        if (undoStack.size > 60) undoStack.removeAt(0)
        redoStack.clear()
        canUndo = true
        canRedo = false
        pencilStart = null
        score = newScore
        selected = validRef(newScore, newRef)
        syncLastPitch()
    }

    fun undo() {
        val prev = undoStack.removeLastOrNull() ?: return
        pencilStart = null
        redoStack.add(score to selected)
        score = prev.first
        selected = validRef(prev.first, prev.second)
        canUndo = undoStack.isNotEmpty()
        canRedo = true
        pendingAlter = null
        syncLastPitch()
    }

    fun redo() {
        pencilStart = null
        val next = redoStack.removeLastOrNull() ?: return
        undoStack.add(score to selected)
        score = next.first
        selected = validRef(next.first, next.second)
        canUndo = true
        canRedo = redoStack.isNotEmpty()
        pendingAlter = null
        syncLastPitch()
    }

    fun select(ref: ElementRef?) {
        selected = validRef(score, ref)
        syncLastPitch()
    }

    /** Recuerda la última altura conocida (de la nota seleccionada) para convertir silencios. */
    private fun syncLastPitch() {
        when (val el = currentElement()) {
            is Note -> lastPitch = el.pitch
            is Chord -> lastPitch = el.pitches.minByOrNull { it.diatonic } ?: lastPitch
            else -> Unit
        }
    }

    // ------------------------------------------------------------------ selección

    fun currentElement(): ScoreElement? = selected?.let { ScoreOps.elementAt(score, it) }

    private fun keyAt(ref: ElementRef): KeySignature =
        score.parts.getOrNull(ref.part)?.effectiveAttributes()?.getOrNull(ref.measure)?.keySignature
            ?: KeySignature(0)

    private fun measureTicksAt(ref: ElementRef): Int =
        score.parts.getOrNull(ref.part)?.effectiveAttributes()?.getOrNull(ref.measure)?.timeSignature?.ticksPerMeasure
            ?: TimeSignature.COMMON.ticksPerMeasure

    /** Pulsos por compás del elemento seleccionado (para deshabilitar figuras que no caben). */
    fun selectedMeasureTicks(): Int =
        selected?.let { measureTicksAt(it) } ?: TimeSignature.COMMON.ticksPerMeasure

    fun transposeSelected(delta: Int) {
        val ref = selected ?: return
        val (ns, nr) = ScoreOps.transpose(score, ref, delta, keyAt(ref))
        recordChange(ns, nr)
    }

    fun setAlterSelected(alter: Int) {
        val ref = selected ?: return
        val (ns, nr) = ScoreOps.setAlter(score, ref, alter)
        recordChange(ns, nr)
    }

    fun setDurationSelected(type: NoteType) {
        val ref = selected ?: return
        val cur = currentElement()?.duration ?: return
        val dots = if (type == NoteType.WHOLE || type == NoteType.BREVE) 0 else cur.dots.coerceIn(0, 2)
        val d = Duration(type, dots)
        if (d.ticks > measureTicksAt(ref)) {
            message = strings.edTypeTooLong(type, measureTicksAt(ref) / 480)
            return
        }
        val (ns, nr) = ScoreOps.setDuration(score, ref, d)
        recordChange(ns, nr)
    }

    fun toggleDotSelected() {
        val ref = selected ?: return
        val cur = currentElement()?.duration ?: return
        val nextDots = if (cur.dots >= 2) 0 else cur.dots + 1
        val d = Duration(cur.type, nextDots)
        if (d.ticks > measureTicksAt(ref)) {
            message = strings.edDotTooLong()
            return
        }
        val (ns, nr) = ScoreOps.setDuration(score, ref, d)
        recordChange(ns, nr)
    }

    fun deleteSelected() {
        val ref = selected ?: return
        recordChange(ScoreOps.removeElement(score, ref), null)
    }

    // ------------------------------------------------------------------ conversión e inserción

    fun chooseNewFigureType(type: NoteType) {
        newFigureType = type
        if (type == NoteType.WHOLE || type == NoteType.BREVE) newDots = 0
    }

    fun toggleNewDot() {
        if (newFigureType == NoteType.WHOLE || newFigureType == NoteType.BREVE) {
            message = strings.edWholeNoDot()
            return
        }
        newDots = if (newDots >= 2) 0 else newDots + 1
    }

    fun newDuration(): Duration =
        Duration(newFigureType, if (newFigureType == NoteType.WHOLE || newFigureType == NoteType.BREVE) 0 else newDots.coerceIn(0, 2))

    /** Convierte el silencio seleccionado en una nota con la última altura usada (o la línea central). */
    fun convertSelectedToNote() {
        val ref = selected ?: return
        val el = currentElement() ?: return
        if (el !is Rest) return
        val attrs = score.parts.getOrNull(ref.part)?.effectiveAttributes()?.getOrNull(ref.measure)
        val clef = attrs?.clef ?: Clef.TREBLE
        val key = attrs?.keySignature ?: KeySignature(0)
        val middle = clef.bottomLineDiatonic + 4
        val pitch = lastPitch ?: Pitch.fromDiatonic(
            middle,
            key.alterFor(Step.entries[Math.floorMod(middle, 7)])
        )
        val (ns, nr) = ScoreOps.updateElement(score, ref) { Note(el.duration, pitch) }
        recordChange(ns, nr)
        lastPitch = pitch
        message = strings.edConvertedToNote(pitch)
    }

    /** Convierte la nota o acorde seleccionado en un silencio de la misma duración. */
    fun convertSelectedToRest() {
        val ref = selected ?: return
        val el = currentElement() ?: return
        if (el is Rest) return
        val (ns, nr) = ScoreOps.updateElement(score, ref) { Rest(el.duration) }
        recordChange(ns, nr)
        message = strings.edConvertedToRest()
    }

    /**
     * Inserta la figura elegida en [box] en la posición de [x] (cuantizada a semicorchea) y con
     * la altura correspondiente a [y] (redondeada a línea o espacio). Reemplaza el hueco ocupado.
     */
    fun insertAt(box: MeasureBox, x: Float, y: Float): Boolean {
        val duration = newDuration()
        if (duration.ticks > box.ticksPerMeasure) {
            message = strings.edDurationTooLong(duration.type)
            return false
        }
        val span = box.contentX1 - box.contentX0
        if (span <= 0f) return false
        val frac = ((x - box.contentX0) / span).coerceIn(0f, 0.999f)
        val quantum = 120 // semicorchea
        val rawTick = frac * box.ticksPerMeasure
        var tick = ((rawTick + quantum / 2f) / quantum).toInt() * quantum
        tick = tick.coerceIn(0, maxOf(0, box.ticksPerMeasure - duration.ticks))
        val yUp = (box.staffTop + 4f) - y
        val element: ScoreElement
        val msg: String
        if (newIsRest) {
            element = Rest(duration)
            msg = strings.edRestInserted(duration.type)
        } else {
            val pitch = Pitch.fromStaffY(yUp, box.clefBottomDiatonic, box.key)
            element = Note(duration, pitch)
            lastPitch = pitch
            msg = strings.edNoteInserted(duration.type, pitch)
        }
        val (ns, nr) = ScoreOps.putElement(score, box.part, box.measureIndex, tick, element)
        val changed = ns != score
        recordChange(ns, nr)
        message = msg
        return changed
    }

    /**
     * Mueve la nota o acorde [ref] dentro de su compás [box]: la posición horizontal [x] elige su
     * nuevo lugar en la secuencia de figuras (nunca crea silencios) y la vertical [y] fija su
     * altura. [downY] es el punto inicial del toque: en un acorde determina qué voz se agarró
     * (todas se trasladan el mismo intervalo diatónico). Devuelve true si hubo cambio.
     */
    fun dragMove(box: MeasureBox, ref: ElementRef, downY: Float, x: Float, y: Float): Boolean {
        val el = ScoreOps.elementAt(score, ref)
        if (el == null || el is Rest) return false
        val span = box.contentX1 - box.contentX0
        if (span <= 0f) return false
        val elements = score.parts.getOrNull(ref.part)?.measures?.getOrNull(ref.measure)?.elements
            ?: return false

        // La runa final de silencios es relleno: se queda al final del compás. Las ranuras se
        // calculan solo sobre las figuras musicales (notas, acordes y silencios intermedios).
        var musicCount = elements.size
        while (musicCount > 0 && elements[musicCount - 1] is Rest) musicCount--
        // Ranura de la secuencia (sin la nota arrastrada) cuyo inicio quede más cerca del puntero.
        val pointerTick = ((x - box.contentX0) / span).coerceIn(0f, 1f) * box.ticksPerMeasure
        val others = elements.filterIndexed { i, _ -> i != ref.index && i < musicCount }
        var bestIndex = others.size
        var bestDist = Float.POSITIVE_INFINITY
        var acc = 0f
        for (j in others.indices) {
            val dist = kotlin.math.abs(acc - pointerTick)
            if (dist < bestDist) {
                bestDist = dist
                bestIndex = j
            }
            acc += others[j].ticks
        }
        if (kotlin.math.abs(acc - pointerTick) < bestDist) bestIndex = others.size

        // Altura objetivo según la y del puntero (línea o espacio más cercano).
        val yUp = (box.staffTop + 4f) - y
        val target = Pitch.fromStaffY(yUp, box.clefBottomDiatonic, box.key)
        val updated: ScoreElement = when (el) {
            is Note -> el.copy(pitch = target)
            is Chord -> {
                val downYUp = (box.staffTop + 4f) - downY
                val grabbed = el.pitches.minByOrNull {
                    kotlin.math.abs((it.diatonic - box.clefBottomDiatonic) / 2f - downYUp)
                } ?: el.pitches.first()
                val delta = target.diatonic - grabbed.diatonic
                val key = keyAt(ref)
                el.copy(pitches = el.pitches.map { ScoreOps.movePitch(it, delta, key) }.sortedBy { it.diatonic })
            }
            else -> return false
        }
        val (ns, nr) = ScoreOps.moveElement(score, ref, bestIndex, updated)
        if (ns == score) return false
        recordChange(ns, nr)
        message = when (updated) {
            is Note -> strings.edNoteMoved(updated.duration.type, updated.pitch)
            else -> strings.edChordMoved()
        }
        return true
    }

    // ------------------------------------------------------------------ estructura

    fun rename(title: String) {
        val t = title.trim().ifBlank { "Sin título" }
        recordChange(score.copy(title = t), selected)
    }

    /** Actualiza los metadatos de la portada (título y compositor). */
    fun setMetadata(title: String, composer: String) {
        val t = title.trim().ifBlank { "Sin título" }
        recordChange(score.copy(title = t, composer = composer.trim()), selected)
    }

    /** Índice del compás de la selección, para aplicar cambios "desde la selección". */
    fun selectedMeasureIndex(): Int? = selected?.measure

    /** Tonalidad efectiva en el compás de la selección (o la del inicio). */
    fun keyAtSelected(): KeySignature =
        selected?.let { keyAt(it) } ?: KeySignature(0)

    fun addMeasure() {
        recordChange(ScoreOps.addMeasure(score), selected)
    }

    fun removeLastMeasure() {
        val count = score.parts.maxOfOrNull { it.measures.size } ?: 0
        if (count <= 1) {
            message = strings.edMinOneMeasure()
            return
        }
        recordChange(ScoreOps.removeLastMeasure(score), null)
    }

    fun setTimeAt(measureIdx: Int, ts: TimeSignature) {
        recordChange(ScoreOps.setTimeSignature(score, measureIdx, ts), selected)
    }

    fun setKeyAt(measureIdx: Int, key: KeySignature) {
        recordChange(ScoreOps.setKeySignature(score, measureIdx, key), selected)
    }

    fun setClef(clef: Clef) {
        recordChange(ScoreOps.setClef(score, 0, clef), selected)
    }

    // ------------------------------------------------------------------ compositor

    /** Aplica un t uplet (p. ej. 3 notas en el tiempo de 2) al elemento seleccionado. */
    fun setTupletSelected(actual: Int, normal: Int) {
        val ref = selected ?: return
        val el = currentElement() ?: return
        if (el.duration.actualNotes == actual && el.duration.normalNotes == normal) return
        val d = Duration(el.duration.type, 0, actual, normal)
        if (d.ticks > measureTicksAt(ref)) {
            message = strings.edTupletTooLong(actual, normal)
            return
        }
        val (ns, nr) = ScoreOps.setDuration(score, ref, d)
        recordChange(ns, nr)
        message = strings.edTupletApplied(actual, normal)
    }

    /** Retira el t uplet del elemento seleccionado, conservando su figura y puntillos. */
    fun clearTupletSelected() {
        val ref = selected ?: return
        val el = currentElement() ?: return
        if (!el.duration.isTuplet) return
        val d = Duration(el.duration.type, el.duration.dots, 1, 1)
        val (ns, nr) = ScoreOps.setDuration(score, ref, d)
        recordChange(ns, nr)
        message = strings.edTupletRemoved()
    }

    /**
     * Convierte la nota seleccionada en un acorde añadiendo una tercera diatónica sobre
     * la voz más aguda (con la alteración que indique la armadura), o añade una voz
     * nueva al acorde ya existente.
     */
    fun addChordToneSelected() {
        val ref = selected ?: return
        val el = currentElement() ?: return
        val top: Pitch = when (el) {
            is Note -> el.pitch
            is Chord -> el.pitches.maxByOrNull { it.diatonic } ?: return
            is Rest -> {
                message = strings.edRestsNoChords()
                return
            }
        }
        if (el is Chord && el.pitches.size >= 5) {
            message = strings.edChordMaxVoices()
            return
        }
        val pitch = Pitch.fromDiatonic(top.diatonic + 2, keyAt(ref).alterFor(Step.entries[Math.floorMod(top.diatonic + 2, 7)]))
        val (ns, nr) = ScoreOps.addChordTone(score, ref, pitch)
        recordChange(ns, nr)
        message = strings.edChordVoiceAdded(pitch)
    }

    /** Quita una voz del acorde seleccionado; si queda una sola, vuelve a ser nota. */
    fun removeChordToneSelected(index: Int) {
        val ref = selected ?: return
        val el = currentElement() ?: return
        if (el !is Chord || index !in el.pitches.indices) return
        val (ns, nr) = ScoreOps.removeChordTone(score, ref, index)
        recordChange(ns, nr)
        message = strings.edChordVoiceRemoved()
    }

    // ------------------------------------------------------------------ ligaduras

    private fun outgoingTie(el: ScoreElement): Boolean =
        (el is Note && el.tieToNext) || (el is Chord && el.tieToNext)

    /** Estado de ligadura de la selección: saliente, entrante, ambas o ninguna. */
    fun tieStateSelected(): TieState {
        val ref = selected ?: return TieState.NONE
        val el = currentElement() ?: return TieState.NONE
        if (el !is Note && el !is Chord) return TieState.NONE
        val starts = outgoingTie(el)
        val stops = ScoreOps.isTieStop(score, ref)
        return when {
            starts && stops -> TieState.BOTH
            starts -> TieState.START
            stops -> TieState.STOP
            else -> TieState.NONE
        }
    }

    /** True si hay una acción de ligadura disponible para la selección. */
    fun canToggleTieSelected(): Boolean {
        val ref = selected ?: return false
        val el = currentElement() ?: return false
        if (el !is Note && el !is Chord) return false
        if (ScoreOps.isTieStop(score, ref)) return true
        return ScoreOps.nextNoteRef(score, ref) != null
    }

    /**
     * Alterna la ligadura de la selección. Si la figura solo RECIBE una ligadura
     * (la nota anterior adyacente está ligada a ella), la elimina de la nota origen;
     * en otro caso alterna la ligadura saliente, que exige una nota siguiente adyacente.
     */
    fun toggleTieSelected() {
        val ref = selected ?: return
        val el = currentElement() ?: return
        if (el !is Note && el !is Chord) {
            message = strings.edTiesNeedNotes()
            return
        }
        if (ScoreOps.isTieStop(score, ref) && !outgoingTie(el)) {
            val srcRef = ScoreOps.prevNoteRef(score, ref)
            val src = srcRef?.let { ScoreOps.elementAt(score, it) }
            if (srcRef != null && src != null && outgoingTie(src)) {
                val (ns, nr) = ScoreOps.toggleTie(score, srcRef)
                recordChange(ns, ref)
                message = strings.edTieIncomingRemoved()
                return
            }
        }
        if (ScoreOps.nextNoteRef(score, ref) == null) {
            message = strings.edNoNextNote()
            return
        }
        val (ns, nr) = ScoreOps.toggleTie(score, ref)
        recordChange(ns, nr ?: ref)
        val after = ScoreOps.elementAt(ns, ref)
        val starts = after != null && outgoingTie(after)
        message = if (starts) strings.edTieAdded() else strings.edTieOutgoingRemoved()
    }

    // ------------------------------------------------------------------ lápiz

    fun pencilResult(newScore: Score, ref: ElementRef?, pending: Int?, msg: String) {
        if (newScore != score) recordChange(newScore, ref)
        pendingAlter = pending
        message = msg
    }

    fun changeZoom(newZoom: Float) {
        zoom = newZoom.coerceIn(0.7f, 2.2f)
    }

    // ------------------------------------------------------------------ descripción

    fun describeSelected(): String {
        val el = currentElement() ?: return ""
        return when (el) {
            is Note -> strings.edDescribeNote(el.duration.type, el.pitch, el.duration.dots)
            is Chord -> strings.edDescribeChord(
                el.pitches.size,
                el.pitches.joinToString(" ") { strings.pitchName(it) },
                el.duration.dots
            )
            is Rest -> strings.edDescribeRest(el.duration.type, el.duration.dots)
        }
    }

    private fun dotsText(d: Duration): String = strings.edDotsText(d.dots)

    fun measureCount(): Int = score.parts.maxOfOrNull { it.measures.size } ?: 0
}

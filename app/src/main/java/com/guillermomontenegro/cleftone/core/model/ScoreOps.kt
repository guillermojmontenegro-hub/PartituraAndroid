package com.guillermomontenegro.cleftone.core.model

/**
 * Operaciones de edición sobre una partitura inmutable.
 *
 * Cada compás se representa como una línea temporal de eventos (inicio en ticks + elemento).
 * Al editar se "resuelve" la línea: los huecos se rellenan con silencios, los solapamientos
 * empujan los eventos siguientes (modo inserción) y lo que no cabe pasa al compás siguiente.
 */
object ScoreOps {

    data class TimedEvent(
        val start: Int,
        val element: ScoreElement,
        val pinned: Boolean = false,
        val target: Boolean = false
    )

    private data class Resolved(
        val elements: List<ScoreElement>,
        val spill: List<TimedEvent>,
        val targetIndex: Int?
    )

    private const val MAX_SPILL_STEPS = 128

    fun timeline(measure: Measure): List<TimedEvent> {
        var t = 0
        val out = ArrayList<TimedEvent>(measure.elements.size)
        for (e in measure.elements) {
            out.add(TimedEvent(t, e))
            t += e.ticks
        }
        return out
    }

    fun elementAt(score: Score, ref: ElementRef): ScoreElement? =
        score.parts.getOrNull(ref.part)?.measures?.getOrNull(ref.measure)?.elements?.getOrNull(ref.index)

    private fun addRests(gap: Int, out: MutableList<ScoreElement>) {
        Duration.decompose(gap).forEach { out.add(Rest(it)) }
    }

    /**
     * Valores de silencio canónicos (sin tuplets, con hasta 2 puntos), únicos y ascendentes.
     * Sirven para buscar la descomposición con la MENOR cantidad de símbolos.
     */
    private val REST_VALUES: IntArray = NoteType.entries
        .flatMap { t -> (0..2).map { d -> Duration(t, d).ticks } }
        .distinct()
        .sorted()
        .toIntArray()

    /** Los mismos valores, de mayor a menor, para reconstruir la descomposición. */
    private val REST_DESC: List<Duration> = NoteType.entries
        .flatMap { t -> (0..2).map { d -> Duration(t, d) } }
        .distinctBy { it.ticks }
        .sortedByDescending { it.ticks }

    /** Tope de seguridad para el análisis dinámico de fusión de silencios. */
    private const val MAX_MERGE_TICKS = 100_000

    /**
     * Descomposición con la menor cantidad de símbolos que suma exactamente [ticks]
     * (p. ej. 600 -> negra + semicorchea; 1440 -> blanca con punto). Devuelve null si
     * el total no es representable con duraciones estándar (residuos de tuplets).
     */
    private fun minimalRests(ticks: Int): List<Duration>? {
        if (ticks <= 0 || ticks > MAX_MERGE_TICKS) return null
        val best = IntArray(ticks + 1) { Int.MAX_VALUE }
        best[0] = 0
        for (t in 1..ticks) {
            var count = Int.MAX_VALUE
            for (v in REST_VALUES) {
                if (v > t) break
                val prev = best[t - v]
                if (prev != Int.MAX_VALUE && prev + 1 < count) count = prev + 1
            }
            best[t] = count
        }
        val total = best[ticks]
        if (total == Int.MAX_VALUE) return null
        val out = ArrayList<Duration>(total)
        var rest = ticks
        while (rest > 0) {
            val need = total - out.size - 1
            val d = REST_DESC.firstOrNull { it.ticks <= rest && best[rest - it.ticks] == need }
                ?: return null // inalcanzable: el propio DP garantiza que existe
            out.add(d)
            rest -= d.ticks
        }
        return out
    }

    /**
     * Reemplaza cada tramo de silencios contiguos por la menor cantidad de símbolos que sume
     * lo mismo (p. ej. corchea + corchea + semicorchea -> negra + semicorchea). Los tramos
     * con totales no representables (residuos de tuplets) se conservan tal cual.
     */
    private fun mergeRestRuns(elements: List<ScoreElement>): List<ScoreElement> {
        fun filler(el: ScoreElement) = el is Rest && !el.drawn
        if (elements.size < 2) return elements
        var adjacent = false
        for (i in 1 until elements.size) {
            if (filler(elements[i]) && filler(elements[i - 1])) { adjacent = true; break }
        }
        if (!adjacent) return elements
        val out = ArrayList<ScoreElement>(elements.size)
        var i = 0
        while (i < elements.size) {
            if (!filler(elements[i])) {
                out.add(elements[i])
                i++
                continue
            }
            var j = i
            var total = 0
            while (j < elements.size && filler(elements[j])) {
                total += elements[j].ticks
                j++
            }
            val merged = if (j - i >= 2) minimalRests(total) else null
            if (merged == null) {
                for (k in i until j) out.add(elements[k])
            } else {
                merged.forEach { out.add(Rest(it)) }
            }
            i = j
        }
        return out
    }

    private fun resolve(events: List<TimedEvent>, ticks: Int, mergeRests: Boolean = true): Resolved {
        val sorted = events.sortedWith(
            compareBy<TimedEvent> { it.start }.thenBy { if (it.pinned) 0 else 1 }
        )
        val out = ArrayList<ScoreElement>()
        val spill = ArrayList<TimedEvent>()
        var cursor = 0
        var targetIndex: Int? = null
        var targetTick = -1
        for (ev in sorted) {
            val d = ev.element.ticks
            if (d <= 0 || ev.start < 0) continue
            if (d > ticks) continue // nunca cabe en un compás: se descarta
            var start = ev.start
            val fillerRest = !ev.pinned && ev.element is Rest && !ev.element.drawn
            if (start < cursor) {
                // un silencio de relleno tapado por otro evento simplemente desaparece
                if (fillerRest) continue
                start = cursor
            }
            if (start >= ticks) {
                // los silencios de relleno no se desbordan: el compás siguiente ya se rellena solo
                if (fillerRest) continue
                spill.add(TimedEvent(start - ticks, ev.element, ev.pinned, ev.target))
                continue
            }
            if (start > cursor) {
                val before = out.size
                addRests(start - cursor, out)
                // avanza lo que realmente pudo representarse (decompose es exhaustivo,
                // pero esto protege ante residuos no representables)
                cursor += out.subList(before, out.size).sumOf { it.ticks }
            }
            if (cursor + d <= ticks) {
                if (ev.target && targetIndex == null) {
                    targetIndex = out.size
                    targetTick = cursor
                }
                out.add(ev.element)
                cursor += d
            } else {
                if (fillerRest) continue
                spill.add(TimedEvent(0, ev.element, ev.pinned, ev.target))
            }
        }
        if (cursor < ticks) addRests(ticks - cursor, out)
        if (!mergeRests) return Resolved(out, spill, targetIndex)
        val merged = mergeRestRuns(out)
        var idx = targetIndex
        if (idx != null && merged !== out) {
            // la fusión corre los índices: la referencia se recalcula por cobertura de ticks
            var t = 0
            var found: Int? = null
            for ((i, el) in merged.withIndex()) {
                if (targetTick < t + el.ticks) { found = i; break }
                t += el.ticks
            }
            idx = found ?: idx
        }
        return Resolved(merged, spill, idx)
    }

    /** Reajusta desde [measureIndex] propagando lo que desborda a los compases siguientes. */
    private fun reflowFrom(part: Part, measureIndex: Int, pending: List<TimedEvent>): Pair<Part, ElementRef?> {
        val measures = part.measures.toMutableList()
        val attrs = part.effectiveAttributes().toMutableList()
        var current = pending
        var ref: ElementRef? = null
        var i = measureIndex
        var guard = 0
        while (current.isNotEmpty() && guard < MAX_SPILL_STEPS) {
            guard++
            while (measures.size <= i) {
                measures.add(Measure())
                attrs.add(attrs.last())
            }
            val ticks = attrs[i].timeSignature.ticksPerMeasure
            val res = resolve(current, ticks)
            measures[i] = measures[i].copy(elements = res.elements)
            if (res.targetIndex != null) ref = ElementRef(part = -1, measure = i, index = res.targetIndex)
            current = if (res.spill.isEmpty()) emptyList() else {
                val existing = if (i + 1 < measures.size) timeline(measures[i + 1]) else emptyList()
                res.spill.map { it.copy(pinned = true) } + existing
            }
            i++
        }
        return part.copy(measures = measures) to ref
    }

    private fun Score.withPart(index: Int, part: Part): Score =
        copy(parts = parts.toMutableList().also { it[index] = part })

    internal fun effectiveTicks(part: Part, count: Int): List<Int> {
        var time = TimeSignature.COMMON
        val out = ArrayList<Int>(count)
        for (i in 0 until count) {
            part.measures.getOrNull(i)?.attributes?.timeSignature?.let { time = it }
            out.add(time.ticksPerMeasure)
        }
        return out
    }

    /**
     * Deja todos los compases completos (sin huecos ni desbordes) y alineados entre partes.
     * [mergeRests] unifica los silencios contiguos en la menor cantidad de símbolos; los
     * importadores lo desactivan para respetar la notación original.
     */
    fun normalize(score: Score, mergeRests: Boolean = true): Score {
        if (score.parts.isEmpty()) return score
        val maxMeasures = maxOf(1, score.parts.maxOf { it.measures.size })
        val newParts = score.parts.map { part ->
            val measures = part.measures.toMutableList()
            while (measures.size < maxMeasures) measures.add(Measure())
            val ticksList = effectiveTicks(part, measures.size + 8).toMutableList()
            var pending: List<TimedEvent> = emptyList()
            var i = 0
            var guard = 0
            while (i < measures.size || pending.isNotEmpty()) {
                guard++
                if (guard > 100_000) break
                if (i >= measures.size) measures.add(Measure())
                if (ticksList.size <= i) {
                    var time = ticksList.lastOrNull() ?: TimeSignature.COMMON.ticksPerMeasure
                    val attr = measures.getOrNull(i)?.attributes
                    val t = attr?.timeSignature?.ticksPerMeasure ?: time
                    ticksList.add(t)
                }
                val events = if (i < measures.size) timeline(measures.getOrNull(i) ?: Measure()) else emptyList()
                val res = resolve(pending + events, ticksList[i], mergeRests)
                measures[i] = (measures.getOrNull(i) ?: Measure()).copy(elements = res.elements)
                pending = res.spill
                i++
                if (i > 256) break
            }
            part.copy(measures = measures)
        }
        return score.copy(parts = newParts)
    }

    /**
     * Coloca [element] en el tick indicado del compás, reemplazando lo que ocupe ese intervalo.
     * Devuelve la nueva partitura y la referencia al elemento colocado.
     */
    fun putElement(score: Score, partIdx: Int, measureIdx: Int, tick: Int, element: ScoreElement): Pair<Score, ElementRef?> {
        val part = score.parts.getOrNull(partIdx) ?: return score to null
        val measures = part.measures.toMutableList()
        while (measures.size <= measureIdx) measures.add(Measure())
        val partTmp = part.copy(measures = measures)
        val ticks = effectiveTicks(partTmp, measureIdx + 1).last()
        val start = tick.coerceIn(0, maxOf(0, ticks - 1))
        val end = start + element.ticks
        val kept = ArrayList<TimedEvent>()
        for (ev in timeline(measures[measureIdx])) {
            val evEnd = ev.start + ev.element.ticks
            if (evEnd <= start || ev.start >= end) {
                kept.add(ev)
            } else {
                if (ev.start < start) {
                    var t = ev.start
                    Duration.decompose(start - ev.start).forEach { d ->
                        kept.add(TimedEvent(t, Rest(d)))
                        t += d.ticks
                    }
                }
                if (evEnd > end) {
                    var t = end
                    Duration.decompose(evEnd - end).forEach { d ->
                        kept.add(TimedEvent(t, Rest(d)))
                        t += d.ticks
                    }
                }
            }
        }
        kept.add(TimedEvent(start, element, pinned = true, target = true))
        val (newPart, ref) = reflowFrom(partTmp, measureIdx, kept.sortedBy { it.start })
        val newScore = score.withPart(partIdx, newPart)
        return newScore to ref?.copy(part = partIdx)
    }

    /** Modifica un elemento existente (altura, duración, etc.). Si [transform] devuelve null, se borra. */
    fun updateElement(score: Score, ref: ElementRef, transform: (ScoreElement) -> ScoreElement?): Pair<Score, ElementRef?> {
        val part = score.parts.getOrNull(ref.part) ?: return score to null
        val measure = part.measures.getOrNull(ref.measure) ?: return score to null
        val current = measure.elements.getOrNull(ref.index) ?: return score to null
        val events = timeline(measure)
        val start = events[ref.index].start
        val updated = transform(current)
        val newEvents = events.filterIndexed { idx, _ -> idx != ref.index }.toMutableList()
        if (updated != null) {
            newEvents.add(TimedEvent(start, updated, pinned = true, target = true))
        }
        val (newPart, newRef) = reflowFrom(part, ref.measure, newEvents.sortedBy { it.start })
        val newScore = score.withPart(ref.part, newPart)
        return if (updated == null) newScore to null else newScore to newRef?.copy(part = ref.part)
    }

    fun removeElement(score: Score, ref: ElementRef): Score =
        updateElement(score, ref) { null }.first

    fun setTimeSignature(score: Score, measureIdx: Int, ts: TimeSignature): Score {
        val newParts = score.parts.map { part ->
            val measures = part.measures.toMutableList()
            while (measures.size <= measureIdx) measures.add(Measure())
            val m = measures[measureIdx]
            measures[measureIdx] = m.copy(
                attributes = (m.attributes ?: MeasureAttributes()).copy(timeSignature = ts)
            )
            // reempaquetar desde ese compás con la nueva métrica
            val partTmp = part.copy(measures = measures)
            val events = timeline(measures[measureIdx])
            val (reflowed, _) = reflowFrom(partTmp, measureIdx, events)
            reflowed
        }
        return score.copy(parts = newParts)
    }

    fun setKeySignature(score: Score, measureIdx: Int, key: KeySignature): Score =
        score.copy(parts = score.parts.map { p ->
            val measures = p.measures.toMutableList()
            while (measures.size <= measureIdx) measures.add(Measure())
            val m = measures[measureIdx]
            measures[measureIdx] = m.copy(
                attributes = (m.attributes ?: MeasureAttributes()).copy(keySignature = key)
            )
            p.copy(measures = measures)
        })

    fun setClef(score: Score, partIdx: Int, clef: Clef): Score {
        val part = score.parts.getOrNull(partIdx) ?: return score
        val measures = part.measures.toMutableList()
        if (measures.isEmpty()) measures.add(Measure())
        val m = measures[0]
        measures[0] = m.copy(attributes = (m.attributes ?: MeasureAttributes()).copy(clef = clef))
        return score.withPart(partIdx, part.copy(measures = measures, clef = clef))
    }

    /** Añade un compás vacío al final de todas las partes. */
    fun addMeasure(score: Score): Score = normalize(
        score.copy(parts = score.parts.map { p -> p.copy(measures = p.measures + Measure()) })
    )

    /** Quita el último compás si hay más de uno. */
    fun removeLastMeasure(score: Score): Score = normalize(
        score.copy(parts = score.parts.map { p ->
            if (p.measures.size > 1) p.copy(
                measures = p.measures.dropLast(1),
                hairpins = p.hairpins.filter { it.end.measure < p.measures.lastIndex }
            ) else p
        })
    )

    // ---- Atajos de edición de notas ----

    fun transpose(score: Score, ref: ElementRef, diatonicDelta: Int, key: KeySignature): Pair<Score, ElementRef?> =
        updateElement(score, ref) { el ->
            when (el) {
                is Note -> el.copy(pitch = movePitch(el.pitch, diatonicDelta, key))
                is Chord -> el.copy(pitches = el.pitches.map { movePitch(it, diatonicDelta, key) }.sortedBy { it.diatonic })
                is Rest -> el
            }
        }

    /**
     * Traslada [p] un intervalo diatónico [delta]. Si la nota no tenía alteración propia,
     * se aplica la que indique la armadura [key] en el grado resultante.
     */
    fun movePitch(p: Pitch, delta: Int, key: KeySignature): Pitch {
        val moved = Pitch.fromDiatonic(p.diatonic + delta, 0)
        val alter = if (p.alter == 0) key.alterFor(moved.step) else p.alter
        return moved.copy(alter = alter)
    }

    /**
     * Reordena el elemento [ref] dentro de su compás: lo retira de la secuencia de figuras y lo
     * inserta en [targetIndex] (índice entre los elementos restantes), reemplazándolo por
     * [updated] si se quiere cambiar su contenido (p. ej. la altura). No crea silencios en el
     * medio: [updated] debe conservar la duración del elemento para que el compás siga cuadando.
     * Si el reordenamiento deja silencios contiguos, se fusionan en la menor cantidad de símbolos.
     */
    fun moveElement(
        score: Score,
        ref: ElementRef,
        targetIndex: Int,
        updated: ScoreElement
    ): Pair<Score, ElementRef?> {
        val part = score.parts.getOrNull(ref.part) ?: return score to null
        val measure = part.measures.getOrNull(ref.measure) ?: return score to null
        val elements = measure.elements
        if (ref.index !in elements.indices) return score to null
        val without = elements.toMutableList().also { it.removeAt(ref.index) }
        val idx = targetIndex.coerceIn(0, without.size)
        without.add(idx, updated)
        // Reordenar puede juntar silencios: se fusionan y la referencia se recalcula por ticks.
        val movedTick = without.take(idx).sumOf { it.ticks }
        val merged = mergeRestRuns(without)
        var newIdx = idx
        if (merged !== without) {
            var t = 0
            var found: Int? = null
            for ((i, el) in merged.withIndex()) {
                if (movedTick < t + el.ticks) { found = i; break }
                t += el.ticks
            }
            newIdx = found ?: idx
        }
        val newPart = part.copy(
            measures = part.measures.toMutableList().also { it[ref.measure] = measure.copy(elements = merged) }
        )
        return score.withPart(ref.part, newPart) to ElementRef(ref.part, ref.measure, newIdx)
    }

    fun setAlter(score: Score, ref: ElementRef, alter: Int): Pair<Score, ElementRef?> =
        updateElement(score, ref) { el ->
            when (el) {
                is Note -> el.copy(pitch = el.pitch.copy(alter = alter.coerceIn(-2, 2)))
                is Chord -> el.copy(pitches = el.pitches.map { it.copy(alter = alter.coerceIn(-2, 2)) })
                is Rest -> el
            }
        }

    fun setDuration(score: Score, ref: ElementRef, duration: Duration): Pair<Score, ElementRef?> =
        updateElement(score, ref) { el ->
            when (el) {
                is Note -> el.copy(duration = duration)
                is Chord -> el.copy(duration = duration)
                is Rest -> el.copy(duration = duration)
            }
        }

    // ---- Ligaduras ----

    fun slurRanges(part: Part, partIndex: Int): List<Pair<ElementRef, ElementRef>> = buildList {
        var start: ElementRef? = null
        part.measures.forEachIndexed { mi, measure ->
            measure.elements.forEachIndexed { ei, el ->
                val ref = ElementRef(partIndex, mi, ei)
                if ((el is Note && el.slurStop) || (el is Chord && el.slurStop)) {
                    start?.let { add(it to ref) }
                    start = null
                }
                if ((el is Note && el.slurStart) || (el is Chord && el.slurStart)) start = ref
            }
        }
    }

    /**
     * Referencia a la siguiente nota/acorde [ref] en la línea temporal de la parte, solo si es
     * adyacente (siguiente elemento del mismo compás o primera figura del compás siguiente).
     * Una ligadura musicalmente solo conecta figuras consecutivas: si en medio hay un silencio
     * (o no hay nada), no hay destino y devuelve null.
     */
    fun nextNoteRef(score: Score, ref: ElementRef): ElementRef? {
        val part = score.parts.getOrNull(ref.part) ?: return null
        val elements = part.measures.getOrNull(ref.measure)?.elements ?: return null
        val next = elements.getOrNull(ref.index + 1)
        if (next is Note || next is Chord) return ElementRef(ref.part, ref.measure, ref.index + 1)
        if (ref.index == elements.size - 1) {
            val firstOfNext = part.measures.getOrNull(ref.measure + 1)?.elements?.firstOrNull()
            if (firstOfNext is Note || firstOfNext is Chord) return ElementRef(ref.part, ref.measure + 1, 0)
        }
        return null
    }

    /** Activa o desactiva la ligadura del elemento hacia la siguiente nota. */
    fun toggleTie(score: Score, ref: ElementRef): Pair<Score, ElementRef?> =
        updateElement(score, ref) { el ->
            when (el) {
                is Note -> el.copy(tieToNext = !el.tieToNext)
                is Chord -> el.copy(tieToNext = !el.tieToNext)
                is Rest -> el
            }
        }

    /**
     * Referencia a la nota/acorde anterior adyacente a [ref], o null si hay un silencio
     * (o no hay nada) entre medias. Es la inversa de [nextNoteRef].
     */
    fun prevNoteRef(score: Score, ref: ElementRef): ElementRef? {
        val part = score.parts.getOrNull(ref.part) ?: return null
        val elements = part.measures.getOrNull(ref.measure)?.elements ?: return null
        val prev = elements.getOrNull(ref.index - 1)
        if (prev is Note || prev is Chord) return ElementRef(ref.part, ref.measure, ref.index - 1)
        if (ref.index == 0) {
            val prevMeas = part.measures.getOrNull(ref.measure - 1)
            val last = prevMeas?.elements?.lastOrNull()
            if (prevMeas != null && (last is Note || last is Chord)) {
                return ElementRef(ref.part, ref.measure - 1, prevMeas.elements.size - 1)
            }
        }
        return null
    }

    /**
     * True si [ref] es una figura que RECIBE una ligadura: el elemento anterior adyacente
     * es una nota/acorde con [Note.tieToNext] / [Chord.tieToNext] activado.
     */
    fun isTieStop(score: Score, ref: ElementRef): Boolean {
        val prevRef = prevNoteRef(score, ref) ?: return false
        return when (val el = elementAt(score, prevRef)) {
            is Note -> el.tieToNext
            is Chord -> el.tieToNext
            else -> false
        }
    }

    // ---- Acordes ----

    /** Añade [pitch] al acorde de [ref]; si era una nota sola, la convierte en acorde. */
    fun addChordTone(score: Score, ref: ElementRef, pitch: Pitch): Pair<Score, ElementRef?> =
        updateElement(score, ref) { el ->
            when (el) {
                is Note -> Chord(
                    el.duration,
                    (listOf(el.pitch, pitch)).sortedBy { it.diatonic },
                    el.tieToNext, el.slurStart, el.slurStop, el.marks
                )
                is Chord -> el.copy(
                    pitches = (el.pitches + pitch)
                        .distinctBy { it.diatonic }
                        .sortedBy { it.diatonic }
                )
                is Rest -> el
            }
        }

    /** Quita la voz [index] del acorde; si queda una sola nota, vuelve a ser nota. */
    fun removeChordTone(score: Score, ref: ElementRef, index: Int): Pair<Score, ElementRef?> =
        updateElement(score, ref) { el ->
            when (el) {
                is Chord -> {
                    val remaining = el.pitches.filterIndexed { i, _ -> i != index }
                    when (remaining.size) {
                        0 -> null
                        1 -> Note(el.duration, remaining[0], el.tieToNext, el.slurStart, el.slurStop, el.marks)
                        else -> el.copy(pitches = remaining)
                    }
                }
                else -> el
            }
        }
}

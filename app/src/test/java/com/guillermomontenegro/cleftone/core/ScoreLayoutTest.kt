package com.guillermomontenegro.cleftone.core

import com.guillermomontenegro.cleftone.core.engrave.Prim
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayoutEngine
import com.guillermomontenegro.cleftone.core.io.Samples
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.ElementRef
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Pitch
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreLayoutTest {

    private fun layout(score: Score, width: Float = 34f) =
        ScoreLayoutEngine.layout(
            score,
            ScoreLayoutEngine.Params(pageWidth = width, showHeader = true)
        )

    @Test
    fun layout_covers_all_measures_and_notes() {
        val score = Samples.score("oda")!!
        val lay = layout(score)
        assertEquals(8, lay.measureBoxes.count { it.part == 0 })
        assertTrue(lay.prims.isNotEmpty())
        assertTrue(lay.prims.any { it is Prim.Text && it.text == score.title })
        assertTrue(lay.systems.isNotEmpty())

        val notes = score.parts[0].measures.flatMap { it.elements }.filterIsInstance<Note>().size
        assertTrue("Faltan zonas sensibles: ${lay.hits.size} < $notes", lay.hits.size >= notes)
        assertTrue(lay.height > 10f)

        for (m in lay.measureBoxes) {
            assertTrue(m.x0 in 0f..lay.pageWidth)
            assertTrue(m.x1 > m.x0)
            assertTrue(m.contentX1 > m.contentX0)
            assertTrue(m.x0 < m.contentX0 && m.contentX1 < m.x1)
        }
        // Barra final gruesa en el último compás
        val last = lay.measureBoxes.first { it.measureIndex == 7 }
        assertTrue(lay.prims.any { it is Prim.Rect && kotlin.math.abs(it.x - (last.x1 - 0.42f)) < 0.01f })
        // Líneas de pentagrama por sistema
        assertEquals(lay.systems.size, lay.prims.count { it is Prim.StaffLines })
    }

    @Test
    fun hit_test_finds_note_ref() {
        val score = Samples.score("escala")!!
        val lay = layout(score)
        val ref = ElementRef(0, 0, 0)
        val hit = lay.hitFor(ref)
        assertNotNull(hit)
        val found = lay.hitAt(hit!!.centerX, hit.centerY, 1.2f)
        assertNotNull(found)
        assertEquals(ref, found!!.ref)
    }

    @Test
    fun first_note_box_sits_near_staff() {
        val score = Samples.score("escala")!!
        val lay = layout(score)
        val first = lay.measureBoxes.first()
        val hit = lay.hitFor(ElementRef(0, 0, 0))!!
        // Do4 en clave de Sol queda por debajo del pentagrama (línea adicional)
        assertTrue(hit.y + hit.h > first.staffTop + ScoreLayoutEngine.STAFF_HEIGHT)
        assertTrue(hit.centerX in first.contentX0..first.contentX1)
        assertTrue(hit.centerY in (first.staffTop - 2f)..(first.staffTop + ScoreLayoutEngine.STAFF_HEIGHT + 2f))
    }

    @Test
    fun narrow_page_wraps_into_more_systems() {
        val score = Samples.score("oda")!!
        val narrow = layout(score, 22f)
        val wide = layout(score, 80f)
        assertTrue("Estrecho=${narrow.systems.size} ancho=${wide.systems.size}", narrow.systems.size > wide.systems.size)
        assertEquals(8, narrow.measureBoxes.count { it.part == 0 })
        // Los sistemas no se solapan entre sí
        for (i in 1 until narrow.systems.size) {
            assertTrue(narrow.systems[i].top > narrow.systems[i - 1].bottom)
        }
    }

    @Test
    fun two_parts_share_measures_and_stack_staffs() {
        val base = ScoreOps.normalize(Score.createDefault("Dúo", 2))
        val two = base.copy(parts = base.parts + base.parts[0].copy(id = "P2", name = "Bajo", clef = Clef.BASS))
        val lay = layout(two, 34f)
        assertEquals(4, lay.measureBoxes.size)
        val groups = lay.measureBoxes.groupBy { it.measureIndex }
        assertEquals(2, groups.size)
        for ((_, boxes) in groups) {
            assertEquals(2, boxes.map { it.staffTop }.toSet().size)
            val sorted = boxes.sortedBy { it.staffTop }
            assertTrue(sorted[1].staffTop >= sorted[0].staffTop + ScoreLayoutEngine.STAFF_HEIGHT)
        }
    }

    @Test
    fun empty_score_layout_is_safe() {
        val lay = ScoreLayoutEngine.layout(Score(), ScoreLayoutEngine.Params(pageWidth = 34f))
        assertTrue(lay.prims.isEmpty())
        assertTrue(lay.measureBoxes.isEmpty())
        assertTrue(lay.height > 0f)
    }

    @Test
    fun tie_curve_is_offset_from_head_centers_and_bulges_below_low_notes() {
        var score = ScoreOps.normalize(Score.createDefault("Ties", 1))
        score = ScoreOps.putElement(score, 0, 0, 0,
            Note(Duration(NoteType.QUARTER), Pitch(Step.C, 4), tieToNext = true)).first
        score = ScoreOps.putElement(score, 0, 0, 480,
            Note(Duration(NoteType.QUARTER), Pitch(Step.E, 4))).first
        val lay = layout(score)
        val box = lay.measureBoxes.first()
        val curves = lay.prims.filterIsInstance<Prim.Curve>()
        assertEquals(1, curves.size)
        val c = curves[0]
        // Do4 (yUp=-1) y Mi4 (yUp=0) están bajo la línea central: la curva va POR ABAJO,
        // con los extremos desplazados 0.42 del centro de la cabeza (no sobre su eje).
        assertEquals(box.staffTop + 5f + 0.42f, c.y1, 0.01f)
        assertEquals(box.staffTop + 4f + 0.42f, c.y2, 0.01f)
        assertTrue(c.cy1 > c.y1 + 0.3f)
        assertTrue(c.cy2 > c.y2 + 0.3f)
        // Extremos fuera de la cabeza: a la derecha de la primera y a la izquierda de la segunda.
        assertEquals(box.contentX0 + 1.18f + 0.12f, c.x1, 0.01f)
        val targetX = box.contentX0 + 480f / 1920f * (box.contentX1 - box.contentX0)
        assertEquals(targetX - 0.12f, c.x2, 0.01f)
    }

    @Test
    fun chord_tie_draws_one_curve_per_common_pitch() {
        var score = ScoreOps.normalize(Score.createDefault("Ties", 1))
        score = ScoreOps.putElement(score, 0, 0, 0,
            Chord(Duration(NoteType.QUARTER),
                listOf(Pitch(Step.C, 4), Pitch(Step.E, 4), Pitch(Step.G, 4)),
                tieToNext = true)).first
        score = ScoreOps.putElement(score, 0, 0, 480,
            Chord(Duration(NoteType.QUARTER),
                listOf(Pitch(Step.E, 4), Pitch(Step.G, 4), Pitch(Step.B, 4)))).first
        val lay = layout(score)
        val box = lay.measureBoxes.first()
        val curves = lay.prims.filterIsInstance<Prim.Curve>()
        // Alturas comunes Mi4 (yUp=0) y Sol4 (yUp=1): dos curvas, no solo la más aguda.
        assertEquals(2, curves.size)
        val starts = curves.map { it.y1 }.sorted()
        assertEquals(box.staffTop + 3f + 0.42f, starts[0], 0.01f)
        assertEquals(box.staffTop + 4f + 0.42f, starts[1], 0.01f)
    }

    @Test
    fun tie_across_a_barline_in_the_same_system_is_a_single_curve() {
        var score = ScoreOps.normalize(Score.createDefault("Ties", 2))
        score = ScoreOps.putElement(score, 0, 0, 0,
            Note(Duration(NoteType.HALF), Pitch(Step.C, 4))).first
        score = ScoreOps.putElement(score, 0, 0, 960,
            Note(Duration(NoteType.HALF), Pitch(Step.C, 4), tieToNext = true)).first
        score = ScoreOps.putElement(score, 0, 1, 0,
            Note(Duration(NoteType.HALF), Pitch(Step.C, 4))).first
        val lay = layout(score, 80f)
        assertEquals(1, lay.systems.size)
        val curves = lay.prims.filterIsInstance<Prim.Curve>()
        assertEquals(1, curves.size)
        val box0 = lay.measureBoxes.first { it.measureIndex == 0 }
        val box1 = lay.measureBoxes.first { it.measureIndex == 1 }
        assertTrue(curves[0].x1 in box0.contentX0..box0.contentX1)
        // El ancla destino queda 0.12 a la izquierda de la cabeza (en contentX0).
        assertTrue(curves[0].x2 >= box1.contentX0 - 0.13f && curves[0].x2 < box1.contentX0 + 1f)
        assertTrue("La curva debe cruzar la barra", curves[0].x2 > box0.x1)
    }

    @Test
    fun tie_across_a_system_break_draws_two_stubs_inside_the_bars() {
        var score = ScoreOps.normalize(Score.createDefault("Ties", 8))
        for (mi in 0 until 8) {
            score = ScoreOps.putElement(score, 0, mi, 0,
                Note(Duration(NoteType.WHOLE), Pitch(Step.C, 4),
                    tieToNext = mi == 4)).first
        }
        val lay = layout(score, 34f)
        assertTrue("Se esperaban varios sistemas: ${lay.systems.size}", lay.systems.size >= 2)
        val box4 = lay.measureBoxes.first { it.measureIndex == 4 }
        val box5 = lay.measureBoxes.first { it.measureIndex == 5 }
        assertTrue(box4.staffTop != box5.staffTop)
        val curves = lay.prims.filterIsInstance<Prim.Curve>()
        assertEquals(2, curves.size)
        // Cada media queda DENTRO de su compás, junto a la barra (nunca fuera del sistema).
        val first = curves.first { it.x1 in box4.x0..box4.x1 }
        val second = curves.first { it.x2 in box5.x0..box5.x1 }
        assertTrue(first.x2 <= box4.x1 + 0.01f)
        assertTrue(second.x1 >= box5.x0 - 0.01f)
    }

    @Test
    fun measure_lookup_for_pencil() {
        val score = Samples.score("escala")!!
        val lay = layout(score)
        val box = lay.measureBoxes.first { it.measureIndex == 0 }
        val found = lay.measureAt(0, (box.contentX0 + box.contentX1) / 2f, box.staffTop + 2f)
        assertNotNull(found)
        assertEquals(0, found!!.measureIndex)
        // Lejos por debajo del pentagrama sigue resolviendo el pentagrama más cercano
        val below = lay.measureAt(0, (box.contentX0 + box.contentX1) / 2f, box.staffTop + 40f)
        assertNotNull(below)
    }
}

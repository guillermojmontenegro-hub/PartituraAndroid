package com.example.mispartiturasb.core

import com.example.mispartiturasb.core.engrave.Prim
import com.example.mispartiturasb.core.engrave.ScoreLayoutEngine
import com.example.mispartiturasb.core.io.Samples
import com.example.mispartiturasb.core.model.Clef
import com.example.mispartiturasb.core.model.ElementRef
import com.example.mispartiturasb.core.model.Note
import com.example.mispartiturasb.core.model.Score
import com.example.mispartiturasb.core.model.ScoreOps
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

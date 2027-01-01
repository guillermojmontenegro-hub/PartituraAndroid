package com.guillermomontenegro.cleftone.ui.editor

import android.graphics.Paint
import android.graphics.Rect
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.guillermomontenegro.cleftone.R
import com.guillermomontenegro.cleftone.core.engrave.GlyphMetrics
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.ScoreMark
import com.guillermomontenegro.cleftone.render.ScoreRenderer
import com.guillermomontenegro.cleftone.ui.components.ControlRow

/** Bravura usa la línea del pentagrama como origen, no la línea base del texto. */
@Composable
private fun MusicKey(
    glyph: Char, label: String, active: Boolean, enabled: Boolean = true, onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(12.dp)
    val context = LocalContext.current
    val paint = remember(context) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = ScoreRenderer.loadTypeface(context) }
    }
    val symbol = glyph.toString()
    val bounds = remember { Rect() }
    val ink = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        active -> colors.onPrimary
        else -> colors.onSurface
    }
    Surface(
        modifier = Modifier.clip(shape).selectable(active, enabled, Role.Button, onClick = onClick),
        color = if (active && enabled) colors.primary else colors.surfaceContainerHigh,
        contentColor = ink,
        shape = shape
    ) {
        Column(
            Modifier.widthIn(min = 60.dp).padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Canvas(Modifier.size(32.dp)) {
                paint.color = ink.toArgb()
                paint.textSize = size.height * 1.25f
                paint.getTextBounds(symbol, 0, symbol.length, bounds)
                val extent = maxOf(bounds.width(), bounds.height())
                if (extent > size.height - 2.dp.toPx()) {
                    paint.textSize *= (size.height - 2.dp.toPx()) / extent
                    paint.getTextBounds(symbol, 0, symbol.length, bounds)
                }
                drawContext.canvas.nativeCanvas.drawText(
                    symbol, center.x - bounds.exactCenterX(), center.y - bounds.exactCenterY(), paint
                )
            }
            Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
    }
}

@Composable
internal fun MarkTools(active: Set<ScoreMark>, onMark: (ScoreMark) -> Unit) {
    ControlRow {
        ScoreMark.entries.forEach { mark ->
            MusicKey(GlyphMetrics.mark(mark).codepoint, stringResource(mark.labelRes), mark in active) { onMark(mark) }
        }
    }
}

@Composable
internal fun FigureTools(rest: Boolean, current: NoteType, ticks: Int, choose: (NoteType) -> Unit) {
    ControlRow {
        for (type in NoteType.entries) {
            val glyph = when (type) {
                NoteType.BREVE -> continue
                NoteType.WHOLE -> if (rest) '\uE4E3' else '\uE1D2'
                NoteType.HALF -> if (rest) '\uE4E4' else '\uE1D3'
                NoteType.QUARTER -> if (rest) '\uE4E5' else '\uE1D5'
                NoteType.EIGHTH -> if (rest) '\uE4E6' else '\uE1D7'
                NoteType.SIXTEENTH -> if (rest) '\uE4E7' else '\uE1D9'
                NoteType.THIRTY_SECOND -> if (rest) '\uE4E8' else '\uE1DB'
            }
            MusicKey(glyph, stringResource(type.labelRes), current == type, type.baseTicks <= ticks) { choose(type) }
        }
    }
}

@Composable
internal fun AccidentalTools(current: Int?, choose: (Int) -> Unit) {
    ControlRow {
        listOf(
            GlyphMetrics.ACC_DOUBLE_FLAT to R.string.accidental_double_flat,
            GlyphMetrics.ACC_FLAT to R.string.accidental_flat,
            GlyphMetrics.ACC_NATURAL to R.string.accidental_natural,
            GlyphMetrics.ACC_SHARP to R.string.accidental_sharp,
            GlyphMetrics.ACC_DOUBLE_SHARP to R.string.accidental_double_sharp
        ).forEachIndexed { i, (glyph, labelRes) ->
            MusicKey(glyph.codepoint, stringResource(labelRes), current == i - 2) { choose(i - 2) }
        }
    }
}

package com.guillermomontenegro.cleftone.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.guillermomontenegro.cleftone.R
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.playback.ScorePianoPlayer

/**
 * Control flotante de reproducción: botón play/pausa y campo de tempo (BPM).
 * Suena la partitura con piano sintetizado; la pausa conserva la posición.
 */
@Composable
fun PlaybackControl(
    score: Score,
    modifier: Modifier = Modifier
) {
    val player = remember { ScorePianoPlayer() }
    var tempoText by remember { mutableStateOf("100") }

    LaunchedEffect(score) { player.updateScore(score) }
    DisposableEffect(player) {
        onDispose { player.release() }
    }

    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        color = scheme.surfaceContainerHigh.copy(alpha = 0.96f),
        shadowElevation = 6.dp,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            FilledIconButton(
                onClick = { player.toggle() },
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    imageVector = if (player.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = stringResource(
                        if (player.isPlaying) R.string.playback_pause else R.string.playback_play
                    ),
                    modifier = Modifier.size(26.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = "♩ =",
                style = MaterialTheme.typography.titleMedium,
                color = scheme.onSurfaceVariant
            )
            Spacer(Modifier.width(6.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = scheme.surfaceVariant,
                border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.8f))
            ) {
                BasicTextField(
                    value = tempoText,
                    onValueChange = { raw ->
                        val digits = raw.filter { it.isDigit() }.take(3)
                        tempoText = digits
                        val parsed = digits.toIntOrNull()
                        if (parsed != null && parsed in 20..300) player.setTempo(parsed.toFloat())
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        color = scheme.onSurface,
                        textAlign = TextAlign.Center
                    ),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = Modifier
                        .width(44.dp)
                        .padding(vertical = 6.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.playback_tempo_unit),
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

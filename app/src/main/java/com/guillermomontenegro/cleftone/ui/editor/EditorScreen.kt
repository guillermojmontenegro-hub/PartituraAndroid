package com.guillermomontenegro.cleftone.ui.editor

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Piano
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.ZoomIn
import androidx.compose.material.icons.filled.ZoomOut
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.guillermomontenegro.cleftone.R
import com.guillermomontenegro.cleftone.core.engrave.MeasureBox
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayout
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayoutEngine
import com.guillermomontenegro.cleftone.core.handwriting.InkInterpreter
import com.guillermomontenegro.cleftone.core.handwriting.Stroke
import com.guillermomontenegro.cleftone.core.handwriting.StrokeGrouper
import com.guillermomontenegro.cleftone.core.io.ScoreCodecs
import com.guillermomontenegro.cleftone.core.io.ScoreFormat
import com.guillermomontenegro.cleftone.core.model.Chord
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.Duration
import com.guillermomontenegro.cleftone.core.model.ElementRef
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.Note
import com.guillermomontenegro.cleftone.core.model.NoteType
import com.guillermomontenegro.cleftone.core.model.Rest
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreElement
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.ScorePosition
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.core.model.effectiveAttributes
import com.guillermomontenegro.cleftone.data.ScoreStore
import com.guillermomontenegro.cleftone.render.ScoreImageExporter
import com.guillermomontenegro.cleftone.ui.components.ActionPill
import com.guillermomontenegro.cleftone.ui.components.AnnotationsExportDialog
import com.guillermomontenegro.cleftone.ui.components.ControlRow
import com.guillermomontenegro.cleftone.ui.components.ConsoleLabel
import com.guillermomontenegro.cleftone.ui.components.IconAction
import com.guillermomontenegro.cleftone.ui.components.PlaybackControl
import com.guillermomontenegro.cleftone.ui.i18n.ResourceUserStrings
import com.guillermomontenegro.cleftone.ui.i18n.keyLabel
import com.guillermomontenegro.cleftone.ui.i18n.pitchLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val EDITOR_BASE_SS_DP = 10.5f

private class PendingExport(val name: String, val bytes: ByteArray)

private val KEY_OPTIONS: List<Int> = listOf(
    0, 1, 2, 3, 4, 5, 6, 7, -1, -2, -3, -4, -5, -6, -7
)

private val TIME_OPTIONS = listOf(
    TimeSignature(4, 4), TimeSignature(3, 4), TimeSignature(2, 4),
    TimeSignature(6, 8), TimeSignature(2, 2), TimeSignature(3, 8)
)

// T upletes ofrecidos: sus residuos (v/3, v/5) son siempre representables
// como silencios. 9:8 se omite: dejaría residuos no representables en el
// modelo de ticks (p. ej. 14 ticks sobre una semicorchea).
private val TUPLET_OPTIONS = listOf(3 to 2, 5 to 4, 6 to 4)

private val CLEF_OPTIONS = listOf(Clef.TREBLE, Clef.BASS, Clef.ALTO, Clef.TENOR)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    savedId: String,
    initialScore: Score,
    store: ScoreStore,
    onExit: (Score) -> Unit
) {
    val context = LocalContext.current
    val strings = remember(context) { ResourceUserStrings(context.resources) }
    val state = remember(savedId) { EditorState(initialScore, strings) }
    val scope = rememberCoroutineScope()

    // --- Autoguardado (con un pequeño retardo para no escribir en cada pulsación)
    LaunchedEffect(savedId) {
        snapshotFlow { state.score }.collectLatest { sc ->
            delay(500)
            withContext(Dispatchers.IO) { runCatching { store.save(savedId, sc) } }
        }
    }

    // --- Aviso emergente que se desvanece
    LaunchedEffect(state.message) {
        val m = state.message
        if (m != null) {
            delay(3200)
            if (state.message == m) state.message = null
        }
    }

    var menuOpen by remember { mutableStateOf(false) }
    var showExport by remember { mutableStateOf(false) }
    var showDetails by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }
    var showPencilHelp by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }
    var pendingExport by remember { mutableStateOf<PendingExport?>(null) }
    var annotationsPrompt by remember { mutableStateOf<ScoreFormat?>(null) }

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val pe = pendingExport
        pendingExport = null
        if (uri != null && pe != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(pe.bytes) } ?: error("sin salida")
            }.isSuccess
            state.message = if (ok) strings.text(R.string.editor_exported, pe.name) else strings.text(R.string.editor_write_error)
        }
    }

    fun startExport(format: ScoreFormat, includeAnnotations: Boolean = false) {
        if (exporting) return
        exporting = true
        state.message = strings.text(R.string.editor_preparing, strings.formatName(format))
        val snapshot = state.score
        scope.launch {
            val annotations = if (includeAnnotations && format.isRaster) {
                runCatching { store.loadNotes(savedId) }.getOrDefault(emptyList())
            } else emptyList()
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    if (format.isRaster) {
                        if (format == ScoreFormat.PDF) ScoreImageExporter.exportPdf(snapshot, context, annotations)
                        else ScoreImageExporter.exportPng(snapshot, context, annotations = annotations)
                    } else {
                        ScoreCodecs.encode(snapshot, format, strings)
                    }
                }
            }
            exporting = false
            result.onSuccess { bytes ->
                val name = "${safeFileName(snapshot.title)}.${format.extension}"
                pendingExport = PendingExport(name, bytes)
                showExport = false
                runCatching { createLauncher.launch(name) }.onFailure { e ->
                    pendingExport = null
                    state.message = strings.text(R.string.editor_picker_error, e.message.orEmpty())
                }
            }.onFailure { e ->
                state.message = strings.text(R.string.editor_export_error, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    // --- Tinta pendiente del lápiz (se agrupa durante un instante antes de reconocer)
    var pendingStrokes by remember { mutableStateOf<List<Stroke>>(emptyList()) }
    val layoutHolder = remember { arrayOfNulls<ScoreLayout>(1) }

    fun flushInk() {
        if (pendingStrokes.isEmpty()) return
        val strokes = pendingStrokes
        pendingStrokes = emptyList()
        layoutHolder[0]?.let { commitInk(strokes, it, state, strings) }
    }

    LaunchedEffect(pendingStrokes) {
        if (pendingStrokes.isEmpty()) return@LaunchedEffect
        delay(1200)
        flushInk()
    }

    fun finishEditing() {
        flushInk()
        onExit(state.score)
    }
    BackHandler { finishEditing() }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            EditorTopBar(
                state = state,
                onExit = ::finishEditing,
                hasInk = pendingStrokes.isNotEmpty(),
                onUndo = {
                    if (pendingStrokes.isNotEmpty()) pendingStrokes = pendingStrokes.dropLast(1)
                    else state.undo()
                },
                menuOpen = menuOpen,
                onMenuOpenChange = {
                    if (it) flushInk()
                    menuOpen = it
                },
                onExport = { showExport = true },
                onDetails = { showDetails = true },
                onSettings = { showSettings = true }
            )
        },
        bottomBar = {
            when (state.mode) {
                EditorMode.EDIT -> BoxWithConstraints {
                    Box(Modifier.heightIn(max = maxHeight * 0.46f)) { EditConsole(state) }
                }
                EditorMode.PENCIL -> PencilBar(state, pendingStrokes.isNotEmpty(), ::flushInk) {
                    showPencilHelp = true
                }
                EditorMode.READ -> Unit
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val widthDp = maxWidth.value
                val ssDp = EDITOR_BASE_SS_DP * state.zoom
                val pageWidthSs = (widthDp / ssDp).coerceAtLeast(14f)
                val layout = remember(state.score, pageWidthSs) {
                    ScoreLayoutEngine.layout(
                        score = state.score,
                        params = ScoreLayoutEngine.Params(
                            pageWidth = pageWidthSs,
                            showHeader = true,
                            topPadding = 1.2f,
                            leftMargin = 0.9f,
                            rightMargin = 0.9f,
                            staffGap = 6.8f,
                            systemGap = 6.4f,
                            minMeasureContent = 8f
                        )
                    )
                }
                layoutHolder[0] = layout

                ScorePaper(
                    layout = layout,
                    ssDp = ssDp,
                    selected = state.selected,
                    inkStrokes = pendingStrokes,
                    mode = state.mode,
                    stamping = state.mode == EditorMode.PENCIL && (state.pencilMark != null || state.pencilSpan != null),
                    onTapAt = { x, y ->
                        val hit = layout.hitAt(x, y, 1.6f)
                        val stamp = state.pencilMark
                        if (state.mode == EditorMode.PENCIL && state.pencilSpan != null) {
                            if (state.pencilSpan?.needsNote == true) {
                                val ref = hit?.takeIf { it.draggable }?.ref
                                val measure = ref?.let { state.score.parts[it.part].measures[it.measure] }
                                val event = if (ref != null && measure != null) ScoreOps.timeline(measure).getOrNull(ref.index) else null
                                if (ref == null || event == null) state.message = strings.text(R.string.editor_tap_note_chord)
                                else state.placePencilEndpoint(PencilEndpoint(ref.part, ScorePosition(ref.measure, event.start), ref))
                            } else {
                                val box = layout.measureAtNearest(x, y)
                                if (box == null || x !in box.x0..box.x1 || y !in box.staffTop - 2f..box.staffTop + 6f) {
                                    state.message = strings.text(R.string.editor_tap_measure_dynamic)
                                } else state.placePencilEndpoint(PencilEndpoint(
                                    box.part, ScorePosition(box.measureIndex, InkInterpreter.tickAt(x, box))
                                ))
                            }
                        } else if (state.mode == EditorMode.PENCIL && stamp != null) {
                            if (hit?.draggable == true) state.toggleMark(stamp, hit.ref)
                            else state.message = strings.text(R.string.editor_tap_note_chord_alt)
                        } else if (hit != null) {
                            state.select(hit.ref)
                        } else {
                            // Tocar un hueco del pentagrama inserta la figura elegida en esa posición.
                            val box = layout.measureAtNearest(x, y)
                            val onStaff = box != null &&
                                x >= box.x0 && x <= box.x1 &&
                                y >= box.staffTop - 2.2f && y <= box.staffTop + 6.2f
                            if (box != null && onStaff) state.insertAt(box, x, y)
                            else state.select(null)
                        }
                    },
                    onStrokeFinished = { stroke ->
                        pendingStrokes = pendingStrokes + stroke
                    },
                    onNoteDrag = { drag ->
                        state.dragMove(drag.box, drag.ref, drag.downY, drag.upX, drag.upY)
                    },
                    modifier = Modifier.fillMaxSize().padding(top = 64.dp)
                )
            }

            // --- Selector de modo flotante (ahorra barra dedicada)
            ModeSwitch(
                mode = state.mode,
                onSelect = {
                    if (it != state.mode) {
                        flushInk()
                        state.pencilMark = null
                        state.choosePencilSpan(null)
                    }
                    state.mode = it
                },
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
            )

            // Reproducción con piano: play/pausa y tempo
            PlaybackControl(
                score = state.score,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
            )

            // Aviso de reconocimiento / exportación
            state.message?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(start = 12.dp, end = 12.dp, bottom = 76.dp)
                ) {
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }

    // ------------------------------------------------------------------ diálogos

    if (showExport) {
        AlertDialog(
            onDismissRequest = { if (!exporting) showExport = false },
            title = { Text(stringResource(R.string.editor_export_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (exporting) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.editor_generating))
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    ScoreFormat.entries.filter { it.canExport }.forEach { format ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !exporting) {
                                    if (format.isRaster) annotationsPrompt = format
                                    else startExport(format)
                                }
                                .padding(horizontal = 8.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = formatIcon(format),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "${stringResource(format.labelRes)} (.${format.extension})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = formatHint(format),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExport = false }, enabled = !exporting) { Text(stringResource(R.string.common_close)) }
            }
        )
    }

    annotationsPrompt?.let { format ->
        AnnotationsExportDialog(
            onDismiss = { annotationsPrompt = null },
            onChoose = { include ->
                annotationsPrompt = null
                startExport(format, includeAnnotations = include)
            }
        )
    }

    if (showDetails) {
        var titleText by remember { mutableStateOf(state.score.title) }
        var composerText by remember { mutableStateOf(state.score.composer) }
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text(stringResource(R.string.editor_details_title)) },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = titleText,
                        onValueChange = { titleText = it },
                        label = { Text(stringResource(R.string.common_title)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = composerText,
                        onValueChange = { composerText = it },
                        label = { Text(stringResource(R.string.common_composer)) },
                        placeholder = { Text(stringResource(R.string.editor_composer_placeholder)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        stringResource(R.string.editor_composer_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    state.setMetadata(titleText, composerText)
                    showDetails = false
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = {
                TextButton(onClick = { showDetails = false }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    if (showSettings) {
        val selMeasure = state.selectedMeasureIndex()
        var atSelection by remember { mutableStateOf(selMeasure != null) }
        val target = if (atSelection && selMeasure != null) selMeasure else 0
        val firstAttrs = state.score.parts.firstOrNull()?.effectiveAttributes()?.getOrNull(target)
        val curTime = firstAttrs?.timeSignature ?: TimeSignature.COMMON
        val curKey = firstAttrs?.keySignature ?: KeySignature(0)
        val curClef = state.score.parts.firstOrNull()?.let { p ->
            p.effectiveAttributes().firstOrNull()?.clef
        } ?: Clef.TREBLE
        AlertDialog(
            onDismissRequest = { showSettings = false },
            title = { Text(stringResource(R.string.editor_settings_title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !atSelection,
                            onClick = { atSelection = false },
                            label = { Text(stringResource(R.string.editor_since_start)) }
                        )
                        FilterChip(
                            selected = atSelection && selMeasure != null,
                            enabled = selMeasure != null,
                            onClick = { atSelection = true },
                            label = {
                                Text(
                                    if (selMeasure != null) stringResource(R.string.editor_measure_n, selMeasure + 1)
                                    else stringResource(R.string.editor_measure_selection)
                                )
                            }
                        )
                    }
                    ConsoleLabel(stringResource(R.string.editor_measure_from, target + 1))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        TIME_OPTIONS.forEach { ts ->
                            FilterChip(
                                selected = curTime == ts,
                                onClick = { state.setTimeAt(target, ts) },
                                label = { Text(ts.label) }
                            )
                        }
                    }
                    ConsoleLabel(stringResource(R.string.editor_key_from, target + 1))
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        KEY_OPTIONS.forEach { fifths ->
                            FilterChip(
                                selected = curKey.fifths == fifths,
                                onClick = { state.setKeyAt(target, KeySignature(fifths)) },
                                label = { Text(keyLabel(fifths)) }
                            )
                        }
                    }
                    ConsoleLabel(stringResource(R.string.editor_clef_from))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CLEF_OPTIONS.forEach { clef ->
                            FilterChip(
                                selected = curClef == clef,
                                onClick = { state.setClef(clef) },
                                label = { Text(stringResource(clef.labelRes)) }
                            )
                        }
                    }
                    Text(
                        stringResource(R.string.editor_time_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text(stringResource(R.string.common_done)) } }
        )
    }

    if (showPencilHelp) {
        AlertDialog(
            onDismissRequest = { showPencilHelp = false },
            title = { Text(stringResource(R.string.editor_pencil_help_title)) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        stringResource(R.string.editor_pencil_help_body),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showPencilHelp = false }) { Text(stringResource(R.string.common_understood)) } }
        )
    }
}

// ---------------------------------------------------------------------- barra superior

@Composable
private fun EditorTopBar(
    state: EditorState,
    onExit: () -> Unit,
    hasInk: Boolean,
    onUndo: () -> Unit,
    menuOpen: Boolean,
    onMenuOpenChange: (Boolean) -> Unit,
    onExport: () -> Unit,
    onDetails: () -> Unit,
    onSettings: () -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconAction(
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                contentDescription = stringResource(R.string.editor_exit),
                onClick = onExit,
                container = MaterialTheme.colorScheme.surfaceContainerHigh
            )
            Column(modifier = Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Text(
                    text = state.score.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val measuresText = stringResource(R.string.editor_measure_count, state.measureCount())
                Text(
                    text = buildString {
                        append(measuresText)
                        if (state.score.composer.isNotBlank()) append(" · ${state.score.composer}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconAction(Icons.AutoMirrored.Outlined.Undo,
                if (hasInk) stringResource(R.string.editor_undo_ink) else stringResource(R.string.editor_undo),
                onUndo, enabled = hasInk || state.canUndo)
            IconAction(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.editor_redo), { state.redo() }, enabled = !hasInk && state.canRedo)
            Box {
                IconAction(Icons.Default.MoreVert, stringResource(R.string.editor_more), { onMenuOpenChange(true) })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenuOpenChange(false) }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_menu_export)) },
                        leadingIcon = { Icon(Icons.Default.Description, null) },
                        onClick = { onMenuOpenChange(false); onExport() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_menu_details)) },
                        leadingIcon = { Icon(Icons.Default.Info, null) },
                        onClick = { onMenuOpenChange(false); onDetails() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_menu_settings)) },
                        leadingIcon = { Icon(Icons.Default.Tune, null) },
                        onClick = { onMenuOpenChange(false); onSettings() }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_menu_add_measure)) },
                        leadingIcon = { Icon(Icons.Default.Add, null) },
                        onClick = { onMenuOpenChange(false); state.addMeasure() }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_menu_remove_measure)) },
                        leadingIcon = { Icon(Icons.Default.Remove, null) },
                        onClick = { onMenuOpenChange(false); state.removeLastMeasure() }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_zoom_in)) },
                        leadingIcon = { Icon(Icons.Default.ZoomIn, null) },
                        onClick = { onMenuOpenChange(false); state.changeZoom(state.zoom + 0.15f) }
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_zoom_out)) },
                        leadingIcon = { Icon(Icons.Default.ZoomOut, null) },
                        onClick = { onMenuOpenChange(false); state.changeZoom(state.zoom - 0.15f) }
                    )
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- selector de modo

@Composable
private fun ModeSwitch(
    mode: EditorMode,
    onSelect: (EditorMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        color = scheme.surfaceContainerHigh.copy(alpha = 0.96f),
        shadowElevation = 3.dp,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.55f))
    ) {
        Row(
            modifier = Modifier.padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            listOf(EditorMode.EDIT, EditorMode.PENCIL).forEach { m ->
                val selected = m == mode
                val shape = RoundedCornerShape(20.dp)
                Surface(
                    shape = shape,
                    color = if (selected) scheme.primary else Color.Transparent,
                    contentColor = if (selected) scheme.onPrimary else scheme.onSurfaceVariant,
                    modifier = Modifier
                        .clip(shape)
                        .clickable { onSelect(m) }
                ) {
                    Row(
                        modifier = Modifier.heightIn(min = 48.dp).padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(m.icon, contentDescription = null, modifier = Modifier.size(17.dp))
                        Text(stringResource(m.labelRes), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------- consola de edición

/**
 * Dock inferior compacto: una sola fila de estado cuando está contraída y un
 * panel desplegable con todos los controles contextuales cuando se expande.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EditConsole(state: EditorState) {
    val scheme = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(true) }
    val el = state.currentElement()
    var inserting by remember(state.selected) { mutableStateOf(el == null) }

    // Al seleccionar una figura, la consola se despliega con sus controles.
    LaunchedEffect(state.selected) {
        if (state.selected != null) expanded = true
    }

    Surface(
        color = scheme.surfaceContainerLow,
        shadowElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(modifier = Modifier.fillMaxWidth().navigationBarsPadding()) {
            // ---- fila compacta siempre visible
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 14.dp, end = 4.dp, top = 5.dp, bottom = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).clickable { expanded = !expanded }) {
                    Text(
                        text = if (el != null && !inserting) state.describeSelected() else stringResource(R.string.editor_insert_figure),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (el != null && !inserting)
                            stringResource(R.string.editor_tap_another)
                        else
                            stringResource(R.string.editor_tap_free_space),
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (el != null) {
                    ActionPill(
                        if (inserting) stringResource(R.string.editor_edit) else stringResource(R.string.editor_insert),
                        onClick = {
                            inserting = !inserting
                            expanded = true
                        }
                    )
                }
                if (el != null && !inserting) {
                    IconAction(
                        icon = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.editor_delete_figure),
                        onClick = { state.deleteSelected() },
                        tint = scheme.error
                    )
                }
                IconAction(
                    icon = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = stringResource(
                        if (expanded) R.string.editor_hide_controls else R.string.editor_show_controls
                    ),
                    onClick = { expanded = !expanded }
                )
            }

            AnimatedVisibility(visible = expanded) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (el != null && !inserting) SelectionSection(state, el)
                    else InsertSection(state)
                }
            }
        }
    }
}

/**
 * Controles de la figura seleccionada agrupados en filas fluídas: los controles
 * se envuelven en vez de esconderse tras un scroll horizontal, de modo que toda
 * la edición es visible sin desplazamientos.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SelectionSection(state: EditorState, el: ScoreElement) {
    val isRest = el is Rest
    val isPitched = el is Note || el is Chord
    val curDuration: Duration = el.duration
    val measureTicks = state.selectedMeasureTicks()
    val tieState = state.tieStateSelected()
    val canTie = state.canToggleTieSelected()

    // figura + puntillo: todo lo que cambia la duración de la figura
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        ConsoleLabel(stringResource(R.string.editor_what_is))
        FilterChip(
            selected = !isRest,
            onClick = { state.convertSelectedToNote() },
            label = { Text(stringResource(R.string.editor_note)) }
        )
        FilterChip(
            selected = isRest,
            onClick = { state.convertSelectedToRest() },
            label = { Text(stringResource(R.string.editor_rest)) }
        )
        ActionPill(
            label = if (curDuration.dots > 0) stringResource(R.string.editor_dot_n, "•".repeat(curDuration.dots)) else stringResource(R.string.editor_dot),
            onClick = { state.toggleDotSelected() },
            selected = curDuration.dots > 0
        )
    }

    FigureTools(isRest, curDuration.type, measureTicks, state::setDurationSelected)
    if (isPitched) {
        MarkTools(el.marks) { state.toggleMark(it) }
        val curAlter = when (el) {
            is Note -> el.pitch.alter
            is Chord -> el.pitches.map { it.alter }.distinct().singleOrNull()
            is Rest -> null
        }
        AccidentalTools(curAlter, state::setAlterSelected)
        // altura: alteraciones, desplazamiento y ligadura
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            ConsoleLabel(stringResource(R.string.editor_pitch))
            ActionPill(stringResource(R.string.editor_up), onClick = { state.transposeSelected(1) })
            ActionPill(stringResource(R.string.editor_down), onClick = { state.transposeSelected(-1) })
            ActionPill(stringResource(R.string.editor_octave_up), onClick = { state.transposeSelected(7) })
            ActionPill(stringResource(R.string.editor_octave_down), onClick = { state.transposeSelected(-7) })
            ConsoleLabel(stringResource(R.string.editor_tie_label))
            ActionPill(
                label = stringResource(
                    when (tieState) {
                        TieState.NONE -> R.string.editor_tie_next
                        TieState.START -> R.string.editor_tie_start
                        TieState.STOP -> R.string.editor_tie_stop
                        TieState.BOTH -> R.string.editor_tie_both
                    }
                ),
                onClick = { state.toggleTieSelected() },
                enabled = canTie || tieState != TieState.NONE,
                selected = tieState != TieState.NONE
            )
        }

        // acordes
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            itemVerticalAlignment = Alignment.CenterVertically
        ) {
            ConsoleLabel(stringResource(R.string.editor_chord_label))
            when (el) {
                is Note -> ActionPill(
                    label = stringResource(R.string.editor_add_third),
                    onClick = { state.addChordToneSelected() }
                )
                is Chord -> {
                    el.pitches.forEachIndexed { index, pitch ->
                        ActionPill(
                            label = pitchLabel(pitch),
                            onClick = { state.removeChordToneSelected(index) }
                        )
                    }
                    ActionPill(
                        label = stringResource(R.string.editor_add_voice),
                        onClick = { state.addChordToneSelected() },
                        selected = true
                    )
                }
                is Rest -> Unit
            }
        }
    }

    // Grupos de valoración especial
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        ConsoleLabel(stringResource(R.string.editor_tuplet_label))
        TUPLET_OPTIONS.forEach { (actual, normal) ->
            val selected = curDuration.actualNotes == actual && curDuration.normalNotes == normal
            ActionPill(
                label = "$actual:$normal",
                onClick = { state.setTupletSelected(actual, normal) },
                selected = selected
            )
        }
        if (curDuration.isTuplet) {
            ActionPill(label = stringResource(R.string.editor_remove), onClick = { state.clearTupletSelected() })
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun InsertSection(state: EditorState) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = !state.newIsRest,
            onClick = { state.newIsRest = false },
            label = { Text(stringResource(R.string.editor_note)) }
        )
        FilterChip(
            selected = state.newIsRest,
            onClick = { state.newIsRest = true },
            label = { Text(stringResource(R.string.editor_rest)) }
        )
        ActionPill(
            label = if (state.newDots > 0) stringResource(R.string.editor_dot_n, "•".repeat(state.newDots)) else stringResource(R.string.editor_dot),
            onClick = { state.toggleNewDot() },
            selected = state.newDots > 0
        )
    }
    FigureTools(state.newIsRest, state.newFigureType, Int.MAX_VALUE, state::chooseNewFigureType)
}

// ---------------------------------------------------------------------- barra del lápiz

@Composable
private fun PencilBar(state: EditorState, hasInk: Boolean, flushInk: () -> Unit, onHelp: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    var alterations by remember { mutableStateOf(false) }
    Surface(
        color = scheme.surfaceContainerLow,
        shadowElevation = 8.dp,
        shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ControlRow {
                if (hasInk) ActionPill(stringResource(R.string.common_done), onClick = flushInk, selected = true)
                ActionPill(stringResource(R.string.editor_draw), selected = state.pencilMark == null && state.pencilSpan == null && !alterations, onClick = {
                    state.pencilMark = null
                    state.choosePencilSpan(null)
                    alterations = false
                })
                ActionPill(stringResource(R.string.editor_accidental), selected = alterations, onClick = {
                    flushInk()
                    state.pencilMark = null
                    state.choosePencilSpan(null)
                    alterations = !alterations
                })
                ActionPill(stringResource(R.string.editor_help), onClick = onHelp)
            }
            if (alterations) {
                AccidentalTools(state.pendingAlter) {
                    flushInk()
                    state.pendingAlter = it
                    alterations = false
                }
            } else {
                ControlRow {
                    PencilSpan.entries.forEach { span ->
                        ActionPill(stringResource(span.labelRes), selected = state.pencilSpan == span, onClick = {
                            flushInk()
                            state.choosePencilSpan(if (state.pencilSpan == span) null else span)
                        })
                    }
                }
                MarkTools(setOfNotNull(state.pencilMark)) {
                    flushInk()
                    state.choosePencilSpan(null)
                    state.pencilMark = if (state.pencilMark == it) null else it
                }
            }
            state.pendingAlter?.let { alter ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.tertiaryContainer,
                        contentColor = scheme.onTertiaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.editor_pending_accidental, stringResource(alterLabelRes(alter))),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconAction(
                        icon = Icons.Default.Close,
                        contentDescription = stringResource(R.string.editor_cancel_pending),
                        onClick = { state.pendingAlter = null }
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Default.Brush,
                    contentDescription = null,
                    tint = scheme.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        alterations -> stringResource(R.string.editor_pick_accidental)
                        state.pencilSpan != null -> {
                            val point = stringResource(
                                if (state.pencilStart == null) R.string.editor_point_start else R.string.editor_point_end
                            )
                            val place = stringResource(
                                if (state.pencilSpan?.needsNote == true) R.string.editor_place_note else R.string.editor_place_measure
                            )
                            stringResource(R.string.editor_span_hint, stringResource(state.pencilSpan!!.labelRes), point, place)
                        }
                        state.pencilMark != null -> stringResource(
                            R.string.editor_mark_hint, stringResource(state.pencilMark!!.labelRes)
                        )
                        else -> stringResource(R.string.editor_default_hint)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

// ---------------------------------------------------------------------- utilidades

private fun alterLabelRes(alter: Int): Int = when (alter) {
    2 -> R.string.editor_alter_double_sharp
    1 -> R.string.editor_alter_sharp
    0 -> R.string.editor_alter_natural
    -1 -> R.string.editor_alter_flat
    -2 -> R.string.editor_alter_double_flat
    else -> R.string.editor_alter_none
}

private fun formatIcon(format: ScoreFormat): ImageVector = when (format) {
    ScoreFormat.PDF -> Icons.Default.PictureAsPdf
    ScoreFormat.PNG -> Icons.Default.Image
    ScoreFormat.MIDI -> Icons.Default.Piano
    else -> Icons.Default.Description
}

@Composable
private fun formatHint(format: ScoreFormat): String = stringResource(
    when (format) {
        ScoreFormat.MUSICXML -> R.string.editor_format_hint_musicxml
        ScoreFormat.MXL -> R.string.editor_format_hint_mxl
        ScoreFormat.MIDI -> R.string.editor_format_hint_midi
        ScoreFormat.ABC -> R.string.editor_format_hint_abc
        ScoreFormat.MEI -> R.string.editor_format_hint_mei
        ScoreFormat.MUSESCORE -> R.string.editor_format_hint_musescore
        ScoreFormat.LILYPOND -> R.string.editor_format_hint_lilypond
        ScoreFormat.PDF -> R.string.editor_format_hint_pdf
        ScoreFormat.PNG -> R.string.editor_format_hint_png
    }
)

private fun safeFileName(title: String): String {
    val cleaned = title.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim(' ', '.')
    return cleaned.ifBlank { "partitura" }.take(60)
}

/**
 * Reconoce un lote de trazos y los inserta en la partitura.
 * Cada grupo de trazos se ubica en la línea y el compás sobre los que fue dibujado.
 * Los arcos de ligadura se resuelven al final, cuando ya están todas las notas del lote.
 */
private fun commitInk(strokes: List<Stroke>, layout: ScoreLayout, state: EditorState, strings: ResourceUserStrings) {
    var curScore = state.score
    var pending = state.pendingAlter
    var lastRef: ElementRef? = state.selected
    val messages = ArrayList<String>()
    // Un arco libre puede cruzar barras, pero su coordenada X solo identifica
    // compases de la fila donde fue dibujado.
    val pendingTies = ArrayList<Pair<MeasureBox, Pair<Float, Float>>>()
    for (group in StrokeGrouper.group(strokes)) {
        val cx = (group.minOf { it.minX } + group.maxOf { it.maxX }) / 2f
        val cy = (group.minOf { it.minY } + group.maxOf { it.maxY }) / 2f
        val box = layout.measureAtNearest(cx, cy)
        if (box == null) {
            messages.add(strings.text(R.string.pencil_outside_measure))
            continue
        }
        val res = InkInterpreter.interpret(curScore, group, box, pending, strings)
        if (res.score != curScore) curScore = res.score
        pending = res.pendingAlter
        if (res.inserted) lastRef = res.ref
        for (tie in res.ties) pendingTies.add(box to tie)
        if (res.message.isNotBlank()) messages.add(res.message)
    }
    for ((origin, tie) in pendingTies) {
        val boxes = layout.measureBoxes.filter { it.part == origin.part && it.staffTop == origin.staffTop }
        val (ns, ref) = InkInterpreter.applyTies(curScore, boxes, tie.first, tie.second)
        if (ref != null) {
            curScore = ns
            lastRef = ref
            messages.add(strings.text(R.string.pencil_tie_added))
        } else {
            messages.add(strings.text(R.string.pencil_tie_no_figures))
        }
    }
    val msg = if (messages.isEmpty()) strings.text(R.string.pencil_not_recognized) else messages.joinToString(" · ")
    state.pencilResult(curScore, lastRef, pending, msg)
}

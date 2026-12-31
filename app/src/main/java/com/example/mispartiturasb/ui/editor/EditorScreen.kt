package com.example.mispartiturasb.ui.editor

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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.mispartiturasb.core.engrave.MeasureBox
import com.example.mispartiturasb.core.engrave.ScoreLayout
import com.example.mispartiturasb.core.engrave.ScoreLayoutEngine
import com.example.mispartiturasb.core.handwriting.InkInterpreter
import com.example.mispartiturasb.core.handwriting.Stroke
import com.example.mispartiturasb.core.handwriting.StrokeGrouper
import com.example.mispartiturasb.core.io.ScoreCodecs
import com.example.mispartiturasb.core.io.ScoreFormat
import com.example.mispartiturasb.core.model.Chord
import com.example.mispartiturasb.core.model.Clef
import com.example.mispartiturasb.core.model.Duration
import com.example.mispartiturasb.core.model.ElementRef
import com.example.mispartiturasb.core.model.KeySignature
import com.example.mispartiturasb.core.model.Note
import com.example.mispartiturasb.core.model.NoteType
import com.example.mispartiturasb.core.model.Rest
import com.example.mispartiturasb.core.model.Score
import com.example.mispartiturasb.core.model.ScoreElement
import com.example.mispartiturasb.core.model.ScoreOps
import com.example.mispartiturasb.core.model.ScorePosition
import com.example.mispartiturasb.core.model.TimeSignature
import com.example.mispartiturasb.core.model.effectiveAttributes
import com.example.mispartiturasb.data.ScoreStore
import com.example.mispartiturasb.render.ScoreImageExporter
import com.example.mispartiturasb.ui.components.ActionPill
import com.example.mispartiturasb.ui.components.ControlRow
import com.example.mispartiturasb.ui.components.ConsoleLabel
import com.example.mispartiturasb.ui.components.IconAction
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val EDITOR_BASE_SS_DP = 10.5f

private class PendingExport(val name: String, val bytes: ByteArray)

private val KEY_OPTIONS: List<Pair<Int, String>> = listOf(
    0 to "Do", 1 to "Sol", 2 to "Re", 3 to "La", 4 to "Mi", 5 to "Si", 6 to "Fa♯", 7 to "Do♯",
    -1 to "Fa", -2 to "Si♭", -3 to "Mi♭", -4 to "La♭", -5 to "Re♭", -6 to "Sol♭", -7 to "Do♭"
)

private val TIME_OPTIONS = listOf(
    TimeSignature(4, 4), TimeSignature(3, 4), TimeSignature(2, 4),
    TimeSignature(6, 8), TimeSignature(2, 2), TimeSignature(3, 8)
)

// T upletes ofrecidos: sus residuos (v/3, v/5) son siempre representables
// como silencios. 9:8 se omite: dejaría residuos no representables en el
// modelo de ticks (p. ej. 14 ticks sobre una semicorchea).
private val TUPLET_OPTIONS = listOf(3 to 2, 5 to 4, 6 to 4)

private val CLEF_OPTIONS = listOf(
    Clef.TREBLE to "Sol",
    Clef.BASS to "Fa",
    Clef.ALTO to "Do alta",
    Clef.TENOR to "Do tenor"
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    savedId: String,
    initialScore: Score,
    store: ScoreStore,
    onExit: (Score) -> Unit
) {
    val context = LocalContext.current
    val state = remember(savedId) { EditorState(initialScore) }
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

    val createLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val pe = pendingExport
        pendingExport = null
        if (uri != null && pe != null) {
            val ok = runCatching {
                context.contentResolver.openOutputStream(uri)?.use { it.write(pe.bytes) } ?: error("sin salida")
            }.isSuccess
            state.message = if (ok) "Exportado: ${pe.name}" else "No se pudo escribir el archivo"
        }
    }

    fun startExport(format: ScoreFormat) {
        if (exporting) return
        exporting = true
        state.message = "Preparando ${format.label}…"
        val snapshot = state.score
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    if (format.isRaster) {
                        if (format == ScoreFormat.PDF) ScoreImageExporter.exportPdf(snapshot, context)
                        else ScoreImageExporter.exportPng(snapshot, context)
                    } else {
                        ScoreCodecs.encode(snapshot, format)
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
                    state.message = "No se pudo abrir el selector de archivos: ${e.message}"
                }
            }.onFailure { e ->
                state.message = "No se pudo exportar: ${e.message ?: e.javaClass.simpleName}"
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
        layoutHolder[0]?.let { commitInk(strokes, it, state) }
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
                                if (ref == null || event == null) state.message = "Tocá una nota o un acorde"
                                else state.placePencilEndpoint(PencilEndpoint(ref.part, ScorePosition(ref.measure, event.start), ref))
                            } else {
                                val box = layout.measureAtNearest(x, y)
                                if (box == null || x !in box.x0..box.x1 || y !in box.staffTop - 2f..box.staffTop + 6f) {
                                    state.message = "Tocá el compás donde va la dinámica"
                                } else state.placePencilEndpoint(PencilEndpoint(
                                    box.part, ScorePosition(box.measureIndex, InkInterpreter.tickAt(x, box))
                                ))
                            }
                        } else if (state.mode == EditorMode.PENCIL && stamp != null) {
                            if (hit?.draggable == true) state.toggleMark(stamp, hit.ref)
                            else state.message = "Toca una nota o un acorde"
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

            // Aviso de reconocimiento / exportación
            state.message?.let { msg ->
                Surface(
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.inverseSurface,
                    contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                    shadowElevation = 4.dp,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(12.dp)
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
            title = { Text("Exportar partitura") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    if (exporting) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text("Generando archivo…")
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    ScoreFormat.entries.filter { it.canExport }.forEach { format ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable(enabled = !exporting) { startExport(format) }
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
                                    text = "${format.label} (.${format.extension})",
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
                TextButton(onClick = { showExport = false }, enabled = !exporting) { Text("Cerrar") }
            }
        )
    }

    if (showDetails) {
        var titleText by remember { mutableStateOf(state.score.title) }
        var composerText by remember { mutableStateOf(state.score.composer) }
        AlertDialog(
            onDismissRequest = { showDetails = false },
            title = { Text("Detalles de la partitura") },
            text = {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = titleText,
                        onValueChange = { titleText = it },
                        label = { Text("Título") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = composerText,
                        onValueChange = { composerText = it },
                        label = { Text("Compositor") },
                        placeholder = { Text("Nombre del compositor") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        "El compositor aparece en la portada grabada y se exporta junto con la partitura.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    state.setMetadata(titleText, composerText)
                    showDetails = false
                }) { Text("Guardar") }
            },
            dismissButton = {
                TextButton(onClick = { showDetails = false }) { Text("Cancelar") }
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
            title = { Text("Compás, tonalidad y clave") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = !atSelection,
                            onClick = { atSelection = false },
                            label = { Text("Desde el inicio") }
                        )
                        FilterChip(
                            selected = atSelection && selMeasure != null,
                            enabled = selMeasure != null,
                            onClick = { atSelection = true },
                            label = {
                                Text(if (selMeasure != null) "Compás ${selMeasure + 1}" else "Compás (selección)")
                            }
                        )
                    }
                    ConsoleLabel("Compás (desde el compás ${target + 1})")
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
                    ConsoleLabel("Tonalidad (desde el compás ${target + 1})")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        KEY_OPTIONS.forEach { (fifths, name) ->
                            FilterChip(
                                selected = curKey.fifths == fifths,
                                onClick = { state.setKeyAt(target, KeySignature(fifths)) },
                                label = { Text(name) }
                            )
                        }
                    }
                    ConsoleLabel("Clave (desde el inicio)")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        CLEF_OPTIONS.forEach { (clef, name) ->
                            FilterChip(
                                selected = curClef == clef,
                                onClick = { state.setClef(clef) },
                                label = { Text(name) }
                            )
                        }
                    }
                    Text(
                        "Cambiar el compás reajusta los compases siguientes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showSettings = false }) { Text("Listo") } }
        )
    }

    if (showPencilHelp) {
        AlertDialog(
            onDismissRequest = { showPencilHelp = false },
            title = { Text("Cómo dibujar con el lápiz") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        "• Redonda: óvalo hueco sin plica.\n" +
                            "• Blanca: óvalo hueco con plica.\n" +
                            "• Negra: cabeza rellena con plica.\n" +
                            "• Corchea, semicorchea o fusa: añade 1, 2 o 3 banderitas en la punta de la plica.\n" +
                            "• Signos: elige uno y toca las notas para ponerlo o quitarlo. Vuelve a Dibujo para escribir.\n" +
                            "• Alteración: elige una para la próxima nota. Listo reconoce los trazos sin esperar.\n" +
                            "• Silencios: barra horizontal arriba = redonda; barra al medio = blanca; zigzag alto = negra; zigzag más bajo = corchea.\n" +
                            "• Sostenido: dos verticales paralelas. Becuadro: dos verticales desplazadas. Bemol: vertical con una lazada pequeña abajo a la derecha.\n" +
                            "• Ligadura: dibuja un arco curvo y bajo que abarque las figuras que quieres ligar (de una a tres, seguidas).\n" +
                            "• Una alteración se aplica a la siguiente nota que dibujes.\n" +
                            "• Las notas y los silencios quedan donde los dibujes. Si ya hay una figura en ese lugar, dibujá en un hueco libre.\n" +
                            "• La altura se ajusta a la línea o espacio más cercano.\n" +
                            "• Dibuja cada figura con trazos grandes y haz una pausa breve entre figuras.\n" +
                            "• Toca y arrastra una nota (aquí o en Editar) para cambiar su altura y su posición dentro del compás.\n" +
                            "• Un dedo dibuja o arrastra una nota; dos dedos desplazan la partitura.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showPencilHelp = false }) { Text("Entendido") } }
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
                contentDescription = "Salir",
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
                Text(
                    text = buildString {
                        append("${state.measureCount()} compases")
                        if (state.score.composer.isNotBlank()) append(" · ${state.score.composer}")
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconAction(Icons.AutoMirrored.Outlined.Undo, if (hasInk) "Quitar último trazo" else "Deshacer",
                onUndo, enabled = hasInk || state.canUndo)
            IconAction(Icons.AutoMirrored.Outlined.Redo, "Rehacer", { state.redo() }, enabled = !hasInk && state.canRedo)
            Box {
                IconAction(Icons.Default.MoreVert, "Más opciones", { onMenuOpenChange(true) })
                DropdownMenu(expanded = menuOpen, onDismissRequest = { onMenuOpenChange(false) }) {
                    DropdownMenuItem(
                        text = { Text("Exportar…") },
                        leadingIcon = { Icon(Icons.Default.Description, null) },
                        onClick = { onMenuOpenChange(false); onExport() }
                    )
                    DropdownMenuItem(
                        text = { Text("Detalles de la partitura…") },
                        leadingIcon = { Icon(Icons.Default.Info, null) },
                        onClick = { onMenuOpenChange(false); onDetails() }
                    )
                    DropdownMenuItem(
                        text = { Text("Compás, tonalidad y clave…") },
                        leadingIcon = { Icon(Icons.Default.Tune, null) },
                        onClick = { onMenuOpenChange(false); onSettings() }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Añadir compás") },
                        leadingIcon = { Icon(Icons.Default.Add, null) },
                        onClick = { onMenuOpenChange(false); state.addMeasure() }
                    )
                    DropdownMenuItem(
                        text = { Text("Quitar último compás") },
                        leadingIcon = { Icon(Icons.Default.Remove, null) },
                        onClick = { onMenuOpenChange(false); state.removeLastMeasure() }
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Acercar") },
                        leadingIcon = { Icon(Icons.Default.ZoomIn, null) },
                        onClick = { onMenuOpenChange(false); state.changeZoom(state.zoom + 0.15f) }
                    )
                    DropdownMenuItem(
                        text = { Text("Alejar") },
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
                        Text(m.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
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
                        text = if (el != null && !inserting) state.describeSelected() else "Insertar figura",
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (el != null && !inserting)
                            "Toca otra figura para editarla"
                        else
                            "Toca un espacio libre del pentagrama",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (el != null) {
                    ActionPill(if (inserting) "Editar" else "Insertar", onClick = {
                        inserting = !inserting
                        expanded = true
                    })
                }
                if (el != null && !inserting) {
                    IconAction(
                        icon = Icons.Default.Delete,
                        contentDescription = "Borrar figura",
                        onClick = { state.deleteSelected() },
                        tint = scheme.error
                    )
                }
                IconAction(
                    icon = if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Ocultar controles" else "Mostrar controles",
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
        ConsoleLabel("Es:")
        FilterChip(
            selected = !isRest,
            onClick = { state.convertSelectedToNote() },
            label = { Text("Nota") }
        )
        FilterChip(
            selected = isRest,
            onClick = { state.convertSelectedToRest() },
            label = { Text("Silencio") }
        )
        ActionPill(
            label = if (curDuration.dots > 0) "Puntillo (" + "•".repeat(curDuration.dots) + ")" else "Puntillo",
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
            ConsoleLabel("Altura:")
            ActionPill("Subir", onClick = { state.transposeSelected(1) })
            ActionPill("Bajar", onClick = { state.transposeSelected(-1) })
            ActionPill("+8ª", onClick = { state.transposeSelected(7) })
            ActionPill("-8ª", onClick = { state.transposeSelected(-7) })
            ConsoleLabel("Ligadura:")
            ActionPill(
                label = when (tieState) {
                    TieState.NONE -> "Siguiente →"
                    TieState.START -> "→ Ligada"
                    TieState.STOP -> "← Ligada"
                    TieState.BOTH -> "↔ Ligada"
                },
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
            ConsoleLabel("Acorde:")
            when (el) {
                is Note -> ActionPill(
                    label = "+ Agregar 3ª",
                    onClick = { state.addChordToneSelected() }
                )
                is Chord -> {
                    el.pitches.forEachIndexed { index, pitch ->
                        ActionPill(
                            label = pitch.displayName,
                            onClick = { state.removeChordToneSelected(index) }
                        )
                    }
                    ActionPill(
                        label = "+ Voz",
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
        ConsoleLabel("Grupo irregular:")
        TUPLET_OPTIONS.forEach { (actual, normal) ->
            val selected = curDuration.actualNotes == actual && curDuration.normalNotes == normal
            ActionPill(
                label = "$actual:$normal",
                onClick = { state.setTupletSelected(actual, normal) },
                selected = selected
            )
        }
        if (curDuration.isTuplet) {
            ActionPill(label = "Quitar", onClick = { state.clearTupletSelected() })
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
            label = { Text("Nota") }
        )
        FilterChip(
            selected = state.newIsRest,
            onClick = { state.newIsRest = true },
            label = { Text("Silencio") }
        )
        ActionPill(
            label = if (state.newDots > 0) "Puntillo (" + "•".repeat(state.newDots) + ")" else "Puntillo",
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
                if (hasInk) ActionPill("Listo", onClick = flushInk, selected = true)
                ActionPill("Dibujo", selected = state.pencilMark == null && state.pencilSpan == null && !alterations, onClick = {
                    state.pencilMark = null
                    state.choosePencilSpan(null)
                    alterations = false
                })
                ActionPill("Alteración", selected = alterations, onClick = {
                    flushInk()
                    state.pencilMark = null
                    state.choosePencilSpan(null)
                    alterations = !alterations
                })
                ActionPill("Ayuda", onClick = onHelp)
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
                        ActionPill(span.label, selected = state.pencilSpan == span, onClick = {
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
                            text = "Alteración pendiente: ${alterLabel(alter)}",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    IconAction(
                        icon = Icons.Default.Close,
                        contentDescription = "Cancelar alteración pendiente",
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
                        alterations -> "Elige la alteración de la próxima nota."
                        state.pencilSpan != null -> {
                            val point = if (state.pencilStart == null) "el inicio" else "el final"
                            val place = if (state.pencilSpan?.needsNote == true) "en una nota o acorde" else "en el compás"
                            "${state.pencilSpan?.label}: tocá $point $place."
                        }
                        state.pencilMark != null -> "${state.pencilMark?.label}: toca una nota para poner o quitar el signo."
                        else -> "Dibuja o elige un signo. Desliza la fila para ver más."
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

private fun alterLabel(alter: Int): String = when (alter) {
    2 -> "𝄪 doble sostenido"
    1 -> "♯ sostenido"
    0 -> "♮ becuadro"
    -1 -> "♭ bemol"
    -2 -> "𝄫 doble bemol"
    else -> "ninguna"
}

private fun formatIcon(format: ScoreFormat): ImageVector = when (format) {
    ScoreFormat.PDF -> Icons.Default.PictureAsPdf
    ScoreFormat.PNG -> Icons.Default.Image
    ScoreFormat.MIDI -> Icons.Default.Piano
    else -> Icons.Default.Description
}

private fun formatHint(format: ScoreFormat): String = when (format) {
    ScoreFormat.MUSICXML -> "XML estándar; se puede abrir en otros programas"
    ScoreFormat.MXL -> "MusicXML comprimido en ZIP"
    ScoreFormat.MIDI -> "Eventos MIDI (Standard MIDI File)"
    ScoreFormat.ABC -> "Texto ABC"
    ScoreFormat.MEI -> "Music Encoding Initiative (XML)"
    ScoreFormat.MUSESCORE -> "Partitura MuseScore (solo importación)"
    ScoreFormat.LILYPOND -> "Código LilyPond (solo exportación)"
    ScoreFormat.PDF -> "Documento A4 paginado, listo para imprimir"
    ScoreFormat.PNG -> "Imagen de la partitura"
}

private fun safeFileName(title: String): String {
    val cleaned = title.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim(' ', '.')
    return cleaned.ifBlank { "partitura" }.take(60)
}

/**
 * Reconoce un lote de trazos y los inserta en la partitura.
 * Cada grupo de trazos se ubica en la línea y el compás sobre los que fue dibujado.
 * Los arcos de ligadura se resuelven al final, cuando ya están todas las notas del lote.
 */
private fun commitInk(strokes: List<Stroke>, layout: ScoreLayout, state: EditorState) {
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
            messages.add("Dibuja dentro de un compás")
            continue
        }
        val res = InkInterpreter.interpret(curScore, group, box, pending)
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
            messages.add("Ligadura agregada")
        } else {
            messages.add("La ligadura no cayó sobre figuras para ligar")
        }
    }
    val msg = if (messages.isEmpty()) "No reconocido. Prueba a dibujar más grande." else messages.joinToString(" · ")
    state.pencilResult(curScore, lastRef, pending, msg)
}

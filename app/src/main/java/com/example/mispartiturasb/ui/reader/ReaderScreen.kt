package com.example.mispartiturasb.ui.reader

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.mispartiturasb.core.engrave.ScoreLayoutEngine
import com.example.mispartiturasb.core.model.ReadingNote
import com.example.mispartiturasb.core.model.Score
import com.example.mispartiturasb.data.ScoreStore
import com.example.mispartiturasb.ui.components.ActionPill
import com.example.mispartiturasb.ui.components.ControlRow
import com.example.mispartiturasb.ui.components.IconAction
import com.example.mispartiturasb.ui.editor.EDITOR_BASE_SS_DP
import com.example.mispartiturasb.ui.editor.EditorMode
import com.example.mispartiturasb.ui.editor.ScorePaper
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Status(val label: String) {
    LOADING("Cargando…"), READY("Lectura"), SAVING("Guardando…"), SAVED("Anotaciones guardadas"),
    FAILED("Error al guardar"), UNAVAILABLE("No se pudieron leer las anotaciones")
}

@Composable
fun ReaderScreen(id: String, score: Score, store: ScoreStore, onExit: () -> Unit) {
    val scope = rememberCoroutineScope()
    var notes by remember(id) { mutableStateOf(emptyList<ReadingNote>()) }
    var status by remember(id) { mutableStateOf(Status.LOADING) }
    var revision by remember(id) { mutableIntStateOf(0) }
    val undo = remember(id) { mutableStateListOf<List<ReadingNote>>() }
    val redo = remember(id) { mutableStateListOf<List<ReadingNote>>() }
    var tool by remember { mutableStateOf(Tool.SCROLL) }
    var annotating by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    var zoom by remember { mutableFloatStateOf(1f) }
    var draft by remember { mutableStateOf<Pair<ReadingNote, Int?>?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val available = status != Status.LOADING && status != Status.UNAVAILABLE

    LaunchedEffect(id) {
        runCatching { store.loadNotes(id) }
            .onSuccess { notes = it; status = Status.READY }
            .onFailure { status = Status.UNAVAILABLE }
    }

    fun save(snapshot: List<ReadingNote>) {
        notes = snapshot
        val version = ++revision
        status = Status.SAVING
        // Encolar en orden antes de devolver el control al siguiente gesto.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withContext(NonCancellable) { runCatching { store.saveNotes(id, snapshot) } }
            if (version == revision) status = if (result.isSuccess) Status.SAVED else Status.FAILED
        }
    }

    fun change(next: List<ReadingNote>) {
        // El gesto puede conservar este callback desde la primera composición.
        if (status == Status.LOADING || status == Status.UNAVAILABLE || next == notes) return
        undo.add(notes)
        if (undo.size > 50) undo.removeAt(0)
        redo.clear()
        save(next)
    }

    fun exit() {
        if (status == Status.SAVING || status == Status.FAILED) leaving = true else onExit()
    }
    BackHandler { exit() }
    LaunchedEffect(leaving, status) {
        if (leaving && status == Status.SAVED) onExit()
    }

    Scaffold(
        topBar = {
            Surface(shadowElevation = 2.dp) {
                Row(Modifier.fillMaxWidth().statusBarsPadding().padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconAction(Icons.AutoMirrored.Filled.ArrowBack, "Volver a la biblioteca", ::exit)
                    Column(Modifier.weight(1f)) {
                        Text(score.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        Text(if (!visible && status == Status.SAVED) "Anotaciones ocultas" else status.label,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (annotating) {
                        IconAction(Icons.AutoMirrored.Outlined.Undo, "Deshacer anotación", {
                            redo.add(notes)
                            save(undo.removeAt(undo.lastIndex))
                        }, enabled = undo.isNotEmpty())
                        IconAction(Icons.AutoMirrored.Outlined.Redo, "Rehacer anotación", {
                            undo.add(notes)
                            save(redo.removeAt(redo.lastIndex))
                        }, enabled = redo.isNotEmpty())
                    } else {
                        IconAction(Icons.Default.ZoomOut, "Reducir", { zoom -= 0.1f }, enabled = zoom > 0.75f)
                        IconAction(Icons.Default.ZoomIn, "Ampliar", { zoom += 0.1f }, enabled = zoom < 1.75f)
                    }
                    ActionPill(if (annotating) "Listo" else "Anotar", enabled = available, onClick = {
                        annotating = !annotating
                        tool = if (annotating) Tool.PEN else Tool.SCROLL
                        if (annotating) visible = true
                    }, selected = annotating)
                }
            }
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                    if (status == Status.FAILED) {
                        TextButton(onClick = { save(notes) }) { Text("No se guardaron los cambios. Reintentar") }
                    }
                    if (annotating) {
                        ControlRow(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Tool.entries.forEach { option ->
                                ActionPill(option.label, selected = visible && tool == option, onClick = {
                                    visible = true
                                    tool = option
                                })
                            }
                            IconAction(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                if (visible) "Ocultar anotaciones" else "Mostrar anotaciones", {
                                    visible = !visible
                                    tool = Tool.SCROLL
                                })
                        }
                        Text(
                            when {
                                !visible -> "Anotaciones ocultas"
                                tool == Tool.TEXT -> "Tocá la hoja para escribir o una nota para editarla."
                                tool == Tool.ERASE -> "Tocá un trazo o texto para borrarlo."
                                tool == Tool.PEN -> "Dibujá sobre la hoja. Los cambios se guardan solos."
                                else -> "Deslizá verticalmente para recorrer la hoja."
                            },
                            Modifier.padding(start = 12.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    ) { padding ->
        BoxWithConstraints(Modifier.fillMaxSize().padding(padding)) {
            val ss = EDITOR_BASE_SS_DP * zoom
            val width = (maxWidth.value / ss).coerceAtLeast(14f)
            val layout = remember(score, width) {
                ScoreLayoutEngine.layout(score, ScoreLayoutEngine.Params(width, showHeader = true))
            }
            ScorePaper(
                layout = layout, ssDp = ss, selected = null, inkStrokes = emptyList(),
                mode = EditorMode.READ, onTapAt = { _, _ -> }, onStrokeFinished = {}, onNoteDrag = {},
                paperOverlay = readingLayer(layout, ss, maxHeight, if (visible) notes else emptyList(),
                    if (available && visible) tool else Tool.SCROLL, { change(it) }) { note, index ->
                    draft = note to index
                },
                minPaperHeight = maxHeight
            )
        }
    }

    draft?.let { (note, index) ->
        var text by remember(note, index) { mutableStateOf(note.text) }
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text("Anotación · Compás ${note.measure + 1}") },
            text = {
                OutlinedTextField(text, { text = it.take(160) }, label = { Text("Texto") }, maxLines = 4)
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    val updated = note.copy(text = text.trim())
                    change(if (index == null) notes + updated else notes.toMutableList().apply { set(index, updated) })
                    draft = null
                }) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { draft = null }) { Text("Cancelar") } }
        )
    }
    if (leaving && status == Status.FAILED) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text("Hay anotaciones sin guardar") },
            text = { Text("Si salís ahora, se perderán los últimos cambios.") },
            confirmButton = { TextButton(onClick = { save(notes) }) { Text("Reintentar") } },
            dismissButton = { TextButton(onClick = onExit) { Text("Salir sin guardar") } }
        )
    }
}

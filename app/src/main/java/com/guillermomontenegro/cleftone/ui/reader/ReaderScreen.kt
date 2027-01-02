package com.guillermomontenegro.cleftone.ui.reader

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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.guillermomontenegro.cleftone.R
import com.guillermomontenegro.cleftone.core.engrave.ScoreLayoutEngine
import com.guillermomontenegro.cleftone.core.model.ReadingNote
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.data.ScoreStore
import com.guillermomontenegro.cleftone.ui.components.ActionPill
import com.guillermomontenegro.cleftone.ui.components.ControlRow
import com.guillermomontenegro.cleftone.ui.components.IconAction
import com.guillermomontenegro.cleftone.ui.components.PlaybackControl
import com.guillermomontenegro.cleftone.ui.editor.EDITOR_BASE_SS_DP
import com.guillermomontenegro.cleftone.ui.editor.EditorMode
import com.guillermomontenegro.cleftone.ui.editor.ScorePaper
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class Status(val labelRes: Int) {
    LOADING(R.string.reader_status_loading), READY(R.string.reader_status_ready),
    SAVING(R.string.reader_status_saving), SAVED(R.string.reader_status_saved),
    FAILED(R.string.reader_status_failed), UNAVAILABLE(R.string.reader_status_unavailable)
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
                    IconAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back), ::exit)
                    Column(Modifier.weight(1f)) {
                        Text(score.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium)
                        Text(if (!visible && status == Status.SAVED) stringResource(R.string.reader_annotations_hidden) else stringResource(status.labelRes),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (annotating) {
                        IconAction(Icons.AutoMirrored.Outlined.Undo, stringResource(R.string.reader_undo_annotation), {
                            redo.add(notes)
                            save(undo.removeAt(undo.lastIndex))
                        }, enabled = undo.isNotEmpty())
                        IconAction(Icons.AutoMirrored.Outlined.Redo, stringResource(R.string.reader_redo_annotation), {
                            undo.add(notes)
                            save(redo.removeAt(redo.lastIndex))
                        }, enabled = redo.isNotEmpty())
                    } else {
                        IconAction(Icons.Default.ZoomOut, stringResource(R.string.reader_zoom_out), { zoom -= 0.1f }, enabled = zoom > 0.75f)
                        IconAction(Icons.Default.ZoomIn, stringResource(R.string.reader_zoom_in), { zoom += 0.1f }, enabled = zoom < 1.75f)
                    }
                    ActionPill(if (annotating) stringResource(R.string.common_done) else stringResource(R.string.reader_annotate), enabled = available, onClick = {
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
                        TextButton(onClick = { save(notes) }) { Text(stringResource(R.string.reader_retry)) }
                    }
                    if (annotating) {
                        ControlRow(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                            Tool.entries.forEach { option ->
                                ActionPill(stringResource(option.labelRes), selected = visible && tool == option, onClick = {
                                    visible = true
                                    tool = option
                                })
                            }
                            IconAction(if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                stringResource(if (visible) R.string.reader_hide_annotations else R.string.reader_show_annotations), {
                                    visible = !visible
                                    tool = Tool.SCROLL
                                })
                        }
                        Text(
                            when {
                                !visible -> stringResource(R.string.reader_annotations_hidden)
                                tool == Tool.TEXT -> stringResource(R.string.reader_hint_text)
                                tool == Tool.ERASE -> stringResource(R.string.reader_hint_erase)
                                tool == Tool.PEN -> stringResource(R.string.reader_hint_pen)
                                else -> stringResource(R.string.reader_hint_scroll)
                            },
                            Modifier.padding(start = 12.dp, bottom = 6.dp),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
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
            PlaybackControl(
                score = score,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp)
            )
        }
    }

    draft?.let { (note, index) ->
        var text by remember(note, index) { mutableStateOf(note.text) }
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text(stringResource(R.string.reader_annotation_title, note.measure + 1)) },
            text = {
                OutlinedTextField(text, { text = it.take(160) }, label = { Text(stringResource(R.string.reader_text_label)) }, maxLines = 4)
            },
            confirmButton = {
                TextButton(enabled = text.isNotBlank(), onClick = {
                    val updated = note.copy(text = text.trim())
                    change(if (index == null) notes + updated else notes.toMutableList().apply { set(index, updated) })
                    draft = null
                }) { Text(stringResource(R.string.common_save)) }
            },
            dismissButton = { TextButton(onClick = { draft = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }
    if (leaving && status == Status.FAILED) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(stringResource(R.string.reader_exit_title)) },
            text = { Text(stringResource(R.string.reader_exit_body)) },
            confirmButton = { TextButton(onClick = { save(notes) }) { Text(stringResource(R.string.reader_exit_retry)) } },
            dismissButton = { TextButton(onClick = onExit) { Text(stringResource(R.string.reader_exit_leave)) } }
        )
    }
}

package com.guillermomontenegro.cleftone.ui.pdf

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.automirrored.outlined.Redo
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.guillermomontenegro.cleftone.R
import com.guillermomontenegro.cleftone.core.model.PdfNote
import com.guillermomontenegro.cleftone.data.ImportedDocuments
import com.guillermomontenegro.cleftone.ui.components.ActionPill
import com.guillermomontenegro.cleftone.ui.components.ControlRow
import com.guillermomontenegro.cleftone.ui.components.IconAction
import com.guillermomontenegro.cleftone.ui.reader.Tool
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/** Relación alto/ancho de una hoja A4, usada como marcador de posición antes de conocer las medidas reales. */
private const val A4_ASPECT = 1.4142f

private const val TAG_PDF = "ClefPdf"

private enum class PdfStatus(val labelRes: Int) {
    LOADING(R.string.reader_status_loading), READY(R.string.reader_status_ready),
    SAVING(R.string.reader_status_saving), SAVED(R.string.reader_status_saved),
    FAILED(R.string.reader_status_failed), UNAVAILABLE(R.string.reader_status_unavailable)
}

/**
 * Visor de PDF: cada página se renderiza con [PdfRenderer] y se muestra en una
 * columna vertical. El archivo PDF en sí nunca se modifica (no existe modo de
 * edición del documento); lo que puede agregarse son anotaciones superpuestas
 * al estilo del lector de partituras, guardadas aparte junto al documento.
 */
@Composable
fun PdfReaderScreen(file: File, onExit: () -> Unit) {
    val context = LocalContext.current
    val documents = remember(context) { ImportedDocuments(context) }
    val scope = rememberCoroutineScope()

    var renderer by remember(file) { mutableStateOf<PdfRenderer?>(null) }
    var loading by remember(file) { mutableStateOf(true) }
    var failed by remember(file) { mutableStateOf(false) }
    var attempt by remember(file) { mutableIntStateOf(0) }
    var pageCount by remember(file) { mutableIntStateOf(0) }
    var currentPage by remember(file) { mutableIntStateOf(1) }
    // PdfRenderer no garantiza acceso concurrente: serializa openPage/render.
    val renderLock = remember(file) { Mutex() }
    val listState = rememberLazyListState()

    // Anotaciones superpuestas (mismo patrón de autoguardado que ReaderScreen).
    var notes by remember(file) { mutableStateOf(emptyList<PdfNote>()) }
    var status by remember(file) { mutableStateOf(PdfStatus.LOADING) }
    var revision by remember(file) { mutableIntStateOf(0) }
    val undo = remember(file) { mutableStateListOf<List<PdfNote>>() }
    val redo = remember(file) { mutableStateListOf<List<PdfNote>>() }
    var tool by remember { mutableStateOf(Tool.SCROLL) }
    var annotating by remember { mutableStateOf(false) }
    var visible by remember { mutableStateOf(true) }
    var draft by remember { mutableStateOf<Pair<PdfNote, Int?>?>(null) }
    var leaving by remember { mutableStateOf(false) }
    val available = status != PdfStatus.LOADING && status != PdfStatus.UNAVAILABLE

    LaunchedEffect(file, attempt) {
        loading = true
        failed = false
        val opened = withContext(Dispatchers.IO) {
            runCatching {
                // El renderer queda con propiedad del descriptor; al cerrarse este, se libera.
                PdfRenderer(ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY))
            }
        }
        opened.onSuccess { r ->
            renderer = r
            pageCount = r.pageCount
            failed = pageCount <= 0
        }.onFailure { e ->
            Log.e(TAG_PDF, "open failed: ${file.absolutePath}", e)
            failed = true
        }
        loading = false
    }

    LaunchedEffect(file) {
        runCatching { documents.loadNotes(file) }
            .onSuccess { notes = it; status = PdfStatus.READY }
            .onFailure { e ->
                Log.e(TAG_PDF, "loadNotes failed", e)
                status = PdfStatus.UNAVAILABLE
            }
    }

    DisposableEffect(renderer) {
        // Capturar el VALOR, no el estado mutable: si onDispose leyera la
        // variable, al cambiar la clave cerraría el renderer recién abierto.
        val toClose = renderer
        onDispose { runCatching { toClose?.close() } }
    }

    fun save(snapshot: List<PdfNote>) {
        notes = snapshot
        val version = ++revision
        status = PdfStatus.SAVING
        // Encolar en orden antes de devolver el control al siguiente gesto.
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            val result = withContext(NonCancellable) { runCatching { documents.saveNotes(file, snapshot) } }
            if (version == revision) status = if (result.isSuccess) PdfStatus.SAVED else PdfStatus.FAILED
        }
    }

    fun change(next: List<PdfNote>) {
        // El gesto puede conservar este callback desde la primera composición.
        if (status == PdfStatus.LOADING || status == PdfStatus.UNAVAILABLE || next == notes) return
        undo.add(notes)
        if (undo.size > 50) undo.removeAt(0)
        redo.clear()
        save(next)
    }

    fun exit() {
        if (status == PdfStatus.SAVING || status == PdfStatus.FAILED) leaving = true else onExit()
    }
    BackHandler { exit() }
    LaunchedEffect(leaving, status) {
        if (leaving && status == PdfStatus.SAVED) onExit()
    }

    LaunchedEffect(listState, pageCount) {
        snapshotFlow { listState.firstVisibleItemIndex }
            .collect { currentPage = it + 1 }
    }

    Scaffold(
        topBar = {
            Surface(shadowElevation = 2.dp) {
                Row(
                    Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconAction(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.reader_back), ::exit)
                    Column(Modifier.weight(1f).padding(horizontal = 8.dp)) {
                        Text(
                            file.name,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            when {
                                annotating && !visible && status == PdfStatus.SAVED ->
                                    stringResource(R.string.reader_annotations_hidden)
                                annotating -> stringResource(status.labelRes)
                                pageCount > 0 -> stringResource(R.string.pdf_page_of, currentPage.coerceIn(1, pageCount), pageCount)
                                else -> ""
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                stringResource(R.string.pdf_read_only),
                                Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    ActionPill(
                        if (annotating) stringResource(R.string.common_done) else stringResource(R.string.reader_annotate),
                        enabled = available && !loading && !failed,
                        onClick = {
                            annotating = !annotating
                            tool = if (annotating) Tool.PEN else Tool.SCROLL
                            if (annotating) visible = true
                        },
                        selected = annotating
                    )
                }
            }
        },
        bottomBar = {
            if (annotating) {
                Surface(tonalElevation = 3.dp) {
                    Column(Modifier.fillMaxWidth().navigationBarsPadding()) {
                        if (status == PdfStatus.FAILED) {
                            TextButton(onClick = { save(notes) }) { Text(stringResource(R.string.reader_retry)) }
                        }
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
        Box(Modifier.fillMaxSize().padding(padding).navigationBarsPadding()) {
            val active = renderer
            when {
                loading -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                failed || active == null -> PdfErrorState(onRetry = { attempt++ })
                else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(count = pageCount, key = { it }) { index ->
                            PdfPageImage(
                                renderer = active,
                                pageIndex = index,
                                targetWidthPx = constraints.maxWidth,
                                lock = renderLock,
                                annotating = annotating,
                                visible = visible,
                                tool = tool,
                                notes = notes,
                                onChange = ::change,
                                onText = { note, index -> draft = note to index }
                            )
                        }
                    }
                }
            }
        }
    }

    draft?.let { (note, index) ->
        var text by remember(note, index) { mutableStateOf(note.text) }
        AlertDialog(
            onDismissRequest = { draft = null },
            title = { Text(stringResource(R.string.pdf_annotation_title, note.page + 1)) },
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
    if (leaving && status == PdfStatus.FAILED) {
        AlertDialog(
            onDismissRequest = { leaving = false },
            title = { Text(stringResource(R.string.reader_exit_title)) },
            text = { Text(stringResource(R.string.reader_exit_body)) },
            confirmButton = { TextButton(onClick = { save(notes) }) { Text(stringResource(R.string.reader_exit_retry)) } },
            dismissButton = { TextButton(onClick = onExit) { Text(stringResource(R.string.reader_exit_leave)) } }
        )
    }
}

@Composable
private fun PdfErrorState(onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            stringResource(R.string.pdf_open_failed),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        TextButton(onClick = onRetry) { Text(stringResource(R.string.pdf_retry)) }
    }
}

/** Renderiza una página a un bitmap del ancho disponible y la muestra a ancho completo. */
@Composable
private fun PdfPageImage(
    renderer: PdfRenderer,
    pageIndex: Int,
    targetWidthPx: Int,
    lock: Mutex,
    annotating: Boolean,
    visible: Boolean,
    tool: Tool,
    notes: List<PdfNote>,
    onChange: (List<PdfNote>) -> Unit,
    onText: (PdfNote, Int?) -> Unit
) {
    var bitmap by remember(pageIndex, targetWidthPx) { mutableStateOf<Bitmap?>(null) }
    var aspect by remember(pageIndex) { mutableFloatStateOf(A4_ASPECT) }

    LaunchedEffect(renderer, pageIndex, targetWidthPx) {
        bitmap = null
        val rendered = lock.withLock {
            withContext(Dispatchers.Default) {
                runCatching {
                    renderer.openPage(pageIndex).use { page ->
                        val pageWidth = page.width
                        val pageHeight = page.height
                        val outWidth = targetWidthPx.coerceAtLeast(1)
                        val outHeight = (outWidth.toLong() * pageHeight / pageWidth)
                            .coerceIn(1L, outWidth.toLong() * 10)
                            .toInt()
                        val bmp = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
                        // El PDF suele traer fondo blanco; se pinta para evitar transparencias raras.
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        aspect = pageHeight.toFloat() / pageWidth
                        bmp
                    }
                }.onFailure { e -> Log.e(TAG_PDF, "render failed page=$pageIndex", e) }.getOrNull()
            }
        }
        bitmap = rendered
    }

    val bmp = bitmap
    if (bmp != null) {
        Box(Modifier.fillMaxWidth()) {
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth()
            )
            // Igual que el lector de partituras: las anotaciones se dibujan
            // siempre que estén visibles (también al salir del modo "Anotar");
            // los gestos solo se activan en modo anotación.
            if (visible) {
                Box(
                    Modifier.matchParentSize().then(
                        pdfAnnotationLayer(
                            pageIndex, notes,
                            if (annotating) tool else Tool.SCROLL,
                            onChange, onText
                        )
                    )
                )
            }
        }
    } else {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .background(MaterialTheme.colorScheme.surfaceContainerLow),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(Modifier.padding(8.dp), strokeWidth = 2.dp)
        }
    }
}

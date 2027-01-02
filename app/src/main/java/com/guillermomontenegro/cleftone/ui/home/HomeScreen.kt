package com.guillermomontenegro.cleftone.ui.home

import android.content.Intent
import android.content.ClipData
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.BrightnessAuto
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import com.guillermomontenegro.cleftone.ui.theme.ThemeMode
import com.guillermomontenegro.cleftone.ui.theme.isDark
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.guillermomontenegro.cleftone.R
import com.guillermomontenegro.cleftone.core.io.PdfSupport
import com.guillermomontenegro.cleftone.core.io.Samples
import com.guillermomontenegro.cleftone.core.io.ScoreCodecs
import com.guillermomontenegro.cleftone.core.io.ScoreFormat
import com.guillermomontenegro.cleftone.core.model.Clef
import com.guillermomontenegro.cleftone.core.model.KeySignature
import com.guillermomontenegro.cleftone.core.model.MeasureAttributes
import com.guillermomontenegro.cleftone.core.model.Score
import com.guillermomontenegro.cleftone.core.model.ScoreOps
import com.guillermomontenegro.cleftone.core.model.TimeSignature
import com.guillermomontenegro.cleftone.data.ImportedDocuments
import com.guillermomontenegro.cleftone.data.ScoreStore
import com.guillermomontenegro.cleftone.render.ScoreImageExporter
import com.guillermomontenegro.cleftone.ui.components.AnnotationsExportDialog
import com.guillermomontenegro.cleftone.ui.components.IconAction
import com.guillermomontenegro.cleftone.ui.i18n.ResourceUserStrings
import com.guillermomontenegro.cleftone.ui.i18n.keyLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    store: ScoreStore,
    theme: ThemeMode,
    onTheme: (ThemeMode) -> Unit,
    onRead: (String, Score) -> Unit,
    onOpenEditor: (String, Score) -> Unit,
    onOpenPdf: (File) -> Unit
) {
    val context = LocalContext.current
    val dark = theme.isDark(isSystemInDarkTheme())
    val strings = remember(context) { ResourceUserStrings(context.resources) }
    val scope = rememberCoroutineScope()
    val documents = remember(context) { ImportedDocuments(context) }

    var originalsRevision by remember { mutableStateOf(0) }
    var originals by remember { mutableStateOf<List<File>>(emptyList()) }
    var originalMessage by remember { mutableStateOf<String?>(null) }
    var originalToDelete by remember { mutableStateOf<File?>(null) }
    var saved by remember { mutableStateOf<List<ScoreStore.SavedScore>>(emptyList()) }
    var loadingSaved by remember { mutableStateOf(true) }
    var importing by remember { mutableStateOf(false) }
    var openingSampleId by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var showNewDialog by remember { mutableStateOf(false) }
    var deleteTarget by remember { mutableStateOf<ScoreStore.SavedScore?>(null) }
    var chooseMode by remember { mutableStateOf<Pair<String, Score>?>(null) }
    var shareTarget by remember { mutableStateOf<ScoreStore.SavedScore?>(null) }
    var rasterChoice by remember { mutableStateOf<Pair<ScoreStore.SavedScore, ScoreFormat>?>(null) }
    var sharingId by remember { mutableStateOf<String?>(null) }

    fun refreshSaved() {
        scope.launch {
            saved = withContext(Dispatchers.IO) { runCatching { store.list() }.getOrDefault(emptyList()) }
            loadingSaved = false
        }
    }

    LaunchedEffect(store) { refreshSaved() }
    LaunchedEffect(documents, originalsRevision) {
        originals = withContext(Dispatchers.IO) { documents.list() }
    }

    suspend fun saveAndChoose(score: Score) {
        val id = store.newId()
        val savedOk = withContext(Dispatchers.IO) { runCatching { store.save(id, score) }.isSuccess }
        if (savedOk) {
            chooseMode = id to score
            refreshSaved()
        } else errorMessage = strings.text(R.string.home_error_save)
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                try {
                    val copied = withContext(Dispatchers.IO) { runCatching { documents.import(uri, strings) } }
                    val file = copied.getOrElse { e ->
                        errorMessage = strings.text(R.string.home_error_import, e.message ?: e.javaClass.simpleName)
                        return@launch
                    }
                    originalsRevision++
                    val isPdf = withContext(Dispatchers.IO) { PdfSupport.isPdf(file) }
                    if (isPdf) {
                        // PDF: documento de solo lectura; no se intenta convertir en partitura
                        // y se abre directamente en el visor interno.
                        onOpenPdf(file)
                    } else {
                        val score = withContext(Dispatchers.IO) {
                            runCatching {
                                require(file.length() <= MAX_EDITABLE_IMPORT_BYTES) {
                                    strings.text(R.string.home_error_too_large)
                                }
                                ScoreCodecs.decode(file.readBytes(), file.name, strings)
                            }
                        }
                        score.onSuccess { saveAndChoose(it) }.onFailure { e ->
                            originalMessage = strings.text(R.string.home_original_not_editable, file.name, e.message.orEmpty())
                        }
                    }
                } finally {
                    importing = false
                }
            }
        }
    }

    fun launchOriginal(file: File, share: Boolean) = scope.launch {
        val sourceMime = withContext(Dispatchers.IO) { documents.mimeType(file) }
        runCatching {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val mime = sourceMime?.takeUnless { it == "application/octet-stream" || it == "*/*" }
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
                ?: if (share) "application/octet-stream" else "*/*"
            val intent = Intent(if (share) Intent.ACTION_SEND else Intent.ACTION_VIEW).apply {
                if (share) {
                    type = mime
                    putExtra(Intent.EXTRA_STREAM, uri)
                } else setDataAndType(uri, mime)
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, strings.text(if (share) R.string.home_chooser_share else R.string.home_chooser_open)))
        }.onFailure {
            errorMessage = strings.text(if (share) R.string.home_error_share_file else R.string.home_error_open_file, file.name)
        }
    }

    fun openSaved(item: ScoreStore.SavedScore, open: (String, Score) -> Unit) {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { store.load(item.id) }
            if (loaded != null) {
                open(item.id, loaded)
            } else {
                errorMessage = strings.text(R.string.home_error_open_file, item.title)
                refreshSaved()
            }
        }
    }

    fun openSample(sample: Samples.Sample, title: String) {
        if (openingSampleId != null) return
        openingSampleId = sample.id
        scope.launch {
            val score = withContext(Dispatchers.Default) { Samples.score(sample.id) }
            openingSampleId = null
            if (score == null) {
                errorMessage = strings.text(R.string.home_error_sample, title)
                return@launch
            }
            saveAndChoose(score)
        }
    }

    /** Exporta la partitura a [format] y la comparte mediante ACTION_SEND. */
    fun shareSaved(
        item: ScoreStore.SavedScore,
        format: ScoreFormat,
        includeAnnotations: Boolean = false
    ) {
        if (sharingId != null) return
        shareTarget = null
        sharingId = item.id
        scope.launch {
            val annotations = if (includeAnnotations && format.isRaster) {
                runCatching { store.loadNotes(item.id) }.getOrDefault(emptyList())
            } else emptyList()
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val score = withContext(Dispatchers.IO) { store.load(item.id) }
                        ?: error(strings.text(R.string.home_error_load, item.title))
                    val bytes = if (format.isRaster) {
                        if (format == ScoreFormat.PDF) ScoreImageExporter.exportPdf(score, context, annotations)
                        else ScoreImageExporter.exportPng(score, context, annotations = annotations)
                    } else {
                        ScoreCodecs.encode(score, format, strings)
                    }
                    val dir = File(context.cacheDir, "shared").apply { mkdirs() }
                    dir.listFiles()?.forEach { it.delete() }
                    val file = File(dir, "${safeFileName(score.title)}.${format.extension}")
                    file.writeBytes(bytes)
                    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = format.mime
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, score.title)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(send, strings.text(R.string.home_chooser_share_score, score.title)))
                }
            }
            sharingId = null
            result.onFailure { e ->
                errorMessage = strings.text(R.string.home_error_share_score, item.title, e.message ?: e.javaClass.simpleName)
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                        .padding(horizontal = 20.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(10.dp)
                                .fillMaxSize()
                        )
                    }
                    Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                        Text(
                            text = stringResource(R.string.app_name),
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = stringResource(R.string.home_tagline),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        var choosing by remember { mutableStateOf(false) }
                        IconAction(
                            when (theme) {
                                ThemeMode.SYSTEM -> Icons.Default.BrightnessAuto
                                ThemeMode.LIGHT -> Icons.Default.LightMode
                                ThemeMode.DARK -> Icons.Default.DarkMode
                            },
                            stringResource(R.string.home_theme, stringResource(theme.labelRes)), { choosing = true },
                            container = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                            ThemeMode.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.home_theme, stringResource(option.labelRes))) },
                                    trailingIcon = { if (option == theme) Text("✓") },
                                    onClick = { onTheme(option); choosing = false }
                                )
                            }
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(Modifier.fillMaxSize()) {
            Image(
                painter = painterResource(if (dark) R.drawable.home_bg_dark else R.drawable.home_bg),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // ---------------------------------------------------------- Acciones principales
                item(key = "hero") {
                    Surface(
                        shape = RoundedCornerShape(24.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(20.dp)) {
                            Text(
                                text = stringResource(R.string.home_hero_title),
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(R.string.home_hero_body),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Button(
                                    onClick = { showNewDialog = true },
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                                ) {
                                    Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.home_new), maxLines = 1)
                                }
                                FilledTonalButton(
                                    onClick = { openLauncher.launch(arrayOf("*/*")) },
                                    enabled = !importing,
                                    modifier = Modifier.weight(1f),
                                    shape = RoundedCornerShape(14.dp),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 12.dp)
                                ) {
                                    Icon(Icons.Default.FolderOpen, null, Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                    Text(stringResource(R.string.home_import), maxLines = 1)
                                }
                            }
                            if (importing) {
                                Spacer(Modifier.height(10.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        stringResource(R.string.home_importing),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }
                }

                // ---------------------------------------------------------- Guardadas
                item(key = "saved_header") {
                    SectionHeader(stringResource(R.string.home_saved_header), if (saved.isEmpty()) null else "${saved.size}")
                }
                if (loadingSaved) {
                    item(key = "saved_loading") {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(8.dp))
                            Text(stringResource(R.string.home_saved_loading), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                } else if (saved.isEmpty()) {
                    item(key = "saved_empty") {
                        EmptyHint(stringResource(R.string.home_saved_empty))
                    }
                } else {
                    items(saved, key = { it.id }) { item ->
                        ScoreCard(
                            title = item.title,
                            subtitle = buildString {
                                append(formatDate(item.updatedAt))
                                append(" · ${(item.sizeBytes / 1024).coerceAtLeast(1)} KB")
                                if (item.composer.isNotBlank()) append(" · ${item.composer}")
                            },
                            onRead = { openSaved(item, onRead) },
                            onEdit = { openSaved(item, onOpenEditor) },
                            onShare = { shareTarget = item },
                            sharing = sharingId == item.id,
                            onDelete = { deleteTarget = item }
                        )
                    }
                }

                if (originals.isNotEmpty()) {
                    item(key = "originals_header") { SectionHeader(stringResource(R.string.home_originals_header), "${originals.size}") }
                    items(originals, key = { it.path }) { file ->
                        // Mismo compose que las celdas de partituras guardadas (mismas
                        // distancias y estilos de botones); sin modo de edición, y con
                        // icono de archivo según el tipo.
                        ScoreCard(
                            title = file.name,
                            subtitle = buildString {
                                append(formatDate(file.lastModified()))
                                append(" · ${(file.length() / 1024).coerceAtLeast(1)} KB")
                            },
                            badgeIcon = if (file.name.endsWith(".pdf", ignoreCase = true)) {
                                Icons.Default.PictureAsPdf
                            } else {
                                Icons.Default.Description
                            },
                            onRead = {
                                // PDFs abren el visor interno; el resto, visor externo.
                                scope.launch {
                                    val pdf = withContext(Dispatchers.IO) { PdfSupport.isPdf(file) }
                                    if (pdf) onOpenPdf(file) else launchOriginal(file, share = false)
                                }
                            },
                            onEdit = null,
                            onShare = { launchOriginal(file, share = true) },
                            sharing = false,
                            onDelete = { originalToDelete = file }
                        )
                    }
                }

                // ---------------------------------------------------------- Muestras
                item(key = "samples_header") {
                    SectionHeader(stringResource(R.string.home_samples_header), null)
                }
                items(Samples.all, key = { "sample_${it.id}" }) { sample ->
                    val sampleTitle = stringResource(sampleTitleRes(sample.id))
                    val sampleSubtitle = stringResource(sampleSubtitleRes(sample.id))
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { openSample(sample, sampleTitle) }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.tertiaryContainer,
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier
                                        .padding(9.dp)
                                        .fillMaxSize()
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = sampleTitle,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = sampleSubtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (openingSampleId == sample.id) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(
                                    imageVector = Icons.Default.ChevronRight,
                                    contentDescription = stringResource(R.string.common_open),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }

                // ---------------------------------------------------------- Formatos
                item(key = "formats") {
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                text = stringResource(R.string.home_formats_header),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                (listOf("MusicXML", ".mxl", "MIDI", "ABC", "MEI", "MuseScore (.mscz, .mscx)") +
                                    stringResource(R.string.home_format_pdf_readonly)).forEach { f ->
                                    FilterChip(selected = false, onClick = {}, label = { Text(f) }, enabled = false)
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("MusicXML", ".mxl", "MIDI", "ABC", "MEI", "LilyPond", "PDF", "PNG").forEach { f ->
                                    FilterChip(selected = true, onClick = {}, label = { Text(f) }, enabled = false)
                                }
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = stringResource(R.string.home_bravura),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ diálogos

    chooseMode?.let { (id, score) ->
        AlertDialog(
            onDismissRequest = { chooseMode = null },
            title = { Text(score.title) },
            text = { Text(stringResource(R.string.home_read_dialog_body)) },
            confirmButton = { Button(onClick = { onRead(id, score) }) { Text(stringResource(R.string.editor_mode_read)) } },
            dismissButton = { TextButton(onClick = { onOpenEditor(id, score) }) { Text(stringResource(R.string.home_edit_mode)) } }
        )
    }

    originalMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { originalMessage = null },
            title = { Text(stringResource(R.string.home_imported_title)) },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { originalMessage = null }) { Text(stringResource(R.string.common_accept)) } }
        )
    }

    originalToDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { originalToDelete = null },
            title = { Text(stringResource(R.string.home_delete_original_title)) },
            text = { Text(stringResource(R.string.home_delete_original_body, file.name)) },
            confirmButton = {
                TextButton(onClick = {
                    originalToDelete = null
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { runCatching { documents.delete(file, strings) } }
                        if (deleted.isSuccess) originalsRevision++
                        else errorMessage = strings.text(R.string.home_error_delete_file, file.name)
                    }
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = { TextButton(onClick = { originalToDelete = null }) { Text(stringResource(R.string.common_cancel)) } }
        )
    }

    if (showNewDialog) {
        NewScoreDialog(
            onDismiss = { showNewDialog = false },
            onCreate = { title, composer, measures, ts, key, clefs ->
                showNewDialog = false
                val score = buildNewScore(title, composer, measures, ts, key, clefs)
                scope.launch {
                    val id = store.newId()
                    withContext(Dispatchers.IO) { runCatching { store.save(id, score) } }
                    onOpenEditor(id, score)
                }
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text(stringResource(R.string.home_delete_score_title)) },
            text = { Text(stringResource(R.string.home_delete_score_body, target.title)) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { runCatching { store.delete(target.id) } }
                        if (deleted.isFailure) errorMessage = strings.text(R.string.home_error_delete_score, target.title)
                        refreshSaved()
                    }
                }) { Text(stringResource(R.string.common_delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text(stringResource(R.string.common_cancel)) }
            }
        )
    }

    shareTarget?.let { target ->
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { shareTarget = null },
            title = { Text(stringResource(R.string.home_share_title, target.title)) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        stringResource(R.string.home_share_body),
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    ScoreCodecs.exportable().forEach { format ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (format.isRaster) {
                                        shareTarget = null
                                        rasterChoice = target to format
                                    } else shareSaved(target, format)
                                }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(stringResource(format.labelRes), style = MaterialTheme.typography.titleSmall)
                                    Text(
                                        formatHint(format),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = scheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    ".${format.extension}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = scheme.primary
                                )
                            }
                        }
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = { shareTarget = null }) { Text(stringResource(R.string.common_cancel)) }
            },
            confirmButton = { }
        )
    }

    rasterChoice?.let { (item, format) ->
        AnnotationsExportDialog(
            onDismiss = { rasterChoice = null },
            onChoose = { include ->
                rasterChoice = null
                shareSaved(item, format, includeAnnotations = include)
            }
        )
    }

    errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text(stringResource(R.string.home_notice_title)) },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) { Text(stringResource(R.string.common_understood)) }
            }
        )
    }
}

// ---------------------------------------------------------------------- componentes auxiliares

@Composable
private fun ScoreCard(
    title: String,
    subtitle: String,
    badgeIcon: ImageVector = Icons.Default.MusicNote,
    onRead: () -> Unit,
    onEdit: (() -> Unit)? = null,
    onShare: () -> Unit,
    sharing: Boolean,
    onDelete: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = scheme.surfaceContainerLow,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = stringResource(R.string.editor_mode_read), onClick = onRead)
    ) {
        Column {
            Row(
                modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(shape = CircleShape, color = scheme.primaryContainer, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = badgeIcon,
                        contentDescription = null,
                        tint = scheme.onPrimaryContainer,
                        modifier = Modifier.padding(9.dp).fillMaxSize()
                    )
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconAction(
                    icon = Icons.Default.Visibility,
                    contentDescription = stringResource(R.string.home_cd_read, title),
                    onClick = onRead,
                    container = scheme.primaryContainer,
                    tint = scheme.onPrimaryContainer,
                    iconSize = 20,
                    buttonSize = 44.dp
                )
                // Los archivos originales no tienen modo de edición: onEdit null oculta el botón.
                if (onEdit != null) {
                    IconAction(
                        icon = Icons.Default.Edit,
                        contentDescription = stringResource(R.string.home_cd_edit, title),
                        onClick = onEdit,
                        container = scheme.secondaryContainer,
                        tint = scheme.onSecondaryContainer,
                        iconSize = 20,
                        buttonSize = 44.dp
                    )
                }
                IconAction(
                    icon = Icons.Default.Share,
                    contentDescription = stringResource(R.string.home_cd_share, title),
                    onClick = onShare,
                    enabled = !sharing,
                    container = scheme.tertiaryContainer,
                    tint = scheme.onTertiaryContainer,
                    iconSize = 20,
                    buttonSize = 44.dp
                )
                IconAction(
                    icon = Icons.Default.Delete,
                    contentDescription = stringResource(R.string.home_cd_delete, title),
                    onClick = onDelete,
                    container = scheme.errorContainer,
                    tint = scheme.onErrorContainer,
                    iconSize = 20,
                    buttonSize = 44.dp
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, badge: String?) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.weight(1f)
        )
        if (badge != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh
            ) {
                Text(
                    text = badge,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(14.dp)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun NewScoreDialog(
    onDismiss: () -> Unit,
    onCreate: (String, String, Int, TimeSignature, KeySignature, List<Clef>) -> Unit
) {
    var title by remember { mutableStateOf("") }
    var composer by remember { mutableStateOf("") }
    var measures by remember { mutableStateOf(8) }
    var time by remember { mutableStateOf(TimeSignature(4, 4)) }
    var key by remember { mutableStateOf(KeySignature(0)) }
    var staves by remember { mutableStateOf(1) }
    var clefs by remember { mutableStateOf(listOf(Clef.TREBLE)) }

    val keyOptions = listOf(0, 1, 2, 3, 4, 5, 6, -1, -2, -3, -4, -5)
    val timeOptions = listOf(
        TimeSignature(4, 4), TimeSignature(3, 4), TimeSignature(2, 4),
        TimeSignature(6, 8), TimeSignature(2, 2), TimeSignature(3, 8)
    )
    val clefOptions = listOf(Clef.TREBLE, Clef.BASS, Clef.ALTO, Clef.TENOR)

    // Al cambiar el número de líneas, las claves nuevas toman un valor por defecto.
    fun setStaves(n: Int) {
        val count = n.coerceIn(1, 4)
        staves = count
        clefs = (0 until count).map { i ->
            clefs.getOrElse(i) { clefOptions[i % clefOptions.size] }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.home_new_score_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringResource(R.string.common_title)) },
                    placeholder = { Text(stringResource(R.string.home_new_score_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = composer,
                    onValueChange = { composer = it },
                    label = { Text(stringResource(R.string.common_composer)) },
                    placeholder = { Text(stringResource(R.string.home_optional)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(stringResource(R.string.home_measures_label), style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    OutlinedButton(
                        onClick = { if (measures > 1) measures-- },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("−") }
                    Text(
                        text = "$measures",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    OutlinedButton(
                        onClick = { if (measures < 64) measures++ },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("+") }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(if (staves > 1) R.string.home_staff_plural else R.string.home_staff_singular),
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedButton(
                        onClick = { setStaves(staves - 1) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("−") }
                    Text(
                        text = "$staves",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                    OutlinedButton(
                        onClick = { setStaves(staves + 1) },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                    ) { Text("+") }
                }
                Text(stringResource(R.string.home_time_signature), style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    timeOptions.forEach { ts ->
                        FilterChip(
                            selected = time == ts,
                            onClick = { time = ts },
                            label = { Text(ts.label) }
                        )
                    }
                }
                Text(stringResource(R.string.home_key_label), style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    keyOptions.forEach { fifths ->
                        FilterChip(
                            selected = key.fifths == fifths,
                            onClick = { key = KeySignature(fifths) },
                            label = { Text(keyLabel(fifths)) }
                        )
                    }
                }
                Text(
                    text = stringResource(if (staves == 1) R.string.home_clef_label else R.string.home_clef_per_staff),
                    style = MaterialTheme.typography.titleSmall
                )
                clefs.forEachIndexed { index, current ->
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (staves > 1) {
                            Text(
                                text = stringResource(R.string.home_staff_letter) + (index + 1),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(26.dp)
                            )
                        }
                        clefOptions.forEach { option ->
                            FilterChip(
                                selected = current == option,
                                onClick = {
                                    clefs = clefs.toMutableList().also { it[index] = option }
                                },
                                label = { Text(stringResource(option.labelRes)) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(title, composer, measures, time, key, clefs) }) { Text(stringResource(R.string.home_create)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.common_cancel)) }
        }
    )
}

// ---------------------------------------------------------------------- utilidades

private fun buildNewScore(
    title: String,
    composer: String,
    measures: Int,
    time: TimeSignature,
    key: KeySignature,
    clefs: List<Clef>
): Score {
    val base = Score.createDefault(title.trim().ifBlank { "Nueva partitura" }, measures.coerceIn(1, 64))
    val template = base.parts[0]
    val count = clefs.size.coerceIn(1, 4)
    val parts = (0 until count).map { i ->
        val clef = clefs.getOrElse(i) { Clef.TREBLE }
        val newMeasures = template.measures.mapIndexed { mi, m ->
            if (mi == 0) {
                m.copy(
                    attributes = (m.attributes ?: MeasureAttributes()).copy(
                        timeSignature = time,
                        keySignature = key,
                        clef = clef
                    )
                )
            } else {
                m
            }
        }
        template.copy(
            id = "P${i + 1}",
            name = if (count > 1) "Voz ${i + 1}" else "Voz",
            measures = newMeasures,
            clef = clef
        )
    }
    return ScoreOps.normalize(
        base.copy(
            title = title.trim().ifBlank { "Nueva partitura" },
            composer = composer.trim(),
            parts = parts
        )
    )
}

private const val MAX_EDITABLE_IMPORT_BYTES = 16L * 1024 * 1024

@Composable
private fun sampleTitleRes(id: String): Int = when (id) {
    "escala" -> R.string.sample_escala_title
    "oda" -> R.string.sample_oda_title
    "noche" -> R.string.sample_noche_title
    "arpegios" -> R.string.sample_arpegios_title
    else -> R.string.home_imported_title
}

@Composable
private fun sampleSubtitleRes(id: String): Int = when (id) {
    "escala" -> R.string.sample_escala_subtitle
    "oda" -> R.string.sample_oda_subtitle
    "noche" -> R.string.sample_noche_subtitle
    "arpegios" -> R.string.sample_arpegios_subtitle
    else -> R.string.home_imported_title
}

@Composable
private fun formatHint(format: ScoreFormat): String = stringResource(
    when (format) {
        ScoreFormat.MUSICXML -> R.string.home_format_hint_musicxml
        ScoreFormat.MXL -> R.string.home_format_hint_mxl
        ScoreFormat.MIDI -> R.string.home_format_hint_midi
        ScoreFormat.ABC -> R.string.home_format_hint_abc
        ScoreFormat.MEI -> R.string.home_format_hint_mei
        ScoreFormat.MUSESCORE -> R.string.home_format_hint_musescore
        ScoreFormat.LILYPOND -> R.string.home_format_hint_lilypond
        ScoreFormat.PDF -> R.string.home_format_hint_pdf
        ScoreFormat.PNG -> R.string.home_format_hint_png
    }
)

private fun safeFileName(title: String): String {
    val cleaned = title.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim(' ', '.')
    return cleaned.ifBlank { "partitura" }.take(60)
}

private fun formatDate(millis: Long): String =
    android.text.format.DateFormat.format("dd/MM/yyyy HH:mm", millis).toString()

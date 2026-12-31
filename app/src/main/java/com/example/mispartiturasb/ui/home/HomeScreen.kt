package com.example.mispartiturasb.ui.home

import android.content.Intent
import android.content.ClipData
import android.webkit.MimeTypeMap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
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
import com.example.mispartiturasb.ui.theme.ThemeMode
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.MusicNote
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.example.mispartiturasb.core.io.Samples
import com.example.mispartiturasb.core.io.ScoreCodecs
import com.example.mispartiturasb.core.io.ScoreFormat
import com.example.mispartiturasb.core.model.Clef
import com.example.mispartiturasb.core.model.KeySignature
import com.example.mispartiturasb.core.model.MeasureAttributes
import com.example.mispartiturasb.core.model.Score
import com.example.mispartiturasb.core.model.ScoreOps
import com.example.mispartiturasb.core.model.TimeSignature
import com.example.mispartiturasb.data.ImportedDocuments
import com.example.mispartiturasb.data.ScoreStore
import com.example.mispartiturasb.render.ScoreImageExporter
import com.example.mispartiturasb.ui.components.IconAction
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
    onOpenEditor: (String, Score) -> Unit
) {
    val context = LocalContext.current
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
        } else errorMessage = "No se pudo guardar la partitura."
    }

    val openLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            importing = true
            scope.launch {
                try {
                    val copied = withContext(Dispatchers.IO) { runCatching { documents.import(uri) } }
                    val file = copied.getOrElse { e ->
                        errorMessage = "No se pudo importar el archivo.\n${e.message ?: e.javaClass.simpleName}"
                        return@launch
                    }
                    originalsRevision++
                    val score = withContext(Dispatchers.IO) {
                        runCatching {
                            require(file.length() <= MAX_EDITABLE_IMPORT_BYTES) {
                                "El archivo supera el tamaño admitido para editar."
                            }
                            ScoreCodecs.decode(file.readBytes(), file.name)
                        }
                    }
                    score.onSuccess { saveAndChoose(it) }.onFailure { e ->
                        originalMessage = "«${file.name}» está en Archivos originales. " +
                            "No se pudo convertir a una partitura editable.\n${e.message.orEmpty()}"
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
            context.startActivity(Intent.createChooser(intent, if (share) "Compartir archivo" else "Abrir archivo"))
        }.onFailure {
            errorMessage = "No se pudo ${if (share) "compartir" else "abrir"} «${file.name}»."
        }
    }

    fun openSaved(item: ScoreStore.SavedScore, open: (String, Score) -> Unit) {
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { store.load(item.id) }
            if (loaded != null) {
                open(item.id, loaded)
            } else {
                errorMessage = "No se pudo abrir «${item.title}»."
                refreshSaved()
            }
        }
    }

    fun openSample(sample: Samples.Sample) {
        if (openingSampleId != null) return
        openingSampleId = sample.id
        scope.launch {
            val score = withContext(Dispatchers.Default) { Samples.score(sample.id) }
            openingSampleId = null
            if (score == null) {
                errorMessage = "No se pudo preparar la muestra «${sample.title}»."
                return@launch
            }
            saveAndChoose(score)
        }
    }

    /** Exporta la partitura a [format] y la comparte mediante ACTION_SEND. */
    fun shareSaved(item: ScoreStore.SavedScore, format: ScoreFormat) {
        if (sharingId != null) return
        shareTarget = null
        sharingId = item.id
        scope.launch {
            val result = withContext(Dispatchers.Default) {
                runCatching {
                    val score = withContext(Dispatchers.IO) { store.load(item.id) }
                        ?: error("No se pudo cargar «${item.title}»")
                    val bytes = if (format.isRaster) {
                        if (format == ScoreFormat.PDF) ScoreImageExporter.exportPdf(score, context)
                        else ScoreImageExporter.exportPng(score, context)
                    } else {
                        ScoreCodecs.encode(score, format)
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
                    context.startActivity(Intent.createChooser(send, "Compartir «${score.title}»"))
                }
            }
            sharingId = null
            result.onFailure { e ->
                errorMessage = "No se pudo compartir «${item.title}».\n${e.message ?: e.javaClass.simpleName}"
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
                            text = "MisPartituras",
                            style = MaterialTheme.typography.titleLarge
                        )
                        Text(
                            text = "Lee, edita y componé música",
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
                            "Tema: ${theme.label}", { choosing = true },
                            container = MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                            ThemeMode.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text("Tema: ${option.label}") },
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
                            text = "Tu estudio de composición",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "Importa o crea una partitura, edítala nota a nota o dibújala a mano con el lápiz y expórtala al formato que necesites.",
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
                                Text("Nueva", maxLines = 1)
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
                                Text("Importar", maxLines = 1)
                            }
                        }
                        if (importing) {
                            Spacer(Modifier.height(10.dp))
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    "Importando archivo…",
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
                SectionHeader("Partituras guardadas", if (saved.isEmpty()) null else "${saved.size}")
            }
            if (loadingSaved) {
                item(key = "saved_loading") {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Buscando partituras guardadas…", style = MaterialTheme.typography.bodySmall)
                    }
                }
            } else if (saved.isEmpty()) {
                item(key = "saved_empty") {
                    EmptyHint("Aún no tienes partituras guardadas. Crea una nueva, abre un archivo o prueba una muestra.")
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
                item(key = "originals_header") { SectionHeader("Archivos originales", "${originals.size}") }
                items(originals, key = { it.path }) { file ->
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = file.name,
                                modifier = Modifier.weight(1f),
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(onClick = { launchOriginal(file, share = false) }) { Text("Abrir") }
                            IconAction(Icons.Default.Share, "Compartir original", { launchOriginal(file, share = true) })
                            IconAction(Icons.Default.Delete, "Borrar original", { originalToDelete = file })
                        }
                    }
                }
            }

            // ---------------------------------------------------------- Muestras
            item(key = "samples_header") {
                SectionHeader("Muestras para probar", null)
            }
            items(Samples.all, key = { "sample_${it.id}" }) { sample ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openSample(sample) }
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
                                text = sample.title,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = sample.subtitle,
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
                                contentDescription = "Abrir",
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
                            text = "Formatos compatibles",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Spacer(Modifier.height(6.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf("MusicXML", ".mxl", "MIDI", "ABC", "MEI", "MuseScore (.mscz, .mscx)").forEach { f ->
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
                            text = "Tipografía musical Bravura (SIL Open Font License).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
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
            text = { Text("Leer permite anotar sin cambiar la música. Edición incluye Editar y Lápiz.") },
            confirmButton = { Button(onClick = { onRead(id, score) }) { Text("Leer") } },
            dismissButton = { TextButton(onClick = { onOpenEditor(id, score) }) { Text("Edición") } }
        )
    }

    originalMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { originalMessage = null },
            title = { Text("Archivo importado") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = { originalMessage = null }) { Text("Aceptar") } }
        )
    }

    originalToDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { originalToDelete = null },
            title = { Text("Borrar archivo original") },
            text = { Text("¿Borrar la copia de «${file.name}»? Las partituras editables no se borrarán.") },
            confirmButton = {
                TextButton(onClick = {
                    originalToDelete = null
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { runCatching { documents.delete(file) } }
                        if (deleted.isSuccess) originalsRevision++
                        else errorMessage = "No se pudo borrar «${file.name}»."
                    }
                }) { Text("Borrar") }
            },
            dismissButton = { TextButton(onClick = { originalToDelete = null }) { Text("Cancelar") } }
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
            title = { Text("Borrar partitura") },
            text = { Text("¿Borrar «${target.title}» y sus anotaciones? Esta acción no se puede deshacer.") },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { runCatching { store.delete(target.id) } }
                        if (deleted.isFailure) errorMessage = "No se pudo borrar «${target.title}»."
                        refreshSaved()
                    }
                }) { Text("Borrar") }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancelar") }
            }
        )
    }

    shareTarget?.let { target ->
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { shareTarget = null },
            title = { Text("Compartir «${target.title}»") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        "Elige el formato con el que quieres compartir la partitura.",
                        style = MaterialTheme.typography.bodySmall,
                        color = scheme.onSurfaceVariant
                    )
                    ScoreCodecs.exportable().forEach { format ->
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = scheme.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { shareSaved(target, format) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(format.label, style = MaterialTheme.typography.titleSmall)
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
                TextButton(onClick = { shareTarget = null }) { Text("Cancelar") }
            },
            confirmButton = { }
        )
    }

    errorMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { errorMessage = null },
            title = { Text("Aviso") },
            text = { Text(msg) },
            confirmButton = {
                TextButton(onClick = { errorMessage = null }) { Text("Entendido") }
            }
        )
    }
}

// ---------------------------------------------------------------------- componentes auxiliares

@Composable
private fun ScoreCard(
    title: String,
    subtitle: String,
    onRead: () -> Unit,
    onEdit: () -> Unit,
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
            .clickable(onClickLabel = "Leer", onClick = onRead)
    ) {
        Column {
            Row(
                modifier = Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(shape = CircleShape, color = scheme.primaryContainer, modifier = Modifier.size(38.dp)) {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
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
                    contentDescription = "Leer «$title»",
                    onClick = onRead,
                    container = scheme.primaryContainer,
                    tint = scheme.onPrimaryContainer,
                    iconSize = 20,
                    buttonSize = 44.dp
                )
                IconAction(
                    icon = Icons.Default.Edit,
                    contentDescription = "Editar «$title»",
                    onClick = onEdit,
                    container = scheme.secondaryContainer,
                    tint = scheme.onSecondaryContainer,
                    iconSize = 20,
                    buttonSize = 44.dp
                )
                IconAction(
                    icon = Icons.Default.Share,
                    contentDescription = "Compartir «$title»",
                    onClick = onShare,
                    enabled = !sharing,
                    container = scheme.tertiaryContainer,
                    tint = scheme.onTertiaryContainer,
                    iconSize = 20,
                    buttonSize = 44.dp
                )
                IconAction(
                    icon = Icons.Default.Delete,
                    contentDescription = "Borrar «$title»",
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

    val keyOptions = listOf(
        0 to "Do", 1 to "Sol", 2 to "Re", 3 to "La", 4 to "Mi", 5 to "Si", 6 to "Fa♯",
        -1 to "Fa", -2 to "Si♭", -3 to "Mi♭", -4 to "La♭", -5 to "Re♭"
    )
    val timeOptions = listOf(
        TimeSignature(4, 4), TimeSignature(3, 4), TimeSignature(2, 4),
        TimeSignature(6, 8), TimeSignature(2, 2), TimeSignature(3, 8)
    )
    val clefOptions = listOf(
        Clef.TREBLE to "Sol",
        Clef.BASS to "Fa",
        Clef.ALTO to "Do alta",
        Clef.TENOR to "Do tenor"
    )

    // Al cambiar el número de líneas, las claves nuevas toman un valor por defecto.
    fun setStaves(n: Int) {
        val count = n.coerceIn(1, 4)
        staves = count
        clefs = (0 until count).map { i ->
            clefs.getOrElse(i) { clefOptions[i % clefOptions.size].first }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Nueva partitura") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text("Título") },
                    placeholder = { Text("Nueva partitura") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = composer,
                    onValueChange = { composer = it },
                    label = { Text("Compositor") },
                    placeholder = { Text("Opcional") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Compases", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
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
                        text = if (staves > 1) "Líneas (pentagramas)" else "Línea (pentagramas)",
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
                Text("Métrica (compás)", style = MaterialTheme.typography.titleSmall)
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
                Text("Tonalidad", style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    keyOptions.forEach { (fifths, name) ->
                        FilterChip(
                            selected = key.fifths == fifths,
                            onClick = { key = KeySignature(fifths) },
                            label = { Text(name) }
                        )
                    }
                }
                Text(
                    text = if (staves == 1) "Clave" else "Clave de cada línea",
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
                                text = "L${index + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(26.dp)
                            )
                        }
                        clefOptions.forEach { (option, name) ->
                            FilterChip(
                                selected = current == option,
                                onClick = {
                                    clefs = clefs.toMutableList().also { it[index] = option }
                                },
                                label = { Text(name) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onCreate(title, composer, measures, time, key, clefs) }) { Text("Crear") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancelar") }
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

private fun formatHint(format: ScoreFormat): String = when (format) {
    ScoreFormat.MUSICXML -> "Archivo editable para notación musical"
    ScoreFormat.MXL -> "MusicXML comprimido en ZIP"
    ScoreFormat.MIDI -> "Pista sonora de la partitura"
    ScoreFormat.ABC -> "Texto simple con acordes y letras"
    ScoreFormat.MEI -> "Codificación de música digital"
    ScoreFormat.MUSESCORE -> "Partitura MuseScore (solo importación)"
    ScoreFormat.LILYPOND -> "Archivo fuente para LilyPond"
    ScoreFormat.PDF -> "Documento A4 paginado, listo para imprimir"
    ScoreFormat.PNG -> "Imagen de la partitura"
}

private fun safeFileName(title: String): String {
    val cleaned = title.trim().replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), "_").trim(' ', '.')
    return cleaned.ifBlank { "partitura" }.take(60)
}

private fun formatDate(millis: Long): String =
    android.text.format.DateFormat.format("dd/MM/yyyy HH:mm", millis).toString()

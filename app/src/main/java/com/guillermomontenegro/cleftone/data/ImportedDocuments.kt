package com.guillermomontenegro.cleftone.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.AtomicFile
import com.guillermomontenegro.cleftone.core.i18n.UserStrings
import com.guillermomontenegro.cleftone.core.model.PdfNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.UUID

/** Conserva una copia local aun cuando el contenido no puede editarse como partitura. */
internal class ImportedDocuments(context: Context) {
    private val appContext = context.applicationContext
    private val root = File(appContext.filesDir, "imported_documents")

    fun list(): List<File> = synchronized(storageLock) {
        root.listFiles().orEmpty().forEach { if (it.name.startsWith('.')) it.deleteRecursively() }
        root.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith('.') }
            .mapNotNull { dir -> File(dir, "content").listFiles()?.singleOrNull()?.takeIf { it.isFile } }
            .sortedByDescending { it.lastModified() }
    }

    fun import(uri: Uri, strings: UserStrings = UserStrings.Spanish): File = synchronized(storageLock) {
        val resolver = appContext.contentResolver
        val displayName = runCatching {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }
        }.getOrNull()
        val original = (displayName ?: uri.lastPathSegment.orEmpty())
            .replace(Regex("[/\\\\\\p{Cntrl}]"), "_").trim(' ', '.').ifBlank { "archivo" }
        val extension = original.substringAfterLast('.', "").takeIf { it.length in 1..16 }
        val name = if (extension == null) original.take(72)
            else "${original.substringBeforeLast('.').take(55)}.$extension"
        val id = UUID.randomUUID().toString()
        val staging = File(root, ".$id")
        val content = File(staging, "content")
        try {
            if (!content.mkdirs()) throw IOException(strings.idocPrepareFailed())
            val input = resolver.openInputStream(uri) ?: throw IOException(strings.idocReadFailed())
            input.use { source -> File(content, name).outputStream().use { source.copyTo(it) } }
            runCatching { resolver.getType(uri) }.getOrNull()
                ?.takeIf { it.length <= 127 && '/' in it }
                ?.let { File(staging, "mime").writeText(it) }
            val target = File(root, id)
            if (!staging.renameTo(target)) throw IOException(strings.idocSaveFailed())
            File(File(target, "content"), name)
        } finally {
            staging.deleteRecursively()
        }
    }

    fun mimeType(file: File): String? = file.parentFile?.parentFile?.let {
        runCatching { File(it, "mime").readText() }.getOrNull()
    }

    /**
     * Anotaciones superpuestas de un documento importado (p. ej. PDF de solo
     * lectura). Viven en `<uuid>/notes.bin`, junto al contenido: al borrar el
     * documento se eliminan con él. El archivo del documento nunca se toca.
     */
    private fun notesFile(file: File) = AtomicFile(
        File(checkNotNull(file.parentFile?.parentFile), "notes.bin")
    )

    suspend fun loadNotes(file: File): List<PdfNote> = notesLock.withLock {
        withContext(Dispatchers.IO) {
            val f = notesFile(file)
            val bak = File(f.baseFile.parentFile, "${f.baseFile.name}.bak")
            if (!f.baseFile.exists() && !bak.exists()) emptyList()
            else f.openRead().use(PdfNotesCodec::read)
        }
    }

    suspend fun saveNotes(file: File, notes: List<PdfNote>) = notesLock.withLock {
        withContext(Dispatchers.IO) {
            val f = notesFile(file)
            val output = f.startWrite()
            try {
                PdfNotesCodec.write(notes, output)
                f.finishWrite(output)
            } catch (e: Throwable) {
                f.failWrite(output)
                throw e
            }
        }
    }

    fun delete(file: File, strings: UserStrings = UserStrings.Spanish) = synchronized(storageLock) {
        val dir = checkNotNull(file.parentFile?.parentFile)
        if (!file.delete()) throw IOException(strings.idocDeleteFailed())
        dir.deleteRecursively()
        Unit
    }

    private companion object {
        val storageLock = Any()
        val notesLock = Mutex()
    }
}

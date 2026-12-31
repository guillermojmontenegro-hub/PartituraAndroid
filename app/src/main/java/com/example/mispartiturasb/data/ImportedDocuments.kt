package com.example.mispartiturasb.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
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

    fun import(uri: Uri): File = synchronized(storageLock) {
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
            if (!content.mkdirs()) throw IOException("No se pudo preparar la copia local")
            val input = resolver.openInputStream(uri) ?: throw IOException("No se pudo leer el archivo")
            input.use { source -> File(content, name).outputStream().use { source.copyTo(it) } }
            runCatching { resolver.getType(uri) }.getOrNull()
                ?.takeIf { it.length <= 127 && '/' in it }
                ?.let { File(staging, "mime").writeText(it) }
            val target = File(root, id)
            if (!staging.renameTo(target)) throw IOException("No se pudo guardar la copia local")
            File(File(target, "content"), name)
        } finally {
            staging.deleteRecursively()
        }
    }

    fun mimeType(file: File): String? = file.parentFile?.parentFile?.let {
        runCatching { File(it, "mime").readText() }.getOrNull()
    }

    fun delete(file: File) = synchronized(storageLock) {
        val dir = checkNotNull(file.parentFile?.parentFile)
        if (!file.delete()) throw IOException("No se pudo borrar el archivo")
        dir.deleteRecursively()
        Unit
    }

    private companion object {
        val storageLock = Any()
    }
}

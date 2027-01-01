package com.guillermomontenegro.cleftone.data

import android.content.Context
import android.util.AtomicFile
import com.guillermomontenegro.cleftone.core.model.ReadingNote
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import com.guillermomontenegro.cleftone.core.io.MusicXmlCodec
import com.guillermomontenegro.cleftone.core.model.Score
import java.io.File

/** Almacenamiento local de partituras (autoguardado en MusicXML dentro de filesDir/scores). */
class ScoreStore(context: Context) {

    data class SavedScore(
        val id: String,
        val title: String,
        val composer: String = "",
        val updatedAt: Long,
        val sizeBytes: Long
    )

    private val appContext = context.applicationContext
    private val dir: File get() = File(appContext.filesDir, "scores").apply { mkdirs() }

    fun list(): List<SavedScore> {
        val files = dir.listFiles { f -> f.isFile && f.extension == "musicxml" } ?: return emptyList()
        return files.map { f ->
            SavedScore(
                id = f.nameWithoutExtension,
                title = readTitle(f),
                composer = readComposer(f),
                updatedAt = f.lastModified(),
                sizeBytes = f.length()
            )
        }.sortedByDescending { it.updatedAt }
    }

    fun newId(): String = "score_${System.currentTimeMillis()}"

    /** Guarda (o sobrescribe) la partitura con [id]. Devuelve el identificador. */
    fun save(id: String, score: Score): String {
        val target = File(dir, "$id.musicxml")
        val tmp = File(dir, "$id.tmp")
        tmp.writeBytes(MusicXmlCodec.encode(score))
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
        return id
    }

    fun load(id: String): Score? {
        val f = File(dir, "$id.musicxml")
        if (!f.exists()) return null
        return runCatching { MusicXmlCodec.decode(f.readBytes(), f.name) }.getOrNull()
    }

    private fun notesFile(id: String) = AtomicFile(File(dir, "$id.notes"))

    suspend fun loadNotes(id: String): List<ReadingNote> = notesLock.withLock {
        withContext(Dispatchers.IO) {
            val file = notesFile(id)
            if (!file.baseFile.exists() && !File(dir, "$id.notes.bak").exists()) emptyList()
            else file.openRead().use(ReadingNotesCodec::read)
        }
    }

    suspend fun saveNotes(id: String, notes: List<ReadingNote>) = notesLock.withLock {
        withContext(Dispatchers.IO) {
            check(File(dir, "$id.musicxml").exists())
            val file = notesFile(id)
            val output = file.startWrite()
            try {
                ReadingNotesCodec.write(notes, output)
                file.finishWrite(output)
            } catch (e: Throwable) {
                file.failWrite(output)
                throw e
            }
        }
    }

    suspend fun delete(id: String) = notesLock.withLock {
        check(File(dir, "$id.musicxml").delete())
        notesFile(id).delete()
    }

    private companion object {
        val notesLock = Mutex()
    }

    private fun readTitle(f: File): String {
        val text = runCatching { f.readText() }.getOrNull() ?: return "Sin título"
        val raw = Regex("<work-title>(.*?)</work-title>", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.get(1)?.trim().orEmpty()
        if (raw.isBlank()) return "Sin título"
        return unescapeXml(raw)
    }

    private fun readComposer(f: File): String {
        val text = runCatching { f.readText() }.getOrNull() ?: return ""
        val raw = Regex("<creator type=\"composer\">(.*?)</creator>", RegexOption.DOT_MATCHES_ALL)
            .find(text)?.groupValues?.get(1)?.trim().orEmpty()
        return unescapeXml(raw)
    }

    private fun unescapeXml(raw: String): String = raw
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")
}

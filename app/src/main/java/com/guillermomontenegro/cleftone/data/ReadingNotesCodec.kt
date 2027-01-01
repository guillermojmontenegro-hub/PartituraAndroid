package com.guillermomontenegro.cleftone.data

import com.guillermomontenegro.cleftone.core.model.ReadingNote
import com.guillermomontenegro.cleftone.core.model.ReadingPoint
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.InputStream
import java.io.OutputStream

internal object ReadingNotesCodec {
    private const val VERSION = 1
    private const val MAX_NOTES = 100_000
    private const val MAX_POINTS = 2_000_000

    fun write(notes: List<ReadingNote>, stream: OutputStream) {
        require(notes.size <= MAX_NOTES && notes.sumOf { it.points.size.toLong() } <= MAX_POINTS)
        with(DataOutputStream(stream.buffered())) {
            writeInt(VERSION)
            writeInt(notes.size)
            for (note in notes) {
                writeInt(note.part)
                writeInt(note.measure)
                writeUTF(note.text)
                writeInt(note.points.size)
                note.points.forEach { writeFloat(it.x); writeFloat(it.y) }
            }
            flush()
        }
    }

    fun read(stream: InputStream): List<ReadingNote> = with(DataInputStream(stream.buffered())) {
        require(readInt() == VERSION)
        val count = readInt()
        require(count in 0..MAX_NOTES)
        var remaining = MAX_POINTS
        List(count) {
            val part = readInt()
            val measure = readInt()
            val text = readUTF()
            val size = readInt()
            require(size in 1..remaining)
            remaining -= size
            ReadingNote(part, measure, List(size) { ReadingPoint(readFloat(), readFloat()) }, text)
        }
    }
}

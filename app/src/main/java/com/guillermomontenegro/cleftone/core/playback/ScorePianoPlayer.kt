package com.guillermomontenegro.cleftone.core.playback

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.guillermomontenegro.cleftone.core.model.Score
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Reproductor de una partitura con sonido de piano sintetizado.
 *
 * - [play]/[pause] alternan con [toggle]; la pausa conserva la posición musical.
 * - [setTempo] cambia la velocidad (negra por minuto) incluso en reproducción.
 * - [setScore] reconstruye los eventos; si cambia la partitura en curso, detiene la reproducción.
 */
class ScorePianoPlayer {

    var isPlaying by mutableStateOf(false)
        private set

    private val lock = Any()
    private val main = Handler(Looper.getMainLooper())

    @Volatile private var events: List<NoteEvent> = emptyList()
    @Volatile private var bpm: Float = 100f
    @Volatile private var positionTick: Double = 0.0
    @Volatile private var running = false
    @Volatile private var runGeneration = 0
    @Volatile private var activeTrack: AudioTrack? = null
    private var worker: Thread? = null

    /** Actualiza la partitura a reproducir. */
    fun setScore(score: Score) {
        val built = ScoreSequencer.events(score)
        synchronized(lock) {
            if (built == events) return
            events = built
            if (running || positionTick > 0.0) halt(resetPosition = true)
        }
    }

    /**
     * Reinicia el reproductor con la partitura indicada. Útil para el editor: cualquier
     * cambio en la partitura detiene la reproducción y vuelve al inicio.
     */
    fun updateScore(score: Score) = setScore(score)

    fun setTempo(newBpm: Float) {
        bpm = newBpm.coerceIn(20f, 300f)
    }

    fun toggle() {
        if (isPlaying || running) pause() else play()
    }

    fun play() {
        synchronized(lock) {
            if (running) return
            val list = events
            if (list.isEmpty()) return
            running = true
            val generation = ++runGeneration
            isPlaying = true
            val start = positionTick
            worker = Thread({ renderLoop(list, start, generation) }, "ScorePianoPlayer").also { it.start() }
        }
    }

    fun pause() {
        synchronized(lock) {
            if (!running) {
                if (isPlaying) isPlaying = false
                return
            }
            running = false
            isPlaying = false
            val track = activeTrack
            runCatching { track?.pause() }
            runCatching { track?.flush() }
        }
    }

    /** Detiene y libera los recursos. Debe llamarse al salir de la pantalla. */
    fun release() {
        synchronized(lock) {
            running = false
            isPlaying = false
            positionTick = 0.0
            val track = activeTrack
            runCatching { track?.pause() }
            runCatching { track?.flush() }
        }
        worker?.let { runCatching { it.join(400) } }
        worker = null
    }

    private fun halt(resetPosition: Boolean) {
        running = false
        isPlaying = false
        if (resetPosition) positionTick = 0.0
        val track = activeTrack
        runCatching { track?.pause() }
        runCatching { track?.flush() }
    }

    private fun renderLoop(events: List<NoteEvent>, startTick: Double, generation: Int) {
        fun alive() = running && runGeneration == generation
        val sr = PianoSynth.SAMPLE_RATE
        val blockFrames = 512
        val cache = HashMap<Int, ShortArray>()
        for (midi in events.asSequence().filter { it.endTick > startTick }.map { it.midi }.toSet()) {
            if (!alive()) return
            cache[midi] = PianoSynth.synthesize(midi, sr)
        }
        if (!alive()) return

        val minBuffer = AudioTrack.getMinBufferSize(
            sr, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT
        )
        val bufferBytes = maxOf(minBuffer, blockFrames * 2 * 4)
        val audio = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(sr)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        activeTrack = audio

        val active = ArrayList<Voice>()
        var tickPos = startTick
        var nextIndex = events.indexOfFirst { it.startTick >= startTick }.let {
            if (it < 0) events.size else it
        }
        // Voces que ya estaban sonando en el punto de reanudación.
        if (startTick > 0.0) {
            val secondsPerTick = 1.0 / (bpm * 8.0)
            for (event in events) {
                if (event.startTick >= startTick || event.endTick <= startTick) continue
                val sample = cache[event.midi] ?: continue
                val offset = ((startTick - event.startTick) * secondsPerTick * sr).roundToInt()
                if (offset in sample.indices) {
                    active.add(Voice(sample, offset, event.endTick.toDouble()))
                }
            }
        }

        audio.play()
        val out = ShortArray(blockFrames)
        val releaseStep = 1f / (0.035f * sr)
        var completed = false

        try {
            while (alive()) {
                val ticksPerFrame = bpm * 8.0 / sr
                java.util.Arrays.fill(out, 0)
                for (f in 0 until blockFrames) {
                    while (nextIndex < events.size && events[nextIndex].startTick <= tickPos + 1e-6) {
                        val event = events[nextIndex++]
                        val sample = cache[event.midi]
                        if (sample != null && event.endTick > tickPos) {
                            active.add(Voice(sample, 0, event.endTick.toDouble()))
                        }
                    }
                    var mix = 0f
                    var i = 0
                    while (i < active.size) {
                        val voice = active[i]
                        if (tickPos >= voice.endTick) voice.releasing = true
                        if (voice.releasing) {
                            voice.env -= releaseStep
                            if (voice.env <= 0f) {
                                active.removeAt(i)
                                continue
                            }
                        }
                        val idx = voice.index
                        if (idx >= voice.sample.size) {
                            active.removeAt(i)
                            continue
                        }
                        mix += (voice.sample[idx] / 32768f) * voice.env * VOICE_GAIN
                        voice.index = idx + 1
                        i++
                    }
                    out[f] = (tanh(mix.toDouble()) * 32000.0).toInt().toShort()
                    tickPos += ticksPerFrame
                }
                if (alive()) positionTick = tickPos
                val written = audio.write(out, 0, blockFrames)
                if (written < 0) break
                if (!alive()) break
                if (nextIndex >= events.size && active.isEmpty()) {
                    completed = true
                    break
                }
            }
        } finally {
            if (completed && alive()) {
                running = false
                positionTick = 0.0
                main.post { isPlaying = false }
            }
            runCatching { audio.stop() }
            runCatching { audio.release() }
            if (activeTrack === audio) activeTrack = null
        }
    }

    private class Voice(
        val sample: ShortArray,
        var index: Int,
        val endTick: Double
    ) {
        var releasing = false
        var env = 1f
    }

    private companion object {
        const val VOICE_GAIN = 0.34f
    }
}

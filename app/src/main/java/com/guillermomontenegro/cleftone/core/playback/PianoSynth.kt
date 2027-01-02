package com.guillermomontenegro.cleftone.core.playback

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Síntesis de una nota de piano (PCM 16 bits mono) mediante suma de parciales
 * inarmónicos con envolvente de ataque/decaimiento y un pequeño transitorio de martillo.
 * El resultado se cachea por altura para no recalcularlo en cada nota.
 */
object PianoSynth {

    const val SAMPLE_RATE = 44100
    private const val DURATION_SECONDS = 2.6
    private const val MAX_PARTIALS = 14

    /** Genera el buffer de una nota MIDI, normalizado a un pico de ~0.8. */
    fun synthesize(midi: Int, sampleRate: Int = SAMPLE_RATE): ShortArray {
        val frames = (sampleRate * DURATION_SECONDS).toInt().coerceAtLeast(1)
        val f0 = 440.0 * 2.0.pow((midi - 69) / 12.0)
        val nyquist = sampleRate * 0.45
        val inharmonicity = 0.0004

        val freqs = ArrayList<Double>()
        val amps = ArrayList<Double>()
        for (k in 1..MAX_PARTIALS) {
            val freq = f0 * k * sqrt(1.0 + inharmonicity * k * k)
            if (freq >= nyquist) break
            freqs.add(freq)
            var amp = if (k == 1) 1.0 else 1.0 / k.toDouble().pow(1.35)
            if (k % 2 == 0) amp *= 0.72
            amps.add(amp)
        }
        if (freqs.isEmpty()) return ShortArray(frames)

        val count = freqs.size
        val sinStep = DoubleArray(count) { sin(2.0 * PI * freqs[it] / sampleRate) }
        val cosStep = DoubleArray(count) { cos(2.0 * PI * freqs[it] / sampleRate) }
        val pSin = DoubleArray(count)
        val pCos = DoubleArray(count) { 1.0 }
        val ampSum = amps.sum().coerceAtLeast(1e-9)

        // Ataque rápido, decaimiento más largo en graves que en agudos.
        val attackFrames = (0.004 * sampleRate).toInt().coerceAtLeast(1)
        val tauSeconds = 1.4 * 2.0.pow(-(midi - 36) / 24.0)
        val decayPerSample = exp(-1.0 / (tauSeconds * sampleRate))
        val releaseFrames = (0.35 * sampleRate).toInt().coerceAtMost(frames / 2)
        val releaseStart = frames - releaseFrames

        val out = FloatArray(frames)
        var envelope = 1.0
        var noise = 0x1234567
        val noiseDecayFrames = attackFrames * 3

        for (i in 0 until frames) {
            var mix = 0.0
            for (p in 0 until count) {
                val s = pSin[p]
                pSin[p] = s * cosStep[p] + pCos[p] * sinStep[p]
                pCos[p] = pCos[p] * cosStep[p] - s * sinStep[p]
                mix += s * amps[p]
            }
            noise = noise * 1664525 + 1013904223
            if (i < noiseDecayFrames) {
                val nz = ((noise shr 8) and 0xFFFF) / 32768.0 - 1.0
                mix += nz * 0.05 * (1.0 - i / noiseDecayFrames.toDouble())
            }
            var env = envelope
            if (i < attackFrames) env *= i.toDouble() / attackFrames
            if (i > releaseStart) env *= (frames - i).toDouble() / releaseFrames
            out[i] = (mix / ampSum * env).toFloat()
            envelope *= decayPerSample
        }

        var peak = 0f
        for (v in out) {
            val a = if (v < 0f) -v else v
            if (a > peak) peak = a
        }
        val scale = if (peak > 1e-6f) 0.8f / peak else 0f
        return ShortArray(frames) { i ->
            (out[i] * scale * 32767f).toInt().coerceIn(-32768, 32767).toShort()
        }
    }
}

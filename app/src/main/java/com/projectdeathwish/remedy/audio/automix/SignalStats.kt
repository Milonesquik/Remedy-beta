package com.projectdeathwish.remedy.audio.automix

import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Medidas de señal baratas, sin IA: volumen (RMS en dBFS) y brillo (cruces por cero). */
object SignalStats {
    const val SILENCE_DB = -55f

    fun rmsDb(x: FloatArray, from: Int, len: Int): Float {
        if (len <= 0) return -120f
        var acc = 0.0
        for (i in from until from + len) {
            val v = x[i].toDouble()
            acc += v * v
        }
        return (20.0 * log10(sqrt(acc / len) + 1e-9)).toFloat()
    }

    fun zeroCrossingRate(x: FloatArray, from: Int, len: Int): Float {
        if (len < 2) return 0f
        var crossings = 0
        for (i in from + 1 until from + len) {
            if ((x[i - 1] >= 0f) != (x[i] >= 0f)) crossings++
        }
        return crossings.toFloat() / (len - 1)
    }

    /** -26 dBFS → 0, -9 dBFS → 1. */
    fun loudness01(db: Float): Float = ((db + 26f) / 17f).coerceIn(0f, 1f)

    /** ZCR 0,03 → 0 (oscuro), 0,15 → 1 (muy brillante / distorsionado), medido como si fuera a 16 kHz. */
    fun brightness01(zcr: Float, sampleRate: Int): Float =
        ((zcr * sampleRate / 16_000f - 0.03f) / 0.12f).coerceIn(0f, 1f)

    /** Energía 0..1 de un tramo: sobre todo volumen, algo de brillo. */
    fun energy(rmsDb: Float, zcr: Float, sampleRate: Int): Float =
        0.7f * loudness01(rmsDb) + 0.3f * brightness01(zcr, sampleRate)

    /**
     * Energía de un tramo de [x] (mono): usa el cuartil alto del volumen en bloques de 0,5 s, así un fade-out o un
     * silencio final no lo hunden. Null si todo es silencio.
     */
    fun energyOf(x: FloatArray, from: Int, len: Int, sampleRate: Int): Float? {
        val block = sampleRate / 2
        val blocks = len / block
        if (blocks <= 0) return null
        val dbs = ArrayList<Float>(blocks)
        var zcrSum = 0f
        for (b in 0 until blocks) {
            val start = from + b * block
            val db = rmsDb(x, start, block)
            if (db <= SILENCE_DB) continue
            dbs += db
            zcrSum += zeroCrossingRate(x, start, block)
        }
        if (dbs.isEmpty()) return null
        return energy(percentile(dbs, 0.75f), zcrSum / dbs.size, sampleRate)
    }

    fun percentile(values: List<Float>, p: Float): Float {
        val sorted = values.sorted()
        return sorted[((sorted.size - 1) * p).roundToInt().coerceIn(0, sorted.size - 1)]
    }
}

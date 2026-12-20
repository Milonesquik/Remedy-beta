package com.projectdeathwish.remedy.audio.analysis

import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Detector de tempo y de pulsos (DSP puro, sin Android). Trabaja sobre mono decimado (~11 kHz).
 *
 * Pipeline: normaliza -> envolvente de onsets (flujo espectral de energía en banda baja + total)
 * -> autocorrelación con prior hacia 120 BPM -> refinado de periodo/fase por búsqueda en rejilla.
 * Todos los tiempos devueltos son RELATIVOS al inicio del buffer analizado.
 */
object BeatTracker {

    const val HOP = 64
    const val WIN = 128
    const val MIN_CONFIDENCE = 5f

    private const val MIN_BPM = 70.0
    private const val MAX_BPM = 190.0
    private const val SILENCE_RMS = 0.004f

    data class BeatGrid(
        val bpm: Double,
        val periodMs: Double,
        /** Un pulso de la rejilla (ms relativos al buffer). */
        val refBeatMs: Double,
        val confidence: Float,
        /** Primer pulso fuerte (ms relativos al buffer). */
        val firstStrongBeatMs: Double,
    )

    data class Levels(
        /** Fin del sonido útil (ms relativos). 0 si todo es silencio. */
        val effectiveEndMs: Double,
        /** Inicio del tramo final "apagado" (ms relativos) o null si no hay outro claro. */
        val outroStartMs: Double?,
    )

    fun analyzeBeats(input: FloatArray, sampleRate: Int): BeatGrid? {
        if (sampleRate <= 0 || input.size < sampleRate * 4) return null

        val x = normalized(input)
        val env = onsetEnvelope(x, sampleRate) ?: return null
        val frameRate = sampleRate.toDouble() / HOP
        val n = env.size
        if (n < 64) return null

        // --- Tempo grueso: autocorrelación con prior log-gaussiano centrado en 120 BPM ---
        var mean = 0.0
        for (v in env) mean += v
        mean /= n
        val o0 = DoubleArray(n) { env[it] - mean }

        val lagMin = (frameRate * 60.0 / MAX_BPM).toInt().coerceAtLeast(1)
        val lagMax = min((frameRate * 60.0 / MIN_BPM).toInt(), n - 2)
        if (lagMax <= lagMin) return null

        var bestLag = lagMin
        var bestScore = -Double.MAX_VALUE
        for (lag in lagMin..lagMax) {
            var acc = 0.0
            for (i in 0 until n - lag) acc += o0[i] * o0[i + lag]
            acc /= (n - lag)
            val bpm = 60.0 * frameRate / lag
            val prior = exp(-0.5 * (ln(bpm / 120.0) / ln(2.0) / 0.9).pow(2))
            val score = acc * prior
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }

        // --- Refinado: periodo (±3 %) y fase (0..P frames) maximizando la energía de onsets en la rejilla ---
        val p0 = bestLag.toDouble()
        var bestGrid = -1.0
        var bestP = p0
        var bestPhi = 0.0
        for (step in 0..60) {
            val p = p0 * (0.97 + 0.001 * step)
            var phi = 0.0
            while (phi < p) {
                val s = gridScore(env, p, phi)
                if (s > bestGrid) {
                    bestGrid = s
                    bestP = p
                    bestPhi = phi
                }
                phi += 1.0
            }
        }

        val confidence = (bestGrid / (mean + 1e-9)).toFloat()
        if (confidence < MIN_CONFIDENCE) return null

        val centerMs = WIN / 2.0 / sampleRate * 1000.0
        val periodMs = bestP / frameRate * 1000.0
        val refMs = bestPhi / frameRate * 1000.0 + centerMs
        val k0 = firstStrongIndex(env, bestP, bestPhi)
        val firstMs = (bestPhi + k0 * bestP) / frameRate * 1000.0 + centerMs

        return BeatGrid(
            bpm = 60_000.0 / periodMs,
            periodMs = periodMs,
            refBeatMs = refMs,
            confidence = confidence,
            firstStrongBeatMs = firstMs,
        )
    }

    /** Fin efectivo del sonido y comienzo del outro (tramo final claramente más bajo que el cuerpo del tema). */
    fun analyzeLevels(x: FloatArray, sampleRate: Int): Levels {
        val h = (0.1 * sampleRate).toInt()
        if (h <= 0 || x.size < h) return Levels(0.0, null)
        val n = x.size / h

        val rms = FloatArray(n)
        for (b in 0 until n) {
            var acc = 0.0
            val base = b * h
            for (i in 0 until h) {
                val v = x[base + i].toDouble()
                acc += v * v
            }
            rms[b] = sqrt(acc / h).toFloat()
        }

        var lastLoud = -1
        for (b in n - 1 downTo 0) {
            if (rms[b] > SILENCE_RMS) {
                lastLoud = b
                break
            }
        }
        if (lastLoud < 0) return Levels(0.0, null)
        val last = lastLoud + 1
        val effectiveEndMs = last * 100.0

        // RMS suavizado (ventana de 10 bloques, recortada en los bordes para no inventar caídas)
        val sm = FloatArray(n)
        for (i in 0 until n) {
            val a = max(0, i - 5)
            val b = min(n - 1, i + 4)
            var acc = 0f
            for (j in a..b) acc += rms[j]
            sm[i] = acc / (b - a + 1)
        }

        val headCount = (n * 0.4).toInt()
        if (headCount < 1) return Levels(effectiveEndMs, null)
        val head = sm.copyOfRange(0, headCount).sortedArray()
        val ref = head[headCount / 2]
        if (ref <= 0.01f) return Levels(effectiveEndMs, null)

        val threshold = 0.55f * ref
        var j = last
        while (j > 0 && sm[j - 1] < threshold) j--
        val earliest = (n * 0.2).toInt()
        val startIdx = max(j, earliest)
        val outroMs = if (startIdx < last) startIdx * 100.0 else null
        return Levels(effectiveEndMs, outroMs)
    }

    // ------------------------------------------------------------------ internos

    private fun normalized(src: FloatArray): FloatArray {
        var acc = 0.0
        for (v in src) acc += v.toDouble() * v
        val rms = sqrt(acc / src.size)
        val gain = if (rms > 1e-5) min(100.0, 0.2 / rms).toFloat() else 1f
        return FloatArray(src.size) { src[it] * gain }
    }

    /** Envolvente de onsets por frames de HOP muestras (ventana WIN). Devuelve null si no hay frames suficientes. */
    private fun onsetEnvelope(x: FloatArray, sampleRate: Int): DoubleArray? {
        val nf = (x.size - WIN) / HOP + 1
        if (nf < 8) return null

        // Paso bajo de un polo para aislar bombo/bajo
        val low = FloatArray(x.size)
        var acc = 0f
        for (i in x.indices) {
            acc += 0.15f * (x[i] - acc)
            low[i] = acc
        }

        val logFull = DoubleArray(nf)
        val logLow = DoubleArray(nf)
        for (f in 0 until nf) {
            val base = f * HOP
            var ef = 0.0
            var el = 0.0
            for (i in 0 until WIN) {
                val a = x[base + i].toDouble()
                val b = low[base + i].toDouble()
                ef += a * a
                el += b * b
            }
            ef /= WIN
            el /= WIN
            logFull[f] = ln(1.0 + 1000.0 * ef)
            logLow[f] = ln(1.0 + 1000.0 * el)
        }

        val raw = DoubleArray(nf)
        for (f in 1 until nf) {
            val dFull = max(0.0, logFull[f] - logFull[f - 1])
            val dLow = max(0.0, logLow[f] - logLow[f - 1])
            raw[f] = 0.6 * dLow + 0.4 * dFull
        }

        // Suavizado [0.25, 0.5, 0.25]
        val sm = DoubleArray(nf)
        for (f in 0 until nf) {
            val prev = if (f > 0) raw[f - 1] else 0.0
            val next = if (f < nf - 1) raw[f + 1] else 0.0
            sm[f] = 0.25 * prev + 0.5 * raw[f] + 0.25 * next
        }

        // Resta de media móvil (~0.5 s) y rectificación
        return removeLocalMean(sm, sampleRate.toDouble() / HOP)
    }

    private fun removeLocalMean(sm: DoubleArray, frameRate: Double): DoubleArray {
        val w = (0.5 * frameRate).toInt() or 1
        val half = w / 2
        val n = sm.size
        val prefix = DoubleArray(n + 1)
        for (i in 0 until n) prefix[i + 1] = prefix[i] + sm[i]
        val out = DoubleArray(n)
        for (i in 0 until n) {
            val a = max(0, i - half)
            val b = min(n - 1, i + half)
            val m = (prefix[b + 1] - prefix[a]) / w // padding a cero, igual que el prototipo validado
            out[i] = max(0.0, sm[i] - m)
        }
        return out
    }

    private fun gridScore(env: DoubleArray, period: Double, phi: Double): Double {
        val n = env.size
        val count = ((n - 1 - phi) / period).toInt() + 1
        if (count <= 0) return 0.0
        var sum = 0.0
        for (k in 0 until count) {
            val pos = phi + k * period
            val i0 = floor(pos).toInt()
            val frac = pos - i0
            val i1 = min(i0 + 1, n - 1)
            sum += env[i0] * (1.0 - frac) + env[i1] * frac
        }
        return sum / count
    }

    private fun firstStrongIndex(env: DoubleArray, period: Double, phi: Double): Int {
        val n = env.size
        val count = ((n - 1 - phi) / period).toInt() + 1
        if (count <= 0) return 0
        val strengths = DoubleArray(count)
        for (k in 0 until count) {
            val center = (phi + k * period).roundToInt()
            val a = max(0, center - 2)
            val b = min(n, center + 3)
            var m = 0.0
            for (i in a until b) if (env[i] > m) m = env[i]
            strengths[k] = m
        }
        val sorted = strengths.sortedArray()
        val rank = 0.8 * (sorted.size - 1)
        val lo = floor(rank).toInt()
        val hi = min(lo + 1, sorted.size - 1)
        val ref = sorted[lo] + (sorted[hi] - sorted[lo]) * (rank - lo)
        for (k in 0 until count) if (strengths[k] >= 0.4 * ref) return k
        return 0
    }
}

package com.projectdeathwish.remedy.audio.automix

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/** Los cuatro stems de HT-Demucs, ya promediados a mono (44,1 kHz). */
class Stems(val drums: FloatArray, val bass: FloatArray, val other: FloatArray, val vocals: FloatArray) {
    val size: Int get() = drums.size
}

/**
 * Separación con HT-Demucs (ONNX): trocea el audio estéreo en segmentos de 7,8 s, normaliza cada uno como hace
 * `apply_model` de Demucs, ejecuta el modelo y recompone con solape y pesos triangulares.
 *
 * Optimizado para móvil:
 * - Si el tramo cabe en 1 segmento (`total <= SEGMENT`) y `overlap == 0f`, omite la ponderación triangular y la
 *   división de pesos por muestra, reduciendo asignaciones y ancho de banda de memoria a la mitad.
 */
class DemucsEngine(private val runSegment: (FloatArray) -> FloatArray) {

    /** Tiempo de cálculo por segundo de audio del último segmento (null si no se ha corrido). */
    var lastRtf: Double? = null
        private set

    fun separate(left: FloatArray, right: FloatArray, overlap: Float = 0f, alive: () -> Boolean = { true }): Stems? {
        require(left.size == right.size)
        val total = left.size
        if (total == 0) {
            return Stems(FloatArray(0), FloatArray(0), FloatArray(0), FloatArray(0))
        }
        val starts = segmentStarts(total, overlap)
        val singlePass = starts.size == 1 && overlap <= 0f
        val acc = Array(STEMS) { FloatArray(total) }
        val weightSum = if (singlePass) null else FloatArray(total)
        val weight = if (singlePass) null else triangle(SEGMENT)
        val input = FloatArray(2 * SEGMENT)

        for (start in starts) {
            if (!alive()) return null
            val len = min(SEGMENT, total - start)
            java.util.Arrays.fill(input, 0f)
            System.arraycopy(left, start, input, 0, len)
            System.arraycopy(right, start, input, SEGMENT, len)

            // Normalización por segmento: (x − media) / desviación, sobre el promedio de los dos canales
            var mean = 0.0
            for (i in 0 until SEGMENT) mean += 0.5 * (input[i] + input[SEGMENT + i])
            mean /= SEGMENT
            var variance = 0.0
            for (i in 0 until SEGMENT) {
                val d = 0.5 * (input[i] + input[SEGMENT + i]) - mean
                variance += d * d
            }
            val std = sqrt(variance / SEGMENT)
            if (std < SILENT_STD) {
                if (!singlePass && weightSum != null && weight != null) {
                    for (i in 0 until len) weightSum[start + i] += weight[i]
                }
                continue
            }
            val invStd = (1.0 / std).toFloat()
            val meanF = mean.toFloat()
            for (i in input.indices) input[i] = (input[i] - meanF) * invStd

            val t0 = System.nanoTime()
            val out = runSegment(input)
            lastRtf = (System.nanoTime() - t0) / 1e9 / (SEGMENT / SAMPLE_RATE.toDouble())
            require(out.size >= STEMS * 2 * SEGMENT) { "Demucs devolvió ${out.size} valores" }

            val stdF = std.toFloat()
            if (singlePass) {
                for (s in 0 until STEMS) {
                    val base = s * 2 * SEGMENT
                    val target = acc[s]
                    for (i in 0 until len) {
                        val m = 0.5f * (out[base + i] + out[base + SEGMENT + i])
                        target[start + i] = m * stdF
                    }
                }
            } else {
                val w = weight!!
                val wSum = weightSum!!
                for (s in 0 until STEMS) {
                    val base = s * 2 * SEGMENT
                    val target = acc[s]
                    for (i in 0 until len) {
                        val m = 0.5f * (out[base + i] + out[base + SEGMENT + i])
                        target[start + i] += m * stdF * w[i]
                    }
                }
                for (i in 0 until len) wSum[start + i] += w[i]
            }
        }

        if (!singlePass && weightSum != null) {
            for (s in 0 until STEMS) {
                val a = acc[s]
                for (i in 0 until total) if (weightSum[i] > 0f) a[i] /= weightSum[i]
            }
        }
        return Stems(drums = acc[0], bass = acc[1], other = acc[2], vocals = acc[3])
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        const val SEGMENT = 343_980 // 7,8 s: lo que espera el modelo
        const val STEMS = 4
        private const val SILENT_STD = 1e-5

        /** Inicios de segmento que cubren [total] muestras con el solape pedido (0..0,5). */
        fun segmentStarts(total: Int, overlap: Float): IntArray {
            if (total <= SEGMENT) return intArrayOf(0)
            val stride = max(1, (SEGMENT * (1f - overlap.coerceIn(0f, 0.5f))).toInt())
            val starts = ArrayList<Int>()
            var s = 0
            while (true) {
                starts += s
                if (s + SEGMENT >= total) break
                s += stride
            }
            return starts.toIntArray()
        }

        /** Pesos triangulares de Demucs (suben 1..mitad y bajan); nunca valen 0, así toda muestra queda cubierta. */
        fun triangle(n: Int): FloatArray {
            val w = FloatArray(n)
            val half = n / 2
            for (i in 0 until half) w[i] = (i + 1).toFloat()
            for (i in half until n) w[i] = (n - i).toFloat()
            return w
        }
    }
}

/** Envoltorio de ONNX Runtime para HT-Demucs. Se abre al usarlo y se cierra después: ~1 GB de RAM por segmento. */
class DemucsOrt(private val model: OrtModel) {
    private val inputName = model.inputNames.firstOrNull { it.equals("mix", true) } ?: model.inputNames.first()

    val engine = DemucsEngine { input ->
        val out = model.run(inputName, input, longArrayOf(1, 2, DemucsEngine.SEGMENT.toLong()))
        (out["stems"] ?: out.values.first()).data
    }
}

/** Qué hay en un tramo de audio según los stems. Lógica pura. */
object StemAnalysis {
    private const val BLOCK_MS = 500
    private const val VOCAL_FLOOR_DB = -42f
    private const val VOCAL_BELOW_MIX_DB = 20f

    private fun energy(x: FloatArray): Double {
        var e = 0.0
        for (v in x) e += v.toDouble() * v
        return e
    }

    private fun blockDb(x: FloatArray, from: Int, len: Int): Float {
        var e = 0.0
        for (i in from until from + len) e += x[i].toDouble() * x[i]
        return (10.0 * log10(e / len + 1e-12)).toFloat()
    }

    /**
     * @param startMs instante de la pista en que empieza [stems] (para dar los tiempos de voz en ms de la pista)
     * @param mix la mezcla original mono del mismo tramo (referencia del volumen de la voz)
     */
    fun describe(stems: Stems, mix: FloatArray, sampleRate: Int, startMs: Int): StemWindow {
        val n = stems.size
        val e = doubleArrayOf(energy(stems.drums), energy(stems.bass), energy(stems.vocals), energy(stems.other))
        val sum = e.sum().coerceAtLeast(1e-12)

        val block = sampleRate * BLOCK_MS / 1000
        val blocks = n / block
        var active = 0
        var first = -1
        var last = -1
        for (b in 0 until blocks) {
            val from = b * block
            val vDb = blockDb(stems.vocals, from, block)
            val mDb = blockDb(mix, from, block)
            if (vDb > VOCAL_FLOOR_DB && vDb > mDb - VOCAL_BELOW_MIX_DB) {
                active++
                if (first < 0) first = b
                last = b
            }
        }
        return StemWindow(
            drums = (e[0] / sum).toFloat(),
            bass = (e[1] / sum).toFloat(),
            vocals = (e[2] / sum).toFloat(),
            other = (e[3] / sum).toFloat(),
            vocalActive = if (blocks > 0) active.toFloat() / blocks else 0f,
            vocalFirstMs = if (first >= 0) startMs + first * BLOCK_MS else null,
            vocalLastMs = if (last >= 0) startMs + (last + 1) * BLOCK_MS else null,
            startMs = startMs,
            endMs = startMs + (n.toLong() * 1000 / sampleRate).toInt(),
        )
    }

    /** Distancia (0..1) entre el reparto de energía de dos ventanas de stems: 0 = igual textura, 1 = opuesta. */
    fun distance(a: StemWindow, b: StemWindow): Float =
        0.5f * (abs(a.drums - b.drums) + abs(a.bass - b.bass) + abs(a.vocals - b.vocals) + abs(a.other - b.other))
}

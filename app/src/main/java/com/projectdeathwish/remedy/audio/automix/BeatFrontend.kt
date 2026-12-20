package com.projectdeathwish.remedy.audio.automix

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** FFT compleja radix-2 en el sitio (tamaño potencia de 2), con tablas precalculadas. Lógica pura. */
class Fft(val size: Int) {
    private val cosT = FloatArray(size / 2)
    private val sinT = FloatArray(size / 2)
    private val rev = IntArray(size)

    init {
        require(size >= 2 && size and (size - 1) == 0) { "el tamaño debe ser potencia de 2" }
        for (i in 0 until size / 2) {
            val a = -2.0 * PI * i / size
            cosT[i] = cos(a).toFloat()
            sinT[i] = sin(a).toFloat()
        }
        val bits = Integer.numberOfTrailingZeros(size)
        for (i in 0 until size) rev[i] = Integer.reverse(i) ushr (32 - bits)
    }

    fun transform(re: FloatArray, im: FloatArray) {
        for (i in 0 until size) {
            val j = rev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var half = 1
        while (half < size) {
            val step = size / (half * 2)
            var start = 0
            while (start < size) {
                var k = 0
                for (j in start until start + half) {
                    val wr = cosT[k]
                    val wi = sinT[k]
                    val xr = re[j + half] * wr - im[j + half] * wi
                    val xi = re[j + half] * wi + im[j + half] * wr
                    re[j + half] = re[j] - xr
                    im[j + half] = im[j] - xi
                    re[j] += xr
                    im[j] += xi
                    k += step
                }
                start += half * 2
            }
            half *= 2
        }
    }
}

/** STFT de magnitud sobre una señal mono, con las convenciones de torch (center=true, relleno por reflejo). */
class Stft(private val nFft: Int, private val hop: Int, private val window: FloatArray) {
    private val fft = Fft(nFft)
    val bins = nFft / 2 + 1

    init {
        require(window.size == nFft)
    }

    fun frameCount(samples: Int) = 1 + samples / hop

    private fun reflect(i: Int, n: Int): Int {
        var k = i
        if (n == 1) return 0
        while (k < 0 || k >= n) {
            if (k < 0) k = -k
            if (k >= n) k = 2 * (n - 1) - k
        }
        return k
    }

    /** Llama a [consume] con cada fotograma: su índice y las [bins] magnitudes |X[k]|. */
    fun magnitudes(x: FloatArray, count: Int, consume: (Int, FloatArray) -> Unit) {
        val re = FloatArray(nFft)
        val im = FloatArray(nFft)
        val mag = FloatArray(bins)
        val pad = nFft / 2
        for (f in 0 until frameCount(count)) {
            val origin = f * hop - pad
            for (i in 0 until nFft) {
                val idx = origin + i
                val v = if (idx in 0 until count) x[idx] else x[reflect(idx, count)]
                re[i] = v * window[i]
                im[i] = 0f
            }
            fft.transform(re, im)
            for (k in 0 until bins) mag[k] = sqrt(re[k] * re[k] + im[k] * im[k])
            consume(f, mag)
        }
    }

    companion object {
        /** Ventana de Hann PERIÓDICA (la de torch por defecto). */
        fun hannPeriodic(n: Int) = FloatArray(n) { (0.5 - 0.5 * cos(2.0 * PI * it / n)).toFloat() }
    }
}

/**
 * Espectrograma de entrada de Beat This!: mono a 22 050 Hz → STFT (1024, salto 441) → |X| / √1024 → filtros mel
 * (128, del archivo `.bin`) → log1p(1000·x). Salida: fotogramas × 128, fila a fila, 50 fotogramas por segundo.
 */
class BeatFrontend(private val melFilterbank: FloatArray) {

    private val stft = Stft(N_FFT, HOP, Stft.hannPeriodic(N_FFT))

    init {
        require(melFilterbank.size == (N_FFT / 2 + 1) * MELS) { "banco mel con tamaño inesperado: ${melFilterbank.size}" }
    }

    fun frameCount(samples: Int) = stft.frameCount(samples)

    fun compute(mono: FloatArray, count: Int): FloatArray {
        require(count > N_FFT / 2) { "audio demasiado corto" }
        val frames = stft.frameCount(count)
        val out = FloatArray(frames * MELS)
        val scale = 1f / sqrt(N_FFT.toFloat())
        val mel = FloatArray(MELS)
        stft.magnitudes(mono, count) { f, mag ->
            java.util.Arrays.fill(mel, 0f)
            for (k in mag.indices) {
                val m = mag[k] * scale
                if (m == 0f) continue
                val row = k * MELS
                for (j in 0 until MELS) mel[j] += m * melFilterbank[row + j]
            }
            val base = f * MELS
            for (j in 0 until MELS) out[base + j] = ln(1.0 + 1000.0 * mel[j]).toFloat()
        }
        return out
    }

    companion object {
        const val SAMPLE_RATE = 22_050
        const val N_FFT = 1024
        const val HOP = 441
        const val MELS = 128
        const val FPS = 50.0

        /** Lee el `.bin` (float32 little-endian) a un arreglo. */
        fun parseFilterbank(bytes: ByteArray): FloatArray {
            val buf = java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
            return FloatArray(buf.remaining()).also { buf.get(it) }
        }
    }
}

/** Filtros mel estilo torchaudio (escala HTK, sin normalizar), para el frontend de LinkSeg. Lógica pura. */
object MelFilters {
    private fun hzToMel(f: Double) = 2595.0 * log10(1.0 + f / 700.0)
    private fun melToHz(m: Double) = 700.0 * (10.0.pow(m / 2595.0) - 1.0)

    /** Matriz [bins × mels] fila a fila. */
    fun htk(nFft: Int, mels: Int, sampleRate: Int, fMin: Double, fMax: Double): FloatArray {
        val bins = nFft / 2 + 1
        val allFreqs = DoubleArray(bins) { it * (sampleRate / 2.0) / (bins - 1) }
        val mMin = hzToMel(fMin)
        val mMax = hzToMel(fMax)
        val fPts = DoubleArray(mels + 2) { melToHz(mMin + (mMax - mMin) * it / (mels + 1)) }
        val out = FloatArray(bins * mels)
        for (m in 0 until mels) {
            val left = fPts[m]
            val center = fPts[m + 1]
            val right = fPts[m + 2]
            for (k in 0 until bins) {
                val down = -(left - allFreqs[k]) / (center - left)
                val up = (right - allFreqs[k]) / (right - center)
                out[k * mels + m] = max(0.0, min(down, up)).toFloat()
            }
        }
        return out
    }
}

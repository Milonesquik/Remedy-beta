package com.projectdeathwish.remedy.audio.automix

import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Frontend de LinkSeg: mono a 22 050 Hz → STFT (1024, salto 256, potencia 2) → 64 mels (HTK, 0–11 025 Hz) → dB.
 * Después se recorta una ventana de 64×64 centrada en cada pulso. Lógica pura.
 *
 * OJO: el autor del modelo no documenta el recorte ni la normalización; esto es la lectura más natural
 * (ventana de 64 fotogramas centrada en el pulso, sin normalizar extra). Por eso la estructura se marca como
 * experimental y se descarta si el resultado no es verosímil ([StructureDecoder.decode]).
 */
class StructureFrontend {
    private val stft = Stft(N_FFT, HOP, Stft.hannPeriodic(N_FFT))
    private val mel = MelFilters.htk(N_FFT, MELS, SAMPLE_RATE, 0.0, SAMPLE_RATE / 2.0)

    /** Espectrograma en dB, fotograma a fotograma: [frames × MELS]. */
    fun melDb(mono: FloatArray, count: Int): FloatArray {
        val frames = stft.frameCount(count)
        val out = FloatArray(frames * MELS)
        val acc = FloatArray(MELS)
        stft.magnitudes(mono, count) { f, mag ->
            java.util.Arrays.fill(acc, 0f)
            for (k in mag.indices) {
                val p = mag[k] * mag[k]
                if (p == 0f) continue
                val row = k * MELS
                for (m in 0 until MELS) acc[m] += p * mel[row + m]
            }
            for (m in 0 until MELS) out[f * MELS + m] = (10.0 * log10(max(acc[m].toDouble(), 1e-10))).toFloat()
        }
        return out
    }

    /** Una ventana [MELS × WINDOW] (mel en filas, tiempo en columnas) por cada pulso, una tras otra. */
    fun beatWindows(melDb: FloatArray, beatsMs: List<Int>): FloatArray {
        val frames = melDb.size / MELS
        val out = FloatArray(beatsMs.size * MELS * WINDOW)
        for ((n, ms) in beatsMs.withIndex()) {
            val center = (ms / 1000.0 * SAMPLE_RATE / HOP).roundToInt()
            val base = n * MELS * WINDOW
            for (j in 0 until WINDOW) {
                val f = center - WINDOW / 2 + j
                for (m in 0 until MELS) {
                    out[base + m * WINDOW + j] = if (f in 0 until frames) melDb[f * MELS + m] else FLOOR_DB
                }
            }
        }
        return out
    }

    companion object {
        const val SAMPLE_RATE = 22_050
        const val N_FFT = 1024
        const val HOP = 256
        const val MELS = 64
        const val WINDOW = 64
        const val FLOOR_DB = -100f
    }
}

/** De las salidas de LinkSeg (fronteras y etiquetas por pulso) a secciones con tiempos. Lógica pura. */
object StructureDecoder {
    const val LABELS = 7
    private const val BOUNDARY_THRESHOLD = 0.5f
    private const val MIN_SECTION_BEATS = 8
    private const val MIN_SECTIONS = 3

    /**
     * @param bound probabilidad (0..1) de frontera entre el pulso i y el i+1; tamaño N-1
     * @param logits etiquetas por pulso, N×7 en el orden de [SegmentLabel]
     * @return las secciones, o lista vacía si el resultado no es verosímil (menos de 3 secciones)
     */
    fun decode(beatsMs: List<Int>, bound: FloatArray, logits: FloatArray, durationMs: Long): List<Segment> {
        val n = beatsMs.size
        if (n < 4 || bound.size < n - 1 || logits.size < n * LABELS) return emptyList()

        // Candidatos: máximos locales sobre el umbral; se aceptan por fuerza respetando la distancia mínima
        val candidates = (0 until n - 1).filter { i ->
            val v = bound[i]
            v > BOUNDARY_THRESHOLD &&
                (i == 0 || v >= bound[i - 1]) && (i == n - 2 || v > bound[i + 1])
        }.sortedByDescending { bound[it] }
        val accepted = ArrayList<Int>()
        for (c in candidates) {
            if (accepted.all { kotlin.math.abs(it - c) >= MIN_SECTION_BEATS }) accepted += c
        }
        // La sección empieza en el pulso siguiente a la frontera; un trozo inicial/final demasiado corto se descarta
        val starts = (listOf(0) + accepted.sorted().map { it + 1 }).distinct().filter { it in 0 until n }.toMutableList()
        if (starts.size >= 2 && starts[1] < MIN_SECTION_BEATS) starts.removeAt(1)
        if (starts.size >= 2 && n - starts.last() < MIN_SECTION_BEATS) starts.removeAt(starts.lastIndex)

        val segments = ArrayList<Segment>()
        for ((s, from) in starts.withIndex()) {
            val to = if (s + 1 < starts.size) starts[s + 1] else n
            val label = majority(logits, from, to)
            val startMs = if (s == 0) 0 else beatsMs[from]
            val endMs = if (s + 1 < starts.size) beatsMs[to] else durationMs.toInt()
            if (endMs > startMs) segments += Segment(startMs, endMs, label)
        }
        return if (segments.size >= MIN_SECTIONS) segments else emptyList()
    }

    private fun majority(logits: FloatArray, from: Int, to: Int): SegmentLabel {
        val sum = FloatArray(LABELS)
        for (b in from until to) {
            var maxLogit = Float.NEGATIVE_INFINITY
            for (k in 0 until LABELS) maxLogit = max(maxLogit, logits[b * LABELS + k])
            var z = 0f
            val e = FloatArray(LABELS)
            for (k in 0 until LABELS) {
                e[k] = exp(logits[b * LABELS + k] - maxLogit)
                z += e[k]
            }
            for (k in 0 until LABELS) sum[k] += e[k] / z
        }
        var best = 0
        for (k in 1 until LABELS) if (sum[k] > sum[best]) best = k
        return SegmentLabel.entries[best]
    }
}

/** LinkSeg (7 clases) con ONNX Runtime. Necesita los pulsos de Beat This!. */
class StructureAnalyzer(private val model: OrtModel) {
    private val frontend = StructureFrontend()
    private val inputName = model.inputNames.firstOrNull { it.equals("mel", true) } ?: model.inputNames.first()

    fun analyze(mono: FloatArray, count: Int, beatsMs: List<Int>, durationMs: Long): List<Segment> {
        if (beatsMs.size < 16) return emptyList()
        val spec = frontend.melDb(mono, count)
        val windows = frontend.beatWindows(spec, beatsMs)
        val n = beatsMs.size.toLong()
        val out = model.run(
            inputName,
            windows,
            longArrayOf(n, 1, StructureFrontend.MELS.toLong(), StructureFrontend.WINDOW.toLong()),
        )
        val bound = out.entries.firstOrNull { it.key.contains("bound", true) }?.value?.data
        val label = out.entries.firstOrNull { it.key.contains("label", true) }?.value?.data
        if (bound == null || label == null) throw IllegalStateException("LinkSeg: salidas inesperadas ${out.keys}")
        return StructureDecoder.decode(beatsMs, bound, label, durationMs)
    }
}

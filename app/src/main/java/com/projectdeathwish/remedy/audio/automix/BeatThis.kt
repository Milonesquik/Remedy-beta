package com.projectdeathwish.remedy.audio.automix

import kotlin.math.abs
import kotlin.math.roundToInt

/** Pulsos y tiempos fuertes, en ms desde el inicio de la pista. */
class BeatResult(val beatsMs: List<Int>, val downbeatsMs: List<Int>)

/** Una ventana de inferencia: [start] puede ser negativo (se rellena con ceros) y solo se conserva [keepFrom, keepTo). */
class Chunk(val start: Int, val keepFrom: Int, val keepTo: Int)

/**
 * Cómo trocear un espectrograma largo para Beat This! (que se entrena con ventanas de 30 s): ventanas de 1500
 * fotogramas con 6 de borde a cada lado; de cada una solo se guarda el centro, donde el modelo tiene contexto.
 * Lógica pura.
 */
object BeatChunks {
    const val LENGTH = 1500
    const val BORDER = 6
    const val STEP = LENGTH - 2 * BORDER

    fun plan(totalFrames: Int): List<Chunk> {
        if (totalFrames <= 0) return emptyList()
        val chunks = ArrayList<Chunk>()
        var core = 0
        while (core < totalFrames) {
            chunks += Chunk(core - BORDER, core, minOf(core + STEP, totalFrames))
            core += STEP
        }
        return chunks
    }

    /**
     * Ejecuta [predict] (espectrograma de LENGTH×[mels] → logits de pulso y de tiempo fuerte, LENGTH cada uno) sobre cada
     * ventana y cose los centros en dos arreglos de [totalFrames] logits.
     */
    fun run(
        spectrogram: FloatArray,
        totalFrames: Int,
        mels: Int,
        predict: (FloatArray) -> Pair<FloatArray, FloatArray>,
    ): Pair<FloatArray, FloatArray> {
        val beat = FloatArray(totalFrames)
        val down = FloatArray(totalFrames)
        val input = FloatArray(LENGTH * mels)
        for (chunk in plan(totalFrames)) {
            java.util.Arrays.fill(input, 0f)
            for (i in 0 until LENGTH) {
                val frame = chunk.start + i
                if (frame < 0 || frame >= totalFrames) continue
                System.arraycopy(spectrogram, frame * mels, input, i * mels, mels)
            }
            val (b, d) = predict(input)
            require(b.size >= LENGTH && d.size >= LENGTH) { "el modelo devolvió ${b.size}/${d.size} logits, se esperaban $LENGTH" }
            for (frame in chunk.keepFrom until chunk.keepTo) {
                beat[frame] = b[frame - chunk.start]
                down[frame] = d[frame - chunk.start]
            }
        }
        return beat to down
    }
}

/** Convierte los logits de Beat This! en tiempos (el posprocesado "mínimo" de los autores). Lógica pura. */
object BeatPostProcessor {
    private const val PEAK_RADIUS = 3

    /** Máximos locales con logit > 0 en una ventana de ±3 fotogramas; picos a ≤1 fotograma se funden en uno. */
    fun peaks(logits: FloatArray): List<Double> {
        val raw = ArrayList<Int>()
        for (i in logits.indices) {
            val v = logits[i]
            if (v <= 0f) continue
            var isMax = true
            for (j in maxOf(0, i - PEAK_RADIUS)..minOf(logits.lastIndex, i + PEAK_RADIUS)) {
                // En empate gana el primero (así una meseta da un solo pico)
                if (logits[j] > v || (logits[j] == v && j < i)) {
                    isMax = false
                    break
                }
            }
            if (isMax) raw += i
        }
        val merged = ArrayList<Double>()
        var group = ArrayList<Int>()
        for (p in raw) {
            if (group.isNotEmpty() && p - group.last() > 1) {
                merged += group.average()
                group = ArrayList()
            }
            group += p
        }
        if (group.isNotEmpty()) merged += group.average()
        return merged
    }

    fun toResult(beatLogits: FloatArray, downbeatLogits: FloatArray, originMs: Double = 0.0): BeatResult {
        val msPerFrame = 1000.0 / BeatFrontend.FPS
        val beats = peaks(beatLogits).map { it * msPerFrame + originMs }
        if (beats.isEmpty()) return BeatResult(emptyList(), emptyList())
        val downs = peaks(downbeatLogits).map { it * msPerFrame + originMs }
        // Cada tiempo fuerte se "pega" al pulso más cercano (un tiempo fuerte es un pulso)
        val snapped = downs.map { d -> beats.minByOrNull { abs(it - d) }!! }.distinct().sorted()
        return BeatResult(beats.map { it.roundToInt() }, snapped.map { it.roundToInt() })
    }
}

/** Beat This! (CPJKU, ISMIR 2024) con ONNX Runtime: espectrograma → troceado → modelo → pulsos y tiempos fuertes. */
class BeatThisTracker(private val model: OrtModel, melFilterbank: FloatArray) {

    private val frontend = BeatFrontend(melFilterbank)
    private val inputName = model.inputNames.firstOrNull { it.contains("spect", ignoreCase = true) } ?: model.inputNames.first()

    /** @param mono audio mono a 22 050 Hz ([BeatFrontend.SAMPLE_RATE]) que empieza en [originMs] de la pista. */
    fun track(mono: FloatArray, count: Int, originMs: Double = 0.0): BeatResult {
        val spectrogram = frontend.compute(mono, count)
        val frames = spectrogram.size / BeatFrontend.MELS
        val (beat, down) = BeatChunks.run(spectrogram, frames, BeatFrontend.MELS) { input ->
            val out = model.run(inputName, input, longArrayOf(1, BeatChunks.LENGTH.toLong(), BeatFrontend.MELS.toLong()))
            val b = out.entries.firstOrNull { it.key.equals("beat", true) }?.value
                ?: throw IllegalStateException("Beat This!: no hay salida 'beat' (${out.keys})")
            val d = out.entries.firstOrNull { it.key.contains("down", true) }?.value
                ?: throw IllegalStateException("Beat This!: no hay salida 'downbeat' (${out.keys})")
            b.data to d.data
        }
        return BeatPostProcessor.toResult(beat, down, originMs)
    }
}

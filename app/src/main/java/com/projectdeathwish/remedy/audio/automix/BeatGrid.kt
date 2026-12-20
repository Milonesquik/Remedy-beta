package com.projectdeathwish.remedy.audio.automix

import kotlin.math.abs
import kotlin.math.roundToInt

/** Rejilla de pulsos ajustada a un tramo de la canción (todo en ms de la pista). */
data class FittedGrid(val bpm: Double, val periodMs: Double, val refBeatMs: Double, val beatsUsed: Int)

/** Matemática de pulsos a partir de los tiempos que da Beat This! (lógica pura). */
object BeatMath {

    private fun median(values: List<Double>): Double {
        val s = values.sorted()
        return if (s.size % 2 == 1) s[s.size / 2] else (s[s.size / 2 - 1] + s[s.size / 2]) / 2.0
    }

    /** Tempo medio (BPM) de toda la lista de pulsos, por la mediana de los intervalos; 0 si hay muy pocos. */
    fun bpm(beatsMs: List<Int>): Float {
        if (beatsMs.size < 8) return 0f
        val intervals = beatsMs.zipWithNext { a, b -> (b - a).toDouble() }.filter { it > 0 }
        if (intervals.isEmpty()) return 0f
        return (60_000.0 / median(intervals)).toFloat()
    }

    /** Pulsos por compás: mediana de los pulsos entre tiempos fuertes consecutivos (2..7; 4 si no se sabe). */
    fun beatsPerBar(beatsMs: List<Int>, downbeatsMs: List<Int>): Int {
        if (downbeatsMs.size < 3 || beatsMs.isEmpty()) return 4
        val counts = downbeatsMs.zipWithNext { a, b -> beatsMs.count { it >= a && it < b }.toDouble() }
        if (counts.isEmpty()) return 4
        return median(counts).roundToInt().coerceIn(2, 7)
    }

    /**
     * Ajusta una rejilla (periodo + fase) por mínimos cuadrados a los pulsos de [fromMs, toMs].
     * `refBeatMs` es el último pulso de la rejilla dentro del tramo (la mejor referencia para extrapolar hacia el final)
     * si [refAtEnd], o el primero si no. Null si hay menos de 8 pulsos en el tramo.
     */
    fun fitGrid(beatsMs: List<Int>, fromMs: Int, toMs: Int, refAtEnd: Boolean): FittedGrid? {
        val t = beatsMs.filter { it in fromMs..toMs }.map { it.toDouble() }
        if (t.size < 8) return null
        val p0 = median(t.zipWithNext { a, b -> b - a }.filter { it > 0 }.ifEmpty { return null })
        if (p0 <= 0.0) return null

        // Número de pulso (puede haber huecos si el modelo se saltó alguno). Se cuenta intervalo a intervalo: redondear
        // contra el primer pulso acumularía el error de p0 y se desfasaría a partir de un par de minutos de pulsos.
        val k = DoubleArray(t.size)
        for (i in 1 until t.size) k[i] = k[i - 1] + maxOf(1.0, ((t[i] - t[i - 1]) / p0).roundToInt().toDouble())
        val n = t.size.toDouble()
        val sk = k.sum()
        val st = t.sum()
        val skk = k.sumOf { it * it }
        val skt = k.indices.sumOf { k[it] * t[it] }
        val denom = n * skk - sk * sk
        if (abs(denom) < 1e-9) return null
        val period = (n * skt - sk * st) / denom
        val ref0 = (st - period * sk) / n
        if (period <= 0.0) return null

        val ref = if (refAtEnd) ref0 + period * k.last() else ref0 + period * k.first()
        return FittedGrid(60_000.0 / period, period, ref, t.size)
    }

    /** Primer tiempo fuerte a partir de [afterMs] (o null). */
    fun firstDownbeatAtOrAfter(downbeatsMs: List<Int>, afterMs: Int): Int? = downbeatsMs.firstOrNull { it >= afterMs }

    /** Tiempo fuerte más cercano a [targetMs] que no sea anterior a [targetMs] - [slackMs]; null si no hay. */
    fun nearestDownbeat(downbeatsMs: List<Int>, targetMs: Double, slackMs: Int = 0): Int? =
        downbeatsMs.filter { it >= targetMs - slackMs }.minByOrNull { abs(it - targetMs) }
}

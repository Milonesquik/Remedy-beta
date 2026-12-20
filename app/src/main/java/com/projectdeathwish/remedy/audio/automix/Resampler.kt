package com.projectdeathwish.remedy.audio.automix

/**
 * Remuestreo por promedio de área (filtro de caja exacto) en STREAMING: se le dan muestras una a una y va soltando las
 * del nuevo ritmo. Así se decodifica una canción entera sin guardar una copia gigante a la frecuencia original.
 */
class StreamResampler(srcRate: Int, dstRate: Int, private val sink: (Float) -> Unit) {

    private val ratio = srcRate.toDouble() / dstRate
    private var acc = 0.0
    private var covered = 0.0

    init {
        require(srcRate > 0 && dstRate > 0) { "frecuencias inválidas" }
    }

    fun push(x: Float) {
        var remaining = 1.0
        while (remaining > 1e-12) {
            val need = ratio - covered
            if (remaining < need) {
                acc += x * remaining
                covered += remaining
                remaining = 0.0
            } else {
                acc += x * need
                sink((acc / ratio).toFloat())
                acc = 0.0
                covered = 0.0
                remaining -= need
            }
        }
    }
}

object Resampler {

    /** Convierte [count] muestras de [src] (a [srcRate] Hz) a [dstRate] Hz. */
    fun resample(src: FloatArray, count: Int, srcRate: Int, dstRate: Int): FloatArray {
        val n = count.coerceIn(0, src.size)
        if (srcRate == dstRate) return src.copyOf(n)
        val out = FloatBuf((n.toLong() * dstRate / srcRate).toInt() + 16)
        val rs = StreamResampler(srcRate, dstRate) { out.add(it) }
        for (i in 0 until n) rs.push(src[i])
        return out.toArray()
    }
}

/** Lista de floats que crece sola (sin cajas ni copias por muestra). */
class FloatBuf(initial: Int = 1 shl 16) {
    private var data = FloatArray(maxOf(16, initial))
    var size = 0
        private set

    fun add(v: Float) {
        if (size == data.size) data = data.copyOf(size * 2)
        data[size++] = v
    }

    fun toArray(): FloatArray = data.copyOf(size)
}

package com.projectdeathwish.remedy.audio.dsp

import com.projectdeathwish.remedy.domain.model.EQ_BAND_COUNT
import com.projectdeathwish.remedy.domain.model.EQ_BAND_HZ
import com.projectdeathwish.remedy.domain.model.RemedySettings
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Lo que el procesador de audio necesita saber, ya resuelto: se publica entero (inmutable) en un [EqBus] y el hilo de
 * audio lo lee sin bloqueos.
 */
class EqParams(
    val enabled: Boolean,
    /** Ganancia (dB) de cada banda. */
    val gainsDb: FloatArray,
    /** Preamplificador total (dB) ya con la protección anticlip aplicada. */
    val totalPreampDb: Float,
    /** Suaviza los picos que aun así pasen de la raya (un limitador suave en vez de recortarlos en seco). */
    val softClip: Boolean,
) {
    companion object {
        val OFF = EqParams(false, FloatArray(EQ_BAND_COUNT), 0f, false)

        /** Parte del refuerzo máximo de la curva que la protección anticlip compensa bajando el volumen. */
        const val ANTICLIP_HEADROOM = 0.6f

        fun from(settings: RemedySettings): EqParams {
            val gains = FloatArray(EQ_BAND_COUNT) { settings.eqGains.getOrElse(it) { 0f } }
            val pre = if (settings.eqAntiClip) {
                // Se baja el volumen general el 60 % del refuerzo máximo de la curva (bajarlo el 100 % dejaría la música
                // floja: los picos del refuerzo casi nunca coinciden con los picos de la canción) y el limitador suave
                // recoge lo que quede. El preamp manual solo puede bajar de ahí, nunca subir.
                minOf(settings.eqPreampDb, -ANTICLIP_HEADROOM * EqMath.peakBoostDb(gains))
            } else {
                settings.eqPreampDb
            }
            return EqParams(settings.eqEnabled, gains, pre, settings.eqAntiClip)
        }
    }
}

/** Punto de encuentro entre los ajustes (hilo principal) y los procesadores de los dos decks (hilo de audio). */
class EqBus {
    @Volatile
    var params: EqParams = EqParams.OFF
}

/** Matemáticas del ecualizador: filtros "peaking" (RBJ) y su respuesta en frecuencia. */
object EqMath {
    /** Q de cada banda: ~1 octava de ancho, para que las bandas vecinas se mezclen sin huecos ni picos. */
    const val BAND_Q = 1.2

    /** Coeficientes normalizados (b0, b1, b2, a1, a2) de un filtro peaking. */
    fun peaking(sampleRate: Double, freqHz: Double, gainDb: Double, q: Double = BAND_Q): DoubleArray {
        val a = 10.0.pow(gainDb / 40.0)
        val w0 = 2.0 * PI * freqHz / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * q)
        val a0 = 1.0 + alpha / a
        return doubleArrayOf(
            (1.0 + alpha * a) / a0,
            -2.0 * cosW / a0,
            (1.0 - alpha * a) / a0,
            -2.0 * cosW / a0,
            (1.0 - alpha / a) / a0,
        )
    }

    /** Respuesta (dB) de un biquad en la frecuencia [freqHz]. */
    fun magnitudeDb(c: DoubleArray, sampleRate: Double, freqHz: Double): Double {
        val w = 2.0 * PI * freqHz / sampleRate
        val cw = cos(w)
        val c2w = cos(2.0 * w)
        val sw = sin(w)
        val s2w = sin(2.0 * w)
        val numRe = c[0] + c[1] * cw + c[2] * c2w
        val numIm = -(c[1] * sw + c[2] * s2w)
        val denRe = 1.0 + c[3] * cw + c[4] * c2w
        val denIm = -(c[3] * sw + c[4] * s2w)
        val num = numRe * numRe + numIm * numIm
        val den = denRe * denRe + denIm * denIm
        return 10.0 * log10(max(num / den, 1e-12))
    }

    /** Respuesta total (dB) de la curva de [gainsDb] en [freqHz]: la suma de las bandas (en dB se suman). */
    fun responseDb(gainsDb: FloatArray, freqHz: Float, sampleRate: Double = 48000.0): Float {
        var total = 0.0
        for (band in 0 until EQ_BAND_COUNT) {
            val g = gainsDb[band]
            if (g > -0.01f && g < 0.01f) continue
            total += magnitudeDb(peaking(sampleRate, EQ_BAND_HZ[band].toDouble(), g.toDouble()), sampleRate, freqHz.toDouble())
        }
        return total.toFloat()
    }

    /** El mayor refuerzo (dB, nunca negativo) de la curva en todo el espectro audible. */
    fun peakBoostDb(gainsDb: FloatArray): Float {
        var peak = 0f
        var f = 20f
        val step = 2f.pow(1f / 6f)
        while (f <= 20000f) {
            peak = max(peak, responseDb(gainsDb, f))
            f *= step
        }
        return peak
    }

    fun dbToLinear(db: Double): Double = 10.0.pow(db / 20.0)
}

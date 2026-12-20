package com.projectdeathwish.remedy.audio.masterdj

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

/** Curvas de mezcla en función del progreso t (0..1). */
object MixCurves {

    // ------------------------------------------------------------------ crossfade clásico

    /** Potencia constante: cos² + sin² = 1, sin bache de volumen en el centro. */
    fun outGain(t: Float): Float = cos(t.coerceIn(0f, 1f) * (PI / 2).toFloat())

    fun inGain(t: Float): Float = sin(t.coerceIn(0f, 1f) * (PI / 2).toFloat())

    // ------------------------------------------------------------------ corte limpio (estilos que chocan)
    //
    // La saliente se apaga durante el primer 60 % y la entrante sube durante el último 60 %: solo se tocan un instante
    // (hacia la mitad, los dos por debajo de -10 dB), sin la "sopa" de dos canciones distintas sonando a la vez.

    fun dipOutGain(t: Float): Float = outGain(t / 0.6f)

    fun dipInGain(t: Float): Float = inGain((t - 0.4f) / 0.6f)

    // ------------------------------------------------------------------ mezcla de DJ (beatmatch)
    //
    // Estructura (t = 0..1, el punto medio cae en un pulso porque la mezcla dura un número entero de pulsos):
    //   0.00 – 0.50  el entrante suena casi a tope pero SIN graves (paso-alto), el saliente sigue completo.
    //   0.47 – 0.53  intercambio de graves: al entrante se le abren los graves y al saliente se le cortan, de golpe.
    //   0.53 – 1.00  el saliente, ya sin graves, se va "lavando" (paso-alto subiendo + paso-bajo cerrándose) y se apaga.

    private const val SWAP_START = 0.47f
    private const val SWAP_END = 0.53f

    /** Frecuencia de corte de los graves durante el intercambio (Hz). */
    private const val BASS_KILL_HZ = 260f

    /** Margen de volumen mientras suenan los dos a la vez (evita sumar de más). */
    private const val OVERLAP_HEADROOM = 0.92f

    private fun smooth(x: Float): Float {
        val v = x.coerceIn(0f, 1f)
        return v * v * (3f - 2f * v)
    }

    /** Entrante: entra rápido (los graves ya van cortados) y llega a tope tras el intercambio. */
    fun djInGain(t: Float): Float {
        val rise = smooth(t / 0.22f)
        val finish = smooth((t - SWAP_END) / 0.2f)
        return OVERLAP_HEADROOM * rise + (1f - OVERLAP_HEADROOM) * finish
    }

    /** Saliente: se mantiene (con un poco de margen) hasta el intercambio y luego cae. */
    fun djOutGain(t: Float): Float {
        val head = 1f - (1f - OVERLAP_HEADROOM) * smooth(t / 0.22f)
        val tail = 1f - smooth((t - SWAP_END) / (1f - SWAP_END))
        return head * tail
    }

    /** Paso-alto del entrante: graves cortados hasta el intercambio y luego libres (0 = bypass). */
    fun djInHighPassHz(t: Float): Float {
        val hz = BASS_KILL_HZ * (1f - smooth((t - SWAP_START) / (SWAP_END - SWAP_START)))
        return if (hz < 22f) 0f else hz
    }

    /** Paso-alto del saliente: sin tocar hasta el intercambio, luego sin graves y subiendo hacia ~1,5 kHz. */
    fun djOutHighPassHz(t: Float): Float {
        if (t <= SWAP_START) return 0f
        if (t < SWAP_END) return BASS_KILL_HZ * smooth((t - SWAP_START) / (SWAP_END - SWAP_START))
        return BASS_KILL_HZ * 6f.pow((t - SWAP_END) / (1f - SWAP_END))
    }

    /** Paso-bajo del saliente: abierto hasta el intercambio y luego cerrándose de 18 kHz a ~2,5 kHz. */
    fun djOutLowPassHz(t: Float): Float {
        if (t <= SWAP_END) return 20_000f
        val k = (t - SWAP_END) / (1f - SWAP_END)
        return 18_000f * (2_500f / 18_000f).pow(k)
    }
}

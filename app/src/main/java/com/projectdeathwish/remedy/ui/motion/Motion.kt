package com.projectdeathwish.remedy.ui.motion

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.spring
import androidx.compose.runtime.MonotonicFrameClock
import kotlin.coroutines.coroutineContext
import kotlin.math.PI
import kotlinx.coroutines.withContext

/**
 * Resorte con los parámetros de SwiftUI: [response] es el periodo en segundos (más bajo = más rápido) y [damping] la
 * fracción de amortiguación (1 = sin rebote, menos de 1 = rebota). Con masa 1: rigidez = (2π / response)².
 */
fun <T> appleSpring(response: Float, damping: Float = 1f): SpringSpec<T> {
    val w = (2.0 * PI / response).toFloat()
    return spring(dampingRatio = damping, stiffness = w * w)
}

/**
 * Movimiento al estilo Apple: curvas suaves con arranque decidido y frenado largo.
 * Las transiciones de pantalla son lentas a propósito (850 ms) pero nunca pesadas.
 */
object Motion {
    /** Salida muy suave: rápido al inicio, frena largo (similar a la curva de push de iOS). */
    val Emphasized = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

    const val PageMs = 850
    const val FadeMs = 600

    /**
     * Hoja del reproductor (abrir y cerrar): medida fotograma a fotograma (60 fps) en el video de referencia. El borde de
     * arriba de la hoja sigue un resorte críticamente amortiguado (sin rebote): sale decidido (la mitad del camino en
     * ~60 ms), llega al 90 % a los ~190 ms y se asienta a los ~400 ms. Abrir es un poco más suave que cerrar.
     * El "empujón" inicial (progreso por segundo) es la velocidad con la que arranca el gesto de tocar: sin él el resorte
     * parte de cero y se siente perezoso al principio.
     */
    const val SheetOpenStiffness = 72.2f
    const val SheetCloseStiffness = 169.4f
    const val SheetOpenKick = 9.83f
    const val SheetCloseKick = 6.42f

    /** Fondo que se hunde detrás del reproductor (estilo Apple Music): escala final de las pantallas y oscurecido máximo. */
    const val RecedeScale = 0.94f
    const val RecedeDim = 0.40f

    /** Tope (progreso por segundo) de la velocidad que la hoja hereda si se interrumpe a mitad: evita que un tirón extremo rebase. */
    const val SheetMaxHandoffVelocity = 12f

    fun sheetOpenSpring() = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = SheetOpenStiffness,
        // Con el umbral por defecto (0,01) el último 1 % se completa de golpe
        visibilityThreshold = 0.0005f,
    )
    fun sheetCloseSpring() = spring(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = SheetCloseStiffness,
        // Con el umbral por defecto (0,01) el último 1 % se completa de golpe
        visibilityThreshold = 0.0005f,
    )

    /** Tope de tiempo por fotograma para las animaciones de la hoja (ver [withCappedFrames]). */
    const val SheetMaxFrameMs = 20L

    /** Pestañas: la pantalla que entra viene desde esta fracción del ancho; la que sale se retrae menos (paralaje). */
    const val TabSlideFraction = 0.22f
    const val TabExitSlideFraction = 0.10f

    /** Pestañas: la que entra crece desde esta escala y la que sale se encoge un poco (profundidad). */
    const val TabEnterScale = 0.95f
    const val TabExitScale = 0.96f

    /** Resorte de las pestañas: casi crítico, sin rebote visible, con llegada larga. Si cambias a mitad, retoma con su velocidad. */
    const val TabDamping = 0.9f
    const val TabStiffness = 190f

    /** El fundido también es un resorte (sin rebote) para que acompañe al movimiento en vez de ir por su cuenta. */
    const val TabFadeDamping = 1f
    const val TabFadeStiffness = 160f

    /** Cuánto se retrae la pantalla de abajo cuando Ajustes entra encima (fracción del ancho). */
    const val ParallaxFraction = 0.25f
}

/**
 * Reloj de fotogramas con TOPE por fotograma. Al arrancar la hoja del reproductor, el primer fotograma real es pesado
 * (se componen la burbuja, la portada y los títulos que viajan, y se prepara el shader) y tarda 50–70 ms. Compose cuenta
 * ese tiempo como animación ya transcurrida, así que el primer fotograma visible saltaba a la mitad del camino y el resto
 * iba "frenando": se sentía brusco. Con este reloj un fotograma largo avanza la animación como mucho [maxStepNanos],
 * de modo que el movimiento sale siempre desde el principio, aunque ese fotograma tarde.
 */
private class CappedFrameClock(
    private val base: MonotonicFrameClock,
    private val maxStepNanos: Long,
) : MonotonicFrameClock {
    private var lastReal = Long.MIN_VALUE
    private var virtual = 0L

    override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R = base.withFrameNanos { real ->
        virtual = if (lastReal == Long.MIN_VALUE) real else virtual + (real - lastReal).coerceIn(0L, maxStepNanos)
        lastReal = real
        onFrame(virtual)
    }
}

/** Ejecuta [block] con el reloj de fotogramas limitado (ver [CappedFrameClock]). */
suspend fun <T> withCappedFrames(maxStepMs: Long = Motion.SheetMaxFrameMs, block: suspend () -> T): T {
    val base = coroutineContext[MonotonicFrameClock] ?: return block()
    return withContext(CappedFrameClock(base, maxStepMs * 1_000_000L)) { block() }
}

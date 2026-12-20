package com.projectdeathwish.remedy.ui.haptics

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalView

/**
 * Vibración sutil con nombres por intención. Usa las constantes del sistema (`View.performHapticFeedback`) y cae a
 * una más simple en versiones viejas. Respeta el ajuste "vibrar al tocar" del teléfono.
 *
 * - [tap]: pulsaciones de botones (anterior, siguiente).
 * - [confirm]: acciones con estado (play/pausa, cambio de canción por gesto).
 * - [soft]: abrir/cerrar el reproductor.
 * - [tick]: marcas durante un gesto (umbral de cierre, cambio de precisión al arrastrar la barra, extremos).
 * - [gestureStart] / [gestureEnd]: tocar y soltar la barra de progreso.
 */
@Stable
class Haptics(private val view: View) {
    fun tap() = fire(HapticFeedbackConstants.VIRTUAL_KEY)

    fun confirm() = fire(if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.VIRTUAL_KEY)

    fun soft() = fire(HapticFeedbackConstants.CLOCK_TICK)

    fun tick() = fire(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK)

    fun gestureStart() = fire(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_START else HapticFeedbackConstants.CLOCK_TICK)

    fun gestureEnd() = fire(if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.GESTURE_END else HapticFeedbackConstants.CLOCK_TICK)

    private fun fire(constant: Int) {
        view.performHapticFeedback(constant)
    }
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}

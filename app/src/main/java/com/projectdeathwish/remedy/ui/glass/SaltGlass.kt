package com.projectdeathwish.remedy.ui.glass

import com.moriafly.salt.ui.material.rememberGlassInteractionState
import com.moriafly.salt.ui.material.glass
import com.moriafly.salt.ui.material.GlassInteractionState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.Modifier
import androidx.compose.runtime.remember
import androidx.compose.runtime.Composable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.compositionLocalOf
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.material.GlassEffect
import com.moriafly.salt.ui.material.GlassSource

/**
 * Migración al vidrio de Salt UI (Glass), por etapas. Interruptor general: con `false` todo vuelve al shader propio
 * (Liquid Glass de Remedy) sin tocar nada más.
 *
 * Etapa 1: la barra inferior y el marco del mini reproductor. El resto (burbuja de la hoja, lente del selector,
 * sliders, ejemplo de Ajustes) sigue con el shader propio hasta que esta etapa se vea bien.
 */
const val UseSaltGlass = true

/**
 * Lo que se ve detrás de las superficies de Salt Glass (fondo + pantallas). `null` = no hay Salt Glass en este árbol
 * y las superficies usan el shader propio.
 */
@OptIn(UnstableSaltUiApi::class)
val LocalSaltGlassSource = compositionLocalOf<GlassSource?> { null }

/**
 * Efecto de Salt Glass según el ajustador de estilo visual: del lado Liquid Glass, `Regular` (refracción); del lado
 * Frost, `Blur` (desenfoque con tinte, sin refracción).
 */
@OptIn(UnstableSaltUiApi::class)
fun saltGlassEffect(frost: Float): GlassEffect = if (frost <= 0.5f) GlassEffect.Regular() else GlassEffect.Blur

/**
 * Animación de toque de Salt (la superficie se hunde y se mueve hacia el dedo). Se crea una vez por componente y se
 * comparte: la superficie de vidrio la usa para animarse y el resto del contenido ([followSaltPress]) la sigue, para
 * que portada, textos e iconos se muevan junto con el vidrio. Los nombres de la API de Salt están solo aquí.
 */
@OptIn(UnstableSaltUiApi::class)
class SaltPress internal constructor(internal val state: GlassInteractionState)

@OptIn(UnstableSaltUiApi::class)
@Composable
fun rememberSaltPress(): SaltPress {
    val state = rememberGlassInteractionState()
    return remember(state) { SaltPress(state) }
}

/** Superficie de vidrio de Salt; con [press] comparte su animación de toque con el resto del contenido. */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun Modifier.saltGlass(
    source: GlassSource,
    shape: RoundedCornerShape,
    effect: GlassEffect,
    press: SaltPress?,
): Modifier = if (press != null) {
    glass(source = source, shape = shape, effect = effect, interactionState = press.state)
} else {
    glass(source = source, shape = shape, effect = effect)
}

/** El contenido que NO es la superficie sigue la animación de toque de Salt (escala, movimiento y punto de giro). */
@OptIn(UnstableSaltUiApi::class)
fun Modifier.followSaltPress(press: SaltPress?): Modifier {
    if (press == null) return this
    return graphicsLayer {
        val s = press.state
        scaleX = s.scale
        scaleY = s.scale
        translationX = s.translation.x
        translationY = s.translation.y
        transformOrigin = TransformOrigin(
            if (size.width > 0f) (s.pivot.x / size.width).coerceIn(0f, 1f) else 0.5f,
            if (size.height > 0f) (s.pivot.y / size.height).coerceIn(0f, 1f) else 0.5f,
        )
    }
}

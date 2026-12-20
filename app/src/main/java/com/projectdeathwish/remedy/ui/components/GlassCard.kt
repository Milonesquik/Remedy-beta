package com.projectdeathwish.remedy.ui.components

import com.projectdeathwish.remedy.ui.glass.saltGlass
import com.projectdeathwish.remedy.ui.glass.SaltPress
import com.projectdeathwish.remedy.ui.glass.saltGlassEffect
import com.projectdeathwish.remedy.ui.glass.LocalSaltGlassSource
import com.projectdeathwish.remedy.ui.glass.LocalGlassFrost
import com.moriafly.salt.ui.UnstableSaltUiApi
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.foundation.shape.CornerBasedShape
import kotlin.math.min
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.ui.glass.GlassTintDim
import com.projectdeathwish.remedy.ui.glass.frostGrain
import com.projectdeathwish.remedy.ui.glass.canRefract
import com.projectdeathwish.remedy.ui.glass.liquidGlass
import com.projectdeathwish.remedy.ui.theme.Deathwish

/** Cuánto se oscurece el cristal. La lente de los selectores no lleva velo: es solo el shader. */
const val GlassDim = 0.22f

/** Velo del cristal: el de siempre más un tinte ligeramente oscuro, igual en Frost y en Liquid Glass. */
fun glassDim(): Float = GlassDim + GlassTintDim

/**
 * Superficie base. Hay dos tipos y no se mezclan:
 * - Con [refract] (y Android 13+, y algo detrás que distorsionar): vidrio real. El fondo de la pantalla pasa por el
 *   shader Liquid Glass (refracción, dispersión y brillo del borde los pone el shader, controlados por el slider de
 *   Ajustes). Encima solo va un tinte suave; no hay brillos ni degradados pintados.
 * - Sin [refract]: panel plano translúcido con un borde fino uniforme. Es lo que se usa donde no hay nada que
 *   distorsionar (tarjetas de Ajustes sobre el fondo liso, botones, selectores).
 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun GlassSurface(
    modifier: Modifier = Modifier,
    shape: Shape = MaterialTheme.shapes.large,
    strong: Boolean = false,
    /** Si es true y el dispositivo lo permite, el fondo se refracta con el shader Liquid Glass. */
    refract: Boolean = false,
    /** Velo negro sobre el cristal: lo oscurece un poco; solo la burbuja que se desliza se queda clara. */
    dim: Float = glassDim(),
    /** Animación de toque de Salt compartida con el resto del contenido (solo con Salt Glass). */
    press: SaltPress? = null,
    content: @Composable BoxScope.() -> Unit,
) {
    val c = Deathwish.colors

    // Etapa 1 de Salt Glass: las superficies que refractan el fondo (barra inferior, marco del mini)
    val saltSource = LocalSaltGlassSource.current
    val saltShape = shape as? RoundedCornerShape
    if (refract && saltSource != null && saltShape != null) {
        val frost = LocalGlassFrost.current
        val effect = saltGlassEffect(frost)
        Box(
            modifier = modifier
                .saltGlass(source = saltSource, shape = saltShape, effect = effect, press = press)
                .clip(shape)
                .then(if (frost > 0.5f) Modifier.frostGrain() else Modifier),
            content = content,
        )
        return
    }

    val refracting = refract && canRefract()
    val baseFill = if (strong) c.glassFillStrong else c.glassFill

    Box(
        modifier = modifier
            .clip(shape)
            .then(
                if (refracting) {
                    Modifier
                        .liquidGlass(depth = c.glassDepth) { size, density ->
                            if (shape is CornerBasedShape) {
                                shape.topStart.toPx(size, density)
                            } else {
                                min(size.width, size.height) / 2f
                            }
                        }
                        // Solo un tinte: el fondo doblado por el shader es lo que se ve
                        .background(baseFill.copy(alpha = baseFill.alpha * 0.3f))
                        .background(Color.Black.copy(alpha = dim))
                        .frostGrain()
                } else {
                    Modifier
                        .background(baseFill)
                        .background(Color.Black.copy(alpha = dim))
                },
            ),
        content = content,
    )
}

/** Tarjeta agrupada de cristal (esquinas de 24 dp). Si recibe [onClick], responde con rebote elástico. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    strong: Boolean = false,
    contentPadding: PaddingValues = PaddingValues(16.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val clickModifier = if (onClick != null) {
        Modifier.elasticClickable(onClick = onClick, pressedScale = 0.97f)
    } else {
        Modifier
    }
    GlassSurface(modifier = modifier.then(clickModifier), strong = strong) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(contentPadding),
            content = content,
        )
    }
}

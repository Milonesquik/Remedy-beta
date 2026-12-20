package com.projectdeathwish.remedy.ui.player

import com.projectdeathwish.remedy.ui.glass.frostGrain
import androidx.compose.foundation.border
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.projectdeathwish.remedy.ui.components.glassDim
import com.projectdeathwish.remedy.ui.components.BarSideMargin
import com.projectdeathwish.remedy.ui.components.MiniBubbleCorner
import com.projectdeathwish.remedy.ui.glass.canRefract
import com.projectdeathwish.remedy.ui.glass.liquidGlass
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * La burbuja de cristal del reproductor: la propia burbuja del mini REFRACTANDO lo que hay detrás mientras crece
 * hasta ocupar la pantalla (y se encoge de vuelta al cerrar). El color de la portada entra despacio por encima
 * (ver `auroraProgress` en FullPlayer) y, al revés, se drena antes de que la burbuja vuelva a ser solo cristal.
 */

/** Marco de la hoja (px): va de la burbuja del mini a la pantalla completa según el progreso [PlayerSheetState.open]. */
internal fun sheetFrameOf(state: PlayerSheetState, width: Float, height: Float, fallbackMini: Rect): Rect {
    val t = state.open
    val mini = state.miniFrame ?: fallbackMini
    return Rect(
        left = lerp(mini.left, 0f, t),
        top = lerp(mini.top, 0f, t),
        right = lerp(mini.right, width, t),
        bottom = lerp(mini.bottom, height, t),
    )
}

/** Esquina (px) de la hoja: crece un poco al abrirse y se aplana al llegar arriba del todo. */
internal fun sheetCorner(t: Float, miniCorner: Float, midCorner: Float): Float =
    if (t < 0.9f) lerp(miniCorner, midCorner, t / 0.9f) else midCorner * (1f - (t - 0.9f) / 0.1f)

/**
 * Cuánto color de la portada hay (0 = cristal puro, 1 = fondo aurora completo). Va por detrás de la burbuja.
 * Al cerrar, el color (el blur de la portada) se MANTIENE casi todo el camino de vuelta y solo se drena despacio en
 * el último tramo (de open ≈ 0,45 a 0,03), así la burbuja vuelve a ser cristal líquido justo antes de terminar de
 * cerrarse en vez de perder el color nada más empezar a bajar. Es la misma curva al abrir.
 */
internal fun auroraProgress(open: Float): Float {
    val x = ((open - 0.03f) / 0.42f).coerceIn(0f, 1f)
    return x * x * x * (x * (x * 6f - 15f) + 10f)
}

/**
 * A partir de esta apertura la aurora ya es opaca (ver [auroraProgress], llega a 1 en 0,45) y tapa por completo la burbuja
 * de cristal, que ocupa exactamente el mismo marco: dibujarla solo gastaría un shader a pantalla completa por fotograma.
 */
internal const val GlassOffAt = 0.5f

/** La burbuja real del mini se funde con la de la hoja durante el primer 5 % (son idénticas: no hay salto). */
internal fun miniFrameAlpha(open: Float): Float {
    val x = (open / 0.05f).coerceIn(0f, 1f)
    return 1f - x * x * (3f - 2f * x)
}

/**
 * Cuerpo y borde de la burbuja al encogerse: el cristal solo, sobre una lista oscura, se vuelve casi invisible y la
 * portada y los títulos quedaban flotando. Aquí se mantiene visible y se funde hacia 0 justo cuando entra la del mini.
 */
internal fun bubbleBodyAlpha(open: Float): Float {
    val x = ((open - 0.02f) / 0.12f).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

/** Los controles del mini (play, siguiente) se apagan al abrir y vuelven al final del cierre. */
internal fun miniControlsAlpha(open: Float): Float {
    val x = (open / 0.1f).coerceIn(0f, 1f)
    return 1f - x * x * (3f - 2f * x)
}

/** La barra inferior se apaga al abrir (queda debajo de la hoja) y vuelve al cerrar. */
internal fun bottomBarAlpha(open: Float): Float {
    // Solo reaparece (burbuja del selector incluida) al final del cierre, cuando la hoja ya casi llegó al mini
    val x = (open / 0.06f).coerceIn(0f, 1f)
    return 1f - x * x * (3f - 2f * x)
}

/**
 * La portada del mini cuando NO viaja (con la letra abierta): aparece con un fundido más largo mientras el reproductor
 * baja, en vez de saltar al final.
 */
internal fun miniCoverFadeAlpha(open: Float): Float {
    val x = (open / 0.5f).coerceIn(0f, 1f)
    return 1f - x * x * (3f - 2f * x)
}

/**
 * Si el gesto (de abrir o de cerrar) se suelta sin llegar al umbral, la hoja vuelve a su sitio con un resorte que
 * conserva la velocidad del dedo.
 */
internal suspend fun settleSheet(state: PlayerSheetState, velocity: Float) {
    animate(
        initialValue = state.dragOffset,
        targetValue = 0f,
        initialVelocity = velocity,
        animationSpec = spring(dampingRatio = 0.95f, stiffness = 320f),
    ) { value, _ -> state.dragOffset = value }
    state.dragOffset = 0f
    state.dragging = false
}

/** Posición de reserva de la burbuja del mini (hasta que se mida la real). */
internal fun fallbackMiniFrame(width: Float, height: Float, density: Density): Rect = with(density) {
    Rect(BarSideMargin.toPx(), height - 120.dp.toPx(), width - BarSideMargin.toPx(), height - 56.dp.toPx())
}

private class SheetCornerShape(val corner: () -> Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = min(corner(), min(size.width, size.height) / 2f).coerceAtLeast(0f)
        return Outline.Rounded(RoundRect(0f, 0f, size.width, size.height, CornerRadius(r, r)))
    }
}

@Composable
internal fun SheetGlassBubble(state: PlayerSheetState, modifier: Modifier = Modifier) {
    val c = Deathwish.colors
    val density = LocalDensity.current
    val miniCorner = with(density) { MiniBubbleCorner.toPx() }
    val midCorner = with(density) { 44.dp.toPx() }
    val shape = remember(state, miniCorner, midCorner) {
        SheetCornerShape { sheetCorner(state.open, miniCorner, midCorner) }
    }
    val refracting = canRefract()
    val fill = c.glassFillStrong
    val dim = glassDim()

    Box(
        modifier = modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val w = constraints.maxWidth
                val h = constraints.maxHeight
                val frame = sheetFrameOf(state, w.toFloat(), h.toFloat(), fallbackMiniFrame(w.toFloat(), h.toFloat(), this))
                val placeable = measurable.measure(
                    Constraints.fixed(frame.width.roundToInt().coerceAtLeast(1), frame.height.roundToInt().coerceAtLeast(1)),
                )
                layout(w, h) { placeable.place(frame.left.roundToInt(), frame.top.roundToInt()) }
            },
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(shape)
                .then(
                    if (refracting) {
                        Modifier
                            .liquidGlass(depth = c.glassDepth) { size, _ -> min(shape.corner(), min(size.width, size.height) / 2f) }
                            .background(fill.copy(alpha = fill.alpha * 0.3f))
                            .background(Color.Black.copy(alpha = dim))
                    } else {
                        Modifier
                            .background(fill)
                            .background(Color.Black.copy(alpha = dim))
                    },
                )
                // Cuerpo de humo claro ENCIMA del cristal (el cristal pinta lo de atrás opaco y lo tapaba): la burbuja
                // se ve siempre, sobre cualquier fondo, hasta que la aurora o el marco del mini toman el relevo
                .drawBehind { drawRect(fill.copy(alpha = 0.9f * bubbleBodyAlpha(state.open))) }
                .frostGrain()
                .border(1.dp, Color.White.copy(alpha = 0.16f), shape),
        )
    }
}

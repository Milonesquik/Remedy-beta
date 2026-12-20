package com.projectdeathwish.remedy.ui.components

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.ui.glass.backdropHost
import com.projectdeathwish.remedy.ui.glass.canRefract
import com.projectdeathwish.remedy.ui.glass.liquidGlass
import com.projectdeathwish.remedy.ui.glass.rememberBackdropState
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Arrastre que reporta la posición del dedo como fracción 0f..1f del tamaño del elemento.
 * En vertical, 1f es arriba. [onPress] avisa cuando el dedo toca (true) y cuando suelta (false).
 */
@Composable
private fun Modifier.fractionDrag(
    vertical: Boolean,
    onPress: (Boolean) -> Unit = {},
    onFraction: (Float) -> Unit,
): Modifier {
    val currentOnFraction by rememberUpdatedState(onFraction)
    val currentOnPress by rememberUpdatedState(onPress)
    return this.pointerInput(vertical) {
        awaitEachGesture {
            val down = awaitFirstDown()
            fun emit(position: Offset) {
                val fraction = if (vertical) {
                    1f - position.y / size.height
                } else {
                    position.x / size.width
                }
                currentOnFraction(fraction.coerceIn(0f, 1f))
            }
            if (vertical) {
                currentOnPress(true)
                emit(down.position)
                drag(down.id) { change ->
                    change.consume()
                    emit(change.position)
                }
                currentOnPress(false)
            } else {
                // Horizontal: solo se arrastra pasado el umbral horizontal, así un gesto vertical (scroll de la
                // pantalla) que empieza sobre el slider no lo mueve ni lo bloquea; un toque simple sí coloca el valor
                val moved = awaitHorizontalTouchSlopOrCancellation(down.id) { change, _ -> change.consume() }
                if (moved != null) {
                    currentOnPress(true)
                    emit(moved.position)
                    horizontalDrag(moved.id) { change ->
                        change.consume()
                        emit(change.position)
                    }
                    currentOnPress(false)
                } else {
                    val last = currentEvent.changes.firstOrNull { it.id == down.id }
                    if (last != null && last.changedToUp() && !last.isConsumed) emit(last.position)
                }
            }
        }
    }
}

/**
 * Base de los sliders: pista y perilla se dibujan en [content] dentro de un "anfitrión" local, y mientras el dedo
 * ajusta aparece una BURBUJA de liquid glass sobre la perilla que refracta (y amplía) la propia pista. Al soltar se
 * desvanece y vuelve la perilla normal. [content] recibe cuánto de burbuja hay (0..1) para ocultar la perilla.
 *
 * La burbuja se queda compuesta siempre y solo deja de dibujarse cuando no se usa, así no se crea ni se destruye
 * justo al tocar.
 */
@Composable
private fun LensSliderBox(
    vertical: Boolean,
    lensWidth: Dp,
    lensHeight: Dp,
    thumbCenter: Density.(width: Float, height: Float) -> Offset,
    enabled: Boolean,
    onFraction: (Float) -> Unit,
    modifier: Modifier = Modifier,
    content: DrawScope.(lens: Float) -> Unit,
) {
    val c = Deathwish.colors
    val local = rememberBackdropState()
    val density = LocalDensity.current
    var pressed by remember { mutableStateOf(false) }
    var box by remember { mutableStateOf(IntSize.Zero) }
    val lens by animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow),
        label = "sliderLens",
    )
    // Booleano derivado: la composición solo se repite cuando cruza el umbral, no en cada fotograma del resorte
    val lensActive by remember { derivedStateOf { lens > 0.003f } }
    Box(
        modifier = modifier
            .onSizeChanged { box = it }
            .graphicsLayer { alpha = if (enabled) 1f else 0.4f }
            .fractionDrag(
                vertical = vertical,
                onPress = { pressed = it },
            ) { f -> if (enabled) onFraction(f) },
    ) {
        // Pista + perilla: es lo que la burbuja refracta
        Box(
            modifier = Modifier
                .matchParentSize()
                .backdropHost(local)
                .drawBehind { content(lens) },
        )
        val refracting = canRefract(overlay = local, useScreen = false)
        val lw = with(density) { lensWidth.roundToPx() }
        val lh = with(density) { lensHeight.roundToPx() }
        Box(
            modifier = Modifier
                .layout { measurable, _ ->
                    val placeable = measurable.measure(Constraints.fixed(lw, lh))
                    layout(0, 0) {
                        val center = with(density) { thumbCenter(box.width.toFloat(), box.height.toFloat()) }
                        placeable.place((center.x - lw / 2f).roundToInt(), (center.y - lh / 2f).roundToInt())
                    }
                }
                .graphicsLayer {
                    val sc = 0.6f + 0.4f * lens
                    scaleX = sc
                    scaleY = sc
                    alpha = lens
                }
                .clip(CircleShape)
                .then(
                    if (refracting) {
                        Modifier.liquidGlass(
                            depth = c.glassDepth,
                            overlay = local,
                            useScreen = false,
                            underlay = Color(0xFF1B1B1F),
                            zoom = 0.3f,
                            blurDp = 0f,
                            frostable = false,
                            active = lensActive,
                        ) { size, _ -> min(size.width, size.height) / 2f }
                    } else {
                        // Sin Android 13: burbuja plana
                        Modifier
                            .background(Color.White.copy(alpha = 0.14f))
                    },
                ),
        )
    }
}

/**
 * Slider horizontal con los colores del tema (pista con acento) y una burbuja de liquid glass como perilla que solo
 * aparece mientras lo ajustas. Con [steps] > 0 se queda en posiciones discretas (como el Slider de Material).
 */
@Composable
fun LiquidSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0,
    enabled: Boolean = true,
) {
    val accent = Deathwish.colors.accent
    val thumbColor = Deathwish.colors.textPrimary
    val span = valueRange.endInclusive - valueRange.start
    val fraction = if (span == 0f) 0f else ((value - valueRange.start) / span).coerceIn(0f, 1f)
    LensSliderBox(
        vertical = false,
        lensWidth = 64.dp,
        lensHeight = 40.dp,
        thumbCenter = { w, h ->
            // La perilla recorre la pista dejando su radio a cada lado
            val r = 10.dp.toPx()
            Offset(r + fraction * (w - 2f * r), h / 2f)
        },
        enabled = enabled,
        onFraction = { f ->
            val q = if (steps > 0) (f * (steps + 1)).roundToInt() / (steps + 1f) else f
            onValueChange(valueRange.start + q * span)
        },
        modifier = modifier
            .fillMaxWidth()
            .height(48.dp),
    ) { lens ->
        val trackHeight = 6.dp.toPx()
        val thumbRadius = 10.dp.toPx()
        val left = thumbRadius
        val right = size.width - thumbRadius
        val cy = size.height / 2f
        val x = left + fraction * (right - left)
        val corner = CornerRadius(trackHeight / 2f, trackHeight / 2f)
        drawRoundRect(
            color = Color.White.copy(alpha = 0.16f),
            topLeft = Offset(left, cy - trackHeight / 2f),
            size = Size(right - left, trackHeight),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = accent,
            topLeft = Offset(left, cy - trackHeight / 2f),
            size = Size((x - left).coerceAtLeast(0f), trackHeight),
            cornerRadius = corner,
        )
        // La perilla normal se desvanece mientras la burbuja de cristal ocupa su lugar
        drawCircle(color = thumbColor.copy(alpha = 1f - lens), radius = thumbRadius, center = Offset(x, cy))
    }
}

/**
 * Slider vertical (el centro del rango es 0 dB) con burbuja de liquid glass como perilla mientras se ajusta.
 * El tamaño por defecto es el de las bandas del ecualizador; se puede cambiar con [modifier].
 */
@Composable
fun VerticalGainSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    range: ClosedFloatingPointRange<Float> = -12f..12f,
    enabled: Boolean = true,
) {
    val accent = Deathwish.colors.accent
    val span = range.endInclusive - range.start
    val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
    val animatedFraction by animateFloatAsState(
        targetValue = fraction,
        animationSpec = spring(stiffness = Spring.StiffnessHigh),
        label = "gainFraction",
    )

    LensSliderBox(
        vertical = true,
        lensWidth = 40.dp,
        lensHeight = 62.dp,
        thumbCenter = { w, h ->
            val r = 11.dp.toPx()
            Offset(w / 2f, (h - r) - animatedFraction * (h - 2f * r))
        },
        enabled = enabled,
        onFraction = { f -> onValueChange(range.start + f * span) },
        modifier = modifier
            .width(40.dp)
            .height(160.dp),
    ) { lens ->
        val trackWidth = 6.dp.toPx()
        val thumbRadius = 11.dp.toPx()
        val centerX = size.width / 2f
        val top = thumbRadius
        val bottom = size.height - thumbRadius
        val middle = (top + bottom) / 2f
        val thumbY = bottom - animatedFraction * (bottom - top)
        val corner = CornerRadius(trackWidth / 2f, trackWidth / 2f)

        drawRoundRect(
            color = Color.White.copy(alpha = 0.16f),
            topLeft = Offset(centerX - trackWidth / 2f, top),
            size = Size(trackWidth, bottom - top),
            cornerRadius = corner,
        )
        drawRoundRect(
            color = accent,
            topLeft = Offset(centerX - trackWidth / 2f, min(thumbY, middle)),
            size = Size(trackWidth, abs(thumbY - middle)),
            cornerRadius = corner,
        )
        drawLine(
            color = Color.White.copy(alpha = 0.35f),
            start = Offset(centerX - 10.dp.toPx(), middle),
            end = Offset(centerX + 10.dp.toPx(), middle),
            strokeWidth = 1.dp.toPx(),
        )
        drawCircle(color = Color.White.copy(alpha = 1f - lens), radius = thumbRadius, center = Offset(centerX, thumbY))
    }
}

/** Barra de matiz (0..360) para el selector libre de color de acento, con burbuja de liquid glass al ajustar. */
@Composable
fun HueBar(
    hue: Float,
    onHueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    val rainbow = remember {
        Brush.horizontalGradient(List(7) { index -> Color.hsv(index * 60f, 1f, 1f) })
    }
    LensSliderBox(
        vertical = false,
        lensWidth = 64.dp,
        lensHeight = 44.dp,
        thumbCenter = { w, h ->
            val radius = h / 2f
            Offset((hue / 360f * w).coerceIn(radius, w - radius), h / 2f)
        },
        enabled = true,
        onFraction = { f -> onHueChange(f * 360f) },
        modifier = modifier
            .fillMaxWidth()
            .height(32.dp),
    ) { lens ->
        val radius = size.height / 2f
        drawRoundRect(brush = rainbow, cornerRadius = CornerRadius(radius, radius))

        val x = (hue / 360f * size.width).coerceIn(radius, size.width - radius)
        val fade = 1f - lens
        drawCircle(color = Color.White.copy(alpha = fade), radius = radius - 1.dp.toPx(), center = Offset(x, radius))
        drawCircle(
            color = Color.hsv(hue.coerceIn(0f, 360f), 1f, 1f).copy(alpha = fade),
            radius = radius - 5.dp.toPx(),
            center = Offset(x, radius),
        )
        drawCircle(
            color = Color.Black.copy(alpha = 0.25f * fade),
            radius = radius - 1.dp.toPx(),
            center = Offset(x, radius),
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}

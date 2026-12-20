package com.projectdeathwish.remedy.ui.components

import com.projectdeathwish.remedy.ui.glass.followSaltPress
import com.projectdeathwish.remedy.ui.glass.SaltPress
import kotlinx.coroutines.delay
import androidx.compose.runtime.SideEffect
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.runtime.snapshotFlow
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.BoxScope
import com.projectdeathwish.remedy.ui.glass.backdropHost
import com.projectdeathwish.remedy.ui.glass.canRefract
import com.projectdeathwish.remedy.ui.glass.liquidGlass
import com.projectdeathwish.remedy.ui.glass.rememberBackdropState
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlin.math.min
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import com.projectdeathwish.remedy.ui.motion.Motion
import com.projectdeathwish.remedy.ui.motion.appleSpring
import kotlin.math.abs
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Estado de un selector deslizable. La posición se mide en "unidades de elemento" (0 = primero).
 * Mientras el dedo arrastra manda [dragPosition]; al soltar, un resorte lleva la píldora al elemento más cercano.
 */
/**
 * Resorte del "salto" de la burbuja. Mantiene la rapidez medida en la referencia (periodo ~0,25 s: llega al ~90 % en
 * unos 150 ms) pero con un rebote pequeño: se pasa un ~4 % del recorrido y vuelve, para que se sienta viva.
 * Para volver al salto seco, damping = 1f.
 */
internal val SelectorSpring = appleSpring<Float>(response = 0.25f, damping = 0.74f)

/** Resorte del ensanchamiento al presionar (mismo carácter: crítico y rápido). */
internal val PressSpring = spring<Float>(dampingRatio = 1f, stiffness = 760f)

/**
 * Cuánto crece la burbuja con el dedo puesto, sobre su tamaño de reposo. Poco de ancho y bastante de alto: la
 * burbuja de la referencia es más "gorda" que larga (~1,6:1) y en la barra de 3 pestañas la píldora ya es muy ancha,
 * así que el crecimiento se va casi todo a la altura (y sobresale un poco de la barra, como una lente).
 */
/**
 * Mientras el dedo arrastra, la burbuja no se pega al dedo: lo SIGUE con un resorte flojo (llega tarde, se pasa un
 * poco y vuelve). Quieta no se mueve nada.
 */
internal val DragFollowSpring = spring<Float>(dampingRatio = 0.55f, stiffness = 480f)

/** Cuánto se estira la burbuja por cada "elemento por segundo" que lleva, y el máximo de estiramiento. */
internal const val StretchPerSpeed = 0.02f
internal const val StretchMax = 0.32f

internal const val PressGrowX = 0.10f
internal const val PressGrowY = 0.38f

@Stable
class SlidingSelectorState internal constructor(val count: Int, initialIndex: Int) {
    internal val position = Animatable(initialIndex.toFloat())

    /** 0 = reposo, 1 = presionada del todo (dedo puesto el tiempo suficiente). Un toque corto solo llega a ~0.4. */
    internal val press = Animatable(0f)
    var isPressed by mutableStateOf(false)
        internal set
    var isDragging by mutableStateOf(false)
        internal set
    var dragPosition by mutableFloatStateOf(initialIndex.toFloat())
        internal set

    /** Posición actual (se lee en layout/dibujo para no recomponer en cada frame). */
    val displayPosition: Float
        get() = when {
            // Con el dedo la burbuja va por detrás con rebote (se deja pasar un poco de los extremos, como goma)
            isDragging && lensReady -> lensX.value.coerceIn(-0.12f, (count - 1) + 0.12f)
            isDragging -> dragPosition
            externalActive && externalProvider != null ->
                externalProvider!!.invoke().coerceIn(0f, (count - 1).coerceAtLeast(0).toFloat())
            else -> position.value
        }

    /** Posición con rebote que persigue al dedo mientras se arrastra. */
    internal val lensX = Animatable(initialIndex.toFloat())
    internal var lensReady = false

    /** Posición continua de otra fuente (las páginas al deslizarlas con el dedo). Si está activa, manda sobre el resorte. */
    internal var externalProvider: (() -> Float)? = null
    var externalActive by mutableStateOf(false)
        internal set
    internal var externalSpeed by mutableFloatStateOf(0f)

    /** Velocidad de la burbuja en elementos por segundo (0 si está quieta): da el estiramiento. */
    internal val speed: Float
        get() = when {
            isDragging && lensReady -> lensX.velocity
            externalActive -> externalSpeed
            else -> position.velocity
        }
}

@Composable
fun rememberSlidingSelectorState(count: Int, selectedIndex: Int): SlidingSelectorState {
    val state = remember(count) { SlidingSelectorState(count, selectedIndex.coerceIn(0, (count - 1).coerceAtLeast(0))) }
    LaunchedEffect(selectedIndex, state) {
        if (!state.isDragging && !state.externalActive) {
            state.position.animateTo(
                targetValue = selectedIndex.toFloat(),
                animationSpec = SelectorSpring,
            )
        }
    }
    return state
}

/**
 * Detecta si hay un dedo puesto sobre el control (sin consumir nada: lo ve en la pasada inicial). Es lo que ensancha
 * la burbuja, tanto al tocar como al arrastrar.
 */
@Composable
fun Modifier.slidingSelectorPress(state: SlidingSelectorState): Modifier =
    this.pointerInput(state) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            state.isPressed = true
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
            } while (event.changes.any { it.pressed })
            state.isPressed = false
        }
    }

/** Arrastre horizontal de la píldora: al soltar se elige el elemento más cercano. */
@Composable
fun Modifier.slidingSelectorDrag(
    state: SlidingSelectorState,
    itemWidthPx: Float,
    onSelect: (Int) -> Unit,
): Modifier {
    val scope = rememberCoroutineScope()
    val latestOnSelect by rememberUpdatedState(onSelect)
    return this.pointerInput(state, itemWidthPx) {
        val maxPosition = (state.count - 1).coerceAtLeast(0).toFloat()

        fun finishDrag() {
            if (!state.isDragging) return
            val target = state.dragPosition.roundToInt().coerceIn(0, maxPosition.toInt())
            // Sigue desde donde va la burbuja (y a la velocidad que lleva), no desde donde está el dedo
            val from = if (state.lensReady) state.lensX.value else state.dragPosition
            val velocity = if (state.lensReady) state.lensX.velocity else 0f
            scope.launch {
                state.position.snapTo(from)
                state.isDragging = false
                state.position.animateTo(
                    targetValue = target.toFloat(),
                    animationSpec = SelectorSpring,
                    initialVelocity = velocity,
                )
            }
            latestOnSelect(target)
        }

        detectHorizontalDragGestures(
            onDragStart = {
                state.dragPosition = state.position.value
                state.isDragging = true
                scope.launch { state.position.stop() }
            },
            onHorizontalDrag = { change, dragAmount ->
                change.consume()
                if (itemWidthPx > 0f) {
                    state.dragPosition = (state.dragPosition + dragAmount / itemWidthPx).coerceIn(0f, maxPosition)
                }
            },
            onDragEnd = { finishDrag() },
            onDragCancel = { finishDrag() },
        )
    }
}

/**
 * Selector deslizable genérico. Se dibuja en dos partes:
 *
 * 1. Un "anfitrión" local con, de atrás hacia delante: el [track] (marco), la píldora de la opción elegida y las
 *    opciones. Todo eso se graba en una capa propia.
 * 2. La LENTE, encima: una burbuja de Liquid Glass que aparece al tocar o arrastrar. Nace del tamaño de la píldora
 *    y CRECE mientras hay un dedo puesto (+10 % de ancho y +38 % de alto; un toque corto solo llega a ~40 % de eso),
 *    y vuelve a su tamaño al soltar. Con el dedo arrastrándola la sigue directamente; al tocar una opción SALTA hasta
 *    ella con un resorte crítico muy rápido (medido de la referencia fotograma a fotograma). La lente refracta de
 *    verdad lo que hay debajo —el propio control con sus etiquetas, y la pantalla si [lensUseScreen]— con el shader.
 *    No hay ningún contorno dibujado aparte: el borde de cristal lo pone solo el shader.
 *
 * [lensUseScreen] debe ser true solo si el selector está FUERA del anfitrión del fondo (la barra inferior); dentro de
 * una pantalla se grabaría a sí mismo.
 */
@Composable
fun SlidingSelector(
    count: Int,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    pillColor: Color,
    modifier: Modifier = Modifier,
    contentPadding: Dp = 0.dp,
    itemPressedScale: Float = 1f,
    lensUseScreen: Boolean = false,
    /** Animación de toque de Salt: píldora, opciones y lente la siguen (la superficie ya la hace Salt). */
    press: SaltPress? = null,
    /** Posición continua (0..count-1) de lo que se desliza por fuera, p. ej. las páginas; activa solo con [externalActive]. */
    externalPosition: (() -> Float)? = null,
    externalActive: Boolean = false,
    /** Color de base para la zona de la lente que cae fuera de lo grabado (solo sin pantalla). */
    lensUnderlay: Color = Color.Transparent,
    track: @Composable BoxScope.() -> Unit,
    item: @Composable (index: Int, highlighted: Boolean) -> Unit,
) {
    val state = rememberSlidingSelectorState(count, selectedIndex)
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current
    val local = rememberBackdropState()
    val c = Deathwish.colors

    // La burbuja acompaña a las páginas mientras se deslizan con el dedo (no se queda parada y salta al final)
    val latestSelected by rememberUpdatedState(selectedIndex)
    SideEffect { state.externalProvider = externalPosition }
    LaunchedEffect(externalActive, state) {
        if (externalActive) {
            state.externalActive = true
        } else if (state.externalActive) {
            val from = state.externalProvider?.invoke() ?: state.position.value
            state.position.snapTo(from)
            state.externalActive = false
            state.position.animateTo(latestSelected.toFloat(), SelectorSpring)
        }
    }
    // Velocidad de esa posición externa (da el estiramiento); vuelve a 0 en cuanto deja de moverse
    LaunchedEffect(state) {
        var last = Float.NaN
        var lastNs = 0L
        snapshotFlow { if (state.externalActive) state.externalProvider?.invoke() ?: Float.NaN else Float.NaN }
            .collectLatest { v ->
                if (v.isNaN()) {
                    state.externalSpeed = 0f
                    last = Float.NaN
                    return@collectLatest
                }
                val now = System.nanoTime()
                if (!last.isNaN()) {
                    val dt = (now - lastNs) / 1_000_000_000f
                    if (dt > 0.001f) state.externalSpeed = state.externalSpeed * 0.5f + ((v - last) / dt) * 0.5f
                }
                last = v
                lastNs = now
                delay(70)
                state.externalSpeed = 0f
            }
    }

    BoxWithConstraints(modifier = modifier) {
        val padPx = with(density) { contentPadding.toPx() }
        val innerWidthPx = constraints.maxWidth - padPx * 2f
        val innerHeightPx = constraints.maxHeight - padPx * 2f
        val itemWidthPx = innerWidthPx / count
        val itemWidth = with(density) { itemWidthPx.toDp() }
        val innerHeight = with(density) { innerHeightPx.toDp() }

        // El dedo puesto ensancha la burbuja (resorte crítico y rápido, como en la referencia)
        val pressed = state.isPressed
        LaunchedEffect(state, pressed) {
            state.press.animateTo(if (pressed) 1f else 0f, PressSpring)
        }

        // La lente aparece mientras hay un dedo puesto o la píldora todavía se está moviendo
        // derivedStateOf: la composición solo se repite cuando el booleano CAMBIA, no en cada fotograma del movimiento
        val interacting by remember(state) {
            derivedStateOf {
                state.isPressed || state.isDragging || state.externalActive ||
                    abs(state.position.value - state.position.targetValue) > 0.02f
            }
        }
        val lensAnim = animateFloatAsState(
            targetValue = if (interacting) 1f else 0f,
            animationSpec = if (interacting) {
                // La lente se forma casi al instante: es la misma burbuja que se ensancha
                spring(dampingRatio = 1f, stiffness = 900f)
            } else {
                tween(durationMillis = 620, delayMillis = 120, easing = Motion.Emphasized)
            },
            label = "selectorLens",
        )
        // Se lee solo dentro de lambdas de dibujo/medida (sin recomponer por fotograma); el booleano también es derivado
        val lensActive by remember { derivedStateOf { lensAnim.value > 0.003f } }

        // Rebote al seguir al dedo: la burbuja persigue la posición del dedo con un resorte flojo
        LaunchedEffect(state) {
            snapshotFlow { state.dragPosition to state.isDragging }.collectLatest { (target, dragging) ->
                if (!dragging) {
                    state.lensReady = false
                } else if (!state.lensReady) {
                    state.lensX.snapTo(target)
                    state.lensReady = true
                } else {
                    state.lensX.animateTo(target, DragFollowSpring)
                }
            }
        }

        val nearest by remember(state) {
            derivedStateOf { state.displayPosition.roundToInt().coerceIn(0, count - 1) }
        }
        LaunchedEffect(nearest) {
            if (state.isDragging) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }

        // 1) Anfitrión local: marco + píldora + opciones
        Box(modifier = Modifier.matchParentSize().backdropHost(local)) {
            track()
            Box(modifier = Modifier.fillMaxSize().followSaltPress(press).padding(contentPadding)) {
                // Píldora (se desvanece mientras la lente la sustituye). Sin contorno propio.
                Box(
                    modifier = Modifier
                        .offset { IntOffset((state.displayPosition * itemWidthPx).roundToInt(), 0) }
                        .size(itemWidth, innerHeight)
                        .graphicsLayer { alpha = 1f - lensAnim.value }
                        .clip(CircleShape)
                        .background(pillColor),
                )
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .slidingSelectorPress(state)
                        .slidingSelectorDrag(state, itemWidthPx, onSelect),
                ) {
                    for (index in 0 until count) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .elasticClickable(
                                    onClick = {
                                        // El movimiento arranca ya, sin esperar a que la selección vuelva por la pantalla
                                        // (que puede estar ocupada cambiando de sección): la lente sale de donde estaba y viaja
                                        if (!state.isDragging) {
                                            scope.launch {
                                                state.position.animateTo(index.toFloat(), animationSpec = SelectorSpring)
                                            }
                                        }
                                        onSelect(index)
                                    },
                                    pressedScale = itemPressedScale,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            item(index, index == nearest)
                        }
                    }
                }
            }
        }

        // 2) Lente de cristal real por encima de todo; se ensancha con el dedo puesto
        // La lente se queda compuesta siempre (solo deja de dibujarse): así no se crean y destruyen su capa y su shader
        // justo al seleccionar, que es cuando la pantalla está más ocupada
        run {
            val refracting = canRefract(overlay = local, useScreen = lensUseScreen)
            Box(modifier = Modifier.matchParentSize().followSaltPress(press)) {
            Box(
                modifier = Modifier
                    .layout { measurable, _ ->
                        // El tamaño cambia de verdad (no es una escala): así el shader ve el tamaño real
                        val press = state.press.value
                        // Al moverse se estira en la dirección del movimiento y se aplasta un poco (como gelatina)
                        val stretch = (abs(state.speed) * StretchPerSpeed).coerceAtMost(StretchMax)
                        val baseWidth = itemWidthPx * (1f + PressGrowX * press)
                        val width = (baseWidth * (1f + stretch)).roundToInt()
                        val height = (innerHeightPx * (1f + PressGrowY * press) * (1f - stretch * 0.4f)).roundToInt()
                        val placeable = measurable.measure(Constraints.fixed(width, height))
                        layout(0, 0) {
                            // Crece desde su centro
                            // El borde de delante se adelanta y el de atrás se queda: se estira como una gota
                            val lead = (width - baseWidth) * 0.3f * (if (state.speed >= 0f) 1f else -1f)
                            val centerX = padPx + (state.displayPosition + 0.5f) * itemWidthPx + lead
                            val centerY = padPx + innerHeightPx / 2f
                            placeable.place(
                                x = (centerX - width / 2f).roundToInt(),
                                y = (centerY - height / 2f).roundToInt(),
                            )
                        }
                    }
                    .graphicsLayer { alpha = lensAnim.value }
                    .clip(CircleShape)
                    .then(
                        if (refracting) {
                            Modifier.liquidGlass(
                                depth = c.glassDepth,
                                overlay = local,
                                useScreen = lensUseScreen,
                                underlay = lensUnderlay,
                                zoom = 0.18f,
                                blurDp = 0f,
                                frostable = false,
                                active = lensActive,
                            ) { size, _ -> min(size.width, size.height) / 2f }
                        } else {
                            // Sin Android 13: burbuja plana, sin contorno
                            Modifier.background(Color.White.copy(alpha = 0.10f))
                        },
                    ),
            )
            }
        }
    }
}

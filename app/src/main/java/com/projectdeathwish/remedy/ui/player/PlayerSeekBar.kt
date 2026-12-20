package com.projectdeathwish.remedy.ui.player

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.audio.masterdj.MasterDjEngine
import com.projectdeathwish.remedy.ui.components.formatDuration
import com.projectdeathwish.remedy.ui.haptics.rememberHaptics
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

/** Cuánto del movimiento del dedo cuenta según qué tan lejos (en vertical) arrastras de la barra. */
private val ScrubPrecision = floatArrayOf(1f, 0.5f, 0.25f, 0.1f)
private val ScrubLabels = arrayOf("", "Media velocidad", "Cuarto de velocidad", "Ajuste fino")

/** Distancias verticales (dp) a partir de las cuales sube cada nivel de precisión. */
private val ScrubTierStartsDp = floatArrayOf(0f, 56f, 120f, 200f)

/**
 * Barra de progreso con scrubbing de precisión (como Apple Music):
 * - Tocar una posición salta ahí.
 * - Arrastrar mueve la posición de forma RELATIVA (el dedo no tiene que estar sobre el punto de reproducción).
 * - Cuanto más lejos arrastras hacia arriba o abajo de la barra, más fino el ajuste (1x, 1/2, 1/4, 1/10);
 *   al cambiar de nivel se vibra suave y se recalcula la base para que no haya saltos.
 * - Mientras no sueltas no se busca en el motor (la barra y los tiempos siguen al dedo); al soltar se hace un solo
 *   seek y la barra se queda en el destino hasta que el motor lo alcanza (sin parpadeo hacia atrás).
 * - La posición normal usa el reloj suave por fotograma, no los saltos de 250 ms del motor.
 */
@Composable
internal fun PlayerSeekBar(
    engine: MasterDjEngine,
    durationMs: Long,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val c = Deathwish.colors
    val haptics = rememberHaptics()
    val position = rememberSmoothPosition(engine)
    val touchSlop = LocalViewConfiguration.current.touchSlop

    var scrub by remember { mutableStateOf<Float?>(null) }
    var held by remember { mutableStateOf<Float?>(null) }
    var tier by remember { mutableIntStateOf(0) }
    val pressed = scrub != null

    // Tras soltar, la barra se queda en el destino hasta que la posición real lo alcanza (o pasa 0,9 s)
    LaunchedEffect(held) {
        val target = held ?: return@LaunchedEffect
        withTimeoutOrNull(900) {
            snapshotFlow { position.value }.first { abs(it - (target * durationMs).toLong()) < 400L }
        }
        held = null
    }

    val thickness by animateDpAsState(
        targetValue = if (pressed) 12.dp else 6.dp,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = Spring.StiffnessMedium),
        label = "seekThickness",
    )

    // Solo cambia al segundo entero: los textos no se recomponen en cada fotograma
    val shownSecond by remember(durationMs) {
        derivedStateOf {
            val fraction = scrub ?: held
            (if (fraction != null) (fraction * durationMs).toLong() else position.value) / 1000L
        }
    }

    Column(modifier = modifier) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(36.dp)
                .pointerInput(durationMs, touchSlop) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val width = size.width.toFloat().coerceAtLeast(1f)
                        val centerY = size.height / 2f
                        val tapFraction = (down.position.x / width).coerceIn(0f, 1f)
                        val tierStarts = ScrubTierStartsDp.map { it.dp.toPx() }
                        haptics.gestureStart()

                        var moved = false
                        var base = if (durationMs > 0) (position.value.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                        var baseX = down.position.x
                        var currentTier = 0
                        var lastFraction = base

                        drag(down.id) { change ->
                            change.consume()
                            if (!moved && abs(change.position.x - down.position.x) > touchSlop) {
                                moved = true
                                baseX = change.position.x
                                scrub = base
                            }
                            if (moved) {
                                val vertical = abs(change.position.y - centerY)
                                var newTier = 0
                                for (i in tierStarts.indices) if (vertical >= tierStarts[i]) newTier = i
                                if (newTier != currentTier) {
                                    // Se recalcula la base: al cambiar de precisión no hay salto
                                    base = lastFraction
                                    baseX = change.position.x
                                    currentTier = newTier
                                    tier = newTier
                                    haptics.tick()
                                }
                                val fraction = (base + (change.position.x - baseX) * ScrubPrecision[currentTier] / width)
                                    .coerceIn(0f, 1f)
                                if ((fraction == 0f || fraction == 1f) && fraction != lastFraction) haptics.tick()
                                lastFraction = fraction
                                scrub = fraction
                            }
                        }

                        val target = if (moved) lastFraction else tapFraction
                        if (durationMs > 0) engine.seekTo((target * durationMs).toLong())
                        held = target
                        scrub = null
                        tier = 0
                        haptics.gestureEnd()
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(modifier = Modifier.fillMaxWidth().height(thickness)) {
                val fraction = scrub ?: held
                    ?: if (durationMs > 0) (position.value.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                val radius = CornerRadius(size.height / 2f, size.height / 2f)
                drawRoundRect(Color.White.copy(alpha = 0.18f), size = size, cornerRadius = radius)
                if (fraction > 0f) {
                    drawRoundRect(
                        color = color,
                        size = Size(size.width * fraction, size.height),
                        cornerRadius = radius,
                    )
                }
            }
        }
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(
                    text = formatDuration(shownSecond * 1000L),
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textSecondary,
                )
                Text(
                    text = "-" + formatDuration((durationMs - shownSecond * 1000L).coerceAtLeast(0L)),
                    style = MaterialTheme.typography.labelSmall,
                    color = c.textSecondary,
                )
            }
            // Etiqueta del nivel de precisión: se funde con un alfa animado (sin AnimatedVisibility, que choca con el
            // receptor implícito de la columna)
            val labelAlpha by animateFloatAsState(
                targetValue = if (pressed && tier > 0) 1f else 0f,
                animationSpec = tween(180),
                label = "scrubLabel",
            )
            Text(
                text = ScrubLabels[tier],
                style = MaterialTheme.typography.labelSmall,
                color = c.textPrimary,
                modifier = Modifier
                    .align(Alignment.Center)
                    .graphicsLayer { alpha = labelAlpha },
            )
        }
    }
}

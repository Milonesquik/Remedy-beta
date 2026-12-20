package com.projectdeathwish.remedy.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp
import com.projectdeathwish.remedy.ui.LocalBottomContentPadding
import com.projectdeathwish.remedy.ui.theme.Deathwish
import com.projectdeathwish.remedy.ui.theme.RemedyTextStyles
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.roundToInt

private val BarHeight = 56.dp
private val LargeTitleLineHeight = 41.dp

/** Desenfoque máximo (dp) de la franja del fade cuando el título ya colapsó. */
private const val FadeBlurDp = 12f

/** Distancia de scroll en la que el título grande termina de colapsar hacia la barra. */
private val CollapseDistance = 40.dp

/** Escala final del título: 17sp (colapsado) / 34sp (grande). */
private const val CollapsedScale = 0.5f

/**
 * Pantalla con título grande colapsable estilo Apple Music.
 *
 * Al hacer scroll, el título grande sube, se encoge y se centra en la barra superior sin desaparecer
 * de golpe; el progreso se suaviza con un resorte. Los títulos largos hacen *marquee*.
 * Todo el movimiento ocurre en las fases de layout/dibujo (sin recomponer en cada frame).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LargeTitleScaffold(
    title: String,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    bottomPadding: Dp = LocalBottomContentPadding.current,
    leading: (@Composable RowScope.() -> Unit)? = null,
    trailing: @Composable RowScope.() -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    val c = Deathwish.colors
    val density = LocalDensity.current
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val collapsePx = with(density) { CollapseDistance.toPx() }

    val progress = remember { Animatable(0f) }
    LaunchedEffect(listState, collapsePx) {
        snapshotFlow {
            if (listState.firstVisibleItemIndex > 0) {
                1f
            } else {
                (listState.firstVisibleItemScrollOffset / collapsePx).coerceIn(0f, 1f)
            }
        }.collectLatest { target ->
            progress.animateTo(
                targetValue = target,
                animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow),
            )
        }
    }

    // La lista se graba en una capa para poder pintar una copia desenfocada de su franja superior (zona del fade)
    val contentLayer = rememberGraphicsLayer()
    val blurMaxPx = with(density) { FadeBlurDp.dp.toPx() }

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .drawWithContent {
                    contentLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(contentLayer)
                },
            contentPadding = PaddingValues(bottom = bottomPadding),
        ) {
            item(key = "large-title-spacer") {
                Spacer(Modifier.height(topInset + BarHeight + LargeTitleLineHeight + 8.dp))
            }
            content()
        }

        // Desenfoque sutil en la franja del fade: mientras el título colapsa, lo que pasa por debajo se difumina
        // (Android 12+). Es una copia de la lista, recortada a la franja y con una máscara que se desvanece hacia abajo.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(topInset + BarHeight + 12.dp)
                .graphicsLayer {
                    val radius = blurMaxPx * progress.value
                    renderEffect = if (radius > 0.5f) BlurEffect(radius, radius, TileMode.Clamp) else null
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    if (progress.value > 0.01f) {
                        drawLayer(contentLayer)
                        drawRect(
                            brush = Brush.verticalGradient(
                                0f to Color.Black,
                                0.5f to Color.Black,
                                1f to Color.Transparent,
                            ),
                            blendMode = BlendMode.DstIn,
                        )
                    }
                },
        )

        // Fondo de la barra: aparece al colapsar y difumina hacia el contenido.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(topInset + BarHeight + 12.dp)
                .graphicsLayer { alpha = progress.value }
                .background(
                    Brush.verticalGradient(
                        listOf(
                            c.background.copy(alpha = 0.96f),
                            c.background.copy(alpha = 0.85f),
                            Color.Transparent,
                        ),
                    ),
                ),
        )

        // Título: una sola pieza de texto que interpola posición, escala y alineación.
        Text(
            text = title,
            style = RemedyTextStyles.LargeTitle,
            color = c.textPrimary,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .layout { measurable, constraints ->
                    val sideStart = 20.dp.roundToPx()
                    val reservedEnd = 128.dp.roundToPx()
                    val maxInner = (constraints.maxWidth - sideStart - reservedEnd).coerceAtLeast(0)
                    val placeable = measurable.measure(Constraints(maxWidth = maxInner))

                    val topInsetPx = topInset.roundToPx()
                    val barPx = BarHeight.roundToPx()
                    layout(constraints.maxWidth, topInsetPx + barPx + placeable.height) {
                        val t = progress.value
                        val largeX = sideStart.toFloat()
                        val centeredX = (constraints.maxWidth - placeable.width) / 2f
                        val largeY = (topInsetPx + barPx).toFloat()
                        val collapsedY = topInsetPx + barPx / 2f - placeable.height / 2f
                        val scale = lerp(1f, CollapsedScale, t)
                        placeable.placeWithLayer(
                            x = lerp(largeX, centeredX, t).roundToInt(),
                            y = lerp(largeY, collapsedY, t).roundToInt(),
                        ) {
                            scaleX = scale
                            scaleY = scale
                        }
                    }
                }
                .basicMarquee(
                    iterations = Int.MAX_VALUE,
                    initialDelayMillis = 1500,
                    velocity = 36.dp,
                ),
        )

        // Botones de la barra (perfil, cerrar, etc.).
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = topInset)
                .height(BarHeight)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            leading?.invoke(this)
            Spacer(Modifier.weight(1f))
            trailing()
        }
    }
}

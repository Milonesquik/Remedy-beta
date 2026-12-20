package com.projectdeathwish.remedy.ui.components

import com.projectdeathwish.remedy.ui.glass.rememberSaltPress
import com.projectdeathwish.remedy.ui.glass.followSaltPress
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.BlurEffect
import android.os.Build
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.foundation.ExperimentalFoundationApi
import kotlin.math.abs
import kotlinx.coroutines.launch
import com.projectdeathwish.remedy.ui.haptics.rememberHaptics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.audio.masterdj.MasterDjEngine
import com.projectdeathwish.remedy.domain.model.Song
import com.projectdeathwish.remedy.ui.theme.Deathwish

/**
 * Mini reproductor flotante sobre la barra inferior: carátula, título, play/pausa, siguiente
 * y una fina barra de progreso. Al tocarlo se abre el reproductor completo, que sube como una hoja.
 * El marco refracta lo que hay debajo con el shader; va en una capa propia y vacía para que el contenido no se deforme.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MiniPlayer(
    song: Song,
    isPlaying: Boolean,
    isMixing: Boolean,
    engine: MasterDjEngine,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    /** Mientras la portada viaja hacia el reproductor completo, la del mini se oculta (la "voladora" la sustituye). */
    artHidden: Boolean = false,
    /** Avisa de dónde está la portada en pantalla (para la animación mini <-> completo). */
    onArtBounds: (Rect) -> Unit = {},
    /** Igual para el título y el artista (viajan con la portada) y para la burbuja completa del mini. */
    textHidden: Boolean = false,
    onTitleBounds: (Rect) -> Unit = {},
    onArtistBounds: (Rect) -> Unit = {},
    onFrameBounds: (Rect) -> Unit = {},
    /** Opacidad del marco de cristal y de los controles (play, siguiente): la hoja del reproductor los apaga al abrir. */
    frameAlpha: () -> Float = { 1f },
    controlsAlpha: () -> Float = { 1f },
    artAlpha: () -> Float = { 1f },
    /** Arrastrar el mini hacia arriba abre el reproductor siguiendo al dedo: [onOpenDrag] recibe lo arrastrado (px). */
    onOpenDrag: (Float) -> Unit = {},
    /** Al soltar, con la velocidad vertical del dedo (px/s, negativa = hacia arriba). */
    onOpenDragEnd: (Float) -> Unit = {},
) {
    val c = Deathwish.colors
    val shape = RoundedCornerShape(MiniBubbleCorner)
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()

    // Deslizar el mini cambia de canción: izquierda = siguiente, derecha = anterior. El contenido sigue al dedo con
    // resistencia, vuelve con un resorte y la canción nueva entra desde el lado del que vino el gesto.
    val swipe = remember { Animatable(0f) }
    var direction by remember { mutableIntStateOf(1) } // 1: la nueva entra por la derecha; -1: por la izquierda
    val swipeThreshold = with(LocalDensity.current) { 72.dp.toPx() }
    val press = rememberSaltPress()
    val returnSpring = spring<Float>(dampingRatio = 0.72f, stiffness = 380f)
    val textGapPx = with(LocalDensity.current) { 12.dp.toPx() }
    val textFadePx = with(LocalDensity.current) { 26.dp.toPx() }
    val textBlurPx = with(LocalDensity.current) { 3.dp.toPx() }

    Box(
        modifier = modifier
            .widthIn(max = BarMaxWidth)
            .fillMaxWidth()
            .height(64.dp)
            .onGloballyPositioned { onFrameBounds(it.boundsInRoot()) }
            .graphicsLayer {
                // Al deslizar para cambiar de canción la burbuja se estira hacia el dedo (el borde contrario se
                // queda) y se aplasta un poco; al soltar vuelve con el rebote del propio resorte
                val k = (abs(swipe.value) / swipeThreshold).coerceAtMost(1f)
                transformOrigin = TransformOrigin(if (swipe.value < 0f) 1f else 0f, 0.5f)
                scaleX = 1f + 0.025f * k
                scaleY = 1f - 0.015f * k
            }
            .elasticClickable(
                onClick = {
                    haptics.soft()
                    onOpen()
                },
                // La animación de toque es la de Salt (vidrio y contenido la comparten)
                pressedScale = 1f,
                role = null,
            )
            .pointerInput(Unit) {
                // Arrastrar hacia arriba: el reproductor se abre siguiendo al dedo y se queda donde lo sueltes
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val tracker = VelocityTracker()
                    tracker.addPointerInputChange(down)
                    var up = 0f
                    val first = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                        if (overSlop < 0f) {
                            change.consume()
                            tracker.addPointerInputChange(change)
                            up = -overSlop
                            onOpenDrag(up)
                        }
                    }
                    if (first != null) {
                        verticalDrag(first.id) { change ->
                            change.consume()
                            tracker.addPointerInputChange(change)
                            up = (up - change.positionChange().y).coerceAtLeast(0f)
                            onOpenDrag(up)
                        }
                        onOpenDragEnd(tracker.calculateVelocity().y)
                    }
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragEnd = {
                        val dx = swipe.value
                        if (abs(dx) > swipeThreshold) {
                            direction = if (dx < 0f) 1 else -1
                            haptics.confirm()
                            if (dx < 0f) engine.next() else engine.previous()
                        }
                        scope.launch { swipe.animateTo(0f, returnSpring) }
                    },
                    onDragCancel = { scope.launch { swipe.animateTo(0f, returnSpring) } },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        scope.launch { swipe.snapTo(swipe.value + amount * 0.55f) }
                    },
                )
            },
    ) {
        // Marco de cristal
        GlassSurface(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = frameAlpha() }
                .shadow(
                    elevation = 20.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black,
                    spotColor = Color.Black,
                ),
            shape = shape,
            strong = true,
            refract = true,
            press = press,
        ) {}

        Box(modifier = Modifier.matchParentSize().followSaltPress(press).graphicsLayer { alpha = frameAlpha() }.clip(shape)) {
            MiniProgress(engine = engine, durationMs = song.durationMs, modifier = Modifier.align(Alignment.BottomStart))
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .followSaltPress(press)
                .padding(start = 12.dp, end = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val artShape = RoundedCornerShape(CoverCorners.Mini)
            // Portada y textos cambian juntos al cambiar de canción (resorte + fundido)
            AnimatedContent(
                targetState = song,
                contentKey = { it.id },
                modifier = Modifier.weight(1f),
                transitionSpec = {
                    val dir = direction
                    (
                        slideInHorizontally(
                            animationSpec = spring(
                                dampingRatio = 0.85f,
                                stiffness = Spring.StiffnessMediumLow,
                                visibilityThreshold = IntOffset.VisibilityThreshold,
                            ),
                        ) { full -> dir * full / 2 } + fadeIn(tween(260))
                        ) togetherWith (
                        slideOutHorizontally(
                            animationSpec = spring(
                                dampingRatio = 0.85f,
                                stiffness = Spring.StiffnessMediumLow,
                                visibilityThreshold = IntOffset.VisibilityThreshold,
                            ),
                        ) { full -> -dir * full / 2 } + fadeOut(tween(160))
                        )
                },
                label = "miniSong",
            ) { shown ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    ArtworkImage(
                        song = shown,
                        modifier = Modifier
                            .size(44.dp)
                            .onGloballyPositioned { onArtBounds(it.boundsInRoot()) }
                            .graphicsLayer { alpha = if (artHidden) 0f else artAlpha() },
                        shape = artShape,
                        loadSize = 44.dp,
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            // Al deslizar, SOLO el texto se va al lado (la portada se queda): pasa por debajo de la
                            // portada (o de los controles), se difumina un poco y se apaga contra ese borde
                            .graphicsLayer {
                                val s = swipe.value
                                val k = (abs(s) / (swipeThreshold * 2f)).coerceIn(0f, 1f)
                                translationX = s
                                alpha = (if (textHidden) 0f else 1f) * (1f - 0.3f * k)
                                compositingStrategy = CompositingStrategy.Offscreen
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && k > 0.02f) {
                                    renderEffect = BlurEffect(textBlurPx * k, textBlurPx * k, TileMode.Decal)
                                }
                            }
                            .drawWithContent {
                                drawContent()
                                val s = swipe.value
                                if (s < -0.5f) {
                                    // borde derecho de la portada, en coordenadas del texto
                                    val edge = -textGapPx - s
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color.Transparent, Color.Black),
                                            startX = edge,
                                            endX = edge + textFadePx,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                } else if (s > 0.5f) {
                                    // borde izquierdo de los controles
                                    val edge = size.width + textGapPx - s
                                    drawRect(
                                        brush = Brush.horizontalGradient(
                                            colors = listOf(Color.Black, Color.Transparent),
                                            startX = edge - textFadePx,
                                            endX = edge,
                                        ),
                                        blendMode = BlendMode.DstIn,
                                    )
                                }
                            },
                    ) {
                        // Si el título no cabe, su borde derecho se difumina (no se corta en seco), igual que al volar
                        var titleWidth by remember(shown.id) { mutableIntStateOf(0) }
                        var titleSpace by remember(shown.id) { mutableIntStateOf(0) }
                        Text(
                            text = shown.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = c.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                            onTextLayout = { titleWidth = it.size.width },
                            modifier = Modifier
                                // Todo el ancho disponible: así el título que viaja solo se difumina si no cabe
                                .fillMaxWidth()
                                .onGloballyPositioned {
                                    titleSpace = it.size.width
                                    onTitleBounds(it.boundsInRoot())
                                }
                                .overflowFade(titleWidth > titleSpace && titleSpace > 0)
                                .basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1500),
                        )
                        // Igual que el título: si no cabe se difumina (el artista que viaja desde el grande también se difumina)
                        var artistOverflow by remember(shown.id) { mutableStateOf(false) }
                        Text(
                            text = if (isMixing) "Mezclando…" else shown.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isMixing) c.accent else c.textSecondary,
                            maxLines = 1,
                            softWrap = false,
                            onTextLayout = { artistOverflow = it.didOverflowWidth },
                            modifier = Modifier
                                .fillMaxWidth()
                                .onGloballyPositioned { onArtistBounds(it.boundsInRoot()) }
                                .overflowFade(artistOverflow),
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .graphicsLayer { alpha = controlsAlpha() }
                    .elasticClickable(onClick = {
                            haptics.confirm()
                            engine.toggle()
                        },
                        pressedScale = 0.88f),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                    tint = c.textPrimary,
                    modifier = Modifier.size(30.dp),
                )
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .graphicsLayer { alpha = controlsAlpha() }
                    .elasticClickable(onClick = {
                            haptics.tap()
                            direction = 1
                            engine.next()
                        },
                        pressedScale = 0.88f),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = "Siguiente",
                    tint = c.textPrimary,
                    modifier = Modifier.size(28.dp),
                )
            }
        }
    }
}

/** Línea de progreso en el borde inferior; se lee en la fase de dibujo para no recomponer toda la tarjeta. */
@Composable
private fun MiniProgress(engine: MasterDjEngine, durationMs: Long, modifier: Modifier = Modifier) {
    val position by engine.positionMs.collectAsStateWithLifecycle()
    val accent = Deathwish.colors.accent
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(2.dp)
            .drawBehind {
                val fraction = if (durationMs > 0) (position.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
                drawRect(Color.White.copy(alpha = 0.08f), size = size)
                drawRect(accent.copy(alpha = 0.85f), topLeft = Offset.Zero, size = Size(size.width * fraction, size.height))
            },
    )
}

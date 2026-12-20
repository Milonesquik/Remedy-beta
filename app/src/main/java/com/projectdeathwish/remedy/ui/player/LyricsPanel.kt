package com.projectdeathwish.remedy.ui.player

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.snap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.layout
import androidx.compose.ui.graphics.asComposeRenderEffect
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.projectdeathwish.remedy.domain.model.AGENT_BOTH
import com.projectdeathwish.remedy.domain.model.LyricLine
import com.projectdeathwish.remedy.ui.motion.Motion
import kotlinx.coroutines.delay
import kotlin.math.max
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.geometry.Offset
import kotlin.math.roundToInt
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.audio.masterdj.MasterDjEngine
import com.projectdeathwish.remedy.domain.model.Lyrics
import com.projectdeathwish.remedy.domain.model.Song
import com.projectdeathwish.remedy.ui.LocalRemedyApp
import com.projectdeathwish.remedy.ui.components.GlassCapsuleButton
import com.projectdeathwish.remedy.ui.components.elasticClickable
import com.projectdeathwish.remedy.ui.theme.Deathwish
import com.projectdeathwish.remedy.ui.theme.RemedyTextStyles
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min

private fun lyricsUiOf(lyrics: Lyrics?): LyricsUi =
    if (lyrics == null || lyrics.lines.isEmpty()) LyricsUi.Missing else LyricsUi.Found(lyrics)

private sealed interface LyricsUi {
    data object Loading : LyricsUi
    data object Missing : LyricsUi
    data class Found(val lyrics: Lyrics) : LyricsUi
}

/**
 * Letra de la canción que suena. Si es sincronizada (.lrc / .ttml) la línea actual se resalta y la lista
 * se desplaza sola; tocar una línea salta a ese momento. Si no hay letra se puede importar un archivo.
 */
@Composable
fun LyricsPanel(
    song: Song,
    engine: MasterDjEngine,
    folderUri: String?,
    modifier: Modifier = Modifier,
    /** Modo inmersivo (3 s sin tocar): los controles se ocultan y las demás líneas se desenfocan más. */
    immersive: Boolean = false,
) {
    val repo = LocalRemedyApp.current.lyricsRepository
    var showTranslation by rememberSaveable { mutableStateOf(false) }
    val emphasis by animateFloatAsState(
        targetValue = if (immersive) 1f else 0f,
        animationSpec = tween(durationMillis = 800, easing = Motion.Emphasized),
        label = "lyricsEmphasis",
    )
    val scope = rememberCoroutineScope()
    var reload by remember { mutableIntStateOf(0) }
    var importFailed by remember(song.id) { mutableStateOf(false) }

    // Si la letra ya se buscó (se precarga al cambiar de canción), aparece en el primer fotograma, sin "Buscando letra…"
    val firstUi = remember(song.id, folderUri) { repo.peek(song, folderUri)?.let { lyricsUiOf(it.lyrics) } ?: LyricsUi.Loading }
    val ui by produceState<LyricsUi>(firstUi, song.id, folderUri, reload) {
        val hit = repo.peek(song, folderUri)
        if (hit != null) {
            value = lyricsUiOf(hit.lyrics)
            return@produceState
        }
        value = LyricsUi.Loading
        value = lyricsUiOf(repo.load(song, folderUri))
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = repo.import(song, uri)
                if (imported != null) {
                    importFailed = false
                    reload++
                } else {
                    importFailed = true
                }
            }
        }
    }
    val pickFile: () -> Unit = { picker.launch(arrayOf("*/*")) }

    Box(modifier = modifier.fillMaxSize()) {
        when (val state = ui) {
            LyricsUi.Loading -> CenteredMessage(title = "Buscando letra…", message = null)

            LyricsUi.Missing -> CenteredMessage(
                title = "Sin letra para esta canción",
                message = if (importFailed) {
                    "No pude leer ese archivo. Tiene que ser un .lrc o un .ttml."
                } else {
                    "Importa un archivo .lrc o .ttml, o elige tu carpeta de letras en Ajustes."
                },
                actionText = "Importar letra",
                onAction = pickFile,
            )

            is LyricsUi.Found -> {
                if (state.lyrics.synced) {
                    key(state.lyrics) {
                        CascadeLyrics(
                            lyrics = state.lyrics,
                            engine = engine,
                            showTranslation = showTranslation && state.lyrics.hasTranslation,
                            emphasis = { emphasis },
                        )
                    }
                } else {
                    PlainLyrics(lyrics = state.lyrics)
                }
                // Acciones de la letra: se apagan en el modo inmersivo
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .graphicsLayer { alpha = 1f - emphasis },
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    if (state.lyrics.hasTranslation) {
                        Text(
                            text = if (showTranslation) "Original" else "Traducción",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (showTranslation) Deathwish.colors.accent else Deathwish.colors.textSecondary,
                            modifier = Modifier
                                .elasticClickable(onClick = { showTranslation = !showTranslation }, role = null)
                                .padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                    Text(
                        text = "Cambiar",
                        style = MaterialTheme.typography.labelMedium,
                        color = Deathwish.colors.textSecondary,
                        modifier = Modifier
                            .elasticClickable(onClick = pickFile, role = null)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CenteredMessage(
    title: String,
    message: String?,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val c = Deathwish.colors
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = c.textPrimary,
            textAlign = TextAlign.Center,
        )
        if (message != null) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
        if (actionText != null && onAction != null) {
            GlassCapsuleButton(
                text = actionText,
                onClick = onAction,
                filled = true,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

/** Difumina arriba y abajo para que las líneas entren y salgan suavemente. */
private fun Modifier.fadingEdges(): Modifier = this
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent,
                0.12f to Color.Black,
                0.80f to Color.Black,
                1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }

private class LineMetrics {
    var tops: IntArray = IntArray(0)
    var heights: IntArray = IntArray(0)
}

private const val EdgeBlurDp = 7f

/** Guarda el último RenderEffect de desenfoque (se redondea el radio a medios píxeles para no recrearlo en cada fotograma). */
private class BlurCache {
    private var key = -1
    private var cached: RenderEffect? = null
    fun effect(radiusPx: Float): RenderEffect? {
        val q = (radiusPx * 2f).roundToInt()
        if (q < 1) return null
        if (q != key) {
            key = q
            cached = BlurEffect(q / 2f, q / 2f, TileMode.Decal)
        }
        return cached
    }
}

/** Dónde queda la línea activa: fracción de la altura del panel. */
private const val AnchorFraction = 0.4f

private const val CascadeMs = 850f
private const val StaggerMs = 45f
private const val StaggerSteps = 9
private const val CascadeTotalMs = CascadeMs + StaggerMs * StaggerSteps

/**
 * Estado de la cascada: UN solo reloj para toda la letra (en vez de una animación por línea).
 * Cada línea calcula su desplazamiento al dibujar: parte de donde estaba ([starts]) y llega a [target]
 * con su propio retraso. Así cambiar de línea no recompone ni lanza decenas de corrutinas.
 */
private class CascadeState {
    var starts = FloatArray(0)
    var target = 0f
    var forward = true
    var anchor = 0
    var viewportH = 0f
    var ready by mutableStateOf(false)

    /** Milisegundos transcurridos desde el último cambio de línea (0..[CascadeTotalMs]). */
    val clock = Animatable(CascadeTotalMs)

    fun offsetOf(index: Int): Float {
        if (index >= starts.size) return target
        val order = if (forward) index - anchor else anchor - index
        val lag = order.coerceIn(0, StaggerSteps) * StaggerMs
        val f = ((clock.value - lag) / CascadeMs).coerceIn(0f, 1f)
        val e = if (f >= 1f) 1f else Motion.Emphasized.transform(f)
        return starts[index] + (target - starts[index]) * e
    }
}

/**
 * Letra sincronizada en cascada:
 * - La línea que suena queda SIEMPRE en el centro del panel; al cambiar de línea todas suben, una tras otra
 *   (cada línea arranca unos milisegundos después de la anterior) con una curva suave y larga.
 * - Si el archivo trae palabras, la línea activa se rellena palabra por palabra; si no, se ilumina entera.
 * - Dúos: la voz 2 se alinea a la derecha, "a dúo" al centro; los coros salen más pequeños.
 * - Se puede arrastrar para explorar la letra (vuelve sola a la línea que suena) y tocar una línea para saltar a ella.
 *
 * Rendimiento: la posición se suaviza por fotograma y solo la lee el dibujo de la línea activa; el movimiento de
 * todas las líneas sale de un único reloj leído en la capa gráfica; el difuminado de los bordes es un factor de
 * alfa por línea (sin capas fuera de pantalla) y no hay desenfoque por línea.
 */
@Composable
private fun CascadeLyrics(
    lyrics: Lyrics,
    engine: MasterDjEngine,
    showTranslation: Boolean,
    emphasis: () -> Float,
) {
    val position = rememberSmoothPosition(engine)
    // Solo cambian cuando cambia la línea, no en cada fotograma
    val current by remember(lyrics) { derivedStateOf { lyrics.indexAt(position.value) } }
    val firstActive by remember(lyrics) { derivedStateOf { lyrics.firstActiveIndex(position.value, current) } }

    val metrics = remember(lyrics) { LineMetrics() }
    val cascade = remember(lyrics) { CascadeState() }
    var viewport by remember { mutableStateOf(IntSize.Zero) }
    val userScroll = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }

    // Cascada: al cambiar de línea (o de tamaño) se recalcula a dónde va cada línea y se lanza el reloj
    LaunchedEffect(current, viewport) {
        val tops = metrics.tops
        val heights = metrics.heights
        if (viewport.height == 0 || tops.isEmpty()) return@LaunchedEffect
        val a = current.coerceIn(0, tops.lastIndex)
        // La línea que suena queda a ~40 % de la altura (como en la referencia), no en el centro
        val newTarget = viewport.height * AnchorFraction - (tops[a] + heights[a] / 2f)
        val sameViewport = cascade.viewportH == viewport.height.toFloat()
        cascade.viewportH = viewport.height.toFloat()
        if (!cascade.ready || !sameViewport || abs(a - cascade.anchor) > 14) {
            cascade.starts = FloatArray(tops.size) { newTarget }
            cascade.target = newTarget
            cascade.anchor = a
            cascade.forward = true
            cascade.clock.snapTo(CascadeTotalMs)
            cascade.ready = true
            return@LaunchedEffect
        }
        if (a == cascade.anchor && newTarget == cascade.target) return@LaunchedEffect
        val from = FloatArray(tops.size) { cascade.offsetOf(it) }
        cascade.forward = a >= cascade.anchor
        cascade.anchor = a
        cascade.target = newTarget
        cascade.starts = from
        cascade.clock.snapTo(0f)
        cascade.clock.animateTo(CascadeTotalMs, tween(CascadeTotalMs.toInt(), easing = LinearEasing))
    }

    // Tras explorar a mano, la letra vuelve sola a la línea que suena
    LaunchedEffect(interaction) {
        if (interaction > 0) {
            delay(2800)
            if (!dragging) userScroll.animateTo(0f, tween(durationMillis = 900, easing = Motion.Emphasized))
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .clipToBounds()
            .onSizeChanged { viewport = it }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = {
                        dragging = true
                        interaction++
                    },
                    onDragEnd = {
                        dragging = false
                        interaction++
                    },
                    onDragCancel = {
                        dragging = false
                        interaction++
                    },
                    onVerticalDrag = { change, amount ->
                        change.consume()
                        scope.launch { userScroll.snapTo(userScroll.value + amount) }
                    },
                )
            },
    ) {
        Layout(
            content = {
                lyrics.lines.forEachIndexed { index, line ->
                    val active = current >= 0 && index in firstActive..current
                    val distance = if (current < 0) index + 1 else abs(index - current)
                    LyricLineItem(
                        line = line,
                        index = index,
                        active = active,
                        distance = min(distance, 3),
                        metrics = metrics,
                        cascade = cascade,
                        userScroll = userScroll,
                        position = position,
                        showTranslation = showTranslation,
                        emphasis = emphasis,
                        onClick = {
                            engine.seekTo(line.timeMs)
                            scope.launch { userScroll.animateTo(0f, tween(700, easing = Motion.Emphasized)) }
                        },
                    )
                }
            },
            modifier = Modifier.fillMaxSize(),
        ) { measurables, constraints ->
            val loose = Constraints(maxWidth = constraints.maxWidth)
            val placeables = measurables.map { it.measure(loose) }
            val tops = IntArray(placeables.size)
            val heights = IntArray(placeables.size)
            var y = 0
            for (i in placeables.indices) {
                tops[i] = y
                heights[i] = placeables[i].height
                y += heights[i]
            }
            metrics.tops = tops
            metrics.heights = heights
            // El nodo ocupa todo el panel (así las líneas desplazadas siguen recibiendo toques)
            layout(constraints.maxWidth, constraints.maxHeight) {
                for (i in placeables.indices) placeables[i].placeRelative(0, tops[i])
            }
        }
    }
}

@Composable
private fun LyricLineItem(
    line: LyricLine,
    index: Int,
    active: Boolean,
    distance: Int,
    metrics: LineMetrics,
    cascade: CascadeState,
    userScroll: Animatable<Float, AnimationVector1D>,
    position: State<Long>,
    showTranslation: Boolean,
    emphasis: () -> Float,
    onClick: () -> Unit,
) {
    val alpha by animateFloatAsState(
        targetValue = if (active) 1f else when (distance) {
            1 -> 0.5f
            2 -> 0.38f
            else -> 0.28f
        },
        animationSpec = tween(durationMillis = 650),
        label = "lyricAlpha",
    )
    // Las líneas que no se están leyendo se desenfocan más cuanto más lejos están (Android 12+)
    val blurDp by animateFloatAsState(
        targetValue = if (active) 0f else when (distance) {
            1 -> 2f
            2 -> 4.5f
            else -> 7f
        },
        animationSpec = tween(durationMillis = 650),
        label = "lyricBlur",
    )
    val blurCache = remember { BlurCache() }
    val scale by animateFloatAsState(
        targetValue = if (active) 1f else if (line.background) 0.84f else 0.9f,
        animationSpec = tween(durationMillis = 750, easing = Motion.Emphasized),
        label = "lyricScale",
    )

    val align = when (line.agent) {
        2 -> TextAlign.End
        AGENT_BOTH -> TextAlign.Center
        else -> TextAlign.Start
    }
    val originX = when (align) {
        TextAlign.End -> 1f
        TextAlign.Center -> 0.5f
        else -> 0f
    }
    val style = if (line.background) RemedyTextStyles.Lyric.copy(fontSize = 22.sp, lineHeight = 28.sp) else RemedyTextStyles.Lyric

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                // Todo se lee aquí (capa gráfica): ni el reloj de la cascada ni el desplazamiento recomponen nada
                val ty = cascade.offsetOf(index) + userScroll.value
                translationY = ty
                val vh = cascade.viewportH
                var edge = 1f
                if (vh > 0f && index < metrics.tops.size) {
                    val cy = (metrics.tops[index] + metrics.heights[index] / 2f + ty) / vh
                    val e = min(cy / 0.14f, (1f - cy) / 0.22f).coerceIn(0f, 1f)
                    edge = e * e * (3f - 2f * e)
                }
                val finalAlpha = if (cascade.ready) alpha * edge else 0f
                this.alpha = finalAlpha
                // Desenfoque por distancia a la línea activa + más desenfoque hacia los bordes que se desvanecen
                val blurPx = blurDp * (1f + 0.8f * emphasis()) * density + (1f - edge) * EdgeBlurDp * density
                renderEffect = if (finalAlpha > 0.02f) blurCache.effect(blurPx) else null
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(originX, 0.5f)
                compositingStrategy = if (renderEffect != null) CompositingStrategy.Auto else CompositingStrategy.ModulateAlpha
            }
            .elasticClickable(onClick = onClick, pressedScale = 0.97f, role = null)
            .padding(horizontal = 4.dp, vertical = if (line.background) 4.dp else 10.dp),
    ) {
        Column {
            LyricText(line = line, active = active, position = position, style = style, textAlign = align)
            val translated = line.translation
            if (showTranslation && !translated.isNullOrBlank()) {
                Text(
                    text = translated,
                    style = MaterialTheme.typography.titleMedium,
                    color = Deathwish.colors.textPrimary.copy(alpha = 0.62f),
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                )
            }
        }
    }
}

/**
 * Texto de una línea. Si la línea activa trae palabras, una capa propia dibuja la línea completa con una barrida de
 * color y una ola de letras que siguen el tiempo del archivo (ver [WordGeometry]) y un brillo, hecho con un shader,
 * solo en las palabras largas.
 */
@Composable
private fun LyricText(
    line: LyricLine,
    active: Boolean,
    position: State<Long>,
    style: TextStyle,
    textAlign: TextAlign,
) {
    val color = Deathwish.colors.textPrimary
    val timed = line
    val sweeping = active && timed.words.isNotEmpty()
    // Al activarse la línea baja suave a la base tenue; al terminar vuelve de golpe (lo cantado ya era blanco)
    val baseAlpha by animateFloatAsState(
        targetValue = if (sweeping) UnsungAlpha else 1f,
        animationSpec = if (sweeping) tween(durationMillis = 450) else snap(),
        label = "lyricBase",
    )
    // Al terminar la línea se desvanece el efecto (lo que quedara por llegar sube a su sitio)
    val holdState = animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = if (active) snap() else tween(durationMillis = 600, easing = Motion.Emphasized),
        label = "lyricHold",
    )
    // Al activarse la línea, las letras que aún no llegan bajan suave a su posición baja (no de golpe)
    val armState = animateFloatAsState(
        targetValue = if (sweeping) 1f else 0f,
        animationSpec = if (sweeping) tween(durationMillis = 450) else snap(),
        label = "lyricArm",
    )
    val holding by remember { derivedStateOf { holdState.value > 0.001f } }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val geometry = remember(layout, timed) { layout?.let { buildGeometry(it, timed) } }
    val glowEffects = remember { GlowEffects() }
    val density = LocalDensity.current
    val result = layout
    val overlayOn = (sweeping || (holding && timed.words.isNotEmpty())) && result != null && geometry != null
    // Cada letra de la línea activa con su propio layout (se miden una vez al activarse la línea; las repetidas salen de la caché)
    val measurer = rememberTextMeasurer(cacheSize = 96)
    val glyphs = remember(geometry, overlayOn) {
        if (overlayOn && geometry != null && geometry.perLetter && result != null) {
            val glyphStyle = result.layoutInput.style.copy(textAlign = TextAlign.Start)
            Array(geometry.letters) { i ->
                measurer.measure(
                    text = AnnotatedString(geometry.texts[i]),
                    style = glyphStyle,
                    overflow = TextOverflow.Visible,
                    softWrap = false,
                    maxLines = 1,
                )
            }
        } else {
            null
        }
    }

    Box(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = line.text.ifBlank { "♪" },
            style = style,
            // Con la capa de arriba activa, ella dibuja la línea completa (base + relleno) y este texto solo mide
            color = if (overlayOn) Color.Transparent else color.copy(alpha = baseAlpha),
            textAlign = textAlign,
            onTextLayout = { layout = it },
            modifier = Modifier.fillMaxWidth(),
        )
        if (overlayOn) {
            val padPx = with(density) { GlowPadDp.dp.toPx() }
            val radiusPx = with(density) { GlowRadiusDp.dp.toPx() }
            Box(
                modifier = Modifier
                    .matchParentSize()
                    // La capa es más grande que el texto (margen alrededor) para que el halo del shader no se corte;
                    // el tamaño que ve el resto de la pantalla no cambia
                    .layout { measurable, constraints ->
                        val pad = padPx.roundToInt()
                        val placeable = measurable.measure(
                            Constraints.fixed(constraints.maxWidth + pad * 2, constraints.maxHeight + pad * 2),
                        )
                        layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(-pad, -pad) }
                    }
                    .graphicsLayer {
                        renderEffect = glowEffects.effectFor(geometry!!, position.value, holdState.value, padPx, radiusPx)
                    }
                    .drawBehind {
                        withTransform({ translate(padPx, padPx) }) {
                            drawWords(result!!, geometry!!, glyphs, position.value, color, baseAlpha, holdState.value, armState.value)
                        }
                    },
            )
        }
    }
}

/**
 * La línea activa como la hace la referencia (medida fotograma a fotograma en el video):
 *
 * Todo ocurre alrededor de un FRENTE que recorre la línea de izquierda a derecha. Se mide en px a lo largo de la línea
 * (los renglones se suman uno tras otro). Dentro de cada palabra el frente avanza a velocidad constante entre el inicio
 * y el fin que marca el archivo; entre palabras avanza de la fin de una al inicio de la siguiente.
 *  - COLOR: detrás del frente el texto es blanco puro y delante es tenue, con un borde suave de ~6,5 dp. El borde se
 *    ve dentro de cada letra (una letra puede estar a medias), no letra por letra.
 *  - OLA: las letras que aún no han llegado están más BAJAS ([LowerDp]); al acercarse el frente suben y se quedan en
 *    su sitio. El paso de abajo a su sitio ocupa ~58 dp (a ambos lados del frente), así que siempre hay varias letras
 *    subiendo a la vez y se ve una ola.
 */
private class WordGeometry(
    val wordStart: LongArray,
    val wordEnd: LongArray,
    /** Índice de la primera letra de cada palabra y cuántas letras tiene. */
    val wordFirst: IntArray,
    val wordCount: IntArray,
    /** Por letra (en orden de lectura): renglón y caja. */
    val row: IntArray,
    val left: FloatArray,
    val top: FloatArray,
    val right: FloatArray,
    val bottom: FloatArray,
    /** Por letra: la línea base de su renglón (px) y el texto que la forma (una letra con sus acentos). */
    val baseline: FloatArray,
    val texts: Array<String>,
    /**
     * true si cada letra puede dibujarse por separado sin cambiar cómo se ve (alfabetos que no unen letras). En árabe,
     * hebreo, hindi… la forma de una letra depende de las vecinas, y ahí se usa el dibujo por tramos de siempre.
     */
    val perLetter: Boolean,
    /** Por letra: dónde empieza y acaba a lo largo de la línea (px; los renglones se encadenan). */
    val cLeft: FloatArray,
    val cRight: FloatArray,
    /** Puntos de paso del frente: (instante ms, posición a lo largo de la línea) al inicio y al fin de cada palabra. */
    private val anchorT: FloatArray,
    private val anchorC: FloatArray,
) {
    val letters: Int get() = row.size

    /** Velocidad (px/ms) del tramo [k] -> [k + 1], acotada para que prolongar el frente fuera de la línea sea sensato. */
    private fun speed(k: Int): Float {
        val dt = anchorT[k + 1] - anchorT[k]
        val v = if (dt > 1f) (anchorC[k + 1] - anchorC[k]) / dt else 0.3f
        return v.coerceIn(0.1f, 0.8f)
    }

    /** Posición del frente en el instante [positionMs]; antes de la primera palabra y tras la última se prolonga. */
    fun frontAt(positionMs: Long): Float {
        val n = anchorT.size
        if (n < 2) return 0f
        val t = (positionMs + WordLeadMs).toFloat()
        if (t <= anchorT[0]) return anchorC[0] - (anchorT[0] - t) * speed(0)
        if (t >= anchorT[n - 1]) return anchorC[n - 1] + (t - anchorT[n - 1]) * speed(n - 2)
        var k = 1
        while (k < n - 1 && anchorT[k] < t) k++
        val t0 = anchorT[k - 1]
        val t1 = anchorT[k]
        val f = if (t1 > t0) (t - t0) / (t1 - t0) else 1f
        return anchorC[k - 1] + (anchorC[k] - anchorC[k - 1]) * f
    }
}

/** Cuánto más abajo están las letras que aún no han llegado (dp). Medido en la referencia: ~9 px = 3,3 dp. */
private const val LowerDp = 3.25f

/** Semianchura (dp) de la zona donde las letras pasan de abajo a su sitio, a cada lado del frente. Medido: ~80 px. */
private const val WaveHalfDp = 29f

/** Anchura (dp) del borde suave de la barrida de color. Medido: ~18 px. */
private const val EdgeDp = 6.5f

/** Opacidad de lo aún no cantado (la pone [LyricText]) y de lo ya cantado. Medido: ~0,4 y 1,0. */
private const val UnsungAlpha = 0.40f
private const val SungAlpha = 1.0f

/** El frente va un poco adelantado respecto al instante del archivo, para que el arranque no se sienta tarde. */
private const val WordLeadMs = 38L

/**
 * Solo las palabras que duran al menos esto tienen brillo. Cada letra va tomando brillo tras ser alcanzada por el
 * frente (en ~[GlowRiseMs]) y todas lo pierden a la vez poco después de que acaba la palabra ([GlowFadeMs]).
 */
private const val GlowMinMs = 1000L
private const val GlowRiseMs = 800f
private const val GlowFadeMs = 400f

/** Intensidad del halo en el borde de la letra (medida en la referencia: ~0,24). */
private const val GlowStrength = 0.28f

/** Radio del halo (dp) y margen extra que se le da a la capa para que no se corte. */
private const val GlowRadiusDp = 7f
private const val GlowPadDp = 12f

/**
 * Margen vertical del recorte de cada renglón. Las letras bajan y suben con la ola, y los trazos que sobresalen de la caja del
 * renglón (acentos, rabos de g/y/j, tildes) se cortaban. El primer renglón puede crecer mucho por arriba y el último por abajo
 * (no hay otro texto ahí); entre renglones se deja un margen pequeño para no colar las letras del renglón vecino.
 */
private const val EdgePadFraction = 0.45f
private const val InnerPadFraction = 0.08f

private fun clipTop(geo: WordGeometry, i: Int): Float {
    val h = geo.bottom[i] - geo.top[i]
    return geo.top[i] - h * (if (geo.row[i] == geo.row[0]) EdgePadFraction else InnerPadFraction)
}

private fun clipBottom(geo: WordGeometry, i: Int): Float {
    val h = geo.bottom[i] - geo.top[i]
    return geo.bottom[i] + h * (if (geo.row[i] == geo.row[geo.row.size - 1]) EdgePadFraction else InnerPadFraction)
}

private fun smooth(x: Float): Float {
    val t = x.coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}

/** Dibuja las letras [from] hasta [to] (sin incluir), todas en el mismo renglón, de una vez y desplazadas [down] hacia abajo. */
private fun DrawScope.drawRun(result: TextLayoutResult, geo: WordGeometry, from: Int, to: Int, down: Float, paint: Color, padX: Float) {
    withTransform({ translate(0f, down) }) {
        clipRect(geo.left[from] - padX, clipTop(geo, from), geo.right[to - 1] + padX, clipBottom(geo, from)) {
            drawText(result, color = paint)
        }
    }
}

/** Igual que [drawRun] para un tramo de letras que puede cruzar renglones: un trozo por renglón. */
private fun DrawScope.drawRuns(result: TextLayoutResult, geo: WordGeometry, from: Int, to: Int, down: Float, paint: Color, padX: Float) {
    if (from >= to) return
    var runStart = from
    for (i in from + 1..to) {
        if (i == to || geo.row[i] != geo.row[runStart]) {
            drawRun(result, geo, runStart, i, down, paint, padX)
            runStart = i
        }
    }
}

/**
 * Dibuja TODA la línea activa (el Text de debajo se vuelve transparente mientras tanto) según el frente de la barrida
 * (ver [WordGeometry]). Lo que está lejos del frente se dibuja en tramos (una pasada por tramo); solo las pocas letras
 * que están dentro de la zona de la ola se dibujan una a una, con el borde de color como un degradado horizontal.
 * El brillo de las palabras largas no se dibuja aquí: lo añade un shader sobre esta capa ([GlowEffects]).
 */
private fun DrawScope.drawWords(
    result: TextLayoutResult,
    geo: WordGeometry,
    glyphs: Array<TextLayoutResult>?,
    positionMs: Long,
    color: Color,
    unsungAlpha: Float,
    hold: Float,
    arm: Float,
) {
    val n = geo.letters
    if (geo.wordStart.isEmpty() || n == 0) {
        drawText(result, color = color.copy(alpha = unsungAlpha))
        return
    }
    val lower = LowerDp.dp.toPx() * hold * arm
    val half = WaveHalfDp.dp.toPx()
    val edge = EdgeDp.dp.toPx()
    val padX = 1.dp.toPx()
    val lit = color.copy(alpha = 1f - (1f - SungAlpha) * hold)
    val dim = color.copy(alpha = unsungAlpha)
    val front = geo.frontAt(positionMs)

    // Alfabetos normales: cada letra se dibuja entera por su cuenta (sin recortes, nada se corta ni se pega a la vecina)
    if (geo.perLetter && glyphs != null && glyphs.size == n) {
        for (i in 0 until n) {
            val glyph = glyphs[i]
            val x = geo.left[i]
            val y = geo.baseline[i] - glyph.firstBaseline
            val behind = front - geo.cRight[i]
            val ahead = geo.cLeft[i] - front
            when {
                behind >= half -> drawText(glyph, color = lit, topLeft = Offset(x, y))
                ahead >= half -> drawText(glyph, color = dim, topLeft = Offset(x, y + lower))
                else -> {
                    val center = (geo.cLeft[i] + geo.cRight[i]) / 2f
                    val g = smooth((center - front + half) / (2f * half))
                    // El frente en las coordenadas de esta letra (su origen es el borde izquierdo de su caja)
                    val local = front - geo.cLeft[i]
                    val brush = Brush.horizontalGradient(
                        0f to lit,
                        1f to dim,
                        startX = local - edge / 2f,
                        endX = local + edge / 2f,
                    )
                    drawText(glyph, brush = brush, topLeft = Offset(x, y + lower * g))
                }
            }
        }
        return
    }

    // Letras ya lejos por detrás del frente (blancas, en su sitio) y lejos por delante (tenues, más bajas)
    var a = 0
    while (a < n && front - geo.cRight[a] >= half) a++
    var b = n
    while (b > a && geo.cLeft[b - 1] - front >= half) b--
    drawRuns(result, geo, 0, a, 0f, lit, padX)
    drawRuns(result, geo, b, n, lower, dim, padX)

    // Las letras dentro de la zona de la ola: altura según su distancia al frente y color con borde suave
    for (i in a until b) {
        val center = (geo.cLeft[i] + geo.cRight[i]) / 2f
        val g = smooth((center - front + half) / (2f * half))
        // El frente en las coordenadas x del renglón de esta letra
        val xf = front - (geo.cLeft[i] - geo.left[i])
        val brush = Brush.horizontalGradient(
            0f to lit,
            1f to dim,
            startX = xf - edge / 2f,
            endX = xf + edge / 2f,
        )
        withTransform({ translate(0f, lower * g) }) {
            clipRect(geo.left[i] - padX, clipTop(geo, i), geo.right[i] + padX, clipBottom(geo, i)) {
                drawText(result, brush = brush)
            }
        }
    }
}

/**
 * Brillo de las palabras largas HECHO CON UN SHADER (Android 13+): en vez de dibujar más copias del texto, un shader
 * AGSL recibe la capa de la línea ya dibujada y, dentro de la caja de cada palabra con brillo, suma un halo suave
 * alrededor de las letras (mira la opacidad de los píxeles vecinos en tres anillos). Así el halo sigue a las letras
 * tal como están pintadas en ese instante (incluida la ola) sin costar un solo dibujo de texto extra.
 * El halo solo aparece detrás del frente y crece poco a poco (una rampa de `fronts[i].y` px), como en la referencia.
 * Admite hasta 4 palabras con brillo a la vez (una que termina y se apaga, otra que empieza...).
 */
private const val GLOW_AGSL = """
uniform shader content;
uniform float4 rects[4];
uniform float2 fronts[4];
uniform float gains[4];
uniform float radius;
uniform float strength;

half4 main(float2 p) {
    half4 c = content.eval(p);
    float g = 0.0;
    for (int i = 0; i < 4; i++) {
        float4 r = rects[i];
        // Máscara suave: la caja de la palabra más un margen del tamaño del halo, con borde que se desvanece
        float mx = smoothstep(r.x - radius, r.x, p.x) * (1.0 - smoothstep(r.z, r.z + radius, p.x));
        float my = smoothstep(r.y - radius, r.y, p.y) * (1.0 - smoothstep(r.w, r.w + radius, p.y));
        // Solo detrás del frente, y creciendo con la distancia a él
        float h = smoothstep(fronts[i].x - fronts[i].y, fronts[i].x, p.x);
        g = max(g, gains[i] * mx * my * h);
    }
    if (g < 0.002) return c;

    float acc = 0.0;
    for (int k = 0; k < 8; k++) {
        float a = 0.785398 * float(k);
        float2 d = float2(cos(a), sin(a));
        acc += content.eval(p + d * radius * 0.35).a;
        acc += content.eval(p + d * radius * 0.70).a * 0.8;
        acc += content.eval(p + d * radius).a * 0.5;
    }
    float glow = clamp(acc / (8.0 * 2.3) * 1.7, 0.0, 1.0);
    float ga = glow * g * strength;
    // Halo blanco detrás del texto (color premultiplicado, "over" sobre lo ya dibujado)
    half k = half(1.0 - float(c.a));
    half4 halo = half4(half(ga), half(ga), half(ga), half(ga)) * k;
    return c + halo;
}
"""

private class GlowEffects {
    private val rects = FloatArray(16)
    private val fronts = FloatArray(8)
    private val gains = FloatArray(4)
    private var shader: Any? = null

    /** El efecto de brillo para este instante, o null si no hay ninguna palabra brillando (sin shader, sin coste). */
    fun effectFor(geo: WordGeometry, positionMs: Long, hold: Float, padPx: Float, radiusPx: Float): RenderEffect? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU || hold < 0.01f) return null
        return effect33(geo, positionMs, hold, padPx, radiusPx)
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun effect33(geo: WordGeometry, positionMs: Long, hold: Float, padPx: Float, radiusPx: Float): RenderEffect? {
        val front = geo.frontAt(positionMs)
        var n = 0
        for (w in geo.wordStart.indices) {
            if (n >= 4) break
            val start = geo.wordStart[w]
            val end = geo.wordEnd[w]
            if (end - start < GlowMinMs) continue
            // Se apaga de golpe y a la vez DESPUÉS de que termina la palabra
            val g = (1f - smooth((positionMs - end).toFloat() / GlowFadeMs)) * hold
            if (g < 0.01f) continue
            val first = geo.wordFirst[w]
            val last = first + geo.wordCount[w] - 1
            val cStart = geo.cLeft[first]
            val cEnd = geo.cRight[last]
            // Hasta que el frente no llega a la palabra no hay brillo
            if (front <= cStart) continue
            var l = Float.MAX_VALUE
            var r = 0f
            for (i in first..last) {
                l = min(l, geo.left[i])
                r = max(r, geo.right[i])
            }
            // Dónde está el frente en x dentro de la capa inflada (el texto empieza en padPx, padPx)
            val frontX = when {
                front >= cEnd || geo.row[first] != geo.row[last] -> r + padPx + 100000f
                else -> {
                    var i = first
                    while (i < last && geo.cRight[i] < front) i++
                    front - (geo.cLeft[i] - geo.left[i]) + padPx
                }
            }
            val speed = (cEnd - cStart) / (end - start).coerceAtLeast(1L).toFloat()
            rects[n * 4] = l + padPx
            rects[n * 4 + 1] = geo.top[first] + padPx
            rects[n * 4 + 2] = r + padPx
            rects[n * 4 + 3] = geo.bottom[last] + padPx
            fronts[n * 2] = frontX
            fronts[n * 2 + 1] = max(speed * GlowRiseMs, 24f)
            gains[n] = g
            n++
        }
        if (n == 0) return null
        for (i in n until 4) {
            gains[i] = 0f
            fronts[i * 2] = 0f
            fronts[i * 2 + 1] = 1f
        }
        val sh = (shader as? android.graphics.RuntimeShader) ?: android.graphics.RuntimeShader(GLOW_AGSL).also { shader = it }
        sh.setFloatUniform("rects", rects)
        sh.setFloatUniform("fronts", fronts)
        sh.setFloatUniform("gains", gains)
        sh.setFloatUniform("radius", radiusPx)
        sh.setFloatUniform("strength", GlowStrength)
        return android.graphics.RenderEffect.createRuntimeShaderEffect(sh, "content").asComposeRenderEffect()
    }
}

/** true si el carácter [k] es la cola de una letra anterior: marca combinada, selector de variante o 2.ª mitad de un par. */
private fun isClusterTail(text: String, k: Int, wordStart: Int): Boolean {
    if (k <= wordStart) return false
    val c = text[k]
    if (Character.isLowSurrogate(c) && Character.isHighSurrogate(text[k - 1])) return true
    return when (Character.getType(c).toByte()) {
        Character.NON_SPACING_MARK, Character.ENCLOSING_MARK, Character.COMBINING_SPACING_MARK -> true
        else -> c == '\uFE0F' || c == '\uFE0E' || c == '\u200D'
    }
}

/** Fin (sin incluir) de la letra que empieza en [k]: la letra más sus marcas y la 2.ª mitad de su par, hasta [limit]. */
private fun clusterEnd(text: String, k: Int, limit: Int): Int {
    var e = k + 1
    while (e < limit && isClusterTail(text, e, k)) e++
    return e
}

/** Alfabetos en los que cada letra se ve igual dibujada sola (latino, cirílico, griego, CJK, símbolos y números). */
private fun canDrawPerLetter(text: String): Boolean {
    var i = 0
    while (i < text.length) {
        val cp = text.codePointAt(i)
        i += Character.charCount(cp)
        if (cp == 0x200D || Character.isWhitespace(cp)) {
            if (cp == 0x200D) return false
            continue
        }
        when (Character.UnicodeScript.of(cp)) {
            Character.UnicodeScript.LATIN, Character.UnicodeScript.CYRILLIC, Character.UnicodeScript.GREEK,
            Character.UnicodeScript.COMMON, Character.UnicodeScript.INHERITED, Character.UnicodeScript.HAN,
            Character.UnicodeScript.HIRAGANA, Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL -> Unit
            else -> return false
        }
    }
    return true
}

/** Dónde cae cada letra en el texto ya maquetado y cuándo le llega el frente de la barrida. */
private fun buildGeometry(layout: TextLayoutResult, line: LyricLine): WordGeometry {
    val textLength = layout.layoutInput.text.length
    val capacity = min(line.words.sumOf { it.text.length }, textLength)
    val rowOf = IntArray(capacity)
    val lefts = FloatArray(capacity)
    val tops = FloatArray(capacity)
    val rights = FloatArray(capacity)
    val bottoms = FloatArray(capacity)
    val baselines = FloatArray(capacity)
    val letterTexts = arrayOfNulls<String>(capacity)
    val cLefts = FloatArray(capacity)
    val cRights = FloatArray(capacity)
    var n = 0
    // Posición acumulada a lo largo de la línea: dentro de un renglón incluye los huecos (espacios); al saltar de renglón sigue
    var cum = 0f

    val wStart = ArrayList<Long>()
    val wEnd = ArrayList<Long>()
    val wFirst = ArrayList<Int>()
    val wCount = ArrayList<Int>()
    val aT = ArrayList<Float>()
    val aC = ArrayList<Float>()

    var offset = 0
    for (word in line.words) {
        val start = offset
        offset += word.text.length
        var end = offset
        while (end > start && end <= line.text.length && line.text[end - 1].isWhitespace()) end--
        if (end <= start || end > textLength) continue

        val first = n
        for (k in start until end) {
            if (line.text[k].isWhitespace() || n >= capacity) continue
            // Las marcas que se pegan a la letra anterior (acentos sueltos, 2.ª mitad de un par) van con su letra
            if (isClusterTail(line.text, k, start)) continue
            val box = layout.getBoundingBox(k)
            if (box.right <= box.left) continue
            val r = layout.getLineForOffset(k)
            if (n > 0 && r == rowOf[n - 1]) cum += max(0f, box.left - rights[n - 1])
            rowOf[n] = r
            lefts[n] = box.left
            rights[n] = box.right
            tops[n] = layout.getLineTop(r)
            bottoms[n] = layout.getLineBottom(r)
            baselines[n] = layout.getLineBaseline(r)
            letterTexts[n] = line.text.substring(k, clusterEnd(line.text, k, end))
            cLefts[n] = cum
            cum += box.right - box.left
            cRights[n] = cum
            n++
        }
        if (n == first) continue
        // El frente pasa por el principio de la palabra en su inicio y por el final en su fin (tiempos crecientes)
        val prevT = if (aT.isEmpty()) Float.NEGATIVE_INFINITY else aT.last()
        val t0 = max(word.startMs.toFloat(), prevT)
        val t1 = max(word.endMs.toFloat(), t0)
        aT += t0
        aC += cLefts[first]
        aT += t1
        aC += cRights[n - 1]
        wStart += word.startMs
        wEnd += word.endMs
        wFirst += first
        wCount += n - first
    }
    return WordGeometry(
        wordStart = wStart.toLongArray(),
        wordEnd = wEnd.toLongArray(),
        wordFirst = wFirst.toIntArray(),
        wordCount = wCount.toIntArray(),
        row = rowOf.copyOf(n),
        left = lefts.copyOf(n),
        top = tops.copyOf(n),
        right = rights.copyOf(n),
        bottom = bottoms.copyOf(n),
        baseline = baselines.copyOf(n),
        texts = Array(n) { letterTexts[it] ?: "" },
        // Solo si las letras cubren TODO el texto visible de la línea (si faltara algo, se usa el dibujo por tramos)
        perLetter = canDrawPerLetter(line.text) &&
            (0 until n).sumOf { (letterTexts[it] ?: "").length } == line.text.count { !it.isWhitespace() },
        cLeft = cLefts.copyOf(n),
        cRight = cRights.copyOf(n),
        anchorT = aT.toFloatArray(),
        anchorC = aC.toFloatArray(),
    )
}

@Composable
private fun PlainLyrics(lyrics: Lyrics) {
    val c = Deathwish.colors
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .fadingEdges(),
        contentPadding = PaddingValues(top = 32.dp, bottom = 48.dp),
    ) {
        itemsIndexed(lyrics.lines) { _, line ->
            Text(
                text = line.text,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary.copy(alpha = 0.85f),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp, horizontal = 4.dp),
            )
        }
    }
}

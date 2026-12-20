package com.projectdeathwish.remedy.ui.player

import kotlin.math.abs
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.togetherWith
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import com.projectdeathwish.remedy.ui.haptics.rememberHaptics
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.input.pointer.util.addPointerInputChange
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.util.lerp
import com.projectdeathwish.remedy.ui.overlay.LocalOverlays
import kotlinx.coroutines.Job
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDown
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.snapshotFlow
import kotlinx.coroutines.delay
import kotlin.math.roundToInt
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.audio.masterdj.MasterDjEngine
import com.projectdeathwish.remedy.domain.model.Song
import com.projectdeathwish.remedy.ui.LocalRemedyApp
import com.projectdeathwish.remedy.ui.components.ArtworkImage
import com.projectdeathwish.remedy.ui.components.CoverCorners
import com.projectdeathwish.remedy.ui.components.GlassIconButton
import com.projectdeathwish.remedy.ui.components.elasticClickable
import com.projectdeathwish.remedy.ui.components.overflowFade
import com.projectdeathwish.remedy.ui.glass.LocalBackdrop
import com.projectdeathwish.remedy.ui.glass.backdropHost
import com.projectdeathwish.remedy.ui.glass.rememberBackdropState
import com.projectdeathwish.remedy.ui.motion.Motion
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Estado compartido del gesto de arrastrar hacia abajo: lo lee la "hoja" (RemedyRoot) para mover y cerrar todo el
 * reproductor junto con sus esquinas redondeadas.
 */
@Stable
class PlayerSheetState(initiallyOpen: Boolean = false) {
    var dragging by mutableStateOf(false)
    var dragOffset by mutableFloatStateOf(0f)

    /** Sección en la que se dejó el reproductor al cerrarlo (letra y/o cola): al abrirlo vuelve a ella. */
    var lyricsOpen by mutableStateOf(false)
    var queueOpen by mutableStateOf(false)

    /** Sube cuando hay que volver a lanzar la animación de abrir/cerrar hacia el destino actual (p. ej. al soltar una hoja atrapada). */
    var settleTick by mutableIntStateOf(0)

    /** 0 = cerrada (solo el mini), 1 = abierta del todo. */
    val progress = Animatable(if (initiallyOpen) 1f else 0f)
    var heightPx by mutableFloatStateOf(0f)

    /** Cuánto arrastre (px) equivale a cerrar del todo la hoja: lo que hay hasta el mini, así el borde sigue al dedo 1:1. */
    val dragSpan: Float get() = (miniFrame?.top ?: (heightPx * 0.85f)).coerceAtLeast(1f)

    /** Cuánto está abierta ahora mismo, contando el arrastre del dedo (0..1). */
    val open: Float
        get() = (progress.value - dragOffset / dragSpan).coerceIn(0f, 1f)

    /** La burbuja del mini (en pantalla): la hoja se encierra en ella al cerrarse. */
    var miniFrame by mutableStateOf<Rect?>(null)

    /** Portada, título y artista del mini (en pantalla) y del completo (sin escala, relativos a la hoja). */
    var miniArt by mutableStateOf<Rect?>(null)
    var fullArt by mutableStateOf<Rect?>(null)
    var miniTitle by mutableStateOf<Rect?>(null)
    var fullTitle by mutableStateOf<Rect?>(null)
    var miniArtist by mutableStateOf<Rect?>(null)
    var fullArtist by mutableStateOf<Rect?>(null)

    /** true mientras se ve la portada (no la letra): solo entonces la portada viaja al mini. */
    var coverMode by mutableStateOf(true)

    /**
     * true si el completo tiene la portada y el título en la esquina (letra o cola abiertas). Los rectángulos
     * [fullTitle]/[fullArtist] conservan entonces su tamaño natural y el texto se dibuja a [CornerTitleScale].
     */
    var cornerMode by mutableStateOf(false)

    /** Ancho (px) de la portada en su sitio de reposo, sin escala: sirve para que sus esquinas sigan la misma proporción en la esquina. */
    var restArtWidth by mutableFloatStateOf(0f)

    /** Color del artista en el completo (el del mini es el secundario). */
    var artistColor: Color = Color.White

    /** Escala con la que respira la portada del completo (para aterrizar justo donde se ve). */
    var artScale: State<Float>? = null

    companion object {
        /** A partir de aquí la portada "voladora" ya aterrizó y se ve la real. */
        const val CoverLandedAt = 0.995f
    }
}

/**
 * Título y artista que viajan entre el mini y el completo junto con la portada (mismo progreso que la hoja).
 * Se dibuja el texto con el estilo del completo y se escala hasta el tamaño del mini; el color también se mezcla.
 */
@Composable
fun FlyingTitles(song: Song, state: PlayerSheetState, modifier: Modifier = Modifier) {
    if (state.fullTitle == null || state.fullArtist == null) return
    val primary = Deathwish.colors.textPrimary
    val secondary = Deathwish.colors.textSecondary
    Box(modifier = modifier.fillMaxSize()) {
        FlyingText(
            text = song.title,
            style = MaterialTheme.typography.headlineMedium,
            state = state,
            fullRect = { state.fullTitle },
            miniRect = { state.miniTitle },
            colorAt = { primary },
        )
        FlyingText(
            text = song.artist,
            style = MaterialTheme.typography.titleMedium,
            state = state,
            fullRect = { state.fullArtist },
            miniRect = { state.miniArtist },
            colorAt = { t -> androidx.compose.ui.graphics.lerp(secondary, state.artistColor, t) },
        )
    }
}

@Composable
private fun FlyingText(
    text: String,
    style: androidx.compose.ui.text.TextStyle,
    state: PlayerSheetState,
    fullRect: () -> Rect?,
    miniRect: () -> Rect?,
    colorAt: (Float) -> Color,
) {
    // Ancho real del texto (sin recortar): si es mayor que lo que cabe, la parte sobrante se desvanece
    val textWidth = remember(text) { mutableFloatStateOf(0f) }
    BasicText(
        text = text,
        style = style,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        color = { colorAt(state.open) },
        onTextLayout = { if (it.lineCount > 0) textWidth.floatValue = it.getLineRight(0) },
        modifier = Modifier
            .wrapContentWidth(align = Alignment.Start, unbounded = true)
            .graphicsLayer {
                val t = state.open
                val mini = miniRect()
                val full = fullRect()
                if (mini == null || full == null || full.height <= 0f) {
                    alpha = 0f
                    return@graphicsLayer
                }
                // En la esquina el texto final está a CornerTitleScale, no a tamaño natural
                val endScale = if (state.cornerMode) CornerTitleScale else 1f
                val scale = androidx.compose.ui.util.lerp(mini.height / full.height, endScale, t)
                transformOrigin = TransformOrigin(0f, 0f)
                scaleX = scale
                scaleY = scale
                translationX = androidx.compose.ui.util.lerp(mini.left, full.left, t)
                translationY = androidx.compose.ui.util.lerp(mini.top, full.top, t)
                // La capa fuera de pantalla solo hace falta cuando el texto se desvanece por no caber (ver drawWithContent)
                val visible = androidx.compose.ui.util.lerp(mini.width, full.width * endScale, t) / scale
                compositingStrategy =
                    if (textWidth.floatValue > visible + 1f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                val mini = miniRect()
                val full = fullRect()
                val fullWidth = textWidth.floatValue
                if (mini == null || full == null || full.height <= 0f || fullWidth <= 0f) return@drawWithContent
                val t = state.open
                val endScale = if (state.cornerMode) CornerTitleScale else 1f
                val scale = androidx.compose.ui.util.lerp(mini.height / full.height, endScale, t)
                // Ancho que cabe en cada momento (sin escala): del ancho del mini al del título grande
                val visible = androidx.compose.ui.util.lerp(mini.width, full.width * endScale, t) / scale
                if (fullWidth > visible + 1f && visible > 0f) {
                    val fade = min(26.dp.toPx() / scale, visible)
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black,
                            ((visible - fade) / size.width).coerceIn(0f, 1f) to Color.Black,
                            (visible / size.width).coerceIn(0f, 1f) to Color.Transparent,
                            1f to Color.Transparent,
                            startX = 0f,
                            endX = size.width,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
    )
}

/**
 * La portada que viaja entre el mini reproductor y el completo: sigue el progreso de la hoja (también al arrastrar
 * para cerrar), cambia de tamaño y de esquinas y, al bajar, se mete en el mini en vez de desaparecer.
 * Todo se calcula en la capa gráfica: no recompone nada por fotograma.
 */
@Composable
fun FlyingCover(song: Song, state: PlayerSheetState, modifier: Modifier = Modifier) {
    val density = LocalDensity.current
    val full = state.fullArt ?: return
    val fullDp = with(density) { full.width.toDp() }
    Box(modifier = modifier.fillMaxSize()) {
        ArtworkImage(
            song = song,
            modifier = Modifier
                .size(fullDp)
                .graphicsLayer {
                    val t = state.open
                    val mini = state.miniArt
                    val fullRect = state.fullArt
                    if (mini == null || fullRect == null) {
                        alpha = 0f
                        return@graphicsLayer
                    }
                    val breathe = if (state.cornerMode) 1f else (state.artScale?.value ?: 1f)
                    val fullWidth = fullRect.width * breathe
                    val fullX = fullRect.center.x - fullWidth / 2f
                    val fullY = fullRect.center.y - fullWidth / 2f
                    val width = androidx.compose.ui.util.lerp(mini.width, fullWidth, t)
                    val scale = width / fullRect.width
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = androidx.compose.ui.util.lerp(mini.left, fullX, t)
                    translationY = androidx.compose.ui.util.lerp(mini.top, fullY, t)
                    // En la esquina la portada real es la grande reducida: sus esquinas se reducen con ella (no un círculo)
                    val restWidth = state.restArtWidth
                    val fullCorner = CoverCorners.Full.toPx()
                    val endCorner = if (state.cornerMode && restWidth > 0f) fullCorner * fullRect.width / restWidth else fullCorner
                    val corner = androidx.compose.ui.util.lerp(CoverCorners.Mini.toPx(), endCorner, t)
                    shape = RoundedCornerShape(corner / scale)
                    clip = true
                },
            shape = RoundedCornerShape(0.dp),
            loadSize = fullDp,
        )
    }
}

/**
 * Reproductor a pantalla completa. Vive dentro de una hoja que sube desde abajo con las esquinas redondeadas
 * (ver RemedyRoot); aquí solo está el contenido, que se ve completo desde el primer fotograma.
 *
 * - Fondo "aurora" con los colores de la portada (el mismo que usa el modo Dinámico).
 * - Se cierra con el botón de arriba, deslizando hacia abajo o con "atrás".
 * - El botón de letra hace entrar la letra desde la derecha.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FullPlayer(
    song: Song,
    isPlaying: Boolean,
    isMixing: Boolean,
    /** Qué decidió la IA del AutoMix para la mezcla en curso ("Rock → Metal · mezcla DJ"); null si no aplica. */
    mixLabel: String?,
    engine: MasterDjEngine,
    lyricsFolderUri: String?,
    /** Si el ecualizador está activado (el botón del ecualizador se ilumina). */
    eqEnabled: Boolean,
    sheetState: PlayerSheetState,
    onCollapse: () -> Unit,
    /** Termina la hoja en abierta (true) o cerrada (false) con su animación normal; se usa al soltar una hoja atrapada a medias. */
    onSettle: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val c = Deathwish.colors
    val app = LocalRemedyApp.current
    val cover by app.dynamicAccent.color.collectAsStateWithLifecycle()
    val palette by app.dynamicAccent.palette.collectAsStateWithLifecycle()
    val halo by animateColorAsState(
        targetValue = cover ?: c.accent,
        animationSpec = tween(1100),
        label = "halo",
    )

    var showLyrics by remember { mutableStateOf(false) }
    // Para que al abrir el reproductor se restaure sin animar: al cerrarlo se destruye, así que la sección se guarda en la hoja
    var lyricsSnap by remember { mutableStateOf(false) }
    // La letra NO se cierra al bajar el reproductor: así la portada no reaparece ni viaja al mini desde la letra
    val haptics = rememberHaptics()
    val overlays = LocalOverlays.current
    val playerState by engine.state.collectAsStateWithLifecycle()
    val favorites by app.userLibrary.favorites.collectAsStateWithLifecycle()

    // ---- Cola ("A continuación"): 0 = portada y título en su sitio, 1 = en la esquina con la cola debajo.
    // Un solo valor lo mueve todo; el dedo lo arrastra y al soltar se asienta con un resorte.
    var queueP by remember { mutableFloatStateOf(0f) }
    var queueJob by remember { mutableStateOf<Job?>(null) }
    val queueVisible by remember { derivedStateOf { queueP > 0.001f } }
    val queueScope = rememberCoroutineScope()
    val queueSpan = with(LocalDensity.current) { 220.dp.toPx() }
    val animateQueue: (Float, Float) -> Unit = { target, velocity ->
        queueJob?.cancel()
        queueJob = queueScope.launch {
            animate(
                initialValue = queueP,
                targetValue = target,
                initialVelocity = velocity,
                animationSpec = spring(dampingRatio = 0.86f, stiffness = 260f),
            ) { value, _ -> queueP = value.coerceIn(0f, 1f) }
        }
    }

    // 0 = portada grande, 1 = letra (la portada y el título suben a la esquina, igual que con la cola)
    // 0 = portada grande, 1 = letra (la portada y el título suben a la esquina, igual que con la cola).
    // Es un Animatable para poder atraparlo con el dedo a mitad de camino.
    val lyricsAnim = remember { Animatable(0f) }
    var lyricsTick by remember { mutableIntStateOf(0) }
    // Velocidad del dedo al soltar un deslizamiento hacia la letra (NaN = no vino de un gesto)
    val lyricsFling = remember { floatArrayOf(Float.NaN) }
    LaunchedEffect(showLyrics, lyricsTick) {
        val target = if (showLyrics) 1f else 0f
        // Al pasar de la cola a la letra la portada ya está en la esquina: el valor salta y no se mueve nada
        if ((showLyrics && queueP > 0.05f) || lyricsSnap) {
            lyricsAnim.snapTo(target)
        } else if (!lyricsFling[0].isNaN()) {
            val velocity = lyricsFling[0]
            lyricsFling[0] = Float.NaN
            lyricsAnim.animateTo(target, spring(dampingRatio = 1f, stiffness = 380f), initialVelocity = velocity)
        } else {
            lyricsAnim.animateTo(target, tween(durationMillis = 650, easing = Motion.Emphasized))
        }
    }
    val lyricsProgress by lyricsAnim.asState()

    // true cuando portada y título están en la esquina (letra o cola): ahí el título no hace marquesina
    val cornerFixed by remember { derivedStateOf { maxOf(queueP, lyricsProgress) > 0.5f } }

    // ---- Modo inmersivo de la letra: tras 3 s sin tocar, los controles se ocultan y la letra se expande
    var immersive by remember { mutableStateOf(false) }
    var touching by remember { mutableStateOf(false) }
    var touchTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(showLyrics, queueVisible, touching, touchTick) {
        immersive = false
        if (showLyrics && !queueVisible && !touching) {
            delay(3000)
            immersive = true
        }
    }
    val immersiveP by animateFloatAsState(
        targetValue = if (immersive) 1f else 0f,
        animationSpec = tween(durationMillis = 800, easing = Motion.Emphasized),
        label = "immersive",
    )

    // "Atrás" y la flecha cierran primero la cola; con la cola cerrada, cierran el reproductor
    val collapse = {
        if (queueP > 0.02f) {
            haptics.soft()
            animateQueue(0f, 0f)
        } else {
            haptics.soft()
            onCollapse()
        }
    }
    BackHandler(onBack = collapse)

    // ---- Arrastrar hacia abajo para cerrar (no en la letra: ahí el gesto vertical es el scroll)
    val dismissThreshold = with(LocalDensity.current) { 140.dp.toPx() }
    val currentCollapse by rememberUpdatedState(collapse)
    val scope = rememberCoroutineScope()

    val backdrop = rememberBackdropState()

    // Rectángulo de la portada relativo a la hoja (sin escala), para la portada voladora
    val refs = remember { arrayOfNulls<LayoutCoordinates>(6) } // 0 raíz, 1 portada, 2 título, 3 artista, 4 zona central, 5 bloque de títulos
    val rest = remember { RestRects() }

    // ---- Memoria de sección: se recuerda si se cerró en la letra o en la cola y se restaura al abrir.
    // Hay que esperar a haber medido portada y títulos en su sitio de reposo (con la letra abierta ya no se pueden medir).
    val restoreLyrics = remember { sheetState.lyricsOpen }
    val restoreQueue = remember { sheetState.queueOpen }
    var restored by remember { mutableStateOf(!restoreLyrics && !restoreQueue) }
    LaunchedEffect(Unit) {
        if (!restored) {
            while (rest.art == null || rest.title == null || rest.artist == null || rest.zone == null || rest.block == null) {
                withFrameNanos { }
            }
            lyricsSnap = true
            if (restoreLyrics) showLyrics = true
            if (restoreQueue) queueP = 1f
            restored = true
            delay(80)
            lyricsSnap = false
        }
    }
    LaunchedEffect(restored) {
        if (restored) {
            snapshotFlow { showLyrics to (queueP > 0.5f) }.collect { (lyrics, queue) ->
                sheetState.lyricsOpen = lyrics
                sheetState.queueOpen = queue
            }
        }
    }
    // Alto completo del bloque inferior (barra+controles) medido antes de plegarse en el modo inmersivo
    val bottomFullPx = remember { FloatArray(1) }
    val density = LocalDensity.current
    // Mientras se restaura la letra o la cola, el destino ya es el de la esquina (no el de la portada grande)
    val cornerOpen = showLyrics || queueP > 0.5f || !restored
    val publishBounds = {
        val art = rest.art
        val title = rest.title
        val artist = rest.artist
        if (art != null && title != null && artist != null) {
            if (sheetState.restArtWidth != art.width) sheetState.restArtWidth = art.width
            val zone = rest.zone
            val block = rest.block
            if (cornerOpen && (zone == null || block == null)) {
                // Aún no se puede calcular la esquina: se conserva el destino anterior (que ya era el de la esquina)
            } else if (cornerOpen && zone != null && block != null) {
                // Portada y título están en la esquina: la portada voladora sale/aterriza ahí
                with(density) {
                    val cover = CornerCover.toPx()
                    val sc = CornerTitleScale
                    val tx = zone.left + cover + 14.dp.toPx() - block.left
                    val ty = zone.top + (cover - block.height * sc) / 2f - block.top
                    fun map(r: Rect) = Rect(
                        block.left + (r.left - block.left) * sc + tx,
                        block.top + (r.top - block.top) * sc + ty,
                        block.left + (r.right - block.left) * sc + tx,
                        block.top + (r.bottom - block.top) * sc + ty,
                    )
                    val corner = Rect(zone.left, zone.top, zone.left + cover, zone.top + cover)
                    if (corner != sheetState.fullArt) sheetState.fullArt = corner
                    // Tamaño natural (el texto voló a CornerTitleScale), colocado donde cae en la esquina
                    fun placed(r: Rect): Rect {
                        val m = map(r)
                        return Rect(m.left, m.top, m.left + r.width, m.top + r.height)
                    }
                    placed(title).let { if (it != sheetState.fullTitle) sheetState.fullTitle = it }
                    placed(artist).let { if (it != sheetState.fullArtist) sheetState.fullArtist = it }
                    if (!sheetState.cornerMode) sheetState.cornerMode = true
                }
            } else {
                if (sheetState.cornerMode) sheetState.cornerMode = false
                if (art != sheetState.fullArt) sheetState.fullArt = art
                if (title != sheetState.fullTitle) sheetState.fullTitle = title
                if (artist != sheetState.fullArtist) sheetState.fullArtist = artist
            }
        }
    }
    val updateBounds = {
        val root = refs[0]
        // Solo se mide con todo en su sitio de reposo (con la letra o la cola abiertas se mueven con graphicsLayer)
        if (root != null && root.isAttached && queueP < 0.001f && lyricsProgress < 0.001f) {
            fun rectOf(i: Int): Rect? {
                val c = refs[i]
                return if (c != null && c.isAttached) root.localBoundingBoxOf(c, false) else null
            }
            rectOf(1)?.let { rest.art = it }
            rectOf(2)?.let { rest.title = it }
            rectOf(3)?.let { rest.artist = it }
            rectOf(4)?.let { rest.zone = it }
            rectOf(5)?.let { rest.block = it }
        }
        publishBounds()
    }
    LaunchedEffect(cornerOpen) { publishBounds() }
    SideEffect {
        sheetState.coverMode = true
        sheetState.artistColor = halo
    }

    CompositionLocalProvider(LocalBackdrop provides backdrop) {
        Box(
            modifier = modifier
                .fillMaxSize()
                .onGloballyPositioned { coords ->
                    refs[0] = coords
                    updateBounds()
                }
                .pointerInput(Unit) {
                    // Cualquier toque saca al reproductor del modo inmersivo (no consume nada)
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            touching = event.changes.any { it.pressed }
                            if (event.changes.any { it.changedToDown() }) touchTick++
                        }
                    }
                }
                .pointerInput(showLyrics, dismissThreshold, queueSpan) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // Tocar una animación en marcha (abrir/cerrar, cola, letra) la atrapa: se queda donde está mientras
                        // mantengas el dedo, y al soltar termina hacia el lado más cercano
                        val caughtSheet = sheetState.progress.isRunning && !sheetState.dragging
                        val caughtQueue = queueJob?.isActive == true
                        val caughtLyrics = lyricsAnim.isRunning
                        if (caughtSheet) scope.launch { sheetState.progress.stop() }
                        if (caughtQueue) queueJob?.cancel()
                        if (caughtLyrics) scope.launch { lyricsAnim.stop() }
                        fun release(sheetHandled: Boolean, queueHandled: Boolean) {
                            if (caughtLyrics) {
                                showLyrics = lyricsAnim.value > 0.5f
                                lyricsTick++
                            }
                            if (caughtQueue && !queueHandled) animateQueue(if (queueP > 0.5f) 1f else 0f, 0f)
                            if (caughtSheet && !sheetHandled) onSettle(sheetState.progress.value > 0.5f)
                        }
                        // El reproductor solo se cierra arrastrando la parte superior (cabecera y borde alto de la zona central)
                        val topZone = refs[0]?.let { root ->
                            refs[4]?.takeIf { it.isAttached }?.let { root.localBoundingBoxOf(it, false).top + 96.dp.toPx() }
                        } ?: (size.height * 0.25f)
                        val fromTop = down.position.y <= topZone
                        var inList = false
                        // Con la letra abierta, el gesto vertical sobre la letra es su scroll; en el resto (cabecera,
                        // título, barra y controles) sí cierra el reproductor
                        if (showLyrics) {
                            val root = refs[0]
                            val zone = refs[4]
                            if (root != null && zone != null && zone.isAttached) {
                                val box = root.localBoundingBoxOf(zone, false)
                                if (box.contains(down.position) && down.position.y > box.top + 82.dp.toPx()) {
                                    inList = true
                                }
                            }
                        }
                        // Con la cola abierta, la lista (debajo de la portada de la esquina) hace su propio scroll
                        if (queueP > 0.5f) {
                            val root = refs[0]
                            val zone = refs[4]
                            if (root != null && zone != null && zone.isAttached) {
                                val box = root.localBoundingBoxOf(zone, false)
                                if (box.contains(down.position) && down.position.y > box.top + 82.dp.toPx()) {
                                    inList = true
                                }
                            }
                        }
                        val tracker = VelocityTracker()
                        tracker.addPointerInputChange(down)
                        var pastThreshold = false
                        // 1 = arrastra la cola (arriba la abre, abajo la cierra), 2 = arrastra el cierre del reproductor
                        var mode = 0
                        fun applyClose(dy: Float) {
                            // Con la hoja atrapada a medias también se puede arrastrar hacia arriba (hasta dejarla abierta del todo)
                            val minOffset = if (caughtSheet) ((sheetState.progress.value - 1f) * sheetState.dragSpan).coerceAtMost(0f) else 0f
                            sheetState.dragOffset = (sheetState.dragOffset + dy).coerceAtLeast(minOffset)
                            val over = sheetState.dragOffset > dismissThreshold
                            if (over != pastThreshold) {
                                pastThreshold = over
                                haptics.tick()
                            }
                        }
                        fun applyQueue(dy: Float) {
                            queueP = (queueP - dy / queueSpan).coerceIn(0f, 1f)
                        }
                        var lyricsValue = lyricsAnim.value
                        fun applyLyrics(dx: Float) {
                            // La letra está a la derecha: el dedo hacia la izquierda la trae, hacia la derecha la devuelve
                            lyricsValue = (lyricsValue - dx / size.width).coerceIn(0f, 1f)
                            val value = lyricsValue
                            scope.launch { lyricsAnim.snapTo(value) }
                        }
                        val first = awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                            val horizontal = abs(overSlop.x) > abs(overSlop.y)
                            val dy = overSlop.y
                            mode = when {
                                caughtSheet -> 2
                                horizontal && queueP < 0.05f -> 3
                                horizontal || inList -> 0
                                dy < 0f && queueP < 1f -> 1
                                dy > 0f && queueP > 0.001f -> 1
                                dy > 0f && fromTop -> 2
                                else -> 0
                            }
                            if (mode != 0) {
                                change.consume()
                                tracker.addPointerInputChange(change)
                                queueJob?.cancel()
                                when (mode) {
                                    2 -> {
                                        sheetState.dragging = true
                                        applyClose(dy)
                                    }
                                    3 -> applyLyrics(overSlop.x)
                                    else -> applyQueue(dy)
                                }
                            }
                        }
                        if (first == null) {
                            // Solo un toque (o gesto cancelado): lo atrapado sigue su camino
                            release(false, false)
                        } else {
                            drag(first.id) { change ->
                                val delta = change.positionChange()
                                change.consume()
                                tracker.addPointerInputChange(change)
                                when (mode) {
                                    2 -> applyClose(delta.y)
                                    3 -> applyLyrics(delta.x)
                                    else -> applyQueue(delta.y)
                                }
                            }
                            val velocity = tracker.calculateVelocity().y
                            if (mode == 3) {
                                val vx = tracker.calculateVelocity().x
                                val open = when {
                                    vx < -700f -> true
                                    vx > 700f -> false
                                    else -> lyricsValue > 0.5f
                                }
                                lyricsFling[0] = -vx / size.width
                                showLyrics = open
                                lyricsTick++
                                haptics.soft()
                                if (caughtSheet) onSettle(sheetState.progress.value > 0.5f)
                            } else if (mode == 2 && caughtSheet) {
                                // La hoja estaba a medias: se queda donde la soltaste y termina hacia el lado más cercano
                                // (o según el empujón del dedo)
                                val here = sheetState.open
                                val expand = when {
                                    velocity > FlickCloseVelocity -> false
                                    velocity < -FlickCloseVelocity -> true
                                    else -> here > 0.5f
                                }
                                scope.launch {
                                    sheetState.progress.snapTo(here)
                                    sheetState.dragOffset = 0f
                                    sheetState.dragging = false
                                    onSettle(expand)
                                }
                                release(true, false)
                            } else if (mode == 2) {
                                // Cierra si pasó del umbral o si fue un "flick" rápido hacia abajo; si no, vuelve con un
                                // resorte que conserva la velocidad del dedo
                                val flick = velocity > FlickCloseVelocity && sheetState.dragOffset > 0f
                                if (sheetState.dragOffset > dismissThreshold || flick) {
                                    currentCollapse()
                                } else {
                                    scope.launch { settleSheet(sheetState, velocity) }
                                }
                                release(false, false)
                            } else {
                                // La cola se queda abierta o cerrada según hasta dónde llegó y con qué velocidad
                                val target = when {
                                    velocity < -700f -> 1f
                                    velocity > 700f -> 0f
                                    queueP > 0.5f -> 1f
                                    else -> 0f
                                }
                                haptics.soft()
                                animateQueue(target, -velocity / queueSpan)
                                release(false, true)
                            }
                        }
                    }
                },
        ) {
            // Fondo aurora: es lo que el cristal de los controles refracta. Está desde el primer fotograma (sin fundidos).
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .backdropHost(backdrop),
            ) {
                // El color de la portada entra despacio al abrir (y se drena al cerrar): debajo está la burbuja de cristal
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer { alpha = auroraProgress(sheetState.open) },
                ) {
                    AuroraBackdrop(colors = palette, fallback = c.accent)
                }
            }

            // 3) Contenido
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                // Asa + cabecera
                Column(
                    modifier = Modifier.fillMaxWidth().sheetChromeFade(sheetState),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(8.dp))
                    Box(
                        modifier = Modifier
                            .width(38.dp)
                            .height(5.dp)
                            .background(Color.White.copy(alpha = 0.35f), CircleShape),
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GlassIconButton(
                            icon = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "Cerrar reproductor",
                            // La flecha siempre cierra el reproductor (y recuerda la sección: letra o cola)
                            onClick = {
                                haptics.soft()
                                onCollapse()
                            },
                        )
                        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                            Crossfade(targetState = isMixing, animationSpec = tween(300), label = "mixLabel") { mixing ->
                                Text(
                                    text = when {
                                        !mixing -> "Reproduciendo"
                                        mixLabel != null -> mixLabel
                                        else -> "Mezclando…"
                                    },
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (mixing) halo else c.textSecondary,
                                )
                            }
                        }
                        // La letra se abre deslizando; este hueco mantiene centrado el texto
                        Spacer(modifier = Modifier.size(40.dp))
                    }
                }

                // Zona central: la portada; la letra entra desde la derecha y la empuja hacia la izquierda
                BoxWithConstraints(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { refs[4] = it },
                    contentAlignment = Alignment.Center,
                ) {
                    val artSize: Dp = min(min(maxWidth.value, maxHeight.value - 16f), 380f).coerceAtLeast(120f).dp
                    val zoneWidth = maxWidth
                    val zoneHeight = maxHeight
                    // La portada respira: grande al sonar, se recoge al pausar
                    val artScaleAnim = animateFloatAsState(
                        targetValue = if (isPlaying) 1f else 0.86f,
                        animationSpec = spring(dampingRatio = 0.8f, stiffness = 90f),
                        label = "artScale",
                    )
                    val artScale by artScaleAnim
                    SideEffect { sheetState.artScale = artScaleAnim }
                    val artShape = RoundedCornerShape(CoverCorners.Full)
                    // Marco sin transformar: de aquí sale el rectángulo al que aterriza la portada voladora
                    Box(
                        modifier = Modifier
                            .size(artSize)
                            .onGloballyPositioned { coords ->
                                refs[1] = coords
                                updateBounds()
                            }
                            // Con la cola abierta la portada sube a la esquina superior izquierda y se hace pequeña
                            .graphicsLayer {
                                val q = maxOf(queueP, lyricsProgress)
                                if (q > 0f) {
                                    val corner = CornerCover.toPx()
                                    val scale = lerp(1f, corner / size.width, q)
                                    transformOrigin = TransformOrigin(0f, 0f)
                                    scaleX = scale
                                    scaleY = scale
                                    translationX = -((zoneWidth - artSize).toPx() / 2f) * q
                                    translationY = -((zoneHeight - artSize).toPx() / 2f) * q
                                }
                            },
                    ) {
                        // Al cambiar de canción la portada se funde con la anterior (no cambia de golpe)
                        Crossfade(
                            targetState = song,
                            animationSpec = tween(520),
                            label = "artCrossfade",
                        ) { shownSong ->
                            ArtworkImage(
                                song = shownSong,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val s = lerp(artScale, 1f, maxOf(queueP, lyricsProgress))
                                        scaleX = s
                                        scaleY = s
                                        // Mientras la hoja sube o baja, la portada que se ve es la voladora
                                        val landed = sheetState.open >= PlayerSheetState.CoverLandedAt
                                        alpha = if (landed) 1f else 0f
                                    }
                                    .shadow(
                                        elevation = 30.dp,
                                        shape = artShape,
                                        clip = false,
                                        ambientColor = Color.Black,
                                        spotColor = Color.Black,
                                    ),
                                shape = artShape,
                                loadSize = artSize,
                            )
                        }
                    }

                    // La letra sale del borde derecho
                    if (lyricsProgress > 0.001f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    translationX = size.width * (1f - lyricsProgress)
                                    // Al abrir/cerrar la hoja la letra se enfoca y aparece (o se desenfoca y se apaga)
                                    val clear = sheetClarity(sheetState.open)
                                    alpha = (lyricsProgress * 1.6f).coerceIn(0f, 1f) * (1f - queueP) * clear
                                },
                        ) {
                            LyricsPanel(
                                song = song,
                                engine = engine,
                                folderUri = lyricsFolderUri,
                                immersive = immersive,
                                modifier = Modifier.padding(top = CornerCover + 18.dp),
                            )
                        }
                    }

                    // La cola: aparece debajo de la portada y el título que subieron a la esquina
                    if (queueVisible) {
                        QueuePanel(
                            queue = playerState.queue,
                            currentIndex = playerState.index,
                            shuffle = playerState.shuffle,
                            engine = engine,
                            modifier = Modifier
                                .padding(top = CornerCover + 18.dp)
                                .graphicsLayer {
                                    val q = ((queueP - 0.2f) / 0.8f).coerceIn(0f, 1f)
                                    alpha = q
                                    translationY = (1f - q) * 36.dp.toPx()
                                },
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // Título y artista
                // (mientras la hoja se mueve, los textos que se ven son los "voladores")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned {
                            refs[5] = it
                            updateBounds()
                        }
                        .graphicsLayer {
                            alpha = if (sheetState.open >= PlayerSheetState.CoverLandedAt) 1f else 0f
                            // Con la cola abierta el título sube junto a la portada de la esquina, más pequeño
                            val q = maxOf(queueP, lyricsProgress)
                            val z = rest.zone
                            val r = rest.block
                            if (q > 0f && z != null && r != null) {
                                val scale = lerp(1f, CornerTitleScale, q)
                                val cover = CornerCover.toPx()
                                transformOrigin = TransformOrigin(0f, 0f)
                                scaleX = scale
                                scaleY = scale
                                translationX = (z.left + cover + 14.dp.toPx() - r.left) * q
                                // Al plegarse los controles (modo inmersivo) la zona central crece y este bloque, que va
                                // debajo, bajaría con ella: se compensa para que el título se quede junto a la portada.
                                val shift = bottomFullPx[0] * immersiveP
                                translationY = (z.top + (cover - r.height * scale) / 2f - r.top - shift) * q
                            }
                        },
                ) {
                    // Título y artista: al cambiar de canción se funden (el nuevo entra con un pequeño retraso)
                    AnimatedContent(
                        targetState = song,
                        contentKey = { it.id },
                        transitionSpec = {
                            (fadeIn(tween(380, delayMillis = 90)) + slideInVertically(tween(380, delayMillis = 90)) { it / 8 }) togetherWith
                                fadeOut(tween(200))
                        },
                        label = "titles",
                    ) { shownSong ->
                        Column(modifier = Modifier.fillMaxWidth()) {
                        // Si el título no cabe, su borde derecho se difumina (no se corta en seco), igual que al volar
                        var titleOverflow by remember(shownSong.id) { mutableStateOf(false) }
                        Text(
                            text = shownSong.title,
                            style = MaterialTheme.typography.headlineMedium,
                            color = c.textPrimary,
                            maxLines = 1,
                            softWrap = false,
                            // En la esquina (letra/cola) no corre: se corta con puntos suspensivos
                            overflow = if (cornerFixed) TextOverflow.Ellipsis else TextOverflow.Clip,
                            onTextLayout = { titleOverflow = it.didOverflowWidth },
                            modifier = Modifier
                                .onGloballyPositioned { coords ->
                                    refs[2] = coords
                                    updateBounds()
                                }
                                .then(
                                    if (cornerFixed) Modifier else Modifier.overflowFade(titleOverflow).basicMarquee(iterations = Int.MAX_VALUE, initialDelayMillis = 1800),
                                ),
                        )
                        var artistOverflow by remember(shownSong.id) { mutableStateOf(false) }
                        Text(
                            text = shownSong.artist,
                            style = MaterialTheme.typography.titleMedium,
                            color = halo,
                            maxLines = 1,
                            softWrap = false,
                            // En la esquina (letra/cola) puntos suspensivos; en el resto se difumina como el título
                            overflow = if (cornerFixed) TextOverflow.Ellipsis else TextOverflow.Clip,
                            onTextLayout = { artistOverflow = it.didOverflowWidth },
                            modifier = Modifier
                                .then(if (cornerFixed) Modifier else Modifier.overflowFade(artistOverflow))
                                .onGloballyPositioned { coords ->
                                    refs[3] = coords
                                    updateBounds()
                                },
                        )
                        }
                    }
                }

                // Barra, controles y opciones: en el modo inmersivo se pliegan y la letra ocupa su sitio
                Column(
                    modifier = Modifier.fillMaxWidth().immersiveCollapse({ immersiveP }) { bottomFullPx[0] = it.toFloat() },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                Spacer(Modifier.height(14.dp))

                // Barra de progreso
                PlayerSeekBar(
                    engine = engine,
                    durationMs = song.durationMs,
                    color = halo,
                    modifier = Modifier.fillMaxWidth().sheetChromeFade(sheetState),
                )

                Spacer(Modifier.height(10.dp))

                // Controles: sin cápsula ni cristal, directamente sobre el fondo
                Row(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .height(84.dp)
                        .sheetChromeFade(sheetState),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    run {
                        TransportButton(
                            icon = Icons.Rounded.SkipPrevious,
                            description = "Anterior",
                            onClick = {
                                haptics.tap()
                                engine.previous()
                            },
                        )
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .elasticClickable(
                                    onClick = {
                                        haptics.confirm()
                                        engine.toggle()
                                    },
                                    pressedScale = 0.9f,
                                )
                                .background(halo, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            val onHalo = if (halo.luminanceIsHigh()) Color(0xFF121214) else Color.White
                            Crossfade(targetState = isPlaying, animationSpec = tween(180), label = "playPause") { playing ->
                                Icon(
                                    imageVector = if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playing) "Pausar" else "Reproducir",
                                    tint = onHalo,
                                    modifier = Modifier.size(38.dp),
                                )
                            }
                        }
                        TransportButton(
                            icon = Icons.Rounded.SkipNext,
                            description = "Siguiente",
                            onClick = {
                                haptics.tap()
                                engine.next()
                            },
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))

                // Opciones: favorita, playlist, metadatos y cola
                Row(
                    modifier = Modifier
                        .widthIn(max = 360.dp)
                        .fillMaxWidth()
                        .sheetChromeFade(sheetState),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceEvenly,
                ) {
                    val isFavorite = song.id in favorites
                    OptionButton(
                        icon = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        description = if (isFavorite) "Quitar de favoritas" else "Añadir a favoritas",
                        tint = if (isFavorite) halo else c.textSecondary,
                        onClick = {
                            haptics.confirm()
                            app.userLibrary.toggleFavorite(song.id)
                        },
                    )
                    OptionButton(
                        icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        description = "Añadir a una playlist",
                        tint = c.textSecondary,
                        onClick = {
                            haptics.tap()
                            overlays.playlistPicker = listOf(song)
                        },
                    )
                    OptionButton(
                        icon = Icons.Rounded.Equalizer,
                        description = "Ecualizador",
                        tint = if (eqEnabled) halo else c.textSecondary,
                        onClick = {
                            haptics.tap()
                            overlays.equalizerOpen = true
                        },
                    )
                    OptionButton(
                        icon = Icons.Rounded.Info,
                        description = "Ver metadatos del audio",
                        tint = c.textSecondary,
                        onClick = {
                            haptics.tap()
                            overlays.metadataSong = song
                        },
                    )
                    OptionButton(
                        icon = Icons.Rounded.Shuffle,
                        description = if (playerState.shuffle) "Desactivar modo aleatorio" else "Activar modo aleatorio",
                        tint = if (playerState.shuffle) halo else c.textSecondary,
                        onClick = {
                            haptics.confirm()
                            engine.toggleShuffle()
                        },
                    )
                    OptionButton(
                        icon = Icons.AutoMirrored.Rounded.QueueMusic,
                        description = "Ver la cola",
                        tint = if (queueP > 0.5f) halo else c.textSecondary,
                        onClick = {
                            haptics.soft()
                            // La letra se queda abierta debajo: la portada y el título no se mueven al abrir/cerrar la cola
                            animateQueue(if (queueP > 0.5f) 0f else 1f, 0f)
                        },
                    )
                }

                Spacer(Modifier.height(12.dp))
                }
            }
        }
    }
}

/** Velocidad (px/s) a partir de la cual un gesto hacia abajo cierra el reproductor aunque sea corto. */
private const val FlickCloseVelocity = 1400f
private val CornerCover = 64.dp
private const val CornerTitleScale = 0.62f

/** Rectángulos de reposo (sin transformar) de portada, títulos y zona central, medidos con todo en su sitio. */
private class RestRects {
    var art: Rect? = null
    var title: Rect? = null
    var artist: Rect? = null
    var zone: Rect? = null
    var block: Rect? = null
}

/**
 * Cabecera, barra de progreso y controles se desvanecen en cuanto la hoja empieza a encogerse hacia el mini (y
 * aparecen al final al abrir). La letra y la portada NO se desvanecen: se quedan hasta que el recorte las cubre.
 */
/** Pliega el bloque (alto -> 0) y lo desvanece según [progress] (0 = visible, 1 = plegado). */
private fun Modifier.immersiveCollapse(progress: () -> Float, onFullHeight: (Int) -> Unit = {}): Modifier = this
    .layout { measurable, constraints ->
        val placeable = measurable.measure(constraints)
        onFullHeight(placeable.height)
        val keep = 1f - progress().coerceIn(0f, 1f)
        layout(placeable.width, (placeable.height * keep).roundToInt()) { placeable.placeRelative(0, 0) }
    }
    .graphicsLayer {
        val p = progress().coerceIn(0f, 1f)
        alpha = 1f - p * p * (3f - 2f * p)
    }

/** Desenfoque máximo de la letra cuando la hoja casi no está abierta (medido en la referencia: ~12 dp). */
/** Opacidad de la letra según la apertura: tramo largo (15 % a 90 %) para que al cerrar no se corte de golpe. */
private fun sheetClarity(open: Float): Float {
    val x = ((open - 0.15f) / 0.75f).coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun Modifier.sheetChromeFade(state: PlayerSheetState): Modifier = graphicsLayer {
    // Medido en la referencia: los controles aparecen entre ~75 % y ~92 % de la apertura
    val x = ((state.open - 0.74f) / 0.2f).coerceIn(0f, 1f)
    alpha = x * x * (3f - 2f * x)
}

private fun Modifier.lowResolution(factor: Int): Modifier = this.layout { measurable, constraints ->
    val w = constraints.maxWidth
    val h = constraints.maxHeight
    // Se redondea hacia arriba y se escala por la proporción exacta: así cubre todo el ancho y alto (sin hueco en los bordes)
    val lw = max(1, (w + factor - 1) / factor)
    val lh = max(1, (h + factor - 1) / factor)
    val placeable = measurable.measure(Constraints.fixed(lw, lh))
    layout(w, h) {
        placeable.placeWithLayer(0, 0) {
            scaleX = w.toFloat() / lw
            scaleY = h.toFloat() / lh
            transformOrigin = TransformOrigin(0f, 0f)
            compositingStrategy = CompositingStrategy.Offscreen
        }
    }
}

private fun Color.luminanceIsHigh(): Boolean {
    val l = 0.2126f * red + 0.7152f * green + 0.0722f * blue
    return l > 0.55f
}

@Composable
private fun OptionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .elasticClickable(onClick = onClick, pressedScale = 0.84f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(imageVector = icon, contentDescription = description, tint = tint, modifier = Modifier.size(26.dp))
    }
}

@Composable
private fun TransportButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(60.dp)
            .elasticClickable(onClick = onClick, pressedScale = 0.86f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = Deathwish.colors.textPrimary,
            modifier = Modifier.size(36.dp),
        )
    }
}

/** Radio y opacidad de cada mancha según su protagonismo (la 0 es el color dominante de la portada). */
private val BlobRadius = floatArrayOf(0.95f, 0.80f, 0.68f, 0.60f)
private val BlobAlpha = floatArrayOf(0.82f, 0.72f, 0.62f, 0.54f)

/**
 * Fondo "aurora": manchas grandes y suaves con los colores de la portada que derivan despacio por la pantalla
 * (cada una con su propia velocidad, entre 26 y 57 s por vuelta) y se funden al cambiar de canción.
 * [colors] viene ordenada de más a menos protagonista: la primera mancha (el color que domina la portada) es la más
 * grande y la más intensa, y las demás van cediendo terreno.
 * Un velo oscuro por debajo mantiene el texto legible. Las posiciones se leen al dibujar: no recompone nada.
 */
@Composable
private fun AuroraBackdrop(colors: List<Color>, fallback: Color) {
    val c = Deathwish.colors
    val source = if (colors.isEmpty()) {
        listOf(fallback, Color(0xFF52525B), Color(0xFF3F3F46), Color(0xFF71717A))
    } else {
        colors
    }
    val blobs = List(4) { index ->
        animateColorAsState(
            targetValue = source[index % source.size],
            animationSpec = tween(durationMillis = 1600),
            label = "aurora$index",
        )
    }
    val transition = rememberInfiniteTransition(label = "aurora")
    val phases = listOf(26_000, 34_000, 43_000, 57_000).mapIndexed { index, millis ->
        transition.animateFloat(
            initialValue = 0f,
            targetValue = (2.0 * PI).toFloat(),
            animationSpec = infiniteRepeatable(tween(millis, easing = LinearEasing)),
            label = "phase$index",
        )
    }

    // Las manchas son muy difusas: se pintan a 1/4 de resolución y se escalan (16 veces menos píxeles por fotograma)
    Canvas(modifier = Modifier.fillMaxSize().lowResolution(4)) {
        drawRect(c.background)
        val w = size.width
        val h = size.height
        val big = max(w, h)
        // De la más pequeña a la más grande: el color principal queda por encima y es el que más se ve
        for (i in 3 downTo 0) {
            val a = phases[i].value
            val center = Offset(
                x = w * (0.5f + 0.42f * cos(a + i * 1.9f)),
                y = h * (0.5f + 0.36f * sin(a * 0.83f + i * 2.4f)),
            )
            val radius = big * (BlobRadius[i] + 0.12f * sin(a * 1.3f + i))
            drawCircle(
                brush = Brush.radialGradient(
                    // Caída suave (más gradual que lineal) para que el borde de cada mancha no se marque
                    colors = blobs[i].value.let { col ->
                        listOf(
                            col.copy(alpha = BlobAlpha[i]),
                            col.copy(alpha = BlobAlpha[i] * 0.82f),
                            col.copy(alpha = BlobAlpha[i] * 0.52f),
                            col.copy(alpha = BlobAlpha[i] * 0.2f),
                            Color.Transparent,
                        )
                    },
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
        // Velo para que título, letra y controles siempre se lean
        drawRect(
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.Black.copy(alpha = 0.12f),
                    c.background.copy(alpha = 0.28f),
                    c.background.copy(alpha = 0.58f),
                ),
            ),
        )
    }
}

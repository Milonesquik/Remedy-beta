package com.projectdeathwish.remedy.ui

import com.projectdeathwish.remedy.ui.glass.UseSaltGlass
import com.projectdeathwish.remedy.ui.glass.LocalSaltGlassSource
import com.moriafly.salt.ui.material.rememberGlassSource
import com.moriafly.salt.ui.material.glassSource
import com.projectdeathwish.remedy.ui.theme.Deathwish
import com.moriafly.salt.ui.UnstableSaltUiApi
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.togetherWith
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.LocalNavAnimatedContentScope
import androidx.navigation3.ui.NavDisplay
import androidx.savedstate.serialization.SavedStateConfiguration
import com.moriafly.salt.ui.navigation.rememberSaltNavigator
import com.projectdeathwish.remedy.ui.navigation.ExploreKey
import com.projectdeathwish.remedy.ui.navigation.LibraryKey
import com.projectdeathwish.remedy.ui.navigation.SearchKey
import com.projectdeathwish.remedy.ui.navigation.SettingsKey
import kotlinx.serialization.modules.SerializersModule
import kotlinx.serialization.modules.polymorphic
import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Density
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.projectdeathwish.remedy.RemedyApp
import com.projectdeathwish.remedy.data.repository.MusicRepository
import com.projectdeathwish.remedy.domain.model.LibraryState
import com.projectdeathwish.remedy.ui.components.AmbientBackground
import com.projectdeathwish.remedy.ui.components.GlassBottomBar
import com.projectdeathwish.remedy.ui.components.BarSideMargin
import com.projectdeathwish.remedy.ui.components.MiniBubbleCorner
import com.projectdeathwish.remedy.ui.motion.withCappedFrames
import com.projectdeathwish.remedy.ui.components.MiniPlayer
import com.projectdeathwish.remedy.ui.glass.LocalBackdrop
import com.projectdeathwish.remedy.ui.glass.backdropHost
import com.projectdeathwish.remedy.ui.glass.rememberBackdropState
import com.projectdeathwish.remedy.ui.player.FlyingCover
import com.projectdeathwish.remedy.ui.player.FlyingTitles
import com.projectdeathwish.remedy.ui.player.FullPlayer
import com.projectdeathwish.remedy.ui.overlay.LocalOverlays
import com.projectdeathwish.remedy.ui.overlay.OverlayController
import com.projectdeathwish.remedy.ui.overlay.OverlayHost
import com.projectdeathwish.remedy.ui.player.PlayerSheetState
import com.projectdeathwish.remedy.ui.player.GlassOffAt
import com.projectdeathwish.remedy.ui.player.SheetGlassBubble
import com.projectdeathwish.remedy.ui.player.bottomBarAlpha
import com.projectdeathwish.remedy.ui.player.fallbackMiniFrame
import com.projectdeathwish.remedy.ui.player.miniControlsAlpha
import com.projectdeathwish.remedy.ui.player.miniCoverFadeAlpha
import com.projectdeathwish.remedy.ui.player.miniFrameAlpha
import com.projectdeathwish.remedy.ui.player.settleSheet
import com.projectdeathwish.remedy.ui.player.sheetCorner
import com.projectdeathwish.remedy.ui.player.sheetFrameOf
import com.projectdeathwish.remedy.ui.motion.Motion
import com.projectdeathwish.remedy.ui.navigation.TopTab
import com.projectdeathwish.remedy.ui.screens.explore.ExploreScreen
import com.projectdeathwish.remedy.ui.screens.library.LibraryScreen
import com.projectdeathwish.remedy.ui.screens.search.SearchScreen
import com.projectdeathwish.remedy.ui.screens.settings.SettingsScreen
import com.projectdeathwish.remedy.ui.screens.settings.SettingsViewModel
import kotlin.math.roundToInt

/** Esquinas de las pantallas hundidas cuando el reproductor está abierto del todo. */
private val RecedeCorner = 28.dp

private fun <T> pageTween() = tween<T>(durationMillis = Motion.PageMs, easing = Motion.Emphasized)

private fun <T> fadeTween(delay: Int = 0) =
    tween<T>(durationMillis = Motion.FadeMs, delayMillis = delay, easing = Motion.Emphasized)

/** Un solo resorte sin rebote para las dos pantallas: rápido, continuo e interrumpible. */
private fun pageSpring() = spring<IntOffset>(
    dampingRatio = 1f,
    stiffness = 380f,
    visibilityThreshold = IntOffset.VisibilityThreshold,
)

/** Ajustes entra deslizando desde la derecha; la pantalla de abajo se retira un cuarto (paralaje). */
private fun openPage(): ContentTransform =
    slideInHorizontally(pageSpring()) { it } togetherWith slideOutHorizontally(pageSpring()) { -it / 4 }

private fun closePage(): ContentTransform =
    slideInHorizontally(pageSpring()) { -it / 4 } togetherWith slideOutHorizontally(pageSpring()) { it }

private val navigatorConfig = SavedStateConfiguration {
    serializersModule = SerializersModule {
        polymorphic(NavKey::class) {
            subclass(ExploreKey::class, ExploreKey.serializer())
            subclass(LibraryKey::class, LibraryKey.serializer())
            subclass(SearchKey::class, SearchKey.serializer())
            subclass(SettingsKey::class, SettingsKey.serializer())
        }
    }
}

@Composable
private fun ProvideAnimatedScope(content: @Composable () -> Unit) {
    CompositionLocalProvider(
        LocalAnimatedVisibilityScope provides LocalNavAnimatedContentScope.current,
        content = content,
    )
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalSharedTransitionApi::class, UnstableSaltUiApi::class)
@Composable
fun RemedyRoot(settingsViewModel: SettingsViewModel) {
    val app = LocalContext.current.applicationContext as RemedyApp
    val engine = app.engine

    val settings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val playerState by engine.state.collectAsStateWithLifecycle()
    val libraryState by app.musicRepository.state.collectAsStateWithLifecycle()

    // ---- Permisos: música (obligatorio) y notificaciones (para los controles de reproducción)
    val permissions = remember {
        buildList {
            add(MusicRepository.audioPermission())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
        }.toTypedArray()
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { app.musicRepository.refresh() }
    val permissionActions = remember(permissionLauncher) {
        PermissionActions(request = { permissionLauncher.launch(permissions) })
    }

    // La biblioteca se relee al abrir y al volver a la app (por si se añadió música)
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { app.musicRepository.refresh() }

    // La primera vez que falta el permiso se pide solo; después queda el botón de la tarjeta
    var askedOnce by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(libraryState) {
        if (libraryState is LibraryState.NeedsPermission && !askedOnce) {
            askedOnce = true
            permissionActions.request()
        }
    }

    // Carpeta de música elegida: limita la biblioteca (null = todo el dispositivo)
    LaunchedEffect(settings.loaded, settings.musicFolderUri) {
        if (settings.loaded) app.musicRepository.setFolder(settings.musicFolderUri)
    }

    // El motor de audio observa los mismos ajustes (EQ, modo de mezcla)
    LaunchedEffect(settings) {
        if (settings.loaded) engine.updateSettings(settings)
    }

    val navigator = rememberSaltNavigator(
        configuration = navigatorConfig,
        initRoute = ExploreKey,
        topLevelRoutes = setOf(ExploreKey),
    )
    val currentKey = navigator.navBackStack.lastOrNull()
    // Las tres pestañas viven en un pager (se deslizan con el dedo); Navigation 3 solo apila Ajustes encima
    val pagerState = rememberPagerState { TopTab.entries.size }
    val pagerScope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val currentTab = if (currentKey == ExploreKey) TopTab.entries[pagerState.targetPage] else null
    LaunchedEffect(pagerState.targetPage) { focusManager.clearFocus() }
    // true mientras una pestaña se alcanza por la barra (ahí la burbuja salta con su propio resorte)
    var tabAnimating by remember { mutableStateOf(false) }
    val pageSwiping = pagerState.isScrollInProgress && !tabAnimating
    val selectTab: (TopTab) -> Unit = { tab ->
        pagerScope.launch {
            tabAnimating = true
            try {
                pagerState.animateScrollToPage(tab.ordinal, animationSpec = spring(dampingRatio = 1f, stiffness = 300f))
            } finally {
                tabAnimating = false
            }
        }
    }
    val imeVisible = WindowInsets.isImeVisible

    val openSettings: () -> Unit = {
        if (navigator.navBackStack.lastOrNull() != SettingsKey) navigator.navigate(SettingsKey)
    }

    val overlays = remember { OverlayController() }
    val currentSong = playerState.current
    val bottomContentPadding = if (currentSong != null) 212.dp else 136.dp

    // ---- Reproductor completo: una "hoja" con las esquinas redondeadas que sube desde abajo y baja igual.
    // No usa elementos compartidos ni fundidos: el contenido (con su fondo) está pintado completo desde el primer fotograma.
    var playerExpanded by rememberSaveable { mutableStateOf(false) }
    val sheetState = remember { PlayerSheetState(initiallyOpen = playerExpanded) }
    val sheetProgress = sheetState.progress
    val gestureScope = rememberCoroutineScope()
    val setPlayerExpanded: (Boolean) -> Unit = { target -> playerExpanded = target }
    // Al soltar una hoja atrapada a medias se vuelve a lanzar la animación hacia el destino (settleTick)
    LaunchedEffect(playerExpanded, sheetState.settleTick) {
        if (playerExpanded) {
            // Si se abrió arrastrando el mini, se parte de donde quedó el dedo (sin saltos)
            if (sheetState.dragOffset < 0f) {
                val current = sheetState.open
                sheetState.dragOffset = 0f
                sheetProgress.snapTo(current)
            }
            sheetState.dragging = false
            // Desde el mini: arranca con el empujón medido en la referencia; a mitad de camino sigue con la velocidad que lleve
            val kick = if (sheetProgress.value < 0.02f) Motion.SheetOpenKick else sheetProgress.velocity.coerceIn(-Motion.SheetMaxHandoffVelocity, Motion.SheetMaxHandoffVelocity)
            withCappedFrames { sheetProgress.animateTo(1f, Motion.sheetOpenSpring(), initialVelocity = kick) }
        } else {
            // Si se cerró arrastrando, se parte de donde quedó el dedo (sin saltos)
            val dragged = sheetState.dragOffset
            sheetState.dragOffset = 0f
            sheetState.dragging = false
            if (dragged > 0f && sheetState.heightPx > 0f) {
                sheetProgress.snapTo((1f - dragged / sheetState.dragSpan).coerceIn(0f, 1f))
            }
            val kick = if (sheetProgress.value > 0.98f) -Motion.SheetCloseKick else sheetProgress.velocity.coerceIn(-Motion.SheetMaxHandoffVelocity, Motion.SheetMaxHandoffVelocity)
            withCappedFrames { sheetProgress.animateTo(0f, Motion.sheetCloseSpring(), initialVelocity = kick) }
        }
    }
    val sheetFullyOpen by remember { derivedStateOf { sheetProgress.value >= 0.98f } }
    // La burbuja de cristal solo se dibuja mientras el fondo aurora no la tapa por completo
    val glassVisible by remember { derivedStateOf { sheetState.open < GlassOffAt } }
    // Con el reproductor abierto del todo las pantallas de atrás no se ven: no se dibujan (siguen compuestas, sin perder su estado)
    val backHidden by remember { derivedStateOf { sheetState.open >= 0.995f } }
    // true mientras la hoja está abierta o en movimiento (derivado: no recompone la raíz en cada fotograma)
    val sheetActive by remember { derivedStateOf { playerExpanded || sheetProgress.value > 0f || sheetState.open > 0f } }
    // La portada "vuela" entre el mini y el completo mientras la hoja no está del todo arriba
    val sheetMoving by remember { derivedStateOf { sheetActive && sheetState.open < PlayerSheetState.CoverLandedAt } }
    // La portada solo viaja si se está viendo la portada (con la letra abierta, la hoja solo se encierra en el mini)
    val coverFlying by remember {
        derivedStateOf { sheetMoving && sheetState.coverMode && sheetState.miniArt != null && sheetState.fullArt != null }
    }
    val titlesFlying by remember {
        derivedStateOf {
            sheetMoving && sheetState.miniTitle != null && sheetState.miniArtist != null &&
                sheetState.fullTitle != null && sheetState.fullArtist != null
        }
    }
    LaunchedEffect(currentSong == null) {
        if (currentSong == null) playerExpanded = false
    }
    // Precarga la letra de la canción que suena: al abrir "Letra" ya está lista y aparece al instante
    LaunchedEffect(currentSong?.id, settings.lyricsFolderUri) {
        currentSong?.let { app.lyricsRepository.load(it, settings.lyricsFolderUri) }
    }

    val backdrop = rememberBackdropState()
    val glassSource = rememberGlassSource()

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        SharedTransitionLayout {
            val sharedScope = this
            CompositionLocalProvider(
                LocalRemedyApp provides app,
                LocalPermissionActions provides permissionActions,
                LocalBottomContentPadding provides bottomContentPadding,
                LocalSharedTransitionScope provides sharedScope,
                LocalBackdrop provides backdrop,
                LocalSaltGlassSource provides if (UseSaltGlass) glassSource else null,
                LocalOverlays provides overlays,
            ) {
                Box(modifier = Modifier.fillMaxSize().onSizeChanged { sheetState.heightPx = it.height.toFloat() }) {
                    // Lo que hay detrás del cristal (fondo + pantallas) se graba aquí para que el shader lo refracte
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer {
                                // Al abrir el reproductor las pantallas se hunden: se encogen, se redondean y (abajo) se oscurecen
                                val open = sheetState.open
                                val scale = 1f - (1f - Motion.RecedeScale) * open
                                scaleX = scale
                                scaleY = scale
                                clip = open > 0.001f
                                shape = RoundedCornerShape(RecedeCorner.toPx() * open)
                                alpha = if (backHidden) 0f else 1f
                            }
                            .backdropHost(backdrop)
                            // Lo que muestra el vidrio de Salt (barra inferior y mini): fondo + pantallas
                            .glassSource(glassSource),
                    ) {
                        AmbientBackground()

                        // "Atrás" en Biblioteca o Buscar vuelve a Explorar (va antes para que las pantallas tengan prioridad)
                        BackHandler(enabled = currentTab != null && currentTab != TopTab.Explore) {
                            selectTab(TopTab.Explore)
                        }
                        NavDisplay(
                            backStack = navigator.navBackStack,
                            modifier = Modifier.fillMaxSize(),
                            onBack = { navigator.back() },
                            transitionSpec = { openPage() },
                            popTransitionSpec = { closePage() },
                            predictivePopTransitionSpec = { _ -> closePage() },
                            entryProvider = entryProvider {
                                entry<ExploreKey> {
                                    ProvideAnimatedScope {
                                        val animatedScope = LocalAnimatedVisibilityScope.current
                                        HorizontalPager(
                                            state = pagerState,
                                            modifier = Modifier.fillMaxSize(),
                                            key = { TopTab.entries[it].name },
                                        ) { page ->
                                            // Solo la página quieta participa en la foto de perfil compartida
                                            CompositionLocalProvider(
                                                LocalAnimatedVisibilityScope provides
                                                    animatedScope.takeIf { page == pagerState.settledPage },
                                            ) {
                                                when (TopTab.entries[page]) {
                                                    TopTab.Explore -> ExploreScreen(avatarPath = settings.avatarPath, onProfileClick = openSettings)
                                                    TopTab.Library -> LibraryScreen(avatarPath = settings.avatarPath, onProfileClick = openSettings)
                                                    TopTab.Search -> SearchScreen(avatarPath = settings.avatarPath, onProfileClick = openSettings)
                                                }
                                            }
                                        }
                                    }
                                }
                                entry<SettingsKey> {
                                    ProvideAnimatedScope {
                                        // Fondo opaco propio: tapa la pantalla de abajo sin necesidad de fundidos
                                        Box(modifier = Modifier.fillMaxSize().background(Deathwish.colors.background)) {
                                            AmbientBackground()
                                            SettingsScreen(
                                                settings = settings,
                                                viewModel = settingsViewModel,
                                                onBack = { navigator.back() },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                        // Oscurece las pantallas hundidas (solo mientras el reproductor se mueve o está abierto)
                        if (sheetActive) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { alpha = Motion.RecedeDim * sheetState.open }
                                    .background(Color.Black),
                            )
                        }
                    }

                    // La burbuja de cristal del mini que se extiende (refracta lo que hay detrás). Va POR DEBAJO del mini
                    // y de la barra: así los controles del mini se apagan encima de ella y al cerrar vuelven sin que
                    // nada se superponga. En cuanto la aurora la tapa por completo (GlassOffAt) deja de dibujarse.
                    if (currentSong != null && sheetActive && glassVisible) {
                        // Los primeros instantes del cierre/apertura solo se ve la burbuja del propio mini (sin dobles bordes)
                        SheetGlassBubble(
                            state = sheetState,
                            modifier = Modifier.graphicsLayer { alpha = 1f - miniFrameAlpha(sheetState.open) },
                        )
                    }

                    val showBottomUi = currentTab != null && !imeVisible && !sheetFullyOpen
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .navigationBarsPadding()
                            .padding(start = BarSideMargin, end = BarSideMargin, bottom = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        AnimatedVisibility(
                            visible = showBottomUi && currentSong != null,
                            // Mientras la hoja del reproductor se mueve, el mini no se desliza: ya está en su sitio debajo
                            enter = if (sheetActive) {
                                EnterTransition.None
                            } else {
                                slideInVertically(
                                    animationSpec = spring(
                                        dampingRatio = 0.9f,
                                        stiffness = 140f,
                                        visibilityThreshold = IntOffset.VisibilityThreshold,
                                    ),
                                    initialOffsetY = { it },
                                ) + fadeIn(fadeTween())
                            },
                            exit = if (sheetActive) ExitTransition.None else slideOutVertically(pageTween()) { it } + fadeOut(fadeTween()),
                        ) {
                            if (currentSong != null) {
                                MiniPlayer(
                                    artHidden = coverFlying,
                                    onArtBounds = { sheetState.miniArt = it },
                                    textHidden = titlesFlying,
                                    onTitleBounds = { sheetState.miniTitle = it },
                                    onArtistBounds = { sheetState.miniArtist = it },
                                    onFrameBounds = { sheetState.miniFrame = it },
                                    frameAlpha = { miniFrameAlpha(sheetState.open) },
                                    controlsAlpha = { miniControlsAlpha(sheetState.open) },
                                    artAlpha = {
                                        if (sheetState.coverMode) miniControlsAlpha(sheetState.open) else miniCoverFadeAlpha(sheetState.open)
                                    },
                                    onOpenDrag = { up ->
                                        sheetState.dragging = true
                                        sheetState.dragOffset = -up
                                    },
                                    onOpenDragEnd = { velocity ->
                                        if (sheetState.open > 0.3f || velocity < -900f) {
                                            setPlayerExpanded(true)
                                        } else {
                                            gestureScope.launch { settleSheet(sheetState, velocity) }
                                        }
                                    },
                                    song = currentSong,
                                    isPlaying = playerState.isPlaying,
                                    isMixing = playerState.isMixing,
                                    engine = engine,
                                    onOpen = { setPlayerExpanded(true) },
                                    modifier = Modifier.padding(bottom = 10.dp),
                                )
                            }
                        }

                        AnimatedVisibility(
                            visible = showBottomUi,
                            enter = if (sheetActive) {
                                EnterTransition.None
                            } else {
                                slideInVertically(
                                    animationSpec = spring(
                                        dampingRatio = 0.88f,
                                        stiffness = 140f,
                                        visibilityThreshold = IntOffset.VisibilityThreshold,
                                    ),
                                    initialOffsetY = { it },
                                ) + fadeIn(fadeTween())
                            },
                            exit = if (sheetActive) ExitTransition.None else slideOutVertically(pageTween()) { it } + fadeOut(fadeTween()),
                        ) {
                            GlassBottomBar(
                                modifier = Modifier.graphicsLayer { alpha = bottomBarAlpha(sheetState.open) },
                                selected = currentTab ?: TopTab.Explore,
                                onSelect = { tab ->
                                    selectTab(tab)
                                },
                                pagePosition = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                                pageSwiping = pageSwiping,
                            )
                        }
                    }

                    // Reproductor completo: encima de todo. La hoja no se desliza fuera de la pantalla: se ENCIERRA en la
                    // burbuja del mini (su recorte pasa del mini a pantalla completa y vuelve), con las esquinas
                    // redondeadas todo el camino; solo se aplanan al llegar arriba del todo.
                    if (currentSong != null && sheetActive) {
                        val density = LocalDensity.current
                        val miniCorner = with(density) { MiniBubbleCorner.toPx() }
                        val midCorner = with(density) { 44.dp.toPx() }
                        // El contenido, recortado por la misma forma que la burbuja de cristal (que va debajo del mini).
                        // Su fondo aurora entra con el color de la portada poco a poco: no hay fundido de pantalla
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val t = sheetState.open
                                    val frame = sheetFrameOf(
                                        sheetState,
                                        size.width,
                                        size.height,
                                        fallbackMiniFrame(size.width, size.height, this),
                                    )
                                    shape = SheetShape(
                                        frame.left,
                                        frame.top,
                                        frame.right,
                                        frame.bottom,
                                        sheetCorner(t, miniCorner, midCorner),
                                    )
                                    clip = true
                                    // Al llegar al mini la hoja se funde con él: no queda ningún borde suelto ("línea")
                                    alpha = 1f - miniFrameAlpha(t)
                                },
                        ) {
                            // El contenido va PEGADO a la tarjeta: baja y sube con su borde de arriba (el título, la letra y los
                            // controles viajan con ella) y la tarjeta lo recorta por abajo y por los lados al encogerse.
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        val frame = sheetFrameOf(
                                            sheetState,
                                            size.width,
                                            size.height,
                                            fallbackMiniFrame(size.width, size.height, this),
                                        )
                                        translationX = frame.left
                                        translationY = frame.top
                                    },
                            ) {
                                FullPlayer(
                                    song = currentSong,
                                    isPlaying = playerState.isPlaying,
                                    isMixing = playerState.isMixing,
                                    mixLabel = playerState.mixLabel,
                                    engine = engine,
                                    lyricsFolderUri = settings.lyricsFolderUri,
                                    eqEnabled = settings.eqEnabled,
                                    sheetState = sheetState,
                                    onCollapse = { setPlayerExpanded(false) },
                                    onSettle = { expand ->
                                        setPlayerExpanded(expand)
                                        sheetState.settleTick++
                                    },
                                )
                            }
                        }
                    }

                    // La portada que viaja entre el mini y el reproductor completo (encima de todo)
                    if (currentSong != null && coverFlying) {
                        FlyingCover(song = currentSong, state = sheetState)
                    }
                    if (currentSong != null && titlesFlying) {
                        FlyingTitles(song = currentSong, state = sheetState)
                    }

                    // Menús y detalles (canción, álbum, playlist, metadatos): encima de todo, también del reproductor
                    OverlayHost(controller = overlays, settingsViewModel = settingsViewModel)
                }
            }
        }
    }
}

/** Recorte de la hoja: un rectángulo redondeado que va de la burbuja del mini a la pantalla completa. */
private class SheetShape(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float,
    val corner: Float,
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(left, top, right, bottom, CornerRadius(corner, corner)))
}

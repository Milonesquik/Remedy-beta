package com.projectdeathwish.remedy.ui

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.RemedyApp

/** Contenedor de dependencias (repositorio de música, motor de audio...). */
val LocalRemedyApp = staticCompositionLocalOf<RemedyApp> { error("RemedyApp no está disponible") }

/** Espacio que las listas deben dejar abajo para no quedar tapadas por la barra flotante (y el mini reproductor). */
val LocalBottomContentPadding = compositionLocalOf<Dp> { 136.dp }

/** Alcance de transición compartida (foto de perfil: pestañas <-> Ajustes). */
@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/** Alcance de animación del destino de navegación actual. */
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

/** Acciones de permisos que lanza la raíz (la UI solo pide "solicitar"). */
class PermissionActions(val request: () -> Unit)

val LocalPermissionActions = staticCompositionLocalOf { PermissionActions {} }

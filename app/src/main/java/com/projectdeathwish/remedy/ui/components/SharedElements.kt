package com.projectdeathwish.remedy.ui.components

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import com.projectdeathwish.remedy.ui.LocalAnimatedVisibilityScope
import com.projectdeathwish.remedy.ui.LocalSharedTransitionScope

private const val AvatarKey = "profile-avatar"

/**
 * Marca la foto de perfil como elemento compartido: al abrir Ajustes "baja" a su sitio
 * y al volver regresa a la barra superior. Debe ir ANTES de size/clip en la cadena de modificadores.
 * Si no hay alcance de transición (p. ej. en una vista previa) no hace nada.
 */
@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
fun Modifier.sharedAvatar(): Modifier {
    val sharedScope = LocalSharedTransitionScope.current ?: return this
    val animatedScope = LocalAnimatedVisibilityScope.current ?: return this
    return with(sharedScope) {
        this@sharedAvatar.sharedElement(
            rememberSharedContentState(key = AvatarKey),
            animatedScope,
            boundsTransform = { _, _ ->
                spring(
                    dampingRatio = 0.9f,
                    stiffness = 110f,
                    visibilityThreshold = Rect.VisibilityThreshold,
                )
            },
        )
    }
}

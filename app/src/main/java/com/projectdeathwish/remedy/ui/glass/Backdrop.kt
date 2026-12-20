package com.projectdeathwish.remedy.ui.glass

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot

/**
 * Fondo compartido del cristal: el contenido de la app (fondo ambiental + pantallas) se graba en una
 * capa gráfica; las superficies de cristal la vuelven a dibujar desplazada y pasada por el shader AGSL
 * de refracción, así lo que hay DEBAJO se dobla en los bordes como en un vidrio real.
 */
@Stable
class BackdropState(val layer: GraphicsLayer) {
    /** Posición en pantalla del origen del anfitrión (para alinear lo que se refracta). */
    var origin: Offset by mutableStateOf(Offset.Zero)
}

val LocalBackdrop = compositionLocalOf<BackdropState?> { null }

@Composable
fun rememberBackdropState(): BackdropState {
    val layer = rememberGraphicsLayer()
    return remember(layer) { BackdropState(layer) }
}

/** Marca un contenedor como "lo que se ve detrás del cristal". Graba su contenido y lo dibuja normalmente. */
fun Modifier.backdropHost(state: BackdropState): Modifier = this
    .onGloballyPositioned { state.origin = it.positionInRoot() }
    .drawWithContent {
        state.layer.record { this@drawWithContent.drawContent() }
        drawLayer(state.layer)
    }

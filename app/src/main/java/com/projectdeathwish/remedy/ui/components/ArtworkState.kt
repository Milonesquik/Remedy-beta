package com.projectdeathwish.remedy.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import com.projectdeathwish.remedy.domain.model.Song
import com.projectdeathwish.remedy.ui.LocalRemedyApp

/** Carátula de una canción como estado de Compose (usa el caché: al volver a una lista no parpadea). */
@Composable
fun rememberArtwork(song: Song?, size: Dp): State<ImageBitmap?> {
    val loader = LocalRemedyApp.current.artworkLoader
    val sizePx = with(LocalDensity.current) { size.roundToPx() }
    return produceState<ImageBitmap?>(
        initialValue = song?.let { loader.peek(it, sizePx)?.asImageBitmap() },
        song?.id,
        sizePx,
    ) {
        value = if (song == null) null else loader.load(song, sizePx)?.asImageBitmap()
    }
}

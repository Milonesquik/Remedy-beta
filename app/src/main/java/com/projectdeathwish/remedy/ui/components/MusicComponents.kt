package com.projectdeathwish.remedy.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.Image
import com.projectdeathwish.remedy.domain.model.Album
import com.projectdeathwish.remedy.domain.model.Artist
import com.projectdeathwish.remedy.domain.model.Song
import com.projectdeathwish.remedy.ui.theme.Deathwish

/**
 * Carátula real (miniatura del sistema o imagen incrustada) sobre un degradado gris:
 * si el archivo no tiene carátula, o mientras carga, se ve el degradado.
 */
@Composable
fun ArtworkImage(
    song: Song?,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(16.dp),
    icon: ImageVector = Icons.Rounded.MusicNote,
    loadSize: Dp = 64.dp,
) {
    val seed = song?.albumId?.toInt() ?: 0
    val bitmap = rememberArtwork(song, loadSize)
    Box(modifier = modifier.clip(shape)) {
        CoverPlaceholder(seed = seed, modifier = Modifier.fillMaxSize(), shape = shape, icon = icon)
        val image = bitmap.value
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * Ecualizador animado de tres barras: marca la canción que suena. En pausa las barras se quedan quietas y bajas.
 */
@Composable
fun NowPlayingIndicator(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    val transition = rememberInfiniteTransition(label = "bars")
    val phases = listOf(
        transition.animateFloat(
            initialValue = 0.25f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "bar1",
        ),
        transition.animateFloat(
            initialValue = 1f, targetValue = 0.3f,
            animationSpec = infiniteRepeatable(tween(430, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "bar2",
        ),
        transition.animateFloat(
            initialValue = 0.4f, targetValue = 0.9f,
            animationSpec = infiniteRepeatable(tween(610, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "bar3",
        ),
    )
    // En pausa las barras bajan con un resorte hasta una altura baja fija
    val live by animateFloatAsState(
        targetValue = if (isPlaying) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "barsLive",
    )
    Canvas(modifier = modifier.size(width = 18.dp, height = 16.dp)) {
        val barWidth = size.width / 5f
        val gap = barWidth / 2f
        val rest = 0.22f
        phases.forEachIndexed { i, state ->
            val level = rest + (state.value - rest) * live
            val barHeight = size.height * level.coerceIn(0.1f, 1f)
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barWidth + gap), size.height - barHeight),
                size = Size(barWidth, barHeight),
                cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f),
            )
        }
    }
}

@Composable
fun SongRow(
    song: Song,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isCurrent: Boolean = false,
    isPlaying: Boolean = false,
    /** Si se da, aparece el botón «···» con las acciones de la canción (favorita, a continuación, playlist, metadatos). */
    onMore: (() -> Unit)? = null,
) {
    val c = Deathwish.colors
    // El título cambia de color con una transición suave al empezar/terminar de sonar
    val titleColor by animateColorAsState(
        targetValue = if (isCurrent) c.accent else c.textPrimary,
        animationSpec = tween(520),
        label = "titleColor",
    )
    val currentBackground by animateFloatAsState(
        targetValue = if (isCurrent) 1f else 0f,
        animationSpec = tween(560),
        label = "currentBg",
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .elasticClickable(onClick = onClick, pressedScale = 0.98f)
            .drawBehind {
                if (currentBackground > 0.01f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.06f * currentBackground),
                        topLeft = Offset(10.dp.toPx(), 2.dp.toPx()),
                        size = Size(size.width - 20.dp.toPx(), size.height - 4.dp.toPx()),
                        cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                    )
                }
            }
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(contentAlignment = Alignment.Center) {
            ArtworkImage(
                song = song,
                modifier = Modifier
                    .size(52.dp)
                    .graphicsLayer {
                        val s = 1f - 0.04f * currentBackground
                        scaleX = s
                        scaleY = s
                    },
                shape = MaterialTheme.shapes.small,
            )
            // Sobre la portada, un velo y las barras animadas
            if (currentBackground > 0.01f) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .graphicsLayer { alpha = currentBackground }
                        .background(Color.Black.copy(alpha = 0.45f), MaterialTheme.shapes.small),
                    contentAlignment = Alignment.Center,
                ) {
                    NowPlayingIndicator(isPlaying = isPlaying, color = Color.White)
                }
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                color = titleColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = song.artist,
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = formatDuration(song.durationMs),
            style = MaterialTheme.typography.labelMedium,
            color = c.textSecondary,
        )
        if (onMore != null) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .elasticClickable(onClick = onMore, pressedScale = 0.86f),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "Más acciones",
                    tint = c.textSecondary,
                    modifier = Modifier.size(22.dp),
                )
            }
        }
    }
}

@Composable
fun AlbumTile(
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 148.dp,
) {
    Column(
        modifier = modifier
            .width(size)
            .elasticClickable(onClick = onClick, pressedScale = 0.96f),
    ) {
        ArtworkImage(
            song = album.coverSong,
            modifier = Modifier.size(size),
            loadSize = size,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleSmall,
            color = Deathwish.colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = album.artist,
            style = MaterialTheme.typography.bodySmall,
            color = Deathwish.colors.textSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
fun ArtistBubble(
    artist: Artist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 96.dp,
) {
    Column(
        modifier = modifier
            .width(size)
            .elasticClickable(onClick = onClick, pressedScale = 0.95f),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ArtworkImage(
            song = artist.songs.first(),
            modifier = Modifier.size(size),
            shape = CircleShape,
            icon = Icons.Rounded.Person,
            loadSize = size,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.bodySmall,
            color = Deathwish.colors.textPrimary,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** Fila de artista para listas verticales (pestaña Biblioteca / Buscar). */
@Composable
fun ArtistRow(artist: Artist, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Deathwish.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .elasticClickable(onClick = onClick, pressedScale = 0.98f)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ArtworkImage(
            song = artist.songs.first(),
            modifier = Modifier.size(52.dp),
            shape = CircleShape,
            icon = Icons.Rounded.Person,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = artist.name,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${artist.songs.size} canciones · ${artist.albumCount} álbumes",
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Fila de álbum para listas verticales. */
@Composable
fun AlbumRow(album: Album, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val c = Deathwish.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .elasticClickable(onClick = onClick, pressedScale = 0.98f)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ArtworkImage(
            song = album.coverSong,
            modifier = Modifier.size(52.dp),
            shape = MaterialTheme.shapes.small,
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = album.title,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${album.artist} · ${album.songs.size} canciones",
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Tarjeta informativa de cristal para estados (permiso, cargando, vacío, error). */
@Composable
fun StatusCard(
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    GlassCard(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        contentPadding = PaddingValues(18.dp),
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = Deathwish.colors.textPrimary,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodySmall,
            color = Deathwish.colors.textSecondary,
        )
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(14.dp))
            GlassCapsuleButton(text = actionText, onClick = onAction, filled = true)
        }
    }
}

fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "$minutes:${seconds.toString().padStart(2, '0')}"
}

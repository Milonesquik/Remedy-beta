package com.projectdeathwish.remedy.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.audio.masterdj.MasterDjEngine
import com.projectdeathwish.remedy.domain.model.Song
import com.projectdeathwish.remedy.ui.components.ArtworkImage
import com.projectdeathwish.remedy.ui.components.elasticClickable
import com.projectdeathwish.remedy.ui.components.formatDuration
import com.projectdeathwish.remedy.ui.haptics.rememberHaptics
import com.projectdeathwish.remedy.ui.theme.Deathwish

/**
 * "A continuación": lo que sonará después de la canción actual. Tocar una fila salta a esa canción; la «−» la quita de
 * la cola. Aparece al subir la portada y el título a la esquina (gesto hacia arriba o botón de cola).
 */
@Composable
internal fun QueuePanel(
    queue: List<Song>,
    currentIndex: Int,
    shuffle: Boolean,
    engine: MasterDjEngine,
    modifier: Modifier = Modifier,
) {
    val c = Deathwish.colors
    val haptics = rememberHaptics()
    val firstUpNext = currentIndex + 1
    val upNext = if (firstUpNext in queue.indices) queue.subList(firstUpNext, queue.size) else emptyList()

    Column(modifier = modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "A continuación",
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
                modifier = Modifier.weight(1f),
            )
            if (upNext.isNotEmpty()) {
                Text(
                    text = "${upNext.size} canciones",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.textSecondary,
                    modifier = Modifier.padding(end = 10.dp),
                )
            }
            // Modo aleatorio: mezcla lo que falta por sonar; al apagarlo vuelve al orden original
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (shuffle) c.accent.copy(alpha = 0.26f) else Color.White.copy(alpha = 0.10f))
                    .elasticClickable(
                        onClick = {
                            haptics.confirm()
                            engine.toggleShuffle()
                        },
                        pressedScale = 0.92f,
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Rounded.Shuffle,
                    contentDescription = if (shuffle) "Desactivar modo aleatorio" else "Activar modo aleatorio",
                    tint = if (shuffle) c.accent else c.textSecondary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = "Aleatorio",
                    style = MaterialTheme.typography.labelMedium,
                    color = if (shuffle) c.textPrimary else c.textSecondary,
                )
            }
        }
        if (upNext.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "No hay más canciones en la cola.\nUsa «Reproducir a continuación» en cualquier canción.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = c.textSecondary,
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 12.dp),
            ) {
                itemsIndexed(upNext, key = { i, s -> "${firstUpNext + i}-${s.id}" }) { i, song ->
                    val position = firstUpNext + i
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .elasticClickable(
                                onClick = {
                                    haptics.confirm()
                                    engine.playQueueItem(position)
                                },
                                pressedScale = 0.98f,
                            )
                            .padding(vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ArtworkImage(
                            song = song,
                            modifier = Modifier.size(46.dp),
                            shape = MaterialTheme.shapes.small,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleSmall,
                                color = c.textPrimary,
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
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .elasticClickable(
                                    onClick = {
                                        haptics.tap()
                                        engine.removeFromQueue(position)
                                    },
                                    pressedScale = 0.84f,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RemoveCircleOutline,
                                contentDescription = "Quitar de la cola",
                                tint = c.textSecondary,
                                modifier = Modifier.size(22.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

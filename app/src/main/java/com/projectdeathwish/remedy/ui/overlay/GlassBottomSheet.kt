package com.projectdeathwish.remedy.ui.overlay

import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.sheet.Sheet
import kotlinx.coroutines.delay
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.domain.model.Song
import com.projectdeathwish.remedy.ui.components.ArtworkImage
import com.projectdeathwish.remedy.ui.components.elasticClickable
import com.projectdeathwish.remedy.ui.theme.Deathwish

/** Hojas abiertas, en orden de apertura. Salt UI solo permite una visible por ventana: la última. */
private val sheetStack = mutableStateListOf<Any>()

/** Tiempo para que termine la salida antes de sacar la hoja de la composición. */
private const val SheetExitMillis = 400L

/**
 * Hoja inferior para menús y detalles, con la transición de [Sheet] de Salt UI (resortes interrumpibles, arrastre,
 * "atrás" y toque fuera). Si se abre otra encima, esta se oculta y vuelve al cerrarse la de arriba.
 *
 * [content] recibe `dismiss`, que cierra con animación.
 */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun GlassBottomSheet(
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    maxHeightFraction: Float = 0.86f,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    val token = remember { Any() }
    var closing by remember { mutableStateOf(false) }
    val currentOnDismiss by rememberUpdatedState(onDismiss)

    DisposableEffect(token) {
        sheetStack.add(token)
        onDispose { sheetStack.remove(token) }
    }

    val dismiss: () -> Unit = {
        closing = true
        sheetStack.remove(token)
    }

    LaunchedEffect(closing) {
        if (closing) {
            delay(SheetExitMillis)
            currentOnDismiss()
        }
    }

    val maxSheetHeight = with(LocalDensity.current) {
        (LocalWindowInfo.current.containerSize.height * maxHeightFraction).toDp()
    }

    Sheet(
        visible = !closing && sheetStack.lastOrNull() === token,
        onDismissRequest = dismiss,
    ) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(max = maxSheetHeight),
        ) {
            content(dismiss)
        }
    }
}

/** Una acción de menú: icono, texto y (opcional) algo a la derecha. */
@Composable
fun SheetActionRow(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Deathwish.colors.textPrimary,
    trailing: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .elasticClickable(onClick = onClick, pressedScale = 0.98f)
            .padding(horizontal = 24.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Icon(imageVector = icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            color = tint,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (trailing != null) {
            Text(text = trailing, style = MaterialTheme.typography.labelMedium, color = Deathwish.colors.textSecondary)
        }
    }
}

/** Cabecera con la portada y los títulos de una canción. */
@Composable
fun SongSheetHeader(song: Song, modifier: Modifier = Modifier) {
    val c = Deathwish.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        ArtworkImage(song = song, modifier = Modifier.size(56.dp), shape = MaterialTheme.shapes.small)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium,
                color = c.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${song.artist} · ${song.album}",
                style = MaterialTheme.typography.bodySmall,
                color = c.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

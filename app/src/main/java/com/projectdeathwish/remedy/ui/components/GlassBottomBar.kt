package com.projectdeathwish.remedy.ui.components

import com.projectdeathwish.remedy.ui.glass.rememberSaltPress
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.ui.navigation.TopTab
import com.projectdeathwish.remedy.ui.theme.Deathwish
import com.projectdeathwish.remedy.ui.theme.RemedyTextStyles

/**
 * Barra inferior flotante en cápsula de cristal con 3 pestañas.
 * Al tocar, la burbuja de cristal SALTA a la pestaña (resorte crítico rápido) y se ensancha un poco mientras hay un
 * dedo puesto; también se puede arrastrar (ahí crece del todo) y al soltar elige la pestaña más cercana.
 */
@Composable
fun GlassBottomBar(
    selected: TopTab,
    onSelect: (TopTab) -> Unit,
    modifier: Modifier = Modifier,
    /** Posición continua de las páginas (0..2) y si el dedo las está deslizando: la burbuja las acompaña. */
    pagePosition: (() -> Float)? = null,
    pageSwiping: Boolean = false,
) {
    val c = Deathwish.colors
    val tabs = TopTab.entries
    val press = rememberSaltPress()

    SlidingSelector(
        count = tabs.size,
        selectedIndex = selected.ordinal,
        onSelect = { onSelect(tabs[it]) },
        pillColor = c.accent.copy(alpha = 0.18f),
        contentPadding = 5.dp,
        // La barra flota sobre el contenido: su lente refracta también la pantalla
        lensUseScreen = true,
        press = press,
        itemPressedScale = 1f,
        externalPosition = pagePosition,
        externalActive = pageSwiping,
        modifier = modifier
            .widthIn(max = BarMaxWidth)
            .fillMaxWidth()
            .height(68.dp),
        track = {
            GlassSurface(
                modifier = Modifier
                    .matchParentSize()
                    .shadow(
                        elevation = 24.dp,
                        shape = CircleShape,
                        clip = false,
                        ambientColor = Color.Black,
                        spotColor = Color.Black,
                    ),
                shape = CircleShape,
                strong = true,
                refract = true,
                press = press,
            ) {}
        },
    ) { index, highlighted ->
        val tab = tabs[index]
        val tint by animateColorAsState(
            targetValue = if (highlighted) c.textPrimary else c.textSecondary,
            animationSpec = tween(durationMillis = 200),
            label = "tabTint",
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = tab.icon,
                contentDescription = tab.label,
                tint = tint,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = tab.label,
                style = RemedyTextStyles.TabLabel,
                color = tint,
                maxLines = 1,
            )
        }
    }
}

package com.projectdeathwish.remedy.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Si el texto no cabe ([overflowing]), su borde derecho se DIFUMINA en vez de cortarse en seco. Es el mismo degradado que
 * usan los títulos que viajan entre el mini y el reproductor completo, así que al llegar a su sitio no hay salto ni corte.
 *
 * Va ANTES de `basicMarquee` en la cadena de modificadores: así el degradado enmascara también el texto que corre.
 */
fun Modifier.overflowFade(overflowing: Boolean, fadeWidth: Dp = 26.dp): Modifier =
    if (!overflowing) {
        this
    } else {
        this
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .drawWithContent {
                drawContent()
                val fade = fadeWidth.toPx().coerceAtMost(size.width)
                if (fade > 0f && size.width > 0f) {
                    drawRect(
                        brush = Brush.horizontalGradient(
                            0f to Color.Black,
                            ((size.width - fade) / size.width).coerceIn(0f, 1f) to Color.Black,
                            1f to Color.Transparent,
                            startX = 0f,
                            endX = size.width,
                        ),
                        blendMode = BlendMode.DstIn,
                    )
                }
            }
    }

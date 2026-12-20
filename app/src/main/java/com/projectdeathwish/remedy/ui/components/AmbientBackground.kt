package com.projectdeathwish.remedy.ui.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.projectdeathwish.remedy.ui.theme.Deathwish

/**
 * Fondo base: gris carbón con dos halos suaves del color de acento.
 * Da al cristal algo que "refractar". Los degradados se crean una sola vez por tamaño y color (drawWithCache), no en
 * cada dibujado.
 */
@Composable
fun AmbientBackground(modifier: Modifier = Modifier) {
    val c = Deathwish.colors
    val background = c.background
    val accent = c.accent
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithCache {
                val r1 = size.width * 0.95f
                val center1 = Offset(size.width * 0.12f, size.height * 0.10f)
                val halo1 = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.10f), Color.Transparent),
                    center = center1,
                    radius = r1,
                )
                val r2 = size.width * 0.85f
                val center2 = Offset(size.width * 0.95f, size.height * 0.68f)
                val halo2 = Brush.radialGradient(
                    colors = listOf(accent.copy(alpha = 0.07f), Color.Transparent),
                    center = center2,
                    radius = r2,
                )
                onDrawBehind {
                    drawRect(background)
                    drawCircle(brush = halo1, radius = r1, center = center1)
                    drawCircle(brush = halo2, radius = r2, center = center2)
                }
            },
    )
}

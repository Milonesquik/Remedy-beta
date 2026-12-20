package com.projectdeathwish.remedy.ui.screens.settings

import com.projectdeathwish.remedy.ui.glass.frostGrain
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.projectdeathwish.remedy.ui.components.GlassSlider
import com.projectdeathwish.remedy.ui.glass.GlassMaxDepth
import com.projectdeathwish.remedy.ui.glass.LocalGlassFrost
import com.projectdeathwish.remedy.ui.glass.backdropHost
import com.projectdeathwish.remedy.ui.glass.canRefract
import com.projectdeathwish.remedy.ui.glass.glassDepthFor
import com.projectdeathwish.remedy.ui.glass.glassFrostFor
import com.projectdeathwish.remedy.ui.glass.glassModeOf
import com.projectdeathwish.remedy.ui.glass.liquidGlass
import com.projectdeathwish.remedy.ui.glass.rememberBackdropState
import com.projectdeathwish.remedy.ui.components.glassDim
import com.projectdeathwish.remedy.ui.theme.Deathwish
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Un solo ajustador para el estilo visual: a la izquierda Frost (esmerilado oscuro, solo el 7 % del shader) y a la
 * derecha Liquid Glass (el shader al 100 %). Debajo, un ejemplo en vivo de cómo se ve con lo elegido.
 *
 * [depth] es la intensidad guardada (0..1, la de siempre); el esmerilado y el tinte salen de ella.
 */
@Composable
fun GlassModeSection(depth: Float, onDepthChange: (Float) -> Unit) {
    val c = Deathwish.colors
    val mode = glassModeOf(depth)
    val liquidSide = mode >= 0.5f

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "Estilo visual",
            style = MaterialTheme.typography.titleMedium,
            color = c.textPrimary,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = (if (liquidSide) "Liquid Glass" else "Frost") + " · shaders ${(depth * 100).roundToInt()} %",
            style = MaterialTheme.typography.labelLarge,
            color = c.textSecondary,
        )
    }
    GlassSlider(value = mode, onValueChange = { onDepthChange(glassDepthFor(it)) })
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
            text = "Frost",
            style = MaterialTheme.typography.labelMedium,
            color = if (liquidSide) c.textSecondary else c.textPrimary,
        )
        Text(
            text = "Liquid Glass",
            style = MaterialTheme.typography.labelMedium,
            color = if (liquidSide) c.textPrimary else c.textSecondary,
        )
    }
    Spacer(Modifier.height(12.dp))
    GlassModePreview(depth)
    Spacer(Modifier.height(8.dp))
    Text(
        text = "Frost: vidrio esmerilado profundo (desenfoque fuerte, colores vivos, grano fino) con solo el 7 % del " +
            "shader, y el texto toma un poco del color del fondo. Liquid Glass: refracción completa. Los dos llevan un " +
            "ligero tinte oscuro (Android 13 o superior).",
        style = MaterialTheme.typography.bodySmall,
        color = c.textSecondary,
    )
}

/** Ejemplo en vivo: una burbuja de cristal sobre un fondo colorido, con la misma intensidad, esmerilado y tinte. */
@Composable
private fun GlassModePreview(depth: Float) {
    val c = Deathwish.colors
    val frost = glassFrostFor(depth)
    val backdrop = rememberBackdropState()

    CompositionLocalProvider(LocalGlassFrost provides frost) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(150.dp)
                .clip(RoundedCornerShape(22.dp)),
        ) {
            // Lo que hay detrás del cristal
            Box(modifier = Modifier.matchParentSize().backdropHost(backdrop)) {
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .background(
                            Brush.linearGradient(listOf(Color(0xFF6A1BFF), Color(0xFFE5198F), Color(0xFFFF8A3D))),
                        ),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(18.dp, 12.dp)
                        .size(84.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF19E3FF)),
                )
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset((-20).dp, (-8).dp)
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Color(0xFFFFE84A)),
                )
                Text(
                    text = "Remedy",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    modifier = Modifier.align(Alignment.TopEnd).padding(top = 10.dp, end = 18.dp),
                )
            }

            // La burbuja de ejemplo (fuera del anfitrión, como la lente de los selectores)
            val refracting = canRefract(overlay = backdrop, useScreen = false)
            val fill = c.glassFillStrong
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth(0.8f)
                    .height(62.dp)
                    .clip(CircleShape)
                    .then(
                        if (refracting) {
                            Modifier
                                .liquidGlass(
                                    depth = depth * GlassMaxDepth,
                                    overlay = backdrop,
                                    useScreen = false,
                                ) { size, _ -> min(size.width, size.height) / 2f }
                                .background(fill.copy(alpha = fill.alpha * 0.3f))
                        } else {
                            Modifier.background(fill)
                        },
                    )
                    .background(Color.Black.copy(alpha = glassDim()))
                    .frostGrain(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "Beautiful Ruin",
                        style = MaterialTheme.typography.titleSmall,
                        color = c.textPrimary,
                    )
                    Text(
                        text = "Make Good Your Escape",
                        style = MaterialTheme.typography.bodySmall,
                        color = c.textSecondary,
                    )
                }
            }
        }
    }
}

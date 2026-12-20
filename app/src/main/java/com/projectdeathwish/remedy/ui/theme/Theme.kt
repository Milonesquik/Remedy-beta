package com.projectdeathwish.remedy.ui.theme

import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import androidx.core.graphics.ColorUtils
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.SaltColors
import com.moriafly.salt.ui.SaltConfigs
import com.moriafly.salt.ui.SaltDynamicColors
import com.moriafly.salt.ui.SaltTheme
import com.projectdeathwish.remedy.ui.glass.GlassMaxDepth
import com.projectdeathwish.remedy.ui.glass.LocalGlassFrost

/**
 * De dónde sale el color de acento global (se elige en Ajustes y se guarda en DataStore).
 */
sealed interface AccentSource {
    /** Escala de grises: modo Deathwish por defecto. */
    data object Grayscale : AccentSource

    /** Preset o color libre del selector. */
    data class Solid(val color: Color) : AccentSource

    /** Color dominante extraído de la carátula (Palette); se pasa en [DeathwishTheme]. */
    data object Dynamic : AccentSource
}

/**
 * Tokens extra que Material 3 no cubre: vidrio, bordes y la profundidad del shader.
 */
@Immutable
data class DeathwishColors(
    val background: Color,
    val glassFill: Color,
    val glassFillStrong: Color,
    val glassBorderStart: Color,
    val glassBorderEnd: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val accent: Color,
    val onAccent: Color,
    /** 0f..1f — intensidad de refracción Liquid Glass (slider de Ajustes). */
    val glassDepth: Float,
)

val LocalDeathwishColors = compositionLocalOf {
    DeathwishColors(
        background = DeathwishPalette.Carbon,
        glassFill = DeathwishPalette.Smoke.copy(alpha = 0.55f),
        glassFillStrong = DeathwishPalette.Smoke.copy(alpha = 0.75f),
        glassBorderStart = Color.White.copy(alpha = 0.35f),
        glassBorderEnd = Color.White.copy(alpha = 0.05f),
        textPrimary = DeathwishPalette.White,
        textSecondary = DeathwishPalette.Silver,
        accent = DeathwishPalette.DefaultAccent,
        onAccent = DeathwishPalette.Carbon,
        glassDepth = 0.5f * GlassMaxDepth,
    )
}

/** Acceso corto: `Deathwish.colors.glassFill`. */
object Deathwish {
    val colors: DeathwishColors
        @Composable @ReadOnlyComposable
        get() = LocalDeathwishColors.current
}

val DeathwishShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),   // GlassCard
    extraLarge = RoundedCornerShape(32.dp),
)

@Composable
fun DeathwishTheme(
    accentSource: AccentSource = AccentSource.Grayscale,
    /** Color dominante de la carátula actual; solo se usa con [AccentSource.Dynamic]. */
    dynamicAccent: Color? = null,
    /** Posición del ajustador de cristal (0..1). La intensidad real del shader es esto x [GlassMaxDepth]. */
    glassDepth: Float = 0.5f,
    /** Esmerilado (0..1): desenfoque extra de las burbujas (mini reproductor, barra...), no de la lente deslizante. */
    glassFrost: Float = 0f,
    content: @Composable () -> Unit,
) {
    val targetAccent = when (accentSource) {
        AccentSource.Grayscale -> DeathwishPalette.DefaultAccent
        is AccentSource.Solid -> accentSource.color
        AccentSource.Dynamic -> dynamicAccent ?: DeathwishPalette.DefaultAccent
    }

    // Cambio de acento instantáneo y fluido en toda la app.
    val accent by animateColorAsState(
        targetValue = targetAccent,
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "accent",
    )
    val onAccent = if (accent.luminance() > 0.5f) DeathwishPalette.Carbon else DeathwishPalette.White

    // Solo en Frost: el texto se tiñe un poco con el color del entorno (el acento), como en el vidrio esmerilado
    val frostAmount = glassFrost.coerceIn(0f, 1f)
    val textTone = remember(accent) {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(accent.toArgb(), hsl)
        hsl[1] = hsl[1].coerceAtMost(0.6f)
        hsl[2] = 0.82f
        Color(ColorUtils.HSLToColor(hsl))
    }
    val textPrimary = lerp(DeathwishPalette.White, textTone, 0.16f * frostAmount)
    val textSecondary = lerp(DeathwishPalette.Silver, textTone, 0.30f * frostAmount)

    val extras = remember(accent, onAccent, glassDepth, textPrimary, textSecondary) {
        DeathwishColors(
            background = DeathwishPalette.Carbon,
            glassFill = DeathwishPalette.Smoke.copy(alpha = 0.55f),
            glassFillStrong = DeathwishPalette.Smoke.copy(alpha = 0.75f),
            glassBorderStart = Color.White.copy(alpha = 0.35f),
            glassBorderEnd = Color.White.copy(alpha = 0.05f),
            textPrimary = textPrimary,
            textSecondary = textSecondary,
            accent = accent,
            onAccent = onAccent,
            glassDepth = glassDepth.coerceIn(0f, 1f) * GlassMaxDepth,
        )
    }

    val colorScheme = darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        primaryContainer = DeathwishPalette.SurfaceHigh,
        onPrimaryContainer = DeathwishPalette.White,
        secondary = DeathwishPalette.Silver,
        onSecondary = DeathwishPalette.Carbon,
        tertiary = DeathwishPalette.Silver,
        background = DeathwishPalette.Carbon,
        onBackground = textPrimary,
        surface = DeathwishPalette.Carbon,
        onSurface = textPrimary,
        surfaceVariant = DeathwishPalette.SurfaceRaised,
        onSurfaceVariant = textSecondary,
        surfaceContainerLowest = DeathwishPalette.Carbon,
        surfaceContainerLow = DeathwishPalette.Carbon,
        surfaceContainer = DeathwishPalette.SurfaceRaised,
        surfaceContainerHigh = DeathwishPalette.SurfaceHigh,
        surfaceContainerHighest = DeathwishPalette.SurfaceHigh,
        outline = DeathwishPalette.Outline,
        outlineVariant = DeathwishPalette.OutlineVariant,
        error = DeathwishPalette.Error,
    )

    // Salt UI con los colores de Remedy. La app es siempre oscura.
    val saltColors = SaltColors.defaultDark().copy(highlight = accent, onHighlight = onAccent)

    CompositionLocalProvider(
        LocalDeathwishColors provides extras,
        LocalGlassFrost provides glassFrost,
    ) {
        SaltTheme(
            configs = SaltConfigs.default(isDarkTheme = true),
            dynamicColors = SaltDynamicColors(light = saltColors, dark = saltColors),
        ) {
            MaterialTheme(
                colorScheme = colorScheme,
                typography = RemedyTypography,
                shapes = DeathwishShapes,
                content = content,
            )
        }
    }
}

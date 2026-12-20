package com.projectdeathwish.remedy.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * Paleta base "Modo Deathwish": escala de grises pura.
 * El color de acento es lo único que el usuario puede cambiar (ver [AccentSource]).
 */
object DeathwishPalette {
    val Carbon = Color(0xFF121214)         // fondo principal
    val SurfaceRaised = Color(0xFF1B1B1E)  // superficies sólidas elevadas
    val SurfaceHigh = Color(0xFF242428)
    val Smoke = Color(0xFF3A3A40)          // base del vidrio gris humo
    val Outline = Color(0xFF3F3F46)
    val OutlineVariant = Color(0xFF2C2C31)

    val White = Color(0xFFFFFFFF)          // texto principal
    val Silver = Color(0xFFA1A1AA)         // texto/detalles secundarios

    /** Acento por defecto: gris plata claro (sigue siendo escala de grises). */
    val DefaultAccent = Color(0xFFE4E4E7)
    val Error = Color(0xFFFF453A)
}

/** Acento predefinido seleccionable en Ajustes. */
data class AccentPreset(val name: String, val color: Color)

val AccentPresets: List<AccentPreset> = listOf(
    AccentPreset("Grafito", DeathwishPalette.DefaultAccent),
    AccentPreset("Rojo", Color(0xFFFF453A)),
    AccentPreset("Naranja", Color(0xFFFF9F0A)),
    AccentPreset("Amarillo", Color(0xFFFFD60A)),
    AccentPreset("Verde", Color(0xFF30D158)),
    AccentPreset("Cian", Color(0xFF64D2FF)),
    AccentPreset("Azul", Color(0xFF0A84FF)),
    AccentPreset("Violeta", Color(0xFFBF5AF2)),
    AccentPreset("Rosa", Color(0xFFFF375F)),
)

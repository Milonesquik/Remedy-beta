package com.projectdeathwish.remedy.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// ──────────────────────────────────────────────────────────────────────────
// Familia tipográfica
//
// Versión pública (GitHub): compila de inmediato con la fuente del sistema
// (Roboto en la mayoría de dispositivos Android).
//
// Versión personal: coloca helvetica_neue_bold.ttf en app/src/main/res/font/,
// descomenta los dos imports y la línea de abajo, y borra la línea pública.
// ──────────────────────────────────────────────────────────────────────────
// import androidx.compose.ui.text.font.Font
// import com.projectdeathwish.remedy.R

val RemedyFontFamily: FontFamily = FontFamily.SansSerif
// val RemedyFontFamily: FontFamily = FontFamily(Font(R.font.helvetica_neue_bold))

/** Toda la app usa Bold: la jerarquía se logra con tamaño y color, no con peso. */
private val RemedyWeight = FontWeight.Bold

private fun remedyStyle(
    size: Float,
    lineHeight: Float,
    tracking: Float = 0f,
): TextStyle = TextStyle(
    fontFamily = RemedyFontFamily,
    fontWeight = RemedyWeight,
    fontSize = size.sp,
    lineHeight = lineHeight.sp,
    letterSpacing = tracking.sp,
)

/** Estilos extra con escala estilo Apple, fuera del mapeo estándar de Material 3. */
object RemedyTextStyles {
    /** Título grande expandido de la barra superior (Explorar, Biblioteca, Buscar). */
    val LargeTitle = remedyStyle(34f, 41f, 0.4f)

    /** Título de la barra superior ya colapsada. */
    val CollapsedTitle = remedyStyle(17f, 22f, -0.4f)

    /** Línea de letra sincronizada en el reproductor. */
    val Lyric = remedyStyle(32f, 40f, -0.3f)

    /** Etiqueta pequeña de pestañas de la barra flotante. */
    val TabLabel = remedyStyle(10f, 12f, 0.1f)
}

val RemedyTypography = Typography(
    displayLarge = remedyStyle(48f, 52f, -0.5f),
    displayMedium = remedyStyle(40f, 44f, -0.4f),
    displaySmall = RemedyTextStyles.LargeTitle,

    headlineLarge = remedyStyle(28f, 34f, 0.3f),
    headlineMedium = remedyStyle(22f, 28f, 0.3f),
    headlineSmall = remedyStyle(20f, 25f, 0.3f),

    titleLarge = remedyStyle(22f, 28f, 0.2f),
    titleMedium = remedyStyle(17f, 22f, -0.3f),
    titleSmall = remedyStyle(15f, 20f, -0.2f),

    bodyLarge = remedyStyle(17f, 22f, -0.3f),
    bodyMedium = remedyStyle(15f, 20f, -0.2f),
    bodySmall = remedyStyle(13f, 18f, -0.1f),

    labelLarge = remedyStyle(15f, 20f, -0.2f),
    labelMedium = remedyStyle(13f, 16f, 0f),
    labelSmall = remedyStyle(11f, 13f, 0.1f),
)

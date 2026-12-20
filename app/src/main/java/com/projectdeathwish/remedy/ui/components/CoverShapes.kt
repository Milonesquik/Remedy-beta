package com.projectdeathwish.remedy.ui.components

import androidx.compose.ui.unit.dp

/** Esquinas de las portadas del reproductor: casi cuadradas, con un redondeo discreto. */
object CoverCorners {
    /** Portada del mini reproductor (48 dp). */
    val Mini = 4.dp

    /** Portada del reproductor grande (sin escalar). */
    val Full = 10.dp
}

/**
 * Esquina de la burbuja del mini reproductor (64 dp de alto): una cápsula completa. Con la portada casi cuadrada
 * dentro, la burbuja redondeada del todo la abraza sin que la esquina de la portada asome por el borde.
 */
val MiniBubbleCorner = 32.dp

/** Margen lateral de la burbuja del mini y de la barra de pestañas (más pequeño = más largas). */
val BarSideMargin = 12.dp

/** Ancho máximo de la burbuja del mini y de la barra de pestañas (en pantallas anchas / tablets). */
val BarMaxWidth = 440.dp

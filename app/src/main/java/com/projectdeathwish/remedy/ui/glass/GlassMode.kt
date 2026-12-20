package com.projectdeathwish.remedy.ui.glass

import androidx.compose.ui.util.lerp

/**
 * Un solo ajustador para el estilo visual. La posición guardada es la intensidad del shader (0..1, la de siempre):
 * - 1 = Liquid Glass: el shader al 100 %, sin esmerilado.
 * - 0 = Frost: el shader solo al [FrostDepth] (7 %), con el desenfoque al máximo y un tinte ligeramente oscuro.
 * El esmerilado, la saturación, la textura y el tono del texto se deducen de ella, así que no hace falta guardar nada más.
 */
const val FrostDepth = 0.07f

/** Tinte oscuro extra del cristal, en Frost y en Liquid Glass (se suma a [com.projectdeathwish.remedy.ui.components.GlassDim]). */
const val GlassTintDim = 0.10f

/** 0 = Frost ... 1 = Liquid Glass, a partir de la intensidad guardada. */
fun glassModeOf(depth: Float): Float = ((depth - FrostDepth) / (1f - FrostDepth)).coerceIn(0f, 1f)

/** Intensidad del shader (0..1) para una posición del ajustador. */
fun glassDepthFor(mode: Float): Float = lerp(FrostDepth, 1f, mode.coerceIn(0f, 1f))

/** Esmerilado (0..1): máximo en Frost, nulo en Liquid Glass. */
fun glassFrostFor(depth: Float): Float = 1f - glassModeOf(depth)

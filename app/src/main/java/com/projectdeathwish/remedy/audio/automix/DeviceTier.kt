package com.projectdeathwish.remedy.audio.automix

/**
 * POWERFUL: AutoMix completo (Beat This! + LinkSeg + Demucs).
 * LIMITED: sin Demucs; la app avisa de que es experimental y puede ir peor.
 */
enum class DeviceTier { POWERFUL, LIMITED }

/** Perfil de separación recomendado según el SoC y RAM del dispositivo. */
enum class DemucsProfile(
    val title: String,
    val badge: String,
    val description: String,
    val recommendedOverlap: Float,
) {
    /** SoCs flagship con NPU/GPU de última generación (Snapdragon 8 Gen 1+, Dimensity 9000+, etc.). */
    HYBRID_FULL(
        title = "HT-Demucs Hybrid (Completo)",
        badge = "Recomendado · Flagship NPU/GPU",
        description = "Separación híbrida espectral + forma de onda con Transformers para máxima precisión vocal.",
        recommendedOverlap = 0.25f,
    ),

    /** SoCs potentes sin NPU moderna (Snapdragon 870, 865, 7+ Gen 2, Dimensity 8100+, etc.). */
    CONVOLUTIONAL_FAST(
        title = "Demucs Rápido (Sin solape · Ventana corta)",
        badge = "Recomendado · CPU/GPU Media-Alta",
        description = "Procesa solo el tramo de mezcla sin solape extra para correr fluido sin calentar el equipo.",
        recommendedOverlap = 0f,
    ),

    /** Equipos con menos de 8 GB de RAM o SoC básico. */
    LITE_NO_STEMS(
        title = "Beat This! + LinkSeg (Sin Demucs)",
        badge = "Recomendado · Ahorro de RAM",
        description = "Analiza pulsos y estructura sin cargar separación de stems en memoria.",
        recommendedOverlap = 0f,
    ),
}

/** Lo que se sabe del teléfono sin ejecutar nada. */
data class DeviceSpecs(val totalRamBytes: Long, val cores: Int, val sdk: Int, val soc: String?)

/** Resultado de clasificar: el nivel y, si es LIMITED, el motivo en una frase. */
data class TierDecision(val tier: DeviceTier, val reason: String)

/**
 * Política pura (sin Android) para decidir si el teléfono aguanta Demucs y qué perfil recomendar.
 *
 * Los teléfonos de "8 GB" reportan ~7,4–7,9 GB como memoria total (el resto lo reserva el sistema), por eso el umbral
 * es 7 GB y no 8. Como Demucs solo procesa ventanas cortas en segundo plano antes del cruce, un RTF de hasta [MAX_RTF]
 * (1,6×) termina en ~12 s mientras suena la canción, permitiendo que equipos como el Snapdragon 870 (1,2×) usen stems.
 */
object DeviceTierPolicy {
    const val MIN_RAM_BYTES = 7_000_000_000L
    const val MIN_CORES = 8
    const val MIN_SDK = 31
    const val MAX_RTF = 1.6

    private val FLAGSHIP_SOC_TOKENS = listOf(
        "SM8450", "SM8475", // Snapdragon 8 Gen 1 / 8+ Gen 1
        "SM8550",           // Snapdragon 8 Gen 2
        "SM8650", "SM8635", // Snapdragon 8 Gen 3 / 8s Gen 3
        "SM8750", "SM8735", // Snapdragon 8 Elite / 8s Gen 4
        "MT6983", "MT6985", "MT6989", "MT6991", // Dimensity 9000 / 9200 / 9300 / 9400
        "S5E9925", "S5E9935", "S5E9945",        // Exynos 2200 / 2400
        "GS201", "ZUMAPRO", "ZUMA",             // Google Tensor G2 / G3 / G4
    )

    fun isFlagshipSoc(soc: String?): Boolean {
        if (soc.isNullOrBlank()) return false
        val upper = soc.uppercase()
        return FLAGSHIP_SOC_TOKENS.any { token -> upper.contains(token) }
    }

    fun friendlySocName(soc: String?): String {
        if (soc.isNullOrBlank()) return "Procesador detectado"
        val upper = soc.uppercase()
        return when {
            upper.contains("SM8750") -> "Snapdragon 8 Elite"
            upper.contains("SM8650") -> "Snapdragon 8 Gen 3"
            upper.contains("SM8635") -> "Snapdragon 8s Gen 3"
            upper.contains("SM8550") -> "Snapdragon 8 Gen 2"
            upper.contains("SM8475") -> "Snapdragon 8+ Gen 1"
            upper.contains("SM8450") -> "Snapdragon 8 Gen 1"
            upper.contains("SM8250-AC") -> "Snapdragon 870"
            upper.contains("SM8250") -> "Snapdragon 865"
            upper.contains("SM7475") -> "Snapdragon 7+ Gen 2"
            upper.contains("MT6991") -> "Dimensity 9400"
            upper.contains("MT6989") -> "Dimensity 9300"
            upper.contains("MT6985") -> "Dimensity 9200"
            upper.contains("MT6983") -> "Dimensity 9000"
            else -> soc.trim()
        }
    }

    fun recommendProfile(specs: DeviceSpecs, measuredRtf: Double? = null): DemucsProfile {
        val base = classify(specs, measuredRtf)
        if (base.tier == DeviceTier.LIMITED) return DemucsProfile.LITE_NO_STEMS
        val fastEnough = measuredRtf == null || measuredRtf <= 0.85
        return if (isFlagshipSoc(specs.soc) && fastEnough) {
            DemucsProfile.HYBRID_FULL
        } else {
            DemucsProfile.CONVOLUTIONAL_FAST
        }
    }

    fun classify(specs: DeviceSpecs, measuredRtf: Double?): TierDecision {
        if (specs.totalRamBytes < MIN_RAM_BYTES) {
            val gb = specs.totalRamBytes / 1e9
            return TierDecision(DeviceTier.LIMITED, "Memoria insuficiente (%.1f GB; se necesitan unos 8 GB)".format(gb))
        }
        if (specs.cores < MIN_CORES) {
            return TierDecision(DeviceTier.LIMITED, "Procesador con pocos núcleos (${specs.cores}; se necesitan 8)")
        }
        if (specs.sdk < MIN_SDK) {
            return TierDecision(DeviceTier.LIMITED, "Android demasiado antiguo para el modo completo (se necesita 12 o superior)")
        }
        if (measuredRtf != null && measuredRtf > MAX_RTF) {
            return TierDecision(DeviceTier.LIMITED, "Demucs resultó demasiado lento en este equipo (%.1f× el tiempo real)".format(measuredRtf))
        }
        val label = friendlySocName(specs.soc)
        return TierDecision(DeviceTier.POWERFUL, "Equipo compatible ($label)")
    }
}

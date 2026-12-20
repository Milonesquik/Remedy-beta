package com.projectdeathwish.remedy.domain.model

enum class AccentMode { GRAYSCALE, SOLID, DYNAMIC }

/**
 * AUTOMIX_AI: una IA pequeña en el dispositivo reconoce género y ánimo de cada canción y decide cómo mezclarla.
 * (Antes "MASTER_DJ": el valor guardado con ese nombre ya no se reconoce y cae en el predeterminado, que es este.)
 */
enum class MixMode { AUTOMIX_AI, CROSSFADE }

/** Todo lo configurable por el usuario (se persiste con Jetpack DataStore). */
data class RemedySettings(
    /** false hasta que DataStore entrega la primera lectura. */
    val loaded: Boolean = false,
    val userName: String = "",
    val avatarPath: String? = null,
    val accentMode: AccentMode = AccentMode.GRAYSCALE,
    val accentColorArgb: Int = 0xFFE4E4E7.toInt(),
    /** 0f..1f — posición del ajustador de cristal (refracción del shader). */
    val glassDepth: Float = 0.5f,
    /** 0f..1f — esmerilado (desenfoque) de las burbujas, aparte de la refracción. */
    val glassFrost: Float = 0f,
    val mixMode: MixMode = MixMode.AUTOMIX_AI,
    val crossfadeSeconds: Int = 6,
    val eqEnabled: Boolean = false,
    /** Id del preset elegido (de [EqPresets], de los del usuario, o [EQ_CUSTOM_ID] si se movió algo a mano). */
    val eqPresetId: String = EqPresets.FLAT_ID,
    /** Ganancia (dB) de cada una de las [EQ_BAND_COUNT] bandas. */
    val eqGains: List<Float> = EQ_FLAT_GAINS,
    /** Preamplificador (dB). */
    val eqPreampDb: Float = 0f,
    /** Baja sola el volumen general lo justo para que los refuerzos del ecualizador no saturen. */
    val eqAntiClip: Boolean = true,
    val eqCustomPresets: List<CustomEqPreset> = emptyList(),
    /** Carpeta (SAF) donde buscar archivos .lrc/.ttml por nombre; null = solo letras importadas. */
    val lyricsFolderUri: String? = null,
    /** Carpeta (SAF) que limita la biblioteca; null = toda la música del dispositivo. */
    val musicFolderUri: String? = null,
)

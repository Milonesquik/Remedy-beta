package com.projectdeathwish.remedy.domain.model

/** Ecualizador gráfico de 10 bandas (una por octava) con preamplificador. */
const val EQ_BAND_COUNT = 10

val EQ_BAND_HZ: FloatArray = floatArrayOf(31.25f, 62.5f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
val EQ_BAND_LABELS: List<String> = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

/** Rango de cada banda y del preamplificador, en dB (±). */
const val EQ_RANGE_DB: Float = 12f
const val EQ_PREAMP_RANGE_DB: Float = 12f

val EQ_FLAT_GAINS: List<Float> = List(EQ_BAND_COUNT) { 0f }

/** Id del "preset" que queda cuando el usuario mueve algo a mano sin guardarlo. */
const val EQ_CUSTOM_ID = "custom"

enum class EqGroup(val label: String) {
    GENERAL("General"),
    HEADPHONES("Audífonos"),
    VOICE("Voz y limpieza"),
}

/** Un preset de fábrica: 10 ganancias (31 Hz … 16 kHz) y preamplificador. */
data class EqPresetDef(
    val id: String,
    val label: String,
    val group: EqGroup,
    val gains: List<Float>,
    val preampDb: Float = 0f,
)

/** Un preset guardado por el usuario. */
data class CustomEqPreset(
    val id: String,
    val name: String,
    val gains: List<Float>,
    val preampDb: Float,
)

private fun p(id: String, label: String, group: EqGroup, vararg gains: Float, preamp: Float = 0f) =
    EqPresetDef(id, label, group, gains.toList(), preamp)

/**
 * Presets de fábrica. Los de AUDÍFONOS son aproximados: corrigen de forma suave (±1–4 dB) el carácter típico de cada
 * modelo (graves de más, agudos con pico…), pero NO son mediciones de cada unidad. Sirven como punto de partida.
 *
 * Orden de bandas: 31, 62, 125, 250, 500, 1k, 2k, 4k, 8k, 16k Hz.
 */
object EqPresets {
    const val FLAT_ID = "flat"

    val all: List<EqPresetDef> = listOf(
        // ---- General
        p(FLAT_ID, "Plano", EqGroup.GENERAL, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        p("bass", "Graves potentes", EqGroup.GENERAL, 6f, 5.5f, 4.5f, 2.5f, 0.5f, 0f, 0f, 0f, 0f, 0f, preamp = -3f),
        p("bass_soft", "Graves suaves", EqGroup.GENERAL, 3.5f, 3f, 2.5f, 1.5f, 0f, 0f, 0f, 0f, 0f, 0f, preamp = -1.5f),
        p("treble", "Agudos brillantes", EqGroup.GENERAL, 0f, 0f, 0f, 0f, 0f, 1f, 2.5f, 4f, 5f, 5.5f, preamp = -3f),
        p("vocal", "Voces", EqGroup.GENERAL, -2f, -2f, -1f, 0.5f, 2f, 3.5f, 3.5f, 2f, 0.5f, 0f, preamp = -2f),
        p("rock", "Rock", EqGroup.GENERAL, 4.5f, 3.5f, 2f, -1f, -2f, 0f, 2f, 3.5f, 4f, 4f, preamp = -3f),
        p("pop", "Pop", EqGroup.GENERAL, -1f, 0.5f, 2.5f, 3.5f, 2.5f, 0f, -1f, -1f, 0.5f, 1f, preamp = -2f),
        p("hiphop", "Hip-hop", EqGroup.GENERAL, 5f, 4.5f, 3f, 1.5f, 0f, -0.5f, 0.5f, 0f, 1f, 2f, preamp = -2.5f),
        p("electronic", "Electrónica", EqGroup.GENERAL, 5f, 4f, 1.5f, 0f, -2f, 0f, 1f, 3f, 4.5f, 5f, preamp = -3f),
        p("jazz", "Jazz", EqGroup.GENERAL, 2.5f, 2f, 1f, 2f, -1.5f, -1.5f, 0f, 1f, 2f, 3f, preamp = -2f),
        p("classical", "Clásica", EqGroup.GENERAL, 3f, 2.5f, 1.5f, 1f, -0.5f, -0.5f, 0f, 1.5f, 2.5f, 3f, preamp = -2f),
        p("acoustic", "Acústica", EqGroup.GENERAL, 3f, 3f, 2f, 0.5f, 1f, 1f, 2f, 2.5f, 3f, 2f, preamp = -2f),
        p("loudness", "Loudness (volumen bajo)", EqGroup.GENERAL, 6f, 4.5f, 2f, 0f, -1f, 0f, 1f, 3.5f, 5f, 3f, preamp = -3.5f),

        // ---- Audífonos (aproximados, ver arriba)
        p("hp_airpods", "AirPods (2.ª / 3.ª gen.)", EqGroup.HEADPHONES, 2f, 2f, 1.5f, 0.5f, 0f, 0f, 0f, 1f, 2f, 1.5f, preamp = -1.5f),
        p("hp_airpods_pro", "AirPods Pro", EqGroup.HEADPHONES, -1f, -1f, -0.5f, 0f, 0f, 0f, -0.5f, 0.5f, 1.5f, 1.5f),
        p("hp_airpods_max", "AirPods Max", EqGroup.HEADPHONES, 1f, 0.5f, -0.5f, -1f, 0f, 0f, 0f, -1f, 1f, 2f),
        p("hp_sony_xm", "Sony WH-1000XM4 / XM5", EqGroup.HEADPHONES, -3f, -3f, -2.5f, -1f, 0f, 0f, 0.5f, 1f, 1.5f, 0.5f),
        p("hp_bose_qc", "Bose QuietComfort", EqGroup.HEADPHONES, -1f, -1.5f, -1f, 0f, 0f, 0f, 0.5f, 1f, 1.5f, 1f),
        p("hp_beats", "Beats (Studio / Solo)", EqGroup.HEADPHONES, -3.5f, -3.5f, -2.5f, -0.5f, 1f, 1.5f, 1.5f, 1f, 0.5f, 0f),
        p("hp_hd600", "Sennheiser HD 600 / 650", EqGroup.HEADPHONES, 4.5f, 4f, 2.5f, 1f, 0f, 0f, 0f, 0f, -1f, 0f, preamp = -3f),
        p("hp_dt770", "Beyerdynamic DT 770", EqGroup.HEADPHONES, 0f, 0f, 0f, 0f, 0f, 0f, 0f, -2f, -5f, -2.5f),
        p("hp_m50x", "Audio-Technica ATH-M50x", EqGroup.HEADPHONES, -2.5f, -2.5f, -1.5f, 0f, 0f, 0f, 1f, -1f, -3f, 0f),
        p("hp_buds", "Samsung Galaxy Buds", EqGroup.HEADPHONES, 1.5f, 1.5f, 0.5f, 0f, 0f, 0f, 0f, 1f, 1.5f, 0.5f, preamp = -1f),
        p("hp_jbl", "JBL (graves marcados)", EqGroup.HEADPHONES, -3f, -3f, -2.5f, -1f, 0f, 0f, 0f, 0f, 0f, 0f),
        p("hp_cheap", "Auriculares básicos", EqGroup.HEADPHONES, 3.5f, 3.5f, 2.5f, 0.5f, 0f, 0f, 0f, 1f, 2f, 2.5f, preamp = -2.5f),

        // ---- Voz y limpieza
        p("voice_clear", "Voz clara (podcast)", EqGroup.VOICE, -7f, -6f, -4f, -1.5f, 0f, 2f, 3.5f, 3.5f, 1f, -1f),
        p("voice_speech", "Habla / audiolibro", EqGroup.VOICE, -12f, -10f, -5f, -1f, 1.5f, 3.5f, 4f, 2.5f, 0f, -3f),
        p("voice_deess", "Reducir siseo (S)", EqGroup.VOICE, 0f, 0f, 0f, 0f, 0f, 0f, -1f, -3f, -6f, -4f),
        p("voice_boom", "Reducir retumbe", EqGroup.VOICE, -9f, -7f, -4.5f, -2f, 0f, 0f, 0f, 0f, 0f, 0f),
        p("voice_mud", "Quitar turbiedad", EqGroup.VOICE, 0f, 0f, -1.5f, -4f, -2.5f, 0f, 0f, 0f, 0f, 0f),
        p("voice_front", "Voces al frente", EqGroup.VOICE, -1f, -1.5f, -2f, -2.5f, 0f, 2.5f, 4f, 3f, 1f, 0f, preamp = -1f),
    )

    private val byId: Map<String, EqPresetDef> = all.associateBy { it.id }

    fun find(id: String): EqPresetDef? = byId[id]
}

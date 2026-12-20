package com.projectdeathwish.remedy.audio.automix

enum class ModelState { MISSING, DOWNLOADING, READY, ERROR }

data class ModelStatus(val id: ModelId, val state: ModelState, val progress: Float = 0f)

/** Estado del AutoMix con IA que muestra Ajustes. */
data class AutoMixStatus(
    val tier: DeviceTier,
    /** Por qué el equipo es LIMITED (vacío si es POWERFUL). */
    val tierReason: String,
    val models: List<ModelStatus>,
    /** Último error de descarga o de carga de un modelo, en una frase. */
    val error: String? = null,
) {
    private fun state(id: ModelId) = models.firstOrNull { it.id == id }?.state ?: ModelState.MISSING

    /** Beat This! + LinkSeg listos: ya se puede mezclar con IA (en cualquier equipo). */
    val baseReady: Boolean get() = ModelId.BASE.all { state(it) == ModelState.READY }
    val stemsReady: Boolean get() = state(ModelId.DEMUCS) == ModelState.READY
    val downloading: Boolean get() = models.any { it.state == ModelState.DOWNLOADING }

    /** Los tres modelos trabajando juntos. */
    val fullMode: Boolean get() = baseReady && stemsReady && tier == DeviceTier.POWERFUL

    /** Progreso global 0..1 de la descarga en curso. */
    val downloadProgress: Float
        get() {
            val active = models.filter { it.state == ModelState.DOWNLOADING }
            return if (active.isEmpty()) 0f else active.map { it.progress }.average().toFloat()
        }
}

/** La decisión del AutoMix para un par de canciones: tipo de transición + ayudas para el planificador. */
data class MixDecision(val verdict: TransitionVerdict, val hints: MixHints?)

package com.projectdeathwish.remedy.data.media

import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import com.projectdeathwish.remedy.audio.masterdj.MasterDjEngine
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChangedBy
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Color de acento sacado de la carátula de la canción que suena (modo "Dinámico").
 * Se recalcula solo cuando cambia la canción; null mientras no haya nada sonando o sin carátula.
 */
class DynamicAccent(
    private val loader: ArtworkLoader,
    private val scope: CoroutineScope,
) {
    private val _color = MutableStateFlow<Color?>(null)
    val color: StateFlow<Color?> = _color.asStateFlow()

    private val _palette = MutableStateFlow<List<Color>>(emptyList())

    /** Hasta 4 colores distintos de la portada (para el fondo en movimiento del reproductor). Vacía sin portada. */
    val palette: StateFlow<List<Color>> = _palette.asStateFlow()

    /** Colores ya calculados de una canción (acento y fondo del reproductor). */
    private class Look(val color: Color?, val palette: List<Color>)

    private val looks = LruCache<Long, Look>(LOOK_CACHE)

    /** Calcula (o recupera del caché) los colores de la carátula de [song]. */
    private suspend fun lookFor(song: Song): Look {
        looks.get(song.id)?.let { return it }
        val bitmap = loader.load(song, 128)
        val look = if (bitmap == null) {
            Look(null, emptyList())
        } else {
            val palette = Palette.from(bitmap).maximumColorCount(24).generate()
            Look(pick(palette), auroraColors(palette))
        }
        looks.put(song.id, look)
        return look
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    fun bind(engine: MasterDjEngine) {
        scope.launch {
            engine.state
                .map { it.current }
                .distinctUntilChangedBy { it?.id }
                .collectLatest { song ->
                    if (song == null) {
                        _color.value = null
                        _palette.value = emptyList()
                    } else {
                        val look = lookFor(song)
                        _color.value = look.color
                        _palette.value = look.palette
                    }
                }
        }
        // Los colores de la canción que viene se calculan antes: al cambiar (o al mezclar) el fondo ya los tiene
        scope.launch {
            engine.state
                .map { it.queue.getOrNull(it.index + 1) }
                .distinctUntilChangedBy { it?.id }
                .collectLatest { next -> if (next != null) lookFor(next) }
        }
    }

    private fun pick(palette: Palette): Color? {
        val swatch = palette.vibrantSwatch
            ?: palette.lightVibrantSwatch
            ?: palette.mutedSwatch
            ?: palette.dominantSwatch
            ?: return null
        return Color(readable(swatch.rgb))
    }

    /** En una interfaz oscura el acento debe ser claro y con algo de color: se sube la luminosidad si hace falta. */
    private fun readable(argb: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(argb, hsl)
        hsl[1] = hsl[1].coerceAtLeast(0.35f)
        hsl[2] = hsl[2].coerceIn(0.58f, 0.78f)
        return ColorUtils.HSLToColor(hsl)
    }

    /**
     * Colores para el fondo del reproductor, de MÁS a MENOS protagonistas: primero el color que domina la portada
     * (por área y con algo de color), luego los secundarios. Se respeta el tono real de cada uno (el marrón sigue
     * siendo marrón, el verde verde) y solo se oscurecen para que el blanco del texto siempre se lea, en lugar de
     * subirlos a colores "vivos" que no son los de la portada.
     */
    private fun auroraColors(palette: Palette): List<Color> {
        val swatches = palette.swatches
        if (swatches.isEmpty()) return emptyList()
        val total = swatches.sumOf { it.population }.coerceAtLeast(1).toFloat()

        // Puntuación = cuánto ocupa × cuánto color tiene; los casi blancos/negros/grises pesan menos
        val hsl = FloatArray(3)
        val scored = swatches.map { swatch ->
            ColorUtils.colorToHSL(swatch.rgb, hsl)
            val share = swatch.population / total
            val colorful = 0.25f + hsl[1]
            val lightness = when {
                hsl[2] > 0.78f -> 0.30f
                hsl[2] < 0.10f -> 0.20f
                else -> 1f
            }
            val gray = if (hsl[1] < 0.12f) 0.5f else 1f
            Triple(swatch, share * colorful * lightness * gray, hsl.copyOf())
        }.sortedByDescending { it.second }

        val pickedLab = ArrayList<DoubleArray>()
        val result = ArrayList<Color>()
        val lab = DoubleArray(3)
        for ((swatch, _, h) in scored) {
            ColorUtils.colorToLAB(swatch.rgb, lab)
            val distinct = pickedLab.none { ColorUtils.distanceEuclidean(it, lab) < MIN_LAB_DISTANCE }
            if (!distinct) continue
            pickedLab += lab.copyOf()
            result += Color(darkened(h))
            if (result.size == AURORA_COLORS) break
        }

        // Portadas casi de un solo color: se completa con variaciones del principal (mismo tono, más oscuro / más claro)
        if (result.isNotEmpty()) {
            val base = scored.first().third
            var step = 0
            while (result.size < AURORA_MIN_COLORS) {
                val v = base.copyOf()
                v[0] = (v[0] + if (step % 2 == 0) 14f else -14f + 360f) % 360f
                v[2] = (v[2] + if (step % 2 == 0) 0.12f else -0.10f).coerceIn(0.1f, 0.9f)
                result += Color(darkened(v))
                step++
            }
        }
        return result
    }

    /** Ajusta un color (HSL) al fondo oscuro del reproductor conservando su tono y el orden de claridad entre colores. */
    private fun darkened(src: FloatArray): Int {
        val v = floatArrayOf(
            src[0],
            src[1].coerceIn(0.28f, 0.80f),
            (0.16f + 0.34f * src[2]).coerceIn(0.20f, 0.46f),
        )
        return ColorUtils.HSLToColor(v)
    }

    private companion object {
        const val LOOK_CACHE = 24
        const val AURORA_COLORS = 4
        const val AURORA_MIN_COLORS = 3

        /** Distancia mínima en Lab para considerar dos colores "distintos". */
        const val MIN_LAB_DISTANCE = 16.0
    }
}

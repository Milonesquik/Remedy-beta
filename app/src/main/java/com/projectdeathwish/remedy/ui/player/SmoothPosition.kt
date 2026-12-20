package com.projectdeathwish.remedy.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import com.projectdeathwish.remedy.audio.masterdj.MasterDjEngine
import kotlinx.coroutines.launch

/**
 * Reloj de posición suave. El motor publica la posición cada 250 ms; aquí se extrapola fotograma a fotograma
 * mientras suena, así la barra de progreso y el relleno palabra por palabra avanzan continuos y no a saltos.
 * El valor solo debe leerse al dibujar (o dentro de un derivedStateOf): así no recompone nada por fotograma.
 */
@Composable
fun rememberSmoothPosition(engine: MasterDjEngine): State<Long> {
    val smooth = remember(engine) { mutableLongStateOf(engine.positionMs.value) }
    LaunchedEffect(engine) {
        var basePos = engine.positionMs.value
        var baseNanos = System.nanoTime()
        launch {
            engine.positionMs.collect {
                basePos = it
                baseNanos = System.nanoTime()
            }
        }
        while (true) {
            withFrameNanos { now ->
                val playing = engine.state.value.isPlaying
                val estimate = if (playing) basePos + (now - baseNanos) / 1_000_000L else basePos
                val last = smooth.longValue
                // No retroceder por jitter del ticker; los saltos reales (seek) sí pasan
                if (estimate != last && !(playing && estimate < last && last - estimate < 400L)) {
                    smooth.longValue = estimate
                }
            }
        }
    }
    return smooth
}

package com.projectdeathwish.remedy.audio.dsp

import android.media.AudioFormat as PlatformAudioFormat
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.projectdeathwish.remedy.domain.model.EQ_BAND_COUNT
import com.projectdeathwish.remedy.domain.model.EQ_BAND_HZ
import java.nio.ByteBuffer
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.tanh

/**
 * Ecualizador gráfico de 10 bandas + preamplificador, hecho a mano sobre el audio PCM (16 bits o float) de cada deck.
 * Sustituye al ecualizador del sistema: suena igual en todos los móviles, no depende del fabricante, admite 10 bandas
 * con ±12 dB y se aplica igual a los dos decks (también durante una mezcla).
 *
 * Cada banda es un filtro "peaking" (biquad RBJ, forma directa I, doble precisión). Los cambios de ganancia no se
 * aplican de golpe: cada bloque de audio se acerca a la meta con una constante de tiempo de ~30 ms, así que mover un
 * slider o activar el ecualizador no produce chasquidos. Con todo a 0 dB el procesador deja pasar el audio sin tocarlo.
 */
@OptIn(UnstableApi::class)
class AdvancedEqAudioProcessor(private val bus: EqBus) : BaseAudioProcessor() {

    private var sampleRate = 44100
    private var channelCount = 2
    private var isFloat = false

    // Estado de cada filtro por canal: x[n-1], x[n-2], y[n-1], y[n-2]
    private var x1 = DoubleArray(0)
    private var x2 = DoubleArray(0)
    private var y1 = DoubleArray(0)
    private var y2 = DoubleArray(0)

    /** Ganancias (dB) actuales de cada banda, camino a la meta, y sus coeficientes. */
    private val currentDb = DoubleArray(EQ_BAND_COUNT)
    private val coefs = Array(EQ_BAND_COUNT) { DoubleArray(5) }
    private val coefDb = DoubleArray(EQ_BAND_COUNT) { Double.NaN }
    private var currentPreDb = 0.0
    private val activeBands = IntArray(EQ_BAND_COUNT)

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        val encoding = inputAudioFormat.encoding
        if (encoding != PlatformAudioFormat.ENCODING_PCM_16BIT && encoding != PlatformAudioFormat.ENCODING_PCM_FLOAT) {
            return AudioFormat.NOT_SET
        }
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        isFloat = encoding == PlatformAudioFormat.ENCODING_PCM_FLOAT
        resetState()
        return inputAudioFormat
    }

    override fun onFlush() {
        resetState()
    }

    private fun resetState() {
        val size = EQ_BAND_COUNT * channelCount
        x1 = DoubleArray(size)
        x2 = DoubleArray(size)
        y1 = DoubleArray(size)
        y2 = DoubleArray(size)
        for (i in 0 until EQ_BAND_COUNT) coefDb[i] = Double.NaN
    }

    private fun clearFilterState() {
        x1.fill(0.0)
        x2.fill(0.0)
        y1.fill(0.0)
        y2.fill(0.0)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)

        val bytesPerSample = if (isFloat) 4 else 2
        val frames = size / (bytesPerSample * channelCount)
        val params = bus.params

        // Acercar las ganancias y el preamp a su meta (más suave cuanto más corto es el bloque)
        val blockSeconds = frames.toDouble() / sampleRate
        val k = 1.0 - exp(-blockSeconds / SMOOTHING_SECONDS)
        var active = 0
        val nyquistLimit = sampleRate * 0.45
        for (band in 0 until EQ_BAND_COUNT) {
            val target = if (params.enabled && EQ_BAND_HZ[band] < nyquistLimit) params.gainsDb[band].toDouble() else 0.0
            val cur = currentDb[band]
            val next = if (abs(target - cur) < 0.01) target else cur + (target - cur) * k
            currentDb[band] = next
            if (abs(next) >= MIN_ACTIVE_DB) {
                if (next != coefDb[band]) {
                    coefs[band] = EqMath.peaking(sampleRate.toDouble(), EQ_BAND_HZ[band].toDouble(), next)
                    coefDb[band] = next
                }
                activeBands[active++] = band
            }
        }
        val targetPre = if (params.enabled) params.totalPreampDb.toDouble() else 0.0
        currentPreDb = if (abs(targetPre - currentPreDb) < 0.01) targetPre else currentPreDb + (targetPre - currentPreDb) * k

        if (active == 0 && abs(currentPreDb) < 0.01) {
            // Todo plano: el audio pasa sin tocarse y los filtros arrancan limpios la próxima vez
            clearFilterState()
            output.put(inputBuffer)
            output.flip()
            return
        }

        val preGain = EqMath.dbToLinear(currentPreDb)
        val softClip = params.softClip && params.enabled
        for (frame in 0 until frames) {
            for (c in 0 until channelCount) {
                var v = if (isFloat) inputBuffer.getFloat().toDouble() else inputBuffer.getShort() / 32768.0
                for (a in 0 until active) {
                    val band = activeBands[a]
                    val co = coefs[band]
                    val i = band * channelCount + c
                    val y = co[0] * v + co[1] * x1[i] + co[2] * x2[i] - co[3] * y1[i] - co[4] * y2[i]
                    x2[i] = x1[i]
                    x1[i] = v
                    y2[i] = y1[i]
                    y1[i] = y
                    v = y
                }
                v *= preGain
                if (softClip) v = softLimit(v)
                if (isFloat) {
                    output.putFloat(v.coerceIn(-1.0, 1.0).toFloat())
                } else {
                    output.putShort((v * 32768.0).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }
        // Bytes sobrantes (no deberían existir): se copian tal cual
        if (inputBuffer.hasRemaining()) output.put(inputBuffer)
        output.flip()
    }

    /** Hasta [KNEE] no toca nada; por encima aprieta suavemente (tanh) hasta 1,0 sin recortar en seco. */
    private fun softLimit(v: Double): Double {
        val a = abs(v)
        if (a <= KNEE) return v
        val limited = KNEE + (1.0 - KNEE) * tanh((a - KNEE) / (1.0 - KNEE))
        return if (v < 0) -limited else limited
    }

    private companion object {
        const val KNEE = 0.85
        const val SMOOTHING_SECONDS = 0.03
        const val MIN_ACTIVE_DB = 0.02
    }
}

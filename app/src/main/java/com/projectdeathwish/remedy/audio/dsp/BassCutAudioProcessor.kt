package com.projectdeathwish.remedy.audio.dsp

import android.media.AudioFormat as PlatformAudioFormat
import androidx.annotation.OptIn
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * Filtros de DJ de un deck: un paso-alto ("cortar graves", [cutoffHz]) y un paso-bajo ("cerrar agudos", [lowPassHz]),
 * ambos biquads RBJ en cascada. Con ellos la mezcla del MasterDJ no es un simple fundido: el entrante entra sin
 * graves, hay un intercambio de graves en el punto medio y el saliente se va "lavando" con el filtro.
 *
 * `cutoffHz <= 21` = paso-alto en bypass; `lowPassHz >= 19000` = paso-bajo en bypass; con ambos en bypass no toca el audio.
 */
@OptIn(UnstableApi::class)
class BassCutAudioProcessor : BaseAudioProcessor() {

    @Volatile
    var cutoffHz: Float = 0f

    @Volatile
    var lowPassHz: Float = OPEN_HZ

    /** Deja los dos filtros en bypass. */
    fun clear() {
        cutoffHz = 0f
        lowPassHz = OPEN_HZ
    }

    private var sampleRate = 44100
    private var channelCount = 2
    private var isFloat = false

    // Estado de los dos biquads (forma directa 1), por canal
    private var hx1 = DoubleArray(0)
    private var hx2 = DoubleArray(0)
    private var hy1 = DoubleArray(0)
    private var hy2 = DoubleArray(0)
    private var lx1 = DoubleArray(0)
    private var lx2 = DoubleArray(0)
    private var ly1 = DoubleArray(0)
    private var ly2 = DoubleArray(0)

    // Coeficientes del paso-alto
    private var hb0 = 1.0
    private var hb1 = 0.0
    private var hb2 = 0.0
    private var ha1 = 0.0
    private var ha2 = 0.0
    private var lastHigh = -1f

    // Coeficientes del paso-bajo
    private var lb0 = 1.0
    private var lb1 = 0.0
    private var lb2 = 0.0
    private var la1 = 0.0
    private var la2 = 0.0
    private var lastLow = -1f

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
        hx1 = DoubleArray(channelCount)
        hx2 = DoubleArray(channelCount)
        hy1 = DoubleArray(channelCount)
        hy2 = DoubleArray(channelCount)
        lx1 = DoubleArray(channelCount)
        lx2 = DoubleArray(channelCount)
        ly1 = DoubleArray(channelCount)
        ly2 = DoubleArray(channelCount)
        lastHigh = -1f
        lastLow = -1f
    }

    private fun updateHigh(cutoff: Float) {
        val w0 = 2.0 * PI * cutoff / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * HIGH_Q)
        val a0 = 1.0 + alpha
        hb0 = (1.0 + cosW) / 2.0 / a0
        hb1 = -(1.0 + cosW) / a0
        hb2 = hb0
        ha1 = -2.0 * cosW / a0
        ha2 = (1.0 - alpha) / a0
        lastHigh = cutoff
    }

    private fun updateLow(cutoff: Float) {
        val w0 = 2.0 * PI * cutoff / sampleRate
        val cosW = cos(w0)
        val alpha = sin(w0) / (2.0 * LOW_Q)
        val a0 = 1.0 + alpha
        lb0 = (1.0 - cosW) / 2.0 / a0
        lb1 = (1.0 - cosW) / a0
        lb2 = lb0
        la1 = -2.0 * cosW / a0
        la2 = (1.0 - alpha) / a0
        lastLow = cutoff
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        val output = replaceOutputBuffer(size)

        val high = cutoffHz
        val low = lowPassHz
        val highOn = high > HIGH_BYPASS_HZ
        val lowOn = low < LOW_BYPASS_HZ
        if (!highOn && !lowOn) {
            output.put(inputBuffer)
            output.flip()
            // Al reactivar un filtro no debe arrastrar estado viejo
            lastHigh = -1f
            lastLow = -1f
            return
        }
        if (highOn) {
            if (high != lastHigh) updateHigh(high)
        } else {
            hx1.fill(0.0); hx2.fill(0.0); hy1.fill(0.0); hy2.fill(0.0); lastHigh = -1f
        }
        if (lowOn) {
            if (low != lastLow) updateLow(low)
        } else {
            lx1.fill(0.0); lx2.fill(0.0); ly1.fill(0.0); ly2.fill(0.0); lastLow = -1f
        }

        val bytesPerSample = if (isFloat) 4 else 2
        val frames = size / (bytesPerSample * channelCount)
        for (frame in 0 until frames) {
            for (c in 0 until channelCount) {
                val x = if (isFloat) inputBuffer.getFloat().toDouble() else inputBuffer.getShort() / 32768.0

                var y = x
                if (highOn) {
                    y = hb0 * x + hb1 * hx1[c] + hb2 * hx2[c] - ha1 * hy1[c] - ha2 * hy2[c]
                    hx2[c] = hx1[c]
                    hx1[c] = x
                    hy2[c] = hy1[c]
                    hy1[c] = y
                }
                if (lowOn) {
                    val input = y
                    y = lb0 * input + lb1 * lx1[c] + lb2 * lx2[c] - la1 * ly1[c] - la2 * ly2[c]
                    lx2[c] = lx1[c]
                    lx1[c] = input
                    ly2[c] = ly1[c]
                    ly1[c] = y
                }

                if (isFloat) {
                    output.putFloat(y.toFloat())
                } else {
                    val s = (y * 32768.0).toInt().coerceIn(-32768, 32767)
                    output.putShort(s.toShort())
                }
            }
        }
        // Bytes sobrantes (no deberían existir): se copian tal cual
        if (inputBuffer.hasRemaining()) output.put(inputBuffer)
        output.flip()
    }

    companion object {
        /** Valor de [lowPassHz] con el paso-bajo apagado. */
        const val OPEN_HZ = 20_000f

        private const val HIGH_Q = 0.7071
        private const val LOW_Q = 0.8
        private const val HIGH_BYPASS_HZ = 21f
        private const val LOW_BYPASS_HZ = 19_000f
    }
}

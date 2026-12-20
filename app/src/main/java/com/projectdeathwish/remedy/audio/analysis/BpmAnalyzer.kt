package com.projectdeathwish.remedy.audio.analysis

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import com.projectdeathwish.remedy.domain.model.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Analiza SOLO los primeros/últimos 15 s de cada pista (no la canción completa), con caché local.
 * Decodifica con MediaExtractor + MediaCodec (FLAC/MP3/WAV/M4A) y delega el DSP en [BeatTracker].
 */
class BpmAnalyzer(
    private val context: Context,
    private val store: AnalysisStore,
) {

    suspend fun intro(song: Song): IntroAnalysis {
        store.intro(song)?.let { return it }
        val decoded = decodeWindow(song, startMs = 0L) ?: return IntroAnalysis(null, null)

        val grid = withContext(Dispatchers.Default) { BeatTracker.analyzeBeats(decoded.samples, decoded.sampleRate) }
        val result = if (grid == null) {
            IntroAnalysis(null, null)
        } else {
            IntroAnalysis(
                beat = BeatInfo(grid.bpm, grid.periodMs, decoded.startMs + grid.refBeatMs, grid.confidence),
                firstStrongBeatMs = decoded.startMs + grid.firstStrongBeatMs,
            )
        }
        store.saveIntro(song, result)
        return result
    }

    suspend fun outro(song: Song): OutroAnalysis {
        store.outro(song)?.let { return it }
        val windowStart = max(0L, song.durationMs - WINDOW_MS)
        val decoded = decodeWindow(song, startMs = windowStart)
            ?: return OutroAnalysis(null, song.durationMs.toDouble(), null)

        val result = withContext(Dispatchers.Default) {
            val levels = BeatTracker.analyzeLevels(decoded.samples, decoded.sampleRate)
            val effectiveEndAbs = if (levels.effectiveEndMs <= 0.0) {
                song.durationMs.toDouble()
            } else {
                decoded.startMs + levels.effectiveEndMs
            }
            // El outro solo vale si queda al menos 3 s de cola.
            val outroAbs = levels.outroStartMs?.let { decoded.startMs + it }?.takeIf { effectiveEndAbs - it >= 3000.0 }

            // Pulsos: solo sobre el tramo con sonido (sin el silencio final)
            val usableSamples = if (levels.effectiveEndMs > 0.0) {
                min(decoded.samples.size, (levels.effectiveEndMs / 1000.0 * decoded.sampleRate).toInt())
            } else {
                decoded.samples.size
            }
            val grid = BeatTracker.analyzeBeats(decoded.samples.copyOf(usableSamples), decoded.sampleRate)
            val beat = grid?.let {
                BeatInfo(it.bpm, it.periodMs, decoded.startMs + it.refBeatMs, it.confidence)
            }
            OutroAnalysis(beat = beat, effectiveEndMs = effectiveEndAbs, outroStartMs = outroAbs)
        }
        store.saveOutro(song, result)
        return result
    }

    // ------------------------------------------------------------------ decodificación

    private class Decoded(val samples: FloatArray, val sampleRate: Int, val startMs: Double)

    private suspend fun decodeWindow(song: Song, startMs: Long): Decoded? =
        withContext(Dispatchers.Default) {
            val alive = { isActive }
            try {
                decodeMono(Uri.parse(song.uriString), startMs, WINDOW_MS, alive)
            } catch (e: Exception) {
                null
            }
        }

    /**
     * Decodifica [windowMs] ms desde [startMs] a mono y lo decima (media por bloques) hasta ~11 kHz.
     * Devuelve null si el archivo no se puede decodificar.
     */
    private fun decodeMono(uri: Uri, startMs: Long, windowMs: Long, alive: () -> Boolean): Decoded? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)

            var trackIndex = -1
            for (i in 0 until extractor.trackCount) {
                val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    break
                }
            }
            if (trackIndex < 0) return null
            extractor.selectTrack(trackIndex)

            val inFormat = extractor.getTrackFormat(trackIndex)
            val mime = inFormat.getString(MediaFormat.KEY_MIME) ?: return null
            val startUs = startMs * 1000L
            val endUs = (startMs + windowMs) * 1000L
            if (startMs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(inFormat, null, null, 0)
            decoder.start()

            var sampleRate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false
            var factor = max(1, (sampleRate / TARGET_RATE).roundToInt())

            var out = FloatArray(((windowMs / 1000.0) * sampleRate / factor).toInt() + 64)
            var outCount = 0
            var acc = 0f
            var accCount = 0
            var firstKeptUs = -1L

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val deadline = System.nanoTime() + DECODE_DEADLINE_NS

            while (!outputDone && alive() && System.nanoTime() < deadline) {
                if (!inputDone) {
                    val inIndex = decoder.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val inBuf = decoder.getInputBuffer(inIndex)
                        val size = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        if (size < 0) {
                            decoder.queueInputBuffer(inIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            decoder.queueInputBuffer(inIndex, 0, size, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIndex = decoder.dequeueOutputBuffer(info, 10_000)
                when {
                    outIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val f = decoder.outputFormat
                        sampleRate = f.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        channels = f.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        isFloat = f.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                        if (outCount == 0 && accCount == 0) {
                            factor = max(1, (sampleRate / TARGET_RATE).roundToInt())
                            out = FloatArray(((windowMs / 1000.0) * sampleRate / factor).toInt() + 64)
                        }
                    }

                    outIndex >= 0 -> {
                        val buf = decoder.getOutputBuffer(outIndex)
                        if (buf != null && info.size > 0 && channels > 0) {
                            buf.position(info.offset)
                            buf.limit(info.offset + info.size)
                            buf.order(ByteOrder.nativeOrder())
                            val bytesPerSample = if (isFloat) 4 else 2
                            val frames = info.size / (bytesPerSample * channels)
                            val shorts = if (isFloat) null else buf.asShortBuffer()
                            val floats = if (isFloat) buf.asFloatBuffer() else null

                            for (frame in 0 until frames) {
                                val tUs = info.presentationTimeUs + frame * 1_000_000L / sampleRate
                                if (tUs < startUs) continue
                                if (tUs >= endUs) {
                                    outputDone = true
                                    break
                                }
                                if (firstKeptUs < 0L) firstKeptUs = tUs

                                var mono = 0f
                                val base = frame * channels
                                for (c in 0 until channels) {
                                    mono += if (floats != null) floats.get(base + c) else shorts!!.get(base + c) / 32768f
                                }
                                mono /= channels

                                acc += mono
                                accCount++
                                if (accCount == factor) {
                                    if (outCount < out.size) out[outCount++] = acc / factor
                                    acc = 0f
                                    accCount = 0
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }

            if (outCount < TARGET_RATE.toInt()) return null // menos de ~1 s: inútil
            return Decoded(
                samples = out.copyOf(outCount),
                sampleRate = sampleRate / factor,
                startMs = firstKeptUs / 1000.0,
            )
        } finally {
            try {
                codec?.stop()
            } catch (_: Exception) {
            }
            try {
                codec?.release()
            } catch (_: Exception) {
            }
            extractor.release()
        }
    }

    companion object {
        const val WINDOW_MS = 15_000L
        private const val TARGET_RATE = 11_025.0
        private const val DECODE_DEADLINE_NS = 4_000_000_000L
    }
}

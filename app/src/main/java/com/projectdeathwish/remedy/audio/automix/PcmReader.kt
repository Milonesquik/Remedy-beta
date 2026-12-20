package com.projectdeathwish.remedy.audio.automix

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.nio.ByteOrder

/** Audio decodificado. [right] es null en el modo mono. [startMs] = instante real de la primera muestra. */
class Pcm(val left: FloatArray, val right: FloatArray?, val sampleRate: Int, val startMs: Double) {
    val size: Int get() = left.size
}

/**
 * Decodifica un tramo (o la canción entera) con MediaExtractor + MediaCodec y lo entrega ya remuestreado:
 * mono (promedio de canales) para Beat This! y LinkSeg, o estéreo para Demucs.
 */
class PcmReader(private val context: Context) {

    /**
     * @param lengthMs largo del tramo; [Long.MAX_VALUE] = hasta el final
     * @param stereo true = dos canales; false = un solo canal con el promedio
     * @param alive se consulta en cada vuelta: si da false se aborta (null)
     * @param budgetMs tiempo máximo de decodificación
     */
    fun read(
        uri: Uri,
        startMs: Long,
        lengthMs: Long,
        dstRate: Int,
        stereo: Boolean,
        budgetMs: Long,
        alive: () -> Boolean,
    ): Pcm? {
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
            val endUs = if (lengthMs == Long.MAX_VALUE) Long.MAX_VALUE else (startMs + lengthMs) * 1000L
            if (startMs > 0L) extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)

            val decoder = MediaCodec.createDecoderByType(mime)
            codec = decoder
            decoder.configure(inFormat, null, null, 0)
            decoder.start()

            var sampleRate = inFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = inFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var isFloat = false

            val left = FloatBuf()
            val right = if (stereo) FloatBuf() else null
            var resL: StreamResampler? = null
            var resR: StreamResampler? = null
            fun makeResamplers() {
                resL = StreamResampler(sampleRate, dstRate) { left.add(it) }
                resR = if (stereo) StreamResampler(sampleRate, dstRate) { right!!.add(it) } else null
            }
            makeResamplers()
            var fedAny = false
            var firstKeptUs = -1L

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val deadline = System.nanoTime() + budgetMs * 1_000_000L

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
                            f.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        if (!fedAny) makeResamplers()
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
                                fedAny = true

                                val base = frame * channels
                                fun sample(c: Int): Float =
                                    if (floats != null) floats.get(base + c) else shorts!!.get(base + c) / 32768f
                                if (stereo) {
                                    val l = sample(0)
                                    val r = if (channels > 1) sample(1) else l
                                    resL!!.push(l)
                                    resR!!.push(r)
                                } else {
                                    var mono = 0f
                                    for (c in 0 until channels) mono += sample(c)
                                    resL!!.push(mono / channels)
                                }
                            }
                        }
                        decoder.releaseOutputBuffer(outIndex, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                }
            }

            if (!alive()) return null
            if (left.size < dstRate / 2) return null // menos de medio segundo: inútil
            return Pcm(left.toArray(), right?.toArray(), dstRate, firstKeptUs / 1000.0)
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

    /** Etiqueta de género del archivo (ID3 TCON, Vorbis GENRE, etc.), o null. */
    fun genreTag(uri: Uri): String? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }
}

package com.projectdeathwish.remedy.audio.automix

import android.content.Context
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Los archivos de modelo del AutoMix. No van dentro del APK (Demucs pesa 166 MB): se bajan una sola vez desde
 * Hugging Face y después todo corre sin conexión.
 *
 * `minBytes..maxBytes` es una comprobación de cordura del tamaño (no hay hashes publicados que verificar).
 */
enum class ModelId(
    val fileName: String,
    val url: String,
    val minBytes: Long,
    val maxBytes: Long,
    val title: String,
    val sizeLabel: String,
) {
    /** Beat This! (CPJKU, MIT), variante "small0": pulsos y tiempos fuertes. */
    BEAT_THIS(
        "beat_this_small0.onnx",
        "https://huggingface.co/ashudesai/songbird-models/resolve/main/small0.onnx",
        8_000_000L, 14_000_000L, "Beat This! (pulsos)", "10 MB",
    ),

    /** Banco de filtros mel que necesita Beat This! (float32 [513,128] = 262 656 bytes exactos). */
    BEAT_MEL(
        "beat_this_mel_filterbank.bin",
        "https://huggingface.co/musetric/beat-this-onnx/resolve/main/mel-filterbank.bin",
        262_656L, 262_656L, "Filtros mel de Beat This!", "0,3 MB",
    ),

    /** LinkSeg 7 clases (pesos CC-BY 4.0): estructura de la canción (intro, estrofa, estribillo, outro…). */
    LINKSEG(
        "linkseg_7c.onnx",
        "https://huggingface.co/elicwhite/linkseg-7c-onnx/resolve/main/linkseg_7c.onnx",
        1_000_000L, 4_000_000L, "LinkSeg (estructura)", "1,6 MB",
    ),

    /** HT-Demucs (MIT): separa voz, batería, bajo y resto. Solo en equipos potentes. */
    DEMUCS(
        "htdemucs_fp16weights.onnx",
        "https://huggingface.co/adowu/htdemucs-onnx/resolve/main/htdemucs_fp16weights.onnx",
        140_000_000L, 200_000_000L, "Demucs (stems)", "166 MB",
    ),
    ;

    fun sizeOk(length: Long) = length in minBytes..maxBytes

    companion object {
        /** Lo mínimo para el AutoMix con IA (cualquier equipo). */
        val BASE = listOf(BEAT_THIS, BEAT_MEL, LINKSEG)
    }
}

class ModelStore(context: Context) {

    private val dir = File(context.applicationContext.filesDir, "automix").apply { mkdirs() }

    fun file(id: ModelId) = File(dir, id.fileName)

    fun isInstalled(id: ModelId): Boolean = file(id).let { it.isFile && id.sizeOk(it.length()) }

    /** Borra el archivo (p. ej. si ONNX Runtime no lo pudo abrir: estaba corrupto). */
    fun delete(id: ModelId) {
        file(id).delete()
        File(dir, id.fileName + PART).delete()
    }

    /**
     * Descarga [id] si no está. Reanuda un `.part` anterior (HTTP Range) y solo lo mueve a su nombre final cuando el
     * tamaño es plausible, así nunca queda un modelo a medias que parezca bueno.
     *
     * @param onProgress bytes descargados y total (total = -1 si el servidor no lo dice)
     */
    suspend fun download(id: ModelId, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        if (isInstalled(id)) return@withContext
        val target = file(id)
        val part = File(dir, id.fileName + PART)
        var attempt = 0
        while (true) {
            try {
                fetch(id, part, onProgress)
                break
            } catch (e: IOException) {
                currentCoroutineContext().ensureActive()
                // Un corte de red se reintenta (reanudando) un par de veces antes de rendirse
                if (++attempt >= MAX_ATTEMPTS) throw e
                Log.w(TAG, "descarga de ${id.fileName} interrumpida ($e), reintento $attempt")
            }
        }
        if (!id.sizeOk(part.length())) {
            part.delete()
            throw IOException("${id.fileName}: tamaño inesperado (${part.length()} bytes)")
        }
        target.delete()
        if (!part.renameTo(target)) throw IOException("No se pudo guardar ${id.fileName}")
    }

    private suspend fun fetch(id: ModelId, part: File, onProgress: (Long, Long) -> Unit) {
        var have = if (part.isFile) part.length() else 0L
        val connection = (URL(id.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Remedy-AutoMix")
            if (have > 0L) setRequestProperty("Range", "bytes=$have-")
        }
        try {
            val code = connection.responseCode
            val append: Boolean
            val total: Long
            when (code) {
                HttpURLConnection.HTTP_PARTIAL -> {
                    append = true
                    total = have + connection.contentLengthLong
                }

                HttpURLConnection.HTTP_OK -> {
                    append = false // el servidor ignoró el Range: se empieza de cero
                    have = 0L
                    total = connection.contentLengthLong
                }

                416 -> { // el .part ya es lo que había que bajar (o es basura): se valida fuera
                    return
                }

                else -> throw IOException("HTTP $code al descargar ${id.fileName}")
            }
            connection.inputStream.use { input ->
                FileOutputStream(part, append).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = have
                    var lastReport = 0L
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        output.write(buffer, 0, n)
                        done += n
                        if (done - lastReport >= 256 * 1024) {
                            lastReport = done
                            onProgress(done, total)
                        }
                    }
                    onProgress(done, total)
                }
            }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "AutoMix"
        const val PART = ".part"
        const val MAX_ATTEMPTS = 3
    }
}

package com.projectdeathwish.remedy.audio.automix

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Un tensor de salida ya copiado a memoria normal. */
class OrtOutput(val data: FloatArray, val shape: LongArray)

/**
 * Envoltorio mínimo de una sesión de ONNX Runtime (CPU). Abre el modelo desde archivo (no lo carga entero en la
 * memoria de Java) y entrega las salidas por nombre.
 *
 * @param lowMemory desactiva el arena y los patrones de memoria: algo más lento, pero con Demucs evita que el
 *   consumo se dispare entre segmentos.
 */
class OrtModel(file: File, lowMemory: Boolean = false, threads: Int = 0) : AutoCloseable {

    private val env: OrtEnvironment = OrtEnvironment.getEnvironment()
    private val session: OrtSession

    val inputNames: Set<String>
    val outputNames: Set<String>

    init {
        val options = OrtSession.SessionOptions()
        try {
            if (threads > 0) options.setIntraOpNumThreads(threads)
            if (lowMemory) {
                options.setMemoryPatternOptimization(false)
                options.setCPUArenaAllocator(false)
            }
            session = env.createSession(file.absolutePath, options)
        } finally {
            options.close()
        }
        inputNames = session.inputNames
        outputNames = session.outputNames
    }

    /** Ejecuta el modelo con una sola entrada float32 y devuelve TODAS sus salidas float por nombre. */
    fun run(inputName: String, data: FloatArray, shape: LongArray): Map<String, OrtOutput> {
        val direct = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        direct.put(data).rewind()
        OnnxTensor.createTensor(env, direct, shape).use { input ->
            session.run(mapOf(inputName to input)).use { result ->
                val out = LinkedHashMap<String, OrtOutput>()
                for (entry in result) {
                    val tensor = entry.value as? OnnxTensor ?: continue
                    val buffer = tensor.floatBuffer
                    val copy = FloatArray(buffer.remaining())
                    buffer.get(copy)
                    out[entry.key] = OrtOutput(copy, tensor.info.shape)
                }
                return out
            }
        }
    }

    override fun close() {
        try {
            session.close()
        } catch (_: Exception) {
        }
    }
}

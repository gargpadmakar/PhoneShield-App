package com.padmakar.phonesehield.core.camera

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.Closeable
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.sqrt
import org.tensorflow.lite.Interpreter

data class DeepFaceEmbeddingPair(
    val direct: List<Float>,
    val mirrored: List<Float>,
    val modelAssetName: String,
    val dimension: Int,
)

/**
 * Optional on-device TensorFlow Lite face embedding extractor (e.g. `mobile_face_net.tflite` or
 * `facenet.tflite` placed in `app/src/main/assets/`). Extracts L2-normalized 128D/192D+ embeddings
 * for both the upright aligned face crop and its horizontally mirrored twin, releasing all
 * intermediate native/Bitmap buffers immediately.
 *
 * When no `.tflite` model asset is bundled, [extractEmbeddingPair] returns `null` so the verifier
 * automatically runs the CLAHE + affine eye-aligned HOG + landmark geometry ensemble.
 */
@Singleton
class TfliteFaceEmbedder @Inject constructor(
    @ApplicationContext private val context: Context?,
) : Closeable {

    private val lock = Any()
    private var initialized = false
    private var interpreter: Interpreter? = null
    private var loadedAssetName: String = ""
    private var inputWidth: Int = DEFAULT_INPUT_SIZE
    private var inputHeight: Int = DEFAULT_INPUT_SIZE
    private var outputDim: Int = DEFAULT_EMBEDDING_DIM
    private var pixelBuffer: IntArray = IntArray(DEFAULT_INPUT_SIZE * DEFAULT_INPUT_SIZE)
    private var inputBuffer: ByteBuffer? = null
    private var outputBuffer: Array<FloatArray>? = null

    fun isModelAvailable(): Boolean {
        ensureLoaded()
        return interpreter != null
    }

    fun activeModelAssetName(): String {
        ensureLoaded()
        return loadedAssetName
    }

    fun extractEmbedding(alignedBitmap: Bitmap): List<Float>? =
        extractEmbeddingPair(alignedBitmap)?.direct

    fun extractEmbeddingPair(alignedBitmap: Bitmap): DeepFaceEmbeddingPair? {
        ensureLoaded()
        val activeInterpreter = synchronized(lock) { interpreter } ?: return null

        return synchronized(lock) {
            var resizedDirect: Bitmap? = null
            var mirroredBitmap: Bitmap? = null
            try {
                resizedDirect = if (alignedBitmap.width == inputWidth && alignedBitmap.height == inputHeight) {
                    alignedBitmap
                } else {
                    Bitmap.createScaledBitmap(alignedBitmap, inputWidth, inputHeight, true)
                }

                val flipMatrix = Matrix().apply {
                    setScale(-1f, 1f, resizedDirect.width / 2f, resizedDirect.height / 2f)
                }
                mirroredBitmap = Bitmap.createBitmap(
                    resizedDirect,
                    0,
                    0,
                    resizedDirect.width,
                    resizedDirect.height,
                    flipMatrix,
                    true,
                )

                val directVec = runInferenceLocked(activeInterpreter, resizedDirect) ?: return@synchronized null
                val mirroredVec = runInferenceLocked(activeInterpreter, mirroredBitmap) ?: directVec
                DeepFaceEmbeddingPair(
                    direct = directVec,
                    mirrored = mirroredVec,
                    modelAssetName = loadedAssetName,
                    dimension = outputDim,
                )
            } catch (_: Throwable) {
                null
            } finally {
                if (mirroredBitmap != null && mirroredBitmap !== resizedDirect && mirroredBitmap !== alignedBitmap) {
                    mirroredBitmap.recycle()
                }
                if (resizedDirect != null && resizedDirect !== alignedBitmap) {
                    resizedDirect.recycle()
                }
            }
        }
    }

    private fun runInferenceLocked(
        activeInterpreter: Interpreter,
        bitmap: Bitmap,
    ): List<Float>? {
        val inBuf = inputBuffer ?: return null
        val outBuf = outputBuffer ?: return null
        val totalPixels = inputWidth * inputHeight
        if (pixelBuffer.size != totalPixels) {
            pixelBuffer = IntArray(totalPixels)
        }
        bitmap.getPixels(pixelBuffer, 0, inputWidth, 0, 0, inputWidth, inputHeight)

        inBuf.rewind()
        for (i in 0 until totalPixels) {
            val px = pixelBuffer[i]
            inBuf.putFloat((Color.red(px) - 127.5f) / 128.0f)
            inBuf.putFloat((Color.green(px) - 127.5f) / 128.0f)
            inBuf.putFloat((Color.blue(px) - 127.5f) / 128.0f)
        }
        inBuf.rewind()

        val row = outBuf[0]
        row.fill(0f)
        activeInterpreter.run(inBuf, outBuf)
        return l2Normalize(row)
    }

    private fun ensureLoaded() {
        synchronized(lock) {
            if (initialized) return
            initialized = true
            val appContext = context ?: return
            val assets = appContext.assets ?: return

            for (assetPath in CANDIDATE_ASSET_PATHS) {
                val mapped = loadMappedModel(assets, assetPath) ?: continue
                val options = Interpreter.Options().apply {
                    setNumThreads(2)
                }
                val created = runCatching { Interpreter(mapped, options) }.getOrNull() ?: continue
                val inShape = runCatching { created.getInputTensor(0).shape() }.getOrNull()
                val outShape = runCatching { created.getOutputTensor(0).shape() }.getOrNull()
                if (inShape == null || inShape.size != 4 || inShape[3] != 3 || outShape == null || outShape.size < 2) {
                    runCatching { created.close() }
                    continue
                }
                val h = inShape[1].coerceIn(48, 256)
                val w = inShape[2].coerceIn(48, 256)
                val dim = outShape.last().coerceIn(32, 1024)

                interpreter = created
                loadedAssetName = assetPath
                inputHeight = h
                inputWidth = w
                outputDim = dim
                pixelBuffer = IntArray(w * h)
                inputBuffer = ByteBuffer.allocateDirect(4 * h * w * 3).order(ByteOrder.nativeOrder())
                outputBuffer = Array(1) { FloatArray(dim) }
                return
            }
        }
    }

    private fun loadMappedModel(
        assets: android.content.res.AssetManager,
        assetPath: String,
    ): MappedByteBuffer? = runCatching {
        assets.openFd(assetPath).use { afd ->
            FileInputStream(afd.fileDescriptor).use { fis ->
                fis.channel.map(FileChannel.MapMode.READ_ONLY, afd.startOffset, afd.declaredLength)
            }
        }
    }.getOrNull()

    override fun close() {
        synchronized(lock) {
            runCatching { interpreter?.close() }
            interpreter = null
            inputBuffer = null
            outputBuffer = null
        }
    }

    companion object {
        private const val DEFAULT_INPUT_SIZE = 112
        private const val DEFAULT_EMBEDDING_DIM = 128

        val CANDIDATE_ASSET_PATHS = listOf(
            "mobile_face_net.tflite",
            "facenet.tflite",
            "models/mobile_face_net.tflite",
            "models/facenet.tflite",
        )

        fun l2Normalize(raw: FloatArray): List<Float> {
            if (raw.isEmpty()) return emptyList()
            var sqSum = 0f
            for (v in raw) sqSum += v * v
            val norm = sqrt(sqSum)
            if (norm < 1e-6f) return List(raw.size) { 0f }
            return List(raw.size) { idx -> raw[idx] / norm }
        }
    }
}

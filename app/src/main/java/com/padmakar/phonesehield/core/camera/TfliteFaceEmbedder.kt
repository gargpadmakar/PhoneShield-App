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
import org.tensorflow.lite.DataType
import org.tensorflow.lite.Interpreter

data class DeepFaceEmbeddingPair(
    val direct: List<Float>,
    val mirrored: List<Float>,
    val modelAssetName: String,
    val dimension: Int,
)

/**
 * On-device TensorFlow Lite face embedding extractor (loads `mobile_face_net.tflite` or
 * `facenet.tflite` from `app/src/main/assets/`).
 *
 * Exact contract matching `ml_training/train_and_export_tflite.py`:
 * - Input : `[1, 112, 112, 3]` FLOAT32 RGB normalized to `[-1.0f, 1.0f]` (also handles UINT8 quantized models)
 * - Output: `[1, 128]` FLOAT32 L2-normalized embedding vector
 *
 * Extracts embeddings for both the eye-aligned upright face crop and its horizontally mirrored twin,
 * releasing all intermediate bitmaps immediately. When no `.tflite` asset is bundled,
 * [extractEmbeddingPair] returns `null` so [AndroidOwnerFaceRecognizer] uses the pure-Kotlin
 * CLAHE/HOG/DoG/CS-LBP ensemble seamlessly.
 */
@Singleton
class TfliteFaceEmbedder @Inject constructor(
    @ApplicationContext private val context: Context?,
) : Closeable {

    private val lock = Any()
    private var initialized = false
    private var interpreter: Interpreter? = null
    private var loadedAssetName: String = ""
    private var inputBatchSize: Int = 1
    private var inputWidth: Int = DEFAULT_INPUT_SIZE
    private var inputHeight: Int = DEFAULT_INPUT_SIZE
    private var outputDim: Int = DEFAULT_EMBEDDING_DIM
    private var inputDataType: DataType = DataType.FLOAT32
    private var outputDataType: DataType = DataType.FLOAT32
    private var inputQuantScale: Float = 1f / 128f
    private var inputQuantZeroPoint: Int = 128
    private var outputQuantScale: Float = 1f
    private var outputQuantZeroPoint: Int = 0
    private var pixelBuffer: IntArray = IntArray(DEFAULT_INPUT_SIZE * DEFAULT_INPUT_SIZE)
    private var inputBuffer: ByteBuffer? = null
    private var floatOutputBuffer: Array<FloatArray>? = null
    private var byteOutputBuffer: Array<ByteArray>? = null

    fun isModelAvailable(): Boolean {
        ensureLoaded()
        return synchronized(lock) { interpreter != null }
    }

    fun activeModelAssetName(): String {
        ensureLoaded()
        return synchronized(lock) { loadedAssetName }
    }

    fun embeddingDimension(): Int {
        ensureLoaded()
        return synchronized(lock) { outputDim }
    }

    fun extractEmbedding(alignedBitmap: Bitmap): List<Float>? =
        extractEmbeddingPair(alignedBitmap)?.direct

    fun extractEmbeddingPair(alignedBitmap: Bitmap): DeepFaceEmbeddingPair? {
        ensureLoaded()
        val activeInterpreter = synchronized(lock) { interpreter } ?: return null

        return synchronized(lock) {
            var argbSource: Bitmap? = null
            var resizedDirect: Bitmap? = null
            var mirroredBitmap: Bitmap? = null
            try {
                argbSource = if (alignedBitmap.config == Bitmap.Config.ARGB_8888) {
                    alignedBitmap
                } else {
                    alignedBitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@synchronized null
                }

                resizedDirect = if (argbSource.width == inputWidth && argbSource.height == inputHeight) {
                    argbSource
                } else {
                    Bitmap.createScaledBitmap(argbSource, inputWidth, inputHeight, true)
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
                if (mirroredBitmap != null && mirroredBitmap !== resizedDirect && mirroredBitmap !== argbSource && mirroredBitmap !== alignedBitmap) {
                    mirroredBitmap.recycle()
                }
                if (resizedDirect != null && resizedDirect !== argbSource && resizedDirect !== alignedBitmap) {
                    resizedDirect.recycle()
                }
                if (argbSource != null && argbSource !== alignedBitmap) {
                    argbSource.recycle()
                }
            }
        }
    }

    private fun runInferenceLocked(
        activeInterpreter: Interpreter,
        bitmap: Bitmap,
    ): List<Float>? {
        val inBuf = inputBuffer ?: return null
        val totalPixels = inputWidth * inputHeight
        if (pixelBuffer.size != totalPixels) {
            pixelBuffer = IntArray(totalPixels)
        }
        bitmap.getPixels(pixelBuffer, 0, inputWidth, 0, 0, inputWidth, inputHeight)

        inBuf.rewind()
        for (batchIdx in 0 until inputBatchSize) {
            if (inputDataType == DataType.UINT8) {
                val useIdentityByte = inputQuantScale <= 0f || (inputQuantZeroPoint == 0 && inputQuantScale == 1f)
                for (i in 0 until totalPixels) {
                    val px = pixelBuffer[i]
                    val r = Color.red(px)
                    val g = Color.green(px)
                    val b = Color.blue(px)
                    if (useIdentityByte) {
                        inBuf.put(r.toByte())
                        inBuf.put(g.toByte())
                        inBuf.put(b.toByte())
                    } else {
                        val rf = (r - 127.5f) / 128.0f
                        val gf = (g - 127.5f) / 128.0f
                        val bf = (b - 127.5f) / 128.0f
                        inBuf.put(((rf / inputQuantScale) + inputQuantZeroPoint).toInt().coerceIn(0, 255).toByte())
                        inBuf.put(((gf / inputQuantScale) + inputQuantZeroPoint).toInt().coerceIn(0, 255).toByte())
                        inBuf.put(((bf / inputQuantScale) + inputQuantZeroPoint).toInt().coerceIn(0, 255).toByte())
                    }
                }
            } else {
                // Standard FLOAT32 [-1.0, 1.0] RGB normalization matching train_and_export_tflite.py
                for (i in 0 until totalPixels) {
                    val px = pixelBuffer[i]
                    inBuf.putFloat((Color.red(px) - 127.5f) / 128.0f)
                    inBuf.putFloat((Color.green(px) - 127.5f) / 128.0f)
                    inBuf.putFloat((Color.blue(px) - 127.5f) / 128.0f)
                }
            }
        }
        inBuf.rewind()

        val rawEmbedding = if (outputDataType == DataType.UINT8) {
            val byteOut = byteOutputBuffer ?: return null
            for (bRow in byteOut) bRow.fill(0)
            activeInterpreter.run(inBuf, byteOut)
            val row = byteOut[0]
            FloatArray(outputDim) { idx ->
                val unsigned = row[idx].toInt() and 0xFF
                (unsigned - outputQuantZeroPoint) * outputQuantScale
            }
        } else {
            val outBuf = floatOutputBuffer ?: return null
            for (fRow in outBuf) fRow.fill(0f)
            activeInterpreter.run(inBuf, outBuf)
            outBuf[0]
        }
        return l2Normalize(rawEmbedding)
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
                val inTensor = runCatching { created.getInputTensor(0) }.getOrNull()
                val outTensor = runCatching { created.getOutputTensor(0) }.getOrNull()
                val inShape = inTensor?.shape()
                val outShape = outTensor?.shape()
                if (inShape == null || inShape.size != 4 || inShape[3] != 3 || outShape == null || outShape.size < 2) {
                    runCatching { created.close() }
                    continue
                }
                val batch = inShape[0].coerceIn(1, 8)
                val h = inShape[1].coerceIn(48, 256)
                val w = inShape[2].coerceIn(48, 256)
                val dim = outShape.last().coerceIn(32, 1024)
                val inType = inTensor.dataType()
                val outType = outTensor.dataType()
                val bytesPerChannel = if (inType == DataType.UINT8) 1 else 4

                interpreter = created
                loadedAssetName = assetPath
                inputBatchSize = batch
                inputHeight = h
                inputWidth = w
                outputDim = dim
                inputDataType = inType
                outputDataType = outType
                runCatching {
                    val inQuant = inTensor.quantizationParams()
                    inputQuantScale = inQuant.scale
                    inputQuantZeroPoint = inQuant.zeroPoint
                    val outQuant = outTensor.quantizationParams()
                    outputQuantScale = if (outQuant.scale > 0f) outQuant.scale else 1f
                    outputQuantZeroPoint = outQuant.zeroPoint
                }
                pixelBuffer = IntArray(w * h)
                inputBuffer = ByteBuffer.allocateDirect(batch * bytesPerChannel * h * w * 3)
                    .order(ByteOrder.nativeOrder())
                floatOutputBuffer = if (outType == DataType.UINT8) null else Array(batch) { FloatArray(dim) }
                byteOutputBuffer = if (outType == DataType.UINT8) Array(batch) { ByteArray(dim) } else null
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
            floatOutputBuffer = null
            byteOutputBuffer = null
        }
    }

    companion object {
        const val DEFAULT_INPUT_SIZE = 112
        const val DEFAULT_EMBEDDING_DIM = 128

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

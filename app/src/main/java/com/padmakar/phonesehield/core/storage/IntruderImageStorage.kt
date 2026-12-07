package com.padmakar.phonesehield.core.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IntruderImageStorage @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val vaultDir: File
        get() = File(context.filesDir, "intruder_vault").apply {
            if (!exists()) mkdirs()
        }

    private val faceAvatarsDir: File
        get() = File(context.filesDir, "face_avatars").apply {
            if (!exists()) mkdirs()
        }

    private val ownerFacesDir: File
        get() = File(context.filesDir, "owner_faces").apply {
            if (!exists()) mkdirs()
        }

    fun createCaptureFile(): File {
        val filename = "intruder_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        return File(vaultDir, filename)
    }

    fun createFaceAvatarFile(): File {
        val filename = "avatar_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        return File(faceAvatarsDir, filename)
    }

    fun saveOwnerPreviewPhoto(sourceFilePath: String): String {
        val src = File(sourceFilePath)
        if (!src.exists() || src.length() <= 0L) return ""
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFilePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return ""
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            var sampleSize = 1
            while (maxSide / sampleSize > 640) {
                sampleSize *= 2
            }
            val raw = BitmapFactory.decodeFile(
                sourceFilePath,
                BitmapFactory.Options().apply { inSampleSize = sampleSize },
            ) ?: return ""

            val orientation = runCatching {
                ExifInterface(sourceFilePath).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL,
                )
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val matrix = Matrix()
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
                    matrix.setRotate(180f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_TRANSPOSE -> {
                    matrix.setRotate(90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> {
                    matrix.setRotate(-90f)
                    matrix.postScale(-1f, 1f)
                }
                ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
            }

            val oriented = if (!matrix.isIdentity) {
                Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true).also {
                    if (it !== raw) raw.recycle()
                }
            } else {
                raw
            }

            val outFile = File(
                ownerFacesDir,
                "owner_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg",
            )
            try {
                FileOutputStream(outFile).use { fos ->
                    oriented.compress(Bitmap.CompressFormat.JPEG, 88, fos)
                }
            } finally {
                oriented.recycle()
            }
            if (outFile.exists() && outFile.length() > 0L) outFile.absolutePath else ""
        }.getOrDefault("")
    }

    fun deleteFileAtPath(path: String?): Boolean {
        if (path.isNullOrBlank()) return false
        return runCatching {
            val file = File(path)
            if (file.exists()) file.delete() else false
        }.getOrDefault(false)
    }

    fun deleteFilesAtPaths(paths: List<String>) {
        paths.forEach { deleteFileAtPath(it) }
    }

    fun clearAllStoredImages() {
        runCatching {
            vaultDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
        clearAllFaceAvatars()
        runCatching {
            ownerFacesDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }

    fun clearAllFaceAvatars() {
        runCatching {
            faceAvatarsDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }
}

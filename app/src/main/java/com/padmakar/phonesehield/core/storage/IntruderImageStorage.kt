package com.padmakar.phonesehield.core.storage

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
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

    fun createCaptureFile(): File {
        val filename = "intruder_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        return File(vaultDir, filename)
    }

    fun createFaceAvatarFile(): File {
        val filename = "avatar_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg"
        return File(faceAvatarsDir, filename)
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
    }

    fun clearAllFaceAvatars() {
        runCatching {
            faceAvatarsDir.listFiles()?.forEach { file ->
                if (file.isFile) file.delete()
            }
        }
    }
}

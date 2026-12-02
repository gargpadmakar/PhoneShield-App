package com.padmakar.phonesehield.core.security

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

@Singleton
class AntiTheftAlarmManager @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _isAlarmActive = MutableStateFlow(false)
    val isAlarmActive: StateFlow<Boolean> = _isAlarmActive.asStateFlow()

    private val _activeReason = MutableStateFlow<String?>(null)
    val activeReason: StateFlow<String?> = _activeReason.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var strobeAndTimeoutJob: Job? = null
    private var torchCameraId: String? = null

    @Synchronized
    fun startAlarm(
        reason: String,
        includeFlashStrobe: Boolean = true,
        autoStopAfterMillis: Long = DEFAULT_ALARM_TIMEOUT_MS,
    ) {
        if (_isAlarmActive.value) return
        _isAlarmActive.value = true
        _activeReason.value = reason

        startAudioAlarm()
        startVibration()

        strobeAndTimeoutJob = scope.launch {
            val startedAt = System.currentTimeMillis()
            val cameraManager = if (includeFlashStrobe) {
                context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            } else {
                null
            }
            torchCameraId = if (cameraManager != null) findFlashCameraId(cameraManager) else null

            var torchOn = false
            while (isActive && _isAlarmActive.value) {
                if (System.currentTimeMillis() - startedAt >= autoStopAfterMillis) {
                    stopAlarm()
                    break
                }
                val camId = torchCameraId
                if (cameraManager != null && camId != null) {
                    torchOn = !torchOn
                    runCatching { cameraManager.setTorchMode(camId, torchOn) }
                }
                delay(320L)
            }
        }
    }

    @Synchronized
    fun stopAlarm() {
        strobeAndTimeoutJob?.cancel()
        strobeAndTimeoutJob = null

        runCatching {
            val camId = torchCameraId
            if (camId != null) {
                val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
                cameraManager?.setTorchMode(camId, false)
            }
        }
        torchCameraId = null

        runCatching {
            mediaPlayer?.let { player ->
                if (player.isPlaying) {
                    player.stop()
                }
                player.release()
            }
        }
        mediaPlayer = null

        runCatching {
            val vibrator = getVibrator()
            vibrator?.cancel()
        }

        _isAlarmActive.value = false
        _activeReason.value = null
    }

    private fun startAudioAlarm() {
        runCatching {
            val alarmUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
                ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                ?: return

            val player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(context, alarmUri)
                isLooping = true
                prepare()
                start()
            }
            mediaPlayer = player
        }
    }

    private fun startVibration() {
        runCatching {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val pattern = longArrayOf(0L, 400L, 200L)
            val effect = VibrationEffect.createWaveform(pattern, 0)
            vibrator.vibrate(effect)
        }
    }

    private fun getVibrator(): Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val manager = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
            manager?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    private fun findFlashCameraId(cameraManager: CameraManager): String? = runCatching {
        cameraManager.cameraIdList.firstOrNull { id ->
            val chars = cameraManager.getCameraCharacteristics(id)
            chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
    }.getOrNull()

    companion object {
        private const val DEFAULT_ALARM_TIMEOUT_MS = 45_000L
    }
}

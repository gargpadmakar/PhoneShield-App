package com.padmakar.phonesehield.core.security

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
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

interface AlarmControlHandle {
    val isAlarmActive: StateFlow<Boolean>
    val activeReason: StateFlow<String?>
    fun stopAlarm()
}

@Singleton
class AntiTheftAlarmManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val notificationManager: PhoneShieldNotificationManager,
) : AlarmControlHandle {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _isAlarmActive = MutableStateFlow(false)
    override val isAlarmActive: StateFlow<Boolean> = _isAlarmActive.asStateFlow()

    private val _activeReason = MutableStateFlow<String?>(null)
    override val activeReason: StateFlow<String?> = _activeReason.asStateFlow()

    private var mediaPlayer: MediaPlayer? = null
    private var toneGenerator: ToneGenerator? = null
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

        val mediaStarted = startAudioAlarm()
        val fallbackTone = if (!mediaStarted) {
            runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 100) }.getOrNull().also {
                toneGenerator = it
            }
        } else {
            null
        }
        startVibration()
        runCatching {
            notificationManager.postActiveAlarmNotification(reason = reason)
        }

        strobeAndTimeoutJob = scope.launch {
            val startedAt = System.currentTimeMillis()
            val cameraManager = if (includeFlashStrobe) {
                context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            } else {
                null
            }
            torchCameraId = if (cameraManager != null) findFlashCameraId(cameraManager) else null

            var torchOn = false
            var tick = 0
            while (isActive && _isAlarmActive.value) {
                if (System.currentTimeMillis() - startedAt >= autoStopAfterMillis) {
                    stopAlarm()
                    break
                }
                if (fallbackTone != null && tick % 2 == 0) {
                    runCatching { fallbackTone.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, 280) }
                }
                val camId = torchCameraId
                if (cameraManager != null && camId != null) {
                    torchOn = !torchOn
                    runCatching { cameraManager.setTorchMode(camId, torchOn) }
                }
                tick++
                delay(320L)
            }
        }
    }

    @Synchronized
    override fun stopAlarm() {
        strobeAndTimeoutJob?.cancel()
        strobeAndTimeoutJob = null

        runCatching {
            notificationManager.cancelActiveAlarmNotification()
        }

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
            toneGenerator?.stopTone()
            toneGenerator?.release()
        }
        toneGenerator = null

        runCatching {
            val vibrator = getVibrator()
            vibrator?.cancel()
        }

        _isAlarmActive.value = false
        _activeReason.value = null
    }

    private fun startAudioAlarm(): Boolean {
        val candidateUris = listOfNotNull(
            runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM) }.getOrNull(),
            runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE) }.getOrNull(),
            runCatching { RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION) }.getOrNull(),
        ).distinct()

        for (uri in candidateUris) {
            var candidatePlayer: MediaPlayer? = null
            val started = runCatching {
                candidatePlayer = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(context, uri)
                    isLooping = true
                    prepare()
                    start()
                }
                mediaPlayer = candidatePlayer
                true
            }.getOrElse {
                runCatching { candidatePlayer?.release() }
                false
            }
            if (started) return true
        }
        return false
    }

    private fun startVibration() {
        runCatching {
            val vibrator = getVibrator() ?: return
            if (!vibrator.hasVibrator()) return
            val pattern = longArrayOf(0L, 450L, 200L)
            val effect = VibrationEffect.createWaveform(pattern, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                val attributes = VibrationAttributes.Builder()
                    .setUsage(VibrationAttributes.USAGE_ALARM)
                    .build()
                vibrator.vibrate(effect, attributes)
            } else {
                @Suppress("DEPRECATION")
                val audioAttributes = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
                @Suppress("DEPRECATION")
                vibrator.vibrate(effect, audioAttributes)
            }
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

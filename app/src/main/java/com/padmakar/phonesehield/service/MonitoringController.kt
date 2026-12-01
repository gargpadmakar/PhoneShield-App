package com.padmakar.phonesehield.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

sealed interface MonitoringStartResult {
    data object Started : MonitoringStartResult
    data class Failed(val reason: String) : MonitoringStartResult
}

@Singleton
class MonitoringController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val permissionChecker: PermissionStatusChecker,
    private val securityRepository: SecurityRepository,
) {
    private val _isServiceRunning = MutableStateFlow(false)
    val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

    private val _isCameraFgsActive = MutableStateFlow(false)
    val isCameraFgsActive: StateFlow<Boolean> = _isCameraFgsActive.asStateFlow()

    fun updateRunningState(running: Boolean) {
        _isServiceRunning.value = running
        if (!running) {
            _isCameraFgsActive.value = false
        }
    }

    fun updateCameraFgsState(active: Boolean) {
        _isCameraFgsActive.value = active
    }

    fun startMonitoring(requestCameraFgs: Boolean = false): MonitoringStartResult {
        val intent = Intent(context, PhoneShieldMonitoringService::class.java).apply {
            action = PhoneShieldMonitoringService.ACTION_START_MONITORING
            putExtra(PhoneShieldMonitoringService.EXTRA_REQUEST_CAMERA_FGS, requestCameraFgs)
        }
        return try {
            ContextCompat.startForegroundService(context, intent)
            MonitoringStartResult.Started
        } catch (ex: Exception) {
            MonitoringStartResult.Failed(
                ex.localizedMessage ?: "Android blocked starting foreground monitoring from the current state."
            )
        }
    }

    fun refreshCameraMonitoringMode(enableCameraFgs: Boolean) {
        if (!_isServiceRunning.value) {
            _isCameraFgsActive.value = false
            return
        }
        val intent = Intent(context, PhoneShieldMonitoringService::class.java).apply {
            action = PhoneShieldMonitoringService.ACTION_REFRESH_CAMERA_MODE
            putExtra(PhoneShieldMonitoringService.EXTRA_REQUEST_CAMERA_FGS, enableCameraFgs)
        }
        runCatching {
            ContextCompat.startForegroundService(context, intent)
        }.onFailure {
            _isCameraFgsActive.value = false
        }
    }

    fun stopMonitoring() {
        val intent = Intent(context, PhoneShieldMonitoringService::class.java).apply {
            action = PhoneShieldMonitoringService.ACTION_STOP_MONITORING
        }
        runCatching {
            context.startService(intent)
        }.onFailure {
            _isServiceRunning.value = false
            _isCameraFgsActive.value = false
        }
    }

    suspend fun reconcileStaleStateIfNeeded() {
        val config = securityRepository.getMonitoringConfiguration()
        if (config.isMonitoringEnabled && !_isServiceRunning.value) {
            securityRepository.updateMonitoringStopped(System.currentTimeMillis())
        }
    }

    fun hasNotificationPermission(): Boolean =
        permissionChecker.getSnapshot().hasNotificationPermission
}

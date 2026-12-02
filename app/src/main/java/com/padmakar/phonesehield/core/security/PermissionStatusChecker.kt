package com.padmakar.phonesehield.core.security

import android.Manifest
import android.app.AppOpsManager
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.biometric.BiometricManager
import androidx.core.content.ContextCompat
import com.padmakar.phonesehield.domain.model.CameraMonitoringAvailability
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.receiver.PhoneShieldDeviceAdminReceiver
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PermissionStatusChecker @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun getSnapshot(): PermissionReadinessSnapshot {
        val hasCameraPermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA,
        ) == PackageManager.PERMISSION_GRANTED

        val hasNotificationPermission = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }

        val hasCameraHardware = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val hasFrontCamera = checkHasFrontCamera()
        val hasUsageAccess = checkUsageAccess()
        val isDeviceAdminActive = checkDeviceAdminActive()
        val isBatteryIgnored = checkBatteryOptimizationIgnored()
        val isBiometricAvailable = checkBiometricAvailable()
        val isDeviceSecure = checkDeviceSecure()

        return PermissionReadinessSnapshot(
            hasCameraPermission = hasCameraPermission,
            hasCameraHardware = hasCameraHardware,
            hasFrontCamera = hasFrontCamera,
            hasUsageAccess = hasUsageAccess,
            isDeviceAdminActive = isDeviceAdminActive,
            hasNotificationPermission = hasNotificationPermission,
            isBatteryOptimizationIgnored = isBatteryIgnored,
            isBiometricAvailable = isBiometricAvailable,
            isDeviceSecure = isDeviceSecure,
        )
    }

    fun isKeyguardLocked(): Boolean = runCatching {
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        keyguardManager?.isKeyguardLocked == true
    }.getOrDefault(false)

    fun evaluateCameraMonitoringAvailability(
        preferences: SecurityPreferences,
        isServiceRunning: Boolean,
        isCameraFgsActive: Boolean,
        snapshot: PermissionReadinessSnapshot = getSnapshot(),
    ): CameraMonitoringAvailability = when {
        !preferences.unlockPhotoMonitoringEnabled -> CameraMonitoringAvailability.OPTED_OUT
        !preferences.intruderCaptureConsent -> CameraMonitoringAvailability.CONSENT_REQUIRED
        !snapshot.hasFrontCamera -> CameraMonitoringAvailability.FRONT_CAMERA_UNAVAILABLE
        !snapshot.hasCameraPermission -> CameraMonitoringAvailability.PERMISSION_REQUIRED
        !isServiceRunning -> CameraMonitoringAvailability.MONITORING_STOPPED
        !isCameraFgsActive -> CameraMonitoringAvailability.FGS_CAMERA_REBIND_REQUIRED
        else -> CameraMonitoringAvailability.READY_FOREGROUND_SERVICE
    }

    private fun checkHasFrontCamera(): Boolean = runCatching {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            ?: return false
        manager.cameraIdList.any { id ->
            val facing = manager.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING)
            facing == CameraCharacteristics.LENS_FACING_FRONT
        }
    }.getOrDefault(false)

    private fun checkUsageAccess(): Boolean = runCatching {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager
            ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName,
            )
        }
        if (mode == AppOpsManager.MODE_DEFAULT) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.PACKAGE_USAGE_STATS,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            mode == AppOpsManager.MODE_ALLOWED
        }
    }.getOrDefault(false)

    fun checkDeviceAdminActive(): Boolean = runCatching {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        dpm.isAdminActive(deviceAdminComponent())
    }.getOrDefault(false)

    fun deactivateDeviceAdmin(): Boolean = runCatching {
        val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE) as? DevicePolicyManager
            ?: return false
        val component = deviceAdminComponent()
        if (dpm.isAdminActive(component)) {
            dpm.removeActiveAdmin(component)
            true
        } else {
            false
        }
    }.getOrDefault(false)

    private fun checkBatteryOptimizationIgnored(): Boolean = runCatching {
        val powerManager = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            ?: return false
        powerManager.isIgnoringBatteryOptimizations(context.packageName)
    }.getOrDefault(false)

    private fun checkBiometricAvailable(): Boolean = runCatching {
        val manager = BiometricManager.from(context)
        val authenticators = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            BiometricManager.Authenticators.BIOMETRIC_STRONG or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        } else {
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
                BiometricManager.Authenticators.DEVICE_CREDENTIAL
        }
        manager.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }.getOrDefault(false)

    private fun checkDeviceSecure(): Boolean = runCatching {
        val keyguardManager = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        keyguardManager?.isDeviceSecure == true
    }.getOrDefault(false)

    fun deviceAdminComponent(): ComponentName =
        ComponentName(context, PhoneShieldDeviceAdminReceiver::class.java)

    fun createDeviceAdminActivationIntent(): Intent =
        Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, deviceAdminComponent())
            putExtra(
                DevicePolicyManager.EXTRA_ADD_EXPLANATION,
                "PhoneShield uses the watch-login policy solely to receive supported failed unlock callbacks. It never reads or accesses your PIN, password, or pattern.",
            )
        }

    fun createUsageAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }.let { intent ->
            if (intent.resolveActivity(context.packageManager) != null) {
                intent
            } else {
                Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
            }
        }

    fun createAppDetailsSettingsIntent(): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", context.packageName, null)
        }

    fun createNotificationSettingsIntent(): Intent =
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        }

    fun createBatteryOptimizationSettingsIntent(): Intent =
        Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    fun createSecuritySettingsIntent(): Intent =
        Intent(Settings.ACTION_SECURITY_SETTINGS)
}

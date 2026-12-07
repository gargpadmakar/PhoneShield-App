package com.padmakar.phonesehield.service

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.Build
import android.os.IBinder
import androidx.core.content.ContextCompat
import com.padmakar.phonesehield.core.camera.UnlockMonitoringCoordinator
import com.padmakar.phonesehield.core.edr.EndpointEdrScanner
import com.padmakar.phonesehield.core.edr.PermissionMonitorCoordinator
import com.padmakar.phonesehield.core.network.NetworkBehaviorMonitorCoordinator
import com.padmakar.phonesehield.core.notification.PhoneShieldNotificationManager
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.receiver.EventDeduplicator
import com.padmakar.phonesehield.receiver.ScreenAndUnlockReceiver
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@AndroidEntryPoint
class PhoneShieldMonitoringService : Service() {

    @Inject lateinit var securityRepository: SecurityRepository
    @Inject lateinit var preferencesRepository: PreferencesRepository
    @Inject lateinit var notificationManager: PhoneShieldNotificationManager
    @Inject lateinit var monitoringController: MonitoringController
    @Inject lateinit var permissionChecker: PermissionStatusChecker
    @Inject lateinit var unlockMonitoringCoordinator: UnlockMonitoringCoordinator
    @Inject lateinit var antiTheftAlarmManager: AntiTheftAlarmManager
    @Inject lateinit var endpointEdrScanner: EndpointEdrScanner
    @Inject lateinit var networkBehaviorMonitorCoordinator: NetworkBehaviorMonitorCoordinator
    @Inject lateinit var permissionMonitorCoordinator: PermissionMonitorCoordinator

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var screenReceiver: ScreenAndUnlockReceiver? = null
    private var packageChangeReceiver: BroadcastReceiver? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastCaptivePortalAlertMillis = 0L
    private var isMonitoringActive = false
    @Volatile
    private var isCameraFgsActive = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val requestCameraFgs = intent?.getBooleanExtra(EXTRA_REQUEST_CAMERA_FGS, false) == true
        when (intent?.action) {
            ACTION_STOP_MONITORING -> {
                stopMonitoringSession(reason = "Stopped by user control")
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_REFRESH_CAMERA_MODE -> {
                if (isMonitoringActive) {
                    applyForegroundNotificationAndType(requestCameraFgs = requestCameraFgs)
                }
                return START_NOT_STICKY
            }
            ACTION_START_MONITORING, null -> {
                startMonitoringSession(requestCameraFgs = requestCameraFgs)
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun startMonitoringSession(requestCameraFgs: Boolean) {
        applyForegroundNotificationAndType(requestCameraFgs = requestCameraFgs)

        if (isMonitoringActive) return
        isMonitoringActive = true
        monitoringController.updateRunningState(true)
        registerScreenReceiver()
        registerPackageChangeReceiver()
        registerNetworkEdrSensor()

        val now = System.currentTimeMillis()
        serviceScope.launch {
            securityRepository.updateMonitoringStarted(now)
            securityRepository.recordSecurityEvent(
                SecurityEvent(
                    title = "Device Monitoring Started",
                    description = if (isCameraFgsActive) {
                        "Foreground service active for Screen ON/OFF, Unlock broadcasts, EDR network watch, and front-camera unlock capture."
                    } else {
                        "Foreground service listening for Screen ON, Screen OFF, Unlock, and live EDR telemetry."
                    },
                    eventType = EventType.MONITORING_STARTED,
                    detectionMethod = DetectionMethod.DETECTED,
                    severity = EventSeverity.INFO,
                    sourceModule = "PhoneShieldMonitoringService",
                    timestampMillis = now,
                )
            )
            val integrity = endpointEdrScanner.inspectDeviceIntegrity()
            if (integrity.isUsbDebuggingEnabled) {
                securityRepository.recordSecurityEvent(
                    SecurityEvent(
                        title = "EDR Alert: USB Debugging Active",
                        description = "ADB debugging is enabled while endpoint monitoring is active.",
                        eventType = EventType.EDR_DETECTION,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.HIGH,
                        sourceModule = "EndpointEdrSensor",
                        timestampMillis = System.currentTimeMillis(),
                    )
                )
            }
            runCatching {
                networkBehaviorMonitorCoordinator.runSweepIfStale(30L * 60L * 1000L)
            }
            runCatching {
                permissionMonitorCoordinator.evaluateAndLogChanges("MonitoringServiceStart")
            }
        }
    }

    private fun applyForegroundNotificationAndType(requestCameraFgs: Boolean) {
        val snapshot = permissionChecker.getSnapshot()
        val canAttemptCameraFgs = requestCameraFgs && snapshot.hasCameraPermission && snapshot.hasFrontCamera

        val armedCameraFgs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            if (canAttemptCameraFgs) {
                try {
                    startForeground(
                        PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                        notificationManager.buildMonitoringNotification(isCameraMonitoringActive = true),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA,
                    )
                    true
                } catch (_: SecurityException) {
                    startForeground(
                        PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                        notificationManager.buildMonitoringNotification(isCameraMonitoringActive = false),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                    )
                    false
                } catch (_: IllegalStateException) {
                    startForeground(
                        PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                        notificationManager.buildMonitoringNotification(isCameraMonitoringActive = false),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                    )
                    false
                }
            } else {
                startForeground(
                    PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                    notificationManager.buildMonitoringNotification(isCameraMonitoringActive = false),
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )
                false
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            if (canAttemptCameraFgs) {
                try {
                    startForeground(
                        PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                        notificationManager.buildMonitoringNotification(isCameraMonitoringActive = true),
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA,
                    )
                    true
                } catch (_: Exception) {
                    startForeground(
                        PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                        notificationManager.buildMonitoringNotification(isCameraMonitoringActive = false),
                    )
                    false
                }
            } else {
                startForeground(
                    PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                    notificationManager.buildMonitoringNotification(isCameraMonitoringActive = false),
                )
                false
            }
        } else {
            startForeground(
                PhoneShieldNotificationManager.MONITORING_NOTIFICATION_ID,
                notificationManager.buildMonitoringNotification(isCameraMonitoringActive = canAttemptCameraFgs),
            )
            canAttemptCameraFgs
        }

        isCameraFgsActive = armedCameraFgs
        monitoringController.updateCameraFgsState(armedCameraFgs)
    }

    private fun registerScreenReceiver() {
        if (screenReceiver != null) return
        val receiver = ScreenAndUnlockReceiver(
            deduplicator = EventDeduplicator(debounceWindowMillis = 1_200L),
            onEventCaptured = { eventType, timestamp ->
                serviceScope.launch {
                    when (eventType) {
                        EventType.DEVICE_UNLOCK -> {
                            unlockMonitoringCoordinator.handleDeviceUnlock(
                                timestampMillis = timestamp,
                                isCameraFgsEligible = isCameraFgsActive,
                            )
                        }
                        EventType.SCREEN_ON -> {
                            securityRepository.recordSecurityEvent(
                                SecurityEvent(
                                    title = "Screen Turned ON",
                                    description = "Android delivered ACTION_SCREEN_ON broadcast (screen wake only, not an unlock).",
                                    eventType = EventType.SCREEN_ON,
                                    detectionMethod = DetectionMethod.DETECTED,
                                    severity = EventSeverity.INFO,
                                    sourceModule = "ScreenAndUnlockReceiver",
                                    timestampMillis = timestamp,
                                )
                            )
                            runCatching {
                                networkBehaviorMonitorCoordinator.runSweepIfStale(60L * 60L * 1000L)
                            }
                            runCatching {
                                permissionMonitorCoordinator.evaluateAndLogChanges("ScreenOnSweep")
                            }
                        }
                        EventType.SCREEN_OFF -> {
                            securityRepository.recordSecurityEvent(
                                SecurityEvent(
                                    title = "Screen Turned OFF",
                                    description = "Android delivered ACTION_SCREEN_OFF broadcast.",
                                    eventType = EventType.SCREEN_OFF,
                                    detectionMethod = DetectionMethod.DETECTED,
                                    severity = EventSeverity.INFO,
                                    sourceModule = "ScreenAndUnlockReceiver",
                                    timestampMillis = timestamp,
                                )
                            )
                        }
                        EventType.CHARGER_DISCONNECTED -> {
                            val prefs = preferencesRepository.observePreferences().first()
                            if (prefs.chargerUnplugAlertEnabled) {
                                securityRepository.recordSecurityEvent(
                                    SecurityEvent(
                                        title = "Charger Unplugged While Armed",
                                        description = "Power source disconnected while PhoneShield Charger Unplug Guard was active.",
                                        eventType = EventType.CHARGER_DISCONNECTED,
                                        detectionMethod = DetectionMethod.DETECTED,
                                        severity = EventSeverity.HIGH,
                                        sourceModule = "ChargerGuardReceiver",
                                        timestampMillis = timestamp,
                                    )
                                )
                                antiTheftAlarmManager.startAlarm(
                                    reason = "Charger unplugged while Charger Unplug Guard was armed.",
                                )
                                if (prefs.notificationsEnabled) {
                                    notificationManager.postSecurityAlert(
                                        title = "Charger Disconnected",
                                        body = "PhoneShield detected power removal while Charger Unplug Guard was enabled.",
                                        includeStopAlarmAction = true,
                                    )
                                }
                            }
                        }
                        else -> Unit
                    }
                }
            },
        )

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
            addAction(Intent.ACTION_POWER_DISCONNECTED)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED,
        )
        screenReceiver = receiver
    }

    private fun registerPackageChangeReceiver() {
        if (packageChangeReceiver != null) return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                val action = intent.action ?: return
                if (action == Intent.ACTION_PACKAGE_ADDED ||
                    action == Intent.ACTION_PACKAGE_REPLACED ||
                    action == Intent.ACTION_PACKAGE_REMOVED
                ) {
                    serviceScope.launch {
                        runCatching {
                            permissionMonitorCoordinator.evaluateAndLogChanges(
                                triggerSource = "PackageBroadcast",
                                forceImmediate = true,
                            )
                        }
                    }
                }
            }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addDataScheme("package")
        }
        runCatching {
            ContextCompat.registerReceiver(
                this,
                receiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
            packageChangeReceiver = receiver
        }
    }

    private fun unregisterPackageChangeReceiver() {
        packageChangeReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        packageChangeReceiver = null
    }

    private fun registerNetworkEdrSensor() {
        if (networkCallback != null) return
        val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, capabilities: NetworkCapabilities) {
                if (capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)) {
                    val now = System.currentTimeMillis()
                    if (now - lastCaptivePortalAlertMillis < 60_000L) return
                    lastCaptivePortalAlertMillis = now
                    serviceScope.launch {
                        securityRepository.recordSecurityEvent(
                            SecurityEvent(
                                title = "EDR Alert: Captive Portal Detected",
                                description = "Device joined a captive portal network that intercepts traffic. Avoid sensitive logins or enable VPN.",
                                eventType = EventType.EDR_DETECTION,
                                detectionMethod = DetectionMethod.DETECTED,
                                severity = EventSeverity.HIGH,
                                sourceModule = "NetworkEdrSensor",
                                timestampMillis = now,
                            )
                        )
                        val prefs = preferencesRepository.observePreferences().first()
                        if (prefs.notificationsEnabled) {
                            notificationManager.postSecurityAlert(
                                title = "Captive Portal Wi-Fi Risk",
                                body = "Connected network intercepts traffic via captive portal. Enable VPN before signing in.",
                            )
                        }
                    }
                }
            }
        }
        runCatching {
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        }
    }

    private fun unregisterNetworkEdrSensor() {
        val cb = networkCallback ?: return
        val cm = getSystemService(CONNECTIVITY_SERVICE) as? ConnectivityManager
        runCatching { cm?.unregisterNetworkCallback(cb) }
        networkCallback = null
    }

    private fun stopMonitoringSession(reason: String) {
        antiTheftAlarmManager.stopAlarm()
        unregisterNetworkEdrSensor()
        unregisterPackageChangeReceiver()
        screenReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        screenReceiver = null
        isCameraFgsActive = false
        monitoringController.updateCameraFgsState(false)

        if (isMonitoringActive) {
            isMonitoringActive = false
            monitoringController.updateRunningState(false)
            val now = System.currentTimeMillis()
            serviceScope.launch {
                securityRepository.updateMonitoringStopped(now)
                securityRepository.recordSecurityEvent(
                    SecurityEvent(
                        title = "Device Monitoring Stopped",
                        description = reason,
                        eventType = EventType.MONITORING_STOPPED,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.INFO,
                        sourceModule = "PhoneShieldMonitoringService",
                        timestampMillis = now,
                    )
                )
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
    }

    override fun onDestroy() {
        if (isMonitoringActive) {
            stopMonitoringSession(reason = "Monitoring service destroyed by system or task removal")
        } else {
            unregisterNetworkEdrSensor()
            unregisterPackageChangeReceiver()
            screenReceiver?.let { runCatching { unregisterReceiver(it) } }
            screenReceiver = null
            isCameraFgsActive = false
            monitoringController.updateRunningState(false)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val ACTION_START_MONITORING = "com.padmakar.phonesehield.action.START_MONITORING"
        const val ACTION_STOP_MONITORING = "com.padmakar.phonesehield.action.STOP_MONITORING"
        const val ACTION_REFRESH_CAMERA_MODE = "com.padmakar.phonesehield.action.REFRESH_CAMERA_MODE"
        const val EXTRA_REQUEST_CAMERA_FGS = "extra_request_camera_fgs"
    }
}

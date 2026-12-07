package com.padmakar.phonesehield.data.local.datastore

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.padmakar.phonesehield.core.camera.FaceQualityMetadata
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.MultiFacePolicy
import com.padmakar.phonesehield.core.camera.OwnerFaceProfileCodec
import com.padmakar.phonesehield.core.camera.OwnerFaceTemplate
import com.padmakar.phonesehield.domain.model.SecurityPreferences
import com.padmakar.phonesehield.domain.model.ThemeMode
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class SecurityPreferencesDataSource @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val SUSPICIOUS_ALERTS_ENABLED = booleanPreferencesKey("suspicious_alerts_enabled")
        val NOTIFICATIONS_ENABLED = booleanPreferencesKey("notifications_enabled")
        val HIGH_CONTRAST_ALERTS = booleanPreferencesKey("high_contrast_alerts")
        val BIOMETRIC_LOCK_ENABLED = booleanPreferencesKey("biometric_lock_enabled")
        val INTRUDER_CAPTURE_CONSENT = booleanPreferencesKey("intruder_capture_consent")
        val UNLOCK_PHOTO_MONITORING_ENABLED = booleanPreferencesKey("unlock_photo_monitoring_enabled")
        val CAPTURE_COOLDOWN_SECONDS = intPreferencesKey("capture_cooldown_seconds")
        val FAILED_UNLOCK_THRESHOLD = intPreferencesKey("failed_unlock_threshold")
        val REPORT_RETENTION_DAYS = intPreferencesKey("report_retention_days")
        val AUTO_SIREN_ON_FAILED_AUTH = booleanPreferencesKey("auto_siren_on_failed_auth")
        val AUTO_SIREN_ON_STRANGER_DETECTED = booleanPreferencesKey("auto_siren_on_stranger_detected")
        val ANTI_TAMPER_COVER_OR_FLIP = booleanPreferencesKey("anti_tamper_cover_or_flip")
        val STRICT_OWNER_FACE_REQUIRED = booleanPreferencesKey("strict_owner_face_required")
        val CHARGER_UNPLUG_ALERT_ENABLED = booleanPreferencesKey("charger_unplug_alert_enabled")
        val IGNORE_STATIONARY_POWER_OFF_ENABLED = booleanPreferencesKey("ignore_stationary_power_off_enabled")
        val CHARGER_ARMED_WHILE_PLUGGED = booleanPreferencesKey("charger_armed_while_plugged")
        val SHUTDOWN_WHILE_CHARGING_AT_MILLIS = longPreferencesKey("shutdown_while_charging_at_millis")
        val PENDING_CHARGER_TAMPER_PHOTO_CAPTURE = booleanPreferencesKey("pending_charger_tamper_photo_capture")
        val TRUSTED_PACKAGES = stringSetPreferencesKey("trusted_packages")
        val LAST_NETWORK_SWEEP_MILLIS = longPreferencesKey("last_network_sweep_millis")
        val IGNORE_OWNER_UNLOCKS_ENABLED = booleanPreferencesKey("ignore_owner_unlocks_enabled")
        val OWNER_FACE_TEMPLATES_JSON = stringPreferencesKey("owner_face_templates_json")
        val OWNER_FACE_LAST_ENROLLED_AT_MILLIS = longPreferencesKey("owner_face_last_enrolled_at_millis")
        val LAST_FAILED_AUTH_AT_MILLIS = longPreferencesKey("last_failed_auth_at_millis")
        val OWNER_MATCH_THRESHOLD_PERCENT = intPreferencesKey("owner_match_threshold_percent")
        val MULTI_FACE_POLICY = stringPreferencesKey("multi_face_policy")
        val HAS_COMPLETED_WALKTHROUGH = booleanPreferencesKey("has_completed_walkthrough")
        val PERMISSION_GRANT_SNAPSHOT_JSON = stringPreferencesKey("permission_grant_snapshot_json")
        val LAST_SPOOFING_ALERT_SIGNATURE = stringPreferencesKey("last_spoofing_alert_signature")
    }

    val preferencesFlow: Flow<SecurityPreferences> = dataStore.data.map { prefs ->
        val themeName = prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name
        val themeMode = runCatching { ThemeMode.valueOf(themeName) }.getOrDefault(ThemeMode.DARK)
        val policyName = prefs[Keys.MULTI_FACE_POLICY] ?: MultiFacePolicy.OWNER_PRESENT_WINS.name
        val multiFacePolicy = runCatching { MultiFacePolicy.valueOf(policyName) }
            .getOrDefault(MultiFacePolicy.OWNER_PRESENT_WINS)
        SecurityPreferences(
            themeMode = themeMode,
            suspiciousAlertsEnabled = prefs[Keys.SUSPICIOUS_ALERTS_ENABLED] ?: true,
            notificationsEnabled = prefs[Keys.NOTIFICATIONS_ENABLED] ?: true,
            highContrastAlerts = prefs[Keys.HIGH_CONTRAST_ALERTS] ?: true,
            biometricLockEnabled = prefs[Keys.BIOMETRIC_LOCK_ENABLED] ?: false,
            intruderCaptureConsent = prefs[Keys.INTRUDER_CAPTURE_CONSENT] ?: false,
            unlockPhotoMonitoringEnabled = prefs[Keys.UNLOCK_PHOTO_MONITORING_ENABLED] ?: false,
            captureCooldownSeconds = prefs[Keys.CAPTURE_COOLDOWN_SECONDS] ?: 30,
            failedUnlockThreshold = prefs[Keys.FAILED_UNLOCK_THRESHOLD] ?: 3,
            reportRetentionDays = prefs[Keys.REPORT_RETENTION_DAYS] ?: 30,
            autoSirenOnFailedAuth = prefs[Keys.AUTO_SIREN_ON_FAILED_AUTH] ?: false,
            autoSirenOnStrangerDetected = prefs[Keys.AUTO_SIREN_ON_STRANGER_DETECTED] ?: true,
            antiTamperOnCoverOrFlipEnabled = prefs[Keys.ANTI_TAMPER_COVER_OR_FLIP] ?: true,
            strictOwnerFaceRequiredEnabled = prefs[Keys.STRICT_OWNER_FACE_REQUIRED] ?: false,
            chargerUnplugAlertEnabled = prefs[Keys.CHARGER_UNPLUG_ALERT_ENABLED] ?: false,
            ignoreStationaryPowerOffEnabled = prefs[Keys.IGNORE_STATIONARY_POWER_OFF_ENABLED] ?: true,
            chargerArmedWhilePlugged = prefs[Keys.CHARGER_ARMED_WHILE_PLUGGED] ?: false,
            shutdownWhileChargingAtMillis = prefs[Keys.SHUTDOWN_WHILE_CHARGING_AT_MILLIS] ?: 0L,
            pendingChargerTamperPhotoCapture = prefs[Keys.PENDING_CHARGER_TAMPER_PHOTO_CAPTURE] ?: false,
            trustedPackages = prefs[Keys.TRUSTED_PACKAGES] ?: emptySet(),
            lastNetworkSweepMillis = prefs[Keys.LAST_NETWORK_SWEEP_MILLIS],
            ignoreOwnerUnlocksEnabled = prefs[Keys.IGNORE_OWNER_UNLOCKS_ENABLED] ?: true,
            ownerFaceTemplatesJson = prefs[Keys.OWNER_FACE_TEMPLATES_JSON] ?: "",
            ownerFaceLastEnrolledAtMillis = prefs[Keys.OWNER_FACE_LAST_ENROLLED_AT_MILLIS],
            lastFailedAuthAtMillis = prefs[Keys.LAST_FAILED_AUTH_AT_MILLIS],
            ownerMatchThresholdPercent = (prefs[Keys.OWNER_MATCH_THRESHOLD_PERCENT] ?: 65).coerceIn(50, 90),
            multiFacePolicy = multiFacePolicy,
            hasCompletedWalkthrough = prefs[Keys.HAS_COMPLETED_WALKTHROUGH] ?: false,
            permissionGrantSnapshotJson = prefs[Keys.PERMISSION_GRANT_SNAPSHOT_JSON] ?: "",
            lastSpoofingAlertSignature = prefs[Keys.LAST_SPOOFING_ALERT_SIGNATURE] ?: "",
        )
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        dataStore.edit { it[Keys.THEME_MODE] = themeMode.name }
    }

    suspend fun setSuspiciousAlertsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.SUSPICIOUS_ALERTS_ENABLED] = enabled }
    }

    suspend fun setNotificationsEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.NOTIFICATIONS_ENABLED] = enabled }
    }

    suspend fun setHighContrastAlerts(enabled: Boolean) {
        dataStore.edit { it[Keys.HIGH_CONTRAST_ALERTS] = enabled }
    }

    suspend fun setBiometricLockEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.BIOMETRIC_LOCK_ENABLED] = enabled }
    }

    suspend fun setIntruderCaptureConsent(granted: Boolean) {
        dataStore.edit { it[Keys.INTRUDER_CAPTURE_CONSENT] = granted }
    }

    suspend fun setUnlockPhotoMonitoringEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.UNLOCK_PHOTO_MONITORING_ENABLED] = enabled }
    }

    suspend fun setCaptureCooldownSeconds(seconds: Int) {
        dataStore.edit { it[Keys.CAPTURE_COOLDOWN_SECONDS] = seconds.coerceIn(5, 3600) }
    }

    suspend fun setFailedUnlockThreshold(threshold: Int) {
        dataStore.edit { it[Keys.FAILED_UNLOCK_THRESHOLD] = threshold.coerceIn(1, 10) }
    }

    suspend fun setReportRetentionDays(days: Int) {
        dataStore.edit { it[Keys.REPORT_RETENTION_DAYS] = days.coerceIn(7, 365) }
    }

    suspend fun setAutoSirenOnFailedAuth(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_SIREN_ON_FAILED_AUTH] = enabled }
    }

    suspend fun setAutoSirenOnStrangerDetected(enabled: Boolean) {
        dataStore.edit { it[Keys.AUTO_SIREN_ON_STRANGER_DETECTED] = enabled }
    }

    suspend fun setAntiTamperOnCoverOrFlipEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ANTI_TAMPER_COVER_OR_FLIP] = enabled }
    }

    suspend fun setStrictOwnerFaceRequiredEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.STRICT_OWNER_FACE_REQUIRED] = enabled }
    }

    suspend fun setChargerUnplugAlertEnabled(enabled: Boolean) {
        dataStore.edit {
            it[Keys.CHARGER_UNPLUG_ALERT_ENABLED] = enabled
            if (!enabled) {
                it[Keys.CHARGER_ARMED_WHILE_PLUGGED] = false
                it[Keys.SHUTDOWN_WHILE_CHARGING_AT_MILLIS] = 0L
                it[Keys.PENDING_CHARGER_TAMPER_PHOTO_CAPTURE] = false
            }
        }
    }

    suspend fun setIgnoreStationaryPowerOffEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.IGNORE_STATIONARY_POWER_OFF_ENABLED] = enabled }
    }

    suspend fun setChargerPowerSnapshot(
        armedWhilePlugged: Boolean,
        shutdownWhileChargingAtMillis: Long,
        pendingTamperPhotoCapture: Boolean,
    ) {
        dataStore.edit {
            it[Keys.CHARGER_ARMED_WHILE_PLUGGED] = armedWhilePlugged
            it[Keys.SHUTDOWN_WHILE_CHARGING_AT_MILLIS] = shutdownWhileChargingAtMillis
            it[Keys.PENDING_CHARGER_TAMPER_PHOTO_CAPTURE] = pendingTamperPhotoCapture
        }
    }

    suspend fun setPackageTrusted(packageName: String, trusted: Boolean) {
        dataStore.edit { prefs ->
            val current = prefs[Keys.TRUSTED_PACKAGES] ?: emptySet()
            prefs[Keys.TRUSTED_PACKAGES] = if (trusted) {
                current + packageName
            } else {
                current - packageName
            }
        }
    }

    suspend fun setLastNetworkSweepMillis(timestampMillis: Long) {
        dataStore.edit { it[Keys.LAST_NETWORK_SWEEP_MILLIS] = timestampMillis }
    }

    suspend fun setIgnoreOwnerUnlocksEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.IGNORE_OWNER_UNLOCKS_ENABLED] = enabled }
    }

    suspend fun addOwnerFaceTemplate(template: OwnerFaceTemplate) {
        dataStore.edit { prefs ->
            val current = OwnerFaceProfileCodec.decode(prefs[Keys.OWNER_FACE_TEMPLATES_JSON] ?: "")
            if (FaceSignatureMatcher.findNearDuplicateTemplate(template, current) != null) {
                return@edit
            }
            val stepKey = template.qualityMetadata?.angleStepKey.orEmpty()
            val deduplicated = if (stepKey.isNotBlank()) {
                current.filterNot { it.qualityMetadata?.angleStepKey == stepKey }
            } else {
                current
            }
            val combined = (deduplicated + template).toMutableList()
            while (combined.size > MAX_OWNER_FACE_TEMPLATES) {
                val dropIdx = combined.indexOfFirst {
                    val k = it.qualityMetadata?.angleStepKey
                    k != "front" && k != stepKey
                }.takeIf { it >= 0 } ?: 0
                combined.removeAt(dropIdx)
            }
            val updated = combined
                .mapIndexed { idx, item ->
                    val existingMeta = item.qualityMetadata ?: FaceQualityMetadata()
                    item.copy(qualityMetadata = existingMeta.copy(templateIndex = idx))
                }
            prefs[Keys.OWNER_FACE_TEMPLATES_JSON] = OwnerFaceProfileCodec.encode(updated)
            prefs[Keys.OWNER_FACE_LAST_ENROLLED_AT_MILLIS] = template.enrolledAtMillis
        }
    }

    suspend fun removeOwnerFaceTemplate(templateId: String) {
        dataStore.edit { prefs ->
            val current = OwnerFaceProfileCodec.decode(prefs[Keys.OWNER_FACE_TEMPLATES_JSON] ?: "")
            val updated = current.filterNot { it.id == templateId }
                .mapIndexed { idx, item ->
                    val existingMeta = item.qualityMetadata ?: FaceQualityMetadata()
                    item.copy(qualityMetadata = existingMeta.copy(templateIndex = idx))
                }
            if (updated.isEmpty()) {
                prefs.remove(Keys.OWNER_FACE_TEMPLATES_JSON)
                prefs.remove(Keys.OWNER_FACE_LAST_ENROLLED_AT_MILLIS)
            } else {
                prefs[Keys.OWNER_FACE_TEMPLATES_JSON] = OwnerFaceProfileCodec.encode(updated)
                prefs[Keys.OWNER_FACE_LAST_ENROLLED_AT_MILLIS] = updated.maxOf { it.enrolledAtMillis }
            }
        }
    }

    suspend fun clearOwnerFaceTemplates() {
        dataStore.edit { prefs ->
            prefs.remove(Keys.OWNER_FACE_TEMPLATES_JSON)
            prefs.remove(Keys.OWNER_FACE_LAST_ENROLLED_AT_MILLIS)
        }
    }

    suspend fun setLastFailedAuthAtMillis(timestampMillis: Long) {
        dataStore.edit { it[Keys.LAST_FAILED_AUTH_AT_MILLIS] = timestampMillis }
    }

    suspend fun setOwnerMatchThresholdPercent(percent: Int) {
        dataStore.edit { it[Keys.OWNER_MATCH_THRESHOLD_PERCENT] = percent.coerceIn(50, 90) }
    }

    suspend fun setMultiFacePolicy(policy: MultiFacePolicy) {
        dataStore.edit { it[Keys.MULTI_FACE_POLICY] = policy.name }
    }

    suspend fun setHasCompletedWalkthrough(completed: Boolean) {
        dataStore.edit { it[Keys.HAS_COMPLETED_WALKTHROUGH] = completed }
    }

    suspend fun setPermissionMonitorState(snapshotJson: String, spoofingAlertSignature: String) {
        dataStore.edit { prefs ->
            prefs[Keys.PERMISSION_GRANT_SNAPSHOT_JSON] = snapshotJson
            prefs[Keys.LAST_SPOOFING_ALERT_SIGNATURE] = spoofingAlertSignature
        }
    }

    suspend fun resetAllPreferences() {
        dataStore.edit { it.clear() }
    }

    companion object {
        const val MAX_OWNER_FACE_TEMPLATES = 5
    }
}

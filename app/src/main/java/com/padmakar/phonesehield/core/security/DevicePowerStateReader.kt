package com.padmakar.phonesehield.core.security

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Reads live device charging status via Android's sticky BATTERY_CHANGED broadcast.
 */
@Singleton
class DevicePowerStateReader @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    fun isChargerConnected(): Boolean = runCatching {
        val batteryStatus = context.registerReceiver(
            null,
            IntentFilter(Intent.ACTION_BATTERY_CHANGED),
        )
        val plugged = batteryStatus?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        plugged != 0
    }.getOrDefault(false)
}

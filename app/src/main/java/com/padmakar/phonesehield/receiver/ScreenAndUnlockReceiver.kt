package com.padmakar.phonesehield.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.padmakar.phonesehield.domain.model.EventType

import java.util.EnumMap

class EventDeduplicator(
    private val debounceWindowMillis: Long = 800L,
) {
    private val lastTimestamps = EnumMap<EventType, Long>(EventType::class.java)

    @Synchronized
    fun shouldRecord(eventType: EventType, timestampMillis: Long): Boolean {
        val previousTimestamp = lastTimestamps[eventType]
        val isDuplicate = previousTimestamp != null &&
            (timestampMillis - previousTimestamp) in 0L..debounceWindowMillis
        if (isDuplicate) return false
        lastTimestamps[eventType] = timestampMillis
        return true
    }
}

class ScreenAndUnlockReceiver(
    private val deduplicator: EventDeduplicator = EventDeduplicator(),
    private val onSystemAction: (String, Long) -> Unit = { _, _ -> },
    private val onEventCaptured: (EventType, Long) -> Unit,
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val now = System.currentTimeMillis()
        if (action == Intent.ACTION_POWER_CONNECTED || action == Intent.ACTION_SHUTDOWN) {
            onSystemAction(action, now)
            return
        }
        val eventType = when (action) {
            Intent.ACTION_SCREEN_ON -> EventType.SCREEN_ON
            Intent.ACTION_SCREEN_OFF -> EventType.SCREEN_OFF
            Intent.ACTION_USER_PRESENT -> EventType.DEVICE_UNLOCK
            Intent.ACTION_POWER_DISCONNECTED -> EventType.CHARGER_DISCONNECTED
            else -> return
        }
        if (deduplicator.shouldRecord(eventType, now)) {
            onEventCaptured(eventType, now)
        }
    }
}

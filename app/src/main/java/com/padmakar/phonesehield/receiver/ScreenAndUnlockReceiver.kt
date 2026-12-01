package com.padmakar.phonesehield.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.padmakar.phonesehield.domain.model.EventType

class EventDeduplicator(
    private val debounceWindowMillis: Long = 800L,
) {
    private var lastEventType: EventType? = null
    private var lastTimestampMillis: Long = 0L

    @Synchronized
    fun shouldRecord(eventType: EventType, timestampMillis: Long): Boolean {
        val isDuplicate = lastEventType == eventType &&
            (timestampMillis - lastTimestampMillis) in 0L..debounceWindowMillis
        if (isDuplicate) return false
        lastEventType = eventType
        lastTimestampMillis = timestampMillis
        return true
    }
}

class ScreenAndUnlockReceiver(
    private val deduplicator: EventDeduplicator = EventDeduplicator(),
    private val onEventCaptured: (EventType, Long) -> Unit,
) : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        val action = intent?.action ?: return
        val eventType = when (action) {
            Intent.ACTION_SCREEN_ON -> EventType.SCREEN_ON
            Intent.ACTION_SCREEN_OFF -> EventType.SCREEN_OFF
            Intent.ACTION_USER_PRESENT -> EventType.DEVICE_UNLOCK
            else -> return
        }
        val now = System.currentTimeMillis()
        if (deduplicator.shouldRecord(eventType, now)) {
            onEventCaptured(eventType, now)
        }
    }
}

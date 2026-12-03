package com.padmakar.phonesehield.data.local

import androidx.room.TypeConverter
import com.padmakar.phonesehield.domain.model.AppExecutionState
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.TrafficDirection

class SecurityTypeConverters {
    @TypeConverter
    fun fromEventType(eventType: EventType): String = eventType.name

    @TypeConverter
    fun toEventType(value: String): EventType =
        runCatching { EventType.valueOf(value) }.getOrDefault(EventType.SCREEN_ON)

    @TypeConverter
    fun fromDetectionMethod(method: DetectionMethod): String = method.name

    @TypeConverter
    fun toDetectionMethod(value: String): DetectionMethod =
        runCatching { DetectionMethod.valueOf(value) }.getOrDefault(DetectionMethod.DETECTED)

    @TypeConverter
    fun fromSeverity(severity: EventSeverity): String = severity.name

    @TypeConverter
    fun toSeverity(value: String): EventSeverity =
        runCatching { EventSeverity.valueOf(value) }.getOrDefault(EventSeverity.INFO)

    @TypeConverter
    fun fromCaptureStatus(status: CaptureStatus?): String? = status?.name

    @TypeConverter
    fun toCaptureStatus(value: String?): CaptureStatus? =
        value?.let { runCatching { CaptureStatus.valueOf(it) }.getOrNull() }

    @TypeConverter
    fun fromAppExecutionState(state: AppExecutionState): String = state.name

    @TypeConverter
    fun toAppExecutionState(value: String): AppExecutionState =
        runCatching { AppExecutionState.valueOf(value) }.getOrDefault(AppExecutionState.BACKGROUND)

    @TypeConverter
    fun fromTrafficDirection(direction: TrafficDirection): String = direction.name

    @TypeConverter
    fun toTrafficDirection(value: String): TrafficDirection =
        runCatching { TrafficDirection.valueOf(value) }.getOrDefault(TrafficDirection.OUTBOUND)
}

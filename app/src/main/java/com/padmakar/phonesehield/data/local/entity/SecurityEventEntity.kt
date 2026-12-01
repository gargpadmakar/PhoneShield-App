package com.padmakar.phonesehield.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType

@Entity(
    tableName = "security_events",
    indices = [
        Index(value = ["timestampMillis"]),
        Index(value = ["eventType"]),
    ],
)
data class SecurityEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val description: String,
    val eventType: EventType,
    val detectionMethod: DetectionMethod = DetectionMethod.DETECTED,
    val severity: EventSeverity,
    val sourceModule: String,
    val timestampMillis: Long,
    val relatedPhotoId: Long? = null,
    val captureStatus: CaptureStatus? = null,
    val captureFailureReason: String? = null,
    val photoPath: String? = null,
    val metadataNote: String? = null,
    val isAcknowledged: Boolean = false,
)

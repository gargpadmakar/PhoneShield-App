package com.padmakar.phonesehield.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "intruder_photos",
    indices = [Index(value = ["timestampMillis"])],
)
data class IntruderPhotoEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val eventId: Long? = null,
    val filePath: String,
    val triggerReason: String,
    val failedAttemptsCount: Int,
    val capturedWithConsent: Boolean,
    val timestampMillis: Long,
    val isReviewed: Boolean = false,
)

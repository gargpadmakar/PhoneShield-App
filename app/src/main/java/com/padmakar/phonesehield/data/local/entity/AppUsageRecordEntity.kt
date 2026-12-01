package com.padmakar.phonesehield.data.local.entity

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "app_usage_records",
    indices = [
        Index(value = ["bucketDateEpochDay"]),
        Index(value = ["packageName", "bucketDateEpochDay"], unique = true),
    ],
)
data class AppUsageRecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val packageName: String,
    val appName: String,
    val usageDurationMillis: Long,
    val lastTimeUsedMillis: Long,
    val bucketDateEpochDay: Long,
    val syncedAtMillis: Long,
)

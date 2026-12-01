package com.padmakar.phonesehield.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "security_reports")
data class SecurityReportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    val title: String,
    val totalEventsCount: Int,
    val suspiciousEventsCount: Int,
    val intruderCapturesCount: Int,
    val postureLabel: String,
    val generatedAtMillis: Long,
)

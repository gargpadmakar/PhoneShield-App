package com.padmakar.phonesehield.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.padmakar.phonesehield.data.local.entity.SecurityReportEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SecurityReportDao {
    @Query("SELECT * FROM security_reports ORDER BY generatedAtMillis DESC")
    fun observeAllReports(): Flow<List<SecurityReportEntity>>

    @Query("SELECT COUNT(*) FROM security_reports")
    fun observeTotalReportsCount(): Flow<Int>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertReport(report: SecurityReportEntity): Long

    @Query("DELETE FROM security_reports")
    suspend fun clearAllReports()
}

package com.padmakar.phonesehield.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.padmakar.phonesehield.data.local.entity.SecurityEventEntity
import com.padmakar.phonesehield.domain.model.EventType
import kotlinx.coroutines.flow.Flow

@Dao
interface SecurityEventDao {
    @Query("SELECT * FROM security_events ORDER BY timestampMillis DESC LIMIT :limit")
    fun observeRecentEvents(limit: Int): Flow<List<SecurityEventEntity>>

    @Query(
        """
        SELECT * FROM security_events
        WHERE (:eventType IS NULL OR eventType = :eventType)
          AND timestampMillis >= :sinceMillis
          AND (
            :query = ''
            OR title LIKE '%' || :query || '%'
            OR description LIKE '%' || :query || '%'
            OR sourceModule LIKE '%' || :query || '%'
          )
        ORDER BY
          CASE WHEN :newestFirst = 1 THEN timestampMillis END DESC,
          CASE WHEN :newestFirst = 0 THEN timestampMillis END ASC
        """
    )
    fun observeFilteredEvents(
        eventType: EventType?,
        query: String,
        sinceMillis: Long,
        newestFirst: Boolean,
    ): Flow<List<SecurityEventEntity>>

    @Query("SELECT * FROM security_events WHERE timestampMillis >= :sinceMillis ORDER BY timestampMillis DESC")
    fun observeEventsSince(sinceMillis: Long): Flow<List<SecurityEventEntity>>

    @Query("SELECT * FROM security_events WHERE id = :eventId")
    fun observeEventById(eventId: Long): Flow<SecurityEventEntity?>

    @Query("SELECT COUNT(*) FROM security_events")
    fun observeTotalEventsCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM security_events WHERE eventType = 'FAILED_AUTH'")
    fun observeFailedAuthCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM security_events WHERE eventType = 'DEVICE_UNLOCK'")
    fun observeUnlockCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM security_events WHERE eventType = 'SCREEN_ON'")
    fun observeScreenOnCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM security_events WHERE eventType = 'SCREEN_OFF'")
    fun observeScreenOffCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM security_events
        WHERE eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE')
           OR severity IN ('HIGH', 'CRITICAL')
        """
    )
    fun observeSuspiciousEventsCount(): Flow<Int>

    @Query(
        """
        SELECT * FROM security_events
        WHERE eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE')
           OR severity IN ('HIGH', 'CRITICAL')
        ORDER BY timestampMillis DESC
        LIMIT 1
        """
    )
    fun observeLatestSuspiciousEvent(): Flow<SecurityEventEntity?>

    @Query("SELECT MAX(timestampMillis) FROM security_events")
    fun observeLatestEventTimestamp(): Flow<Long?>

    @Query("SELECT COUNT(*) FROM security_events")
    suspend fun getTotalEventsCount(): Int

    @Query(
        """
        SELECT COUNT(*) FROM security_events
        WHERE eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE')
           OR severity IN ('HIGH', 'CRITICAL')
        """
    )
    suspend fun getSuspiciousEventsCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: SecurityEventEntity): Long

    @Query("UPDATE security_events SET relatedPhotoId = :photoId WHERE id = :eventId")
    suspend fun updateRelatedPhotoId(eventId: Long, photoId: Long)

    @Query("UPDATE security_events SET isAcknowledged = 1 WHERE id = :eventId")
    suspend fun acknowledgeEvent(eventId: Long)

    @Query("DELETE FROM security_events WHERE timestampMillis < :cutoffMillis")
    suspend fun deleteEventsOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM security_events")
    suspend fun clearAllEvents()
}

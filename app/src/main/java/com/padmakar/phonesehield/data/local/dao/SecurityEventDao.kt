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
        LIMIT :limit
        """
    )
    fun observeFilteredEventsPaged(
        eventType: EventType?,
        query: String,
        sinceMillis: Long,
        newestFirst: Boolean,
        limit: Int,
    ): Flow<List<SecurityEventEntity>>

    @Query(
        """
        SELECT COUNT(*) FROM security_events
        WHERE (:eventType IS NULL OR eventType = :eventType)
          AND timestampMillis >= :sinceMillis
          AND (
            :query = ''
            OR title LIKE '%' || :query || '%'
            OR description LIKE '%' || :query || '%'
            OR sourceModule LIKE '%' || :query || '%'
          )
        """
    )
    fun observeFilteredEventsCount(
        eventType: EventType?,
        query: String,
        sinceMillis: Long,
    ): Flow<Int>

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

    @Query("SELECT COUNT(*) FROM security_events WHERE eventType = 'DEVICE_UNLOCK' AND timestampMillis >= :sinceMillis")
    fun observeUnlockCountSince(sinceMillis: Long): Flow<Int>

    @Query("SELECT COUNT(*) FROM security_events WHERE eventType = 'SCREEN_ON'")
    fun observeScreenOnCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM security_events WHERE eventType = 'SCREEN_OFF'")
    fun observeScreenOffCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM security_events
        WHERE eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE', 'CHARGER_DISCONNECTED')
           OR severity IN ('HIGH', 'CRITICAL')
        """
    )
    fun observeSuspiciousEventsCount(): Flow<Int>

    @Query(
        """
        SELECT COUNT(*) FROM security_events
        WHERE isAcknowledged = 0
          AND (
            eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE', 'CHARGER_DISCONNECTED')
            OR severity IN ('HIGH', 'CRITICAL')
          )
        """
    )
    fun observeUnacknowledgedSuspiciousEventsCount(): Flow<Int>

    @Query(
        """
        SELECT * FROM security_events
        WHERE eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE', 'CHARGER_DISCONNECTED')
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

    @Query("SELECT COUNT(*) FROM security_events WHERE timestampMillis >= :sinceMillis")
    suspend fun getTotalEventsCountSince(sinceMillis: Long): Int

    @Query("SELECT COUNT(*) FROM security_events WHERE eventType = :eventType AND timestampMillis >= :sinceMillis")
    suspend fun getCountByTypeSince(eventType: EventType, sinceMillis: Long): Int

    @Query(
        """
        SELECT COUNT(*) FROM security_events
        WHERE eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE', 'CHARGER_DISCONNECTED')
           OR severity IN ('HIGH', 'CRITICAL')
        """
    )
    suspend fun getSuspiciousEventsCount(): Int

    @Query(
        """
        SELECT COUNT(*) FROM security_events
        WHERE timestampMillis >= :sinceMillis
          AND (
            eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE', 'CHARGER_DISCONNECTED')
            OR severity IN ('HIGH', 'CRITICAL')
          )
        """
    )
    suspend fun getSuspiciousEventsCountSince(sinceMillis: Long): Int

    @Query(
        """
        SELECT * FROM security_events
        WHERE eventType IN ('DEVICE_UNLOCK', 'INTRUDER_CAPTURE', 'OWNER_VERIFIED_WITH_OTHERS')
           OR (eventType IN ('FAILED_AUTH', 'CHARGER_DISCONNECTED') AND (relatedPhotoId IS NOT NULL OR captureStatus IS NOT NULL))
        ORDER BY timestampMillis DESC
        """
    )
    fun observeUnlockAndCaptureEvents(): Flow<List<SecurityEventEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertEvent(event: SecurityEventEntity): Long

    @Query(
        """
        UPDATE security_events
        SET relatedPhotoId = :photoId,
            photoPath = :photoPath,
            captureStatus = 'CAPTURED',
            captureFailureReason = NULL
        WHERE id = :eventId
        """
    )
    suspend fun updatePhotoAssociation(eventId: Long, photoId: Long, photoPath: String)

    @Query(
        """
        UPDATE security_events
        SET relatedPhotoId = NULL,
            photoPath = NULL,
            captureStatus = 'PHOTO_UNAVAILABLE',
            captureFailureReason = :reason
        WHERE relatedPhotoId = :photoId
        """
    )
    suspend fun clearPhotoReferenceByPhotoId(photoId: Long, reason: String)

    @Query(
        """
        UPDATE security_events
        SET relatedPhotoId = NULL,
            photoPath = NULL,
            captureStatus = CASE
                WHEN captureStatus = 'CAPTURED' THEN 'PHOTO_UNAVAILABLE'
                ELSE captureStatus
            END,
            captureFailureReason = CASE
                WHEN relatedPhotoId IS NOT NULL OR photoPath IS NOT NULL THEN :reason
                ELSE captureFailureReason
            END
        WHERE relatedPhotoId IS NOT NULL OR photoPath IS NOT NULL
        """
    )
    suspend fun clearAllPhotoReferences(reason: String)

    @Query("UPDATE security_events SET isAcknowledged = 1 WHERE id = :eventId")
    suspend fun acknowledgeEvent(eventId: Long)

    @Query(
        """
        UPDATE security_events
        SET isAcknowledged = 1
        WHERE isAcknowledged = 0
          AND (
            eventType IN ('FAILED_AUTH', 'INTRUDER_CAPTURE', 'CHARGER_DISCONNECTED')
            OR severity IN ('HIGH', 'CRITICAL')
          )
        """
    )
    suspend fun acknowledgeAllSuspiciousEvents()

    @Query("DELETE FROM security_events WHERE timestampMillis < :cutoffMillis")
    suspend fun deleteEventsOlderThan(cutoffMillis: Long): Int

    @Query("DELETE FROM security_events")
    suspend fun clearAllEvents()
}

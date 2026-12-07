package com.padmakar.phonesehield.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.padmakar.phonesehield.data.local.dao.AppUsageRecordDao
import com.padmakar.phonesehield.data.local.dao.FaceClusteringDao
import com.padmakar.phonesehield.data.local.dao.IntruderPhotoDao
import com.padmakar.phonesehield.data.local.dao.MonitoringConfigurationDao
import com.padmakar.phonesehield.data.local.dao.NetworkTelemetryDao
import com.padmakar.phonesehield.data.local.dao.SecurityEventDao
import com.padmakar.phonesehield.data.local.dao.SecurityReportDao
import com.padmakar.phonesehield.data.local.entity.AppNetworkBaselineEntity
import com.padmakar.phonesehield.data.local.entity.AppUsageRecordEntity
import com.padmakar.phonesehield.data.local.entity.FaceEmbeddingEntity
import com.padmakar.phonesehield.data.local.entity.IntruderPhotoEntity
import com.padmakar.phonesehield.data.local.entity.MonitoringConfigurationEntity
import com.padmakar.phonesehield.data.local.entity.NetworkAnomalyEntity
import com.padmakar.phonesehield.data.local.entity.NetworkDataSampleEntity
import com.padmakar.phonesehield.data.local.entity.RecognizedPersonEntity
import com.padmakar.phonesehield.data.local.entity.SecurityEventEntity
import com.padmakar.phonesehield.data.local.entity.SecurityReportEntity

@Database(
    entities = [
        SecurityEventEntity::class,
        IntruderPhotoEntity::class,
        AppUsageRecordEntity::class,
        MonitoringConfigurationEntity::class,
        SecurityReportEntity::class,
        AppNetworkBaselineEntity::class,
        NetworkDataSampleEntity::class,
        NetworkAnomalyEntity::class,
        RecognizedPersonEntity::class,
        FaceEmbeddingEntity::class,
    ],
    version = 7,
    exportSchema = false,
)
@TypeConverters(SecurityTypeConverters::class)
abstract class PhoneShieldDatabase : RoomDatabase() {
    abstract fun securityEventDao(): SecurityEventDao
    abstract fun intruderPhotoDao(): IntruderPhotoDao
    abstract fun appUsageRecordDao(): AppUsageRecordDao
    abstract fun monitoringConfigurationDao(): MonitoringConfigurationDao
    abstract fun securityReportDao(): SecurityReportDao
    abstract fun networkTelemetryDao(): NetworkTelemetryDao
    abstract fun faceClusteringDao(): FaceClusteringDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `security_events_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `title` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `eventType` TEXT NOT NULL,
                        `detectionMethod` TEXT NOT NULL,
                        `severity` TEXT NOT NULL,
                        `sourceModule` TEXT NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `relatedPhotoId` INTEGER,
                        `metadataNote` TEXT,
                        `isAcknowledged` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO `security_events_new` (
                        `id`, `title`, `description`, `eventType`, `detectionMethod`,
                        `severity`, `sourceModule`, `timestampMillis`, `relatedPhotoId`,
                        `metadataNote`, `isAcknowledged`
                    )
                    SELECT
                        `id`,
                        `title`,
                        `description`,
                        CASE
                            WHEN `category` = 'SUSPICIOUS' THEN 'FAILED_AUTH'
                            WHEN `category` = 'AUTH_ATTEMPT' THEN 'DEVICE_UNLOCK'
                            ELSE 'MONITORING_STARTED'
                        END,
                        'DETECTED',
                        `severity`,
                        `sourceModule`,
                        `timestampMillis`,
                        NULL,
                        NULL,
                        `isAcknowledged`
                    FROM `security_events`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `security_events`")
                db.execSQL("ALTER TABLE `security_events_new` RENAME TO `security_events`")
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_security_events_timestampMillis` ON `security_events` (`timestampMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_security_events_eventType` ON `security_events` (`eventType`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `intruder_photos` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `eventId` INTEGER,
                        `filePath` TEXT NOT NULL,
                        `triggerReason` TEXT NOT NULL,
                        `failedAttemptsCount` INTEGER NOT NULL,
                        `capturedWithConsent` INTEGER NOT NULL,
                        `timestampMillis` INTEGER NOT NULL,
                        `isReviewed` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_intruder_photos_timestampMillis` ON `intruder_photos` (`timestampMillis`)"
                )
                db.execSQL("DROP TABLE IF EXISTS `intruder_captures`")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_usage_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `usageDurationMillis` INTEGER NOT NULL,
                        `lastTimeUsedMillis` INTEGER NOT NULL,
                        `bucketDateEpochDay` INTEGER NOT NULL,
                        `syncedAtMillis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_app_usage_records_bucketDateEpochDay` ON `app_usage_records` (`bucketDateEpochDay`)"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_app_usage_records_packageName_bucketDateEpochDay` ON `app_usage_records` (`packageName`, `bucketDateEpochDay`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `monitoring_configuration` (
                        `id` INTEGER NOT NULL,
                        `isMonitoringEnabled` INTEGER NOT NULL,
                        `monitoringStartedAtMillis` INTEGER,
                        `totalAccumulatedMonitoringMillis` INTEGER NOT NULL,
                        `lastStoppedAtMillis` INTEGER,
                        `intruderConsentGranted` INTEGER NOT NULL,
                        `retentionDays` INTEGER NOT NULL,
                        `updatedAtMillis` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `security_events` ADD COLUMN `captureStatus` TEXT")
                db.execSQL("ALTER TABLE `security_events` ADD COLUMN `captureFailureReason` TEXT")
                db.execSQL("ALTER TABLE `security_events` ADD COLUMN `photoPath` TEXT")
                db.execSQL(
                    """
                    UPDATE `security_events`
                    SET `captureStatus` = 'CAPTURED',
                        `photoPath` = (
                            SELECT `filePath`
                            FROM `intruder_photos`
                            WHERE `intruder_photos`.`id` = `security_events`.`relatedPhotoId`
                        )
                    WHERE `relatedPhotoId` IS NOT NULL
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `periodLabel` TEXT NOT NULL DEFAULT 'Daily'")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `periodStartMillis` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `unlockCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `failedAuthCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `screenOnCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `screenOffCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `appUsageCount` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `monitoringDurationMillis` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `summaryNotes` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `security_reports` ADD COLUMN `isAutoGenerated` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `app_network_baselines` (
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `uid` INTEGER NOT NULL,
                        `isSystemApp` INTEGER NOT NULL,
                        `firstObservedMillis` INTEGER NOT NULL,
                        `lastObservedMillis` INTEGER NOT NULL,
                        `lastWindowEndMillis` INTEGER NOT NULL,
                        `lastDayEpoch` INTEGER NOT NULL,
                        `distinctDaysCount` INTEGER NOT NULL,
                        `sampleCount` INTEGER NOT NULL,
                        `meanBackgroundTxBytes` REAL NOT NULL,
                        `m2BackgroundTxBytes` REAL NOT NULL,
                        `maxBackgroundTxBytes` INTEGER NOT NULL,
                        `meanKilledTxBytes` REAL NOT NULL,
                        `m2KilledTxBytes` REAL NOT NULL,
                        `maxKilledTxBytes` INTEGER NOT NULL,
                        `lastForegroundTxBytes` INTEGER NOT NULL,
                        `lastBackgroundTxBytes` INTEGER NOT NULL,
                        `lastKilledTxBytes` INTEGER NOT NULL,
                        `lastRxBytes` INTEGER NOT NULL,
                        `totalLearnedTxBytes` INTEGER NOT NULL,
                        `isAllowlisted` INTEGER NOT NULL,
                        PRIMARY KEY(`packageName`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_app_network_baselines_lastObservedMillis` ON `app_network_baselines` (`lastObservedMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_app_network_baselines_distinctDaysCount` ON `app_network_baselines` (`distinctDaysCount`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `network_data_samples` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `windowStartMillis` INTEGER NOT NULL,
                        `windowEndMillis` INTEGER NOT NULL,
                        `foregroundTxBytes` INTEGER NOT NULL,
                        `backgroundTxBytes` INTEGER NOT NULL,
                        `killedStateTxBytes` INTEGER NOT NULL,
                        `totalRxBytes` INTEGER NOT NULL,
                        `wifiTxBytes` INTEGER NOT NULL,
                        `mobileTxBytes` INTEGER NOT NULL,
                        `dominantState` TEXT NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_network_data_samples_packageName_windowEndMillis` ON `network_data_samples` (`packageName`, `windowEndMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_network_data_samples_windowEndMillis` ON `network_data_samples` (`windowEndMillis`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `network_anomalies` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `appName` TEXT NOT NULL,
                        `detectedAtMillis` INTEGER NOT NULL,
                        `windowStartMillis` INTEGER NOT NULL,
                        `windowEndMillis` INTEGER NOT NULL,
                        `stateAtTransmission` TEXT NOT NULL,
                        `observedTxBytes` INTEGER NOT NULL,
                        `baselineMeanTxBytes` INTEGER NOT NULL,
                        `baselineMaxTxBytes` INTEGER NOT NULL,
                        `severity` TEXT NOT NULL,
                        `reason` TEXT NOT NULL,
                        `isAcknowledged` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_network_anomalies_detectedAtMillis` ON `network_anomalies` (`detectedAtMillis`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_network_anomalies_packageName` ON `network_anomalies` (`packageName`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_network_anomalies_isAcknowledged` ON `network_anomalies` (`isAcknowledged`)"
                )
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `meanBackgroundRxBytes` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `m2BackgroundRxBytes` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `maxBackgroundRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `meanKilledRxBytes` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `m2KilledRxBytes` REAL NOT NULL DEFAULT 0.0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `maxKilledRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `lastForegroundRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `lastBackgroundRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `lastKilledRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `app_network_baselines` ADD COLUMN `totalLearnedRxBytes` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE `network_data_samples` ADD COLUMN `foregroundRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `network_data_samples` ADD COLUMN `backgroundRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `network_data_samples` ADD COLUMN `killedStateRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `network_data_samples` ADD COLUMN `wifiRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `network_data_samples` ADD COLUMN `mobileRxBytes` INTEGER NOT NULL DEFAULT 0")

                db.execSQL("ALTER TABLE `network_anomalies` ADD COLUMN `direction` TEXT NOT NULL DEFAULT 'OUTBOUND'")
                db.execSQL("ALTER TABLE `network_anomalies` ADD COLUMN `observedRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `network_anomalies` ADD COLUMN `baselineMeanRxBytes` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `network_anomalies` ADD COLUMN `baselineMaxRxBytes` INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recognized_persons` (
                        `personId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `isOwner` INTEGER NOT NULL,
                        `avatarCropPath` TEXT NOT NULL,
                        `photoCount` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_recognized_persons_isOwner` ON `recognized_persons` (`isOwner`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `face_embeddings` (
                        `embeddingId` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `personId` INTEGER NOT NULL,
                        `photoId` INTEGER NOT NULL,
                        `faceBoxJson` TEXT NOT NULL,
                        `embeddingJson` TEXT NOT NULL,
                        `qualityScore` REAL NOT NULL,
                        `capturedAt` INTEGER NOT NULL,
                        FOREIGN KEY(`personId`) REFERENCES `recognized_persons`(`personId`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`photoId`) REFERENCES `intruder_photos`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_face_embeddings_personId` ON `face_embeddings` (`personId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_face_embeddings_photoId` ON `face_embeddings` (`photoId`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_face_embeddings_capturedAt` ON `face_embeddings` (`capturedAt`)"
                )
            }
        }
    }
}

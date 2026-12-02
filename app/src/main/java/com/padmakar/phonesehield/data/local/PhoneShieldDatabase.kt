package com.padmakar.phonesehield.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.padmakar.phonesehield.data.local.dao.AppUsageRecordDao
import com.padmakar.phonesehield.data.local.dao.MonitoringConfigurationDao
import com.padmakar.phonesehield.data.local.dao.IntruderPhotoDao
import com.padmakar.phonesehield.data.local.dao.SecurityEventDao
import com.padmakar.phonesehield.data.local.dao.SecurityReportDao
import com.padmakar.phonesehield.data.local.entity.AppUsageRecordEntity
import com.padmakar.phonesehield.data.local.entity.IntruderPhotoEntity
import com.padmakar.phonesehield.data.local.entity.MonitoringConfigurationEntity
import com.padmakar.phonesehield.data.local.entity.SecurityEventEntity
import com.padmakar.phonesehield.data.local.entity.SecurityReportEntity

@Database(
    entities = [
        SecurityEventEntity::class,
        IntruderPhotoEntity::class,
        AppUsageRecordEntity::class,
        MonitoringConfigurationEntity::class,
        SecurityReportEntity::class,
    ],
    version = 4,
    exportSchema = false,
)
@TypeConverters(SecurityTypeConverters::class)
abstract class PhoneShieldDatabase : RoomDatabase() {
    abstract fun securityEventDao(): SecurityEventDao
    abstract fun intruderPhotoDao(): IntruderPhotoDao
    abstract fun appUsageRecordDao(): AppUsageRecordDao
    abstract fun monitoringConfigurationDao(): MonitoringConfigurationDao
    abstract fun securityReportDao(): SecurityReportDao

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
    }
}

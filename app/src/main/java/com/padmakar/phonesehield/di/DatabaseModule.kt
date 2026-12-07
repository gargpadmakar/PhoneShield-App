package com.padmakar.phonesehield.di

import android.content.Context
import androidx.room.Room
import com.padmakar.phonesehield.data.local.PhoneShieldDatabase
import com.padmakar.phonesehield.data.local.dao.AppUsageRecordDao
import com.padmakar.phonesehield.data.local.dao.FaceClusteringDao
import com.padmakar.phonesehield.data.local.dao.IntruderPhotoDao
import com.padmakar.phonesehield.data.local.dao.MonitoringConfigurationDao
import com.padmakar.phonesehield.data.local.dao.NetworkTelemetryDao
import com.padmakar.phonesehield.data.local.dao.SecurityEventDao
import com.padmakar.phonesehield.data.local.dao.SecurityReportDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DatabaseModule {

    @Provides
    @Singleton
    fun providePhoneShieldDatabase(
        @ApplicationContext context: Context,
    ): PhoneShieldDatabase = Room.databaseBuilder(
        context,
        PhoneShieldDatabase::class.java,
        "phoneshield_security.db",
    )
        .addMigrations(
            PhoneShieldDatabase.MIGRATION_1_2,
            PhoneShieldDatabase.MIGRATION_2_3,
            PhoneShieldDatabase.MIGRATION_3_4,
            PhoneShieldDatabase.MIGRATION_4_5,
            PhoneShieldDatabase.MIGRATION_5_6,
            PhoneShieldDatabase.MIGRATION_6_7,
        )
        .build()

    @Provides
    fun provideSecurityEventDao(database: PhoneShieldDatabase): SecurityEventDao =
        database.securityEventDao()

    @Provides
    fun provideIntruderPhotoDao(database: PhoneShieldDatabase): IntruderPhotoDao =
        database.intruderPhotoDao()

    @Provides
    fun provideAppUsageRecordDao(database: PhoneShieldDatabase): AppUsageRecordDao =
        database.appUsageRecordDao()

    @Provides
    fun provideMonitoringConfigurationDao(database: PhoneShieldDatabase): MonitoringConfigurationDao =
        database.monitoringConfigurationDao()

    @Provides
    fun provideSecurityReportDao(database: PhoneShieldDatabase): SecurityReportDao =
        database.securityReportDao()

    @Provides
    fun provideNetworkTelemetryDao(database: PhoneShieldDatabase): NetworkTelemetryDao =
        database.networkTelemetryDao()

    @Provides
    fun provideFaceClusteringDao(database: PhoneShieldDatabase): FaceClusteringDao =
        database.faceClusteringDao()
}

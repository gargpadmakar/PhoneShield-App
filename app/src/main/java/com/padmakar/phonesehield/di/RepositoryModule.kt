package com.padmakar.phonesehield.di

import com.padmakar.phonesehield.core.camera.AndroidOwnerFaceRecognizer
import com.padmakar.phonesehield.core.camera.AndroidUnlockAlertNotifier
import com.padmakar.phonesehield.core.camera.AndroidUnlockCaptureEnvironment
import com.padmakar.phonesehield.core.camera.CameraXUnlockPhotoCapturer
import com.padmakar.phonesehield.core.camera.FaceClusteringIndexer
import com.padmakar.phonesehield.core.camera.OwnerFaceVerifier
import com.padmakar.phonesehield.core.camera.UnlockAlertNotifier
import com.padmakar.phonesehield.core.camera.UnlockCaptureEnvironment
import com.padmakar.phonesehield.core.camera.UnlockPhotoCapturer
import com.padmakar.phonesehield.core.security.AlarmControlHandle
import com.padmakar.phonesehield.core.security.AntiTheftAlarmManager
import com.padmakar.phonesehield.data.repository.FaceClusteringRepository
import com.padmakar.phonesehield.data.repository.PreferencesRepositoryImpl
import com.padmakar.phonesehield.data.repository.SecurityRepositoryImpl
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class RepositoryModule {

    @Binds
    @Singleton
    abstract fun bindSecurityRepository(
        impl: SecurityRepositoryImpl,
    ): SecurityRepository

    @Binds
    @Singleton
    abstract fun bindPreferencesRepository(
        impl: PreferencesRepositoryImpl,
    ): PreferencesRepository

    @Binds
    @Singleton
    abstract fun bindUnlockCaptureEnvironment(
        impl: AndroidUnlockCaptureEnvironment,
    ): UnlockCaptureEnvironment

    @Binds
    @Singleton
    abstract fun bindUnlockPhotoCapturer(
        impl: CameraXUnlockPhotoCapturer,
    ): UnlockPhotoCapturer

    @Binds
    @Singleton
    abstract fun bindOwnerFaceVerifier(
        impl: AndroidOwnerFaceRecognizer,
    ): OwnerFaceVerifier

    @Binds
    @Singleton
    abstract fun bindUnlockAlertNotifier(
        impl: AndroidUnlockAlertNotifier,
    ): UnlockAlertNotifier

    @Binds
    @Singleton
    abstract fun bindAlarmControlHandle(
        impl: AntiTheftAlarmManager,
    ): AlarmControlHandle

    @Binds
    @Singleton
    abstract fun bindFaceClusteringIndexer(
        impl: FaceClusteringRepository,
    ): FaceClusteringIndexer
}

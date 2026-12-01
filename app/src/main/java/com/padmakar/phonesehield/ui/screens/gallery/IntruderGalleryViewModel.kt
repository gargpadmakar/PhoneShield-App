package com.padmakar.phonesehield.ui.screens.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.domain.usecase.ObserveIntruderGalleryUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class IntruderGalleryUiState(
    val photos: List<IntruderPhoto> = emptyList(),
    val hasExplicitConsent: Boolean = false,
    val permissions: PermissionReadinessSnapshot = PermissionReadinessSnapshot(),
    val viewingPhoto: IntruderPhoto? = null,
    val showCameraCapture: Boolean = false,
    val statusMessage: String? = null,
    val isLoading: Boolean = true,
) {
    val unreviewedCount: Int get() = photos.count { !it.isReviewed }
}

@HiltViewModel
class IntruderGalleryViewModel @Inject constructor(
    observeIntruderGallery: ObserveIntruderGalleryUseCase,
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
    private val permissionChecker: PermissionStatusChecker,
    private val imageStorage: IntruderImageStorage,
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(permissionChecker.getSnapshot())
    private val viewingPhotoId = MutableStateFlow<Long?>(null)
    private val showCameraCapture = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    val uiState: StateFlow<IntruderGalleryUiState> = combine(
        combine(
            observeIntruderGallery(),
            preferencesRepository.observePreferences(),
            permissionsFlow,
        ) { photos, prefs, permissions ->
            Triple(photos, prefs, permissions)
        },
        viewingPhotoId,
        showCameraCapture,
        statusMessage,
    ) { (photos, prefs, permissions), selectedId, cameraOpen, message ->
        IntruderGalleryUiState(
            photos = photos,
            hasExplicitConsent = prefs.intruderCaptureConsent,
            permissions = permissions,
            viewingPhoto = photos.firstOrNull { it.id == selectedId },
            showCameraCapture = cameraOpen,
            statusMessage = message,
            isLoading = false,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = IntruderGalleryUiState(),
    )

    fun refreshPermissions() {
        permissionsFlow.value = permissionChecker.getSnapshot()
    }

    fun setExplicitConsent(granted: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setIntruderCaptureConsent(granted)
            securityRepository.updateIntruderConsent(granted)
        }
    }

    fun openCameraCapture() {
        refreshPermissions()
        val snap = permissionsFlow.value
        if (!snap.hasCameraHardware) {
            statusMessage.value = "No camera hardware is available on this device."
            return
        }
        if (!uiState.value.hasExplicitConsent) {
            statusMessage.value = "Grant explicit intruder capture consent before opening the camera."
            return
        }
        if (!snap.hasCameraPermission) {
            statusMessage.value = "Camera permission is required before capturing."
            return
        }
        showCameraCapture.value = true
    }

    fun closeCameraCapture() {
        showCameraCapture.value = false
    }

    fun createCaptureOutputFile(): File = imageStorage.createCaptureFile()

    fun onPhotoCaptured(filePath: String, triggerReason: String = "User-initiated foreground security capture") {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val event = SecurityEvent(
                title = "Intruder Security Photo Captured",
                description = "Foreground CameraX image saved to app-private storage with explicit user consent.",
                eventType = EventType.INTRUDER_CAPTURE,
                detectionMethod = DetectionMethod.DETECTED,
                severity = EventSeverity.HIGH,
                sourceModule = "CameraXIntruderVault",
                timestampMillis = now,
                metadataNote = "Storage: app-private filesDir/intruder_vault",
            )
            val photo = IntruderPhoto(
                filePath = filePath,
                triggerReason = triggerReason,
                failedAttemptsCount = 0,
                capturedWithConsent = true,
                timestampMillis = now,
                isReviewed = false,
            )
            securityRepository.recordIntruderPhotoWithEvent(photo = photo, event = event)
            showCameraCapture.value = false
            statusMessage.value = "Photo saved securely to app-private vault."
        }
    }

    fun onCaptureFailed(error: String) {
        showCameraCapture.value = false
        statusMessage.value = error
    }

    fun openFullScreenPhoto(photoId: Long) {
        viewingPhotoId.value = photoId
    }

    fun closeFullScreenPhoto() {
        viewingPhotoId.value = null
    }

    fun markReviewed(photoId: Long) {
        viewModelScope.launch {
            securityRepository.markPhotoReviewed(photoId)
        }
    }

    fun deletePhoto(photoId: Long) {
        viewModelScope.launch {
            val path = securityRepository.deleteIntruderPhoto(photoId)
            withContext(Dispatchers.IO) {
                imageStorage.deleteFileAtPath(path)
            }
            if (viewingPhotoId.value == photoId) {
                viewingPhotoId.value = null
            }
            statusMessage.value = "Intruder image permanently deleted."
        }
    }

    fun deleteAllPhotos() {
        viewModelScope.launch {
            val paths = securityRepository.deleteAllIntruderPhotos()
            withContext(Dispatchers.IO) {
                imageStorage.deleteFilesAtPaths(paths)
                imageStorage.clearAllStoredImages()
            }
            viewingPhotoId.value = null
            statusMessage.value = "All intruder images deleted from app-private vault."
        }
    }

    fun dismissStatusMessage() {
        statusMessage.value = null
    }
}

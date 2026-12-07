package com.padmakar.phonesehield.ui.screens.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.padmakar.phonesehield.core.camera.FaceSignatureMatcher
import com.padmakar.phonesehield.core.camera.OwnerEnrollmentStep
import com.padmakar.phonesehield.core.camera.OwnerFaceExtractionResult
import com.padmakar.phonesehield.core.camera.OwnerFaceVerifier
import com.padmakar.phonesehield.core.camera.UnlockMonitoringCoordinator
import com.padmakar.phonesehield.core.security.PermissionStatusChecker
import com.padmakar.phonesehield.core.storage.IntruderImageStorage
import com.padmakar.phonesehield.data.local.entity.RecognizedPersonEntity
import com.padmakar.phonesehield.data.repository.FaceClusteringRepository
import com.padmakar.phonesehield.data.repository.PromoteOwnerResult
import com.padmakar.phonesehield.domain.model.CameraMonitoringAvailability
import com.padmakar.phonesehield.domain.model.CaptureStatus
import com.padmakar.phonesehield.domain.model.DetectionMethod
import com.padmakar.phonesehield.domain.model.EventSeverity
import com.padmakar.phonesehield.domain.model.EventType
import com.padmakar.phonesehield.domain.model.IntruderPhoto
import com.padmakar.phonesehield.domain.model.PermissionReadinessSnapshot
import com.padmakar.phonesehield.domain.model.SecurityEvent
import com.padmakar.phonesehield.domain.repository.PreferencesRepository
import com.padmakar.phonesehield.domain.repository.SecurityRepository
import com.padmakar.phonesehield.domain.usecase.ObserveIntruderGalleryUseCase
import com.padmakar.phonesehield.service.MonitoringController
import com.padmakar.phonesehield.service.MonitoringStartResult
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class GalleryRecordFilter(val label: String) {
    ALL("All Unlock & Capture"),
    CAPTURED("Photos Captured"),
    UNAVAILABLE("Photo Unavailable"),
}

data class UnlockGalleryItem(
    val event: SecurityEvent,
    val linkedPhoto: IntruderPhoto?,
)

data class IntruderGalleryUiState(
    val photos: List<IntruderPhoto> = emptyList(),
    val unlockItems: List<UnlockGalleryItem> = emptyList(),
    val selectedFilter: GalleryRecordFilter = GalleryRecordFilter.ALL,
    val pageLimit: Int = IntruderGalleryViewModel.PAGE_SIZE,
    val hasExplicitConsent: Boolean = false,
    val unlockPhotoMonitoringEnabled: Boolean = false,
    val captureCooldownSeconds: Int = 30,
    val permissions: PermissionReadinessSnapshot = PermissionReadinessSnapshot(),
    val cameraAvailability: CameraMonitoringAvailability = CameraMonitoringAvailability.OPTED_OUT,
    val isServiceRunning: Boolean = false,
    val isCameraFgsActive: Boolean = false,
    val viewingPhoto: IntruderPhoto? = null,
    val viewingEventDetail: SecurityEvent? = null,
    val showCameraCapture: Boolean = false,
    val showOwnerEnrollCamera: Boolean = false,
    val activeEnrollmentStep: OwnerEnrollmentStep = OwnerEnrollmentStep.STRAIGHT_FRONT,
    val enrolledStepKeys: Set<String> = emptySet(),
    val isProcessingEnrollment: Boolean = false,
    val enrollmentFeedback: String? = null,
    val enrollmentFeedbackIsError: Boolean = false,
    val ignoreOwnerUnlocksEnabled: Boolean = true,
    val ownerFaceEnrolledCount: Int = 0,
    val ownerMatchThresholdPercent: Int = 65,
    val statusMessage: String? = null,
    val isLoading: Boolean = true,
    val people: List<RecognizedPersonEntity> = emptyList(),
    val selectedPersonId: Long? = null,
    val personFilteredPhotoIds: Set<Long>? = null,
) {
    val unreviewedCount: Int get() = photos.count { !it.isReviewed }
    val selectedPerson: RecognizedPersonEntity?
        get() = selectedPersonId?.let { target -> people.firstOrNull { it.personId == target } }
    val filteredItems: List<UnlockGalleryItem>
        get() {
            val personScoped = if (selectedPersonId != null && personFilteredPhotoIds != null) {
                unlockItems.filter { item ->
                    item.linkedPhoto != null && item.linkedPhoto.id in personFilteredPhotoIds
                }
            } else {
                unlockItems
            }
            return when (selectedFilter) {
                GalleryRecordFilter.ALL -> personScoped
                GalleryRecordFilter.CAPTURED -> personScoped.filter {
                    it.linkedPhoto != null && it.event.captureStatus == CaptureStatus.CAPTURED
                }
                GalleryRecordFilter.UNAVAILABLE -> personScoped.filter {
                    it.linkedPhoto == null || it.event.captureStatus != CaptureStatus.CAPTURED
                }
            }
        }
    val totalFilteredCount: Int get() = filteredItems.size
    val pagedItems: List<UnlockGalleryItem> get() = filteredItems.take(pageLimit)
    val hasMore: Boolean get() = filteredItems.size > pagedItems.size
}

@OptIn(ExperimentalCoroutinesApi::class)
@HiltViewModel
class IntruderGalleryViewModel @Inject constructor(
    observeIntruderGallery: ObserveIntruderGalleryUseCase,
    private val securityRepository: SecurityRepository,
    private val preferencesRepository: PreferencesRepository,
    private val permissionChecker: PermissionStatusChecker,
    private val imageStorage: IntruderImageStorage,
    private val monitoringController: MonitoringController,
    private val unlockMonitoringCoordinator: UnlockMonitoringCoordinator,
    private val ownerFaceVerifier: OwnerFaceVerifier,
    private val faceClusteringRepository: FaceClusteringRepository,
) : ViewModel() {

    private val permissionsFlow = MutableStateFlow(permissionChecker.getSnapshot())
    private val selectedFilter = MutableStateFlow(GalleryRecordFilter.ALL)
    private val selectedPersonIdFlow = MutableStateFlow<Long?>(null)
    private val pageLimitFlow = MutableStateFlow(PAGE_SIZE)
    private val viewingPhotoId = MutableStateFlow<Long?>(null)
    private val viewingEventId = MutableStateFlow<Long?>(null)
    private val showCameraCapture = MutableStateFlow(false)
    private val showOwnerEnrollCamera = MutableStateFlow(false)
    private val activeEnrollmentStep = MutableStateFlow(OwnerEnrollmentStep.STRAIGHT_FRONT)
    private val isProcessingEnrollment = MutableStateFlow(false)
    private val enrollmentFeedback = MutableStateFlow<Pair<String, Boolean>?>(null)
    private val statusMessage = MutableStateFlow<String?>(null)

    init {
        viewModelScope.launch {
            faceClusteringRepository.backfillUnindexedPhotos()
        }
    }

    private val selectedPersonPhotoIdsFlow = selectedPersonIdFlow.flatMapLatest { personId ->
        if (personId == null) {
            flowOf<Set<Long>?>(null)
        } else {
            faceClusteringRepository.observePhotoIdsForPerson(personId)
        }
    }

    private val clusteringDataFlow = combine(
        faceClusteringRepository.observeAllPersons(),
        selectedPersonIdFlow,
        selectedPersonPhotoIdsFlow,
    ) { people, selectedId, photoIds ->
        val validSelectedId = selectedId?.takeIf { id -> people.any { it.personId == id } }
        PersonClusteringData(
            people = people,
            selectedPersonId = validSelectedId,
            photoIds = if (validSelectedId != null) photoIds else null,
        )
    }

    private val coreDataFlow = combine(
        observeIntruderGallery(),
        securityRepository.observeUnlockAndCaptureEvents(),
        preferencesRepository.observePreferences(),
        permissionsFlow,
    ) { photos, unlockEvents, prefs, permissions ->
        CoreGalleryData(photos, unlockEvents, prefs, permissions)
    }

    private val runtimeFlagsFlow = combine(
        monitoringController.isServiceRunning,
        monitoringController.isCameraFgsActive,
        selectedFilter,
        viewingPhotoId,
        viewingEventId,
    ) { running, cameraFgs, filter, photoId, eventId ->
        RuntimeGalleryFlags(running, cameraFgs, filter, photoId, eventId)
    }

    private val overlayModalsFlow = combine(
        showCameraCapture,
        showOwnerEnrollCamera,
        activeEnrollmentStep,
        isProcessingEnrollment,
        enrollmentFeedback,
    ) { cameraOpen, ownerEnrollOpen, step, processing, enrollFeedback ->
        OverlayModalFlags(cameraOpen, ownerEnrollOpen, step, processing, enrollFeedback)
    }

    private val metadataFlow = combine(
        pageLimitFlow,
        overlayModalsFlow,
        statusMessage,
        clusteringDataFlow,
    ) { limit, modals, message, clustering ->
        GalleryMetaState(limit, modals, message, clustering)
    }

    val uiState: StateFlow<IntruderGalleryUiState> = combine(
        coreDataFlow,
        runtimeFlagsFlow,
        metadataFlow,
    ) { core, flags, meta ->
        val limit = meta.pageLimit
        val modals = meta.modals
        val message = meta.statusMessage
        val clustering = meta.clustering
        val photosById = core.photos.associateBy { it.id }
        val photosByEventId = core.photos.filter { it.eventId != null }.associateBy { it.eventId!! }

        val mappedItems = core.unlockEvents.map { event ->
            val photo = event.relatedPhotoId?.let { photosById[it] } ?: photosByEventId[event.id]
            UnlockGalleryItem(event = event, linkedPhoto = photo)
        }.toMutableList()

        // Include any orphan IntruderPhoto records that may not have a matching event in list
        val linkedPhotoIds = mappedItems.mapNotNull { it.linkedPhoto?.id }.toSet()
        core.photos.filterNot { it.id in linkedPhotoIds }.forEach { orphanPhoto ->
            mappedItems.add(
                UnlockGalleryItem(
                    event = SecurityEvent(
                        id = -(orphanPhoto.id),
                        title = "Intruder Security Photo",
                        description = orphanPhoto.triggerReason,
                        eventType = EventType.INTRUDER_CAPTURE,
                        detectionMethod = DetectionMethod.DETECTED,
                        severity = EventSeverity.HIGH,
                        sourceModule = "CameraXIntruderVault",
                        timestampMillis = orphanPhoto.timestampMillis,
                        relatedPhotoId = orphanPhoto.id,
                        captureStatus = CaptureStatus.CAPTURED,
                        photoPath = orphanPhoto.filePath,
                    ),
                    linkedPhoto = orphanPhoto,
                )
            )
        }

        val sortedItems = mappedItems.sortedByDescending { it.event.timestampMillis }
        val availability = permissionChecker.evaluateCameraMonitoringAvailability(
            preferences = core.prefs,
            isServiceRunning = flags.isServiceRunning,
            isCameraFgsActive = flags.isCameraFgsActive,
            snapshot = core.permissions,
        )

        IntruderGalleryUiState(
            photos = core.photos,
            unlockItems = sortedItems,
            selectedFilter = flags.selectedFilter,
            pageLimit = limit,
            hasExplicitConsent = core.prefs.intruderCaptureConsent,
            unlockPhotoMonitoringEnabled = core.prefs.unlockPhotoMonitoringEnabled,
            captureCooldownSeconds = core.prefs.captureCooldownSeconds,
            permissions = core.permissions,
            cameraAvailability = availability,
            isServiceRunning = flags.isServiceRunning,
            isCameraFgsActive = flags.isCameraFgsActive,
            viewingPhoto = core.photos.firstOrNull { it.id == flags.viewingPhotoId },
            viewingEventDetail = sortedItems.firstOrNull { it.event.id == flags.viewingEventId }?.event,
            showCameraCapture = modals.cameraOpen,
            showOwnerEnrollCamera = modals.ownerEnrollOpen,
            activeEnrollmentStep = modals.step,
            enrolledStepKeys = core.prefs.ownerFaceTemplates
                .mapNotNull { it.qualityMetadata?.angleStepKey }
                .filter { it.isNotBlank() }
                .toSet(),
            isProcessingEnrollment = modals.isProcessing,
            enrollmentFeedback = modals.enrollFeedback?.first,
            enrollmentFeedbackIsError = modals.enrollFeedback?.second == true,
            ignoreOwnerUnlocksEnabled = core.prefs.ignoreOwnerUnlocksEnabled,
            ownerFaceEnrolledCount = core.prefs.ownerFaceTemplates.size,
            ownerMatchThresholdPercent = core.prefs.ownerMatchThresholdPercent,
            statusMessage = message,
            isLoading = false,
            people = clustering.people,
            selectedPersonId = clustering.selectedPersonId,
            personFilteredPhotoIds = clustering.photoIds,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = IntruderGalleryUiState(),
    )

    fun refreshPermissions() {
        val snap = permissionChecker.getSnapshot()
        permissionsFlow.value = snap
        viewModelScope.launch {
            if (monitoringController.isServiceRunning.value) {
                val prefs = preferencesRepository.observePreferences().first()
                val shouldArmCameraFgs = prefs.unlockPhotoMonitoringEnabled &&
                    prefs.intruderCaptureConsent &&
                    snap.hasCameraPermission &&
                    snap.hasFrontCamera
                if (shouldArmCameraFgs != monitoringController.isCameraFgsActive.value) {
                    monitoringController.refreshCameraMonitoringMode(shouldArmCameraFgs)
                }
            }
        }
    }

    fun selectFilter(filter: GalleryRecordFilter) {
        if (selectedFilter.value != filter) {
            selectedFilter.value = filter
            pageLimitFlow.value = PAGE_SIZE
        }
    }

    fun selectPersonFilter(personId: Long?) {
        val next = if (personId != null && selectedPersonIdFlow.value == personId) null else personId
        if (selectedPersonIdFlow.value != next) {
            selectedPersonIdFlow.value = next
            pageLimitFlow.value = PAGE_SIZE
        }
    }

    fun renamePerson(personId: Long, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isBlank()) {
            statusMessage.value = "Person name cannot be empty."
            return
        }
        viewModelScope.launch {
            val ok = faceClusteringRepository.renamePerson(personId, trimmed)
            if (ok) {
                statusMessage.value = "Renamed person group to '$trimmed'."
            }
        }
    }

    fun mergePersons(sourcePersonId: Long, targetPersonId: Long) {
        viewModelScope.launch {
            val ok = faceClusteringRepository.mergePersons(sourcePersonId, targetPersonId)
            if (ok) {
                if (selectedPersonIdFlow.value == sourcePersonId) {
                    selectedPersonIdFlow.value = targetPersonId
                }
                statusMessage.value = "Merged duplicate person groups cleanly."
            }
        }
    }

    fun promotePersonToOwner(personId: Long) {
        viewModelScope.launch {
            when (val res = faceClusteringRepository.promotePersonToOwner(personId)) {
                is PromoteOwnerResult.Promoted -> {
                    selectedPersonIdFlow.value = res.ownerPersonId
                    statusMessage.value =
                        "Promoted to Owner profile (${res.templatesAdded} template(s) synced)."
                }
                is PromoteOwnerResult.Failed -> {
                    statusMessage.value = res.reason
                }
            }
        }
    }

    fun loadMoreItems() {
        val total = uiState.value.totalFilteredCount
        if (pageLimitFlow.value < total) {
            pageLimitFlow.value += PAGE_SIZE
        }
    }

    fun setExplicitConsent(granted: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setIntruderCaptureConsent(granted)
            securityRepository.updateIntruderConsent(granted)
            val snap = permissionChecker.getSnapshot()
            permissionsFlow.value = snap
            val prefs = preferencesRepository.observePreferences().first()
            val enableCameraFgs = granted &&
                prefs.unlockPhotoMonitoringEnabled &&
                snap.hasCameraPermission &&
                snap.hasFrontCamera
            monitoringController.refreshCameraMonitoringMode(enableCameraFgs)
        }
    }

    fun setUnlockPhotoMonitoringEnabled(enabled: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setUnlockPhotoMonitoringEnabled(enabled)
            val snap = permissionChecker.getSnapshot()
            permissionsFlow.value = snap
            if (!enabled) {
                unlockMonitoringCoordinator.resetCooldown()
                monitoringController.refreshCameraMonitoringMode(false)
            } else {
                val prefs = preferencesRepository.observePreferences().first()
                val canArmFgs = prefs.intruderCaptureConsent &&
                    snap.hasCameraPermission &&
                    snap.hasFrontCamera
                if (monitoringController.isServiceRunning.value) {
                    monitoringController.refreshCameraMonitoringMode(canArmFgs)
                } else if (canArmFgs) {
                    monitoringController.startMonitoring(requestCameraFgs = true)
                }
            }
        }
    }

    fun armUnlockGuard() {
        viewModelScope.launch {
            val snap = permissionChecker.getSnapshot()
            permissionsFlow.value = snap
            val prefs = preferencesRepository.observePreferences().first()
            val canArmFgs = prefs.unlockPhotoMonitoringEnabled &&
                prefs.intruderCaptureConsent &&
                snap.hasCameraPermission &&
                snap.hasFrontCamera
            if (!canArmFgs) return@launch

            if (monitoringController.isServiceRunning.value) {
                monitoringController.stopMonitoring()
                delay(250L)
            }
            when (val res = monitoringController.startMonitoring(requestCameraFgs = true)) {
                MonitoringStartResult.Started -> {
                    statusMessage.value = "Unlock Guard armed with front-camera foreground access."
                }
                is MonitoringStartResult.Failed -> {
                    statusMessage.value = res.reason
                }
            }
        }
    }

    fun openCameraCapture() {
        refreshPermissions()
        val snap = permissionsFlow.value
        if (!snap.hasFrontCamera) {
            statusMessage.value = "Front-facing camera is unavailable on this device (rear fallback disabled)."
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

    fun onPhotoCaptured(filePath: String, triggerReason: String = "User-initiated foreground front-camera capture") {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val event = SecurityEvent(
                title = "Intruder Security Photo Captured",
                description = "Foreground CameraX front-camera image saved to app-private storage with explicit user consent.",
                eventType = EventType.INTRUDER_CAPTURE,
                detectionMethod = DetectionMethod.DETECTED,
                severity = EventSeverity.HIGH,
                sourceModule = "CameraXIntruderVault",
                timestampMillis = now,
                captureStatus = CaptureStatus.CAPTURED,
                photoPath = filePath,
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
            val (photoId, _) = securityRepository.recordIntruderPhotoWithEvent(photo = photo, event = event)
            faceClusteringRepository.scheduleIndexCapturedPhoto(
                photoId = photoId,
                filePath = filePath,
                capturedAtMillis = now,
            )
            showCameraCapture.value = false
            statusMessage.value = "Front-camera photo saved securely to app-private vault."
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

    fun openUnavailableEventDetail(eventId: Long) {
        viewingEventId.value = eventId
    }

    fun closeUnavailableEventDetail() {
        viewingEventId.value = null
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
            faceClusteringRepository.syncPersonCountsAndPruneOrphans()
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
            faceClusteringRepository.clearAllClusters()
            selectedPersonIdFlow.value = null
            viewingPhotoId.value = null
            statusMessage.value = "All intruder images deleted from app-private vault."
        }
    }

    fun openOwnerFaceEnrollment() {
        refreshPermissions()
        val snap = permissionsFlow.value
        if (!snap.hasFrontCamera) {
            statusMessage.value = "Front camera unavailable on this device."
            return
        }
        if (!snap.hasCameraPermission) {
            statusMessage.value = "Camera permission is required to enroll your Owner Face."
            return
        }
        viewModelScope.launch {
            val enrolledKeys = preferencesRepository.observePreferences().first().ownerFaceTemplates
                .mapNotNull { it.qualityMetadata?.angleStepKey }
                .toSet()
            activeEnrollmentStep.value = OwnerEnrollmentStep.entries.firstOrNull {
                it.key !in enrolledKeys
            } ?: OwnerEnrollmentStep.STRAIGHT_FRONT
            enrollmentFeedback.value = null
            isProcessingEnrollment.value = false
            showOwnerEnrollCamera.value = true
        }
    }

    fun selectEnrollmentStep(step: OwnerEnrollmentStep) {
        activeEnrollmentStep.value = step
        enrollmentFeedback.value = null
    }

    fun closeOwnerFaceEnrollment() {
        showOwnerEnrollCamera.value = false
        isProcessingEnrollment.value = false
        enrollmentFeedback.value = null
    }

    fun onOwnerFaceCaptured(filePath: String) {
        val capturedStep = activeEnrollmentStep.value
        isProcessingEnrollment.value = true
        enrollmentFeedback.value = null
        viewModelScope.launch {
            val result = ownerFaceVerifier.extractFaceTemplate(
                filePath = filePath,
                label = capturedStep.shortTitle,
                stepKey = capturedStep.key,
                stepTitle = capturedStep.shortTitle,
            )
            val existingBeforeSave = preferencesRepository.observePreferences().first().ownerFaceTemplates
            val previewPath = if (result is OwnerFaceExtractionResult.Success &&
                FaceSignatureMatcher.findNearDuplicateTemplate(result.template, existingBeforeSave) == null
            ) {
                withContext(Dispatchers.IO) { imageStorage.saveOwnerPreviewPhoto(filePath) }
            } else {
                ""
            }
            withContext(Dispatchers.IO) {
                imageStorage.deleteFileAtPath(filePath)
            }
            isProcessingEnrollment.value = false
            when (result) {
                is OwnerFaceExtractionResult.Success -> {
                    val duplicate = FaceSignatureMatcher.findNearDuplicateTemplate(result.template, existingBeforeSave)
                    if (duplicate != null) {
                        enrollmentFeedback.value =
                            "Too similar to '${duplicate.label}'. Turn slightly or vary lighting for a distinct template." to true
                        return@launch
                    }
                    val previousStepPreview = existingBeforeSave
                        .firstOrNull { it.qualityMetadata?.angleStepKey == capturedStep.key }
                        ?.previewPhotoPath
                    val templateWithPreview = if (previewPath.isNotBlank()) {
                        result.template.copy(previewPhotoPath = previewPath)
                    } else {
                        result.template
                    }
                    preferencesRepository.addOwnerFaceTemplate(templateWithPreview)
                    if (!previousStepPreview.isNullOrBlank() && previousStepPreview != previewPath) {
                        withContext(Dispatchers.IO) { imageStorage.deleteFileAtPath(previousStepPreview) }
                    }
                    val templates = preferencesRepository.observePreferences().first().ownerFaceTemplates
                    val enrolledKeys = templates.mapNotNull { it.qualityMetadata?.angleStepKey }.toSet()
                    val nextStep = OwnerEnrollmentStep.entries.firstOrNull { it.key !in enrolledKeys }
                    val totalSteps = OwnerEnrollmentStep.entries.size
                    if (nextStep != null) {
                        activeEnrollmentStep.value = nextStep
                        enrollmentFeedback.value =
                            "${capturedStep.shortTitle} saved (${templates.size}/$totalSteps). Next: ${nextStep.shortTitle}." to false
                    } else {
                        enrollmentFeedback.value =
                            "All $totalSteps angles saved (${templates.size}/$totalSteps)! Tap Done to finish." to false
                    }
                    statusMessage.value =
                        "Owner face saved (${templates.size}/$totalSteps). Future unlocks matching you will not alert."
                }
                is OwnerFaceExtractionResult.QualityGateFailed -> {
                    enrollmentFeedback.value = result.reason to true
                }
                OwnerFaceExtractionResult.NoFaceDetected -> {
                    enrollmentFeedback.value =
                        "No clear face detected. Center your face inside the oval in clear light." to true
                }
                is OwnerFaceExtractionResult.MultipleFacesDetected -> {
                    enrollmentFeedback.value =
                        "${result.count} faces detected. Ensure only your face is visible." to true
                }
                is OwnerFaceExtractionResult.Error -> {
                    enrollmentFeedback.value = result.reason to true
                }
            }
        }
    }

    fun onOwnerEnrollFailed(error: String) {
        isProcessingEnrollment.value = false
        showOwnerEnrollCamera.value = false
        enrollmentFeedback.value = null
        statusMessage.value = error
    }

    fun markPhotoAsOwnerAndDismiss(photo: IntruderPhoto) {
        viewModelScope.launch {
            val result = ownerFaceVerifier.extractFaceTemplate(
                filePath = photo.filePath,
                label = "Vault Confirmed Owner",
                stepKey = "",
                stepTitle = "Vault Confirmed",
                allowRelaxedQuality = true,
            )
            when (result) {
                is OwnerFaceExtractionResult.Success -> {
                    val previewPath = withContext(Dispatchers.IO) {
                        imageStorage.saveOwnerPreviewPhoto(photo.filePath)
                    }
                    val templateWithPreview = if (previewPath.isNotBlank()) {
                        result.template.copy(previewPhotoPath = previewPath)
                    } else {
                        result.template
                    }
                    preferencesRepository.addOwnerFaceTemplate(templateWithPreview)
                    faceClusteringRepository.promotePhotoClusterToOwnerBeforeDismiss(photo.id)
                    val path = securityRepository.deleteIntruderPhoto(photo.id)
                    withContext(Dispatchers.IO) {
                        imageStorage.deleteFileAtPath(path)
                    }
                    faceClusteringRepository.syncPersonCountsAndPruneOrphans()
                    if (viewingPhotoId.value == photo.id) {
                        viewingPhotoId.value = null
                    }
                    statusMessage.value =
                        "Added angle to Owner Face Profile & dismissed false alert."
                }
                is OwnerFaceExtractionResult.QualityGateFailed -> {
                    statusMessage.value =
                        "Photo quality check rejected enrollment (${result.reason}). Enroll via guided camera in Settings or delete this photo."
                }
                OwnerFaceExtractionResult.NoFaceDetected -> {
                    statusMessage.value =
                        "Could not detect a clear face in this photo. You can mark it Reviewed or delete it."
                }
                is OwnerFaceExtractionResult.MultipleFacesDetected -> {
                    statusMessage.value =
                        "Multiple faces in photo — enroll a solo Owner Face angle in Settings instead."
                }
                is OwnerFaceExtractionResult.Error -> {
                    statusMessage.value = result.reason
                }
            }
        }
    }

    fun showStatusMessage(message: String) {
        statusMessage.value = message
    }

    fun dismissStatusMessage() {
        statusMessage.value = null
    }

    private data class CoreGalleryData(
        val photos: List<IntruderPhoto>,
        val unlockEvents: List<SecurityEvent>,
        val prefs: com.padmakar.phonesehield.domain.model.SecurityPreferences,
        val permissions: PermissionReadinessSnapshot,
    )

    private data class RuntimeGalleryFlags(
        val isServiceRunning: Boolean,
        val isCameraFgsActive: Boolean,
        val selectedFilter: GalleryRecordFilter,
        val viewingPhotoId: Long?,
        val viewingEventId: Long?,
    )

    private data class OverlayModalFlags(
        val cameraOpen: Boolean,
        val ownerEnrollOpen: Boolean,
        val step: OwnerEnrollmentStep,
        val isProcessing: Boolean,
        val enrollFeedback: Pair<String, Boolean>?,
    )

    private data class PersonClusteringData(
        val people: List<RecognizedPersonEntity>,
        val selectedPersonId: Long?,
        val photoIds: Set<Long>?,
    )

    private data class GalleryMetaState(
        val pageLimit: Int,
        val modals: OverlayModalFlags,
        val statusMessage: String?,
        val clustering: PersonClusteringData,
    )

    companion object {
        const val PAGE_SIZE = 12
    }
}

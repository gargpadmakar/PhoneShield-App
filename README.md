# PhoneShield — Enterprise Android Device Security & Audit Platform

<p align="left">
  <strong>Package:</strong> <code>com.padmakar.phonesehield</code> &nbsp;|&nbsp;
  <strong>Min SDK:</strong> 26 (Android 8.0) &nbsp;|&nbsp;
  <strong>Target / Compile SDK:</strong> 36 &nbsp;|&nbsp;
  <strong>Architecture:</strong> Clean Architecture + MVVM &nbsp;|&nbsp;
  <strong>Storage:</strong> 100% On-Device (Room + DataStore)
</p>

PhoneShield is a native, privacy-first Android security telemetry, audit, and consented intruder-vault application built with **Kotlin**, **Jetpack Compose (Material 3)**, **Hilt**, **Room**, **DataStore**, **CameraX**, **WorkManager**, **UsageStatsManager**, **DeviceAdminReceiver**, and **BiometricPrompt**.

It monitors supported Android device lifecycle events, logs authentication callbacks where permitted by the OS, analyzes foreground app usage, maintains an app-private intruder photo vault under explicit user consent, and generates multi-period security reports—without transmitting personal data to external servers or fabricating simulated security events.

---

## Table of Contents

1. [Core Capabilities](#1-core-capabilities)
2. [Enterprise System Architecture](#2-enterprise-system-architecture)
   - [Layered Clean Architecture & OS Integration Diagram](#layered-clean-architecture--os-integration-diagram)
   - [Event Ingestion & Intruder Capture Sequence](#event-ingestion--intruder-capture-sequence)
   - [Room v2 Entity-Relationship Model](#room-v2-entity-relationship-model)
3. [Technology Stack & Verified Versions](#3-technology-stack--verified-versions)
4. [Repository & Package Structure](#4-repository--package-structure)
5. [Persistence, Security & Data Lifecycle](#5-persistence-security--data-lifecycle)
6. [Permissions & Android OS Boundaries](#6-permissions--android-os-boundaries)
7. [Build, Testing & Release Engineering](#7-build-testing--release-engineering)
8. [Google Play Compliance Checklist](#8-google-play-compliance-checklist)

---

## 1. Core Capabilities

| Domain | Functional Scope | Backing Android / Jetpack Mechanism |
| :--- | :--- | :--- |
| **Security Dashboard** | Live monitoring status & duration timer, total events, failed auth count, successful unlocks, intruder vault count, last suspicious event, module readiness cards, recent timeline, daily app usage summary | `DashboardViewModel`, `ObserveDashboardOverviewUseCase`, Room `Flow`, ticker coroutine |
| **Device Event Monitoring** | `SCREEN_ON`, `SCREEN_OFF`, `DEVICE_UNLOCK` (`ACTION_USER_PRESENT`), `MONITORING_STARTED`, `MONITORING_STOPPED`, and reboot reconciliation with 800 ms debounce deduplication | `PhoneShieldMonitoringService` (`specialUse` FGS), `ScreenAndUnlockReceiver`, `BootCompletedReceiver` |
| **Failed Auth Detection** | Supported failed & succeeded authentication callbacks, consecutive failed attempt tracking, configurable alert threshold, activation/deactivation UI, and transparent API limitation disclosures | `PhoneShieldDeviceAdminReceiver` (`watch-login` policy in `device_admin_policies.xml`) |
| **Consented Intruder Vault** | Foreground CameraX photo capture gated by explicit consent, camera hardware check, and `CAMERA` permission; app-private storage, gallery grid, full-screen viewer, single/bulk delete | `CameraXCaptureDialog`, `IntruderImageStorage` (`filesDir/intruder_vault`), `SecurityRepositoryImpl` transactions |
| **App Usage Analytics** | Daily & weekly app usage summaries with resolved app labels, launcher icons, foreground duration, and last-used timestamp; graceful fallback when permission is revoked | `UsageStatsReader` (`UsageStatsManager`), `PackageManager`, `AppUsageRecordEntity` |
| **Activity History** | Full 8-event-type timeline, real-time search, date-range filters, event-type chips, newest/oldest sort, and Event Detail inspection tagging `DETECTED` vs `INFERRED` vs `UNAVAILABLE` | `ActivityHistoryViewModel`, `ObserveActivityHistoryUseCase`, `SecurityEventDao` |
| **Reports & Trends** | Daily (1d), Weekly (7d), and Monthly (30d) analytics with Compose `Canvas` trend & breakdown charts and persisted audit snapshots | `ReportsViewModel`, `ObserveReportsUseCase`, `SecurityCharts`, `SecurityReportEntity` |
| **Governance & App Lock** | `BiometricPrompt` gate (auto-relocks on background), Light / Dark Navy / System themes, alert sensitivity, 7/30/90-day retention cleanup, history clear & full data wipe | `BiometricLockHelper`, `DataRetentionWorker` (`WorkManager`), `SecurityPreferencesDataSource` |

---

## 2. Enterprise System Architecture

PhoneShield enforces strict unidirectional dependency rules across **Presentation**, **Domain**, **Data**, and **System Integration** layers, wired by **Hilt** dependency injection.

### Layered Clean Architecture & OS Integration Diagram

```mermaid
flowchart TB
    subgraph OS["Android OS & Hardware Boundary"]
        direction LR
        SYS_BC["System Broadcasts<br/>SCREEN_ON / SCREEN_OFF / USER_PRESENT<br/>BOOT_COMPLETED / MY_PACKAGE_REPLACED"]
        DPM["DevicePolicyManager<br/>DeviceAdminReceiver (watch-login)"]
        USM["UsageStatsManager<br/>PACKAGE_USAGE_STATS"]
        CAM["CameraX Hardware<br/>Front / Any Lens (Foreground Only)"]
        BIO["BiometricPrompt / Keyguard<br/>Strong / Weak / Device Credential"]
    end

    subgraph SYS["System Services, Receivers & Workers (core / service / receiver)"]
        direction LR
        SVC["PhoneShieldMonitoringService<br/>foregroundServiceType = specialUse"]
        SCR["ScreenAndUnlockReceiver<br/>+ EventDeduplicator (800ms)"]
        DAR["PhoneShieldDeviceAdminReceiver<br/>@EntryPoint(SingletonComponent)"]
        BOOT["BootCompletedReceiver<br/>Post-Reboot State Reconciliation"]
        WORK["DataRetentionWorker<br/>Periodic 24h HiltWorker"]
        NOTIF["PhoneShieldNotificationManager<br/>Channels: status (LOW), alerts (HIGH)"]
        PERM["PermissionStatusChecker<br/>Camera, Usage, Admin, Notif, Biometric"]
        USAGE["UsageStatsReader"]
        IMG["IntruderImageStorage<br/>filesDir/intruder_vault"]
    end

    subgraph UI["Presentation Layer (Jetpack Compose + Material 3)"]
        direction TB
        ACT["MainActivity (FragmentActivity)<br/>enableEdgeToEdge + BiometricPrompt Gate"]
        NAV["PhoneShieldNavHost<br/>Navigation Compose (@Serializable Routes)<br/>Adaptive NavigationBar / NavigationRail"]
        VM["ViewModels (StateFlow + SharingStarted.WhileSubscribed)<br/>MainVM | DashboardVM | ActivityHistoryVM<br/>IntruderGalleryVM | ReportsVM | SettingsVM"]
        SCREENS["5 Core Screens + Modals<br/>Dashboard | History | Intruder Gallery | Reports | Settings"]
        ACT --> NAV --> SCREENS
        SCREENS <--> VM
    end

    subgraph DOM["Domain Layer (Pure Kotlin — Zero Android Imports)"]
        direction LR
        UC["Use Cases<br/>ObserveDashboardOverviewUseCase<br/>ObserveActivityHistoryUseCase<br/>ObserveIntruderGalleryUseCase<br/>ObserveReportsUseCase<br/>CreateReportSnapshotUseCase"]
        MODELS["Domain Models<br/>SecurityEvent | IntruderPhoto | AppUsageRecord<br/>MonitoringConfiguration | SecurityReportSnapshot<br/>SecuritySummary | SecurityPreferences"]
        IFACES["Repository Interfaces<br/>SecurityRepository | PreferencesRepository"]
        UC --> MODELS
        UC --> IFACES
    end

    subgraph DATA["Data & Persistence Layer (di / data)"]
        direction LR
        REPO["Repository Implementations<br/>SecurityRepositoryImpl (@Transaction)<br/>PreferencesRepositoryImpl"]
        ROOM["PhoneShieldDatabase (Room v2 + MIGRATION_1_2)<br/>5 Entities & 5 DAOs"]
        DS["SecurityPreferencesDataSource<br/>Jetpack Preferences DataStore"]
        REPO --> ROOM
        REPO --> DS
    end

    SYS_BC --> SCR
    SYS_BC --> BOOT
    DPM --> DAR
    USM --> USAGE
    CAM --> SCREENS
    BIO --> ACT

    SVC --> SCR
    SVC --> NOTIF
    SVC --> IFACES
    DAR --> IFACES
    DAR --> NOTIF
    BOOT --> IFACES
    BOOT --> NOTIF
    WORK --> IFACES
    WORK --> IMG

    VM --> UC
    VM --> IFACES
    VM --> PERM
    VM --> USAGE
    VM --> IMG
    VM --> SVC

    IFACES -. implemented by .-> REPO
```

### Event Ingestion & Intruder Capture Sequence

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant AndroidOS as Android OS
    participant Receiver as Service / Receivers
    participant Repo as SecurityRepositoryImpl
    participant DB as Room (SQLite)
    participant Vault as IntruderImageStorage
    participant UI as Compose UI (StateFlow)

    Note over User,UI: 1. Continuous Foreground Device Monitoring
    User->>UI: Tap "Start Monitoring"
    UI->>Receiver: MonitoringController.startMonitoring()
    Receiver->>AndroidOS: startForegroundService(specialUse)
    Receiver->>AndroidOS: registerReceiver(SCREEN_ON, SCREEN_OFF, USER_PRESENT)
    Receiver->>Repo: updateMonitoringStarted() + recordSecurityEvent(MONITORING_STARTED)
    Repo->>DB: Insert row & update monitoring_configuration
    DB-->>UI: Room Flow emits updated summary & active timer

    AndroidOS-->>Receiver: ACTION_USER_PRESENT / onPasswordFailed()
    Receiver->>Receiver: EventDeduplicator.shouldRecord(type, timestamp)
    Receiver->>Repo: recordSecurityEvent(DETECTED)
    Repo->>DB: Insert SecurityEventEntity
    opt Failed attempts >= user threshold & alerts enabled
        Receiver->>User: High-priority Notification (Stop / Review)
    end

    Note over User,UI: 2. Consented Foreground Intruder Capture
    User->>UI: Grant Consent + Camera Permission -> Trigger Capture
    UI->>Vault: createCaptureFile() -> filesDir/intruder_vault/*.jpg
    UI->>AndroidOS: CameraX ImageCapture.takePicture()
    AndroidOS-->>UI: JPEG written to app-private file
    UI->>Repo: recordIntruderPhotoWithEvent(photo, event)
    Repo->>DB: database.withTransaction { insert photo + insert linked event }
    DB-->>UI: Gallery & History reactive Flows update atomically
```

### Room v2 Entity-Relationship Model

```mermaid
erDiagram
    SECURITY_EVENTS {
        INTEGER id PK
        TEXT title
        TEXT description
        TEXT eventType
        TEXT detectionMethod
        TEXT severity
        TEXT sourceModule
        INTEGER timestampMillis
        INTEGER relatedPhotoId FK "Nullable link to intruder_photos"
        TEXT metadataNote
        INTEGER isAcknowledged
    }

    INTRUDER_PHOTOS {
        INTEGER id PK
        INTEGER eventId FK "Nullable link to security_events"
        TEXT filePath "App-private filesDir/intruder_vault path"
        TEXT triggerReason
        INTEGER failedAttemptsCount
        INTEGER capturedWithConsent
        INTEGER timestampMillis
        INTEGER isReviewed
    }

    APP_USAGE_RECORDS {
        INTEGER id PK
        TEXT packageName
        TEXT appName
        INTEGER usageDurationMillis
        INTEGER lastTimeUsedMillis
        INTEGER bucketDateEpochDay
        INTEGER syncedAtMillis
    }

    MONITORING_CONFIGURATION {
        INTEGER id PK "Singleton row (id = 1)"
        INTEGER isMonitoringEnabled
        INTEGER monitoringStartedAtMillis
        INTEGER totalAccumulatedMonitoringMillis
        INTEGER lastStoppedAtMillis
        INTEGER intruderConsentGranted
        INTEGER retentionDays
        INTEGER updatedAtMillis
    }

    SECURITY_REPORTS {
        INTEGER id PK
        TEXT title
        INTEGER totalEventsCount
        INTEGER suspiciousEventsCount
        INTEGER intruderCapturesCount
        TEXT postureLabel
        INTEGER generatedAtMillis
    }

    SECURITY_EVENTS ||--o| INTRUDER_PHOTOS : "associates"
```

---

## 3. Technology Stack & Verified Versions

All dependencies are centrally managed in [`gradle/libs.versions.toml`](gradle/libs.versions.toml) and configured in [`app/build.gradle.kts`](app/build.gradle.kts):

| Category | Library / Tool | Version |
| :--- | :--- | :--- |
| **Build & Toolchain** | Android Gradle Plugin (AGP) / Kotlin / KSP | `9.1.1` / `2.4.21` / `2.3.14` |
| **UI & Design System** | Jetpack Compose BOM (`material3`, `icons-extended`) | `2024.09.00` |
| **Navigation & Serialization** | Navigation Compose / `kotlinx-serialization-json` | `2.8.9` / `1.8.0` |
| **Dependency Injection** | Dagger Hilt / Hilt Navigation Compose / Hilt Work | `2.60.1` / `1.2.0` / `1.2.0` |
| **Local Database** | Room (`room-runtime`, `room-ktx`, `room-compiler`, `room-testing`) | `2.7.0` |
| **Preferences** | Jetpack DataStore (`datastore-preferences`) | `1.1.7` |
| **Concurrency** | `kotlinx-coroutines-core` / `kotlinx-coroutines-android` | `1.10.2` |
| **Camera & Media** | CameraX (`core`, `camera2`, `lifecycle`, `view`) & Coil Compose | `1.5.0` & `2.7.0` |
| **Background & Security** | WorkManager (`work-runtime-ktx`) & Biometric (`androidx.biometric`) | `2.10.1` & `1.1.0` |
| **Testing** | JUnit 4 / Coroutines Test / Robolectric / Compose UI Test | `4.13.2` / `1.10.2` / `4.16.1` |

---

## 4. Repository & Package Structure

> **Platform Namespace Note**: Per build environment layout conventions, `namespace` remains `com.example` (hosting `MainActivity` and generated `R`), while the Android `applicationId` is `com.padmakar.phonesehield` and all PhoneShield features reside under `com.padmakar.phonesehield`.

```text
app/src/
├── main/
│   ├── AndroidManifest.xml
│   ├── java/
│   │   ├── com/example/
│   │   │   └── MainActivity.kt                  # FragmentActivity host + edge-to-edge + BiometricPrompt
│   │   └── com/padmakar/phonesehield/
│   │       ├── PhoneShieldApp.kt                # @HiltAndroidApp + HiltWorkerFactory + Retention schedule
│   │       ├── core/
│   │       │   ├── notification/PhoneShieldNotificationManager.kt
│   │       │   ├── security/{BiometricLockHelper,PermissionStatusChecker}.kt
│   │       │   ├── storage/IntruderImageStorage.kt
│   │       │   ├── usage/UsageStatsReader.kt
│   │       │   └── work/DataRetentionWorker.kt
│   │       ├── data/
│   │       │   ├── local/
│   │       │   │   ├── PhoneShieldDatabase.kt   # Room v2 + MIGRATION_1_2
│   │       │   │   ├── SecurityTypeConverters.kt
│   │       │   │   ├── dao/{AppUsageRecord,IntruderPhoto,MonitoringConfiguration,SecurityEvent,SecurityReport}Dao.kt
│   │       │   │   ├── entity/{AppUsageRecord,IntruderPhoto,MonitoringConfiguration,SecurityEvent,SecurityReport}Entity.kt
│   │       │   │   └── datastore/SecurityPreferencesDataSource.kt
│   │       │   ├── mapper/SecurityMappers.kt
│   │       │   └── repository/{PreferencesRepositoryImpl,SecurityRepositoryImpl}.kt
│   │       ├── di/{DataStoreModule,DatabaseModule,RepositoryModule}.kt
│   │       ├── domain/
│   │       │   ├── model/SecurityModels.kt
│   │       │   ├── repository/{PreferencesRepository,SecurityRepository}.kt
│   │       │   └── usecase/{ObserveDashboardOverviewUseCase,SecurityUseCases}.kt
│   │       ├── receiver/{BootCompletedReceiver,PhoneShieldDeviceAdminReceiver,ScreenAndUnlockReceiver}.kt
│   │       ├── service/{MonitoringController,PhoneShieldMonitoringService}.kt
│   │       └── ui/
│   │           ├── components/                  # Hero cards, metric tiles, Canvas charts, usage rows, dialogs
│   │           ├── navigation/{MainViewModel,PhoneShieldDestination,PhoneShieldNavHost}.kt
│   │           ├── screens/
│   │           │   ├── dashboard/{DashboardScreen,DashboardViewModel}.kt
│   │           │   ├── history/{ActivityHistoryScreen,ActivityHistoryViewModel}.kt
│   │           │   ├── gallery/{IntruderGalleryScreen,IntruderGalleryViewModel,CameraXCaptureDialog}.kt
│   │           │   ├── reports/{ReportsScreen,ReportsViewModel}.kt
│   │           │   └── settings/{SettingsScreen,SettingsViewModel}.kt
│   │           └── theme/{Color,Shape,Theme,Type}.kt
│   └── res/
│       ├── drawable/                            # Hero art, empty vault illustration, adaptive foreground
│       ├── font/                                # space_grotesk.ttf, inter.ttf, jetbrains_mono.ttf
│       ├── mipmap-*/                            # Custom adaptive & round PhoneShield launcher icons
│       ├── values/strings.xml                   # Externalized UI strings
│       └── xml/{backup_rules,data_extraction_rules,device_admin_policies}.xml
└── test/java/com/padmakar/phonesehield/
    ├── EventMonitoringUnitTest.kt
    ├── SecurityRepositoryAndUseCasesTest.kt
    ├── ViewModelUnitTest.kt
    └── PhoneShieldRobolectricSuiteTest.kt
```

---

## 5. Persistence, Security & Data Lifecycle

- **Zero Cloud Transmission**: PhoneShield uses no remote analytics, telemetry, or cloud sync backends. All data remains strictly local on the device.
- **Backup Hardening**: `android:allowBackup="false"` is configured in [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml), and both [`backup_rules.xml`](app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml) explicitly exclude `intruder_vault/` and `phoneshield_security.db` from cloud backups and device transfers.
- **Transactional Integrity**: Intruder capture linking (`recordIntruderPhotoWithEvent`), retention cleanup (`enforceRetentionCleanup`), and full app wipes (`clearAllAppData`) execute inside Room `withTransaction` blocks paired with `IntruderImageStorage` file cleanup.
- **Automated Retention**: `DataRetentionWorker` schedules a 24-hour `PeriodicWorkRequest` via `WorkManager` to purge events, usage buckets, and vault image files older than the configured retention window (`7`, `30`, or `90` days).
- **Biometric App Lock**: When enabled, `MainViewModel` locks the UI shell on cold launch and whenever `MainActivity` moves to the background (`onStop`), requiring `BiometricPrompt` authentication (`BIOMETRIC_WEAK or DEVICE_CREDENTIAL`) before rendering sensitive logs or vault photos.

---

## 6. Permissions & Android OS Boundaries

| Permission / Policy | Usage & User Flow | Transparent OS Limitation |
| :--- | :--- | :--- |
| `FOREGROUND_SERVICE` & `FOREGROUND_SERVICE_SPECIAL_USE` | User-initiated monitoring service (`PhoneShieldMonitoringService`) with persistent notification and **Stop** action | May be stopped by aggressive OEM battery savers; Android 12+ may restrict direct FGS launch from `BOOT_COMPLETED` |
| `BIND_DEVICE_ADMIN` (`watch-login`) | Optional admin activation for `onPasswordFailed` / `onPasswordSucceeded` callbacks | Never reads PIN/password/pattern; Android 10+ and OEM lockscreens may restrict or throttle `onPasswordFailed` |
| `CAMERA` | Foreground-only CameraX capture inside Intruder Vault after explicit consent | Android blocks silent/background camera capture from services or locked screens; no bypasses attempted |
| `PACKAGE_USAGE_STATS` | Optional daily/weekly foreground app usage aggregation via `UsageStatsManager` | Protected permission requiring manual System Settings toggle; reports OS buckets rather than continuous spying |
| `POST_NOTIFICATIONS` | Runtime request on Android 13+ for monitoring status & high-severity unlock alerts | Graceful silent logging continues in Room if denied |
| `USE_BIOMETRIC` | Optional app launch & resume lock gate via `BiometricPrompt` | Requires device screen lock / biometric enrollment in Android Settings |

---

## 7. Build, Testing & Release Engineering

### Common Gradle Tasks

> Always use `gradle` in this environment (`./gradlew` is not used in the cloud container).

```bash
# 1. Compile Debug APK
gradle :app:assembleDebug

# 2. Verify Release Kotlin Compilation & KSP Codegen
gradle :app:compileReleaseKotlin

# 3. Run Pure-JVM Unit Tests (Event deduplication, Repositories, Use Cases, ViewModels)
gradle :app:testDebugUnitTest \
  --tests "com.padmakar.phonesehield.EventMonitoringUnitTest" \
  --tests "com.padmakar.phonesehield.SecurityRepositoryAndUseCasesTest" \
  --tests "com.padmakar.phonesehield.ViewModelUnitTest" \
  --tests "com.example.ExampleUnitTest"

# 4. Build Signed Release APK & Play Store App Bundle (AAB)
# Set signing environment variables first without modifying app/build.gradle.kts:
export KEYSTORE_PATH=/path/to/upload-keystore.jks
export STORE_PASSWORD=your_store_password
export KEY_PASSWORD=your_key_password

gradle :app:assembleRelease
gradle :app:bundleRelease
```

### Current Verification Status

- **Debug Build & Release Kotlin Compile**: Verified passing (`BUILD SUCCESSFUL`). Release builds enable R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) with tailored keep rules in [`app/proguard-rules.pro`](app/proguard-rules.pro) for Kotlinx Serialization, Room, `DeviceAdminReceiver`, `BroadcastReceiver`, and `Service`.
- **JVM Unit Test Suites**: **12 / 12 tests passing** across `EventMonitoringUnitTest` (4), `SecurityRepositoryAndUseCasesTest` (4), `ViewModelUnitTest` (3), and `ExampleUnitTest` (1).
- **Robolectric & Hardware Suites**: `PhoneShieldRobolectricSuiteTest` and `ExampleRobolectricTest` compile cleanly (`:app:compileDebugUnitTestKotlin`), though runtime execution in an offline build container is blocked by Robolectric's `MavenArtifactFetcher` requiring network access to download Android SDK JARs. Physical device testing should be executed locally for CameraX, `DeviceAdminReceiver`, `UsageStatsManager`, and `BiometricPrompt`.

---

## 8. Google Play Compliance Checklist

- [ ] **App Title & Copy**: Title `PhoneShield` (<= 30 chars); honest description stating local-only telemetry, consented foreground CameraX capture, and OS limitations on failed-unlock callbacks.
- [ ] **Privacy Policy & Data Safety**: Publish Privacy Policy URL and declare **zero data collected / zero data shared with third parties** in Play Console Data Safety.
- [ ] **Foreground Service Declaration**: Submit `specialUse` FGS justification & screen recording showing user-initiated monitoring toggle and persistent Stop notification.
- [ ] **Special App Access Reviews**: Complete Play Console policy forms (or verify track eligibility) for `PACKAGE_USAGE_STATS` and `BIND_DEVICE_ADMIN` (`watch-login`).
- [ ] **Media & Storage Compliance**: No broad storage permissions (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES`) are requested; vault images stay confined to `context.filesDir/intruder_vault`.
- [ ] **Closed / Internal Testing**: Validate signed `app-release.aab` across Android 8.0–16 physical devices in Light and Dark Navy themes prior to production rollout.

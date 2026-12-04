# PhoneShield — Enterprise Android Device Security & Audit Platform

<p align="left">
  <img alt="Platform" src="https://img.shields.io/badge/Platform-Android%208.0%E2%80%9316%20(API%2026%E2%80%9336)-0F172A?style=for-the-badge&logo=android&logoColor=22C55E" />
  <img alt="Language" src="https://img.shields.io/badge/Kotlin-2.4.21-0F172A?style=for-the-badge&logo=kotlin&logoColor=38BDF8" />
  <img alt="UI" src="https://img.shields.io/badge/Jetpack%20Compose-Material%203-0F172A?style=for-the-badge&logo=jetpackcompose&logoColor=38BDF8" />
  <img alt="Architecture" src="https://img.shields.io/badge/Architecture-Clean%20%2B%20MVVM%20%2B%20Hilt-0F172A?style=for-the-badge" />
  <img alt="Storage" src="https://img.shields.io/badge/Persistence-100%25%20On--Device%20(Room%20v6%20%2B%20DataStore)-0F172A?style=for-the-badge" />
  <img alt="ML" src="https://img.shields.io/badge/On--Device%20ML-ML%20Kit%20Face%20%2B%20Welford%20EDR-0F172A?style=for-the-badge" />
</p>

> **Package:** `com.padmakar.phonesehield` &nbsp;|&nbsp; **Min SDK:** `26` (Android 8.0) &nbsp;|&nbsp; **Target / Compile SDK:** `36` &nbsp;|&nbsp; **Zero Cloud Telemetry** &nbsp;|&nbsp; **[Read the Full User Manual →](USER_MANUAL.md)**

PhoneShield is a native, privacy-first Android **Endpoint Detection & Response (EDR)**, **Sensitive Permission Auditor**, **Behavioral Data Guard (Inbound Rx & Outbound Tx)**, **ML Owner Face Verification**, **Interactive Screen Time**, and anti-theft vault platform built with **Kotlin**, **Jetpack Compose (Material 3)**, **Hilt**, **Room v6**, **Preferences DataStore**, **CameraX**, **Google ML Kit Face Detection**, **WorkManager**, **NetworkStatsManager**, **UsageStatsManager**, **DeviceAdminReceiver**, and **BiometricPrompt**.

It features a radial torchlight splash reveal followed by an animated **5-slide Interactive Walkthrough** (replayable anytime), captures supported Android screen and unlock lifecycle broadcasts (`ACTION_USER_PRESENT`), verifies unlock faces locally against enrolled Owner templates using an **ML Kit + HOG + landmark geometry ensemble** at a user-configurable **50%–90% accuracy threshold**, monitors per-app **Inbound (Rx)** and **Outbound (Tx)** traffic across **Foreground / Background / Killed** states over multi-day baselines, audits installed apps for **Contacts, Camera, Location, Audio, Video, and SMS** permissions (`Needed` vs. `Optional` vs. `Not Needed`), renders an interactive **Digital Wellbeing-style Screen Time Donut Chart**, logs `DeviceAdminReceiver` callbacks, provides an **Anti-Theft Siren & Torch Strobe**, archives manual and daily auto **Audit Snapshots**, exports forensic CSV & EDR bundles, and ships with a searchable **In-App User Manual**—without remote servers, hidden bypasses, or fabricated events.

---

## App Screenshots

<p align="center">
  <em>Adaptive Material 3 Dark Navy Interface &nbsp;•&nbsp; Compact, Medium & Expanded Responsive Layouts</em>
</p>

<table>
  <thead>
    <tr>
      <th align="center">Security Dashboard</th>
      <th align="center">Activity History</th>
      <th align="center">Intruder & Unlock Vault</th>
      <th align="center">Reports & Trends</th>
    </tr>
  </thead>
  <tbody>
    <tr>
      <td align="center">
        <img src="docs/screenshots/dashboard.jpg" alt="PhoneShield Security Dashboard" width="210" />
      </td>
      <td align="center">
        <img src="docs/screenshots/activity_history.jpg" alt="PhoneShield Activity History" width="210" />
      </td>
      <td align="center">
        <img src="docs/screenshots/intruder_vault.jpg" alt="PhoneShield Intruder & Unlock Vault" width="210" />
      </td>
      <td align="center">
        <img src="docs/screenshots/reports.jpg" alt="PhoneShield Reports & Trends" width="210" />
      </td>
    </tr>
    <tr>
      <td align="center"><sub>Live Guard timer, KPI tiles, suspicious alert banner, module readiness & daily app usage</sub></td>
      <td align="center"><sub>Real-time search, date/type filter chips, <code>DETECTED</code> / <code>INFERRED</code> / capture badges</sub></td>
      <td align="center"><sub>Front-camera-only unlock capture policy, vault grid, full-screen viewer & unavailable reasons</sub></td>
      <td align="center"><sub>Daily / Weekly / Monthly breakdown bars, dual trend chart & persisted audit snapshots</sub></td>
    </tr>
  </tbody>
</table>

---

## Table of Contents

1. [User Manual (How to Use PhoneShield)](USER_MANUAL.md)
2. [Core Capabilities](#1-core-capabilities)
3. [Enterprise System Architecture](#2-enterprise-system-architecture)
   - [Layered Clean Architecture & OS Integration Diagram](#layered-clean-architecture--os-integration-diagram)
   - [Unlock Detection & Consented CameraX Capture Sequence](#unlock-detection--consented-camerax-capture-sequence)
   - [Room v4 Entity-Relationship Model](#room-v4-entity-relationship-model)
4. [Technology Stack & Verified Versions](#3-technology-stack--verified-versions)
5. [Repository & Package Structure](#4-repository--package-structure)
6. [Persistence, Security & Data Lifecycle](#5-persistence-security--data-lifecycle)
7. [Permissions & Android OS Boundaries](#6-permissions--android-os-boundaries)
8. [Build, Testing & Release Engineering](#7-build-testing--release-engineering)
9. [Google Play Compliance Checklist](#8-google-play-compliance-checklist)

---

## 1. Core Capabilities

| **Domain** | Functional Scope | Backing Android / Jetpack Mechanism |
| :--- | :--- | :--- |
| **Dashboard, Splash & Walkthrough** | CRED-style radial torchlight splash reveal, animated **5-slide Interactive Walkthrough** on first launch (replayable from User Manual & Settings), live monitoring status & duration timer, `0–100` Security Posture Audit, KPI tiles, suspicious alert banner, module readiness & Permission Audit quick card, and **Today's Screen Time** donut | `PhoneShieldSplashOverlay`, `PhoneShieldWalkthroughOverlay`, `DashboardViewModel`, `ObserveDashboardOverviewUseCase`, `DashboardScreenTimeCard`, Room `Flow` |
| **Endpoint Detection & Response (EDR)** | Weighted `0–100` EDR Risk Score, Root/Bootloader/ADB/Encryption/Patch audit, Private DNS & VPN network shield, live network/ADB/charger event sensors, paginated launcher-scoped app risk audit with Trust allowlist, and Forensic Bundle export | `EndpointEdrScanner`, `EdrViewModel`, `EdrConsoleScreen`, `PhoneShieldMonitoringService`, `ConnectivityManager` |
| **Sensitive Permission & Spoof Audit** | Dedicated permission intelligence scanner evaluating launcher-visible apps holding **Contacts, Camera, Location, Audio/Mic, Video/Media, and SMS/Call Log** (`Needed` / `Optional` / `Not Needed`), **Location Spoofing Guard** (`OP_MOCK_LOCATION`, `ACCESS_MOCK_LOCATION`, fake-GPS apps), and timestamped **Permission Change Alerts & Logs** | `SensitivePermissionAnalyzer`, `LocationSpoofingInspector`, `PermissionAuditScanner`, `PermissionMonitorCoordinator`, `PermissionAuditScreen` |
| **Behavioral Data Guard (Inbound & Outbound)** | Learns multi-day (`3+` days, `6+` samples) per-app **Inbound (Rx / Download)** and **Outbound (Tx / Upload)** baselines across **Foreground**, **Background**, and **Killed/Dormant** states; flags sudden background or killed-state spikes without poisoning clean baselines | `NetworkTelemetryReader`, `NetworkAnomalyAnalyzer`, `NetworkBehaviorMonitorCoordinator`, `NetworkTelemetryWorker`, `DataGuardComponents` |
| **ML Owner Verification & Unlock Filter** | Suppresses false alerts on owner unlocks (`Ignore Owner Unlocks`); uses **ML Kit Face Detection** (eye-roll alignment + 144-dim HOG + 16×16 luma/edge + 8-dim RBF landmark geometry) against up to `5` biometric-gated Owner templates with a **50%–90% Accuracy Threshold** slider/presets, live **Test Match**, and **This Was Me** self-training | `AndroidOwnerFaceRecognizer`, `FaceSignatureMatcher`, `UnlockMonitoringCoordinator`, `BiometricLockHelper` |
| **Interactive Screen Time Donut & Detail** | Per-day `UsageStatsManager` session computation (`queryEvents` + aggregate fallback), animated **Digital Wellbeing-style Donut Chart** with collision-free perimeter labels, tap-to-inspect slices, real `Unlocks` / `Active Apps` counters, dedicated **Screen Time Log** screen, 7-day bar chart, and paginated leaderboard | `UsageStatsReader`, `DigitalWellbeingDonutChart`, `ScreenTimeComponents`, `ScreenTimeDetailScreen`, `PeriodScreenTimeCard`, `AppUsageRecordEntity` |
| **Device Event & Anti-Theft Defense** | `SCREEN_ON`, `SCREEN_OFF`, `DEVICE_UNLOCK` (`ACTION_USER_PRESENT` only), `POWER_CONNECTED/DISCONNECTED` (Charger Unplug Guard), **Anti-Theft Siren & Torch Strobe**, and reboot reconciliation with `1200 ms` debounce | `PhoneShieldMonitoringService`, `ScreenAndUnlockReceiver`, `AntiTheftAlarmManager`, `BootCompletedReceiver` |
| **OS-Compliant Unlock Capture** | Evaluates unlock photo monitoring toggle, explicit consent, front camera hardware (`DEFAULT_FRONT_CAMERA`, rear fallback disabled), `CAMERA` permission, unlocked keyguard, FGS camera eligibility, and cooldown (`15s`–`5m`) | `UnlockMonitoringCoordinator`, `CameraXUnlockPhotoCapturer`, `AndroidUnlockCaptureEnvironment` |
| **Failed Auth Detection** | Supported failed & succeeded authentication callbacks, consecutive failed attempt tracking, configurable alert threshold (`3` / `5` / `10`) with optional Auto-Siren trigger, and activation/deactivation UI | `PhoneShieldDeviceAdminReceiver` (`watch-login` policy in `device_admin_policies.xml`) |
| **Consented Intruder Vault** | Paginated unlock & capture grid (`All`, `Photos Captured`, `Photo Unavailable`), manual foreground CameraX capture, app-private image storage, full-screen viewer, **This Was Me** owner enrollment, mark-reviewed, and single/bulk delete | `CameraXCaptureDialog`, `IntruderGalleryScreen`, `EdgeToEdgeFullScreenDialog`, `IntruderImageStorage` |
| **Activity History & CSV Export** | Full event timeline with incremental scroll/button pagination (`25`/page), real-time search, date-range & event-type filters, sort order, Event Detail inspection, and `FileProvider`-backed **CSV Export** | `ActivityHistoryViewModel`, `ObserveActivityHistoryUseCase`, `ActivityCsvExporter`, `SecurityEventDao` |
| **Reports, Trends & Audit Snapshots** | Daily (1d), Weekly (7d), and Monthly (30d) Screen Time donut + Unlock/Failed Auth `Canvas` charts, paginated app usage & archived snapshots, manual **Save Audit Snapshot**, and automatic **Daily Auto Audit** | `ReportsViewModel`, `ObserveReportsUseCase`, `SecurityCharts`, `SecurityReportEntity` |
| **In-App User Manual & Governance** | Searchable, topic-filtered **User Manual** inside the app (`?` top-bar button & Settings) with **Replay Walkthrough**, `BiometricPrompt` gate, Light / Dark Navy / System themes, high-contrast toggle, `7`/`30`/`90`-day retention, and `Compact`/`Medium`/`Expanded` layouts | `UserManualScreen`, `BiometricLockHelper`, `DataRetentionWorker`, `PhoneShieldNavHost` |

---

## 2. Enterprise System Architecture

PhoneShield enforces strict unidirectional dependency boundaries across **Presentation**, **Domain**, **Data**, and **System Integration** layers, wired by **Hilt** dependency injection.

### Layered Clean Architecture & OS Integration Diagram

```mermaid
flowchart TB
    subgraph OS["Android OS & Hardware Boundary"]
        direction LR
        SYS_BC["System Broadcasts<br/>SCREEN_ON / SCREEN_OFF / USER_PRESENT<br/>BOOT_COMPLETED / MY_PACKAGE_REPLACED"]
        DPM["DevicePolicyManager<br/>DeviceAdminReceiver (watch-login)"]
        USM["UsageStatsManager<br/>PACKAGE_USAGE_STATS"]
        CAM["CameraX Hardware<br/>DEFAULT_FRONT_CAMERA Only"]
        BIO["BiometricPrompt / Keyguard<br/>Strong / Weak / Device Credential"]
    end

    subgraph SYS["System Services, Receivers & Workers (core / service / receiver)"]
        direction LR
        SVC["PhoneShieldMonitoringService<br/>foregroundServiceType = specialUse|camera"]
        SCR["ScreenAndUnlockReceiver<br/>+ EventDeduplicator (1200ms)"]
        UMC["UnlockMonitoringCoordinator<br/>+ CameraXUnlockPhotoCapturer"]
        DAR["PhoneShieldDeviceAdminReceiver<br/>@EntryPoint(SingletonComponent)"]
        BOOT["BootCompletedReceiver<br/>Post-Reboot State Reconciliation"]
        WORK["DataRetentionWorker<br/>Periodic 24h HiltWorker"]
        NOTIF["PhoneShieldNotificationManager<br/>Channels: status (LOW), alerts (HIGH)"]
        PERM["PermissionStatusChecker<br/>Camera, Front Lens, Usage, Admin, Notif, Biometric"]
        USAGE["UsageStatsReader"]
        IMG["IntruderImageStorage<br/>filesDir/intruder_vault"]
    end

    subgraph UI["Presentation Layer (Jetpack Compose + Material 3)"]
        direction TB
        ACT["MainActivity (FragmentActivity)<br/>enableEdgeToEdge + BiometricPrompt Gate"]
        NAV["PhoneShieldNavHost<br/>Navigation Compose (@Serializable Routes)<br/>Adaptive NavigationBar / NavigationRail + EdgeToEdgeFullScreenDialog"]
        VM["ViewModels (StateFlow + SharingStarted.WhileSubscribed)<br/>MainVM | DashboardVM | ActivityHistoryVM<br/>IntruderGalleryVM | ReportsVM | SettingsVM"]
        SCREENS["5 Core Screens + Modals<br/>Dashboard | History | Intruder Vault | Reports | Settings"]
        ACT --> NAV --> SCREENS
        SCREENS <--> VM
    end

    subgraph DOM["Domain Layer (Pure Kotlin — Zero Android Imports)"]
        direction LR
        UC["Use Cases<br/>ObserveDashboardOverviewUseCase<br/>ObserveActivityHistoryUseCase<br/>ObserveIntruderGalleryUseCase<br/>ObserveReportsUseCase<br/>CreateReportSnapshotUseCase"]
        MODELS["Domain Models<br/>SecurityEvent (CaptureStatus) | IntruderPhoto<br/>AppUsageRecord | MonitoringConfiguration<br/>SecurityReportSnapshot | SecurityPreferences"]
        IFACES["Repository Interfaces<br/>SecurityRepository | PreferencesRepository"]
        UC --> MODELS
        UC --> IFACES
    end

    subgraph DATA["Data & Persistence Layer (di / data)"]
        direction LR
        REPO["Repository Implementations<br/>SecurityRepositoryImpl (@Transaction)<br/>PreferencesRepositoryImpl"]
        ROOM["PhoneShieldDatabase (Room v6 + MIGRATION_1_2 .. MIGRATION_5_6)<br/>8 Entities & 6 DAOs (incl. Data Guard Baselines, Samples & Anomalies)"]
        DS["SecurityPreferencesDataSource<br/>Jetpack Preferences DataStore (Owner Templates & ML Accuracy %)"]
        REPO --> ROOM
        REPO --> DS
    end

    SYS_BC --> SCR
    SYS_BC --> BOOT
    DPM --> DAR
    USM --> USAGE
    CAM --> UMC
    CAM --> SCREENS
    BIO --> ACT

    SVC --> SCR
    SVC --> UMC
    SVC --> NOTIF
    SVC --> IFACES
    UMC --> IFACES
    UMC --> PERM
    UMC --> IMG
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

### Unlock Detection & Consented CameraX Capture Sequence

```mermaid
sequenceDiagram
    autonumber
    actor User
    participant AndroidOS as Android OS
    participant Service as PhoneShieldMonitoringService
    participant Coordinator as UnlockMonitoringCoordinator
    participant Capturer as CameraXUnlockPhotoCapturer
    participant Repo as SecurityRepositoryImpl
    participant DB as Room v3 (SQLite)
    participant UI as Compose UI (StateFlow)

    Note over User,UI: 1. User-Initiated Foreground Session
    User->>UI: Tap "Start Monitoring"
    UI->>Service: MonitoringController.startMonitoring()
    Service->>AndroidOS: startForeground(specialUse | camera if permitted)
    Service->>AndroidOS: registerReceiver(SCREEN_ON, SCREEN_OFF, USER_PRESENT)
    Service->>Repo: updateMonitoringStarted() + recordSecurityEvent(MONITORING_STARTED)

    Note over User,UI: 2. Keyguard Unlock -> ML Owner Verification & Front-Camera Evaluation
    AndroidOS-->>Service: Intent.ACTION_USER_PRESENT
    Service->>Service: EventDeduplicator.shouldRecord(DEVICE_UNLOCK)
    Service->>Coordinator: handleDeviceUnlock(timestamp, isCameraFgsEligible)
    Coordinator->>Coordinator: Check setting, consent, front cam, permission, keyguard, FGS, cooldown, recent failed auth

    alt Clean unlock & Ignore Owner Unlocks enabled & no Owner Face enrolled
        Coordinator->>Repo: recordSecurityEvent(SKIPPED + Info) — zero false alerts
    else Capture gate passes & OS permits camera session
        Coordinator->>Capturer: captureFrontPhoto(DEFAULT_FRONT_CAMERA -> filesDir/intruder_vault/*.jpg)
        alt JPEG saved cleanly & Owner Face verification active
            Capturer-->>Coordinator: UnlockCaptureAttemptResult.Captured(path)
            Coordinator->>Coordinator: ML Kit Face Detection + HOG/Geometry Match vs Owner Accuracy %
            alt Similarity >= Owner Accuracy Threshold % (OwnerMatched)
                Coordinator->>Coordinator: Delete temp frame immediately
                Coordinator->>Repo: recordSecurityEvent(DEVICE_UNLOCK, INFO, score%)
            else Below Threshold or Failed Auth (StrangerDetected)
                Coordinator->>Repo: recordIntruderPhotoWithEvent(INTRUDER_CAPTURE, HIGH) + Stranger Alert
                Repo->>DB: withTransaction { insert photo + insert linked event }
            end
        else OS denied, camera in use, closed, or error
            Capturer-->>Coordinator: Unavailable(reason) / Failed(reason)
            Coordinator->>Repo: recordSecurityEvent(PHOTO_UNAVAILABLE / FAILED + reason)
            Repo->>DB: Insert unlock event with failure reason
        end
    else Pre-check blocked (disabled / no consent / no front cam / FGS blocked / cooldown)
        Coordinator->>Repo: recordSecurityEvent(SKIPPED / PHOTO_UNAVAILABLE + reason)
        Repo->>DB: Insert unlock event with transparent status
    end
    DB-->>UI: Dashboard, Activity History & Intruder Vault Flows update immediately
```

### Room v6 Entity-Relationship Model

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
        TEXT captureStatus "Nullable: CAPTURED | PHOTO_UNAVAILABLE | SKIPPED | FAILED"
        TEXT captureFailureReason "Nullable OS/policy reason"
        TEXT photoPath "Nullable private vault JPEG path"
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

    APP_NETWORK_BASELINES {
        TEXT packageName PK
        TEXT appName
        INTEGER distinctDaysCount
        INTEGER sampleCount
        REAL meanBackgroundTxBytes
        REAL meanKilledTxBytes
        REAL meanBackgroundRxBytes
        REAL meanKilledRxBytes
        INTEGER lastKilledTxBytes
        INTEGER lastKilledRxBytes
        INTEGER isAllowlisted
    }

    NETWORK_DATA_SAMPLES {
        INTEGER id PK
        TEXT packageName
        INTEGER windowEndMillis
        INTEGER foregroundTxBytes
        INTEGER backgroundTxBytes
        INTEGER killedStateTxBytes
        INTEGER foregroundRxBytes
        INTEGER backgroundRxBytes
        INTEGER killedStateRxBytes
        TEXT dominantState "FOREGROUND | BACKGROUND | KILLED"
    }

    NETWORK_ANOMALIES {
        INTEGER id PK
        TEXT packageName
        TEXT stateAtTransmission
        TEXT direction "OUTBOUND | INBOUND | COMBINED"
        INTEGER observedTxBytes
        INTEGER observedRxBytes
        TEXT severity
        INTEGER isAcknowledged
    }

    SECURITY_EVENTS ||--o| INTRUDER_PHOTOS : "associates"
    APP_NETWORK_BASELINES ||--o{ NETWORK_DATA_SAMPLES : "aggregates"
    APP_NETWORK_BASELINES ||--o{ NETWORK_ANOMALIES : "triggers"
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
| **Camera, ML & Media** | CameraX (`core`, `camera2`, `lifecycle`, `view`), ML Kit (`face-detection`), & Coil Compose | `1.5.0`, `16.1.7`, & `2.7.0` |
| **Background & Security** | WorkManager (`work-runtime-ktx`) & Biometric (`androidx.biometric`) | `2.10.1` & `1.1.0` |
| **Testing** | JUnit 4 / Coroutines Test / Robolectric / Compose UI Test | `4.13.2` / `1.10.2` / `4.16.1` |

---

## 4. Repository & Package Structure

> **Platform Namespace Note**: Per build environment layout conventions, `namespace` remains `com.example` (hosting `MainActivity` and generated `R`), while the Android `applicationId` is `com.padmakar.phonesehield` and all PhoneShield application modules reside under `com.padmakar.phonesehield`.

```text
.github/workflows/android-ci.yml                 # GitHub Actions CI/CD (Build, Lint, Tests & Signed Release)
USER_MANUAL.md                                   # Complete GitHub User Manual & EDR Operations Guide
docs/screenshots/                                # README UI preview assets (excluded from APK)
app/src/
├── main/
│   ├── AndroidManifest.xml                      # specialUse|camera FGS, DeviceAdmin, BootReceiver, Launcher Queries
│   ├── java/
│   │   ├── com/example/
│   │   │   └── MainActivity.kt                  # FragmentActivity host + enableEdgeToEdge()
│   │   └── com/padmakar/phonesehield/
│   │       ├── PhoneShieldApp.kt                # @HiltAndroidApp + HiltWorkerFactory + Retention schedule
│   │       ├── core/
│   │       │   ├── camera/
│   │       │   │   ├── AndroidOwnerFaceRecognizer.kt     # ML Kit landmark alignment + HOG + geometry extraction
│   │       │   │   ├── FaceSignatureMatcher.kt           # Weighted ensemble similarity & configurable threshold
│   │       │   │   └── UnlockPhotoCaptureManager.kt      # UnlockMonitoringCoordinator + CameraX capturer
│   │       │   ├── edr/
│   │       │   │   ├── EndpointEdrScanner.kt             # Device integrity, Network/DNS, Launcher App Risk Audit
│   │       │   │   └── SensitivePermissionAnalyzer.kt    # Contacts/Camera/Location/Audio/Video/SMS Need Classifier
│   │       │   ├── export/ActivityCsvExporter.kt         # FileProvider CSV activity export
│   │       │   ├── network/
│   │       │   │   ├── NetworkTelemetryReader.kt         # NetworkStatsManager Rx/Tx + Foreground/Bg/Killed split
│   │       │   │   ├── NetworkAnomalyAnalyzer.kt         # Multi-day Welford baseline & bidirectional spike detector
│   │       │   │   └── NetworkBehaviorMonitorCoordinator.kt
│   │       │   ├── notification/PhoneShieldNotificationManager.kt
│   │       │   ├── security/{AntiTheftAlarmManager,BiometricLockHelper,PermissionStatusChecker}.kt
│   │       │   ├── storage/IntruderImageStorage.kt
│   │       │   ├── usage/UsageStatsReader.kt             # Per-day Screen Time & UsageStatsManager reader
│   │       │   └── work/{DataRetentionWorker,NetworkTelemetryWorker}.kt
│   │       ├── data/
│   │       │   ├── local/
│   │       │   │   ├── PhoneShieldDatabase.kt   # Room v6 + MIGRATION_1_2 .. MIGRATION_5_6
│   │       │   │   ├── SecurityTypeConverters.kt
│   │       │   │   ├── dao/{AppUsageRecord,IntruderPhoto,MonitoringConfiguration,NetworkTelemetry,SecurityEvent,SecurityReport}Dao.kt
│   │       │   │   ├── entity/{AppUsageRecord,IntruderPhoto,MonitoringConfiguration,NetworkTelemetryEntities,SecurityEvent,SecurityReport}Entity.kt
│   │       │   │   └── datastore/SecurityPreferencesDataSource.kt
│   │       │   ├── mapper/SecurityMappers.kt
│   │       │   └── repository/{PreferencesRepositoryImpl,SecurityRepositoryImpl}.kt
│   │       ├── di/{DataStoreModule,DatabaseModule,RepositoryModule}.kt
│   │       ├── domain/
│   │       │   ├── model/{EdrModels,NetworkBehaviorModels,PermissionAuditModels,SecurityModels}.kt
│   │       │   ├── repository/{PreferencesRepository,SecurityRepository}.kt
│   │       │   └── usecase/{ObserveDashboardOverviewUseCase,SecurityUseCases}.kt
│   │       ├── receiver/{BootCompletedReceiver,PhoneShieldDeviceAdminReceiver,ScreenAndUnlockReceiver}.kt
│   │       ├── service/{MonitoringController,PhoneShieldMonitoringService}.kt
│   │       └── ui/
│   │           ├── components/                  # Hero cards, ScreenTimeComponents, Canvas charts, Splash, Walkthrough, dialogs
│   │           ├── navigation/{MainViewModel,PhoneShieldDestination,PhoneShieldNavHost}.kt
│   │           ├── screens/
│   │           │   ├── dashboard/{DashboardScreen,DashboardViewModel}.kt
│   │           │   ├── edr/{DataGuardComponents,EdrConsoleComponents,EdrConsoleScreen,EdrViewModel}.kt
│   │           │   ├── history/{ActivityHistoryScreen,ActivityHistoryViewModel}.kt
│   │           │   ├── gallery/{IntruderGalleryScreen,IntruderGalleryViewModel,CameraXCaptureDialog}.kt
│   │           │   ├── manual/UserManualScreen.kt
│   │           │   ├── permissions/{PermissionAuditScreen,PermissionAuditViewModel}.kt
│   │           │   ├── reports/{ReportsScreen,ReportsViewModel}.kt
│   │           │   ├── screentime/ScreenTimeDetailScreen.kt
│   │           │   └── settings/{SettingsScreen,SettingsViewModel}.kt
│   │           └── theme/{Color,Shape,Theme,Type}.kt
│   └── res/
│       ├── drawable/                            # Hero banner art, vault empty illustration, adaptive foreground
│       ├── font/                                # space_grotesk.ttf, inter.ttf, jetbrains_mono.ttf
│       ├── mipmap-*/                            # Custom adaptive & round PhoneShield launcher icons
│       ├── values/strings.xml                   # Externalized UI strings
│       └── xml/{backup_rules,data_extraction_rules,device_admin_policies,file_paths}.xml
└── test/java/com/padmakar/phonesehield/
    ├── EdrScoringAndModelUnitTest.kt
    ├── EventMonitoringUnitTest.kt
    ├── FaceSignatureMatcherTest.kt
    ├── NetworkAnomalyAnalyzerTest.kt
    ├── ScreenTimeDonutGeometryTest.kt
    ├── SecurityRepositoryAndUseCasesTest.kt
    ├── SensitivePermissionAnalyzerTest.kt
    ├── UnlockMonitoringCoordinatorTest.kt
    ├── ViewModelUnitTest.kt
    └── PhoneShieldRobolectricSuiteTest.kt
```

---

## 5. Persistence, Security & Data Lifecycle

- **Zero Cloud Transmission**: PhoneShield uses no remote analytics, telemetry, or cloud sync backends. All data remains strictly local on the device.
- **Backup Hardening**: `android:allowBackup="false"` is configured in [`AndroidManifest.xml`](app/src/main/AndroidManifest.xml), and both [`backup_rules.xml`](app/src/main/res/xml/backup_rules.xml) and [`data_extraction_rules.xml`](app/src/main/res/xml/data_extraction_rules.xml) explicitly exclude `intruder_vault/` and `phoneshield_security.db` from cloud backups and device transfers.
- **Transactional Integrity**: Intruder capture linking (`recordIntruderPhotoWithEvent`), retention cleanup (`enforceRetentionCleanup`), and full app wipes (`clearAllAppData`) execute inside Room `withTransaction` blocks paired with `IntruderImageStorage` file cleanup.
- **Non-Destructive Schema Evolution**: Database schema migrations (`MIGRATION_1_2`, `MIGRATION_2_3`, `MIGRATION_3_4`, `MIGRATION_4_5`, and `MIGRATION_5_6`) preserve existing security logs, configuration, audit snapshots, Data Guard Inbound/Outbound baselines, and vault associations across upgrades.
- **Automated Retention & Telemetry**: `DataRetentionWorker` schedules a 24-hour `PeriodicWorkRequest` to purge expired records, while `NetworkTelemetryWorker` runs periodic 4-hour `NetworkStatsManager` baseline sweeps.
- **Biometric App Lock**: When enabled, `MainViewModel` locks the UI shell on cold launch and whenever `MainActivity` moves to the background (`onStop`), requiring `BiometricPrompt` authentication (`BIOMETRIC_WEAK or DEVICE_CREDENTIAL`) before rendering sensitive logs or vault photos.

---

## 6. Permissions & Android OS Boundaries

| Permission / Policy | Usage & User Flow | Transparent OS Limitation |
| :--- | :--- | :--- |
| `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_SPECIAL_USE` & `FOREGROUND_SERVICE_CAMERA` | User-initiated monitoring service (`PhoneShieldMonitoringService`) with persistent notification and **Stop** action; arms `camera` FGS type only when unlock photo monitoring, consent, `CAMERA` permission, and front lens are available | Android 14+ restricts background camera FGS activation; OEM battery savers or Android 12+ `BOOT_COMPLETED` rules may interrupt background restarts, in which case `PHOTO_UNAVAILABLE` is logged |
| `BIND_DEVICE_ADMIN` (`watch-login`) | Optional admin activation for `onPasswordFailed` / `onPasswordSucceeded` callbacks | Never reads PIN/password/pattern; Android 10+ and OEM lockscreens may restrict or throttle `onPasswordFailed` callbacks |
| `CAMERA` | Front-camera-only (`DEFAULT_FRONT_CAMERA`) CameraX capture inside Intruder Vault and unlock monitoring under explicit user consent (rear fallback disabled) | Android may deny camera access from background/service states or when another app holds the sensor; PhoneShield never uses Accessibility, overlays, or hidden activities to bypass OS rules |
| `PACKAGE_USAGE_STATS` | Optional daily/weekly foreground app usage aggregation via `UsageStatsManager` | Protected permission requiring manual System Settings toggle; reports OS buckets rather than continuous spying |
| `POST_NOTIFICATIONS` | Runtime request on Android 13+ for monitoring status & high-severity unlock alerts | Graceful silent logging continues in Room if denied |
| `USE_BIOMETRIC` | Optional app launch & resume lock gate via `BiometricPrompt` | Requires device screen lock / biometric enrollment in Android Settings |

---

## 7. Build, Testing & Release Engineering

### Common Gradle Tasks

> Always use `gradle` in this container environment (`./gradlew` is not used).

```bash
# 1. Compile Debug APK
gradle :app:assembleDebug

# 2. Verify Release Kotlin Compilation & KSP Codegen
gradle :app:compileReleaseKotlin

# 3. Run Pure-JVM Unit Tests (ML Face Matcher, Data Guard Analyzer, Permission Audit, Donut Geometry, Repositories, Use Cases, Unlock Coordinator, ViewModels)
gradle :app:testDebugUnitTest \
  --tests "com.padmakar.phonesehield.SensitivePermissionAnalyzerTest" \
  --tests "com.padmakar.phonesehield.ScreenTimeDonutGeometryTest" \
  --tests "com.padmakar.phonesehield.FaceSignatureMatcherTest" \
  --tests "com.padmakar.phonesehield.UnlockMonitoringCoordinatorTest" \
  --tests "com.padmakar.phonesehield.NetworkAnomalyAnalyzerTest" \
  --tests "com.padmakar.phonesehield.SecurityRepositoryAndUseCasesTest" \
  --tests "com.padmakar.phonesehield.EdrScoringAndModelUnitTest" \
  --tests "com.padmakar.phonesehield.EventMonitoringUnitTest" \
  --tests "com.padmakar.phonesehield.ViewModelUnitTest"

# 4. Build Signed Release APK & Play Store App Bundle (AAB)
# Set signing environment variables first without modifying app/build.gradle.kts:
export KEYSTORE_PATH=/path/to/upload-keystore.jks
export STORE_PASSWORD=your_store_password
export KEY_PASSWORD=your_key_password

gradle :app:assembleRelease
gradle :app:bundleRelease
```

### CI/CD Pipeline (GitHub Actions)

The repository includes an automated pipeline at [`.github/workflows/android-ci.yml`](.github/workflows/android-ci.yml) running on **Ubuntu**, **JDK 21 (Temurin)**, and **Gradle 9.3.1**:

1. **`verify-and-test`** *(runs on pushes & PRs to `main` / `develop`, `v*` tags, and manual dispatch)*:
   - Restores `debug.keystore` from `debug.keystore.base64`
   - Runs `gradle :app:assembleDebug :app:compileReleaseKotlin`
   - Runs Android Lint (`gradle :app:lintDebug`) and all JVM + Robolectric suites (`gradle :app:testDebugUnitTest`)
   - Uploads test XML/HTML reports, Lint reports, and the debug APK as workflow artifacts
2. **`release-build`** *(runs on `v*` tags or manual dispatch with `build_release: true`)*:
   - Decodes upload keystore and builds R8-minified, resource-shrunk signed release outputs (`:app:assembleRelease :app:bundleRelease`)
   - Uploads `.apk`, `.aab`, and ProGuard `mapping.txt` artifacts, and publishes tag releases automatically
   - Required GitHub Actions repository secrets for release signing: `KEYSTORE_BASE64`, `STORE_PASSWORD`, `KEY_PASSWORD`

### Verification Coverage

- **Debug Build, Lint & Release Kotlin Compile**: Verified with `:app:assembleDebug`, `:app:lintDebug`, and `:app:compileReleaseKotlin`. Release builds enable R8 (`isMinifyEnabled = true`, `isShrinkResources = true`) with tailored keep rules in [`app/proguard-rules.pro`](app/proguard-rules.pro) for Kotlinx Serialization, Room, `DeviceAdminReceiver`, `BroadcastReceiver`, ML Kit, and `Service`.
- **Pure-JVM Unit Test Suites (9 Test Classes)**:
  - `SensitivePermissionAnalyzerTest`: word-boundary package/title classification across app categories, Needed vs. Optional vs. Not Needed verdicts for Contacts, Camera, Location, Audio, Video, and SMS/Call Log, plus allowlist handling.
  - `ScreenTimeDonutGeometryTest`: Digital Wellbeing donut segment capping (`Other` aggregation), perimeter radial angle sweeps, tap hit-testing, and `hr, min` formatting.
  - `FaceSignatureMatcherTest`: luma/edge invariance, horizontal front-camera mirroring, ML ensemble 24×24 HOG + 8-dim landmark geometry scoring, and strict vs. relaxed threshold verification.
  - `UnlockMonitoringCoordinatorTest`: consent/toggle gating, clean owner silent unlock, ML matched-owner temp deletion vs. stranger alert, custom ML accuracy threshold propagation, failed-auth window trigger, missing front camera / denied permission checks, and cooldown handling.
  - `NetworkAnomalyAnalyzerTest`: multi-day (`3` days / `6` samples) baseline calibration, Killed & Background **Outbound (Tx)**, **Inbound (Rx)**, and **Combined** anomaly detection, Welford non-poisoning on spikes, allowlist suppression, and overlapping-window deduplication.
  - `SecurityRepositoryAndUseCasesTest`: transactional photo/event recording, unlock filtering, retention purge, per-day Screen Time & period reporting, and full wipe.
  - `EdrScoringAndModelUnitTest` & `EventMonitoringUnitTest`: EDR posture scoring, event dispatch, and duplicate suppression within the debounce window.
  - `ViewModelUnitTest`: pagination across Activity History (`25`/page), Intruder Vault (`12`/page), EDR Findings (`10`/page), Data Guard (`20`/page), Reports, `ownerMatchThresholdPercent`, and `hasCompletedWalkthrough` persistence.
- **Robolectric & Hardware Suites**: `PhoneShieldRobolectricSuiteTest` (including `MIGRATION_1_2` .. `MIGRATION_5_6`) and `ExampleRobolectricTest` compile cleanly (`:app:compileDebugUnitTestKotlin`); CI runners execute the full Robolectric DB/UI suite while physical devices validate CameraX, ML Kit live frames, `NetworkStatsManager`, `DeviceAdminReceiver`, `UsageStatsManager`, and `BiometricPrompt`.

---

## 8. Google Play Compliance Checklist

- [ ] **App Title & Copy**: Title `PhoneShield` (<= 30 chars); transparent description detailing local-only telemetry, consented front-camera-only capture, and OS limitations on failed-unlock and background camera callbacks.
- [ ] **Privacy Policy & Data Safety**: Publish Privacy Policy URL and declare **zero data collected / zero data shared with third parties** in Play Console Data Safety.
- [ ] **Foreground Service Declaration**: Submit `specialUse` and `camera` FGS justifications & screen recording demonstrating the user-initiated monitoring toggle, explicit consent, and persistent **Stop** notification.
- [ ] **Special App Access Reviews**: Complete Play Console policy forms for `PACKAGE_USAGE_STATS` and `BIND_DEVICE_ADMIN` (`watch-login`).
- [ ] **Media & Storage Compliance**: No broad storage permissions (`READ_EXTERNAL_STORAGE` / `READ_MEDIA_IMAGES`) are requested; vault images remain confined to `context.filesDir/intruder_vault`.
- [ ] **Closed / Internal Testing**: Validate signed `app-release.aab` across Android 8.0–16 devices in Light and Dark Navy themes (portrait, landscape, gesture/3-button navigation, and tablet layouts) prior to production rollout.

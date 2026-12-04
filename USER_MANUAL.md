# PhoneShield — Complete User Manual & EDR Operations Guide

> **In-App Guide:** You can also open this manual anytime inside PhoneShield by tapping the **`?`** icon in the top bar or going to **Settings → Privacy & Application Info → User Manual & Guide**.

---

## Table of Contents

1. [Overview & Interactive Walkthrough](#1-overview--interactive-walkthrough)
2. [First-Time Setup Checklist (5 Steps)](#2-first-time-setup-checklist-5-steps)
3. [Dashboard (Home) & Security Posture Score](#3-dashboard-home--security-posture-score)
4. [Interactive Screen Time Donut & App Breakdown](#4-interactive-screen-time-donut--app-breakdown)
5. [Endpoint Detection & Response (EDR Console)](#5-endpoint-detection--response-edr-console)
6. [Sensitive Permission Audit (Needed vs. Not Needed)](#6-sensitive-permission-audit-needed-vs-not-needed)
7. [Behavioral App Data Guard (Inbound Rx & Outbound Tx)](#7-behavioral-app-data-guard-inbound-rx--outbound-tx)
8. [ML Owner Face Verification, Accuracy & Intruder Vault](#8-ml-owner-face-verification-accuracy--intruder-vault)
9. [Anti-Theft Siren, Torch Strobe & Charger Unplug Guard](#9-anti-theft-siren-torch-strobe--charger-unplug-guard)
10. [Activity Ledger, Pagination & CSV Export](#10-activity-ledger-pagination--csv-export)
11. [Reports, Trends & Saved Audit Snapshots](#11-reports-trends--saved-audit-snapshots)
12. [Settings, Biometric Lock & Data Retention](#12-settings-biometric-lock--data-retention)
13. [Permissions Reference & OS Limitations](#13-permissions-reference--os-limitations)
14. [OEM Battery Optimization Tips](#14-oem-battery-optimization-tips)
15. [Safe Uninstall Guide & FAQ](#15-safe-uninstall-guide--faq)

---

## 1. Overview & Interactive Walkthrough

**PhoneShield** is a privacy-first, 100% on-device Android security telemetry, Screen Time, Sensitive Permission Audit, anti-theft, and **Endpoint Detection & Response (EDR)** application.

- **Animated Interactive Walkthrough:** On your first launch (after the CRED-style torchlight spotlight splash), PhoneShield presents a **5-slide animated tour** introducing Device Shield, ML Owner Face Verification, Behavioral Data Guard, Sensitive Permission Audit, and Interactive Screen Time. You can swipe through, tap **Skip** or **Get Started**, and **Replay Walkthrough** anytime from **User Manual** or **Settings → Privacy & Application Info**.
- **Zero Cloud Telemetry:** All security events, Screen Time buckets, EDR assessments, permission audits, and intruder photos remain strictly inside app-private storage (`SQLite / Room` + `DataStore` + `filesDir/intruder_vault`).
- **Play-Policy Compliant:** Uses standard Android Foreground Services, `CameraX`, `UsageStatsManager`, `DeviceAdminReceiver`, `BiometricPrompt`, and launcher-scoped package queries (`ACTION_MAIN` / `CATEGORY_LAUNCHER`)—with no Accessibility abuse, no hidden overlays, and no `QUERY_ALL_PACKAGES`.

---

## 2. First-Time Setup Checklist (5 Steps)

Follow these five steps after installing PhoneShield so every defense and analytics module is active:

1. **Start Device Monitoring:**
   - Open **Home** and tap **Start Monitoring**.
   - Grant **Notifications** (Android 13+) when prompted so the persistent monitoring notification and high-severity security alerts appear.
2. **Grant Camera & Unlock Capture Consent (Optional Intruder Defense):**
   - Go to **Settings → Permissions & Device Admin → Request Camera**.
   - Toggle **Unlock Photo Monitoring** ON and accept the **Explicit User Capture Consent** dialog.
3. **Grant Usage Access (For Screen Time):**
   - Go to **Settings → Permissions & Device Admin → Open Usage Access**.
   - Find **PhoneShield** in Android's **Usage data access** list and switch it **ON**.
4. **Activate Device Admin (For Failed Unlock Callbacks):**
   - Go to **Settings → Permissions & Device Admin → Activate Device Admin**.
   - Confirm activation on the Android Device Administrator screen.
5. **Enable Biometric App Lock (Recommended):**
   - Go to **Settings → Appearance & Security → Biometric App Lock** and turn it **ON**.
   - PhoneShield will require fingerprint, face, or device PIN whenever opened or resumed from the background.

---

## 3. Dashboard (Home) & Security Posture Score

The **Home** screen gives you an at-a-glance summary of live device protection:

- **Shield Hero Card:** Shows whether monitoring is active, live session duration, quick **Start / Stop Monitoring** controls, **Stop Siren** (when an alarm is active), and **Open Endpoint EDR**.
- **Security Posture Audit (`0–100`):** Evaluates device screen lock, biometric hardware, monitoring service state, Device Admin, Usage Access, Camera readiness, and unreviewed intruder photos. Tap any actionable check item to fix it.
- **KPI Metric Tiles:** Displays total logged events, suspicious incidents, intruder captures, and saved audit snapshots.
- **Today's Screen Time Card:** Summarizes today's total screen time, active app count, unlock count, and proportional top-app share bar.
- **Protection Modules & Recent Timeline:** Shows readiness badges (`Armed`, `Active`, `Standby`, `Action`) and your most recent security events.

---

## 4. Interactive Screen Time Donut & App Breakdown

PhoneShield renders a **Digital Wellbeing-style interactive donut chart** showing how much time you spend across every app on your device:

- **Home (`Today's Screen Time` Donut):**
  - Displays a multi-colored **animated clockwise donut ring** with non-clipping perimeter app labels (`Other` groups smaller apps automatically) around **Today's** total duration in the center.
  - **Tap any Donut Slice or Label:** Highlights that app slice and shows its exact duration and percentage share right inside the center hub.
  - **Live Counters Below the Ring:** Shows today's **Unlocks** and **Active Apps** side by side.
  - **Dedicated Breakdown Screen:** Tap **View App Breakdown** (or **Reports → Open Screen Time Log**) to open the full `Screen Time Log` window listing every app used today, exact durations, share percentages, and last-used timestamps.
- **Reports (`Screen Time & App Usage`):**
  - Switch between **Daily (1d)**, **Weekly (7d)**, and **Monthly (30d)** periods to see period donuts, **Daily Average**, **Top App**, a **7-day bar chart**, and the paginated leaderboard.
- **Manual Refresh:**
  - Pull-to-refresh on **Home** or tap **Refresh Usage** in **Reports** to pull the latest per-day foreground intervals from Android `UsageStatsManager`.

> **Note:** Android only grants app usage statistics after **Usage Access (`PACKAGE_USAGE_STATS`)** is enabled in System Settings. PhoneShield syncs each calendar day into its own bucket so multi-day reports never inflate today's screen time.

---

## 5. Endpoint Detection & Response (EDR Console)

Open **Home → Endpoint EDR** to launch the on-device EDR Console:

### A. Live EDR Risk Score (`0–100`) & Posture Level
Combines **Device Integrity Checks**, **Network & Live Sensors**, and **Installed App Risk Audits** into a single weighted risk level (`Low`, `Elevated`, `High`, or `Critical`).

### B. Device Integrity Checks
| Check | What It Inspects |
| :--- | :--- |
| **Root / Bootloader / Test-Keys** | Checks `ro.debuggable`, `test-keys`, `su` binaries, and verified boot state |
| **USB Debugging (ADB)** | Flags when `Settings.Global.ADB_ENABLED` is turned ON |
| **Developer Options** | Flags active Developer Mode |
| **File-Based Encryption & Screen Lock** | Verifies storage encryption and `KeyguardManager.isDeviceSecure` |
| **Android Security Patch Age** | Evaluates `Build.VERSION.SECURITY_PATCH` age for outdated patch risk |

### C. Live Network & Sensor Monitor
- Tracks **Network Transport** (`Wi-Fi`, `Cellular`, `Ethernet`, `Offline`), **VPN Shield** status, and **Private DNS** (DNS-over-TLS) state (`Strict`, `Automatic`, or `Off`).
- While Monitoring is active, `PhoneShieldMonitoringService` listens in real time for **Network changes**, **ADB Debugging toggle changes**, and **Power / Charger connect-disconnect** events.

### D. Installed App Risk Audit & Trusted Allowlist
- Scans launcher-visible installed apps for:
  - **Sideloaded / Unknown Installer:** Installed outside Google Play or trusted system stores.
  - **Sensitive Permissions:** Accessibility Services, Display Over Other Apps (`SYSTEM_ALERT_WINDOW`), Request Install Packages, Background Location, Camera, Microphone, Contacts, or Call/SMS access.
- **Trust Allowlist:** Tap **Trust** on any verified app (for example an enterprise app or trusted open-source store app) to mark it trusted and recalculate your EDR Risk Score immediately.
- **Inspect / Uninstall Actions:** Tap **App Info** to jump directly to Android App Settings to review permissions, force-stop, or uninstall a suspicious app.

### E. Forensic Bundle Export
Tap **Export Forensic Bundle** at the top of the EDR Console to share or save a complete JSON/text snapshot containing device posture, network state, recent events, and flagged app risk findings.

---

## 6. Sensitive Permission Audit (Needed vs. Not Needed)

Open **Home → Sensitive Permission Audit** (or the **Permission Audit** shortcut inside **Endpoint EDR**) to see which installed apps hold sensitive permissions and whether they actually need them:

### A. Audited Sensitive Permission Groups
- **Contacts** (`READ_CONTACTS`, `WRITE_CONTACTS`)
- **Camera** (`CAMERA`)
- **Location** (`ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_BACKGROUND_LOCATION`)
- **Audio / Microphone** (`RECORD_AUDIO`)
- **Video / Visual Media** (`READ_MEDIA_VIDEO`, `READ_MEDIA_IMAGES`, `READ_EXTERNAL_STORAGE`)
- **SMS & Call Log** (`READ_SMS`, `RECEIVE_SMS`, `READ_CALL_LOG`, `PROCESS_OUTGOING_CALLS`)

### B. Need Verdict Classification
PhoneShield analyzes each app's functional category (e.g., Camera/Photo app, Messaging, Maps/Delivery, Banking/Payments, Utility/Calculator, Wallpaper, Games) and assigns a verdict per permission:
- **Needed:** Core to what the app does (e.g., Camera for a scanner/video app, Location for maps/cab/delivery apps, Contacts for a dialer or messenger).
- **Optional:** Useful extra convenience, not strictly required (e.g., Camera for QR codes in a shopping/banking app, Location for store finders).
- **Not Needed (Flagged):** Unnecessary / over-privileged access for that app type (e.g., a calculator, flashlight, wallpaper, offline game, or PDF reader holding Contacts, Microphone, Camera, or Background Location).

### C. Location Spoofing Guard
- PhoneShield checks installed launcher apps for `ACCESS_MOCK_LOCATION`, known fake-GPS utilities, legacy mock-location settings, and active Android **Mock Location App (`OP_MOCK_LOCATION`)** assignments in **Developer Options**.
- When clean, **Location Spoofing Guard** shows **No Spoofing**; when an active or capable spoofer is found, PhoneShield highlights it with **App Settings** and **Developer Options** shortcuts and logs an EDR / Alert event.

### D. Timestamped Permission Change Alerts & Taking Action
- **Real-Time Permission Change Log:** PhoneShield indexes granted sensitive permissions and detects when any app gains or revokes **Contacts, Camera, Location, Audio, Video/Media, or SMS** access (on package install/update, service checks, or screen refresh). Open **Alert Log** inside **Sensitive Permission & Spoof Audit** (or **Activity → Permission Alert**) to inspect **which app** took **which permission** and **when**.
- Filter tabs let you inspect **Not Needed**, **Optional**, **All Sensitive**, or specific groups (**Contacts**, **Camera**, **Location**, **Audio**, **Video & Media**, **SMS & Calls**).
- Tap **Revoke / Manage** on any flagged app to open Android's **App Info → Permissions** page and deny the unnecessary permission immediately, or tap **Mark Expected** if your workflow intentionally uses that permission.

---

## 7. Behavioral App Data Guard (Inbound Rx & Outbound Tx)

Open **Endpoint EDR → Data Guard** tab to monitor how every installed app uses mobile/Wi-Fi data even when you are not actively using it:

### A. Multi-Day Learning & Active Guard
- **Calibration Phase (First 3 Days / 6+ Samples):** PhoneShield silently profiles each app's normal **Outbound (Tx / Upload)** and **Inbound (Rx / Download)** volumes via Android `NetworkStatsManager` (`NetworkTelemetryWorker` runs automatically every 4 hours, or tap **Sample Telemetry Now**).
- **Active Guard Phase:** Once an app completes 3 distinct days and 6+ samples, PhoneShield compares future sweeps against its clean Welford statistical baseline (`mean` + `stdDev` + `max`). Anomalous spikes never poison the clean baseline.

### B. Understanding Execution States & Traffic Directions
| Metric | What It Means |
| :--- | :--- |
| **Outbound (Tx ↑)** | Data **sent / uploaded** from your phone by the app to remote servers. |
| **Inbound (Rx ↓)** | Data **received / downloaded** into your phone by the app. |
| **Fg (Foreground)** | Traffic while the app is open on screen in active use. |
| **Bg (Background)** | Traffic while minimized/running background services (normal for music/sync, suspicious if unexpectedly huge). |
| **Killed (Dormant)** | Traffic when the app has **not been opened recently or was closed/dormant** (`lastTimeUsed` idle / dormant standby bucket). Sudden large **Killed Tx** (data exfiltration) or **Killed Rx** (silent payload downloads) trigger **CRITICAL** Data Guard anomalies. |

### C. Inspecting Problem Apps
- Suspicious spikes appear at the top under **Detected Network Anomalies** with exact **Outbound (Tx ↑)** and **Inbound (Rx ↓)** vs. baseline average numbers, plus **Acknowledge**, **App Details**, and **Allowlist App** actions.
- Tap any app card in the Data Guard list (filterable by **Killed & Active**, **Active Guard**, **Learning**, or **All Apps**) to open its historical window log broken down by **Killed / Bg / Fg**, **Outbound vs. Inbound**, and **Wi-Fi vs. Mobile**.

---

## 8. ML Owner Face Verification, Accuracy & Intruder Vault

PhoneShield avoids false alarms when **you** unlock your own phone, while catching unauthorized users—even if they somehow know your PIN:

### A. Smart Owner vs. Stranger Unlock Filter
1. **Ignore Owner Unlocks (ON by default):** Clean first-try unlocks (`0` recent failed attempts) stay silent when no Owner Face profile is enrolled, eliminating annoying self-alerts.
2. **Enrolling Your Owner Face (Protected by Fingerprint/PIN):**
   - Go to **Settings → Owner Face Profile → Enroll Owner Face** (or **Intruders → Enroll My Face**).
   - Capture 1–3 angles in normal lighting. **Google ML Kit Face Detection** aligns facial eye landmarks, extracts an on-device **HOG + Luma/Edge + Landmark Geometry** mathematical signature, and **deletes the enrollment photo immediately**.
3. **Configurable ML Accuracy Threshold (`50%`–`90%`, Default `65%`):**
   - Use the **ML Accuracy Threshold** slider or preset chips (**55% Relaxed**, **65% Balanced**, **75% Strict**, **85% High**) in **Settings**.
   - Tap **Test Match** in Settings to capture a quick front-camera test frame and view your live ML similarity `%` vs. your threshold.
   - During unlocks: if similarity `>=` threshold, the temp frame is deleted and logged silently (`INFO`); if `<` threshold (or following a failed PIN), PhoneShield saves the photo to **Intruder Vault** and sends a `HIGH` **Stranger Unlock** alert.
4. **"This Was Me" Quick Training:** If an unlock photo inside Intruder Vault was actually you in new lighting, open the photo and tap **This Was Me (Add to Owner Profile)** to enroll that lighting angle and dismiss the false alert.

### B. Vault Filtering & `PHOTO_UNAVAILABLE` Transparency
- **Verified Unlock Trigger & Front-Cam Policy:** Capture attempts run **only** on `Intent.ACTION_USER_PRESENT` using `DEFAULT_FRONT_CAMERA` (rear fallback permanently disabled), governed by cooldown (`15s` – `5m`).
- **Filtering & Pagination:** Open **Intruders** to filter by **All Unlock & Capture**, **Photos Captured**, or **Photo Unavailable**, loaded smoothly in pages of `12` with **Load More** / auto-scroll.
- **Why `PHOTO_UNAVAILABLE` Can Appear:** On **Android 14+**, background camera access requires an armed `camera` Foreground Service. If Android denies the camera or another app holds it, PhoneShield transparently logs `PHOTO_UNAVAILABLE` with the exact reason—never fabricated images.

---

## 9. Anti-Theft Siren, Torch Strobe & Charger Unplug Guard

1. **Charger Unplug Guard:**
   - Enable **Charger Unplug Guard** in **Settings → Monitoring & Protection** before leaving your device charging in a shared or public space while **Monitoring** is active.
   - If the charging cable is disconnected while armed, PhoneShield immediately logs a `HIGH` severity alert, fires a high-priority notification, and triggers the **Anti-Theft Alarm Siren + Camera Torch Strobe**.
2. **Auto-Siren on Failed Unlock:**
   - Enable **Auto-Siren on Failed Unlock** in **Settings** and choose a **Failed Unlock Threshold** (`3`, `5`, or `10`) with **Device Admin** active.
   - Exceeding consecutive failed password/PIN callbacks triggers the siren automatically.
3. **Stopping the Alarm:**
   - Tap **Stop Siren** on the **Home** dashboard or tap **Stop Siren** directly inside the alert notification.

---

## 10. Activity Ledger, Pagination & CSV Export

Open the **Activity** tab to audit every recorded event:

- **Search, Filter & Pagination:** Filter by event type (`Screen ON`, `Screen OFF`, `Unlock`, `Failed Auth`, `Intruder Capture`, `Monitoring`, `Suspicious`), date range (`Today`, `7d`, `30d`, `All`), and sort order (`Newest` / `Oldest`). Lists load incrementally (`25` items per page in Activity, `10`–`20` in EDR/Reports) with total match counts so large histories stay fast.
- **Inspection Badges:** Each row shows whether the event was `DETECTED`, `INFERRED`, or `UNAVAILABLE`, plus any linked capture status, ML similarity score note, or failure reason.
- **CSV Export:** Tap **Export CSV** in the filter bar to generate a formatted `.csv` report via Android `FileProvider` and share it to Email, Google Drive, or local Files.

---

## 11. Reports, Trends & Saved Audit Snapshots

Open the **Reports** tab for historical summaries:

- **Time Periods:** Toggle **Daily (1d)**, **Weekly (7d)**, and **Monthly (30d)**.
- **Charts:** View **Screen Time & App Usage** interactive donuts & daily bars alongside **Unlock & Failed Auth Trends** and **Event Category Breakdown**.
- **Saved Audit Snapshots:**
  - Tap **Save Audit Snapshot** anytime to archive the current period's metrics (`Events`, `Unlocks`, `Failed Auth`, `Captures`, `Active Apps`, and `Posture Label`) permanently in Room.
  - PhoneShield also automatically creates **one Daily Auto Audit snapshot per active day** whenever monitoring logs activity, so your archive populates without manual work.

---

## 12. Settings, Biometric Lock & Data Retention

- **Appearance, Splash & Walkthrough:** Choose **System**, **Light**, or **Dark Navy** theme and optional **High-Contrast Red Indicators**. Every cold app launch displays PhoneShield's animated radial **Torchlight Spotlight Reveal**, and first launch runs the **5-slide Animated Walkthrough** (tap **Replay Walkthrough** here or inside **User Manual** anytime).
- **Capture, ML & Threshold Controls:** Adjust **Ignore Owner Unlocks**, **ML Accuracy Threshold (`50%`–`90%`)**, **Unlock Capture Cooldown** (`15s`–`5m`), and **Failed Unlock Threshold** (`3`, `5`, `10`).
- **Retention Cleanup:** Choose `7d`, `30d`, or `90d`. `DataRetentionWorker` runs every 24 hours via `WorkManager` to remove expired logs, usage buckets, and vault JPEGs.
- **Storage Controls:** Individually delete stored photos, activity history, or wipe all app data cleanly inside Room transactions.

---

## 13. Permissions Reference & OS Limitations

| Permission | Purpose | Required? | Notes |
| :--- | :--- | :--- | :--- |
| `FOREGROUND_SERVICE` (`specialUse` / `camera`) | Persistent monitoring & eligible unlock camera capture | For Monitoring | Shows persistent status notification with **Stop** action |
| `CAMERA` | Front-camera unlock capture & manual vault shots | Optional | Never opens without consent; logs `PHOTO_UNAVAILABLE` if OS blocks |
| `PACKAGE_USAGE_STATS` | Screen Time, per-app breakdown, & Data Guard `NetworkStatsManager` telemetry | Optional | Granted manually in System Settings → Usage Access |
| `BIND_DEVICE_ADMIN` (`watch-login`) | Failed/succeeded lockscreen authentication callbacks | Optional | Never reads PIN/password; subject to Android 10+/OEM throttling |
| `POST_NOTIFICATIONS` | Monitoring status, Data Guard anomalies, & stranger unlock alerts | Recommended | Android 13+ runtime prompt |
| `USE_BIOMETRIC` | App launch gate & Owner Face enrollment protection | Optional | Uses Android `BiometricPrompt` + Device Credential fallback |
| `ACCESS_NETWORK_STATE` / `VIBRATE` | EDR network transport checks & alarm feedback | Install-time | Normal permissions; no runtime dialog |

---

## 14. OEM Battery Optimization Tips

Aggressive OEM battery managers (Xiaomi **HyperOS / MIUI**, Oppo/Realme **ColorOS**, Vivo **FuntouchOS**, Samsung **OneUI**) can pause background services after screen-off:

1. Open **Android Settings → Apps → PhoneShield → Battery**.
2. Select **Unrestricted** (or **No restrictions**).
3. On Xiaomi/Oppo/Vivo devices, also enable **Autostart** for PhoneShield and lock the app card in Recents if you rely on 24/7 Charger Unplug Guard or background monitoring.

---

## 15. Safe Uninstall Guide & FAQ

### How do I uninstall PhoneShield if Device Admin is active?
Android prevents uninstalling any app that holds active Device Administrator status. To uninstall:
1. Open **PhoneShield → Settings → Permissions & Device Admin → Deactivate Device Admin** (or open **Android Settings → Security → Device Admin Apps → PhoneShield → Deactivate**).
2. Uninstall PhoneShield normally from Android Settings or your launcher.

### Does PhoneShield send my photos, face templates, or network telemetry to any server?
No. All ML Kit face recognition, HOG/landmark templates, Data Guard baselines, Room SQLite records, and `intruder_vault/` JPEGs stay 100% on-device with zero analytics SDKs and `android:allowBackup="false"`.

### What accuracy percentage should I set for ML Owner Face Verification?
Start with the default **65% (Balanced)**. Increase to **75%–85%** if someone who looks similar to you shouldn't match, or lower to **55%–60%** (and enroll 2–3 angles in different lighting + test with **Test Match**) if your own unlocks trigger false alerts in dim light.

### Why didn't Wrong PIN trigger on my phone?
Android's `DeviceAdminReceiver.onPasswordFailed()` only fires when **Device Admin** is active AND your OEM lockscreen reports failed attempts (some biometric-only or custom OEM lockscreens throttle or withhold this callback on Android 10+).

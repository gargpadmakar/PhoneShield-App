# PhoneShield — Complete User Manual & EDR Operations Guide

> **In-App Guide:** You can also open this manual anytime inside PhoneShield by tapping the **`?`** icon in the top bar or going to **Settings → Privacy & Application Info → User Manual & Guide**.

---

## Table of Contents

1. [Overview](#1-overview)
2. [First-Time Setup Checklist (5 Steps)](#2-first-time-setup-checklist-5-steps)
3. [Dashboard (Home) & Security Posture Score](#3-dashboard-home--security-posture-score)
4. [Screen Time & App Usage Analytics](#4-screen-time--app-usage-analytics)
5. [Endpoint Detection & Response (EDR Console)](#5-endpoint-detection--response-edr-console)
6. [Unlock Photo Capture & Intruder Vault](#6-unlock-photo-capture--intruder-vault)
7. [Anti-Theft Siren, Torch Strobe & Charger Unplug Guard](#7-anti-theft-siren-torch-strobe--charger-unplug-guard)
8. [Activity Ledger & CSV Export](#8-activity-ledger--csv-export)
9. [Reports, Trends & Saved Audit Snapshots](#9-reports-trends--saved-audit-snapshots)
10. [Settings, Biometric Lock & Data Retention](#10-settings-biometric-lock--data-retention)
11. [Permissions Reference & OS Limitations](#11-permissions-reference--os-limitations)
12. [OEM Battery Optimization Tips](#12-oem-battery-optimization-tips)
13. [Safe Uninstall Guide & FAQ](#13-safe-uninstall-guide--faq)

---

## 1. Overview

**PhoneShield** is a privacy-first, 100% on-device Android security telemetry, Screen Time, anti-theft, and **Endpoint Detection & Response (EDR)** application.

- **Zero Cloud Telemetry:** All security events, Screen Time buckets, EDR assessments, and intruder photos remain strictly inside app-private storage (`SQLite / Room` + `DataStore` + `filesDir/intruder_vault`).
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

## 4. Screen Time & App Usage Analytics

PhoneShield tracks how much time you spend across apps on your device:

- **Home (`Today's Screen Time`):**
  - Displays **Total Today**, **Active Apps**, and **Unlocks Today**.
  - Renders a multi-segment color bar comparing your top apps and their percentage of today's total screen time.
- **Reports (`Screen Time & App Usage`):**
  - Switch between **Daily (1d)**, **Weekly (7d)**, and **Monthly (30d)** periods.
  - Shows **Total Screen Time**, **Daily Average**, **Top App**, and a **7-day bar chart** of daily screen duration alongside the top apps leaderboard.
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

## 6. Unlock Photo Capture & Intruder Vault

PhoneShield respects Android privacy and Foreground Service rules transparently:

- **Verified Unlock Trigger:** Capture attempts run **only** on `Intent.ACTION_USER_PRESENT` (after keyguard unlock)—never on `SCREEN_ON`.
- **Front-Camera-Only Policy:** Uses `DEFAULT_FRONT_CAMERA` with rear fallback disabled, governed by a configurable cooldown (`15s` – `5m` in Settings).
- **Filtering & Review:**
  - Open **Intruders** to filter by **All Records**, **Captured Photos**, or **Photo Unavailable**.
  - Tap any photo for the edge-to-edge full-screen viewer with pinch/scroll safety, mark as reviewed, or delete.
  - Tap **Capture** for an immediate foreground CameraX verification photo.

### Why `PHOTO_UNAVAILABLE` Can Appear
On **Android 14+**, background apps cannot open the camera unless a `camera` Foreground Service was armed while the app was in the foreground (or while the device was unlocked). If the OS blocks background camera access, another app is using the camera, or cooldown applies, PhoneShield logs `PHOTO_UNAVAILABLE` or `SKIPPED` along with the exact OS reason—never fabricated images.

---

## 7. Anti-Theft Siren, Torch Strobe & Charger Unplug Guard

1. **Charger Unplug Guard:**
   - Enable **Charger Unplug Guard** in **Settings → Monitoring Preferences** before leaving your device charging in a shared or public space while **Monitoring** is active.
   - If the charging cable is disconnected while armed, PhoneShield immediately logs a `HIGH` severity alert, fires a high-priority notification, and triggers the **Anti-Theft Alarm Siren + Camera Torch Strobe**.
2. **Auto-Siren on Failed Unlock:**
   - Enable **Auto-Siren on Failed Unlock** in **Settings** and choose a **Failed Unlock Threshold** (`3`, `5`, or `10`) with **Device Admin** active.
   - Exceeding consecutive failed password/PIN callbacks triggers the siren automatically.
3. **Stopping the Alarm:**
   - Tap **Stop Siren** on the **Home** dashboard or tap **Stop Siren** directly inside the alert notification.

---

## 8. Activity Ledger & CSV Export

Open the **Activity** tab to audit every recorded event:

- **Search & Filter:** Filter by event type (`Screen ON`, `Screen OFF`, `Unlock`, `Failed Auth`, `Intruder Capture`, `Monitoring`, `Suspicious`), date range (`Today`, `7d`, `30d`, `All`), and sort order (`Newest` / `Oldest`).
- **Inspection Badges:** Each row shows whether the event was `DETECTED`, `INFERRED`, or `UNAVAILABLE`, plus any linked capture status or failure reason.
- **CSV Export:** Tap **Export CSV** in the filter bar to generate a formatted `.csv` report via Android `FileProvider` and share it to Email, Google Drive, or local Files.

---

## 9. Reports, Trends & Saved Audit Snapshots

Open the **Reports** tab for historical summaries:

- **Time Periods:** Toggle **Daily (1d)**, **Weekly (7d)**, and **Monthly (30d)**.
- **Charts:** View **Screen Time & App Usage** daily bars alongside **Unlock & Failed Auth Trends** and **Event Category Breakdown**.
- **Saved Audit Snapshots:**
  - Tap **Save Audit Snapshot** anytime to archive the current period's metrics (`Events`, `Unlocks`, `Failed Auth`, `Captures`, `Active Apps`, and `Posture Label`) permanently in Room.
  - PhoneShield also automatically creates **one Daily Auto Audit snapshot per active day** (`ensureDailyAutoSnapshotIfEligible`) whenever monitoring logs activity, so your archive populates without manual work.

---

## 10. Settings, Biometric Lock & Data Retention

- **Appearance:** Choose **System**, **Light**, or **Dark Navy** theme and optional **High-Contrast Red Indicators**.
- **Capture & Threshold Controls:** Adjust **Unlock Capture Cooldown** (`15s`, `30s`, `60s`, `5m`) and **Failed Unlock Threshold** (`3`, `5`, `10`).
- **Retention Cleanup:** Choose `7d`, `30d`, or `90d`. `DataRetentionWorker` runs every 24 hours via `WorkManager` to remove expired logs, usage buckets, and vault JPEGs.
- **Storage Controls:** Individually delete stored photos, activity history, or wipe all app data cleanly inside Room transactions.

---

## 11. Permissions Reference & OS Limitations

| Permission | Purpose | Required? | Notes |
| :--- | :--- | :--- | :--- |
| `FOREGROUND_SERVICE` (`specialUse` / `camera`) | Persistent monitoring & eligible unlock camera capture | For Monitoring | Shows persistent status notification with **Stop** action |
| `CAMERA` | Front-camera unlock capture & manual vault shots | Optional | Never opens without consent; logs `PHOTO_UNAVAILABLE` if OS blocks |
| `PACKAGE_USAGE_STATS` | Screen Time & app usage charts | Optional | Granted manually in System Settings → Usage Access |
| `BIND_DEVICE_ADMIN` (`watch-login`) | Failed/succeeded lockscreen authentication callbacks | Optional | Never reads PIN/password; subject to Android 10+/OEM throttling |
| `POST_NOTIFICATIONS` | Monitoring status & high-severity alerts | Recommended | Android 13+ runtime prompt |
| `USE_BIOMETRIC` | App launch & background-resume lock gate | Optional | Uses Android `BiometricPrompt` + Device Credential fallback |
| `ACCESS_NETWORK_STATE` / `VIBRATE` | EDR network transport checks & alarm feedback | Install-time | Normal permissions; no runtime dialog |

---

## 12. OEM Battery Optimization Tips

Aggressive OEM battery managers (Xiaomi **HyperOS / MIUI**, Oppo/Realme **ColorOS**, Vivo **FuntouchOS**, Samsung **OneUI**) can pause background services after screen-off:

1. Open **Android Settings → Apps → PhoneShield → Battery**.
2. Select **Unrestricted** (or **No restrictions**).
3. On Xiaomi/Oppo/Vivo devices, also enable **Autostart** for PhoneShield and lock the app card in Recents if you rely on 24/7 Charger Unplug Guard or background monitoring.

---

## 13. Safe Uninstall Guide & FAQ

### How do I uninstall PhoneShield if Device Admin is active?
Android prevents uninstalling any app that holds active Device Administrator status. To uninstall:
1. Open **PhoneShield → Settings → Permissions & Device Admin → Deactivate Device Admin** (or open **Android Settings → Security → Device Admin Apps → PhoneShield → Deactivate**).
2. Uninstall PhoneShield normally from Android Settings or your launcher.

### Does PhoneShield send my photos or logs to any server?
No. PhoneShield includes zero analytics SDKs, zero cloud databases, and `android:allowBackup="false"`. Even Android Auto Backup / device transfers exclude the Room database and `intruder_vault/` folder.

### Why didn't Wrong PIN trigger on my phone?
Android's `DeviceAdminReceiver.onPasswordFailed()` only fires when **Device Admin** is active AND your OEM lockscreen reports failed attempts (some biometric-only or custom OEM lockscreens throttle or withhold this callback on Android 10+).

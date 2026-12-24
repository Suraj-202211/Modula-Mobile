# MODULA MOBILE — PRODUCTION OTA VALIDATION PLAN
## End-to-End Binary Delta Update Validation (v1.0.24 → v1.0.26)

**Target Hardware:** Nokia 3.1 Plus (`ROOID19032100287`, Android 10 / API 29)  
**Production Package ID:** `com.modulamobile.launcher.v2`  
**Execution Status:** **PREPARED — AWAITING EXPLICIT AUTHORIZATION (DO NOT EXECUTE)**  

---

## 1. Executive Summary & Purpose

This test plan defines the formal protocol for verifying the Modula Mobile Universal APK Distribution & Binary Delta Update System on physical hardware in a production environment. 

Unlike debug builds (`com.modulamobile.launcher.v2.debug`), which are intentionally rejected by the OTA updater's cryptographic safety gate, this validation strictly utilizes official, signed production release artifacts.

### Core Validation Invariants
1. **Cryptographic Identity**: Base APK, Delta Patch, and Reconstructed Target APK must match official cryptographic SHA-256 hashes exactly.
2. **Bandwidth Savings**: Only the 4.84 MB delta patch may be downloaded (97.8% data savings vs. 218.68 MB full APK). `ALLOW_AUTO_FULL_FALLBACK = false` must be enforced.
3. **Seamless Transition**: Package installer prompt must route cleanly to the system package installer without chooser dialogs or intent hijacking.
4. **Signature & State Continuity**: The update must install in-place preserving app state, signature validity, and advance `versionCode` from 24 to 26 (`versionName` from `1.0.24` to `1.0.26`).

---

## 2. Cryptographic Reference Truth

| Artifact | Version / Code | Size (bytes) | Expected SHA-256 Checksum |
| :--- | :---: | :---: | :--- |
| **Official Base APK** | 1.0.24 (24) | 229,306,484 | `A33BE8086CB4EB7C6A0D93D19DC21513716DF136A79FA3522AE2C6D95C84599C` |
| **Official Delta Patch** | 24 → 26 | 5,070,697 | `00A2E73A32852B387AE2FF3F3100DE5CA9FE887711ABC0F4B9DC944205FBC66A` |
| **Official Target APK** | 1.0.26 (26) | 229,304,609 | `2897BC9F1AA513B4BCA67B34CD30C847BCF3C54E2E346B76F03F172AC8DC2A86` |

---

## 3. Step-by-Step Validation Protocol

### Step 1: Pre-Flight Environment & Artifact Audit
* Confirm physical Nokia 3.1 Plus is connected via ADB (`ROOID19032100287`).
* Verify base APK file exists locally at `D:\modula-mobile\releases\ModulaMobile-1.0.24.apk`.
* Compute local SHA-256 and confirm exact match with `A33BE808...C84599C`.
* Confirm debug app `com.modulamobile.launcher.v2.debug` remains separate and is not confused with production.

### Step 2: Fresh Base Installation of Official v1.0.24
* Execute streamed installation of the official base APK:
  ```powershell
  & adb.exe install -r "D:\modula-mobile\releases\ModulaMobile-1.0.24.apk"
  ```
* Verify installation success:
  ```powershell
  & adb.exe shell "dumpsys package com.modulamobile.launcher.v2 | grep -E 'versionCode|versionName'"
  ```
* Expected Result: `versionCode=24`, `versionName=1.0.24`.

### Step 3: Base APK Checksum Verification On Device
* Query base APK path on device:
  ```powershell
  & adb.exe shell "pm path com.modulamobile.launcher.v2"
  ```
* Compute on-device SHA-256 of `/data/app/com.modulamobile.launcher.v2-.../base.apk` via `sha256sum`.
* Confirm exact match: `a33be8086cb4eb7c6a0d93d19dc21513716df136a79fa3522ae2c6d95c84599c`.

### Step 4: Launch Production App & Trigger Update Flow
* Launch `com.modulamobile.launcher.v2`:
  ```powershell
  & adb.exe shell am start -n com.modulamobile.launcher.v2/com.movtery.zalithlauncher.ui.activities.SplashActivity
  ```
* Monitor live logcat stream for `UpdateChecker`, `PayloadSelector`, and `ApkDownloader`.
* Navigate to Settings -> Check for Updates (or trigger automatic update prompt).
* Verify update dialog displays:
  - Current Version: `1.0.24` (24)
  - Target Version: `1.0.26` (26)
  - Download Type: `Delta Patch`
  - Download Size: `4.84 MB` (5,070,697 bytes) — NOT the 218 MB full APK.

### Step 5: Delta Download & Cryptographic Verification
* Initiate update download.
* Verify logcat output:
  - `PayloadSelector: direct delta available: 24 -> 26`
  - `ApkDownloader: downloading patch (5,070,697 bytes)`
  - `ApkDownloader: verifying patch SHA-256: 00a2e73a32852b387ae2ff3f3100de5ca9fe887711abc0f4b9dc944205fbc66a` -> `MATCH`
* Confirm 0 bytes of full APK downloaded.

### Step 6: Native Reconstruction via `bspatch`
* Observe local patching execution on device ART:
  - Base APK read from `/data/app/.../base.apk`
  - Native `bspatch` runs in background thread
  - Reconstructed APK written to cache/staging directory
* Verify logcat confirmation:
  - `Reconstructed APK SHA-256: 2897bc9f1aa513b4bca67b34cd30c847bcf3c54e2e346b76f03f172ac8dc2a86` -> `MATCH TARGET`

### Step 7: System Package Promotion & Installation
* The updater dispatches system install intent with explicit package installer component:
  - `ACTION_INSTALL_PACKAGE` or `ACTION_VIEW` targeting `com.google.android.packageinstaller`
  - Grants read URI permission and ClipData
* Complete prompt on physical device screen: Tap **Install / Update**.
* Confirm package manager replaces base without conflict or signature rejection.

### Step 8: Post-Update Verification on Device
* Re-query package manager after installation:
  ```powershell
  & adb.exe shell "dumpsys package com.modulamobile.launcher.v2 | grep -E 'versionCode|versionName'"
  ```
* Verify:
  - `versionCode=26`
  - `versionName=1.0.26`
* Inspect package signature to ensure it matches the original signing certificate:
  ```powershell
  & adb.exe shell "dumpsys package com.modulamobile.launcher.v2 | grep -A 5 'signatures:'"
  ```
* Confirm on-device installed base APK checksum matches target:
  ```powershell
  & adb.exe shell "sha256sum $(pm path com.modulamobile.launcher.v2 | cut -d: -f2)"
  ```
* Expected: `2897bc9f1aa513b4bca67b34cd30c847bcf3c54e2e346b76f03f172ac8dc2a86`.

### Step 9: Post-Update Stability & Restart Verification
* Re-launch `com.modulamobile.launcher.v2`:
  ```powershell
  & adb.exe shell am start -n com.modulamobile.launcher.v2/com.movtery.zalithlauncher.ui.activities.SplashActivity
  ```
* Verify SplashActivity loads cleanly without crashes.
* Check for updates again: confirm "You are on the latest version (1.0.26)" and zero repeated update dialogs.

---

## 4. Acceptance Criteria Matrix

| Verification Dimension | Pass Condition | Fallback / Abort Condition |
| :--- | :--- | :--- |
| **Base APK Checksum** | Equals `A33BE8...` | Abort if checksum differs. |
| **Download Payload** | Patch size = 5,070,697 bytes | Fail if Full APK (218 MB) requested. |
| **Patch Checksum** | Equals `00A2E7...` | Abort before patching if mismatch. |
| **Reconstructed Hash** | Equals `2897BC...` | Abort before installation if mismatch. |
| **Installer Routing** | Prompts system package installer directly | Fail if app picker or chooser appears. |
| **Target Version** | Code: 26, Name: 1.0.26 | Fail if code remains 24. |
| **App Signature** | Valid, identical to v1.0.24 | Fail if INSTALL_FAILED_UPDATE_INCOMPATIBLE. |

---

## 5. Execution Pre-Requisite

> [!IMPORTANT]
> **DO NOT EXECUTE AUTOMATICALLY.** This protocol requires explicit user authorization before initiating installation or patch download on the physical device.


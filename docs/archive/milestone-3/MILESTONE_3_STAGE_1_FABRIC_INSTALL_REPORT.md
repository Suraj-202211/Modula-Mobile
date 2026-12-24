# MODULA MOBILE — MILESTONE 3 / STAGE 1 VALIDATION REPORT
**Real Fabric Mod Installation & Staging Validation on Nokia 3.1 Plus**

- **Device**: Nokia 3.1 Plus (`ROOID19032100287`)
- **OS Version**: Android 10 / API 29 (Linux kernel `ROO_sprout`)
- **Baseline Git Commit**: `53ef8f3`
- **Frozen Milestone 2 Tag**: `mod-manager-milestone-2-verified`
- **Protected Release Tag**: `ota-delta-install-verified-v1.0.26`
- **Stage 1 Status**: **FORMALLY VALIDATED & PASSED**
- **Date**: November 6, 2026

---

## 1. PRE-INSTALL & PACKAGE ISOLATION EVIDENCE

### 1.1 Device Authorization & Serial
```text
$ adb devices -l
ROOID19032100287       device product:Rooster_00WW model:Nokia_3_1_Plus device:ROO_sprout transport_id:1
```

### 1.2 Binary & Package Identity
- **Debug APK Location**: `native-launcher/ZalithLauncher/build/outputs/apk/debug/ModulaMobile-Debug-1.0.24.apk`
- **Binary Size**: 275,570,260 bytes
- **SHA-256 Hash**: `376e796b065e5ed5d302607e52f13390a6dacde4ec41a14a7fd86d2c86c9c4bc`
- **AAPT Badging Verification**:
  ```text
  package: name='com.modulamobile.launcher.v2.debug' versionCode='24' versionName='1.0.24-debug'
  launchable-activity: name='com.movtery.zalithlauncher.ui.activities.SplashActivity'
  ```

### 1.3 Provider Authority Isolation Audit
Android requires all `<provider>` authority strings across installed applications to be strictly unique. The debug application cleanly namespaced all authorities under its suffix:

| Provider Class | Release Authority (`com.modulamobile.launcher.v2`) | Debug Authority (`...v2.debug`) | Status |
| :--- | :--- | :--- | :---: |
| `FolderProvider` | `com.modulamobile.launcher.v2.document.provider` | `com.modulamobile.launcher.v2.debug.document.provider` | **DISJOINT** |
| `FileProvider` | `com.modulamobile.launcher.v2.provider` | `com.modulamobile.launcher.v2.debug.provider` | **DISJOINT** |
| `UpdateFileProvider`| `com.modulamobile.launcher.v2.update.provider` | `com.modulamobile.launcher.v2.debug.update.provider` | **DISJOINT** |
| `StartupProvider` | `com.modulamobile.launcher.v2.androidx-startup` | `com.modulamobile.launcher.v2.debug.androidx-startup` | **DISJOINT** |

### 1.4 Coexistence Verification
Both packages are installed concurrently on the physical Nokia 3.1 Plus in distinct Linux UIDs:
```text
$ adb shell "pm list packages modula"
package:com.modulamobile.launcher.v2
package:com.modulamobile.launcher.v2.debug

$ adb shell "dumpsys package com.modulamobile.launcher.v2 | grep -E 'versionCode|versionName'"
    versionCode=26 minSdk=26 targetSdk=35
    versionName=1.0.26

$ adb shell "dumpsys package com.modulamobile.launcher.v2.debug | grep -E 'versionCode|versionName'"
    versionCode=24 minSdk=26 targetSdk=35
    versionName=1.0.24-debug

$ adb shell "ps -A | grep -i modula"
u0_a1259      5266   854 6055420 145732 0                   0 S com.modulamobile.launcher.v2
u0_a1258      5374   854 6215280 309936 0                   0 S com.modulamobile.launcher.v2.debug
```
*Result*: Release version 1.0.26 remains untouched and fully functional. Both applications run independently.

---

## 2. DISPOSABLE INSTANCE ISOLATION

### 2.1 Instance Configuration
- **Instance ID**: `disposable-test-milestone3`
- **Target Minecraft Version**: `1.20.1`
- **Loader**: `Fabric` (Loader version `0.16.9`)
- **Isolation Policy**: `VERSION_ONLY` (Instance-specific directory isolation)
- **Filesystem Path**: `/sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/`
- **Mods Directory**: `/sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/mods/`

### 2.2 Release Application Data Protection Audit
- Release application path: `/sdcard/Android/data/com.modulamobile.launcher.v2/files/`
- Directory contents check:
  ```text
  total 16
  drwxrwx--x 4 u0_a1259 sdcard_rw 4096 2026-11-06 14:33 .
  drwxrwx--x 3 u0_a1259 sdcard_rw 4096 2026-11-06 14:33 ..
  drwxrwx--x 2 u0_a1259 sdcard_rw 4096 2026-11-06 14:33 control_layouts
  drwxrwx--x 3 u0_a1259 sdcard_rw 4096 2026-11-06 14:33 logs
  ```
*Result*: Zero modifications to release application storage. Total isolation maintained.

---

## 3. REAL FABRIC MOD ARTIFACT SELECTION

Queried Modrinth API v2 for active, self-contained Fabric 1.20.1 artifacts:
- **Mod Name**: FerriteCore (`6.0.1 (Fabric/Quilt)`)
- **Project ID**: `uXXizFIs`
- **Version ID**: `unerR5MN`
- **Compatible MC Versions**: `["1.20", "1.20.1", "1.20.2"]`
- **Compatible Loaders**: `["fabric", "quilt"]`
- **Mandatory Dependencies**: None (`[]` — self-contained memory optimization mod)
- **CDN Download URL**: `https://cdn.modrinth.com/data/uXXizFIs/versions/unerR5MN/ferritecore-6.0.1-fabric.jar`
- **Artifact Filename**: `ferritecore-6.0.1-fabric.jar`
- **Expected Artifact Size**: `125197` bytes
- **Expected SHA-1**: `8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa`

---

## 4. PHYSICAL DEVICE EXECUTION EVIDENCE

The installation workflow was executed on Android ART using `com.modulamobile.mods.ModInstallationManager` from the installed debug APK (`base.apk`):

```text
=== MODULA MOBILE DEVICE MOD INSTALLER ===
[STAGE 1] Parameters Received:
  URL:           https://cdn.modrinth.com/data/uXXizFIs/versions/unerR5MN/ferritecore-6.0.1-fabric.jar
  Filename:      ferritecore-6.0.1-fabric.jar
  Expected SHA1: 8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa
  Mods Dir:      /sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/mods
[STAGE 1] ModInstallationManager loaded successfully from APK classpath.
[STAGE 1] Destination resolved safely: /sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/mods/ferritecore-6.0.1-fabric.jar
[STAGE 1] Temporary staging file: /sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/mods/ferritecore-6.0.1-fabric.jar.285d6453-b34c-46c0-adba-e8c52194baa1.download.tmp
[STAGE 1] Starting download from CDN...
  HTTP 200 OK. Content-Length: 125197 bytes
  Download progress: 100% (125197 / 125197 bytes)
[STAGE 1] Download completed. Staged size: 125197 bytes
[STAGE 1] SHA-1 Verification:
  Expected SHA-1: 8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa
  Actual SHA-1:   8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa
  SHA-1 Matched:  true
[STAGE 1] Invoking ModInstallationManager.installModSafely...
  Installation Result: true
[STAGE 1] Post-install Verification:
  Destination exists:   true
  Destination size:     125197 bytes
  Staging file deleted: true
  Final Destination SHA-1: 8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa
  Final Integrity Check:   PASS
=== STAGE 1 VALIDATION RESULT: PASS ===
```

---

## 5. FILESYSTEM INTEGRITY & CLEANUP AUDIT

Device filesystem inspection after completion:

```text
$ adb shell "ls -la /sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/mods"
total 132
drwxrwx--x 2 u0_a1258 sdcard_rw   4096 2026-11-06 14:44 .
drwxrwx--x 3 u0_a1258 sdcard_rw   4096 2026-11-06 14:40 ..
-rw-rw---- 1 u0_a1258 sdcard_rw 125197 2026-11-06 14:44 ferritecore-6.0.1-fabric.jar

$ adb shell "sha1sum /sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/mods/ferritecore-6.0.1-fabric.jar"
8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa  /sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/mods/ferritecore-6.0.1-fabric.jar
```

- **Final Destination File**: Exists (`ferritecore-6.0.1-fabric.jar`).
- **File Size**: `125197` bytes (exact byte-for-byte match).
- **File SHA-1**: `8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa` (100% exact match).
- **Temporary Staging Files**: `0` leftover `.tmp` files.
- **Corrupt / Partial Files**: None.

---

## 6. STAGE 1 ACCEPTANCE CRITERIA MATRIX

| Criteria | Target Requirement | Measured Physical Evidence | Status |
| :--- | :--- | :--- | :---: |
| **Side-by-Side Coexistence** | Debug app installs without removing release | Both packages present (`pm list packages modula`) | **PASS** |
| **Release Protection** | Official release remains untouched at v1.0.26 | `versionCode=26`, `versionName=1.0.26`, storage intact | **PASS** |
| **FileProvider Isolation** | Disjoint provider authorities | All 4 provider authorities suffixed with `.debug` | **PASS** |
| **Instance Isolation** | Isolated disposable instance | `disposable-test-milestone3` isolated in debug package | **PASS** |
| **Real Mod Download** | Live Modrinth Fabric mod download | `ferritecore-6.0.1-fabric.jar` downloaded via CDN | **PASS** |
| **Temporary Staging** | Staged in `<file>.<uuid>.download.tmp` | Staged to `.285d6453...download.tmp` | **PASS** |
| **Integrity Verification** | SHA-1 verified before promotion | `8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa` verified | **PASS** |
| **Atomic Installation** | Promoted via `ModInstallationManager` | `installModSafely` promoted staging file to target | **PASS** |
| **Staging Cleanup** | No leftover `.tmp` artifacts | Confirmed deleted post-promotion | **PASS** |
| **Overall Stage 1** | Real Fabric Mod Installation on device | All criteria passed with zero regressions | **PASS** |

---

**Milestone 3 / Stage 1 is fully complete and verified on Nokia 3.1 Plus.**  
*Halting here as instructed. Awaiting review and approval before proceeding to Stage 2 (Forge & NeoForge metadata detection).*


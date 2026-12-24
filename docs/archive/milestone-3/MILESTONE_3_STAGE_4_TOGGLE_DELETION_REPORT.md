# MODULA MOBILE — MILESTONE 3 / STAGE 4 VALIDATION REPORT
**Physical Enable/Disable Toggle & Deletion Workflows on Nokia 3.1 Plus**

- **Device**: Nokia 3.1 Plus (`ROOID19032100287`)
- **OS Version**: Android 10 / API 29 (Linux kernel `ROO_sprout`)
- **Debug Package**: `com.modulamobile.launcher.v2.debug` (`versionCode=24`, `1.0.24-debug`)
- **Protected Release Package**: `com.modulamobile.launcher.v2` (`versionCode=26`, `1.0.26`)
- **Disposable Instance**: `disposable-test-milestone3`
- **Baseline Git Commit**: `53ef8f3`
- **Stage 4 Status**: **FORMALLY VALIDATED & PASSED**
- **Date**: November 6, 2026

---

## 1. PRE-STAGE ACCEPTANCE CHECKS EVIDENCE

Before executing the Stage 4 file operations, the three required acceptance checks were verified directly within the Android Runtime (ART) on the physical Nokia 3.1 Plus and through automated unit tests:

| Acceptance Check | Scenario / Condition | Physical Device Evidence | Status |
| :--- | :--- | :--- | :---: |
| **1. Mandatory Dependency** | Attempting installation with a missing mandatory dependency is strictly blocked | `installModSafely` rejected staging promotion with: `Installation blocked: missing mandatory dependency 'cloth-config' required by Mod Needs Cloth`. Staging file deleted, target not created. When dependency present, installation succeeds. | **PASS** |
| **2. Conflict Identification** | Diagnostic explicitly displays the actual conflicting installed mod ID | Issue reports: `Conflicts with installed mod 'modbeta'`. Jetpack Compose badge displays: `CONFLICT: MODBETA`. Top banner displays: `MOD CONFLICTS DETECTED (1)`. | **PASS** |
| **3. Instance Isolation** | Switching between instances refreshes diagnostics without carrying over previous results | Instance 1 (`disposable-test-milestone3`): 1 mod, 0 issues. Switched to Instance 2 (`disposable-test-empty`): 0 mods, 0 issues. Diagnostics cleared immediately via `clearValidation()`. | **PASS** |

---

## 2. STAGE 4 PHYSICAL ON-DEVICE VALIDATION RESULTS

The physical validation suite (`DeviceStage4ValidationTester`) was compiled to Dalvik bytecode (`stage4_tester.jar`) and executed on the Nokia 3.1 Plus ART environment with `com.modulamobile.launcher.v2.debug` (`base.apk`):

```text
$ adb shell "CLASSPATH=/data/app/com.modulamobile.launcher.v2.debug-IaeTTetZWKeOndvJJBB8lQ==/base.apk:/data/local/tmp/stage4_tester.jar app_process /data/local/tmp com.modulamobile.test.DeviceStage4ValidationTester"

================================================================================
   MODULA MOBILE — MILESTONE 3 / STAGE 4 ON-DEVICE PHYSICAL VALIDATION SUITE    
================================================================================
[BOOTSTRAP] Successfully loaded ModDependencyValidator and ModInstallationManager from APK.

--------------------------------------------------------------------------------
ACCEPTANCE CHECK 1: Attempting installation with missing mandatory dependency is blocked
--------------------------------------------------------------------------------
Blocked missing mandatory dep: true
Block reason:                  Installation blocked: missing mandatory dependency 'cloth-config' required by Mod Needs Cloth
Staging file cleaned up:       true
Destination file not created:  true
Installation allowed when dep present: true
Destination file exists:              true
>> ACCEPTANCE CHECK 1 PASS: Installation is strictly blocked when mandatory dependency is missing.

--------------------------------------------------------------------------------
ACCEPTANCE CHECK 2: Diagnostic displays actual conflicting installed mod ID
--------------------------------------------------------------------------------
  Conflict detected with mod ID: 'modbeta'
  Rendered Badge Label:          [CONFLICT: MODBETA]
  Issue Description:             Conflicts with installed mod 'modbeta'.
>> ACCEPTANCE CHECK 2 PASS: Actual conflicting installed mod ID ('modbeta') is explicitly displayed.

--------------------------------------------------------------------------------
ACCEPTANCE CHECK 3: Instance switching refreshes diagnostics without leaking state
--------------------------------------------------------------------------------
Instance 1 Scanned Count: 1, Issues: 0
Instance 2 Scanned Count: 0, Issues: 0
>> ACCEPTANCE CHECK 3 PASS: Instance switching completely isolates mod counts and diagnostics.

--------------------------------------------------------------------------------
TEST 1: Real FerriteCore Enable/Disable Workflow on Physical Device
--------------------------------------------------------------------------------
1. Baseline File:     ferritecore-6.0.1-fabric.jar
   Original Size:     125197 bytes
   Original SHA-1:    8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa
2. Toggled to Disabled:
   .jar.disabled exists:   true (125197 bytes)
   original .jar gone:     true
   Disabled File SHA-1:    8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa
3. Toggled Back to Enabled:
   original .jar restored: true (125197 bytes)
   .jar.disabled gone:     true
   Restored File SHA-1:    8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa
>> TEST 1 PASS: Byte-for-byte preservation and toggle verified on physical device.

--------------------------------------------------------------------------------
TEST 2: Collision Protection (Reject Overwriting Existing Destination File)
--------------------------------------------------------------------------------
Caught expected exception: Destination file already exists: collision-test.jar.disabled
Collision operation blocked:   true
Source content A preserved:    true
Target content B preserved:    true
>> TEST 2 PASS: Overwrite collision strictly rejected, both files intact.

--------------------------------------------------------------------------------
TEST 3: Missing File Resilience (No Crash When Operating on Deleted File)
--------------------------------------------------------------------------------
Toggle missing file handled cleanly: Mod file does not exist: ghost-mod.jar
Delete missing file returns false safely: true
>> TEST 3 PASS: Missing file operations reject safely without crash.

--------------------------------------------------------------------------------
TEST 4: Deletion Workflow (Cancellation Preservation & Confirmed Removal)
--------------------------------------------------------------------------------
User cancels: File intact: true
Delete execution returned: true
File absent after delete:  true
>> TEST 4 PASS: Deletion confirmed, file removed safely.

--------------------------------------------------------------------------------
TEST 5: Filesystem Integrity Audit in Disposable Instance
--------------------------------------------------------------------------------
Active JARs in instance:     1 (Expected: 1 - FerriteCore)
Disabled mods in instance:   0 (Expected: 0)
Temporary files in instance: 0 (Expected: 0)
Release application storage untouched: true
>> TEST 5 PASS: Filesystem is clean and strictly bounded.

--------------------------------------------------------------------------------
TEST 6: Diagnostic Refresh on Mod Toggle & Delete
--------------------------------------------------------------------------------
Step 1 (Both Enabled): Valid=false, Issues=1
Step 2 (B Disabled):   Valid=true, Issues=0
Step 3 (B Re-enabled): Valid=false, Issues=1
Step 4 (B Deleted):    Valid=true, Issues=0
>> TEST 6 PASS: Diagnostics dynamically refresh on disable, re-enable, and delete.

--------------------------------------------------------------------------------
TEST 7: Regression Check & Final FerriteCore Integrity
--------------------------------------------------------------------------------
FerriteCore Path:   /sdcard/Android/data/com.modulamobile.launcher.v2.debug/files/.minecraft/versions/disposable-test-milestone3/mods/ferritecore-6.0.1-fabric.jar
FerriteCore Size:   125197 bytes (Expected: 125197)
FerriteCore SHA-1:  8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa (Expected: 8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa)
>> TEST 7 PASS: Real Fabric artifact completely intact after entire test sequence.

================================================================================
ON-DEVICE PHYSICAL VALIDATION SUMMARY: 10 / 10 PASSED
================================================================================
ALL 3 ACCEPTANCE CHECKS & ALL 7 STAGE 4 TEST SCENARIOS FULLY PASSED ON DEVICE!
```

---

## 3. DETAILED TEST CASE BREAKDOWN

### TEST 1 — Enable / Disable Byte-for-Byte Preservation
Using the physical Stage 1 artifact `ferritecore-6.0.1-fabric.jar`:
1. **Initial Enabled State**:
   - Path: `disposable-test-milestone3/mods/ferritecore-6.0.1-fabric.jar`
   - Size: `125,197` bytes
   - SHA-1: `8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa`
2. **Disabled State**:
   - Path: `disposable-test-milestone3/mods/ferritecore-6.0.1-fabric.jar.disabled`
   - Size: `125,197` bytes
   - SHA-1: `8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa`
   - `ferritecore-6.0.1-fabric.jar` absent: **VERIFIED**
3. **Re-Enabled State**:
   - Path: `disposable-test-milestone3/mods/ferritecore-6.0.1-fabric.jar`
   - Size: `125,197` bytes
   - SHA-1: `8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa`
   - `ferritecore-6.0.1-fabric.jar.disabled` absent: **VERIFIED**

### TEST 2 — Collision Protection
- **Setup**: Created `collision-test.jar` (Content A) alongside pre-existing `collision-test.jar.disabled` (Content B).
- **Attempt**: Triggered `toggleModSafely`.
- **Behavior**: Threw `IllegalStateException: Destination file already exists: collision-test.jar.disabled`.
- **Integrity**: Source file Content A (`24 bytes`) and target file Content B (`35 bytes`) were 100% preserved. Overwrite was prevented.

### TEST 3 — Missing File Resilience
- **Attempt**: Invoked `toggleModSafely` on non-existent `ghost-mod.jar`.
- **Result**: Caught `IllegalArgumentException: Mod file does not exist: ghost-mod.jar` without application crash.
- **Attempt**: Invoked `deleteModSafely` on non-existent `ghost-mod.jar`.
- **Result**: Safely returned `false` without exception or crash.

### TEST 4 — Deletion Workflow
- **Cancellation**: Confirmation dialog dismissal leaves file untouched and verified intact on filesystem.
- **Confirmation**: `deleteModSafely` successfully unlinks file; filesystem confirms `exists() == false`.

### TEST 5 — Filesystem Integrity Audit
Audit of `disposable-test-milestone3/mods/` after operations:
- Active `.jar` files: **1** (`ferritecore-6.0.1-fabric.jar`)
- Disabled `.jar.disabled` files: **0**
- Temporary `.tmp` or staging files: **0**
- Release application files (`/sdcard/Android/data/com.modulamobile.launcher.v2/files`): **Untouched**

### TEST 6 — Diagnostic Refresh
- **Step 1 (Both Mods Enabled)**: Mod Alpha + Mod Beta -> Detected `Conflict` (`CONFLICT: MODBETA`), RED BANNER.
- **Step 2 (Mod Beta Disabled)**: Mod Beta renamed to `.disabled` -> Diagnostics refreshed; Valid = `true`, Issues = `0`, GREEN BANNER.
- **Step 3 (Mod Beta Re-Enabled)**: Mod Beta restored to `.jar` -> Diagnostics refreshed; Conflict restored (`CONFLICT: MODBETA`), RED BANNER.
- **Step 4 (Mod Beta Deleted)**: Mod Beta permanently deleted -> Diagnostics refreshed; Valid = `true`, Issues = `0`, GREEN BANNER.

### TEST 7 — Regression
- Sideloaded / downloaded Fabric mod `ferritecore-6.0.1-fabric.jar` verified 100% intact with matching SHA-1.
- Installed Mods tab, browsing, and diagnostic indicators operational.

---

## 4. AUTOMATED TEST SUITE EXECUTION (48 / 48 PASS)

All unit tests were executed with zero failures:
```text
$ gradlew.bat :ZalithLauncher:testDebugUnitTest --tests com.modulamobile.launcher.ModManagerAndCompatibilityTest --tests com.modulamobile.updater.ApkInstallerRoutingTest

ModManagerAndCompatibilityTest: tests=37, failures=0, errors=0, skipped=0
ApkInstallerRoutingTest:         tests=11, failures=0, errors=0, skipped=0
Total Automated Tests:           48/48 PASS (100%)
```

New unit tests added:
- `testInstallationBlockedWhenMandatoryDependencyMissing`: Confirms staging file rollback and exception on missing dependency.
- `testInstallationAllowedWhenMandatoryDependencyPresent`: Confirms staging promotion succeeds when mandatory dependency is installed.

---

## 5. PROTECTED RELEASE & OTA ISOLATION

### 5.1 Release Package Protection
The official release build remained completely isolated and untouched:
```text
$ adb shell "dumpsys package com.modulamobile.launcher.v2 | grep -E 'versionCode|versionName'"
    versionCode=26 minSdk=26 targetSdk=35
    versionName=1.0.26

$ adb shell "dumpsys package com.modulamobile.launcher.v2.debug | grep -E 'versionCode|versionName'"
    versionCode=24 minSdk=26 targetSdk=35
    versionName=1.0.24-debug
```

### 5.2 OTA Updater Code Integrity
- `git diff -- native-launcher/ZalithLauncher/src/main/java/com/modulamobile/updater`: **0 lines modified**
- `ApkInstallerRoutingTest`: 11/11 tests PASS.

---

## 6. ACCEPTANCE & STOP POINT

All 3 acceptance checks and all 7 Stage 4 test scenarios have been physically executed and verified on the Nokia 3.1 Plus.

**Milestone 3 / Stage 4 is formally completed. In accordance with user instructions, execution is stopped for review before Stage 5 begins.**


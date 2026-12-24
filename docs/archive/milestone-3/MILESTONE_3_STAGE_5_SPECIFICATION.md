# MODULA MOBILE — MILESTONE 3 / STAGE 5 SPECIFICATION (REVISED)
**End-to-End Mod Manager Reliability Audit & Modpack (.mrpack) Architecture**

- **Target Architecture**: Modula Mobile Android Client (`com.modulamobile.launcher.v2.debug`)
- **Physical Test Device**: Nokia 3.1 Plus (`ROOID19032100287`), Android 10 / API 29
- **Protected Components**:
  - Official Release APK: `com.modulamobile.launcher.v2` (v1.0.26 / `versionCode=26`) — **FROZEN & PROTECTED**
  - OTA Updater Module: `com.modulamobile.updater.*` — **FROZEN (0 modifications allowed)**
  - Milestone 3 Verified Artifact: `ferritecore-6.0.1-fabric.jar` (125,197 bytes, SHA-1 `8fa3b84fc5860dbc30fdf8cced02af68dffcf3fa`) — **PRESERVED**
- **Working Tree Baseline**: Git commit `53ef8f330af16482c3af998b7f0e7397e85ef11d` + verified Stage 3 & 4 working tree changes.
- **Verified Source Backup**: `D:\modula-mobile\scratch\backup_20261106_stage5\` (16 source files verified by SHA-256).
- **Author**: Antigravity (Google DeepMind Pair Programmer)
- **Status**: **AMENDED SPECIFICATION AWAITING FINAL AUTHORIZATION**
- **Date**: November 6, 2026

---

## 1. EXECUTIVE SUMMARY & OBJECTIVES

Following the formal approval of **Milestone 3 / Stage 4** (Toggle & Deletion Workflows, Diagnostic Isolation, and Mandatory Dependency Enforcement) and the conditional approval of the Stage 5 scope, this document incorporates the six mandatory technical refinements specified by the Project Lead.

Stage 5 represents the final, comprehensive end-to-end reliability audit of the Mod Manager and Modpack installation subsystem. Rather than rushing into feature development, Stage 5 ensures that Modula Mobile's modpack installation pipeline provides:
1. Strict schema validation of Modrinth `.mrpack` manifests (`modrinth.index.json`).
2. Stream-enforced archive limits, Zip Slip prevention, and symlink rejections.
3. A robust Two-Phase Commit transaction engine with journaling, rollback, and crash consistency.
4. Deterministic collision handling that preserves existing user modifications.
5. Strict instance-level concurrency locks preventing race conditions and UI redirect leakage.
6. Rigorous physical verification on Android 10 (Nokia 3.1 Plus).

---

## 2. REFINED ARCHITECTURAL PILLARS

```
                                 STAGE 5 TRANSACTION & VERIFICATION ENGINE
 ┌────────────────────────────────────────────────────────────────────────────────────────────────────────┐
 │ 1. SCHEMA VALIDATION: modrinth.index.json v1 strict parse (HTTPS-only, hashes, environment, dependencies)│
 ├────────────────────────────────────────────────────────────────────────────────────────────────────────┤
 │ 2. ENVIRONMENT POLICY: client 'required' included, 'optional' policy-governed, 'unsupported' filtered  │
 ├────────────────────────────────────────────────────────────────────────────────────────────────────────┤
 │ 3. DEEP DEPENDENCY AUDIT: Staged mods + Existing enabled mods evaluated jointly (ordering = NONE)      │
 ├────────────────────────────────────────────────────────────────────────────────────────────────────────┤
 │ 4. STREAMED ARCHIVE LIMITS: Real-time byte counting, 100:1 ratio, 10k entries, Zip Slip & symlink guards│
 ├────────────────────────────────────────────────────────────────────────────────────────────────────────┤
 │ 5. TWO-PHASE COMMIT & JOURNAL: UUID staging, PREPARED -> COMMITTED states, crash recovery & rollback    │
 ├────────────────────────────────────────────────────────────────────────────────────────────────────────┤
 │ 6. DETERMINISTIC COLLISIONS: Same hash skips, differing hash blocks/prompts; zero silent overwrites    │
 ├────────────────────────────────────────────────────────────────────────────────────────────────────────┤
 │ 7. CONCURRENCY & ISOLATION: Instance Mutex / Lock, immutable destination binding, cross-instance isolation│
 ├────────────────────────────────────────────────────────────────────────────────────────────────────────┤
 │ 8. PHYSICAL ON-DEVICE MATRIX: 11 ART test scenarios on Nokia 3.1 Plus (crash, symlink, concurrency)    │
 └────────────────────────────────────────────────────────────────────────────────────────────────────────┘
```

### Pillar 1: Strict Modrinth Manifest (`modrinth.index.json`) Validation
The parser will not assume validity merely because JSON syntax is well-formed. It must validate:
1. **Header Invariants**:
   - `game == "minecraft"`.
   - `formatVersion == 1`.
   - `name` is non-empty and non-blank.
   - `versionId` is non-empty and non-blank.
2. **Top-Level Dependencies**:
   - Must contain a non-empty `dependencies` map.
   - Must explicitly specify the `"minecraft"` dependency key.
   - Must specify at least one supported loader key: `"fabric-loader"`, `"forge"`, `"neoforge"`, or `"quilt-loader"`.
3. **File Declarations & URL Schemes**:
   - Each entry in `files` must specify a normalized relative `path` (no absolute paths or `..`).
   - `downloads` array must be non-empty.
   - **URL Protocol Restriction**: Every download URL must strictly use the `https://` scheme. Any `http://`, `file://`, `content://`, `javascript:`, or local URI scheme is rejected with a `SecurityException`.
4. **Cryptographic Hashes**:
   - Each file must supply valid cryptographic hashes.
   - Must support SHA-1 (40 hexadecimal characters) and SHA-512 (128 hexadecimal characters) where provided, verifying regex `^[0-9a-fA-F]{40}$` and `^[0-9a-fA-F]{128}$`.
5. **File Size**:
   - Declared `fileSize` must be strictly positive (`fileSize > 0`).

### Pillar 2: Defined Environment Filtering
Modrinth format specifies client and server environments. Modula Mobile strictly applies the following policy:

| Environment (`env.client`) | Action | Rationale |
| :--- | :--- | :--- |
| **`"required"`** | **Include in installation** | Core mod required for client functionality. |
| **`"optional"`** | **Configurable / Default Include** | Follows documented optional-mod policy: included by default for performance/visual enhancements, but logged and filterable if user requests minimal install. |
| **`"unsupported"`** | **Strictly Exclude** | Server-only mods (e.g. server utilities) must never be downloaded to mobile client. |
| **Missing / `null`** | **Default to `"required"`** | In accordance with the official Modrinth Modpack v1 specification, omitting `env.client` defaults to `required`. |

### Pillar 3: Cross-Mod Dependency & Invariant Validation
- After downloading files to staging, all mod JARs (`.jar`) are inspected for internal metadata (`fabric.mod.json`, `mods.toml`, `neoforge.mods.toml`, `quilt.mod.json`).
- **Joint Instance Validation**: Staged mods are evaluated **together with all existing enabled mods in the target instance** using `ModDependencyValidator.validateMods()`.
- If any mandatory dependency is missing across the joint set, or if an explicit conflict is detected, the transaction is rejected during Phase 1 (Prepare) before any file reaches the active instance.
- The `ordering = NONE` invariant is preserved across all multi-loader metadata parsing.

### Pillar 4: Streamed Archive Protection & Safe Extraction
1. **Real-Time Streamed Byte Counting**:
   - Decompression does not trust archive header sizes. A wrapped `CountingInputStream` monitors actual decompressed bytes during extraction.
   - **Aggregate Expanded Limit**: Maximum 2.5 GB total uncompressed size across the entire modpack.
   - **Per-Entry Limit**: Maximum 500 MB for any individual entry.
   - If either limit is breached during extraction, extraction immediately halts and throws `SecurityException("Archive uncompressed size limit exceeded")`.
2. **Compression Ratio (Zip Bomb Protection)**:
   - For entries exceeding 1 MB uncompressed, compute ratio: `decompressedBytes / compressedSize`.
   - If ratio exceeds `100:1`, abort immediately: `SecurityException("Potential Zip Bomb detected: compression ratio > 100:1")`.
3. **Entry Count Limit**:
   - Maximum 10,000 entries per archive (evaluated during extraction to prevent inode and memory exhaustion on Android).
4. **Path Sanitization & Symlink Guards**:
   - Reject any entry where path contains `../`, `..\\`, null bytes (`\0`), Windows drive letters (e.g. `C:`, `D:`), or UNC prefixes (`\\\\`).
   - Destination normalization: Verify `canonicalDestPath.startsWith(canonicalStagingRootPath)`.
   - **Symlink Protection**: Inspect entry headers via Apache Commons Compress. Any symbolic link entry (`isUnixSymlink` or Unix mode `0120000`) is rejected with `SecurityException("Symlinks are strictly forbidden in modpack archives")`.
   - **Duplicate Path Guard**: Track normalized entry paths in a `HashSet<String>`. Reject archives containing duplicate normalized paths.
5. **No Direct Extraction**:
   - Modpack archives are **never** extracted directly into the active instance directory. All overrides extract to an isolated staging directory.
6. **Rigorous Free Space Check Calculation**:
   - Before downloading or extracting, calculate:
     $$\text{RequiredSpace} = \text{PlannedExpandedSize} + \text{StagedDownloadsSize} + \text{SafetyReserve (500 MB)} + \text{ExistingPreservedFiles}$$
   - Query `StatFs.availableBytes` on target storage partition. If `availableBytes < RequiredSpace`, abort with `INSUFFICIENT_STORAGE` before touching disk.

### Pillar 5: Two-Phase Commit Transaction Engine & Crash Recovery
To guarantee crash consistency across multiple directories (`mods/`, `config/`, `overrides/`), installation uses a transactional state machine with a persistent journal:

#### Transaction ID & Directories
- Transaction ID: `UUID` (e.g., `tx-8f4b2a1c-...`).
- Staging Root: `versions/<instance>/.staging_mrpack_<UUID>/`
  - `staged_downloads/`
  - `staged_overrides/`
  - `backup_snapshot/`
  - `journal.json`

#### Phase 1: Prepare
1. Validate manifest schema and top-level dependencies.
2. Verify disk headroom against calculated `RequiredSpace`.
3. Download all files to `staged_downloads/`, streaming checksums (SHA-1 / SHA-512).
4. Extract `overrides/` to `staged_overrides/` using streamed limits and Zip Slip guards.
5. Validate joint dependencies (`ModDependencyValidator`) across staged mods + existing enabled mods.
6. Write `journal.json` with status `"PREPARED"`, recording all pending file promotions and target destinations.

#### Phase 2: Commit
1. For any destination file that will be overwritten or updated, move existing file into `backup_snapshot/`.
2. Promote staged files to canonical target paths (`versions/<instance>/mods/`, etc.) using atomic moves (`File.renameTo` or atomic copy).
3. Log each promoted file into `journal.json`.
4. Verify checksum and size of all newly promoted files.
5. Update `journal.json` status to `"COMMITTED"`.
6. Prune `backup_snapshot/` and staging directory.

#### Crash Recovery & Orphan Cleanup
- **On Launcher Startup**: Scan `versions/*/` for existing `.staging_mrpack_*` directories.
- If `journal.json` exists:
  - If status == `"COMMITTED"`: Installation completed before cleanup; safely delete staging folder.
  - If status == `"PREPARED"` or interrupted during Commit: Restore files from `backup_snapshot/`, reverse promoted files, remove staging folder, and log rollback.
  - If status == `"PREPARING"`: Installation crashed before commit; cleanly delete staging folder.
- **Active Process Protection**: Inspect `lock.pid` inside staging folder. Never touch a staging directory belonging to an active process.

### Pillar 6: Strict Collision Handling Matrix
To protect user worlds, configs, and existing mods:

| Existing File State | Incoming File State | Action | Safety Result |
| :--- | :--- | :--- | :--- |
| **Same Filename, Same SHA-1** | Identical content | **Skip Download & Promotion** | Redundant transfer avoided; file preserved. |
| **Same Filename, Different SHA-1** | Different content | **Block / Abort Transaction** | Never overwrite user's mod silently. Aborts with `ModCollisionException`. |
| **Different Filename, Same SHA-1** | Identical content (duplicate mod) | **Skip Incoming / Report Duplicate** | Prevents duplicate mod classes from crashing JVM loader. |
| **Different Filename, Different SHA-1** | Unique mod | **Validate & Promote** | Evaluated via `ModDependencyValidator` then staged. |

### Pillar 7: Multi-Instance Concurrency & Isolation
1. **Per-Instance Mutex / Lock**:
   - Maintain an in-memory `ConcurrentHashMap<File, Mutex>` keyed by canonical instance directory, combined with a filesystem file lock (`instance.install.lock`).
   - If a second modpack installation is attempted on the same instance while an installation is running, the second request is immediately rejected with `InstanceBusyException`.
2. **Immutable Destination Binding**:
   - The installer task captures the target instance ID and canonical root path at creation.
   - Switching UI tabs or active instances in `ModsViewModel` has **zero effect** on running background installations.
   - Diagnostics in `ModsViewModel` call `clearValidation()` on instance switch, isolating live diagnostics.

---

## 3. PHYSICAL ON-DEVICE VALIDATION MATRIX (NOKIA 3.1 PLUS)

Execution on physical Nokia 3.1 Plus (`ROOID19032100287`, Android 10 / API 29) running `com.modulamobile.launcher.v2.debug`:

| Test ID | Test Scenario | Execution Method / Input | Expected Result |
| :--- | :--- | :--- | :--- |
| **TEST 1** | Clean `.mrpack` Installation | Valid Modrinth archive with Fabric mods & overrides | 100% files promoted, journal COMMITTED, clean staging. |
| **TEST 2** | Path Traversal / Zip Slip Rejection | Archive containing `../../malicious.jar` | Blocked by `SecurityException`. Staging wiped. Target safe. |
| **TEST 3** | Symlink Entry Rejection | Archive containing Unix symlink entry | Rejected with `SecurityException`. Extraction aborted. |
| **TEST 4** | Zip Bomb / Streamed Size Guard | Synthetic archive with 150:1 ratio entry | Caught by stream counter. Aborted without memory crash. |
| **TEST 5** | Checksum Verification Rollback | Staged file with manipulated SHA-1 hash | Verification fails in Phase 1; rollback clears staging. |
| **TEST 6** | Simulated Cancellation Recovery | Cancellation triggered during Phase 1 | Clean cancel, staging directory pruned, instance intact. |
| **TEST 7** | Real Network Interruption Recovery | Stream cut midway through mod downloads | Graceful exception caught, rollback clears partial downloads. |
| **TEST 8** | Process Interruption During Commit | Process simulated termination during Phase 2 | Restart detects PREPARED state, restores backup snapshot. |
| **TEST 9** | Existing File Collision Safety | Incoming mod has same filename, different SHA-1 | Overwrite blocked, original mod preserved intact. |
| **TEST 10**| Concurrent Installation Lock | Two threads launch install on same instance | First proceeds; second cleanly rejected with `InstanceBusyException`. |
| **TEST 11**| Regression & FerriteCore Integrity | Full audit of `disposable-test-milestone3` | FerriteCore size (125,197 B) and SHA-1 intact. |

---

## 4. ARCHITECTURE AUDIT: EXISTING LAUNCHER CODEBASE

Prior to authoring code, an architecture audit of the existing codebase was conducted:

### 1. `ModrinthPackParser.kt` & `ModrinthManifest.kt`
- **Location**: `native-launcher/ZalithLauncher/src/main/java/com/movtery/zalithlauncher/game/download/modpack/platform/modrinth/`
- **Findings**:
  - `ModrinthManifest` parses JSON via Gson into `Array<ManifestFile>` and `dependencies: Map<String, String>`.
  - *Gap Identified*: Missing schema validation (`game == "minecraft"`, `formatVersion == 1`, non-empty checks, HTTPS scheme check).
  - *Correction*: Add a strict validator class `ModrinthManifestValidator` that verifies all Pillar 1 requirements before returning the parsed manifest.

### 2. `_ParserModPack.kt` & `FileUtils.kt`
- **Location**: `native-launcher/ZalithLauncher/src/main/java/com/movtery/zalithlauncher/utils/file/FileUtils.kt`
- **Findings**:
  - `extractZipEntries` checks `relative.contains("../")` and `!targetPath.startsWith(rootPath)`.
  - *Gap Identified*: Currently extracts directly into destination without streamed uncompressed byte counters, symlink detection, or duplicate path detection.
  - *Correction*: Introduce `extractZipEntriesSafely` with `CountingInputStream`, 100:1 ratio limit, 2.5 GB total limit, 10,000 entry limit, duplicate path set, and symlink rejection.

### 3. `ModPackInstaller.kt` & `ModPackInfoTask.kt`
- **Location**: `native-launcher/ZalithLauncher/src/main/java/com/movtery/zalithlauncher/game/download/modpack/install/`
- **Findings**:
  - Uses `PathManager.DIR_CACHE_MODPACK_DOWNLOADER` (`fkVersion/`) as a temporary folder and then calls `copyDirectoryContents`.
  - *Gap Identified*: Staging is not transactional; uses a shared global folder instead of per-instance UUID staging; lacks rollback journaling and collision checks against existing mods.
  - *Correction*: Replace with `ModpackTransactionManager` implementing the two-phase commit state machine (`PREPARED` $\rightarrow$ `COMMITTED`), per-instance locking, and automated rollback.

---

## 5. SOURCE BACKUP & PROTECTION VERIFICATION

The working tree baseline has been verified and backed up:
- **Baseline Git Commit**: `53ef8f330af16482c3af998b7f0e7397e85ef11d`
- **Backup Location**: `D:\modula-mobile\scratch\backup_20261106_stage5\`
- **Files Verified (SHA-256 Bit-for-Bit Match)**:
  1. `ModDependencyValidator.kt`: `6F9892C331646B85993E3BC8D813B943A95CD66128355100225AEF14EE555A93`
  2. `ModInstallationManager.kt`: `8429289657EB5D48EAABBB0BFB1F738E805AC1F2A41E14D6DD7E692FF10F4017`
  3. `ModsScreen.kt`: `815C8A480595E9F1C06490799E94EF0D3528B10F3C4606EA67996B82850803A3`
  4. `ModpacksScreen.kt`: `C4DE82B19969610DF5F8D52D25983A35DD3C6FE993B8AA6E691B05DEF76F1FA1`
  5. `ModsViewModel.kt`: `4B73AE11398124C0369FDB2C91432D4E06DEB0A71EFB3A328EC2B2F9C3295722`
  6. `ModManagerAndCompatibilityTest.kt`: `369664A5DD488128C2345D0BBB88A05EA074AF697B4FECF66C9E60F24E6A6986`
  7. `ModrinthPackParser.kt`: `55DAB778229A59106B82289F50AA365B4324B3B8863BC533AA68A693F47441D6`
  8. `ModrinthManifest.kt`: `2D1A42493D9153F47470BCE11575645FAD418736DDE5C9EF899DCA4A717D4B6F`
  9. `ModrinthPack.kt`: `2FC4988F7527E426A79DD237C229564EB8C2F9B05FCC464A3AC6E5B926DE08D1`
  10. `_ModrinthManifest.kt`: `90631C76D8EC07B08CAFE0F08C5BEEB4A4C17C649C5098392E02A061D043557F`
  11. `ModPackInstaller.kt`: `BBA131FC5138BD4A5284086E210A64098D8641BB85BCF7E71D211AD839471F5B`
  12. `ModDownloader.kt`: `4CD4874DFB2208779AA89769D75AA255E2CDA9BC9676D13A7F71990FFCADC3AE`
  13. `ModpackImporter.kt`: `934C96088222A1F2CE29315812DCB9F254884F7CC5C174A06B94C7F0EA319774`
  14. `ModPackInfoTask.kt`: `3F0AC581533FF42A88AF32C44BEE23C807066B4E3E46CA557E6C687E273132C3`
  15. `_ParserModPack.kt`: `80D1BD7FAC77EA0C55FD61652519032F6FA7872AD16F203D17E18185501FC190`
  16. `FileUtils.kt`: `86401E942DF6A66B6679E66BF141DFC30E98AD238BEFFB98B6818A054D19E17A`

- **Protected Release State**:
  - Official Release APK `com.modulamobile.launcher.v2` (`versionCode=26`, `1.0.26`): Untouched.
  - OTA Updater `com.modulamobile.updater.*`: 0 modifications, 11/11 tests pass.

---

## 6. CURRENT EXECUTION STATUS

Execution is **strictly paused**. No source files have been modified for Stage 5.

This amended specification and the architecture audit findings are submitted for final authorization. Upon approval, implementation will begin with automated unit tests for manifest validation and safe extraction limits.

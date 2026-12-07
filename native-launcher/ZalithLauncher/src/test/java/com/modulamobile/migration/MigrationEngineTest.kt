package com.modulamobile.migration

import com.google.gson.Gson
import com.movtery.zalithlauncher.game.account.Account
import com.movtery.zalithlauncher.game.account.AccountType
import com.movtery.zalithlauncher.game.account.wardrobe.SkinModelType
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.io.FileUtils
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStream

class MigrationEngineTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val gson = Gson()

    // =========================================================================
    // GROUP A: ARCHIVE FORMAT & SCHEMA
    // =========================================================================

    @Test
    fun testValidManifestPassesValidation() {
        val entry = BackupEntry(
            relativePath = "minecraft/versions/1.20.4/saves/World1/level.dat",
            type = BackupEntryType.WORLD_FILE,
            sizeBytes = 100L,
            sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            instanceName = "1.20.4"
        )
        val manifest = ModulaBackupManifest(
            schemaVersion = 1,
            totalUncompressedBytes = 100L,
            entryCount = 1,
            entries = listOf(entry)
        )

        MigrationSecurityValidator.validateManifest(manifest)
    }

    @Test(expected = SecurityValidationException::class)
    fun testUnsupportedSchemaVersionRejected() {
        val entry = BackupEntry(
            relativePath = "minecraft/saves/W1/level.dat",
            type = BackupEntryType.WORLD_FILE,
            sizeBytes = 10L,
            sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        )
        val manifest = ModulaBackupManifest(
            schemaVersion = 2, // Unsupported
            entries = listOf(entry)
        )
        MigrationSecurityValidator.validateManifest(manifest)
    }

    @Test(expected = SecurityValidationException::class)
    fun testMissingManifestInArchiveRejected() {
        val archive = tempFolder.newFile("missing_manifest.modulabackup")
        ZipArchiveOutputStream(FileOutputStream(archive)).use { zip ->
            val entry = ZipArchiveEntry("some_file.txt")
            zip.putArchiveEntry(entry)
            zip.write("content".toByteArray())
            zip.closeArchiveEntry()
            zip.finish()
        }

        val engine = MigrationImportEngine(
            stagingBaseDir = tempFolder.newFolder("staging"),
            targetGameHome = tempFolder.newFolder("game"),
            targetControlsDir = null,
            targetSkinsDir = null,
            targetCapesDir = null
        )
        engine.readManifest(archive)
    }

    @Test(expected = SecurityValidationException::class)
    fun testDuplicateManifestPathsRejected() {
        val entry1 = BackupEntry(
            relativePath = "minecraft/saves/W1/level.dat",
            type = BackupEntryType.WORLD_FILE,
            sizeBytes = 10L,
            sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        )
        val entry2 = BackupEntry(
            relativePath = "minecraft/saves/w1/level.dat", // duplicate case-insensitive
            type = BackupEntryType.WORLD_FILE,
            sizeBytes = 10L,
            sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        )
        val manifest = ModulaBackupManifest(
            schemaVersion = 1,
            entries = listOf(entry1, entry2)
        )
        MigrationSecurityValidator.validateManifest(manifest)
    }

    // =========================================================================
    // GROUP B: SECURITY & PATH TRAVERSAL
    // =========================================================================

    @Test(expected = SecurityValidationException::class)
    fun testZipSlipPathTraversalBlocked() {
        MigrationSecurityValidator.validateRelativePath("../../etc/passwd")
    }

    @Test(expected = SecurityValidationException::class)
    fun testAbsolutePathsBlocked() {
        MigrationSecurityValidator.validateRelativePath("/storage/emulated/0/exploit.txt")
    }

    @Test(expected = SecurityValidationException::class)
    fun testWindowsDrivePathsBlocked() {
        MigrationSecurityValidator.validateRelativePath("C:\\Windows\\System32\\calc.exe")
    }

    @Test(expected = SecurityValidationException::class)
    fun testUncPathsBlocked() {
        MigrationSecurityValidator.validateRelativePath("\\\\attacker\\share\\malware.exe")
    }

    @Test(expected = SecurityValidationException::class)
    fun testNullBytePathsBlocked() {
        MigrationSecurityValidator.validateRelativePath("minecraft/saves/world\u0000.txt")
    }

    @Test(expected = SecurityValidationException::class)
    fun testSymlinkEntriesBlocked() {
        val archive = tempFolder.newFile("symlink_test.modulabackup")
        ZipArchiveOutputStream(FileOutputStream(archive)).use { zip ->
            val manifest = ModulaBackupManifest(
                schemaVersion = 1,
                entries = listOf(
                    BackupEntry("link.txt", BackupEntryType.OTHER, 10L, "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855")
                )
            )
            val manifestEntry = ZipArchiveEntry("manifest.json")
            val jsonBytes = gson.toJson(manifest).toByteArray()
            manifestEntry.size = jsonBytes.size.toLong()
            zip.putArchiveEntry(manifestEntry)
            zip.write(jsonBytes)
            zip.closeArchiveEntry()

            val symlinkEntry = ZipArchiveEntry("link.txt")
            symlinkEntry.unixMode = 0b1010_000_000_000_000 // S_IFLNK (0120000)
            zip.putArchiveEntry(symlinkEntry)
            zip.write("target".toByteArray())
            zip.closeArchiveEntry()
            zip.finish()
        }

        val engine = MigrationImportEngine(
            stagingBaseDir = tempFolder.newFolder("staging"),
            targetGameHome = tempFolder.newFolder("game"),
            targetControlsDir = null,
            targetSkinsDir = null,
            targetCapesDir = null
        )
        engine.executeImport(archive)
    }

    @Test(expected = SecurityValidationException::class)
    fun testOversizedEntryBlocked() {
        val entry = BackupEntry(
            relativePath = "minecraft/huge.bin",
            type = BackupEntryType.OTHER,
            sizeBytes = 600 * 1024 * 1024L, // Exceeds 500 MB limit
            sha256 = "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"
        )
        val manifest = ModulaBackupManifest(
            schemaVersion = 1,
            entries = listOf(entry)
        )
        MigrationSecurityValidator.validateManifest(manifest)
    }

    // =========================================================================
    // GROUP C: EXPORT & INTEGRATION
    // =========================================================================

    @Test
    fun testExportAndImportFullLifecycle() {
        // Setup source structure
        val sourceGameHome = tempFolder.newFolder("source_game")
        val vDir = File(sourceGameHome, "versions/Fabric-1.20.4").apply { mkdirs() }
        val savesDir = File(vDir, "saves/SurvivalWorld").apply { mkdirs() }
        val levelDat = File(savesDir, "level.dat").apply { writeText("dummy-level-dat-bytes") }
        val modsDir = File(vDir, "mods").apply { mkdirs() }
        val sodiumJar = File(modsDir, "sodium-fabric.jar").apply { writeText("sodium-mod-binary") }
        val disabledMod = File(modsDir, "iris.jar.disabled").apply { writeText("disabled-iris-binary") }
        val optionsTxt = File(vDir, "options.txt").apply { writeText("fov:70\ngamma:1.0") }

        val controlsDir = tempFolder.newFolder("source_controls")
        val layout = File(controlsDir, "mobile_layout.json").apply { writeText("{\"buttons\":[]}") }

        val exportEngine = MigrationExportEngine()
        val candidates = exportEngine.collectExportCandidates(
            gameHomeDir = sourceGameHome,
            controlLayoutsDir = controlsDir,
            skinsDir = null,
            capesDir = null
        )

        assertEquals(5, candidates.size)

        val backupFile = tempFolder.newFile("backup.modulabackup")
        val settings = SettingsMigrationManager.serializeSettings(ramAllocationMb = 3072, fpsUnlock = true)
        val manifest = FileOutputStream(backupFile).use { fos ->
            exportEngine.createBackupArchive(
                outputStream = fos,
                candidates = candidates,
                settings = settings
            )
        }

        assertEquals(6, manifest.entries.size) // 5 files + settings.json
        assertTrue(backupFile.length() > 0)

        // Setup destination for import
        val destGameHome = tempFolder.newFolder("dest_game")
        val destControls = tempFolder.newFolder("dest_controls")
        val staging = tempFolder.newFolder("staging")

        val importEngine = MigrationImportEngine(
            stagingBaseDir = staging,
            targetGameHome = destGameHome,
            targetControlsDir = destControls,
            targetSkinsDir = null,
            targetCapesDir = null
        )

        val result = importEngine.executeImport(backupFile)
        assertTrue(result.success)
        assertEquals(6, result.totalEntriesRestored)

        // Verify restored files
        val restoredLevelDat = File(destGameHome, "versions/Fabric-1.20.4/saves/SurvivalWorld/level.dat")
        assertTrue(restoredLevelDat.exists())
        assertEquals("dummy-level-dat-bytes", restoredLevelDat.readText())

        val restoredSodium = File(destGameHome, "versions/Fabric-1.20.4/mods/sodium-fabric.jar")
        assertTrue(restoredSodium.exists())
        assertEquals("sodium-mod-binary", restoredSodium.readText())

        val restoredDisabled = File(destGameHome, "versions/Fabric-1.20.4/mods/iris.jar.disabled")
        assertTrue(restoredDisabled.exists())
        assertEquals("disabled-iris-binary", restoredDisabled.readText())

        val restoredLayout = File(destControls, "mobile_layout.json")
        assertTrue(restoredLayout.exists())
        assertEquals("{\"buttons\":[]}", restoredLayout.readText())
    }

    // =========================================================================
    // GROUP D: COLLISION HANDLING & TRANSACTIONAL ROLLBACK
    // =========================================================================

    @Test
    fun testDuplicateWorldCollisionResolutionRenaming() {
        val sourceGameHome = tempFolder.newFolder("src_game")
        val savesDir = File(sourceGameHome, "versions/Vanilla/saves/MyWorld").apply { mkdirs() }
        File(savesDir, "level.dat").writeText("source-world-data")

        val exportEngine = MigrationExportEngine()
        val candidates = exportEngine.collectExportCandidates(sourceGameHome, null, null, null)
        val backupFile = tempFolder.newFile("dup_world.modulabackup")
        FileOutputStream(backupFile).use { fos ->
            exportEngine.createBackupArchive(fos, candidates)
        }

        // Create preexisting world in destination with the SAME name
        val destGameHome = tempFolder.newFolder("dst_game")
        val existingWorld = File(destGameHome, "versions/Vanilla/saves/MyWorld").apply { mkdirs() }
        val existingLevelDat = File(existingWorld, "level.dat").apply { writeText("original-untouched-world") }

        val importEngine = MigrationImportEngine(
            stagingBaseDir = tempFolder.newFolder("stg"),
            targetGameHome = destGameHome,
            targetControlsDir = null,
            targetSkinsDir = null,
            targetCapesDir = null
        )

        val result = importEngine.executeImport(backupFile)
        assertTrue(result.success)

        // Original world MUST be untouched
        assertEquals("original-untouched-world", existingLevelDat.readText())

        // Collision-resolved imported world MUST exist as "MyWorld (Imported)"
        val importedLevelDat = File(destGameHome, "versions/Vanilla/saves/MyWorld (Imported)/level.dat")
        assertTrue(importedLevelDat.exists())
        assertEquals("source-world-data", importedLevelDat.readText())
    }

    @Test(expected = InsufficientStorageException::class)
    fun testInsufficientStoragePreflightCheckFailsFast() {
        val sourceGameHome = tempFolder.newFolder("src_game_storage")
        val savesDir = File(sourceGameHome, "saves/World1").apply { mkdirs() }
        File(savesDir, "level.dat").writeText("data")

        val exportEngine = MigrationExportEngine()
        val candidates = exportEngine.collectExportCandidates(sourceGameHome, null, null, null)
        val backupFile = tempFolder.newFile("storage.modulabackup")
        FileOutputStream(backupFile).use { fos ->
            exportEngine.createBackupArchive(fos, candidates)
        }

        val importEngine = MigrationImportEngine(
            stagingBaseDir = tempFolder.newFolder("stg2"),
            targetGameHome = tempFolder.newFolder("dst2"),
            targetControlsDir = null,
            targetSkinsDir = null,
            targetCapesDir = null
        )

        // Pass available bytes = 100 bytes (requires ~500 MB headroom)
        importEngine.executeImport(backupFile, availableStorageBytes = 100L)
    }

    @Test
    fun testCorruptedChecksumAbortsAndRollsBack() {
        val sourceGameHome = tempFolder.newFolder("src_corrupt")
        val savesDir = File(sourceGameHome, "saves/CorruptWorld").apply { mkdirs() }
        File(savesDir, "level.dat").writeText("original-data")

        val exportEngine = MigrationExportEngine()
        val candidates = exportEngine.collectExportCandidates(sourceGameHome, null, null, null)
        val backupFile = tempFolder.newFile("corrupt.modulabackup")

        // Build valid backup then corrupt manifest hash
        FileOutputStream(backupFile).use { fos ->
            exportEngine.createBackupArchive(fos, candidates)
        }

        val destGameHome = tempFolder.newFolder("dest_clean")
        val staging = tempFolder.newFolder("staging_corrupt")

        // Now manually tamper with the file inside the zip by corrupting content or manifest
        val tamperedArchive = tempFolder.newFile("tampered.modulabackup")
        ZipArchiveOutputStream(FileOutputStream(tamperedArchive)).use { zipOut ->
            val manifest = ModulaBackupManifest(
                schemaVersion = 1,
                entries = listOf(
                    BackupEntry(
                        relativePath = "minecraft/saves/CorruptWorld/level.dat",
                        type = BackupEntryType.WORLD_FILE,
                        sizeBytes = 13L,
                        sha256 = "0000000000000000000000000000000000000000000000000000000000000000" // Wrong hash!
                    )
                )
            )
            val manifestBytes = gson.toJson(manifest).toByteArray()
            val mEntry = ZipArchiveEntry("manifest.json")
            mEntry.size = manifestBytes.size.toLong()
            zipOut.putArchiveEntry(mEntry)
            zipOut.write(manifestBytes)
            zipOut.closeArchiveEntry()

            val fEntry = ZipArchiveEntry("minecraft/saves/CorruptWorld/level.dat")
            val content = "tampered-data".toByteArray()
            fEntry.size = content.size.toLong()
            zipOut.putArchiveEntry(fEntry)
            zipOut.write(content)
            zipOut.closeArchiveEntry()
            zipOut.finish()
        }

        val importEngine = MigrationImportEngine(
            stagingBaseDir = staging,
            targetGameHome = destGameHome,
            targetControlsDir = null,
            targetSkinsDir = null,
            targetCapesDir = null
        )

        try {
            importEngine.executeImport(tamperedArchive)
            fail("Expected SecurityValidationException on checksum mismatch")
        } catch (_: SecurityValidationException) {
            // Expected
        }

        // Verify destination remains 100% clean (zero partial files written)
        assertEquals(0, destGameHome.listFiles()?.size ?: 0)
        // Verify staging directory is cleaned up
        assertEquals(0, staging.listFiles()?.size ?: 0)
    }

    // =========================================================================
    // GROUP E: CREDENTIAL SANITIZATION & ACCOUNT MIGRATION
    // =========================================================================

    @Test
    fun testCredentialSanitizationOAuthTokensAndPasswordsExcluded() {
        val msAccount = Account(
            uniqueUUID = "ms-uuid-1234",
            accessToken = "SECRET_ACCESS_TOKEN_ABC",
            expiresAt = 999999999L,
            clientToken = "SECRET_CLIENT_TOKEN",
            username = "ProGamer",
            profileId = "profile-uuid",
            refreshToken = "SECRET_REFRESH_TOKEN_XYZ",
            xUid = "123456789",
            otherAccount = "test@example.com",
            otherPassword = "SECRET_PASSWORD_123",
            accountType = AccountType.MICROSOFT.tag,
            skinModelType = SkinModelType.ALEX
        )

        val offlineAccount = Account(
            uniqueUUID = "offline-uuid-5678",
            username = "SteveOffline",
            accountType = AccountType.LOCAL.tag,
            skinModelType = SkinModelType.STEVE
        )

        val sanitized = SettingsMigrationManager.sanitizeAccounts(listOf(msAccount, offlineAccount))
        assertEquals(2, sanitized.size)

        val msExport = sanitized.first { it.username == "ProGamer" }
        assertEquals("ProGamer", msExport.username)
        assertTrue(msExport.requiresReauth) // Microsoft MUST require reauth!

        val offlineExport = sanitized.first { it.username == "SteveOffline" }
        assertEquals("SteveOffline", offlineExport.username)
        assertFalse(offlineExport.requiresReauth)

        // Deserialize both accounts
        val reconstructedMs = SettingsMigrationManager.deserializeAccount(msExport, "new-ms-uuid")
        assertEquals("0", reconstructedMs.accessToken)
        assertEquals("0", reconstructedMs.refreshToken)
        assertNull(reconstructedMs.otherPassword)

        val reconstructedOffline = SettingsMigrationManager.deserializeAccount(offlineExport, "new-offline-uuid")
        assertEquals("SteveOffline", reconstructedOffline.username)
        assertEquals("0", reconstructedOffline.accessToken)
    }

    @Test(expected = SecurityValidationException::class)
    fun testMicrosoftAccountWithoutReauthFlagRejected() {
        val badAccount = AccountExportMetadata(
            username = "BadAccount",
            profileId = "id-123",
            accountType = "MICROSOFT",
            requiresReauth = false // FORBIDDEN: Microsoft accounts must require reauth!
        )
        val manifest = ModulaBackupManifest(
            schemaVersion = 1,
            accounts = listOf(badAccount),
            entries = listOf(BackupEntry("a.txt", BackupEntryType.OTHER, 1L, "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855"))
        )
        MigrationSecurityValidator.validateManifest(manifest)
    }
}

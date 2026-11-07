package com.modulamobile.launcher

import com.modulamobile.modpack.*
import com.movtery.zalithlauncher.game.download.modpack.platform.modrinth.ModrinthManifest
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class ModpackReliabilityAndSecurityTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // =========================================================================
    // GROUP A: MANIFEST VALIDATION
    // =========================================================================

    @Test
    fun testValidModrinthFormatV1() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test Modpack",
            "summary": "A test pack",
            "dependencies": {
                "minecraft": "1.20.1",
                "fabric-loader": "0.15.11"
            },
            "files": [
                {
                    "path": "mods/example-mod.jar",
                    "hashes": {
                        "sha1": "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2",
                        "sha512": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef"
                    },
                    "env": { "client": "required", "server": "required" },
                    "downloads": ["https://cdn.modrinth.com/data/test/example.jar"],
                    "fileSize": 1024
                }
            ]
        }
        """.trimIndent()

        val manifest = ModrinthManifestValidator.validateManifestJson(json)
        assertEquals("minecraft", manifest.game)
        assertEquals(1, manifest.formatVersion)
        assertEquals("Test Modpack", manifest.name)
        assertEquals(1, manifest.files.size)
    }

    @Test(expected = ModpackValidationException::class)
    fun testInvalidGameIdentifier() {
        val json = """
        {
            "game": "minetest",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.11" },
            "files": []
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json)
    }

    @Test(expected = ModpackValidationException::class)
    fun testUnsupportedFormatVersion() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 2,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.11" },
            "files": []
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json)
    }

    @Test(expected = ModpackValidationException::class)
    fun testMissingNameOrVersionId() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "",
            "name": "   ",
            "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.11" },
            "files": []
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json)
    }

    @Test(expected = ModpackValidationException::class)
    fun testMissingRequiredDependencies() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "forge": "47.2.0" },
            "files": []
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json) // Missing minecraft
    }

    @Test(expected = ModpackValidationException::class)
    fun testMissingLoaderDependency() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "minecraft": "1.20.1" },
            "files": []
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json) // Missing loader
    }

    @Test(expected = ModpackValidationException::class)
    fun testInvalidSha1Format() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.11" },
            "files": [
                {
                    "path": "mods/test.jar",
                    "hashes": { "sha1": "not-a-valid-sha1-hash!" },
                    "downloads": ["https://example.com/test.jar"],
                    "fileSize": 100
                }
            ]
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json)
    }

    @Test(expected = ModpackValidationException::class)
    fun testInvalidFileSize() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.11" },
            "files": [
                {
                    "path": "mods/test.jar",
                    "hashes": { "sha1": "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2" },
                    "downloads": ["https://example.com/test.jar"],
                    "fileSize": 0
                }
            ]
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json)
    }

    @Test(expected = SecurityException::class)
    fun testInsecureUrlSchemeRejection() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.11" },
            "files": [
                {
                    "path": "mods/test.jar",
                    "hashes": { "sha1": "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2" },
                    "downloads": ["http://insecure.com/test.jar"],
                    "fileSize": 500
                }
            ]
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json)
    }

    @Test(expected = SecurityException::class)
    fun testLocalFileUrlSchemeRejection() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.11" },
            "files": [
                {
                    "path": "mods/test.jar",
                    "hashes": { "sha1": "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2" },
                    "downloads": ["file:///etc/passwd"],
                    "fileSize": 500
                }
            ]
        }
        """.trimIndent()
        ModrinthManifestValidator.validateManifestJson(json)
    }

    @Test(expected = ModpackValidationException::class)
    fun testMalformedJsonRejection() {
        val malformedJson = "{ game: 'minecraft', formatVersion: "
        ModrinthManifestValidator.validateManifestJson(malformedJson)
    }

    // =========================================================================
    // GROUP B: ENVIRONMENT FILTERING
    // =========================================================================

    @Test
    fun testEnvironmentFilteringRules() {
        val json = """
        {
            "game": "minecraft",
            "formatVersion": 1,
            "versionId": "1.0.0",
            "name": "Test",
            "dependencies": { "minecraft": "1.20.1", "fabric-loader": "0.15.11" },
            "files": [
                {
                    "path": "mods/req.jar",
                    "hashes": { "sha1": "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2" },
                    "env": { "client": "required" },
                    "downloads": ["https://cdn.example.com/req.jar"],
                    "fileSize": 100
                },
                {
                    "path": "mods/opt.jar",
                    "hashes": { "sha1": "b1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2" },
                    "env": { "client": "optional" },
                    "downloads": ["https://cdn.example.com/opt.jar"],
                    "fileSize": 100
                },
                {
                    "path": "mods/server-only.jar",
                    "hashes": { "sha1": "c1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2" },
                    "env": { "client": "unsupported" },
                    "downloads": ["https://cdn.example.com/server.jar"],
                    "fileSize": 100
                },
                {
                    "path": "mods/missing-env.jar",
                    "hashes": { "sha1": "d1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2" },
                    "downloads": ["https://cdn.example.com/default.jar"],
                    "fileSize": 100
                }
            ]
        }
        """.trimIndent()

        val manifest = ModrinthManifestValidator.validateManifestJson(json)

        // Policy 1: Include optional
        val clientFilesWithOptional = ModrinthManifestValidator.filterFilesForClient(manifest.files, includeOptional = true)
        assertEquals(3, clientFilesWithOptional.size)
        assertTrue(clientFilesWithOptional.any { it.path == "mods/req.jar" })
        assertTrue(clientFilesWithOptional.any { it.path == "mods/opt.jar" })
        assertTrue(clientFilesWithOptional.any { it.path == "mods/missing-env.jar" }) // Missing defaults to required!
        assertFalse(clientFilesWithOptional.any { it.path == "mods/server-only.jar" }) // Unsupported strictly excluded!

        // Policy 2: Exclude optional
        val clientFilesWithoutOptional = ModrinthManifestValidator.filterFilesForClient(manifest.files, includeOptional = false)
        assertEquals(2, clientFilesWithoutOptional.size)
        assertTrue(clientFilesWithoutOptional.any { it.path == "mods/req.jar" })
        assertTrue(clientFilesWithoutOptional.any { it.path == "mods/missing-env.jar" })
        assertFalse(clientFilesWithoutOptional.any { it.path == "mods/opt.jar" })
    }

    // =========================================================================
    // GROUP C: SAFE EXTRACTION & ARCHIVE SECURITY
    // =========================================================================

    private fun createZipArchive(destFile: File, entries: Map<String, ByteArray>) {
        ZipArchiveOutputStream(FileOutputStream(destFile)).use { zos ->
            for ((name, bytes) in entries) {
                val entry = ZipArchiveEntry(name)
                zos.putArchiveEntry(entry)
                zos.write(bytes)
                zos.closeArchiveEntry()
            }
        }
    }

    @Test
    fun testSafeExtractionValidContent() {
        val zip = tempFolder.newFile("valid.zip")
        createZipArchive(zip, mapOf(
            "overrides/config/settings.json" to "{}".toByteArray(),
            "overrides/options.txt" to "fov:70".toByteArray()
        ))

        val stagingDir = tempFolder.newFolder("staging")
        val extracted = SafeArchiveExtractor.extractSafely(
            archiveFile = zip,
            stagingDir = stagingDir,
            internalPrefix = "overrides"
        )

        assertEquals(2, extracted.size)
        assertTrue(File(stagingDir, "config/settings.json").exists())
        assertTrue(File(stagingDir, "options.txt").exists())
    }

    @Test(expected = SecurityException::class)
    fun testZipSlipPathTraversalRejection() {
        val zip = tempFolder.newFile("malicious_slip.zip")
        createZipArchive(zip, mapOf(
            "overrides/../../malicious.sh" to "echo pwned".toByteArray()
        ))
        val stagingDir = tempFolder.newFolder("staging_slip")
        SafeArchiveExtractor.extractSafely(zip, stagingDir, "overrides")
    }

    @Test(expected = SecurityException::class)
    fun testWindowsDriveLetterPathRejection() {
        val zip = tempFolder.newFile("malicious_drive.zip")
        createZipArchive(zip, mapOf(
            "overrides/C:\\evil.dll" to "evil".toByteArray()
        ))
        val stagingDir = tempFolder.newFolder("staging_drive")
        SafeArchiveExtractor.extractSafely(zip, stagingDir, "overrides")
    }

    @Test(expected = SecurityException::class)
    fun testUNCPathRejection() {
        val zip = tempFolder.newFile("malicious_unc.zip")
        createZipArchive(zip, mapOf(
            "overrides/\\\\evil-host\\share\\exploit.jar" to "evil".toByteArray()
        ))
        val stagingDir = tempFolder.newFolder("staging_unc")
        SafeArchiveExtractor.extractSafely(zip, stagingDir, "overrides")
    }

    @Test(expected = SecurityException::class)
    fun testNullByteInEntryPathRejection() {
        val zip = tempFolder.newFile("malicious_null.zip")
        createZipArchive(zip, mapOf(
            "overrides/innocent.txt\u0000.evil" to "evil".toByteArray()
        ))
        val stagingDir = tempFolder.newFolder("staging_null")
        SafeArchiveExtractor.extractSafely(zip, stagingDir, "overrides")
    }

    @Test(expected = SecurityException::class)
    fun testSymlinkEntryRejection() {
        val zip = tempFolder.newFile("malicious_symlink.zip")
        ZipArchiveOutputStream(FileOutputStream(zip)).use { zos ->
            val entry = ZipArchiveEntry("overrides/symlink_target")
            entry.unixMode = 0xA1FF // S_IFLNK (0xA000) | 0777
            zos.putArchiveEntry(entry)
            zos.write("/etc/passwd".toByteArray())
            zos.closeArchiveEntry()
        }
        val stagingDir = tempFolder.newFolder("staging_symlink")
        SafeArchiveExtractor.extractSafely(zip, stagingDir, "overrides")
    }

    @Test(expected = SecurityException::class)
    fun testDuplicateNormalizedPathRejection() {
        val zip = tempFolder.newFile("duplicate.zip")
        createZipArchive(zip, mapOf(
            "overrides/config/mod.json" to "{1}".toByteArray(),
            "overrides/config\\mod.json" to "{2}".toByteArray() // normalized same path
        ))
        val stagingDir = tempFolder.newFolder("staging_dup")
        SafeArchiveExtractor.extractSafely(zip, stagingDir, "overrides")
    }

    @Test(expected = SecurityException::class)
    fun testExcessiveEntryCountLimitRejection() {
        val zip = tempFolder.newFile("many_entries.zip")
        val map = (1..15).associate { "overrides/file_$it.txt" to "a".toByteArray() }
        createZipArchive(zip, map)

        val stagingDir = tempFolder.newFolder("staging_many")
        // Limit maxEntries = 10
        SafeArchiveExtractor.extractSafely(
            archiveFile = zip,
            stagingDir = stagingDir,
            internalPrefix = "overrides",
            limits = ArchiveLimits(maxEntries = 10)
        )
    }

    @Test(expected = SecurityException::class)
    fun testPerEntrySizeLimitRejection() {
        val zip = tempFolder.newFile("large_entry.zip")
        createZipArchive(zip, mapOf(
            "overrides/big.dat" to ByteArray(2048) { 1 }
        ))
        val stagingDir = tempFolder.newFolder("staging_big")
        SafeArchiveExtractor.extractSafely(
            archiveFile = zip,
            stagingDir = stagingDir,
            internalPrefix = "overrides",
            limits = ArchiveLimits(maxEntrySize = 1024) // 1 KB max
        )
    }

    @Test(expected = SecurityException::class)
    fun testAggregateExpandedSizeLimitRejection() {
        val zip = tempFolder.newFile("aggregate_large.zip")
        createZipArchive(zip, mapOf(
            "overrides/part1.dat" to ByteArray(1500) { 1 },
            "overrides/part2.dat" to ByteArray(1500) { 2 }
        ))
        val stagingDir = tempFolder.newFolder("staging_agg")
        SafeArchiveExtractor.extractSafely(
            archiveFile = zip,
            stagingDir = stagingDir,
            internalPrefix = "overrides",
            limits = ArchiveLimits(maxTotalSize = 2000) // 2000 bytes max total
        )
    }

    @Test(expected = ModpackStorageException::class)
    fun testStorageHeadroomRejection() {
        val zip = tempFolder.newFile("storage_check.zip")
        createZipArchive(zip, mapOf("overrides/test.txt" to "test".toByteArray()))

        val stagingDir = tempFolder.newFolder("staging_storage")
        SafeArchiveExtractor.extractSafely(
            archiveFile = zip,
            stagingDir = stagingDir,
            internalPrefix = "overrides",
            availableStorageBytes = 1000L, // 1000 bytes available
            plannedExpandedSize = 5000L,   // 5000 bytes required -> fail!
            safetyReserveBytes = 1000L
        )
    }

    // =========================================================================
    // GROUP D: COLLISION PROTECTION
    // =========================================================================

    @Test
    fun testCollisionSameFilenameSameHashSkips() {
        val modsDir = tempFolder.newFolder("instance_mods_1")
        val existingMod = File(modsDir, "fabric-api.jar")
        existingMod.writeText("FABRIC_API_CONTENT_V1")
        val sha1 = ModpackCollisionManager.computeSha1(existingMod)

        val eval = ModpackCollisionManager.evaluateCollision(
            incomingName = "fabric-api.jar",
            incomingSha1 = sha1,
            instanceModsDir = modsDir
        )

        assertEquals(CollisionAction.SKIP, eval.action)
        assertEquals(existingMod.absolutePath, eval.existingFile?.absolutePath)
        assertEquals("FABRIC_API_CONTENT_V1", existingMod.readText()) // untouched
    }

    @Test
    fun testCollisionSameFilenameDifferentHashBlocks() {
        val modsDir = tempFolder.newFolder("instance_mods_2")
        val existingMod = File(modsDir, "sodium.jar")
        existingMod.writeText("SODIUM_USER_CUSTOM_BUILD")
        val dummySha1 = "0000000000000000000000000000000000000000"

        val eval = ModpackCollisionManager.evaluateCollision(
            incomingName = "sodium.jar",
            incomingSha1 = dummySha1,
            instanceModsDir = modsDir
        )

        assertEquals(CollisionAction.BLOCK, eval.action)
        assertEquals(existingMod.absolutePath, eval.existingFile?.absolutePath)
        assertEquals("SODIUM_USER_CUSTOM_BUILD", existingMod.readText()) // untouched
    }

    @Test
    fun testCollisionDifferentFilenameSameHashReportsDuplicate() {
        val modsDir = tempFolder.newFolder("instance_mods_3")
        val existingMod = File(modsDir, "iris-mc1.20.1-1.6.4.jar")
        existingMod.writeText("IDENTICAL_IRIS_BYTECODE")
        val sha1 = ModpackCollisionManager.computeSha1(existingMod)

        val eval = ModpackCollisionManager.evaluateCollision(
            incomingName = "iris-1.6.4.jar", // different filename
            incomingSha1 = sha1,             // identical SHA-1
            instanceModsDir = modsDir
        )

        assertEquals(CollisionAction.DUPLICATE_REPORT, eval.action)
        assertEquals(existingMod.absolutePath, eval.existingFile?.absolutePath)
    }

    @Test
    fun testCollisionDifferentFilenameDifferentHashInstalls() {
        val modsDir = tempFolder.newFolder("instance_mods_4")
        val existingMod = File(modsDir, "existing.jar")
        existingMod.writeText("EXISTING_CONTENT")

        val eval = ModpackCollisionManager.evaluateCollision(
            incomingName = "new_unique_mod.jar",
            incomingSha1 = "1111111111111111111111111111111111111111",
            instanceModsDir = modsDir
        )

        assertEquals(CollisionAction.INSTALL, eval.action)
        assertNull(eval.existingFile)
    }

    // =========================================================================
    // GROUP E: TRANSACTION AND RECOVERY
    // =========================================================================

    @Test
    fun testSuccessfulTransactionLifecycle() {
        val instanceDir = tempFolder.newFolder("tx_instance_success")
        val tx = ModpackTransactionManager.createTransaction(instanceDir, "test-tx-1")

        // Prepare staged files
        val stagedMod = File(tx.downloadsDir, "modA.jar")
        stagedMod.writeText("MOD_A_CONTENT")
        val destMod = File(instanceDir, "mods/modA.jar")

        tx.registerOperation(stagedMod, destMod)
        tx.markPrepared()

        val journal = TransactionJournal.load(tx.journalFile)
        assertNotNull(journal)
        assertEquals(TransactionState.PREPARED, journal!!.state)
        assertEquals(1, journal.operations.size)

        // Commit
        val committed = tx.commit()
        assertTrue(committed)
        assertTrue(destMod.exists())
        assertEquals("MOD_A_CONTENT", destMod.readText())
        assertFalse(tx.stagingDir.exists()) // Staging cleaned up
    }

    @Test
    fun testTransactionRollbackPreservesOriginalUserFile() {
        val instanceDir = tempFolder.newFolder("tx_instance_rollback")
        val modsDir = File(instanceDir, "mods").apply { mkdirs() }
        val userMod = File(modsDir, "config.json")
        userMod.writeText("USER_ORIGINAL_CONFIG")

        val tx = ModpackTransactionManager.createTransaction(instanceDir, "test-tx-2")
        val stagedConfig = File(tx.overridesDir, "config.json")
        stagedConfig.writeText("PACK_OVERWRITTEN_CONFIG")

        tx.registerOperation(stagedConfig, userMod)
        tx.markPrepared()

        // Manually trigger rollback before or during commit
        tx.rollback()

        // User file must be 100% preserved!
        assertTrue(userMod.exists())
        assertEquals("USER_ORIGINAL_CONFIG", userMod.readText())
        assertFalse(tx.stagingDir.exists())
    }

    @Test
    fun testCrashRecoveryRestoresPartiallyCommittedOperations() {
        val instanceDir = tempFolder.newFolder("tx_instance_crash")
        val modsDir = File(instanceDir, "mods").apply { mkdirs() }
        val userMod = File(modsDir, "important.dat")
        userMod.writeText("ORIGINAL_USER_DATA")

        val tx = ModpackTransactionManager.createTransaction(instanceDir, "crash-tx-3")
        val stagedFile = File(tx.downloadsDir, "important.dat")
        stagedFile.writeText("NEW_CORRUPTED_DATA")

        val op = tx.registerOperation(stagedFile, userMod)
        tx.markPrepared()

        // Simulate a crash during Phase 2:
        // Staged file was moved to destination, backup created, operation marked completed, but process died before COMMITTED!
        val backupFile = File(op.backupPath!!)
        backupFile.parentFile?.mkdirs()
        Files.move(userMod.toPath(), backupFile.toPath())
        Files.move(stagedFile.toPath(), userMod.toPath())
        op.completed = true
        tx.journalData.state = TransactionState.COMMITTING
        TransactionJournal.save(tx.journalFile, tx.journalData)

        // At this crash point, destination contains NEW_CORRUPTED_DATA!
        assertEquals("NEW_CORRUPTED_DATA", userMod.readText())

        // Now simulate launcher startup crash recovery:
        val recovered = ModpackTransactionManager.recoverTransaction(tx.stagingDir)
        assertTrue(recovered)

        // Verifying recovery: original data is restored, corrupted promoted data is gone!
        assertTrue(userMod.exists())
        assertEquals("ORIGINAL_USER_DATA", userMod.readText())
        assertFalse(tx.stagingDir.exists())
    }

    @Test
    fun testIdempotentCrashRecovery() {
        val instanceDir = tempFolder.newFolder("tx_instance_idempotent")
        val modsDir = File(instanceDir, "mods").apply { mkdirs() }
        val target = File(modsDir, "mod.jar")
        target.writeText("INITIAL")

        val tx = ModpackTransactionManager.createTransaction(instanceDir, "idempotent-tx-4")
        val staged = File(tx.downloadsDir, "mod.jar")
        staged.writeText("STAGED")

        tx.registerOperation(staged, target)
        tx.markPrepared()

        // Run recovery twice in a row!
        val r1 = ModpackTransactionManager.recoverTransaction(tx.stagingDir)
        val r2 = ModpackTransactionManager.recoverTransaction(tx.stagingDir)

        assertTrue(r1)
        assertFalse(r2) // Second call safely returns false because directory is already cleaned!
        assertEquals("INITIAL", target.readText())
    }

    @Test
    fun testStaleStagingCleanup() {
        val instanceDir = tempFolder.newFolder("tx_instance_stale")
        val staleDir = File(instanceDir, ".staging_mrpack_old_123").apply { mkdirs() }
        val journalFile = File(staleDir, "journal.json")
        val staleData = TransactionJournalData("old", instanceDir.absolutePath, TransactionState.PREPARING, 1000L)
        TransactionJournal.save(journalFile, staleData)

        // Set last modified to 2 hours ago
        staleDir.setLastModified(System.currentTimeMillis() - 7200_000L)

        val cleanedCount = ModpackTransactionManager.cleanupStaleTransactions(instanceDir, maxAgeMs = 3600_000L)
        assertEquals(1, cleanedCount)
        assertFalse(staleDir.exists())
    }

    // =========================================================================
    // GROUP F: INSTANCE CONCURRENCY
    // =========================================================================

    @Test
    fun testConcurrentInstallationOnSameInstanceBlocked() {
        val instanceDir = tempFolder.newFolder("concurrency_instance_1")
        val secondBlocked = AtomicBoolean(false)
        val latchStarted = CountDownLatch(1)
        val latchFinish = CountDownLatch(1)

        val t1 = Thread {
            InstanceLockManager.withInstanceLock(instanceDir) {
                latchStarted.countDown()
                latchFinish.await(2, TimeUnit.SECONDS)
            }
        }
        t1.start()

        latchStarted.await(1, TimeUnit.SECONDS)

        // Thread 2 attempts to install on the exact same instance while Thread 1 holds the lock:
        try {
            InstanceLockManager.withInstanceLock(instanceDir) {
                fail("Second installation should have been blocked by InstanceBusyException!")
            }
        } catch (_: InstanceBusyException) {
            secondBlocked.set(true)
        } finally {
            latchFinish.countDown()
            t1.join(2000)
        }

        assertTrue(secondBlocked.get())
        assertFalse(InstanceLockManager.isInstanceLocked(instanceDir))
    }

    @Test
    fun testConcurrentInstallationOnDifferentInstancesAllowed() {
        val instance1 = tempFolder.newFolder("concurrency_inst_A")
        val instance2 = tempFolder.newFolder("concurrency_inst_B")

        val i1Completed = AtomicBoolean(false)
        val i2Completed = AtomicBoolean(false)

        val t1 = Thread {
            InstanceLockManager.withInstanceLock(instance1) {
                Thread.sleep(50)
                i1Completed.set(true)
            }
        }

        val t2 = Thread {
            InstanceLockManager.withInstanceLock(instance2) {
                Thread.sleep(50)
                i2Completed.set(true)
            }
        }

        t1.start()
        t2.start()

        t1.join(2000)
        t2.join(2000)

        assertTrue(i1Completed.get())
        assertTrue(i2Completed.get())
    }
}


package com.modulamobile.migration

import com.google.gson.Gson
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile as ApacheZipFile
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID

data class ImportResult(
    val success: Boolean,
    val transactionId: String,
    val totalEntriesRestored: Int,
    val restoredWorlds: List<String>,
    val restoredMods: List<String>,
    val restoredControls: List<String>,
    val accountsRestored: Int,
    val settingsRestored: Boolean,
    val errorMessage: String? = null
)

class InsufficientStorageException(message: String) : IOException(message)

class MigrationImportEngine(
    private val stagingBaseDir: File,
    private val targetGameHome: File,
    private val targetControlsDir: File?,
    private val targetSkinsDir: File?,
    private val targetCapesDir: File?,
    private val limits: MigrationLimits = MigrationLimits()
) {
    private val gson = Gson()

    /**
     * Inspects the archive and parses the manifest without extracting payload files.
     */
    fun readManifest(archiveFile: File): ModulaBackupManifest {
        if (!archiveFile.exists() || !archiveFile.isFile) {
            throw IllegalArgumentException("Backup archive file does not exist: ${archiveFile.absolutePath}")
        }

        ApacheZipFile.builder().setFile(archiveFile).get().use { zip ->
            val manifestEntry = zip.getEntry("manifest.json")
                ?: throw SecurityValidationException("Missing 'manifest.json' in root of .modulabackup archive")

            zip.getInputStream(manifestEntry).use { input ->
                val json = input.bufferedReader(Charsets.UTF_8).readText()
                val manifest = gson.fromJson(json, ModulaBackupManifest::class.java)
                    ?: throw SecurityValidationException("Failed to parse manifest.json: null object returned")
                MigrationSecurityValidator.validateManifest(manifest, limits)
                return manifest
            }
        }
    }

    /**
     * Executes the full secure transactional import.
     */
    fun executeImport(
        archiveFile: File,
        availableStorageBytes: Long = -1L,
        onProgress: (stage: String, current: Int, total: Int) -> Unit = { _, _, _ -> }
    ): ImportResult {
        val manifest = readManifest(archiveFile)

        // 1. Headroom Pre-flight Check
        if (availableStorageBytes >= 0) {
            val requiredBytes = manifest.totalUncompressedBytes + limits.safetyHeadroomBytes
            if (availableStorageBytes < requiredBytes) {
                throw InsufficientStorageException(
                    "Insufficient storage space: available $availableStorageBytes bytes (${availableStorageBytes / 1024 / 1024} MB), " +
                    "required $requiredBytes bytes (${requiredBytes / 1024 / 1024} MB with 500 MB reserve)"
                )
            }
        }

        val transactionId = UUID.randomUUID().toString()
        val stagingDir = File(stagingBaseDir, "migration_staging_$transactionId")
        val journalFile = File(stagingBaseDir, "migration_journal_$transactionId.json")

        if (stagingDir.exists()) FileUtils.deleteQuietly(stagingDir)
        stagingDir.mkdirs()

        val journal = MigrationJournalData(
            transactionId = transactionId,
            stagingDir = stagingDir.absolutePath,
            targetDir = targetGameHome.absolutePath,
            state = MigrationState.PREPARING
        )
        MigrationTransactionJournal.save(journalFile, journal)

        val restoredWorlds = mutableListOf<String>()
        val restoredMods = mutableListOf<String>()
        val restoredControls = mutableListOf<String>()

        try {
            // 2. Safe Extraction to Staging
            onProgress("EXTRACTING", 0, manifest.entries.size)
            extractEntriesSafely(archiveFile, stagingDir, manifest, onProgress)

            // 3. SHA-256 Checksum Verification
            onProgress("VERIFYING_CHECKSUMS", 0, manifest.entries.size)
            for ((index, entry) in manifest.entries.withIndex()) {
                val extractedFile = File(stagingDir, entry.relativePath)
                if (!extractedFile.exists() || !extractedFile.isFile) {
                    throw SecurityValidationException("Extracted entry file missing in staging: ${entry.relativePath}")
                }
                if (!MigrationSecurityValidator.verifyChecksum(extractedFile, entry.sha256)) {
                    throw SecurityValidationException(
                        "Checksum verification failed for '${entry.relativePath}'. Expected: ${entry.sha256}, Actual: ${MigrationSecurityValidator.computeSha256(extractedFile)}"
                    )
                }
                onProgress("VERIFYING_CHECKSUMS", index + 1, manifest.entries.size)
            }

            // 4. Plan Destination Operations & Resolve Collisions
            journal.state = MigrationState.PREPARED
            MigrationTransactionJournal.save(journalFile, journal)

            val worldRenames = mutableMapOf<String, String>()

            for (entry in manifest.entries) {
                val stagedFile = File(stagingDir, entry.relativePath)
                val destinationFile = resolveDestination(entry, worldRenames)

                destinationFile.parentFile?.mkdirs()

                journal.operations.add(
                    MigrationJournalOperation(
                        operationId = UUID.randomUUID().toString(),
                        stagedPath = stagedFile.absolutePath,
                        destinationPath = destinationFile.absolutePath,
                        backupPath = null, // Collision resolution renames rather than overwriting
                        completed = false
                    )
                )

                if (entry.type == BackupEntryType.WORLD_FILE && entry.instanceName != null) {
                    val worldName = worldRenames[entry.relativePath] ?: destinationFile.parentFile?.name ?: "Unknown"
                    if (!restoredWorlds.contains(worldName)) restoredWorlds.add(worldName)
                } else if (entry.type == BackupEntryType.MOD || entry.type == BackupEntryType.MOD_DISABLED) {
                    restoredMods.add(destinationFile.name)
                } else if (entry.type == BackupEntryType.CONTROL_LAYOUT) {
                    restoredControls.add(destinationFile.name)
                }
            }

            // 5. Commit Transaction (Atomic Moves)
            journal.state = MigrationState.COMMITTING
            MigrationTransactionJournal.save(journalFile, journal)
            onProgress("COMMITTING", 0, journal.operations.size)

            for ((index, op) in journal.operations.withIndex()) {
                val src = File(op.stagedPath)
                val dst = File(op.destinationPath)
                dst.parentFile?.mkdirs()

                // Move file
                if (!src.renameTo(dst)) {
                    FileUtils.copyFile(src, dst)
                    src.delete()
                }
                op.completed = true
                onProgress("COMMITTING", index + 1, journal.operations.size)
            }

            journal.state = MigrationState.COMMITTED
            MigrationTransactionJournal.save(journalFile, journal)

            // 6. Cleanup Staging and Journal
            FileUtils.deleteQuietly(stagingDir)
            FileUtils.deleteQuietly(journalFile)

            return ImportResult(
                success = true,
                transactionId = transactionId,
                totalEntriesRestored = manifest.entries.size,
                restoredWorlds = restoredWorlds,
                restoredMods = restoredMods,
                restoredControls = restoredControls,
                accountsRestored = manifest.accounts.size,
                settingsRestored = manifest.settings != null
            )

        } catch (e: Exception) {
            // Atomic Rollback on Any Failure
            MigrationTransactionJournal.rollback(journalFile, journal)
            FileUtils.deleteQuietly(stagingDir)
            FileUtils.deleteQuietly(journalFile)
            throw e
        }
    }

    private fun extractEntriesSafely(
        archiveFile: File,
        stagingDir: File,
        manifest: ModulaBackupManifest,
        onProgress: (stage: String, current: Int, total: Int) -> Unit
    ) {
        val canonicalStaging = stagingDir.canonicalFile

        ApacheZipFile.builder().setFile(archiveFile).get().use { zip ->
            var count = 0
            for (entryMeta in manifest.entries) {
                count++
                val zipEntry = zip.getEntry(entryMeta.relativePath)
                    ?: throw SecurityValidationException("Archive does not contain expected entry: ${entryMeta.relativePath}")

                // Symlink rejection
                val unixMode = zipEntry.unixMode
                val isSymlink = zipEntry.isUnixSymlink || ((unixMode and 0xF000) == 0xA000)
                if (isSymlink) {
                    throw SecurityValidationException("Symlink entries are forbidden in backup archive: ${zipEntry.name}")
                }

                // Zip Slip Canonicalization check
                val targetFile = File(stagingDir, entryMeta.relativePath)
                if (!targetFile.canonicalPath.startsWith(canonicalStaging.path + File.separator)) {
                    throw SecurityValidationException("Zip Slip path traversal attempt: ${entryMeta.relativePath}")
                }

                targetFile.parentFile?.mkdirs()

                zip.getInputStream(zipEntry).use { input ->
                    FileOutputStream(targetFile).use { output ->
                        val buffer = ByteArray(65536)
                        var read: Int
                        var entryBytes = 0L
                        while (input.read(buffer).also { read = it } != -1) {
                            entryBytes += read
                            if (entryBytes > limits.maxEntrySize) {
                                throw SecurityValidationException("Entry exceeded maximum size: ${entryMeta.relativePath}")
                            }
                            output.write(buffer, 0, read)
                        }
                    }
                }
                onProgress("EXTRACTING", count, manifest.entries.size)
            }
        }
    }

    private fun resolveDestination(entry: BackupEntry, worldRenames: MutableMap<String, String>): File {
        val path = entry.relativePath

        return when {
            path.startsWith("minecraft/") -> {
                val rel = path.removePrefix("minecraft/")
                if (rel.contains("/saves/")) {
                    resolveWorldDestination(rel, worldRenames, entry.relativePath)
                } else {
                    File(targetGameHome, rel)
                }
            }
            path.startsWith("controls/") -> {
                val fileName = path.removePrefix("controls/")
                val baseControlsDir = targetControlsDir ?: File(targetGameHome.parentFile, "control_layouts")
                var targetFile = File(baseControlsDir, fileName)
                if (targetFile.exists()) {
                    val nameWithoutExt = targetFile.nameWithoutExtension
                    targetFile = File(baseControlsDir, "${nameWithoutExt}_imported.json")
                }
                targetFile
            }
            path.startsWith("skins/") -> {
                val fileName = path.removePrefix("skins/")
                val baseSkinsDir = targetSkinsDir ?: File(targetGameHome, "account_skins")
                File(baseSkinsDir, fileName)
            }
            path.startsWith("capes/") -> {
                val fileName = path.removePrefix("capes/")
                val baseCapesDir = targetCapesDir ?: File(targetGameHome, "account_capes")
                File(baseCapesDir, fileName)
            }
            path.startsWith("settings/") -> {
                File(targetGameHome, path)
            }
            else -> {
                File(targetGameHome, path)
            }
        }
    }

    private fun resolveWorldDestination(
        relUnderMinecraft: String,
        worldRenames: MutableMap<String, String>,
        originalRelativePath: String
    ): File {
        // e.g. "versions/Fabric/saves/SurvivalWorld/level.dat"
        // or "saves/SurvivalWorld/level.dat"
        val savesIndex = relUnderMinecraft.indexOf("/saves/")
        val prefix = relUnderMinecraft.substring(0, savesIndex + 7) // "versions/Fabric/saves/"
        val subPath = relUnderMinecraft.substring(savesIndex + 7) // "SurvivalWorld/level.dat"

        val worldDirName = subPath.substringBefore("/") // "SurvivalWorld"
        val worldRelativeSub = subPath.substringAfter("/") // "level.dat"

        val finalWorldName = worldRenames.getOrPut(prefix + worldDirName) {
            val destinationParent = File(targetGameHome, prefix)
            val candidateDir = File(destinationParent, worldDirName)
            if (candidateDir.exists()) {
                // Collision policy: rename imported world
                var rename = "$worldDirName (Imported)"
                var counter = 2
                while (File(destinationParent, rename).exists()) {
                    rename = "$worldDirName (Imported $counter)"
                    counter++
                }
                rename
            } else {
                worldDirName
            }
        }

        return File(targetGameHome, "$prefix$finalWorldName/$worldRelativeSub")
    }
}


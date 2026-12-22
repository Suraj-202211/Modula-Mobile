package com.modulamobile.mods

import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Utility responsible for safe, atomic mod file operations:
 * - Path traversal defense
 * - Staged installation (download to unique .tmp, verify, then atomic move)
 * - Safe rollback preserving existing installed mods
 * - Deterministic, byte-verified enable/disable renaming
 * - Canonical-path confined deletion
 */
object ModInstallationManager {

    /**
     * Verifies that the destination file stays safely inside the canonical mods directory,
     * guarding against path traversal (e.g. "../", absolute paths, symlinks escaping).
     */
    fun getSafeModFile(modsDir: File, rawFilename: String): File {
        val raw = rawFilename.trim()
        if (raw.isBlank() || raw.contains("/") || raw.contains("\\") || raw.contains("..")) {
            throw IllegalArgumentException("Invalid mod filename or path traversal detected: $rawFilename")
        }
        val sanitized = File(raw).name.trim()
        if (sanitized.isBlank() || sanitized == "." || sanitized == "..") {
            throw IllegalArgumentException("Invalid mod filename: $rawFilename")
        }
        val target = File(modsDir, sanitized)
        val canonicalMods = modsDir.canonicalFile
        val canonicalTarget = target.canonicalFile
        val targetParent = canonicalTarget.parentFile

        if (targetParent == null || targetParent != canonicalMods) {
            throw SecurityException("Path traversal detected: '$rawFilename' resolves outside mods directory")
        }
        return target
    }

    /**
     * Computes the SHA-1 hexadecimal checksum of the given file.
     */
    fun computeSha1(file: File): String {
        if (!file.exists() || !file.isFile) return ""
        val digest = MessageDigest.getInstance("SHA-1")
        FileInputStream(file).use { fis ->
            val buffer = ByteArray(65536)
            var bytesRead: Int
            while (fis.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * Installs a mod safely from a temporary staging file into its final destination:
     * 1. Validates that the staging file exists and is not empty.
     * 2. If expectedSha1 is provided, verifies byte integrity. On mismatch, deletes staging file without touching destination.
     * 3. Atomically moves staging file to destination file (protecting existing destination if staging failed).
     *
     * @return true if installation succeeded.
     * @throws IllegalStateException on SHA-1 mismatch or corrupt staging artifact.
     */
    fun installModSafely(
        tempStagingFile: File,
        destinationFile: File,
        expectedSha1: String? = null,
        enforceDependencies: Boolean = false,
        modsDir: File? = null,
        currentMinecraftVersion: String = ""
    ): Boolean {
        if (!tempStagingFile.exists() || tempStagingFile.length() == 0L) {
            if (tempStagingFile.exists()) tempStagingFile.delete()
            throw IllegalStateException("Staging file is missing or empty: ${tempStagingFile.name}")
        }

        // Integrity verification
        if (!expectedSha1.isNullOrBlank()) {
            val actualSha1 = computeSha1(tempStagingFile)
            if (!actualSha1.equals(expectedSha1.trim(), ignoreCase = true)) {
                tempStagingFile.delete()
                throw IllegalStateException("SHA-1 mismatch for ${destinationFile.name}: expected $expectedSha1, got $actualSha1. Existing mod preserved.")
            }
        }

        // Mandatory dependency verification before file promotion
        if (enforceDependencies && modsDir != null) {
            val details = ModDependencyValidator.extractMetadataDetails(tempStagingFile)
            if (details is MetadataExtractionResult.Success) {
                val installedIds = mutableSetOf<String>()
                modsDir.listFiles { f -> f.isFile && f.extension.equals("jar", ignoreCase = true) }?.forEach { jar ->
                    if (jar.name != destinationFile.name && jar.name != tempStagingFile.name) {
                        val metaList = ModDependencyValidator.extractMetadata(jar)
                        metaList.forEach { m ->
                            installedIds.add(m.modId.lowercase())
                            m.provides.forEach { p -> installedIds.add(p.lowercase()) }
                        }
                    }
                }
                for (meta in details.metadataList) {
                    for (dep in meta.requiredDependencies) {
                        val lowerDep = dep.modId.lowercase()
                        if (dep.mandatory && lowerDep != "minecraft" && !ModDependencyValidator.RUNTIME_PROVIDERS.contains(lowerDep)) {
                            val isFabricAlias = lowerDep == "fabric" && (installedIds.contains("fabric-api") || installedIds.contains("fabricapi"))
                            if (!installedIds.contains(lowerDep) && !isFabricAlias) {
                                if (tempStagingFile.exists()) tempStagingFile.delete()
                                throw IllegalStateException("Installation blocked: missing mandatory dependency '${dep.modId}' required by ${meta.name}")
                            }
                        }
                    }
                }
            }
        }

        // Atomic move into destination
        return try {
            Files.move(
                tempStagingFile.toPath(),
                destinationFile.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
            true
        } catch (e: Exception) {
            // Fallback for filesystems that do not support atomic move
            try {
                Files.move(
                    tempStagingFile.toPath(),
                    destinationFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING
                )
                true
            } catch (ex: Exception) {
                if (tempStagingFile.exists()) tempStagingFile.delete()
                throw IOException("Failed to install mod into ${destinationFile.name}: ${ex.message}", ex)
            }
        }
    }

    /**
     * Toggles a mod between enabled (.jar) and disabled (.jar.disabled).
     * Ensures:
     * - Source file exists.
     * - File is strictly inside modsDir (path traversal check).
     * - Destination does not already exist (prevents accidental silent overwrite).
     * - Byte contents remain identical after toggle.
     */
    fun toggleModSafely(modFile: File, modsDir: File): File {
        val canonicalMods = modsDir.canonicalFile
        val canonicalMod = modFile.canonicalFile
        if (canonicalMod.parentFile != canonicalMods) {
            throw SecurityException("Mod file must be inside mods directory")
        }

        if (!modFile.exists() || !modFile.isFile) {
            throw IllegalArgumentException("Mod file does not exist: ${modFile.name}")
        }

        val originalHash = computeSha1(modFile)
        val destFile: File = if (modFile.name.endsWith(".disabled", ignoreCase = true)) {
            File(modsDir, modFile.name.removeSuffix(".disabled"))
        } else {
            File(modsDir, "${modFile.name}.disabled")
        }

        if (destFile.exists()) {
            throw IllegalStateException("Destination file already exists: ${destFile.name}")
        }

        val renamed = modFile.renameTo(destFile)
        if (!renamed) {
            throw IOException("Failed to rename ${modFile.name} to ${destFile.name}")
        }

        // Streaming SHA-1 verification (64 KB buffer, constant memory)
        val toggledHash = computeSha1(destFile)
        if (originalHash.isEmpty() || originalHash != toggledHash) {
            // Critical integrity rollback
            destFile.renameTo(modFile)
            throw IllegalStateException("Byte corruption detected during mod toggle of ${modFile.name}")
        }

        return destFile
    }

    /**
     * Deletes a mod safely, confirming canonical containment within the active instance mods directory.
     */
    fun deleteModSafely(modFile: File, modsDir: File): Boolean {
        val canonicalMods = modsDir.canonicalFile
        val canonicalMod = modFile.canonicalFile
        if (canonicalMod.parentFile != canonicalMods) {
            throw SecurityException("Cannot delete file outside active instance mods directory")
        }

        if (!modFile.exists()) {
            return false // Already deleted or not found
        }

        return modFile.delete()
    }
}


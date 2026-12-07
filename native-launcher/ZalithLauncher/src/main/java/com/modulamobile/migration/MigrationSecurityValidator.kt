package com.modulamobile.migration

import org.apache.commons.codec.digest.DigestUtils
import java.io.File
import java.io.InputStream
import java.util.regex.Pattern

data class MigrationLimits(
    val maxEntries: Int = 50_000,
    val maxEntrySize: Long = 500 * 1024 * 1024L,       // 500 MB per entry
    val maxTotalSize: Long = 10L * 1024 * 1024 * 1024L, // 10 GB total
    val maxRatio: Double = 100.0,                      // 100:1 compression ratio
    val safetyHeadroomBytes: Long = 500 * 1024 * 1024L // 500 MB reserve
)

class SecurityValidationException(message: String) : SecurityException(message)

object MigrationSecurityValidator {

    private val WINDOWS_DRIVE_PATTERN = Pattern.compile("^[a-zA-Z]:.*")
    private val FORBIDDEN_CREDENTIAL_KEYS = listOf(
        "accesstoken", "refreshtoken", "password", "clienttoken", "xuid", "session"
    )

    /**
     * Validates an entry relative path against Zip Slip, traversal, UNC, drive letters, and null bytes.
     */
    fun validateRelativePath(path: String): String {
        if (path.isEmpty()) {
            throw SecurityValidationException("Archive entry path cannot be empty")
        }

        // Null byte injection check
        if (path.contains("\u0000")) {
            throw SecurityValidationException("Null byte detected in archive path: $path")
        }

        // Absolute / Drive / UNC checks
        if (path.startsWith("/") || path.startsWith("\\") || WINDOWS_DRIVE_PATTERN.matcher(path).matches()) {
            throw SecurityValidationException("Absolute or drive path is forbidden: $path")
        }
        if (path.startsWith("//") || path.startsWith("\\\\")) {
            throw SecurityValidationException("UNC path is forbidden: $path")
        }

        // Normalize separators
        val normalized = path.replace("\\", "/")

        // Path Traversal (Zip Slip) checks
        val parts = normalized.split("/")
        for (part in parts) {
            if (part == ".." || part == ".") {
                throw SecurityValidationException("Directory traversal component '$part' detected in path: $path")
            }
        }

        if (normalized.contains("../") || normalized.endsWith("/..")) {
            throw SecurityValidationException("Zip Slip path traversal attempt detected: $path")
        }

        return normalized
    }

    /**
     * Validates the structure, entry counts, sizes, and credential sanitization of the manifest.
     */
    fun validateManifest(manifest: ModulaBackupManifest, limits: MigrationLimits = MigrationLimits()) {
        if (manifest.schemaVersion != 1) {
            throw SecurityValidationException("Unsupported schemaVersion: ${manifest.schemaVersion}. Only version 1 is supported.")
        }

        if (manifest.entries.isEmpty()) {
            throw SecurityValidationException("Manifest contains 0 entries. Valid backup must contain at least one entry.")
        }

        if (manifest.entries.size > limits.maxEntries) {
            throw SecurityValidationException("Manifest entry count (${manifest.entries.size}) exceeds limit (${limits.maxEntries})")
        }

        val seenPaths = HashSet<String>()
        var calculatedTotalBytes = 0L

        for (entry in manifest.entries) {
            val normalizedPath = validateRelativePath(entry.relativePath)
            if (!seenPaths.add(normalizedPath.lowercase())) {
                throw SecurityValidationException("Duplicate normalized entry path in manifest: ${entry.relativePath}")
            }

            if (entry.sizeBytes < 0) {
                throw SecurityValidationException("Negative size for entry: ${entry.relativePath}")
            }

            if (entry.sizeBytes > limits.maxEntrySize) {
                throw SecurityValidationException("Entry exceeds maximum permitted size (${entry.sizeBytes} > ${limits.maxEntrySize}): ${entry.relativePath}")
            }

            if (entry.sha256.length != 64 || !entry.sha256.matches(Regex("^[0-9a-fA-F]{64}$"))) {
                throw SecurityValidationException("Invalid SHA-256 hash for entry '${entry.relativePath}': ${entry.sha256}")
            }

            calculatedTotalBytes += entry.sizeBytes
        }

        if (calculatedTotalBytes > limits.maxTotalSize) {
            throw SecurityValidationException("Total uncompressed size ($calculatedTotalBytes bytes) exceeds limit (${limits.maxTotalSize} bytes)")
        }

        // Validate accounts sanitization
        for (account in manifest.accounts) {
            if (account.username.isBlank()) {
                throw SecurityValidationException("Account with blank username detected in manifest")
            }

            // Microsoft and non-offline accounts must require reauth
            if (account.accountType.uppercase() != "OFFLINE" && !account.requiresReauth) {
                throw SecurityValidationException("Account '${account.username}' of type '${account.accountType}' must have requiresReauth=true")
            }
        }
    }

    /**
     * Computes the SHA-256 checksum of an InputStream.
     */
    fun computeSha256(inputStream: InputStream): String {
        return DigestUtils.sha256Hex(inputStream).lowercase()
    }

    /**
     * Computes the SHA-256 checksum of a File.
     */
    fun computeSha256(file: File): String {
        if (!file.exists() || !file.isFile) {
            throw IllegalArgumentException("File does not exist or is not a file: ${file.absolutePath}")
        }
        return file.inputStream().use { computeSha256(it) }
    }

    /**
     * Verifies that the file's SHA-256 matches the expected hash.
     */
    fun verifyChecksum(file: File, expectedSha256: String): Boolean {
        val actual = computeSha256(file)
        return actual.equals(expectedSha256.trim(), ignoreCase = true)
    }
}


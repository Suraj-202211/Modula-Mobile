package com.modulamobile.modpack

import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipFile as ApacheZipFile
import java.io.*
import java.util.regex.Pattern

data class ArchiveLimits(
    val maxEntries: Int = 10_000,
    val maxEntrySize: Long = 500 * 1024 * 1024L,       // 500 MB per entry
    val maxTotalSize: Long = 2500L * 1024 * 1024L,     // 2.5 GB total expanded
    val maxRatio: Double = 100.0                       // 100:1 compression ratio limit
)

object SafeArchiveExtractor {

    private val WINDOWS_DRIVE_PATTERN = Pattern.compile("^[a-zA-Z]:.*")

    /**
     * Extracts files safely from an archive into an isolated staging directory with strict bounds enforcement.
     */
    fun extractSafely(
        archiveFile: File,
        stagingDir: File,
        internalPrefix: String = "",
        limits: ArchiveLimits = ArchiveLimits(),
        availableStorageBytes: Long = -1L,
        plannedExpandedSize: Long = 0L,
        stagedDownloadsSize: Long = 0L,
        existingPreservedSize: Long = 0L,
        safetyReserveBytes: Long = 500 * 1024 * 1024L // 500 MB reserve
    ): List<File> {
        if (!archiveFile.exists() || !archiveFile.isFile) {
            throw IllegalArgumentException("Archive file does not exist or is not a regular file: ${archiveFile.absolutePath}")
        }

        // 1. Storage Headroom Check
        if (availableStorageBytes >= 0) {
            val requiredSpace = plannedExpandedSize + stagedDownloadsSize + existingPreservedSize + safetyReserveBytes
            if (availableStorageBytes < requiredSpace) {
                throw ModpackStorageException(
                    "Insufficient storage headroom. Available: $availableStorageBytes bytes (${availableStorageBytes / (1024 * 1024)} MB), " +
                    "Required: $requiredSpace bytes (${requiredSpace / (1024 * 1024)} MB)"
                )
            }
        }

        if (!stagingDir.exists()) {
            stagingDir.mkdirs()
        }
        val canonicalStaging = stagingDir.canonicalFile
        val prefix = when {
            internalPrefix.isEmpty() -> ""
            internalPrefix.endsWith("/") -> internalPrefix
            else -> "$internalPrefix/"
        }

        val extractedFiles = mutableListOf<File>()
        val seenPaths = HashSet<String>()
        var totalDecompressedBytes = 0L
        var totalEntries = 0

        ApacheZipFile.builder().setFile(archiveFile).get().use { zip ->
            val entries = zip.entries
            while (entries.hasMoreElements()) {
                totalEntries++
                if (totalEntries > limits.maxEntries) {
                    throw SecurityException("Archive exceeds maximum permitted entry count (${limits.maxEntries})")
                }

                val entry = entries.nextElement() as ZipArchiveEntry
                val rawName = entry.name

                // Check prefix
                if (!rawName.startsWith(prefix)) continue

                val relative = rawName.removePrefix(prefix)
                if (relative.isEmpty()) continue

                // 2. Symlink Protection (S_IFLNK = octal 0120000 = hex 0xA000)
                val unixMode = entry.unixMode
                val isSymlink = entry.isUnixSymlink || ((unixMode and 0xF000) == 0xA000)
                if (isSymlink) {
                    throw SecurityException("Symlinks are strictly forbidden in modpack archives: $rawName")
                }

                // 3. Path Traversal & Forbidden Characters
                if (relative.contains("\u0000")) {
                    throw SecurityException("Null byte detected in entry path: $rawName")
                }
                if (relative.startsWith("/") || relative.startsWith("\\") || WINDOWS_DRIVE_PATTERN.matcher(relative).matches()) {
                    throw SecurityException("Absolute paths are forbidden in archive: $rawName")
                }
                if (relative.startsWith("//") || relative.startsWith("\\\\")) {
                    throw SecurityException("UNC paths are forbidden in archive: $rawName")
                }
                if (relative.contains("../") || relative.contains("..\\") || relative == ".." || relative.endsWith("/..") || relative.endsWith("\\..")) {
                    throw SecurityException("Zip Slip path traversal attempt detected: $rawName")
                }

                val normalizedRelative = relative.replace('\\', '/').trim('/')
                if (!seenPaths.add(normalizedRelative)) {
                    throw SecurityException("Duplicate normalized archive path detected: $normalizedRelative")
                }

                val targetFile = File(canonicalStaging, normalizedRelative)
                val canonicalTarget = targetFile.canonicalFile

                val stagingPrefix = canonicalStaging.path + File.separator
                if (canonicalTarget != canonicalStaging && !canonicalTarget.path.startsWith(stagingPrefix)) {
                    throw SecurityException("Resolved destination is outside staging directory: $rawName -> ${canonicalTarget.path}")
                }

                if (entry.isDirectory) {
                    canonicalTarget.mkdirs()
                    continue
                }

                canonicalTarget.parentFile?.mkdirs()

                // 4. Stream-level Decompressed Byte Counting & Ratio Check
                val compressedSize = entry.compressedSize
                var entryBytesWritten = 0L

                zip.getInputStream(entry).use { inputStream ->
                    FileOutputStream(canonicalTarget).use { outputStream ->
                        val buffer = ByteArray(65536)
                        var readBytes: Int
                        while (inputStream.read(buffer).also { readBytes = it } != -1) {
                            entryBytesWritten += readBytes
                            totalDecompressedBytes += readBytes

                            // Per-entry size limit
                            if (entryBytesWritten > limits.maxEntrySize) {
                                throw SecurityException("Archive entry '$rawName' exceeds maximum entry size (${limits.maxEntrySize} bytes)")
                            }

                            // Aggregate expanded size limit
                            if (totalDecompressedBytes > limits.maxTotalSize) {
                                throw SecurityException("Archive exceeds maximum aggregate uncompressed size (${limits.maxTotalSize} bytes)")
                            }

                            // Compression ratio check (for entries over 1 MB uncompressed)
                            if (compressedSize > 0 && entryBytesWritten > 1_000_000L) {
                                val ratio = entryBytesWritten.toDouble() / compressedSize.toDouble()
                                if (ratio > limits.maxRatio) {
                                    throw SecurityException("Potential Zip Bomb detected: compression ratio $ratio:1 on entry '$rawName' exceeds limit ${limits.maxRatio}:1")
                                }
                            }

                            outputStream.write(buffer, 0, readBytes)
                        }
                    }
                }
                extractedFiles.add(canonicalTarget)
            }
        }

        return extractedFiles
    }
}


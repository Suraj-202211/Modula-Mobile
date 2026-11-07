package com.modulamobile.modpack

import com.google.gson.Gson
import com.google.gson.JsonSyntaxException
import com.movtery.zalithlauncher.game.download.modpack.platform.modrinth.ModrinthManifest
import java.net.URI
import java.util.regex.Pattern

object ModrinthManifestValidator {

    private val gson = Gson()
    private val SHA1_PATTERN = Pattern.compile("^[0-9a-fA-F]{40}$")
    private val SHA512_PATTERN = Pattern.compile("^[0-9a-fA-F]{128}$")
    private val WINDOWS_DRIVE_PATTERN = Pattern.compile("^[a-zA-Z]:.*")

    private val SUPPORTED_LOADERS = setOf(
        "fabric-loader",
        "forge",
        "neoforge",
        "quilt-loader"
    )

    /**
     * Validates raw JSON string of modrinth.index.json against Modrinth v1 spec and security rules.
     * Throws ModpackValidationException or SecurityException if invalid.
     */
    fun validateManifestJson(jsonString: String): ModrinthManifest {
        if (jsonString.isBlank()) {
            throw ModpackValidationException("Manifest JSON cannot be empty or blank")
        }

        val manifest = try {
            gson.fromJson(jsonString, ModrinthManifest::class.java)
        } catch (e: JsonSyntaxException) {
            throw ModpackValidationException("Malformed or truncated manifest JSON: ${e.message}")
        } ?: throw ModpackValidationException("Parsed manifest is null")

        validateManifest(manifest)
        return manifest
    }

    /**
     * Validates an existing ModrinthManifest object against format v1 requirements.
     */
    fun validateManifest(manifest: ModrinthManifest) {
        // 1. Header Validation
        if (manifest.game != "minecraft") {
            throw ModpackValidationException("Unsupported game identifier '${manifest.game}'. Expected 'minecraft'")
        }
        if (manifest.formatVersion != 1) {
            throw ModpackValidationException("Unsupported formatVersion ${manifest.formatVersion}. Expected 1")
        }
        if (manifest.name.isNullOrBlank()) {
            throw ModpackValidationException("Modpack name must not be blank")
        }
        if (manifest.versionId.isNullOrBlank()) {
            throw ModpackValidationException("Modpack versionId must not be blank")
        }

        // 2. Dependencies Validation
        val deps = manifest.dependencies
        if (deps.isNullOrEmpty()) {
            throw ModpackValidationException("Manifest dependencies map cannot be missing or empty")
        }
        val mcVer = deps["minecraft"]
        if (mcVer.isNullOrBlank()) {
            throw ModpackValidationException("Missing required dependency 'minecraft'")
        }
        val hasLoader = deps.keys.any { it in SUPPORTED_LOADERS }
        if (!hasLoader) {
            throw ModpackValidationException("Manifest must declare at least one supported loader: ${SUPPORTED_LOADERS.joinToString(", ")}")
        }

        // 3. Files Validation
        val files = manifest.files
        if (files == null) {
            throw ModpackValidationException("Manifest files list cannot be null")
        }

        for ((index, file) in files.withIndex()) {
            validateFileEntry(file, index)
        }
    }

    private fun validateFileEntry(file: ModrinthManifest.ManifestFile, index: Int) {
        val path = file.path
        if (path.isNullOrBlank()) {
            throw ModpackValidationException("File at index $index has blank path")
        }

        // Path security checks
        if (path.contains("\u0000")) {
            throw SecurityException("Null byte detected in file path: $path")
        }
        if (path.startsWith("/") || path.startsWith("\\") || WINDOWS_DRIVE_PATTERN.matcher(path).matches()) {
            throw SecurityException("Absolute paths are forbidden: $path")
        }
        if (path.startsWith("//") || path.startsWith("\\\\")) {
            throw SecurityException("UNC paths are forbidden: $path")
        }
        if (path.contains("../") || path.contains("..\\") || path == ".." || path.endsWith("/..") || path.endsWith("\\..")) {
            throw SecurityException("Path traversal attempt detected in path: $path")
        }

        // Downloads validation
        val downloads = file.downloads
        if (downloads.isNullOrEmpty()) {
            throw ModpackValidationException("File '$path' has no download URLs")
        }
        for (url in downloads) {
            if (url.isNullOrBlank()) {
                throw ModpackValidationException("File '$path' contains a blank download URL")
            }
            val uri = try {
                URI(url)
            } catch (e: Exception) {
                throw SecurityException("Invalid URL syntax '$url' for file '$path'")
            }
            val scheme = uri.scheme?.lowercase()
            if (scheme != "https") {
                throw SecurityException("Unsupported or insecure download scheme '$scheme' in '$url'. Only HTTPS is permitted.")
            }
        }

        // Hashes validation
        val hashes = file.hashes ?: throw ModpackValidationException("File '$path' is missing hash declarations")
        val sha1 = hashes.sha1
        if (sha1.isNullOrBlank() || !SHA1_PATTERN.matcher(sha1).matches()) {
            throw ModpackValidationException("File '$path' has invalid or missing SHA-1 hash: '$sha1'")
        }
        val sha512 = hashes.sha512
        if (!sha512.isNullOrBlank() && !SHA512_PATTERN.matcher(sha512).matches()) {
            throw ModpackValidationException("File '$path' has invalid SHA-512 hash: '$sha512'")
        }

        // File size validation
        if (file.fileSize <= 0) {
            throw ModpackValidationException("File '$path' has invalid declared fileSize: ${file.fileSize}")
        }

        // Environment validation
        val clientEnv = file.env?.client?.lowercase()
        if (clientEnv != null && clientEnv !in setOf("required", "optional", "unsupported")) {
            throw ModpackValidationException("File '$path' has unknown env.client value '$clientEnv'")
        }
    }

    /**
     * Filters files for client installation according to Modrinth environment rules and optional policy.
     */
    fun filterFilesForClient(
        files: Array<ModrinthManifest.ManifestFile>,
        includeOptional: Boolean = true
    ): List<ModrinthManifest.ManifestFile> {
        return files.filter { file ->
            val clientEnv = file.env?.client?.lowercase() ?: "required" // Modrinth spec default is required
            when (clientEnv) {
                "unsupported" -> false
                "optional" -> includeOptional
                "required" -> true
                else -> true
            }
        }
    }
}


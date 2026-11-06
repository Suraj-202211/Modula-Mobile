package com.modulamobile.mods

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.movtery.zalithlauncher.game.version.mod.LocalMod
import java.io.File
import java.util.zip.ZipFile

sealed interface ModDependencyIssue {
    val modName: String
    val description: String

    data class MissingDependency(
        override val modName: String,
        val requiredModId: String,
        val versionRange: String = ""
    ) : ModDependencyIssue {
        override val description: String
            get() = "Requires '$requiredModId'${if (versionRange.isNotEmpty()) " ($versionRange)" else ""} which is not installed or enabled."
    }

    data class IncompatibleMinecraftVersion(
        override val modName: String,
        val requiredMcVersion: String,
        val actualMcVersion: String
    ) : ModDependencyIssue {
        override val description: String
            get() = "Requires Minecraft $requiredMcVersion, but current profile is $actualMcVersion."
    }

    data class Conflict(
        override val modName: String,
        val conflictingModId: String
    ) : ModDependencyIssue {
        override val description: String
            get() = "Conflicts with installed mod '$conflictingModId'."
    }
}

data class ModValidationResult(
    val isValid: Boolean,
    val issues: List<ModDependencyIssue>,
    val scannedModCount: Int
)

object ModDependencyValidator {
    private val gson = Gson()

    /**
     * Standard built-in runtime identifiers that should not be looked up as jar mods
     */
    private val RUNTIME_PROVIDERS = setOf(
        "minecraft", "java", "fabricloader", "forge", "neoforge", "quilt_loader"
    )

    /**
     * Validates all enabled mods in the given mods directory against installed mods and target MC version.
     */
    fun validateMods(
        modsDir: File,
        currentMinecraftVersion: String = "",
        currentLoader: String? = null
    ): ModValidationResult {
        if (!modsDir.exists() || !modsDir.isDirectory) {
            return ModValidationResult(isValid = true, issues = emptyList(), scannedModCount = 0)
        }

        val jarFiles = modsDir.listFiles { f -> f.isFile && f.extension.equals("jar", ignoreCase = true) }
            ?: return ModValidationResult(isValid = true, issues = emptyList(), scannedModCount = 0)

        // First pass: index all installed and enabled mod IDs
        val installedModIds = mutableSetOf<String>()
        val parsedMetadata = mutableListOf<Pair<File, JsonObject?>>()

        for (jar in jarFiles) {
            val meta = extractFabricMetadata(jar)
            parsedMetadata.add(Pair(jar, meta))
            if (meta != null) {
                val modId = meta.get("id")?.asString?.lowercase()
                if (!modId.isNullOrEmpty()) {
                    installedModIds.add(modId)
                }
                // Handle provides (e.g. fabric-api provides fabric-rendering-v1, etc.)
                meta.getAsJsonObject("provides")?.keySet()?.forEach { providedId ->
                    installedModIds.add(providedId.lowercase())
                }
            } else {
                // If it's a jar without fabric.mod.json, use filename or basic ID
                val fallbackId = jar.nameWithoutExtension.lowercase().replace(Regex("[^a-z0-9_-]"), "")
                installedModIds.add(fallbackId)
            }
        }

        val issues = mutableListOf<ModDependencyIssue>()

        // Second pass: validate dependencies, version constraints, and conflicts
        for ((jar, meta) in parsedMetadata) {
            if (meta == null) continue
            val modName = meta.get("name")?.asString ?: meta.get("id")?.asString ?: jar.name

            // 1. Check depends
            val depends = meta.getAsJsonObject("depends")
            if (depends != null) {
                for (depId in depends.keySet()) {
                    val lowerDepId = depId.lowercase()
                    val versionConstraint = depends.get(depId)?.asString ?: ""

                    if (lowerDepId == "minecraft" && currentMinecraftVersion.isNotEmpty()) {
                        if (!isMinecraftVersionCompatible(currentMinecraftVersion, versionConstraint)) {
                            issues.add(
                                ModDependencyIssue.IncompatibleMinecraftVersion(
                                    modName = modName,
                                    requiredMcVersion = versionConstraint,
                                    actualMcVersion = currentMinecraftVersion
                                )
                            )
                        }
                    } else if (!RUNTIME_PROVIDERS.contains(lowerDepId)) {
                        // Regular mod dependency
                        if (!installedModIds.contains(lowerDepId)) {
                            // Fabric API alias check: if mod depends on "fabric", check if "fabric" or "fabric-api" exists
                            val isFabricAlias = lowerDepId == "fabric" && (installedModIds.contains("fabric-api") || installedModIds.contains("fabricapi"))
                            if (!isFabricAlias) {
                                issues.add(
                                    ModDependencyIssue.MissingDependency(
                                        modName = modName,
                                        requiredModId = depId,
                                        versionRange = versionConstraint
                                    )
                                )
                            }
                        }
                    }
                }
            }

            // 2. Check breaks (conflicts)
            val breaks = meta.getAsJsonObject("breaks")
            if (breaks != null) {
                for (conflictId in breaks.keySet()) {
                    val lowerConflictId = conflictId.lowercase()
                    if (installedModIds.contains(lowerConflictId)) {
                        issues.add(
                            ModDependencyIssue.Conflict(
                                modName = modName,
                                conflictingModId = conflictId
                            )
                        )
                    }
                }
            }
        }

        return ModValidationResult(
            isValid = issues.isEmpty(),
            issues = issues,
            scannedModCount = jarFiles.size
        )
    }

    /**
     * Extracts fabric.mod.json from a jar file if present
     */
    fun extractFabricMetadata(jarFile: File): JsonObject? {
        return try {
            ZipFile(jarFile).use { zip ->
                val entry = zip.getEntry("fabric.mod.json") ?: return null
                zip.getInputStream(entry).reader(Charsets.UTF_8).use { reader ->
                    gson.fromJson(reader, JsonObject::class.java)
                }
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Checks if current Minecraft version satisfies a simple SemVer or range constraint
     */
    fun isMinecraftVersionCompatible(current: String, constraint: String): Boolean {
        if (constraint.isBlank() || constraint == "*") return true
        val cleanConstraint = constraint.trim().removePrefix("=").removePrefix("v")
        val cleanCurrent = current.trim().removePrefix("v")

        if (cleanConstraint.startsWith(">=")) {
            val minVer = cleanConstraint.removePrefix(">=").trim()
            return compareVersions(cleanCurrent, minVer) >= 0
        }
        if (cleanConstraint.startsWith(">")) {
            val minVer = cleanConstraint.removePrefix(">").trim()
            return compareVersions(cleanCurrent, minVer) > 0
        }
        if (cleanConstraint.startsWith("<=")) {
            val maxVer = cleanConstraint.removePrefix("<=").trim()
            return compareVersions(cleanCurrent, maxVer) <= 0
        }
        if (cleanConstraint.startsWith("<")) {
            val maxVer = cleanConstraint.removePrefix("<").trim()
            return compareVersions(cleanCurrent, maxVer) < 0
        }
        if (cleanConstraint.startsWith("~")) {
            val baseVer = cleanConstraint.removePrefix("~").trim()
            // e.g. ~1.20.1 matches 1.20.x
            val currentPrefix = cleanCurrent.substringBeforeLast('.')
            val basePrefix = baseVer.substringBeforeLast('.')
            return currentPrefix == basePrefix && compareVersions(cleanCurrent, baseVer) >= 0
        }
        if (cleanConstraint.contains(" ")) {
            // e.g. ">=1.20 <=1.20.4"
            val parts = cleanConstraint.split("\\s+".toRegex())
            return parts.all { isMinecraftVersionCompatible(cleanCurrent, it) }
        }

        return cleanCurrent.startsWith(cleanConstraint) || cleanConstraint.startsWith(cleanCurrent)
    }

    private fun compareVersions(v1: String, v2: String): Int {
        val parts1 = v1.split('.').mapNotNull { it.toIntOrNull() }
        val parts2 = v2.split('.').mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val p1 = parts1.getOrElse(i) { 0 }
            val p2 = parts2.getOrElse(i) { 0 }
            if (p1 != p2) return p1.compareTo(p2)
        }
        return 0
    }
}

package com.modulamobile.mods

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.moandjiezana.toml.Toml
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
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

data class ModDependency(
    val modId: String,
    val versionRange: String = "",
    val mandatory: Boolean = true,
    val ordering: String = "NONE", // BEFORE, AFTER, NONE
    val side: String = "BOTH"      // CLIENT, SERVER, BOTH
)

data class UnifiedModMetadata(
    val modId: String,
    val name: String,
    val version: String,
    val loaderType: String, // "fabric", "forge", "neoforge", "quilt", "legacy_forge", "unknown"
    val description: String = "",
    val minecraftVersionConstraint: String = "",
    val requiredDependencies: List<ModDependency> = emptyList(),
    val optionalDependencies: List<ModDependency> = emptyList(),
    val conflictingDependencies: List<String> = emptyList(),
    val provides: List<String> = emptyList(),
    val sourceFormat: String // "fabric.mod.json", "mods.toml", "neoforge.mods.toml", "mcmod.info", "quilt.mod.json", "fallback"
)

object ModDependencyValidator {
    private val gson = Gson()

    /**
     * Bounded entry read limit to protect against oversized metadata and zip-bomb attacks (5MB).
     */
    const val MAX_METADATA_SIZE_BYTES = 5 * 1024 * 1024

    /**
     * Standard built-in runtime identifiers that should not be looked up as jar mods
     */
    val RUNTIME_PROVIDERS = setOf(
        "minecraft", "java", "fabricloader", "forge", "neoforge", "quilt_loader", "fml", "cpw.mods.fml"
    )

    /**
     * Validates all enabled mods in the given mods directory against installed mods and target MC version.
     * Supports Fabric (fabric.mod.json), Forge/NeoForge (mods.toml), and Legacy Forge (mcmod.info).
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

        // First pass: index all installed and enabled mod IDs and provides
        val installedModIds = mutableSetOf<String>()
        val parsedMetadataList = mutableListOf<UnifiedModMetadata>()

        for (jar in jarFiles) {
            val metas = extractMetadata(jar)
            if (metas.isNotEmpty()) {
                for (meta in metas) {
                    val lowerId = meta.modId.lowercase()
                    if (lowerId.isNotEmpty()) {
                        installedModIds.add(lowerId)
                    }
                    meta.provides.forEach { p ->
                        installedModIds.add(p.lowercase())
                    }
                    parsedMetadataList.add(meta)
                }
            } else {
                val fallbackId = jar.nameWithoutExtension.lowercase().replace(Regex("[^a-z0-9_-]"), "")
                installedModIds.add(fallbackId)
            }
        }

        val issues = mutableListOf<ModDependencyIssue>()

        // Second pass: validate dependencies, version constraints, and conflicts
        for (meta in parsedMetadataList) {
            val modName = if (meta.name.isNotBlank()) meta.name else meta.modId

            // 1. Check Minecraft version constraint
            if (currentMinecraftVersion.isNotEmpty() && meta.minecraftVersionConstraint.isNotEmpty()) {
                if (!isVersionCompatible(currentMinecraftVersion, meta.minecraftVersionConstraint)) {
                    issues.add(
                        ModDependencyIssue.IncompatibleMinecraftVersion(
                            modName = modName,
                            requiredMcVersion = meta.minecraftVersionConstraint,
                            actualMcVersion = currentMinecraftVersion
                        )
                    )
                }
            }

            // 2. Check required dependencies (mandatory = true)
            for (dep in meta.requiredDependencies) {
                val lowerDepId = dep.modId.lowercase()

                if (lowerDepId == "minecraft" && currentMinecraftVersion.isNotEmpty()) {
                    if (dep.versionRange.isNotEmpty() && !isVersionCompatible(currentMinecraftVersion, dep.versionRange)) {
                        issues.add(
                            ModDependencyIssue.IncompatibleMinecraftVersion(
                                modName = modName,
                                requiredMcVersion = dep.versionRange,
                                actualMcVersion = currentMinecraftVersion
                            )
                        )
                    }
                } else if (!RUNTIME_PROVIDERS.contains(lowerDepId)) {
                    if (!installedModIds.contains(lowerDepId)) {
                        // Fabric API alias check: if mod depends on "fabric", check if "fabric" or "fabric-api" exists
                        val isFabricAlias = lowerDepId == "fabric" &&
                                (installedModIds.contains("fabric-api") || installedModIds.contains("fabricapi"))
                        if (!isFabricAlias) {
                            issues.add(
                                ModDependencyIssue.MissingDependency(
                                    modName = modName,
                                    requiredModId = dep.modId,
                                    versionRange = dep.versionRange
                                )
                            )
                        }
                    }
                }
            }

            // Optional dependencies (mandatory = false) do NOT emit blocking issues!

            // 3. Check conflicts / breaks
            for (conflictId in meta.conflictingDependencies) {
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

        return ModValidationResult(
            isValid = issues.isEmpty(),
            issues = issues,
            scannedModCount = jarFiles.size
        )
    }

    /**
     * Unified metadata extraction: inspects JAR archive and parses Fabric, NeoForge, Forge, or legacy mcmod.info.
     */
    fun extractMetadata(jarFile: File): List<UnifiedModMetadata> {
        if (!jarFile.exists() || !jarFile.isFile) return emptyList()

        return try {
            ZipFile(jarFile).use { zip ->
                // 1. Try Fabric
                if (zip.getEntry("fabric.mod.json") != null) {
                    val raw = readEntrySafely(zip, "fabric.mod.json")
                    if (raw != null) {
                        val parsed = parseFabricMetadata(raw)
                        if (parsed != null) return listOf(parsed)
                    }
                }

                // 2. Try NeoForge
                if (zip.getEntry("META-INF/neoforge.mods.toml") != null) {
                    val raw = readEntrySafely(zip, "META-INF/neoforge.mods.toml")
                    if (raw != null) {
                        val parsed = parseForgeToml(raw, "neoforge.mods.toml", "neoforge")
                        if (parsed.isNotEmpty()) return parsed
                    }
                }

                // 3. Try Forge 1.13+
                if (zip.getEntry("META-INF/mods.toml") != null) {
                    val raw = readEntrySafely(zip, "META-INF/mods.toml")
                    if (raw != null) {
                        val parsed = parseForgeToml(raw, "mods.toml", "forge")
                        if (parsed.isNotEmpty()) return parsed
                    }
                }

                // 4. Try Legacy Forge (mcmod.info)
                if (zip.getEntry("mcmod.info") != null) {
                    val raw = readEntrySafely(zip, "mcmod.info")
                    if (raw != null) {
                        val parsed = parseLegacyForgeMetadata(raw)
                        if (parsed.isNotEmpty()) return parsed
                    }
                }

                // 5. Try Quilt
                if (zip.getEntry("quilt.mod.json") != null) {
                    val raw = readEntrySafely(zip, "quilt.mod.json")
                    if (raw != null) {
                        val parsed = parseQuiltMetadata(raw)
                        if (parsed != null) return listOf(parsed)
                    }
                }

                emptyList()
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Reads a ZIP entry with strict size boundaries to prevent memory overflow and zip-bomb attacks.
     */
    fun readEntrySafely(zip: ZipFile, entryName: String): String? {
        return try {
            val entry = zip.getEntry(entryName) ?: return null
            if (entry.size > MAX_METADATA_SIZE_BYTES) {
                return null // Guard against reported oversized entries
            }
            zip.getInputStream(entry).use { inputStream ->
                val buffer = ByteArray(8192)
                val baos = ByteArrayOutputStream()
                var totalBytes = 0
                var read: Int
                while (inputStream.read(buffer).also { read = it } != -1) {
                    totalBytes += read
                    if (totalBytes > MAX_METADATA_SIZE_BYTES) {
                        return null // Bounded read guard against zip bombs
                    }
                    baos.write(buffer, 0, read)
                }
                baos.toString(Charsets.UTF_8.name())
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Parses Fabric metadata JSON.
     */
    fun parseFabricMetadata(jsonString: String): UnifiedModMetadata? {
        return try {
            val json = JsonParser.parseString(jsonString).asJsonObject
            val id = json.get("id")?.asString ?: return null
            val name = json.get("name")?.asString ?: id
            val version = json.get("version")?.asString ?: "1.0.0"
            val description = json.get("description")?.asString ?: ""

            var mcConstraint = ""
            val requiredDeps = mutableListOf<ModDependency>()
            val optionalDeps = mutableListOf<ModDependency>()
            val conflicts = mutableListOf<String>()
            val providesList = mutableListOf<String>()

            // depends
            if (json.has("depends") && json.get("depends").isJsonObject) {
                val dependsObj = json.getAsJsonObject("depends")
                for (key in dependsObj.keySet()) {
                    val range = if (dependsObj.get(key).isJsonPrimitive) dependsObj.get(key).asString else ""
                    if (key.equals("minecraft", ignoreCase = true)) {
                        mcConstraint = range
                    } else {
                        requiredDeps.add(ModDependency(modId = key, versionRange = range, mandatory = true))
                    }
                }
            }

            // recommends & suggests -> optional dependencies
            if (json.has("recommends") && json.get("recommends").isJsonObject) {
                val recObj = json.getAsJsonObject("recommends")
                for (key in recObj.keySet()) {
                    val range = if (recObj.get(key).isJsonPrimitive) recObj.get(key).asString else ""
                    optionalDeps.add(ModDependency(modId = key, versionRange = range, mandatory = false))
                }
            }
            if (json.has("suggests") && json.get("suggests").isJsonObject) {
                val sugObj = json.getAsJsonObject("suggests")
                for (key in sugObj.keySet()) {
                    val range = if (sugObj.get(key).isJsonPrimitive) sugObj.get(key).asString else ""
                    optionalDeps.add(ModDependency(modId = key, versionRange = range, mandatory = false))
                }
            }

            // breaks / conflicts
            if (json.has("breaks")) {
                val elem = json.get("breaks")
                if (elem.isJsonObject) {
                    conflicts.addAll(elem.asJsonObject.keySet())
                } else if (elem.isJsonArray) {
                    elem.asJsonArray.forEach { if (it.isJsonPrimitive) conflicts.add(it.asString) }
                }
            }
            if (json.has("conflicts")) {
                val elem = json.get("conflicts")
                if (elem.isJsonObject) {
                    conflicts.addAll(elem.asJsonObject.keySet())
                } else if (elem.isJsonArray) {
                    elem.asJsonArray.forEach { if (it.isJsonPrimitive) conflicts.add(it.asString) }
                }
            }

            // provides
            if (json.has("provides")) {
                val elem = json.get("provides")
                if (elem.isJsonObject) {
                    providesList.addAll(elem.asJsonObject.keySet())
                } else if (elem.isJsonArray) {
                    elem.asJsonArray.forEach { if (it.isJsonPrimitive) providesList.add(it.asString) }
                }
            }

            UnifiedModMetadata(
                modId = id,
                name = name,
                version = version,
                loaderType = "fabric",
                description = description,
                minecraftVersionConstraint = mcConstraint,
                requiredDependencies = requiredDeps,
                optionalDependencies = optionalDeps,
                conflictingDependencies = conflicts.distinct(),
                provides = providesList.distinct(),
                sourceFormat = "fabric.mod.json"
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Parses Forge and NeoForge mods.toml using Toml4j.
     * Accurately associates [[dependencies.<modid>]] with the owning mod and preserves mandatory vs optional.
     * Ordering = NONE is never treated as a conflict.
     */
    fun parseForgeToml(tomlContent: String, sourceFormat: String = "mods.toml", loaderType: String = "forge"): List<UnifiedModMetadata> {
        return try {
            val toml = Toml().read(tomlContent)
            val modsTables = toml.getTables("mods") ?: emptyList()
            if (modsTables.isEmpty()) return emptyList()

            val dependenciesTable = toml.getTable("dependencies")

            val result = mutableListOf<UnifiedModMetadata>()

            for (modTable in modsTables) {
                val modId = modTable.getString("modId") ?: continue
                val displayName = modTable.getString("displayName") ?: modTable.getString("name") ?: modId
                val version = modTable.getString("version") ?: "1.0.0"
                val description = modTable.getString("description") ?: ""

                var mcConstraint = ""
                val requiredDeps = mutableListOf<ModDependency>()
                val optionalDeps = mutableListOf<ModDependency>()
                val conflicts = mutableListOf<String>()

                // Look up dependencies for this specific modId: [[dependencies.<modId>]]
                val depTables = dependenciesTable?.getTables(modId)
                    ?: toml.getTables("dependencies.$modId")
                    ?: emptyList()

                for (depTable in depTables) {
                    val depModId = depTable.getString("modId") ?: continue
                    val mandatory = depTable.getBoolean("mandatory") ?: true
                    val versionRange = depTable.getString("versionRange") ?: ""
                    val ordering = depTable.getString("ordering") ?: "NONE"
                    val side = depTable.getString("side") ?: "BOTH"
                    val incompatible = depTable.getBoolean("incompatible") ?: false

                    if (incompatible) {
                        conflicts.add(depModId)
                    } else if (depModId.equals("minecraft", ignoreCase = true)) {
                        mcConstraint = versionRange
                    } else if (mandatory) {
                        requiredDeps.add(
                            ModDependency(
                                modId = depModId,
                                versionRange = versionRange,
                                mandatory = true,
                                ordering = ordering,
                                side = side
                            )
                        )
                    } else {
                        optionalDeps.add(
                            ModDependency(
                                modId = depModId,
                                versionRange = versionRange,
                                mandatory = false,
                                ordering = ordering,
                                side = side
                            )
                        )
                    }
                }

                // Explicit incompatibilities or conflicts table if present
                val incompTables = toml.getTable("incompatibilities")?.getTables(modId)
                    ?: toml.getTables("incompatibilities.$modId")
                    ?: emptyList()
                for (incomp in incompTables) {
                    val conflictId = incomp.getString("modId")
                    if (!conflictId.isNullOrBlank()) {
                        conflicts.add(conflictId)
                    }
                }

                result.add(
                    UnifiedModMetadata(
                        modId = modId,
                        name = displayName,
                        version = version,
                        loaderType = loaderType,
                        description = description,
                        minecraftVersionConstraint = mcConstraint,
                        requiredDependencies = requiredDeps,
                        optionalDependencies = optionalDeps,
                        conflictingDependencies = conflicts.distinct(),
                        provides = emptyList(),
                        sourceFormat = sourceFormat
                    )
                )
            }

            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Parses legacy Forge mcmod.info (supporting both JSON array format and JSON object format).
     */
    fun parseLegacyForgeMetadata(jsonString: String): List<UnifiedModMetadata> {
        return try {
            val element = JsonParser.parseString(jsonString)
            val modObjects = mutableListOf<JsonObject>()

            when {
                element.isJsonArray -> {
                    element.asJsonArray.forEach { item ->
                        if (item.isJsonObject) modObjects.add(item.asJsonObject)
                    }
                }
                element.isJsonObject -> {
                    val obj = element.asJsonObject
                    if (obj.has("modList") && obj.get("modList").isJsonArray) {
                        obj.getAsJsonArray("modList").forEach { item ->
                            if (item.isJsonObject) modObjects.add(item.asJsonObject)
                        }
                    } else {
                        modObjects.add(obj)
                    }
                }
            }

            val result = mutableListOf<UnifiedModMetadata>()
            for (obj in modObjects) {
                val modId = obj.get("modid")?.asString ?: continue
                val name = obj.get("name")?.asString ?: modId
                val version = obj.get("version")?.asString ?: "1.0.0"
                val description = obj.get("description")?.asString ?: ""
                val mcVersion = obj.get("mcversion")?.asString ?: ""

                val requiredDeps = mutableListOf<ModDependency>()
                val optionalDeps = mutableListOf<ModDependency>()

                obj.getAsJsonArray("requiredMods")?.forEach { elem ->
                    if (elem.isJsonPrimitive) {
                        val raw = elem.asString
                        val id = raw.substringBefore('@').trim()
                        val range = if (raw.contains('@')) raw.substringAfter('@').trim() else ""
                        if (id.isNotBlank()) {
                            requiredDeps.add(ModDependency(modId = id, versionRange = range, mandatory = true))
                        }
                    }
                }

                obj.getAsJsonArray("dependencies")?.forEach { elem ->
                    if (elem.isJsonPrimitive) {
                        val raw = elem.asString
                        val id = raw.substringBefore('@').trim()
                        val range = if (raw.contains('@')) raw.substringAfter('@').trim() else ""
                        if (id.isNotBlank()) {
                            optionalDeps.add(ModDependency(modId = id, versionRange = range, mandatory = false))
                        }
                    }
                }

                result.add(
                    UnifiedModMetadata(
                        modId = modId,
                        name = name,
                        version = version,
                        loaderType = "legacy_forge",
                        description = description,
                        minecraftVersionConstraint = mcVersion,
                        requiredDependencies = requiredDeps,
                        optionalDependencies = optionalDeps,
                        conflictingDependencies = emptyList(),
                        provides = emptyList(),
                        sourceFormat = "mcmod.info"
                    )
                )
            }
            result
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Parses Quilt metadata (quilt.mod.json).
     */
    fun parseQuiltMetadata(jsonString: String): UnifiedModMetadata? {
        return try {
            val json = JsonParser.parseString(jsonString).asJsonObject
            val quiltLoader = json.getAsJsonObject("quilt_loader") ?: return null
            val id = quiltLoader.get("id")?.asString ?: return null
            val metadata = quiltLoader.getAsJsonObject("metadata")
            val name = metadata?.get("name")?.asString ?: id
            val version = quiltLoader.get("version")?.asString ?: "1.0.0"
            val description = metadata?.get("description")?.asString ?: ""

            var mcConstraint = ""
            val requiredDeps = mutableListOf<ModDependency>()
            val optionalDeps = mutableListOf<ModDependency>()

            quiltLoader.getAsJsonArray("depends")?.forEach { depElem ->
                when {
                    depElem.isJsonPrimitive -> {
                        val depId = depElem.asString
                        if (depId.equals("minecraft", ignoreCase = true)) {
                            mcConstraint = "*"
                        } else {
                            requiredDeps.add(ModDependency(modId = depId, mandatory = true))
                        }
                    }
                    depElem.isJsonObject -> {
                        val depObj = depElem.asJsonObject
                        val depId = depObj.get("id")?.asString ?: ""
                        val range = depObj.get("versions")?.asString ?: ""
                        val optional = depObj.get("optional")?.asBoolean ?: false
                        if (depId.equals("minecraft", ignoreCase = true)) {
                            mcConstraint = range
                        } else if (optional) {
                            optionalDeps.add(ModDependency(modId = depId, versionRange = range, mandatory = false))
                        } else {
                            requiredDeps.add(ModDependency(modId = depId, versionRange = range, mandatory = true))
                        }
                    }
                }
            }

            UnifiedModMetadata(
                modId = id,
                name = name,
                version = version,
                loaderType = "quilt",
                description = description,
                minecraftVersionConstraint = mcConstraint,
                requiredDependencies = requiredDeps,
                optionalDependencies = optionalDeps,
                conflictingDependencies = emptyList(),
                provides = emptyList(),
                sourceFormat = "quilt.mod.json"
            )
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Extracts legacy fabric.mod.json as JsonObject for backward compatibility with existing tests/callers.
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
     * Checks if a version satisfies a constraint: supports both SemVer and Forge mathematical interval notation.
     */
    fun isVersionCompatible(actualVersion: String, constraint: String): Boolean {
        val cleanConstraint = constraint.trim()
        if (cleanConstraint.isBlank() || cleanConstraint == "*") return true

        // Forge Mathematical Interval Notation: e.g. [1.20.1], [1.20.1, 1.21), [47.1.3, ), (, 1.20.4]
        if (cleanConstraint.startsWith("[") || cleanConstraint.startsWith("(")) {
            return isVersionInMathematicalInterval(actualVersion, cleanConstraint)
        }

        // SemVer constraints
        return isMinecraftVersionCompatible(actualVersion, cleanConstraint)
    }

    /**
     * Evaluates standard Forge/Maven mathematical interval notation:
     * - `[1.20.1]` (exact match)
     * - `[1.20.1, 1.21)` (>= 1.20.1 and < 1.21)
     * - `[47.1.3, )` (>= 47.1.3)
     * - `(, 1.20.4]` (<= 1.20.4)
     */
    fun isVersionInMathematicalInterval(actualVersion: String, interval: String): Boolean {
        val clean = interval.trim()
        val startInclusive = clean.startsWith("[")
        val endInclusive = clean.endsWith("]")
        val content = clean.substring(1, clean.length - 1).trim()

        val commaIndex = content.indexOf(',')
        if (commaIndex == -1) {
            // Exact version match: [1.20.1]
            return compareVersions(actualVersion, content) == 0
        }

        val lower = content.substring(0, commaIndex).trim()
        val upper = content.substring(commaIndex + 1).trim()

        if (lower.isNotEmpty()) {
            val cmp = compareVersions(actualVersion, lower)
            if (startInclusive && cmp < 0) return false
            if (!startInclusive && cmp <= 0) return false
        }
        if (upper.isNotEmpty()) {
            val cmp = compareVersions(actualVersion, upper)
            if (endInclusive && cmp > 0) return false
            if (!endInclusive && cmp >= 0) return false
        }
        return true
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
            val currentPrefix = cleanCurrent.substringBeforeLast('.')
            val basePrefix = baseVer.substringBeforeLast('.')
            return currentPrefix == basePrefix && compareVersions(cleanCurrent, baseVer) >= 0
        }
        if (cleanConstraint.contains(" ")) {
            val parts = cleanConstraint.split("\\s+".toRegex())
            return parts.all { isMinecraftVersionCompatible(cleanCurrent, it) }
        }

        return cleanCurrent.startsWith(cleanConstraint) || cleanConstraint.startsWith(cleanCurrent)
    }

    fun compareVersions(v1: String, v2: String): Int {
        val cleanV1 = v1.trim().removePrefix("v").substringBefore("-")
        val cleanV2 = v2.trim().removePrefix("v").substringBefore("-")
        val parts1 = cleanV1.split('.').mapNotNull { it.toIntOrNull() }
        val parts2 = cleanV2.split('.').mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(parts1.size, parts2.size)
        for (i in 0 until maxLen) {
            val p1 = parts1.getOrElse(i) { 0 }
            val p2 = parts2.getOrElse(i) { 0 }
            if (p1 != p2) return p1.compareTo(p2)
        }
        return 0
    }
}

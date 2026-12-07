package com.modulamobile.migration

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.apache.commons.io.FileUtils
import java.io.*
import java.security.DigestInputStream
import java.security.MessageDigest

data class ExportOptions(
    val exportWorlds: Boolean = true,
    val exportMods: Boolean = true,
    val exportConfigs: Boolean = true,
    val exportResourcePacks: Boolean = true,
    val exportShaderPacks: Boolean = true,
    val exportControls: Boolean = true,
    val exportSettings: Boolean = true,
    val exportAccounts: Boolean = true
)

data class ExportProgress(
    val stage: String,
    val currentEntry: String,
    val processedBytes: Long,
    val totalEstimatedBytes: Long,
    val entryIndex: Int,
    val totalEntries: Int
)

data class ExportCandidate(
    val sourceFile: File,
    val archivePath: String,
    val type: BackupEntryType,
    val instanceName: String? = null
)

class MigrationExportEngine {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    /**
     * Discovers all eligible files from the provided source directories.
     */
    fun collectExportCandidates(
        gameHomeDir: File,
        controlLayoutsDir: File?,
        skinsDir: File?,
        capesDir: File?,
        options: ExportOptions = ExportOptions()
    ): List<ExportCandidate> {
        val candidates = mutableListOf<ExportCandidate>()

        if (!gameHomeDir.exists()) return candidates

        // 1. Check isolated versions under versions/
        val versionsDir = File(gameHomeDir, "versions")
        if (versionsDir.exists() && versionsDir.isDirectory) {
            versionsDir.listFiles()?.filter { it.isDirectory }?.forEach { instanceDir ->
                val instanceName = instanceDir.name

                // Worlds
                if (options.exportWorlds) {
                    val savesDir = File(instanceDir, "saves")
                    if (savesDir.exists() && savesDir.isDirectory) {
                        collectDirectoryFiles(savesDir, "minecraft/versions/$instanceName/saves", BackupEntryType.WORLD_FILE, instanceName, candidates)
                    }
                }

                // Mods
                if (options.exportMods) {
                    val modsDir = File(instanceDir, "mods")
                    if (modsDir.exists() && modsDir.isDirectory) {
                        modsDir.listFiles()?.filter { it.isFile }?.forEach { modFile ->
                            val isMod = modFile.name.endsWith(".jar") || modFile.name.endsWith(".jar.disabled")
                            if (isMod) {
                                val type = if (modFile.name.endsWith(".disabled")) BackupEntryType.MOD_DISABLED else BackupEntryType.MOD
                                candidates.add(ExportCandidate(modFile, "minecraft/versions/$instanceName/mods/${modFile.name}", type, instanceName))
                            }
                        }
                    }
                }

                // Configs & options.txt
                if (options.exportConfigs) {
                    val configDir = File(instanceDir, "config")
                    if (configDir.exists() && configDir.isDirectory) {
                        collectDirectoryFiles(configDir, "minecraft/versions/$instanceName/config", BackupEntryType.CONFIG, instanceName, candidates)
                    }
                    val optionsTxt = File(instanceDir, "options.txt")
                    if (optionsTxt.exists() && optionsTxt.isFile) {
                        candidates.add(ExportCandidate(optionsTxt, "minecraft/versions/$instanceName/options.txt", BackupEntryType.CONFIG, instanceName))
                    }
                }

                // Resourcepacks & Shaderpacks
                if (options.exportResourcePacks) {
                    val rpDir = File(instanceDir, "resourcepacks")
                    if (rpDir.exists() && rpDir.isDirectory) {
                        collectDirectoryFiles(rpDir, "minecraft/versions/$instanceName/resourcepacks", BackupEntryType.RESOURCE_PACK, instanceName, candidates)
                    }
                }
                if (options.exportShaderPacks) {
                    val spDir = File(instanceDir, "shaderpacks")
                    if (spDir.exists() && spDir.isDirectory) {
                        collectDirectoryFiles(spDir, "minecraft/versions/$instanceName/shaderpacks", BackupEntryType.SHADER_PACK, instanceName, candidates)
                    }
                }
            }
        }

        // 2. Check root non-isolated directories (.minecraft/saves, .minecraft/mods, etc.)
        if (options.exportWorlds) {
            val rootSaves = File(gameHomeDir, "saves")
            if (rootSaves.exists() && rootSaves.isDirectory) {
                collectDirectoryFiles(rootSaves, "minecraft/saves", BackupEntryType.WORLD_FILE, null, candidates)
            }
        }
        if (options.exportMods) {
            val rootMods = File(gameHomeDir, "mods")
            if (rootMods.exists() && rootMods.isDirectory) {
                rootMods.listFiles()?.filter { it.isFile }?.forEach { modFile ->
                    if (modFile.name.endsWith(".jar") || modFile.name.endsWith(".jar.disabled")) {
                        val type = if (modFile.name.endsWith(".disabled")) BackupEntryType.MOD_DISABLED else BackupEntryType.MOD
                        candidates.add(ExportCandidate(modFile, "minecraft/mods/${modFile.name}", type, null))
                    }
                }
            }
        }
        if (options.exportConfigs) {
            val rootConfig = File(gameHomeDir, "config")
            if (rootConfig.exists() && rootConfig.isDirectory) {
                collectDirectoryFiles(rootConfig, "minecraft/config", BackupEntryType.CONFIG, null, candidates)
            }
            val rootOptionsTxt = File(gameHomeDir, "options.txt")
            if (rootOptionsTxt.exists() && rootOptionsTxt.isFile) {
                candidates.add(ExportCandidate(rootOptionsTxt, "minecraft/options.txt", BackupEntryType.CONFIG, null))
            }
        }
        if (options.exportResourcePacks) {
            val rootRp = File(gameHomeDir, "resourcepacks")
            if (rootRp.exists() && rootRp.isDirectory) {
                collectDirectoryFiles(rootRp, "minecraft/resourcepacks", BackupEntryType.RESOURCE_PACK, null, candidates)
            }
        }
        if (options.exportShaderPacks) {
            val rootSp = File(gameHomeDir, "shaderpacks")
            if (rootSp.exists() && rootSp.isDirectory) {
                collectDirectoryFiles(rootSp, "minecraft/shaderpacks", BackupEntryType.SHADER_PACK, null, candidates)
            }
        }

        // 3. Custom mobile control layouts
        if (options.exportControls && controlLayoutsDir != null && controlLayoutsDir.exists()) {
            controlLayoutsDir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.forEach { layoutFile ->
                candidates.add(ExportCandidate(layoutFile, "controls/${layoutFile.name}", BackupEntryType.CONTROL_LAYOUT, null))
            }
        }

        // 4. Skins and Capes
        if (options.exportAccounts) {
            if (skinsDir != null && skinsDir.exists()) {
                skinsDir.listFiles()?.filter { it.isFile && it.name.endsWith(".png") }?.forEach { skinFile ->
                    candidates.add(ExportCandidate(skinFile, "skins/${skinFile.name}", BackupEntryType.SKIN, null))
                }
            }
            if (capesDir != null && capesDir.exists()) {
                capesDir.listFiles()?.filter { it.isFile && it.name.endsWith(".png") }?.forEach { capeFile ->
                    candidates.add(ExportCandidate(capeFile, "capes/${capeFile.name}", BackupEntryType.CAPE, null))
                }
            }
        }

        return candidates
    }

    private fun collectDirectoryFiles(
        dir: File,
        archivePrefix: String,
        type: BackupEntryType,
        instanceName: String?,
        outList: MutableList<ExportCandidate>
    ) {
        val files = dir.listFiles() ?: return
        for (file in files) {
            if (file.isDirectory) {
                collectDirectoryFiles(file, "$archivePrefix/${file.name}", type, instanceName, outList)
            } else if (file.isFile) {
                outList.add(ExportCandidate(file, "$archivePrefix/${file.name}", type, instanceName))
            }
        }
    }

    /**
     * Builds the complete .modulabackup archive into the target output stream.
     */
    fun createBackupArchive(
        outputStream: OutputStream,
        candidates: List<ExportCandidate>,
        settings: SerializedLauncherSettings? = null,
        accounts: List<AccountExportMetadata> = emptyList(),
        sourcePackage: String = "com.modulamobile.launcher.v2",
        sourceVersionName: String = "1.0.26",
        sourceVersionCode: Int = 26,
        onProgress: (ExportProgress) -> Unit = {}
    ): ModulaBackupManifest {
        val entries = mutableListOf<BackupEntry>()
        val totalBytes = candidates.sumOf { it.sourceFile.length() }
        var processedBytes = 0L

        val zipOut = ZipArchiveOutputStream(outputStream)

        try {
            // Write candidates
            for ((index, candidate) in candidates.withIndex()) {
                val file = candidate.sourceFile
                if (!file.exists() || !file.isFile) continue

                val normalizedPath = MigrationSecurityValidator.validateRelativePath(candidate.archivePath)

                onProgress(
                    ExportProgress(
                        stage = "EXPORTING_FILES",
                        currentEntry = normalizedPath,
                        processedBytes = processedBytes,
                        totalEstimatedBytes = totalBytes,
                        entryIndex = index + 1,
                        totalEntries = candidates.size
                    )
                )

                val sha256 = addFileToZip(zipOut, file, normalizedPath)
                entries.add(
                    BackupEntry(
                        relativePath = normalizedPath,
                        type = candidate.type,
                        sizeBytes = file.length(),
                        sha256 = sha256,
                        instanceName = candidate.instanceName
                    )
                )
                processedBytes += file.length()
            }

            // Write serialized settings if provided
            if (settings != null) {
                val settingsJson = gson.toJson(settings)
                val settingsBytes = settingsJson.toByteArray(Charsets.UTF_8)
                val sha256 = org.apache.commons.codec.digest.DigestUtils.sha256Hex(settingsBytes).lowercase()
                addBytesToZip(zipOut, settingsBytes, "settings/launcher_settings.json")
                entries.add(
                    BackupEntry(
                        relativePath = "settings/launcher_settings.json",
                        type = BackupEntryType.SETTINGS,
                        sizeBytes = settingsBytes.size.toLong(),
                        sha256 = sha256
                    )
                )
            }

            // Compile Manifest
            val instancesMap = mutableMapOf<String, InstanceExportMetadata>()
            for (candidate in candidates) {
                if (candidate.instanceName != null) {
                    val current = instancesMap.getOrPut(candidate.instanceName) {
                        InstanceExportMetadata(instanceName = candidate.instanceName)
                    }
                    val isWorld = candidate.type == BackupEntryType.WORLD_FILE
                    val isMod = candidate.type == BackupEntryType.MOD || candidate.type == BackupEntryType.MOD_DISABLED
                    instancesMap[candidate.instanceName] = current.copy(
                        worldCount = if (isWorld) current.worldCount + 1 else current.worldCount,
                        modCount = if (isMod) current.modCount + 1 else current.modCount
                    )
                }
            }

            val manifest = ModulaBackupManifest(
                schemaVersion = 1,
                exportTimestamp = System.currentTimeMillis(),
                sourcePackage = sourcePackage,
                sourceVersionName = sourceVersionName,
                sourceVersionCode = sourceVersionCode,
                totalUncompressedBytes = entries.sumOf { it.sizeBytes },
                entryCount = entries.size,
                instances = instancesMap.values.toList(),
                accounts = accounts,
                settings = settings,
                entries = entries
            )

            // Write manifest.json at root of archive
            val manifestJson = gson.toJson(manifest)
            val manifestBytes = manifestJson.toByteArray(Charsets.UTF_8)
            addBytesToZip(zipOut, manifestBytes, "manifest.json")

            zipOut.finish()
            return manifest
        } finally {
            zipOut.close()
        }
    }

    private fun addFileToZip(zipOut: ZipArchiveOutputStream, file: File, entryPath: String): String {
        val entry = ZipArchiveEntry(entryPath)
        entry.size = file.length()
        zipOut.putArchiveEntry(entry)

        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val dis = DigestInputStream(fis, md)
            val buffer = ByteArray(65536)
            var bytesRead: Int
            while (dis.read(buffer).also { bytesRead = it } != -1) {
                zipOut.write(buffer, 0, bytesRead)
            }
        }
        zipOut.closeArchiveEntry()

        return org.apache.commons.codec.binary.Hex.encodeHexString(md.digest()).lowercase()
    }

    private fun addBytesToZip(zipOut: ZipArchiveOutputStream, bytes: ByteArray, entryPath: String) {
        val entry = ZipArchiveEntry(entryPath)
        entry.size = bytes.size.toLong()
        zipOut.putArchiveEntry(entry)
        zipOut.write(bytes)
        zipOut.closeArchiveEntry()
    }
}


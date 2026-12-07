package com.modulamobile.migration

import com.google.gson.annotations.SerializedName

enum class BackupEntryType {
    WORLD_FILE,
    MOD,
    MOD_DISABLED,
    CONFIG,
    CONTROL_LAYOUT,
    RESOURCE_PACK,
    SHADER_PACK,
    SKIN,
    CAPE,
    SETTINGS,
    OTHER
}

data class BackupEntry(
    @SerializedName("relativePath") val relativePath: String,
    @SerializedName("type") val type: BackupEntryType,
    @SerializedName("sizeBytes") val sizeBytes: Long,
    @SerializedName("sha256") val sha256: String,
    @SerializedName("instanceName") val instanceName: String? = null
)

data class AccountExportMetadata(
    @SerializedName("username") val username: String,
    @SerializedName("profileId") val profileId: String,
    @SerializedName("accountType") val accountType: String,
    @SerializedName("skinModelType") val skinModelType: String = "NONE",
    @SerializedName("hasSkin") val hasSkin: Boolean = false,
    @SerializedName("hasCape") val hasCape: Boolean = false,
    @SerializedName("skinFileName") val skinFileName: String? = null,
    @SerializedName("capeFileName") val capeFileName: String? = null,
    @SerializedName("requiresReauth") val requiresReauth: Boolean = true
)

data class SerializedLauncherSettings(
    @SerializedName("ramAllocationMb") val ramAllocationMb: Int = 2048,
    @SerializedName("fpsUnlock") val fpsUnlock: Boolean = true,
    @SerializedName("jvmArgs") val jvmArgs: String = "",
    @SerializedName("discordRpc") val discordRpc: Boolean = false,
    @SerializedName("motionBlur") val motionBlur: Float = 0.8f,
    @SerializedName("particleIntensity") val particleIntensity: Float = 0.6f,
    @SerializedName("renderer") val renderer: String = "auto",
    @SerializedName("vulkanDriver") val vulkanDriver: String = "default turnip",
    @SerializedName("resolutionRatio") val resolutionRatio: Int = 75,
    @SerializedName("customProperties") val customProperties: Map<String, String> = emptyMap()
)

data class InstanceExportMetadata(
    @SerializedName("instanceName") val instanceName: String,
    @SerializedName("minecraftVersion") val minecraftVersion: String = "",
    @SerializedName("loaderType") val loaderType: String = "",
    @SerializedName("loaderVersion") val loaderVersion: String = "",
    @SerializedName("isIsolated") val isIsolated: Boolean = true,
    @SerializedName("worldCount") val worldCount: Int = 0,
    @SerializedName("modCount") val modCount: Int = 0
)

data class DeviceExportMetadata(
    @SerializedName("manufacturer") val manufacturer: String = "",
    @SerializedName("model") val model: String = "",
    @SerializedName("apiLevel") val apiLevel: Int = 0
)

data class ModulaBackupManifest(
    @SerializedName("schemaVersion") val schemaVersion: Int = 1,
    @SerializedName("exportTimestamp") val exportTimestamp: Long = System.currentTimeMillis(),
    @SerializedName("sourcePackage") val sourcePackage: String = "com.modulamobile.launcher.v2",
    @SerializedName("sourceVersionName") val sourceVersionName: String = "1.0.26",
    @SerializedName("sourceVersionCode") val sourceVersionCode: Int = 26,
    @SerializedName("deviceInfo") val deviceInfo: DeviceExportMetadata = DeviceExportMetadata(),
    @SerializedName("totalUncompressedBytes") val totalUncompressedBytes: Long = 0L,
    @SerializedName("entryCount") val entryCount: Int = 0,
    @SerializedName("instances") val instances: List<InstanceExportMetadata> = emptyList(),
    @SerializedName("accounts") val accounts: List<AccountExportMetadata> = emptyList(),
    @SerializedName("settings") val settings: SerializedLauncherSettings? = null,
    @SerializedName("entries") val entries: List<BackupEntry> = emptyList()
)


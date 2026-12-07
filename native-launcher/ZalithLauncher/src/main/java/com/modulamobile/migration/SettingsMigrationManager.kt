

package com.modulamobile.migration

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import com.modulamobile.settings.PreferenceKeys
import com.movtery.zalithlauncher.game.account.Account
import java.io.File

object SettingsMigrationManager {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    /**
     * Serializes launcher settings into a portable data structure.
     */
    fun serializeSettings(
        ramAllocationMb: Int = 2048,
        fpsUnlock: Boolean = true,
        jvmArgs: String = "",
        discordRpc: Boolean = false,
        motionBlur: Float = 0.8f,
        particleIntensity: Float = 0.6f,
        renderer: String = "auto",
        vulkanDriver: String = "default turnip",
        resolutionRatio: Int = 75,
        customProperties: Map<String, String> = emptyMap()
    ): SerializedLauncherSettings {
        return SerializedLauncherSettings(
            ramAllocationMb = ramAllocationMb,
            fpsUnlock = fpsUnlock,
            jvmArgs = jvmArgs,
            discordRpc = discordRpc,
            motionBlur = motionBlur,
            particleIntensity = particleIntensity,
            renderer = renderer,
            vulkanDriver = vulkanDriver,
            resolutionRatio = resolutionRatio,
            customProperties = customProperties
        )
    }

    /**
     * Serializes accounts while STRICTLY stripping all authentication tokens, refresh tokens, and passwords.
     */
    fun sanitizeAccounts(accounts: List<Account>): List<AccountExportMetadata> {
        return accounts.map { account ->
            val isOffline = account.accountType == com.movtery.zalithlauncher.game.account.AccountType.LOCAL.tag ||
                    account.accountType.equals("Local", ignoreCase = true) ||
                    account.accountType.equals("OFFLINE", ignoreCase = true)
            val hasSkin = runCatching { account.getSkinFile().let { it.exists() && it.isFile } }.getOrDefault(false)
            val hasCape = runCatching { account.getCapeFile().let { it.exists() && it.isFile } }.getOrDefault(false)

            AccountExportMetadata(
                username = account.username,
                profileId = account.profileId,
                accountType = if (isOffline) "OFFLINE" else (account.accountType ?: "MICROSOFT"),
                skinModelType = account.skinModelType.name,
                hasSkin = hasSkin,
                hasCape = hasCape,
                skinFileName = if (hasSkin) "${account.uniqueUUID}_skin.png" else null,
                capeFileName = if (hasCape) "${account.uniqueUUID}_cape.png" else null,
                requiresReauth = !isOffline // Microsoft/AuthServer accounts ALWAYS require re-auth!
            )
        }
    }

    /**
     * Reconstructs offline accounts for saving into the new application database.
     * Microsoft accounts are created with requiresReauth metadata and empty tokens.
     */
    fun deserializeAccount(metadata: AccountExportMetadata, uniqueUUID: String): Account {
        val isOffline = metadata.accountType.equals("OFFLINE", ignoreCase = true)
        val skinModel = try {
            com.movtery.zalithlauncher.game.account.wardrobe.SkinModelType.valueOf(metadata.skinModelType)
        } catch (_: Exception) {
            com.movtery.zalithlauncher.game.account.wardrobe.SkinModelType.NONE
        }

        return Account(
            uniqueUUID = uniqueUUID,
            accessToken = "0", // Zeroed out
            expiresAt = 0L,
            clientToken = "0",
            username = metadata.username,
            profileId = metadata.profileId,
            refreshToken = "0", // Zeroed out
            xUid = null,
            otherBaseUrl = null,
            otherAccount = null,
            otherPassword = null, // Zeroed out
            accountType = metadata.accountType,
            skinModelType = skinModel
        )
    }

    fun exportToJson(settings: SerializedLauncherSettings): String {
        return gson.toJson(settings)
    }

    fun importFromJson(json: String): SerializedLauncherSettings? {
        return try {
            gson.fromJson(json, SerializedLauncherSettings::class.java)
        } catch (_: Exception) {
            null
        }
    }
}


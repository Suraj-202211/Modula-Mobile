package com.modulamobile.utils

import com.movtery.zalithlauncher.utils.string.isBiggerOrEqualTo
import com.movtery.zalithlauncher.utils.string.isBiggerTo

data class JavaCompatibilityResult(
    val isCompatible: Boolean,
    val requiredJavaVersion: Int,
    val currentJavaVersion: Int,
    val message: String? = null
)

object JavaCompatibilityValidator {

    /**
     * Calculates the minimum/expected Java version for a given Minecraft version and loader.
     */
    fun getRequiredJavaVersion(minecraftVersion: String, loader: String? = null, loaderVersion: String? = null): Int {
        val cleanMc = minecraftVersion.trim().removePrefix("v").substringBefore("-")
        
        // Loader-specific overrides
        if (loader != null) {
            val lowerLoader = loader.lowercase()
            if (lowerLoader.contains("cleanroom")) {
                return if (loaderVersion != null && loaderVersion.isBiggerTo("0.4.4-alpha")) 25 else 21
            }
            if (lowerLoader.contains("babric")) {
                return 17
            }
        }

        return try {
            when {
                cleanMc.isBiggerOrEqualTo("1.20.5") -> 21
                cleanMc.isBiggerOrEqualTo("1.18") -> 17
                cleanMc.isBiggerOrEqualTo("1.17") -> 16
                else -> 8
            }
        } catch (e: Exception) {
            17 // safe modern fallback
        }
    }

    /**
     * Checks if currentJavaVersion is compatible with the required Java version.
     */
    fun validate(
        minecraftVersion: String,
        loader: String? = null,
        loaderVersion: String? = null,
        currentJavaVersion: Int
    ): JavaCompatibilityResult {
        if (currentJavaVersion <= 0) {
            // Unknown or uninitialized runtime
            return JavaCompatibilityResult(
                isCompatible = true,
                requiredJavaVersion = getRequiredJavaVersion(minecraftVersion, loader, loaderVersion),
                currentJavaVersion = currentJavaVersion
            )
        }

        val required = getRequiredJavaVersion(minecraftVersion, loader, loaderVersion)

        // For Minecraft <= 1.16.5, running on Java > 8 can cause crashes with older Forge / mods
        val isOlderMc = try {
            !minecraftVersion.trim().removePrefix("v").substringBefore("-").isBiggerOrEqualTo("1.17")
        } catch (e: Exception) { false }

        val isForge = loader?.lowercase()?.contains("forge") == true && loader.lowercase().contains("neoforge") != true

        if (isOlderMc && isForge && currentJavaVersion > 8) {
            return JavaCompatibilityResult(
                isCompatible = false,
                requiredJavaVersion = 8,
                currentJavaVersion = currentJavaVersion,
                message = "Minecraft $minecraftVersion with Forge requires Java 8. Selected Java $currentJavaVersion may crash."
            )
        }

        if (currentJavaVersion < required) {
            return JavaCompatibilityResult(
                isCompatible = false,
                requiredJavaVersion = required,
                currentJavaVersion = currentJavaVersion,
                message = "Minecraft $minecraftVersion requires Java $required or newer, but Java $currentJavaVersion is selected."
            )
        }

        return JavaCompatibilityResult(
            isCompatible = true,
            requiredJavaVersion = required,
            currentJavaVersion = currentJavaVersion,
            message = null
        )
    }
}

package com.modulamobile.modpack

import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

enum class CollisionAction {
    SKIP,
    BLOCK,
    DUPLICATE_REPORT,
    INSTALL
}

data class CollisionEvaluation(
    val action: CollisionAction,
    val incomingName: String,
    val incomingSha1: String,
    val existingFile: File? = null,
    val reason: String = ""
)

object ModpackCollisionManager {

    /**
     * Evaluates collision between an incoming mod and existing mods in the instance directory.
     */
    fun evaluateCollision(
        incomingName: String,
        incomingSha1: String,
        instanceModsDir: File
    ): CollisionEvaluation {
        if (!instanceModsDir.exists() || !instanceModsDir.isDirectory) {
            return CollisionEvaluation(
                action = CollisionAction.INSTALL,
                incomingName = incomingName,
                incomingSha1 = incomingSha1,
                reason = "Target mods directory does not exist yet; safe to install."
            )
        }

        val existingFiles = instanceModsDir.listFiles { f ->
            f.isFile && (f.name.endsWith(".jar", ignoreCase = true) || f.name.endsWith(".jar.disabled", ignoreCase = true))
        } ?: emptyArray()

        // 1. Same Filename Check
        val sameNameFile = existingFiles.firstOrNull { it.name.equals(incomingName, ignoreCase = true) }
        if (sameNameFile != null) {
            val existingSha1 = computeSha1(sameNameFile)
            return if (existingSha1.equals(incomingSha1, ignoreCase = true)) {
                CollisionEvaluation(
                    action = CollisionAction.SKIP,
                    incomingName = incomingName,
                    incomingSha1 = incomingSha1,
                    existingFile = sameNameFile,
                    reason = "Identical file already installed (${sameNameFile.name}). Skipping redundant download/promotion."
                )
            } else {
                CollisionEvaluation(
                    action = CollisionAction.BLOCK,
                    incomingName = incomingName,
                    incomingSha1 = incomingSha1,
                    existingFile = sameNameFile,
                    reason = "Collision: File '${sameNameFile.name}' already exists with a different SHA-1 ($existingSha1 vs incoming $incomingSha1). Overwriting is strictly blocked."
                )
            }
        }

        // 2. Different Filename, Same Hash Check (Duplicate Mod Jar)
        val duplicateHashFile = existingFiles.firstOrNull { computeSha1(it).equals(incomingSha1, ignoreCase = true) }
        if (duplicateHashFile != null) {
            return CollisionEvaluation(
                action = CollisionAction.DUPLICATE_REPORT,
                incomingName = incomingName,
                incomingSha1 = incomingSha1,
                existingFile = duplicateHashFile,
                reason = "Duplicate content detected: Existing mod '${duplicateHashFile.name}' has the exact same SHA-1 hash ($incomingSha1) as incoming '$incomingName'. Avoiding duplicate jar."
            )
        }

        // 3. Different Filename, Different Hash -> Safe to Install
        return CollisionEvaluation(
            action = CollisionAction.INSTALL,
            incomingName = incomingName,
            incomingSha1 = incomingSha1,
            reason = "No collision detected; unique mod file."
        )
    }

    fun computeSha1(file: File): String {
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
}


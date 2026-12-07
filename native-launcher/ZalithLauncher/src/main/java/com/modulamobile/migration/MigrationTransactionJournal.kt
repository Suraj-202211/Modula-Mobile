package com.modulamobile.migration

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import org.apache.commons.io.FileUtils
import java.io.File
import java.io.IOException

enum class MigrationState {
    PREPARING,
    PREPARED,
    COMMITTING,
    COMMITTED,
    ROLLED_BACK
}

data class MigrationJournalOperation(
    val operationId: String,
    val stagedPath: String,
    val destinationPath: String,
    val backupPath: String? = null,
    var completed: Boolean = false
)

data class MigrationJournalData(
    val transactionId: String,
    val stagingDir: String,
    val targetDir: String,
    var state: MigrationState,
    val createdAt: Long = System.currentTimeMillis(),
    var updatedAt: Long = System.currentTimeMillis(),
    val operations: MutableList<MigrationJournalOperation> = mutableListOf()
)

object MigrationTransactionJournal {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    fun save(journalFile: File, data: MigrationJournalData) {
        data.updatedAt = System.currentTimeMillis()
        val json = gson.toJson(data)
        val tempFile = File(journalFile.parentFile, "${journalFile.name}.tmp")
        tempFile.writeText(json)
        if (journalFile.exists()) {
            journalFile.delete()
        }
        if (!tempFile.renameTo(journalFile)) {
            // Fallback for Windows file lock
            FileUtils.copyFile(tempFile, journalFile)
            tempFile.delete()
        }
    }

    fun load(journalFile: File): MigrationJournalData? {
        if (!journalFile.exists() || !journalFile.isFile) return null
        return try {
            val json = journalFile.readText()
            gson.fromJson(json, MigrationJournalData::class.java)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Executes atomic rollback of a transaction:
     * - Reverses any completed operations (restoring backup if one exists, or deleting newly copied target).
     * - Deletes staging directory.
     * - Marks journal as ROLLED_BACK.
     */
    fun rollback(journalFile: File, data: MigrationJournalData) {
        for (op in data.operations.reversed()) {
            if (op.completed) {
                val destFile = File(op.destinationPath)
                if (op.backupPath != null) {
                    val backupFile = File(op.backupPath)
                    if (backupFile.exists()) {
                        if (destFile.exists()) destFile.delete()
                        backupFile.renameTo(destFile)
                    }
                } else {
                    // Staged file was copied into a new destination, delete it
                    if (destFile.exists()) {
                        FileUtils.deleteQuietly(destFile)
                    }
                }
                op.completed = false
            }
        }

        // Clean staging directory
        val staging = File(data.stagingDir)
        if (staging.exists()) {
            FileUtils.deleteQuietly(staging)
        }

        data.state = MigrationState.ROLLED_BACK
        save(journalFile, data)
    }
}


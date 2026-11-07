package com.modulamobile.modpack

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import java.io.File

enum class TransactionState {
    PREPARING,
    PREPARED,
    COMMITTING,
    COMMITTED,
    ROLLED_BACK
}

data class JournalOperation(
    val operationId: String,
    val stagedPath: String,
    val destinationPath: String,
    val backupPath: String? = null,
    var completed: Boolean = false
)

data class TransactionJournalData(
    val transactionId: String,
    val instanceDir: String,
    var state: TransactionState,
    val createdAt: Long,
    var updatedAt: Long = System.currentTimeMillis(),
    val operations: MutableList<JournalOperation> = mutableListOf()
)

object TransactionJournal {

    private val gson: Gson = GsonBuilder().setPrettyPrinting().create()

    fun save(journalFile: File, data: TransactionJournalData) {
        data.updatedAt = System.currentTimeMillis()
        val json = gson.toJson(data)
        val tempFile = File(journalFile.parentFile, "${journalFile.name}.tmp")
        tempFile.writeText(json)
        if (journalFile.exists()) {
            journalFile.delete()
        }
        tempFile.renameTo(journalFile)
    }

    fun load(journalFile: File): TransactionJournalData? {
        if (!journalFile.exists() || !journalFile.isFile) return null
        return try {
            val json = journalFile.readText()
            gson.fromJson(json, TransactionJournalData::class.java)
        } catch (_: Exception) {
            null
        }
    }
}


package com.modulamobile.modpack

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

class ModpackTransaction(
    val txId: String,
    val instanceDir: File,
    val stagingDir: File
) {
    val downloadsDir = File(stagingDir, "staged_downloads")
    val overridesDir = File(stagingDir, "staged_overrides")
    val backupDir = File(stagingDir, "backup_snapshot")
    val journalFile = File(stagingDir, "journal.json")

    val journalData = TransactionJournalData(
        transactionId = txId,
        instanceDir = instanceDir.absolutePath,
        state = TransactionState.PREPARING,
        createdAt = System.currentTimeMillis()
    )

    init {
        stagingDir.mkdirs()
        downloadsDir.mkdirs()
        overridesDir.mkdirs()
        backupDir.mkdirs()
        TransactionJournal.save(journalFile, journalData)
    }

    fun registerOperation(stagedFile: File, destinationFile: File): JournalOperation {
        val opId = "op_${journalData.operations.size + 1}_${stagedFile.name}"
        val backupFile = if (destinationFile.exists()) {
            File(backupDir, "${destinationFile.name}.bak_${System.currentTimeMillis()}")
        } else {
            null
        }

        val op = JournalOperation(
            operationId = opId,
            stagedPath = stagedFile.absolutePath,
            destinationPath = destinationFile.absolutePath,
            backupPath = backupFile?.absolutePath,
            completed = false
        )
        journalData.operations.add(op)
        TransactionJournal.save(journalFile, journalData)
        return op
    }

    fun markPrepared() {
        journalData.state = TransactionState.PREPARED
        TransactionJournal.save(journalFile, journalData)
    }

    /**
     * Executes Phase 2 commit with operation-level tracking.
     * Throws TransactionException if any operation fails.
     */
    fun commit(): Boolean {
        journalData.state = TransactionState.COMMITTING
        TransactionJournal.save(journalFile, journalData)

        for (op in journalData.operations) {
            if (op.completed) continue // Idempotent check

            val staged = File(op.stagedPath)
            val dest = File(op.destinationPath)

            try {
                // 1. If destination exists and we have a backupPath, backup first
                if (dest.exists() && op.backupPath != null) {
                    val backup = File(op.backupPath)
                    backup.parentFile?.mkdirs()
                    Files.move(dest.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }

                // 2. Move staged file to destination
                dest.parentFile?.mkdirs()
                Files.move(staged.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)

                // 3. Mark operation completed & persist journal immediately
                op.completed = true
                TransactionJournal.save(journalFile, journalData)
            } catch (e: Exception) {
                // Operation failed; trigger rollback immediately
                rollback()
                throw TransactionException("Commit failed at operation '${op.operationId}' (${op.stagedPath} -> ${op.destinationPath})", e)
            }
        }

        // All operations completed
        journalData.state = TransactionState.COMMITTED
        TransactionJournal.save(journalFile, journalData)

        // Cleanup staging directory
        safeDeleteRecursively(stagingDir)
        return true
    }

    /**
     * Reverses all completed commit operations and cleans up staging directory.
     * Strictly preserves existing user files by restoring backups.
     */
    fun rollback(): Boolean {
        for (op in journalData.operations.reversed()) {
            val dest = File(op.destinationPath)

            // If the operation was completed, remove the promoted file
            if (op.completed && dest.exists()) {
                try {
                    dest.delete()
                } catch (_: Exception) {}
            }

            // Restore from backup if present
            if (op.backupPath != null) {
                val backup = File(op.backupPath)
                if (backup.exists()) {
                    try {
                        dest.parentFile?.mkdirs()
                        Files.move(backup.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    } catch (_: Exception) {}
                }
            }

            op.completed = false
        }

        journalData.state = TransactionState.ROLLED_BACK
        try {
            TransactionJournal.save(journalFile, journalData)
        } catch (_: Exception) {}

        safeDeleteRecursively(stagingDir)
        return true
    }

    private fun safeDeleteRecursively(dir: File) {
        if (!dir.exists()) return
        dir.walkBottomUp().forEach { file ->
            try {
                file.delete()
            } catch (_: Exception) {}
        }
    }
}

object ModpackTransactionManager {

    fun createTransaction(instanceDir: File, customId: String? = null): ModpackTransaction {
        val txId = customId ?: UUID.randomUUID().toString()
        val stagingDir = File(instanceDir, ".staging_mrpack_$txId")
        return ModpackTransaction(txId, instanceDir, stagingDir)
    }

    /**
     * Idempotent crash recovery for an existing staging directory.
     * Restores preserved backups, rolls back partially committed operations, and removes staging.
     */
    fun recoverTransaction(stagingDir: File): Boolean {
        if (!stagingDir.exists() || !stagingDir.isDirectory) return false

        val journalFile = File(stagingDir, "journal.json")
        val journal = TransactionJournal.load(journalFile)

        if (journal == null) {
            // Corrupt or empty staging directory without valid journal -> safe cleanup
            safeDeleteRecursively(stagingDir)
            return true
        }

        when (journal.state) {
            TransactionState.COMMITTED, TransactionState.ROLLED_BACK -> {
                // Leftover staging from already finished transaction
                safeDeleteRecursively(stagingDir)
                return true
            }
            TransactionState.PREPARING -> {
                // Interrupted before prepare finished; no files promoted yet
                safeDeleteRecursively(stagingDir)
                return true
            }
            TransactionState.PREPARED, TransactionState.COMMITTING -> {
                // Interrupted during or just before commit -> reverse completed operations and restore backups
                for (op in journal.operations.reversed()) {
                    val dest = File(op.destinationPath)
                    if (op.completed && dest.exists()) {
                        try {
                            dest.delete()
                        } catch (_: Exception) {}
                    }
                    if (op.backupPath != null) {
                        val backup = File(op.backupPath)
                        if (backup.exists()) {
                            try {
                                dest.parentFile?.mkdirs()
                                Files.move(backup.toPath(), dest.toPath(), StandardCopyOption.REPLACE_EXISTING)
                            } catch (_: Exception) {}
                        }
                    }
                    op.completed = false
                }
                journal.state = TransactionState.ROLLED_BACK
                try {
                    TransactionJournal.save(journalFile, journal)
                } catch (_: Exception) {}
                safeDeleteRecursively(stagingDir)
                return true
            }
        }
    }

    /**
     * Scans for stale staging directories and recovers them.
     */
    fun cleanupStaleTransactions(instanceDir: File, maxAgeMs: Long = 3600_000L): Int {
        if (!instanceDir.exists() || !instanceDir.isDirectory) return 0
        var count = 0
        val stagingDirs = instanceDir.listFiles { f ->
            f.isDirectory && f.name.startsWith(".staging_mrpack_")
        } ?: emptyArray()

        val now = System.currentTimeMillis()
        for (dir in stagingDirs) {
            // Check if active or recent
            if (now - dir.lastModified() > maxAgeMs) {
                if (recoverTransaction(dir)) {
                    count++
                }
            }
        }
        return count
    }

    private fun safeDeleteRecursively(dir: File) {
        if (!dir.exists()) return
        dir.walkBottomUp().forEach { file ->
            try {
                file.delete()
            } catch (_: Exception) {}
        }
    }
}


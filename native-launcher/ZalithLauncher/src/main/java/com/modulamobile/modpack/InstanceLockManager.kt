package com.modulamobile.modpack

import java.io.File
import java.io.RandomAccessFile
import java.nio.channels.FileLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.locks.ReentrantLock

object InstanceLockManager {

    private val locks = ConcurrentHashMap<String, ReentrantLock>()

    /**
     * Executes the given block under an exclusive lock for the specified instance directory.
     * Throws InstanceBusyException if the instance is already locked by another operation.
     */
    fun <T> withInstanceLock(instanceDir: File, block: () -> T): T {
        val canonicalKey = instanceDir.canonicalPath
        val memoryLock = locks.computeIfAbsent(canonicalKey) { ReentrantLock() }

        if (!memoryLock.tryLock()) {
            throw InstanceBusyException("Instance '${instanceDir.name}' is currently undergoing another concurrent operation (Memory Lock held).")
        }

        var fileLock: FileLock? = null
        var raf: RandomAccessFile? = null
        val lockFile = File(instanceDir, ".instance.install.lock")

        try {
            if (!instanceDir.exists()) {
                instanceDir.mkdirs()
            }
            raf = RandomAccessFile(lockFile, "rw")
            fileLock = try {
                raf.channel.tryLock()
            } catch (e: Exception) {
                null
            }

            if (fileLock == null) {
                throw InstanceBusyException("Instance '${instanceDir.name}' is currently locked by another process (File Lock held).")
            }

            // Write active lock info
            try {
                raf.setLength(0)
                raf.writeBytes("LOCKED: thread=${Thread.currentThread().id}, time=${System.currentTimeMillis()}\n")
            } catch (_: Exception) {}

            return block()
        } finally {
            try {
                fileLock?.release()
            } catch (_: Exception) {}
            try {
                raf?.close()
            } catch (_: Exception) {}
            try {
                if (lockFile.exists()) lockFile.delete()
            } catch (_: Exception) {}

            memoryLock.unlock()
        }
    }

    /**
     * Checks if an instance is currently locked in memory.
     */
    fun isInstanceLocked(instanceDir: File): Boolean {
        val canonicalKey = instanceDir.canonicalPath
        val lock = locks[canonicalKey] ?: return false
        return lock.isLocked
    }
}


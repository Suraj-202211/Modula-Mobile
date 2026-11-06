package com.modulamobile.utils

import android.app.ActivityManager
import android.content.Context
import kotlin.math.roundToInt

object DeviceRamUtils {
    
    /**
     * Gets the total physical RAM of the device in Megabytes.
     */
    fun getTotalRamMb(context: Context): Int {
        val actManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val memInfo = ActivityManager.MemoryInfo()
        actManager.getMemoryInfo(memInfo)
        return (memInfo.totalMem / (1024 * 1024)).toInt()
    }
    
    /**
     * Gets the total physical RAM of the device in Gigabytes.
     */
    fun getTotalRamGb(context: Context): Float {
        return getTotalRamMb(context) / 1024f
    }

    /**
     * Calculates the safe maximum RAM allocation based on total device RAM.
     * Prevents Android from killing the JVM process due to excessive memory usage
     * while supporting modern flagships up to 16GB allocation for heavy modpacks.
     */
    fun getSafeMaxRamMb(totalMb: Int): Int {
        val maxAllocatable = when {
            totalMb <= 2048 -> (totalMb * 0.55f).roundToInt()
            totalMb <= 3072 -> (totalMb - 1024).coerceAtLeast(1024)
            totalMb <= 4096 -> (totalMb - 1280).coerceAtLeast(1536)
            totalMb <= 6144 -> (totalMb - 1536).coerceAtLeast(2560)
            totalMb <= 8192 -> (totalMb - 2048).coerceAtLeast(4096)
            totalMb <= 12288 -> (totalMb - 2560).coerceAtLeast(6144)
            totalMb <= 16384 -> (totalMb - 3072).coerceAtLeast(8192)
            else -> (totalMb - 4096).coerceAtLeast(12288)
        }
        return maxAllocatable.coerceIn(512, 16384)
    }

    /**
     * Calculates recommended default RAM allocation for optimal performance.
     */
    fun getRecommendedRamMb(totalMb: Int): Int {
        return when {
            totalMb <= 3072 -> 1024
            totalMb <= 4096 -> 2048
            totalMb <= 6144 -> 3072
            totalMb <= 8192 -> 4096
            totalMb <= 12288 -> 6144
            else -> 8192
        }.coerceAtMost(getSafeMaxRamMb(totalMb))
    }

    /**
     * Clamps the requested RAM allocation to the effective device and runtime limit.
     * Returns a Pair of (clampedRamMb, wasClamped).
     */
    fun clampRamAllocation(
        requestedMb: Int,
        totalPhysicalMb: Int,
        is32Bit: Boolean = false
    ): Pair<Int, Boolean> {
        val runtimeUpperLimit = if (is32Bit) 1024 else 16384
        val safeDeviceMax = getSafeMaxRamMb(totalPhysicalMb).coerceAtMost(runtimeUpperLimit)
        val clamped = requestedMb.coerceIn(256, safeDeviceMax)
        val wasClamped = clamped != requestedMb
        return Pair(clamped, wasClamped)
    }
}

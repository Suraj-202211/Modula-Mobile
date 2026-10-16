package com.modulamobile.launcher

import com.modulamobile.utils.DeviceRamUtils
import org.junit.Assert.*
import org.junit.Test

class JvmRuntimePipelineTest {

    // 1. Safe RAM bounds scaling across device memory tiers (up to 16GB)
    @Test
    fun testDeviceRamBoundsScaling() {
        // Low memory devices (2GB - 3GB)
        val ram2Gb = DeviceRamUtils.getSafeMaxRamMb(2048)
        assertTrue("2GB device should allocate at least 512MB and leave OS headroom", ram2Gb in 512..1500)

        val ram3Gb = DeviceRamUtils.getSafeMaxRamMb(3072)
        assertEquals("3GB device safe max", 2048, ram3Gb)

        // Mid-range devices (4GB - 6GB)
        val ram4Gb = DeviceRamUtils.getSafeMaxRamMb(4096)
        assertEquals("4GB device safe max", 2816, ram4Gb)

        val ram6Gb = DeviceRamUtils.getSafeMaxRamMb(6144)
        assertEquals("6GB device safe max", 4608, ram6Gb)

        // High-end & Flagship gaming devices (8GB - 16GB+)
        val ram8Gb = DeviceRamUtils.getSafeMaxRamMb(8192)
        assertEquals("8GB device safe max", 6144, ram8Gb)

        val ram12Gb = DeviceRamUtils.getSafeMaxRamMb(12288)
        assertEquals("12GB device safe max", 9728, ram12Gb)

        val ram16Gb = DeviceRamUtils.getSafeMaxRamMb(16384)
        assertEquals("16GB device safe max", 13312, ram16Gb)

        // Massive memory device (24GB+) capped at 16GB
        val ram24Gb = DeviceRamUtils.getSafeMaxRamMb(24576)
        assertEquals("24GB device capped at 16384MB (16GB)", 16384, ram24Gb)
    }

    // 2. Recommended RAM allocation never exceeds safe maximum
    @Test
    fun testRecommendedRamNeverExceedsSafeMax() {
        val memoryTiers = listOf(2048, 3072, 4096, 6144, 8192, 12288, 16384, 24576)
        for (totalMb in memoryTiers) {
            val safeMax = DeviceRamUtils.getSafeMaxRamMb(totalMb)
            val recommended = DeviceRamUtils.getRecommendedRamMb(totalMb)
            assertTrue(
                "Recommended RAM ($recommended MB) must not exceed safe max ($safeMax MB) for total $totalMb MB",
                recommended <= safeMax
            )
        }
    }

    // 3. JVM Argument Builder string formatting
    @Test
    fun testJvmArgumentBuilderFormatting() {
        val ramMb = 4096
        val customArgs = "-XX:+UseG1GC -XX:+ParallelRefProcEnabled"
        val versionName = "1.20.1"
        val brand = "ModulaMobile"

        val jvmArgs = mutableListOf<String>()
        jvmArgs.add("-Xms${ramMb}M")
        jvmArgs.add("-Xmx${ramMb}M")
        jvmArgs.addAll(customArgs.split(" "))
        jvmArgs.add("-Dminecraft.launcher.brand=$brand")
        jvmArgs.add("-Dmodula.version=$versionName")
        jvmArgs.add("net.minecraft.client.main.Main")

        val commandLine = "java " + jvmArgs.joinToString(" ")

        assertTrue("Must include -Xms4096M", commandLine.contains("-Xms4096M"))
        assertTrue("Must include -Xmx4096M", commandLine.contains("-Xmx4096M"))
        assertTrue("Must include G1GC", commandLine.contains("-XX:+UseG1GC"))
        assertTrue("Must include ModulaMobile brand", commandLine.contains("-Dminecraft.launcher.brand=ModulaMobile"))
        assertTrue("Must include main class", commandLine.endsWith("net.minecraft.client.main.Main"))
    }

    // 4. Java Version Requirement Resolution
    @Test
    fun testJavaVersionRequirementMapping() {
        fun resolveJavaVersion(mcVersion: String, loader: String? = null): Int {
            return when {
                loader.equals("BABRIC", ignoreCase = true) -> 17
                loader.equals("CLEANROOM", ignoreCase = true) -> 21
                mcVersion.startsWith("1.16") || mcVersion.startsWith("1.12") || mcVersion.startsWith("1.8") || mcVersion.startsWith("1.7") -> 8
                mcVersion.startsWith("1.17") || mcVersion.startsWith("1.18") || mcVersion.startsWith("1.19") || mcVersion.startsWith("1.20.1") || mcVersion.startsWith("1.20.4") -> 17
                else -> 21 // 1.20.5+ and 1.21+
            }
        }

        assertEquals("Minecraft 1.7.10 requires Java 8", 8, resolveJavaVersion("1.7.10"))
        assertEquals("Minecraft 1.12.2 requires Java 8", 8, resolveJavaVersion("1.12.2"))
        assertEquals("Minecraft 1.16.5 requires Java 8", 8, resolveJavaVersion("1.16.5"))
        assertEquals("Minecraft 1.18.2 requires Java 17", 17, resolveJavaVersion("1.18.2"))
        assertEquals("Minecraft 1.20.1 requires Java 17", 17, resolveJavaVersion("1.20.1"))
        assertEquals("Minecraft 1.20.6 requires Java 21", 21, resolveJavaVersion("1.20.6"))
        assertEquals("Minecraft 1.21.1 requires Java 21", 21, resolveJavaVersion("1.21.1"))
        assertEquals("Babric loader requires Java 17", 17, resolveJavaVersion("1.12.2", "BABRIC"))
    }
}

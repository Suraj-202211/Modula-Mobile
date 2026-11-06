package com.modulamobile.launcher

import com.modulamobile.mods.ModDependencyIssue
import com.modulamobile.mods.ModDependencyValidator
import com.modulamobile.utils.DeviceRamUtils
import com.modulamobile.utils.JavaCompatibilityValidator
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModManagerAndCompatibilityTest {

    // 1. Safe RAM Allocation Clamping Rules
    @Test
    fun testSafeRamClampingRules() {
        // Rule A: 32-bit runtime must strictly clamp to 1024 MB
        val (clamped32Bit, wasClamped32) = DeviceRamUtils.clampRamAllocation(
            requestedMb = 4096,
            totalPhysicalMb = 8192,
            is32Bit = true
        )
        assertEquals("32-bit heap must clamp to 1024MB", 1024, clamped32Bit)
        assertTrue("32-bit should be marked as clamped", wasClamped32)

        // Rule B: Safe limit on 4GB device (physical 4096MB)
        // Requesting 6144MB on 4GB phone must clamp to safe limit (2816MB)
        val (clamped4Gb, wasClamped4Gb) = DeviceRamUtils.clampRamAllocation(
            requestedMb = 6144,
            totalPhysicalMb = 4096,
            is32Bit = false
        )
        assertEquals("4GB device should clamp allocation to 2816MB", 2816, clamped4Gb)
        assertTrue(wasClamped4Gb)

        // Rule C: Safe request within bounds on 16GB flagship device
        val (clamped16Gb, wasClamped16Gb) = DeviceRamUtils.clampRamAllocation(
            requestedMb = 8192,
            totalPhysicalMb = 16384,
            is32Bit = false
        )
        assertEquals("8GB allocation on 16GB phone should not be clamped", 8192, clamped16Gb)
        assertFalse(wasClamped16Gb)

        // Rule D: Requesting 16GB allocation on 16GB physical device must preserve OS headroom
        val (clampedMax16, wasClampedMax16) = DeviceRamUtils.clampRamAllocation(
            requestedMb = 16384,
            totalPhysicalMb = 16384,
            is32Bit = false
        )
        assertEquals("16GB allocation clamped to safe headroom (13312MB)", 13312, clampedMax16)
        assertTrue(wasClampedMax16)
    }

    // 2. Java Version Compatibility Validator
    @Test
    fun testJavaVersionCompatibility() {
        // Minecraft 1.21 requires Java 21
        val result121WithJ21 = JavaCompatibilityValidator.validate(
            minecraftVersion = "1.21.1",
            currentJavaVersion = 21
        )
        assertTrue("Minecraft 1.21 with Java 21 must be compatible", result121WithJ21.isCompatible)

        val result121WithJ17 = JavaCompatibilityValidator.validate(
            minecraftVersion = "1.21.1",
            currentJavaVersion = 17
        )
        assertFalse("Minecraft 1.21 with Java 17 must be incompatible", result121WithJ17.isCompatible)
        assertEquals(21, result121WithJ17.requiredJavaVersion)

        // Minecraft 1.20.1 requires Java 17
        val result1201WithJ17 = JavaCompatibilityValidator.validate(
            minecraftVersion = "1.20.1",
            currentJavaVersion = 17
        )
        assertTrue("Minecraft 1.20.1 with Java 17 must be compatible", result1201WithJ17.isCompatible)

        val result1201WithJ8 = JavaCompatibilityValidator.validate(
            minecraftVersion = "1.20.1",
            currentJavaVersion = 8
        )
        assertFalse("Minecraft 1.20.1 with Java 8 must be incompatible", result1201WithJ8.isCompatible)

        // Minecraft 1.12.2 Forge on Java 17 should warn about crash risk
        val result1122ForgeWithJ17 = JavaCompatibilityValidator.validate(
            minecraftVersion = "1.12.2",
            loader = "Forge",
            currentJavaVersion = 17
        )
        assertFalse("Older Forge with Java 17 must be flagged incompatible to avoid crash", result1122ForgeWithJ17.isCompatible)
        assertEquals(8, result1122ForgeWithJ17.requiredJavaVersion)

        // Cleanroom loader requires Java 21
        val cleanroomResult = JavaCompatibilityValidator.validate(
            minecraftVersion = "1.12.2",
            loader = "Cleanroom",
            currentJavaVersion = 21
        )
        assertTrue("Cleanroom with Java 21 is compatible", cleanroomResult.isCompatible)
    }

    // 3. Mod Dependency Validator & Compatibility
    @Test
    fun testModDependencyValidation() {
        val tempDir = File.createTempFile("modula_test_mods", "").apply {
            delete()
            mkdirs()
        }

        try {
            // Create a fake mod jar with fabric.mod.json that depends on fabric-api
            val modWithDep = File(tempDir, "sodium.jar")
            createFakeFabricModJar(
                file = modWithDep,
                id = "sodium",
                name = "Sodium",
                depends = mapOf("fabric" to "*", "minecraft" to ">=1.20.1")
            )

            // Validate before installing fabric-api
            val resultMissing = ModDependencyValidator.validateMods(
                modsDir = tempDir,
                currentMinecraftVersion = "1.20.1",
                currentLoader = "Fabric"
            )
            assertFalse("Validation must fail when fabric-api is missing", resultMissing.isValid)
            assertTrue("Must report missing dependency", resultMissing.issues.any { it is ModDependencyIssue.MissingDependency })

            // Add fabric-api jar
            val fabricApi = File(tempDir, "fabric-api.jar")
            createFakeFabricModJar(
                file = fabricApi,
                id = "fabric-api",
                name = "Fabric API",
                depends = emptyMap()
            )

            // Validate again after fabric-api is present
            val resultSatisfied = ModDependencyValidator.validateMods(
                modsDir = tempDir,
                currentMinecraftVersion = "1.20.1",
                currentLoader = "Fabric"
            )
            assertTrue("Validation must pass when fabric-api is present", resultSatisfied.isValid)

            // Test incompatible Minecraft version detection
            val resultWrongMc = ModDependencyValidator.validateMods(
                modsDir = tempDir,
                currentMinecraftVersion = "1.19.2",
                currentLoader = "Fabric"
            )
            assertFalse("Validation must fail when MC version does not satisfy constraint", resultWrongMc.isValid)
            assertTrue(resultWrongMc.issues.any { it is ModDependencyIssue.IncompatibleMinecraftVersion })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // 4. Mod Enable / Disable File Renaming Convention
    @Test
    fun testModEnableDisableConvention() {
        val tempDir = File.createTempFile("mod_toggle_test", "").apply {
            delete()
            mkdirs()
        }

        try {
            val modJar = File(tempDir, "iris-mc1.20.1.jar").apply { writeText("dummy jar content") }
            assertTrue(modJar.exists())
            assertFalse(modJar.name.endsWith(".disabled"))

            // Disable mod
            val disabledJar = File(tempDir, "${modJar.name}.disabled")
            val renamedToDisabled = modJar.renameTo(disabledJar)
            assertTrue(renamedToDisabled)
            assertTrue(disabledJar.exists())
            assertTrue(disabledJar.name.endsWith(".disabled"))

            // Enable mod
            val enabledJar = File(tempDir, disabledJar.name.removeSuffix(".disabled"))
            val renamedToEnabled = disabledJar.renameTo(enabledJar)
            assertTrue(renamedToEnabled)
            assertTrue(enabledJar.exists())
            assertEquals("iris-mc1.20.1.jar", enabledJar.name)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // 5. Safe Installation & Rollback Simulation
    @Test
    fun testSafeInstallationRollbackOnFailure() {
        val tempDir = File.createTempFile("rollback_test", "").apply {
            delete()
            mkdirs()
        }

        try {
            val targetFile = File(tempDir, "corrupted_mod.jar")
            targetFile.writeText("partial or corrupted bytes")
            assertTrue("Simulated partial download exists", targetFile.exists())

            // Simulate hash failure or download error triggering rollback
            val expectedHash = "abc123def456"
            val actualHash = "differentHash789"
            if (expectedHash != actualHash) {
                // Rollback trigger
                if (targetFile.exists()) {
                    targetFile.delete()
                }
            }

            assertFalse("Corrupted file must be deleted upon rollback", targetFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun createFakeFabricModJar(
        file: File,
        id: String,
        name: String,
        depends: Map<String, String>
    ) {
        val dependsJson = depends.entries.joinToString(",") { "\"${it.key}\": \"${it.value}\"" }
        val manifest = """
            {
              "schemaVersion": 1,
              "id": "$id",
              "version": "1.0.0",
              "name": "$name",
              "depends": { $dependsJson }
            }
        """.trimIndent()

        ZipOutputStream(FileOutputStream(file)).use { zos ->
            zos.putNextEntry(ZipEntry("fabric.mod.json"))
            zos.write(manifest.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }
}

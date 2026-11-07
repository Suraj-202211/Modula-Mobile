package com.modulamobile.launcher

import com.modulamobile.mods.MetadataExtractionResult
import com.modulamobile.mods.ModDependencyIssue
import com.modulamobile.mods.ModDependencyValidator
import com.modulamobile.mods.ModInstallationManager
import com.modulamobile.utils.DeviceRamUtils
import com.modulamobile.utils.JavaCompatibilityValidator
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ModManagerAndCompatibilityTest {

    // ==========================================
    // 1. Safe RAM Allocation Clamping Rules
    // ==========================================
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

    // ==========================================
    // 2. Java Version Compatibility Validator
    // ==========================================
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

    // ==========================================
    // B1. Dependency Resolution Tests
    // ==========================================
    @Test
    fun testDependencyResolutionAllRequiredAvailable() {
        val tempDir = createTempModsDir()
        try {
            val mod = File(tempDir, "iris.jar")
            createFakeFabricModJar(
                file = mod,
                id = "iris",
                name = "Iris Shaders",
                depends = mapOf("sodium" to "*", "fabric-api" to "*", "minecraft" to ">=1.20.1")
            )
            createFakeFabricModJar(File(tempDir, "sodium.jar"), "sodium", "Sodium", emptyMap())
            createFakeFabricModJar(File(tempDir, "fabric-api.jar"), "fabric-api", "Fabric API", emptyMap())

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1", currentLoader = "Fabric")
            assertTrue("Validation must pass when all dependencies are installed", result.isValid)
            assertEquals(0, result.issues.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testDependencyResolutionMissingRequired() {
        val tempDir = createTempModsDir()
        try {
            val mod = File(tempDir, "sodium.jar")
            createFakeFabricModJar(
                file = mod,
                id = "sodium",
                name = "Sodium",
                depends = mapOf("fabric-api" to "*")
            )

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1", currentLoader = "Fabric")
            assertFalse("Validation must fail when required dependency is missing", result.isValid)
            val missing = result.issues.filterIsInstance<ModDependencyIssue.MissingDependency>()
            assertEquals(1, missing.size)
            assertEquals("fabric-api", missing[0].requiredModId)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testDependencyResolutionMissingOptionalIgnored() {
        val tempDir = createTempModsDir()
        try {
            // Mod with required "fabric-api" and optional "modmenu"
            val toml = """
                modLoader="javafml"
                loaderVersion="[47,)"

                [[mods]]
                modId="jei"
                displayName="Just Enough Items"
                version="15.2.0.27"

                [[dependencies.jei]]
                modId="minecraft"
                mandatory=true
                versionRange="[1.20.1,1.21)"

                [[dependencies.jei]]
                modId="forge"
                mandatory=true
                versionRange="[47.1.3,)"

                [[dependencies.jei]]
                modId="cloth_config"
                mandatory=false
                versionRange="[11.0.0,)"
            """.trimIndent()

            createFakeForgeModJar(File(tempDir, "jei.jar"), toml)

            // cloth_config is optional (mandatory=false), so missing it should NOT produce a failure
            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1", currentLoader = "Forge")
            assertTrue("Missing optional dependency must not fail validation", result.isValid)
            assertEquals(0, result.issues.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testDependencyResolutionCaseInsensitive() {
        val tempDir = createTempModsDir()
        try {
            // Mod depends on lowercase "fabric-api"
            createFakeFabricModJar(
                File(tempDir, "mod1.jar"),
                id = "mod1",
                name = "Mod One",
                depends = mapOf("fabric-api" to "*")
            )
            // Installed mod declares capitalized ID "Fabric-API"
            createFakeFabricModJar(
                File(tempDir, "mod2.jar"),
                id = "Fabric-API",
                name = "Fabric API",
                depends = emptyMap()
            )

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1", currentLoader = "Fabric")
            assertTrue("Mod ID matching must be case-insensitive", result.isValid)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testDependencyResolutionFabricProvidesAlias() {
        val tempDir = createTempModsDir()
        try {
            createFakeFabricModJar(
                File(tempDir, "rendering_mod.jar"),
                id = "rendering_mod",
                name = "Rendering Mod",
                depends = mapOf("fabric-rendering-v1" to "*")
            )
            // fabric-api provides fabric-rendering-v1
            createFakeFabricModJar(
                File(tempDir, "fabric_api.jar"),
                id = "fabric-api",
                name = "Fabric API",
                depends = emptyMap(),
                provides = listOf("fabric-rendering-v1", "fabric-lifecycle-events-v1")
            )

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1")
            assertTrue("Provided capability in provides list must satisfy dependency", result.isValid)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testDependencyResolutionMalformedMetadataHandledSafely() {
        val tempDir = createTempModsDir()
        try {
            // Corrupted JSON inside jar
            val corruptJar = File(tempDir, "corrupted_mod.jar")
            ZipOutputStream(FileOutputStream(corruptJar)).use { zos ->
                zos.putNextEntry(ZipEntry("fabric.mod.json"))
                zos.write("{ invalid json [}".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1")
            // Must not throw exception; corrupted metadata produces clean fallback
            assertNotNull(result)
            assertEquals(1, result.scannedModCount)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // ==========================================
    // B2. Conflict Detection Tests
    // ==========================================
    @Test
    fun testConflictDetectionFabricBreaks() {
        val tempDir = createTempModsDir()
        try {
            createFakeFabricModJar(
                File(tempDir, "optifine.jar"),
                id = "optifine",
                name = "OptiFine",
                depends = emptyMap()
            )
            createFakeFabricModJar(
                File(tempDir, "sodium.jar"),
                id = "sodium",
                name = "Sodium",
                depends = emptyMap(),
                breaks = listOf("optifine")
            )

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1")
            assertFalse("Conflicting mod must be flagged", result.isValid)
            val conflicts = result.issues.filterIsInstance<ModDependencyIssue.Conflict>()
            assertEquals(1, conflicts.size)
            assertEquals("optifine", conflicts[0].conflictingModId)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testOrderingNoneIsNotAConflict() {
        val tempDir = createTempModsDir()
        try {
            // In Forge, ordering = "NONE" means no load-order preference; NEVER a conflict!
            val toml = """
                modLoader="javafml"
                loaderVersion="[47,)"

                [[mods]]
                modId="jei"
                displayName="Just Enough Items"
                version="15.2.0.27"

                [[dependencies.jei]]
                modId="minecraft"
                mandatory=true
                versionRange="[1.20.1,1.21)"
                ordering="NONE"
                side="BOTH"

                [[dependencies.jei]]
                modId="forge"
                mandatory=true
                versionRange="[47.1.3,)"
                ordering="NONE"
                side="BOTH"
            """.trimIndent()

            createFakeForgeModJar(File(tempDir, "jei.jar"), toml)

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1", currentLoader = "Forge")
            assertTrue("ordering = NONE must NEVER be treated as a conflict", result.isValid)
            assertEquals(0, result.issues.filterIsInstance<ModDependencyIssue.Conflict>().size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testConflictDetectionReciprocal() {
        val tempDir = createTempModsDir()
        try {
            createFakeFabricModJar(
                File(tempDir, "modA.jar"),
                id = "modA",
                name = "Mod A",
                depends = emptyMap(),
                breaks = listOf("modB")
            )
            createFakeFabricModJar(
                File(tempDir, "modB.jar"),
                id = "modB",
                name = "Mod B",
                depends = emptyMap(),
                breaks = listOf("modA")
            )

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1")
            assertFalse(result.isValid)
            val conflicts = result.issues.filterIsInstance<ModDependencyIssue.Conflict>()
            assertEquals("Both mutual conflicts should be reported", 2, conflicts.size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testCompoundMinecraftVersionConstraint() {
        val tempDir = createTempModsDir()
        try {
            createFakeFabricModJar(
                File(tempDir, "ferritecore.jar"),
                id = "ferritecore",
                name = "FerriteCore",
                depends = mapOf("minecraft" to ">=1.20 <1.21")
            )

            // 1.20.1 satisfies >=1.20 <1.21
            val resultValid = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1")
            assertTrue("1.20.1 should satisfy >=1.20 <1.21", resultValid.isValid)
            assertEquals(0, resultValid.issues.size)

            // 1.19.2 violates >=1.20 <1.21
            val resultInvalidLow = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.19.2")
            assertFalse("1.19.2 should fail >=1.20 <1.21", resultInvalidLow.isValid)
            assertEquals(1, resultInvalidLow.issues.filterIsInstance<ModDependencyIssue.IncompatibleMinecraftVersion>().size)

            // 1.21 violates >=1.20 <1.21
            val resultInvalidHigh = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.21")
            assertFalse("1.21 should fail >=1.20 <1.21", resultInvalidHigh.isValid)
            assertEquals(1, resultInvalidHigh.issues.filterIsInstance<ModDependencyIssue.IncompatibleMinecraftVersion>().size)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // ==========================================
    // B3. SHA-1 Integrity Tests
    // ==========================================
    @Test
    fun testSha1IntegrityCorrectMatch() {
        val tempDir = createTempModsDir()
        try {
            val file = File(tempDir, "test.jar").apply { writeText("authentic content bytes") }
            val sha1 = ModInstallationManager.computeSha1(file)
            assertNotNull(sha1)
            assertEquals(40, sha1.length)

            val staging = File(tempDir, "test.tmp").apply { writeText("authentic content bytes") }
            val dest = File(tempDir, "final.jar")
            val success = ModInstallationManager.installModSafely(staging, dest, expectedSha1 = sha1)
            assertTrue("Valid SHA-1 must succeed", success)
            assertTrue("Destination file must exist", dest.exists())
            assertFalse("Staging file must be moved", staging.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testSha1IntegrityMismatchRejection() {
        val tempDir = createTempModsDir()
        try {
            val staging = File(tempDir, "corrupt.tmp").apply { writeText("tampered bytes") }
            val dest = File(tempDir, "final.jar")
            val wrongSha1 = "0000000000000000000000000000000000000000"

            try {
                ModInstallationManager.installModSafely(staging, dest, expectedSha1 = wrongSha1)
                fail("Mismatch SHA-1 must throw IllegalStateException")
            } catch (e: IllegalStateException) {
                assertTrue(e.message?.contains("SHA-1 mismatch") == true)
            }

            assertFalse("Destination must not be created on hash failure", dest.exists())
            assertFalse("Staging file must be cleaned up on failure", staging.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // ==========================================
    // B4. Atomic Download Staging & Rollback
    // ==========================================
    @Test
    fun testAtomicStagingFailedDownloadProtectsExistingValidMod() {
        val tempDir = createTempModsDir()
        try {
            val existingMod = File(tempDir, "sodium-1.20.1.jar").apply {
                writeText("ORIGINAL_VALID_SODIUM_BYTES")
            }
            assertTrue(existingMod.exists())

            // Simulate a failed download attempt using staging
            val stagingFile = File(tempDir, "sodium-1.20.1.jar.tmp_download").apply {
                writeText("CORRUPTED_INCOMPLETE_BYTES")
            }

            val expectedSha1 = "a1b2c3d4e5f6a1b2c3d4e5f6a1b2c3d4e5f6a1b2" // mismatched hash

            try {
                ModInstallationManager.installModSafely(stagingFile, existingMod, expectedSha1 = expectedSha1)
                fail("Should fail on hash mismatch")
            } catch (e: Exception) {
                // Expected failure
            }

            // CRITICAL INVARIANT: Existing mod MUST NOT be deleted or modified!
            assertTrue("Existing mod must survive failed download", existingMod.exists())
            assertEquals("ORIGINAL_VALID_SODIUM_BYTES", existingMod.readText())
            assertFalse("Staging file must be cleaned up", stagingFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testAtomicStagingSuccessReplacesExistingMod() {
        val tempDir = createTempModsDir()
        try {
            val existingMod = File(tempDir, "fabric-api.jar").apply { writeText("OLD_VERSION_0_80") }
            val stagingFile = File(tempDir, "fabric-api.jar.tmp").apply { writeText("NEW_VERSION_0_90") }
            val expectedSha1 = ModInstallationManager.computeSha1(stagingFile)

            val installed = ModInstallationManager.installModSafely(stagingFile, existingMod, expectedSha1)
            assertTrue(installed)
            assertTrue("Mod must exist", existingMod.exists())
            assertEquals("NEW_VERSION_0_90", existingMod.readText())
            assertFalse(stagingFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testInstallationBlockedWhenMandatoryDependencyMissing() {
        val tempDir = createTempModsDir()
        try {
            val stagingFile = File(tempDir, "sodium.jar.staging")
            val destFile = File(tempDir, "sodium.jar")
            createFakeFabricModJar(
                file = stagingFile,
                id = "sodium",
                name = "Sodium",
                depends = mapOf("fabric-api" to "*")
            )

            // fabric-api is missing in tempDir -> installation must be blocked
            try {
                ModInstallationManager.installModSafely(
                    tempStagingFile = stagingFile,
                    destinationFile = destFile,
                    enforceDependencies = true,
                    modsDir = tempDir
                )
                fail("Installation must be blocked when mandatory dependency is missing")
            } catch (e: IllegalStateException) {
                assertTrue(e.message?.contains("missing mandatory dependency 'fabric-api'") == true)
            }

            assertFalse("Destination must not be created when installation is blocked", destFile.exists())
            assertFalse("Staging file must be cleaned up when installation is blocked", stagingFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testInstallationAllowedWhenMandatoryDependencyPresent() {
        val tempDir = createTempModsDir()
        try {
            // Install required dependency first
            val depMod = File(tempDir, "fabric-api.jar")
            createFakeFabricModJar(
                file = depMod,
                id = "fabric-api",
                name = "Fabric API",
                depends = emptyMap()
            )

            val stagingFile = File(tempDir, "sodium.jar.staging")
            val destFile = File(tempDir, "sodium.jar")
            createFakeFabricModJar(
                file = stagingFile,
                id = "sodium",
                name = "Sodium",
                depends = mapOf("fabric-api" to "*")
            )

            val installed = ModInstallationManager.installModSafely(
                tempStagingFile = stagingFile,
                destinationFile = destFile,
                enforceDependencies = true,
                modsDir = tempDir
            )
            assertTrue(installed)
            assertTrue("Destination mod must exist after successful installation", destFile.exists())
            assertFalse("Staging file must be removed", stagingFile.exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testPathTraversalRejection() {
        val tempDir = createTempModsDir()
        try {
            // Attempting path traversal with ../
            try {
                ModInstallationManager.getSafeModFile(tempDir, "../escape.jar")
                fail("Path traversal with ../ must be blocked")
            } catch (e: Exception) {
                assertTrue(e is IllegalArgumentException || e is SecurityException)
            }

            // Attempting absolute root path
            try {
                ModInstallationManager.getSafeModFile(tempDir, "/etc/passwd")
                fail("Path traversal with absolute path must be blocked")
            } catch (e: Exception) {
                assertTrue(e is IllegalArgumentException || e is SecurityException)
            }
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // ==========================================
    // B5. Enable / Disable & Byte-for-Byte Check
    // ==========================================
    @Test
    fun testModToggleByteForBytePreservation() {
        val tempDir = createTempModsDir()
        try {
            val originalContent = (1..1000).joinToString("") { "MOD_PAYLOAD_BYTE_$it\n" }
            val modJar = File(tempDir, "jei-mc1.20.1.jar").apply { writeText(originalContent) }

            // 1. Disable mod
            val disabledJar = ModInstallationManager.toggleModSafely(modJar, tempDir)
            assertTrue(disabledJar.exists())
            assertTrue(disabledJar.name.endsWith(".disabled"))
            assertFalse(modJar.exists())
            assertEquals("File content must match after disable", originalContent, disabledJar.readText())

            // 2. Re-enable mod
            val reEnabledJar = ModInstallationManager.toggleModSafely(disabledJar, tempDir)
            assertTrue(reEnabledJar.exists())
            assertEquals("jei-mc1.20.1.jar", reEnabledJar.name)
            assertFalse(disabledJar.exists())

            // CRITICAL TEST: Byte-for-byte exact comparison
            assertArrayEquals(
                "Original and re-enabled mod JAR bytes must be identical byte-for-byte",
                originalContent.toByteArray(Charsets.UTF_8),
                reEnabledJar.readBytes()
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testModToggleCollisionDoesNotOverwrite() {
        val tempDir = createTempModsDir()
        try {
            val mod = File(tempDir, "mod.jar").apply { writeText("ACTIVE") }
            val existingDisabled = File(tempDir, "mod.jar.disabled").apply { writeText("PRE_EXISTING_DISABLED") }

            try {
                ModInstallationManager.toggleModSafely(mod, tempDir)
                fail("Must not overwrite collision")
            } catch (e: IllegalStateException) {
                assertTrue(e.message?.contains("already exists") == true)
            }

            // Both files must retain their original contents
            assertEquals("ACTIVE", mod.readText())
            assertEquals("PRE_EXISTING_DISABLED", existingDisabled.readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testModToggleSpecialCharactersAndSpaces() {
        val tempDir = createTempModsDir()
        try {
            val mod = File(tempDir, "Xaero's Minimap [1.20.1] - v2.jar").apply { writeText("MAP_DATA") }
            val disabled = ModInstallationManager.toggleModSafely(mod, tempDir)
            assertEquals("Xaero's Minimap [1.20.1] - v2.jar.disabled", disabled.name)
            assertTrue(disabled.exists())

            val reEnabled = ModInstallationManager.toggleModSafely(disabled, tempDir)
            assertEquals("Xaero's Minimap [1.20.1] - v2.jar", reEnabled.name)
            assertEquals("MAP_DATA", reEnabled.readText())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // ==========================================
    // B6. Deletion and Path Safety Tests
    // ==========================================
    @Test
    fun testModDeleteSafely() {
        val tempDir = createTempModsDir()
        try {
            val mod = File(tempDir, "to_delete.jar").apply { writeText("DELETE_ME") }
            assertTrue(mod.exists())

            val deleted = ModInstallationManager.deleteModSafely(mod, tempDir)
            assertTrue(deleted)
            assertFalse(mod.exists())

            // Deleting again returns false cleanly without crash
            val deletedAgain = ModInstallationManager.deleteModSafely(mod, tempDir)
            assertFalse(deletedAgain)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testModDeletePathTraversalForbidden() {
        val tempDir = createTempModsDir()
        val outsideDir = File.createTempFile("outside_dir", "").apply { delete(); mkdirs() }
        try {
            val outsideFile = File(outsideDir, "critical_system_file.txt").apply { writeText("DO_NOT_DELETE") }

            try {
                ModInstallationManager.deleteModSafely(outsideFile, tempDir)
                fail("Deleting file outside active instance mods directory must throw SecurityException")
            } catch (e: SecurityException) {
                // Expected
            }

            assertTrue("Outside file must NOT be deleted", outsideFile.exists())
        } finally {
            tempDir.deleteRecursively()
            outsideDir.deleteRecursively()
        }
    }

    // ==========================================
    // Phase C & D: Multi-Loader Parser Fixtures
    // ==========================================
    @Test
    fun testForgeTomlParserWithMultiModsAndDependencies() {
        val toml = """
            modLoader="javafml"
            loaderVersion="[47,)"
            license="LGPL-3.0"

            [[mods]]
            modId="jei"
            version="15.2.0.27"
            displayName="Just Enough Items"
            description="Item and recipe viewer"

            [[mods]]
            modId="jei_integration"
            version="15.2.0.27"
            displayName="JEI Integration"
            description="Integration module"

            [[dependencies.jei]]
            modId="forge"
            mandatory=true
            versionRange="[47.1.3,)"
            ordering="NONE"
            side="BOTH"

            [[dependencies.jei]]
            modId="minecraft"
            mandatory=true
            versionRange="[1.20.1,1.21)"
            ordering="NONE"
            side="BOTH"

            [[dependencies.jei]]
            modId="cloth_config"
            mandatory=false
            versionRange="[11.0.0,)"
            ordering="AFTER"
            side="CLIENT"

            [[dependencies.jei_integration]]
            modId="jei"
            mandatory=true
            versionRange="[15.2.0,)"
        """.trimIndent()

        val parsedMods = ModDependencyValidator.parseForgeToml(toml, "mods.toml", "forge")
        assertEquals(2, parsedMods.size)

        val jei = parsedMods.first { it.modId == "jei" }
        assertEquals("Just Enough Items", jei.name)
        assertEquals("15.2.0.27", jei.version)
        assertEquals("[1.20.1,1.21)", jei.minecraftVersionConstraint)
        assertEquals(1, jei.requiredDependencies.size) // forge is required
        assertEquals("forge", jei.requiredDependencies[0].modId)
        assertEquals(1, jei.optionalDependencies.size) // cloth_config is optional
        assertEquals("cloth_config", jei.optionalDependencies[0].modId)

        val jeiIntegration = parsedMods.first { it.modId == "jei_integration" }
        assertEquals("jei", jeiIntegration.requiredDependencies[0].modId)
    }

    @Test
    fun testNeoForgeTomlParser() {
        val toml = """
            modLoader="javafml"
            loaderVersion="[1,)"

            [[mods]]
            modId="sodium"
            displayName="Sodium"
            version="0.5.8"
            description="Modern rendering engine"

            [[dependencies.sodium]]
            modId="neoforge"
            mandatory=true
            versionRange="[20.4,)"

            [[dependencies.sodium]]
            modId="minecraft"
            mandatory=true
            versionRange="[1.20.4]"
        """.trimIndent()

        val parsed = ModDependencyValidator.parseForgeToml(toml, "neoforge.mods.toml", "neoforge")
        assertEquals(1, parsed.size)
        val mod = parsed[0]
        assertEquals("sodium", mod.modId)
        assertEquals("neoforge", mod.loaderType)
        assertEquals("[1.20.4]", mod.minecraftVersionConstraint)
        assertEquals(1, mod.requiredDependencies.size)
        assertEquals("neoforge", mod.requiredDependencies[0].modId)
    }

    @Test
    fun testForgeMathematicalVersionIntervals() {
        // [1.20.1] -> exact
        assertTrue(ModDependencyValidator.isVersionCompatible("1.20.1", "[1.20.1]"))
        assertFalse(ModDependencyValidator.isVersionCompatible("1.20.2", "[1.20.1]"))

        // [1.20.1, 1.21) -> >= 1.20.1 and < 1.21
        assertTrue(ModDependencyValidator.isVersionCompatible("1.20.1", "[1.20.1, 1.21)"))
        assertTrue(ModDependencyValidator.isVersionCompatible("1.20.4", "[1.20.1, 1.21)"))
        assertFalse(ModDependencyValidator.isVersionCompatible("1.21", "[1.20.1, 1.21)"))
        assertFalse(ModDependencyValidator.isVersionCompatible("1.20.0", "[1.20.1, 1.21)"))

        // [47.1.3, ) -> >= 47.1.3
        assertTrue(ModDependencyValidator.isVersionCompatible("47.1.3", "[47.1.3, )"))
        assertTrue(ModDependencyValidator.isVersionCompatible("47.2.0", "[47.1.3, )"))
        assertFalse(ModDependencyValidator.isVersionCompatible("47.0.0", "[47.1.3, )"))

        // (, 1.20.4] -> <= 1.20.4
        assertTrue(ModDependencyValidator.isVersionCompatible("1.20.4", "(, 1.20.4]"))
        assertTrue(ModDependencyValidator.isVersionCompatible("1.20.1", "(, 1.20.4]"))
        assertFalse(ModDependencyValidator.isVersionCompatible("1.20.5", "(, 1.20.4]"))
    }

    @Test
    fun testLegacyForgeMcmodInfoArray() {
        val json = """
            [
              {
                "modid": "ironchest",
                "name": "Iron Chest",
                "description": "More storage options",
                "version": "1.12.2-7.0.72.847",
                "mcversion": "1.12.2",
                "requiredMods": ["forge@[14.23.5.2847,)", "minecraft"]
              }
            ]
        """.trimIndent()

        val parsed = ModDependencyValidator.parseLegacyForgeMetadata(json)
        assertEquals(1, parsed.size)
        val mod = parsed[0]
        assertEquals("ironchest", mod.modId)
        assertEquals("Iron Chest", mod.name)
        assertEquals("1.12.2", mod.minecraftVersionConstraint)
        assertEquals("legacy_forge", mod.loaderType)
        assertTrue(mod.requiredDependencies.any { it.modId == "forge" })
    }

    @Test
    fun testLegacyForgeMcmodInfoObject() {
        val json = """
            {
              "modListVersion": 2,
              "modList": [
                {
                  "modid": "buildcraft",
                  "name": "BuildCraft",
                  "description": "Automation",
                  "version": "7.99.24.8",
                  "mcversion": "1.12.2",
                  "requiredMods": ["forge"],
                  "dependencies": ["jei"]
                }
              ]
            }
        """.trimIndent()

        val parsed = ModDependencyValidator.parseLegacyForgeMetadata(json)
        assertEquals(1, parsed.size)
        val mod = parsed[0]
        assertEquals("buildcraft", mod.modId)
        assertEquals(1, mod.requiredDependencies.size)
        assertEquals("forge", mod.requiredDependencies[0].modId)
        assertEquals(1, mod.optionalDependencies.size)
        assertEquals("jei", mod.optionalDependencies[0].modId)
    }

    @Test
    fun testMalformedTomlAndJsonSafety() {
        // Malformed TOML
        val badToml = "[[mods\nnot valid toml"
        val tomlRes = ModDependencyValidator.parseForgeToml(badToml)
        assertTrue("Malformed TOML must return empty list without crashing", tomlRes.isEmpty())

        // Malformed JSON
        val badJson = "{ \"modid\": \"broken\""
        val jsonRes = ModDependencyValidator.parseLegacyForgeMetadata(badJson)
        assertTrue("Malformed JSON must return empty list without crashing", jsonRes.isEmpty())
    }

    // ==========================================
    // Phase 2.1: Transitional NeoForge, Manifest Resolution & Metadata Extraction Tests
    // ==========================================
    @Test
    fun testTransitionalNeoForgeClassificationInModsToml() {
        // Transitional NeoForge mods (1.20.1 - 1.20.4) store metadata in META-INF/mods.toml
        // but declare dependencies on neoforge, and use type="required" or type="optional".
        val toml = """
            modLoader="javafml"
            loaderVersion="[2,)"
            license="The Unlicense"

            [[mods]]
            modId="appleskin"
            version="${'$'}{file.jarVersion}"
            displayName="AppleSkin"
            description="Adds various food-related HUD improvements"

            [[dependencies.appleskin]]
                modId="neoforge"
                type="required"
                versionRange="[20.4,)"
                ordering="NONE"
                side="CLIENT"

            [[dependencies.appleskin]]
                modId="jei"
                type="optional"
                versionRange="[15.0,)"
                ordering="AFTER"
                side="CLIENT"
        """.trimIndent()

        val parsed = ModDependencyValidator.parseForgeToml(toml, "mods.toml", "forge")
        assertEquals(1, parsed.size)
        val mod = parsed[0]
        assertEquals("appleskin", mod.modId)
        assertEquals("AppleSkin", mod.name)
        // Must be dynamically classified as neoforge, not forge
        assertEquals("neoforge", mod.loaderType)
        assertEquals("mods.toml", mod.sourceFormat)

        // Verify type="required" vs type="optional"
        val neoforgeDep = mod.requiredDependencies.find { it.modId == "neoforge" }
        assertNotNull("neoforge must be a required dependency", neoforgeDep)
        assertTrue(neoforgeDep!!.mandatory)
        assertEquals("[20.4,)", neoforgeDep.versionRange)
        assertEquals("NONE", neoforgeDep.ordering)

        val jeiDep = mod.optionalDependencies.find { it.modId == "jei" }
        assertNotNull("jei must be in optionalDependencies", jeiDep)
        assertFalse(jeiDep!!.mandatory)
        assertEquals("[15.0,)", jeiDep.versionRange)

        // Confirm ordering="NONE" is not converted to a conflict
        assertTrue("ordering=NONE must not be treated as a conflict", mod.conflictingDependencies.isEmpty())
    }

    @Test
    fun testManifestImplementationVersionResolution() {
        val tempJar = File.createTempFile("test_manifest_res", ".jar")
        try {
            val manifestContent = """
                Manifest-Version: 1.0
                Implementation-Title: AppleSkin
                Implementation-Version: 2.5.1+mc1.20.4
                Specification-Vendor: squeek
            """.trimIndent() + "\n"

            val tomlContent = """
                modLoader="javafml"
                loaderVersion="[2,)"

                [[mods]]
                modId="appleskin"
                version="${'$'}{file.jarVersion}"
                displayName="AppleSkin"

                [[dependencies.appleskin]]
                    modId="neoforge"
                    type="required"
                    versionRange="[20.4,)"
            """.trimIndent()

            ZipOutputStream(FileOutputStream(tempJar)).use { zos ->
                zos.putNextEntry(ZipEntry("META-INF/MANIFEST.MF"))
                zos.write(manifestContent.toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                zos.putNextEntry(ZipEntry("META-INF/mods.toml"))
                zos.write(tomlContent.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val result = ModDependencyValidator.extractMetadataDetails(tempJar)
            assertTrue("Expected Success, got: $result", result is MetadataExtractionResult.Success)
            val metas = (result as MetadataExtractionResult.Success).metadataList
            assertEquals(1, metas.size)
            val meta = metas[0]
            assertEquals("appleskin", meta.modId)
            assertEquals("neoforge", meta.loaderType)
            assertEquals("2.5.1+mc1.20.4", meta.version)
            assertFalse("Resolved version must not be flagged as placeholder", meta.isPlaceholderVersion)
        } finally {
            tempJar.delete()
        }
    }

    @Test
    fun testUnresolvedVersionPlaceholderPreservedWhenManifestMissing() {
        val tempJar = File.createTempFile("test_unresolved_placeholder", ".jar")
        try {
            val tomlContent = """
                modLoader="javafml"
                loaderVersion="[47,)"

                [[mods]]
                modId="unresolved_mod"
                version="${'$'}{file.jarVersion}"
                displayName="Unresolved Mod"

                [[dependencies.unresolved_mod]]
                    modId="forge"
                    mandatory=true
                    versionRange="[47.0,)"
            """.trimIndent()

            ZipOutputStream(FileOutputStream(tempJar)).use { zos ->
                zos.putNextEntry(ZipEntry("META-INF/mods.toml"))
                zos.write(tomlContent.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            val result = ModDependencyValidator.extractMetadataDetails(tempJar)
            assertTrue(result is MetadataExtractionResult.Success)
            val meta = (result as MetadataExtractionResult.Success).metadataList[0]
            assertEquals("unresolved_mod", meta.modId)
            assertEquals("${'$'}{file.jarVersion}", meta.version)
            assertTrue("Unresolved placeholder must be flagged", meta.isPlaceholderVersion)
        } finally {
            tempJar.delete()
        }
    }

    @Test
    fun testMetadataExtractionResultDistinguishesMalformedVsNoMetadata() {
        val tempValidJar = File.createTempFile("valid_mod", ".jar")
        val tempEmptyJar = File.createTempFile("empty_archive", ".jar")
        val tempMalformedTomlJar = File.createTempFile("malformed_toml", ".jar")
        val tempMalformedJsonJar = File.createTempFile("malformed_json", ".jar")

        try {
            // 1. Valid archive
            createFakeFabricModJar(tempValidJar, "fabric_test", "Fabric Test", emptyMap())
            val validRes = ModDependencyValidator.extractMetadataDetails(tempValidJar)
            assertTrue(validRes is MetadataExtractionResult.Success)
            assertEquals("fabric_test", (validRes as MetadataExtractionResult.Success).metadataList[0].modId)

            // 2. Archive with NO mod metadata (e.g. regular zip with dummy class)
            ZipOutputStream(FileOutputStream(tempEmptyJar)).use { zos ->
                zos.putNextEntry(ZipEntry("com/example/TestClass.class"))
                zos.write(byteArrayOf(0xCA.toByte(), 0xFE.toByte(), 0xBA.toByte(), 0xBE.toByte()))
                zos.closeEntry()
            }
            val emptyRes = ModDependencyValidator.extractMetadataDetails(tempEmptyJar)
            assertEquals(MetadataExtractionResult.NoMetadataFound, emptyRes)

            // 3. Archive with malformed TOML
            ZipOutputStream(FileOutputStream(tempMalformedTomlJar)).use { zos ->
                zos.putNextEntry(ZipEntry("META-INF/mods.toml"))
                zos.write("[[mods] invalid syntax [[[ not valid toml".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            val malformedTomlRes = ModDependencyValidator.extractMetadataDetails(tempMalformedTomlJar)
            assertTrue(malformedTomlRes is MetadataExtractionResult.MalformedMetadata)
            val tomlError = malformedTomlRes as MetadataExtractionResult.MalformedMetadata
            assertEquals("META-INF/mods.toml", tomlError.entryName)
            assertTrue(tomlError.errorReason.isNotEmpty())

            // 4. Archive with malformed Fabric JSON
            ZipOutputStream(FileOutputStream(tempMalformedJsonJar)).use { zos ->
                zos.putNextEntry(ZipEntry("fabric.mod.json"))
                zos.write("{ id: broken json without quotes".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
            val malformedJsonRes = ModDependencyValidator.extractMetadataDetails(tempMalformedJsonJar)
            assertTrue(malformedJsonRes is MetadataExtractionResult.MalformedMetadata)
            val jsonError = malformedJsonRes as MetadataExtractionResult.MalformedMetadata
            assertEquals("fabric.mod.json", jsonError.entryName)
            assertTrue(jsonError.errorReason.isNotEmpty())
        } finally {
            tempValidJar.delete()
            tempEmptyJar.delete()
            tempMalformedTomlJar.delete()
            tempMalformedJsonJar.delete()
        }
    }

    // ==========================================
    // Stage 3: UI Diagnostic Badges & Validation Invariants
    // ==========================================
    @Test
    fun testValidationDetectsMalformedMetadataIssue() {
        val tempDir = createTempModsDir()
        try {
            // Mod A: Valid fabric mod
            val validMod = File(tempDir, "valid-mod.jar")
            createFakeFabricModJar(validMod, "valid_mod", "Valid Mod", emptyMap())

            // Mod B: Malformed TOML mod
            val badTomlMod = File(tempDir, "corrupted-toml.jar")
            ZipOutputStream(FileOutputStream(badTomlMod)).use { zos ->
                zos.putNextEntry(ZipEntry("META-INF/mods.toml"))
                zos.write("[[mods invalid toml syntax".toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }

            // Mod C: Plain archive without metadata (NoMetadataFound)
            val plainJar = File(tempDir, "plain-helper.jar")
            ZipOutputStream(FileOutputStream(plainJar)).use { zos ->
                zos.putNextEntry(ZipEntry("com/example/Helper.class"))
                zos.write(byteArrayOf(1, 2, 3))
                zos.closeEntry()
            }

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1")
            assertFalse("Validation should report issues when malformed mod exists", result.isValid)
            assertEquals(3, result.scannedModCount)

            val malformedIssue = result.issues.filterIsInstance<ModDependencyIssue.MalformedMetadata>().firstOrNull()
            assertNotNull("Must report MalformedMetadata issue", malformedIssue)
            assertEquals("corrupted-toml.jar", malformedIssue!!.modName)
            assertEquals("META-INF/mods.toml", malformedIssue.entryName)

            // Plain archive must NOT emit malformed issue
            val plainIssues = result.issues.filter { it.modName.contains("plain") }
            assertTrue("Plain archive with no metadata must not emit malformed issue", plainIssues.isEmpty())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testValidationConflictBadgeVsOrderingNoneInvariant() {
        val tempDir = createTempModsDir()
        try {
            // Mod A: Declares ordering=NONE towards Mod B (MUST NOT be treated as conflict)
            val modA = File(tempDir, "mod-a.jar")
            val tomlA = """
                modLoader="javafml"
                loaderVersion="[47,)"

                [[mods]]
                modId="mod_a"
                version="1.0.0"
                displayName="Mod A"

                [[dependencies.mod_a]]
                modId="mod_b"
                mandatory=false
                versionRange="[1.0,)"
                ordering="NONE"
            """.trimIndent()
            createFakeForgeModJar(modA, tomlA)

            // Mod B: Regular mod
            val modB = File(tempDir, "mod-b.jar")
            val tomlB = """
                modLoader="javafml"
                loaderVersion="[47,)"

                [[mods]]
                modId="mod_b"
                version="1.0.0"
                displayName="Mod B"
            """.trimIndent()
            createFakeForgeModJar(modB, tomlB)

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1")
            assertTrue("Ordering=NONE must not be treated as a conflict or issue", result.isValid)
            assertTrue("No conflicts should be reported", result.issues.none { it is ModDependencyIssue.Conflict })
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun testValidationExplicitIncompatibilityEmitsConflictIssue() {
        val tempDir = createTempModsDir()
        try {
            // Mod A: Declares incompatible = true with Mod B
            val modA = File(tempDir, "mod-a.jar")
            val tomlA = """
                modLoader="javafml"
                loaderVersion="[47,)"

                [[mods]]
                modId="mod_a"
                version="1.0.0"
                displayName="Mod A"

                [[dependencies.mod_a]]
                modId="mod_b"
                incompatible=true
            """.trimIndent()
            createFakeForgeModJar(modA, tomlA)

            // Mod B: Installed alongside Mod A
            val modB = File(tempDir, "mod-b.jar")
            val tomlB = """
                modLoader="javafml"
                loaderVersion="[47,)"

                [[mods]]
                modId="mod_b"
                version="1.0.0"
                displayName="Mod B"
            """.trimIndent()
            createFakeForgeModJar(modB, tomlB)

            val result = ModDependencyValidator.validateMods(tempDir, currentMinecraftVersion = "1.20.1")
            assertFalse("Incompatible mod installed must fail validation", result.isValid)
            val conflict = result.issues.filterIsInstance<ModDependencyIssue.Conflict>().firstOrNull()
            assertNotNull("Must emit Conflict issue", conflict)
            assertEquals("Mod A", conflict!!.modName)
            assertEquals("mod_b", conflict.conflictingModId)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    // ==========================================
    // Helper Methods
    // ==========================================
    private fun createTempModsDir(): File {
        return File.createTempFile("modula_test_mods", "").apply {
            delete()
            mkdirs()
        }
    }

    private fun createFakeFabricModJar(
        file: File,
        id: String,
        name: String,
        depends: Map<String, String>,
        provides: List<String> = emptyList(),
        breaks: List<String> = emptyList()
    ) {
        val dependsJson = depends.entries.joinToString(",") { "\"${it.key}\": \"${it.value}\"" }
        val providesJson = provides.joinToString(",") { "\"$it\"" }
        val breaksJson = breaks.joinToString(",") { "\"$it\": \"*\"" }
        val manifest = """
            {
              "schemaVersion": 1,
              "id": "$id",
              "version": "1.0.0",
              "name": "$name",
              "depends": { $dependsJson },
              "provides": [ $providesJson ],
              "breaks": { $breaksJson }
            }
        """.trimIndent()

        ZipOutputStream(FileOutputStream(file)).use { zos ->
            zos.putNextEntry(ZipEntry("fabric.mod.json"))
            zos.write(manifest.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }

    private fun createFakeForgeModJar(file: File, tomlContent: String) {
        ZipOutputStream(FileOutputStream(file)).use { zos ->
            zos.putNextEntry(ZipEntry("META-INF/mods.toml"))
            zos.write(tomlContent.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }
    }
}

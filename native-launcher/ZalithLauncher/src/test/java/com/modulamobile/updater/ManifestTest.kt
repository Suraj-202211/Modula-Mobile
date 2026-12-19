package com.modulamobile.updater

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class ManifestTest {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    // 1. Empty patches.json
    @Test
    fun testEmptyPatchesJson() {
        val emptyJson = """{"schemaVersion": 1, "patches": []}"""
        val parsed = json.decodeFromString<PatchIndex>(emptyJson)
        assertEquals(1, parsed.schemaVersion)
        assertTrue(parsed.patches.isEmpty())
    }

    // 2. First patch
    @Test
    fun testFirstPatch() {
        val singleJson = """
            {
              "schemaVersion": 1,
              "patches": [
                {
                  "fromVersionCode": 1,
                  "toVersionCode": 2,
                  "patchUrl": "https://example.com/p1_2.patch",
                  "patchSizeBytes": 1000,
                  "patchSha256": "shaP",
                  "sourceSha256": "sha1",
                  "targetSha256": "sha2"
                }
              ]
            }
        """.trimIndent()
        val parsed = json.decodeFromString<PatchIndex>(singleJson)
        assertEquals(1, parsed.patches.size)
        assertEquals(1, parsed.patches[0].fromVersionCode)
        assertEquals(2, parsed.patches[0].toVersionCode)
    }

    // 3. Multiple historical patches
    @Test
    fun testMultipleHistoricalPatches() {
        val multiJson = """
            {
              "schemaVersion": 1,
              "patches": [
                {
                  "fromVersionCode": 1,
                  "toVersionCode": 2,
                  "patchUrl": "https://example.com/p1_2.patch",
                  "patchSizeBytes": 1000,
                  "patchSha256": "shaP1",
                  "sourceSha256": "sha1",
                  "targetSha256": "sha2"
                },
                {
                  "fromVersionCode": 2,
                  "toVersionCode": 3,
                  "patchUrl": "https://example.com/p2_3.patch",
                  "patchSizeBytes": 2000,
                  "patchSha256": "shaP2",
                  "sourceSha256": "sha2",
                  "targetSha256": "sha3"
                }
              ]
            }
        """.trimIndent()
        val parsed = json.decodeFromString<PatchIndex>(multiJson)
        assertEquals(2, parsed.patches.size)
    }

    // 4. Duplicate edge deduplication simulation
    @Test
    fun testDuplicateEdgeDeduplication() {
        val rawEdges = listOf(
            PatchEntry(1, 2, "https://ex.com/p1.patch", 500, "sha1", "src1", "tgt1"),
            PatchEntry(1, 2, "https://ex.com/p1_new.patch", 400, "sha2", "src1", "tgt1") // updated edge
        )
        // Deduplicate by fromVersionCode + toVersionCode keeping latest/cheapest
        val deduplicated = mutableMapOf<Pair<Long, Long>, PatchEntry>()
        for (e in rawEdges) {
            deduplicated[Pair(e.fromVersionCode, e.toVersionCode)] = e
        }
        assertEquals(1, deduplicated.size)
        assertEquals(400L, deduplicated[Pair(1L, 2L)]!!.patchSizeBytes)
    }

    // 5. Corrupt metadata handled safely
    @Test
    fun testCorruptMetadataHandledSafely() {
        val corruptJson = "{ invalid json content }"
        val result = try {
            json.decodeFromString<PatchIndex>(corruptJson)
        } catch (_: Exception) {
            null
        }
        assertNull("Corrupt metadata must result in null without unhandled crash", result)
    }

    // 6. Missing optional fields
    @Test
    fun testMissingFieldsDefaultSafely() {
        val minimalJson = """
            {
              "patches": []
            }
        """.trimIndent()
        val parsed = json.decodeFromString<PatchIndex>(minimalJson)
        assertEquals("schemaVersion must default to 1", 1, parsed.schemaVersion)
        assertTrue(parsed.patches.isEmpty())
    }

    // 7. Deterministic ordering
    @Test
    fun testDeterministicOrdering() {
        val list = listOf(
            PatchEntry(5, 10, "url", 100, "sha", "s", "t"),
            PatchEntry(1, 2, "url", 100, "sha", "s", "t"),
            PatchEntry(2, 5, "url", 100, "sha", "s", "t")
        )
        val sorted = list.sortedWith(compareBy({ it.toVersionCode }, { it.fromVersionCode }))
        assertEquals(2L, sorted[0].toVersionCode)
        assertEquals(5L, sorted[1].toVersionCode)
        assertEquals(10L, sorted[2].toVersionCode)
    }
}

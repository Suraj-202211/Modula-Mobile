package com.modulamobile.updater

import org.junit.Assert.*
import org.junit.Test

class PatchGraphTest {

    private fun edge(
        from: Long,
        to: Long,
        size: Long,
        srcSha: String = "sha_v$from",
        tgtSha: String = "sha_v$to",
        url: String = "https://example.com/patch_${from}_to_${to}.patch",
        patchSha: String = "patch_sha_${from}_to_${to}"
    ) = PatchEntry(
        fromVersionCode = from,
        toVersionCode = to,
        patchUrl = url,
        patchSizeBytes = size,
        patchSha256 = patchSha,
        sourceSha256 = srcSha,
        targetSha256 = tgtSha
    )

    // 1. Direct v22 -> v23
    @Test
    fun testDirect_v22_to_v23() {
        val patches = listOf(edge(22, 23, 10_000_000))
        val result = PatchGraph.findBestPath(22, 23, "sha_v22", "sha_v23", patches)
        assertNotNull(result)
        assertEquals(1, result!!.path.size)
        assertEquals(10_000_000L, result.totalBytes)
        assertEquals(22L, result.path[0].fromVersionCode)
        assertEquals(23L, result.path[0].toVersionCode)
    }

    // 2. v21 -> v22 -> v23
    @Test
    fun testTwoHop_v21_to_v22_to_v23() {
        val patches = listOf(
            edge(21, 22, 5_000_000),
            edge(22, 23, 6_000_000)
        )
        val result = PatchGraph.findBestPath(21, 23, "sha_v21", "sha_v23", patches)
        assertNotNull(result)
        assertEquals(2, result!!.path.size)
        assertEquals(11_000_000L, result.totalBytes)
    }

    // 3. v0 -> v1 -> ... -> v50
    @Test
    fun testChain_v0_to_v50() {
        val patches = (0L until 50L).map { i ->
            edge(i, i + 1, 100_000)
        }
        val result = PatchGraph.findBestPath(0, 50, "sha_v0", "sha_v50", patches)
        assertNotNull(result)
        assertEquals(50, result!!.path.size)
        assertEquals(5_000_000L, result.totalBytes)
    }

    // 4. Long chain with no artificial limit (100 hops)
    @Test
    fun testLongChainNoArtificialLimit_100_hops() {
        val patches = (1L..100L).map { i ->
            edge(i, i + 1, 50_000)
        }
        val result = PatchGraph.findBestPath(1, 101, "sha_v1", "sha_v101", patches)
        assertNotNull(result)
        assertEquals(100, result!!.path.size)
        assertEquals(5_000_000L, result.totalBytes)
    }

    // 5. Cheaper multi-hop vs expensive direct
    @Test
    fun testCheaperMultiHopVsExpensiveDirect() {
        val patches = listOf(
            edge(1, 5, 50_000_000), // expensive direct 50MB
            edge(1, 2, 5_000_000),  // 5MB
            edge(2, 5, 6_000_000)   // 6MB -> total 11MB
        )
        val result = PatchGraph.findBestPath(1, 5, "sha_v1", "sha_v5", patches)
        assertNotNull(result)
        assertEquals(2, result!!.path.size)
        assertEquals(11_000_000L, result.totalBytes)
        assertEquals(1L, result.path[0].fromVersionCode)
        assertEquals(2L, result.path[0].toVersionCode)
        assertEquals(2L, result.path[1].fromVersionCode)
        assertEquals(5L, result.path[1].toVersionCode)
    }

    // 6. Equal-size paths choose fewer hops
    @Test
    fun testEqualSizePathsChooseFewerHops() {
        val patches = listOf(
            edge(1, 2, 5_000_000),
            edge(2, 3, 5_000_000), // 2 hops = 10MB
            edge(1, 3, 10_000_000) // 1 hop = 10MB
        )
        val result = PatchGraph.findBestPath(1, 3, "sha_v1", "sha_v3", patches)
        assertNotNull(result)
        assertEquals(10_000_000L, result!!.totalBytes)
        assertEquals("Tie breaker must pick fewer hops", 1, result.path.size)
        assertEquals(1L, result.path[0].fromVersionCode)
        assertEquals(3L, result.path[0].toVersionCode)
    }

    // 7. Missing edge (path impossible)
    @Test
    fun testMissingEdgeReturnsNull() {
        val patches = listOf(
            edge(1, 2, 5_000_000),
            edge(3, 4, 5_000_000) // gap: no edge 2 -> 3
        )
        val result = PatchGraph.findBestPath(1, 4, "sha_v1", "sha_v4", patches)
        assertNull(result)
    }

    // 8. Source SHA mismatch
    @Test
    fun testSourceShaMismatchRejected() {
        val patches = listOf(
            edge(1, 2, 5_000_000, srcSha = "sha_v1_wrong", tgtSha = "sha_v2")
        )
        val result = PatchGraph.findBestPath(1, 2, "sha_v1_installed", "sha_v2", patches)
        assertNull(result)
    }

    // 9. Intermediate SHA mismatch
    @Test
    fun testIntermediateShaMismatchRejected() {
        val patches = listOf(
            edge(1, 2, 5_000_000, srcSha = "sha_v1", tgtSha = "sha_v2_alpha"),
            edge(2, 3, 5_000_000, srcSha = "sha_v2_beta", tgtSha = "sha_v3") // mismatch!
        )
        val result = PatchGraph.findBestPath(1, 3, "sha_v1", "sha_v3", patches)
        assertNull(result)
    }

    // 10. Target SHA mismatch
    @Test
    fun testTargetShaMismatchRejected() {
        val patches = listOf(
            edge(1, 2, 5_000_000, srcSha = "sha_v1", tgtSha = "sha_v2_different")
        )
        val result = PatchGraph.findBestPath(1, 2, "sha_v1", "sha_v2_expected", patches)
        assertNull(result)
    }

    // 11. Chain >= full APK -> selectPayload chooses FullApk
    @Test
    fun testChainLargerThanFullApkSelectsFull() {
        val patches = listOf(
            edge(1, 2, 120_000_000)
        )
        val payload = PatchGraph.selectPayload(
            installedVersionCode = 1,
            targetVersionCode = 2,
            installedApkSha = "sha_v1",
            targetApkSha = "sha_v2",
            patches = patches,
            fullApkUrl = "https://example.com/ModulaMobile.apk",
            fullApkSizeBytes = 100_000_000L, // 100MB < 120MB
            fullApkSha256 = "sha_v2"
        )
        assertTrue(payload is DownloadPayload.FullApk)
        assertEquals(100_000_000L, payload.sizeBytes)
    }

    // 12. Chain < full APK -> selectPayload chooses Patch or PatchChain
    @Test
    fun testChainSmallerThanFullApkSelectsPatch() {
        val patches = listOf(
            edge(1, 2, 10_000_000)
        )
        val payload = PatchGraph.selectPayload(
            installedVersionCode = 1,
            targetVersionCode = 2,
            installedApkSha = "sha_v1",
            targetApkSha = "sha_v2",
            patches = patches,
            fullApkUrl = "https://example.com/ModulaMobile.apk",
            fullApkSizeBytes = 100_000_000L,
            fullApkSha256 = "sha_v2"
        )
        assertTrue(payload is DownloadPayload.Patch)
        assertEquals(10_000_000L, payload.sizeBytes)
    }

    // 13. Non-consecutive versions
    @Test
    fun testNonConsecutiveVersions() {
        val patches = listOf(
            edge(10, 25, 4_000_000),
            edge(25, 40, 7_000_000)
        )
        val result = PatchGraph.findBestPath(10, 40, "sha_v10", "sha_v40", patches)
        assertNotNull(result)
        assertEquals(2, result!!.path.size)
        assertEquals(11_000_000L, result.totalBytes)
    }

    // 14. Duplicate edges between same versions
    @Test
    fun testDuplicateEdgesSelectsCheapest() {
        val patches = listOf(
            edge(1, 2, 8_000_000),
            edge(1, 2, 4_000_000), // cheaper duplicate
            edge(1, 2, 12_000_000)
        )
        val result = PatchGraph.findBestPath(1, 2, "sha_v1", "sha_v2", patches)
        assertNotNull(result)
        assertEquals(1, result!!.path.size)
        assertEquals(4_000_000L, result.totalBytes)
    }

    // 15. Multiple possible routes (Dijkstra picks shortest route)
    @Test
    fun testMultiplePossibleRoutes() {
        val patches = listOf(
            edge(1, 2, 10_000_000),
            edge(2, 4, 15_000_000), // Route 1: 1->2->4 = 25MB
            edge(1, 3, 5_000_000),
            edge(3, 4, 8_000_000),  // Route 2: 1->3->4 = 13MB (Winner!)
            edge(1, 4, 30_000_000)  // Route 3: 1->4 = 30MB
        )
        val result = PatchGraph.findBestPath(1, 4, "sha_v1", "sha_v4", patches)
        assertNotNull(result)
        assertEquals(13_000_000L, result!!.totalBytes)
        assertEquals(2, result.path.size)
        assertEquals(1L, result.path[0].fromVersionCode)
        assertEquals(3L, result.path[0].toVersionCode)
        assertEquals(3L, result.path[1].fromVersionCode)
        assertEquals(4L, result.path[1].toVersionCode)
    }

    // 16. Production route verification: v24 (1.0.24) -> v26 (1.0.26)
    @Test
    fun testProductionRoute_v24_to_v26() {
        val v24Sha = "A33BE8086CB4EB7C6A0D93D19DC21513716DF136A79FA3522AE2C6D95C84599C"
        val v26Sha = "2897BC9F1AA513B4BCA67B34CD30C847BCF3C54E2E346B76F03F172AC8DC2A86"
        val patch24to26Sha = "00A2E73A32852B387AE2FF3F3100DE5CA9FE887711ABC0F4B9DC944205FBC66A"
        val patch24to26Size = 5_070_697L
        val fullApkSize = 229_304_609L

        val patches = listOf(
            edge(
                from = 24,
                to = 26,
                size = patch24to26Size,
                srcSha = v24Sha,
                tgtSha = v26Sha,
                url = "https://github.com/Suraj-202211/Modula-Mobile/releases/download/v1.0.26/patch-1.0.24-to-1.0.26.patch",
                patchSha = patch24to26Sha
            )
        )

        val result = PatchGraph.findBestPath(24, 26, v24Sha, v26Sha, patches)
        assertNotNull(result)
        assertEquals(1, result!!.path.size)
        assertEquals(patch24to26Size, result.totalBytes)
        assertEquals(24L, result.path[0].fromVersionCode)
        assertEquals(26L, result.path[0].toVersionCode)

        val payload = PatchGraph.selectPayload(
            installedVersionCode = 24,
            targetVersionCode = 26,
            installedApkSha = v24Sha,
            targetApkSha = v26Sha,
            patches = patches,
            fullApkUrl = "https://github.com/Suraj-202211/Modula-Mobile/releases/download/v1.0.26/ModulaMobile.apk",
            fullApkSizeBytes = fullApkSize,
            fullApkSha256 = v26Sha
        )

        assertTrue("Payload must be direct Patch", payload is DownloadPayload.Patch)
        val patchPayload = payload as DownloadPayload.Patch
        assertEquals(patch24to26Size, patchPayload.sizeBytes)
        assertEquals(patch24to26Sha, patchPayload.sha256)
        assertEquals(24L, patchPayload.sourceVersionCode)
        assertEquals(26L, patchPayload.targetVersionCode)
    }
}


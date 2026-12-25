package local.salt.netease.metadata

import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test

class HostArtworkPipelineTest {
    private val fixture = "https://p1.music.126.net/fixture.png"
    private val payload = byteArrayOf(1, 2, 3)

    @Test fun sparseMetadataFetchesExactDetailAndThenAuthorizedArtwork() = runTest {
        var detailCalls = 0
        var fetchCalls = 0
        val result = resolveAuthorizedArtwork(null, { true },
            detail = { detailCalls++; fixture },
            fetch = { uri ->
                fetchCalls++
                assertEquals(fixture, uri.toString())
                ArtworkResult(payload, ArtworkOutcome.READY)
            })
        assertArrayEquals(payload, result.bytes)
        assertEquals(1, detailCalls)
        assertEquals(1, fetchCalls)
    }

    @Test fun deniedArtworkNeverFallsBackToAnotherUrl() = runTest {
        var details = 0
        var fetches = 0
        val result = resolveAuthorizedArtwork(fixture, { true },
            detail = { details++; "https://p2.music.126.net/fallback.png" },
            fetch = { fetches++; ArtworkResult.failed(ArtworkOutcome.ACCESS_DENIED) })
        assertEquals(ArtworkOutcome.ACCESS_DENIED, result.outcome)
        assertEquals(0, details)
        assertEquals(1, fetches)
    }

    @Test fun invalidAndStaleMetadataNeverReachesArtworkNetwork() = runTest {
        var fetches = 0
        val invalid = resolveAuthorizedArtwork("https://example.invalid/unapproved.png", { true },
            detail = { "https://p1.music.126.net.evil.invalid/copy.png" },
            fetch = { fetches++; ArtworkResult(payload, ArtworkOutcome.READY) })
        assertEquals(ArtworkOutcome.UNAPPROVED_URI, invalid.outcome)
        var current = true
        val stale = resolveAuthorizedArtwork(null, { current },
            detail = { current = false; fixture },
            fetch = { fetches++; ArtworkResult(payload, ArtworkOutcome.READY) })
        assertEquals(ArtworkOutcome.STALE, stale.outcome)
        assertEquals(0, fetches)
    }

    @Test fun staleResultIsNotDeliveredEvenAfterArtFetch() = runTest {
        var current = true
        val result = resolveAuthorizedArtwork(fixture, { current },
            detail = { error("unexpected fallback") },
            fetch = { current = false; ArtworkResult(payload, ArtworkOutcome.READY) })
        assertNull(result.bytes)
        assertEquals(ArtworkOutcome.STALE, result.outcome)
    }

    @Test fun adaptiveEncodingFitsExistingBinderLimitWithoutDroppingLargeCover() {
        val calls = mutableListOf<Pair<Int, Int>>()
        val chosen = fitArtworkPayload(768, HostMetadataBridge.MAX_ART_BYTES) { edge, quality ->
            calls += edge to quality
            // Synthetic high-entropy encode-size fixture: only smaller raster fits.
            ByteArray(if (edge >= 640) 240 * 1024 else 100 * 1024)
        }
        assertNotNull(chosen)
        assertEquals(100 * 1024, chosen?.size)
        assertEquals(768 to 80, calls.first())
        assertEquals(512 to 80, calls.last())
        assertTrue(calls.all { it.first <= 768 })
        assertNull(fitArtworkPayload(256, 16) { _, _ -> ByteArray(17) })
    }

    @Test fun alreadySmallCoverRetainsInitialResolutionAndQuality() {
        val calls = mutableListOf<Pair<Int, Int>>()
        val chosen = fitArtworkPayload(128, HostMetadataBridge.MAX_ART_BYTES) { edge, quality ->
            calls += edge to quality
            payload
        }
        assertArrayEquals(payload, chosen)
        assertEquals(listOf(128 to 80), calls)
    }
}

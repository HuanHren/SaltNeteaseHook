package local.salt.netease.metadata

import android.os.Bundle
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import local.salt.netease.diagnostics.PlaybackDiagnostics
import local.salt.netease.model.Song
import local.salt.netease.ncmapi.NeteaseClient
import local.salt.netease.ncmapi.session.InMemorySessionStore
import local.salt.netease.ncmapi.session.StoredSession
import local.salt.netease.playback.PlaybackRequest
import local.salt.netease.playback.QueueEntry
import local.salt.netease.playback.QueueSnapshot
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class HostArtworkBridgeEntryTest {
    @Test fun providerEntryCoalescesSyntheticCoverAndNeverReusesPreviousQueue() = runBlocking {
        val client = NeteaseClient.create(sessionStore = InMemorySessionStore(StoredSession(
            accountId = 42, generation = 3, cookies = mapOf("MUSIC_U" to "synthetic-token"))))
        client.session.initialize()
        HostMetadataBridge.initialize(client)
        val pool = Executors.newFixedThreadPool(2)
        val began = CountDownLatch(1)
        val finish = CountDownLatch(1)
        try {
            val snapshot = fixtureQueue()
            HostMetadataBridge.stage(snapshot)
            val extras = fixtureRequest(snapshot)
            val fetchCount = AtomicInteger()
            val payload = byteArrayOf(10, 11, 12)
            val fetch: (java.net.URI) -> ArtworkResult = {
                fetchCount.incrementAndGet()
                began.countDown()
                check(finish.await(5, TimeUnit.SECONDS))
                ArtworkResult(payload, ArtworkOutcome.READY)
            }
            val first = pool.submit(Callable { HostMetadataBridge.read(extras, fetch)?.getByteArray("bytes") })
            assertTrue(began.await(5, TimeUnit.SECONDS))
            val second = pool.submit(Callable { HostMetadataBridge.read(extras, fetch)?.getByteArray("bytes") })
            finish.countDown()
            assertArrayEquals(payload, first.get(5, TimeUnit.SECONDS))
            assertArrayEquals(payload, second.get(5, TimeUnit.SECONDS))
            assertEquals(1, fetchCount.get())

            val replacement = fixtureQueue()
            HostMetadataBridge.stage(replacement)
            assertNull(pool.submit(Callable { HostMetadataBridge.read(extras, fetch) }).get(5, TimeUnit.SECONDS))
            assertEquals(1, fetchCount.get())
            client.session.clearLocal()
            assertNull(pool.submit(Callable {
                HostMetadataBridge.read(fixtureRequest(replacement), fetch)
            }).get(5, TimeUnit.SECONDS))
            assertEquals(1, fetchCount.get())
        } finally {
            finish.countDown()
            HostMetadataBridge.clear()
            pool.shutdownNow()
            client.close()
        }
    }

    @Test fun providerWaitIsBoundedAndExceptionalWorkerDoesNotStrandFlight() = runBlocking {
        val client = NeteaseClient.create(sessionStore = InMemorySessionStore(StoredSession(
            accountId = 42, generation = 3, cookies = mapOf("MUSIC_U" to "synthetic-token"))))
        client.session.initialize()
        HostMetadataBridge.initialize(client)
        val pool = Executors.newSingleThreadExecutor()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        try {
            val snapshot = fixtureQueue()
            HostMetadataBridge.stage(snapshot)
            val extras = fixtureRequest(snapshot)
            val read = pool.submit(Callable {
                HostMetadataBridge.read(extras) {
                    entered.countDown()
                    check(release.await(8, TimeUnit.SECONDS))
                    ArtworkResult(byteArrayOf(1), ArtworkOutcome.READY)
                }
            })
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            // Worker is intentionally blocked, but the provider request returns without it.
            assertNull(read.get(HostMetadataBridge.MAX_ART_WAIT_MS + 2000L, TimeUnit.MILLISECONDS))
            HostMetadataBridge.clear()
            release.countDown()
            val replacement = fixtureQueue()
            HostMetadataBridge.stage(replacement)
            val bad = fixtureRequest(replacement)
            assertNull(pool.submit(Callable {
                HostMetadataBridge.read(bad) { throw AssertionError("synthetic worker error") }
            }).get(HostMetadataBridge.MAX_ART_WAIT_MS + 2000L, TimeUnit.MILLISECONDS))
            var secondCalls = 0
            assertNull(pool.submit(Callable {
                HostMetadataBridge.read(bad) {
                    secondCalls++
                    ArtworkResult(byteArrayOf(2), ArtworkOutcome.READY)
                }
            }).get(2, TimeUnit.SECONDS))
            assertEquals(0, secondCalls) // Completed failed flight, cooldown applies.
            assertTrue(PlaybackDiagnostics.report().contains("artwork=COOLDOWN"))
        } finally {
            release.countDown()
            HostMetadataBridge.clear()
            pool.shutdownNow()
            client.close()
        }
    }

    @Test fun nextEntryBeforeReceiptIsRejectedAndOnlyCurrentEntryCanReadAfterAdvance() = runBlocking {
        val client = NeteaseClient.create(sessionStore = InMemorySessionStore(StoredSession(
            accountId = 42, generation = 3, cookies = mapOf("MUSIC_U" to "synthetic-token"))))
        client.session.initialize()
        HostMetadataBridge.initialize(client)
        PlaybackDiagnostics.clearForTests()
        val pool = Executors.newSingleThreadExecutor()
        try {
            val snapshot = fixtureQueue(2)
            HostMetadataBridge.stage(snapshot)
            val old = fixtureRequest(snapshot, 0)
            val next = fixtureRequest(snapshot, 1)
            val fetched = AtomicInteger()
            val transport: (java.net.URI) -> ArtworkResult = {
                fetched.incrementAndGet()
                ArtworkResult(byteArrayOf(7), ArtworkOutcome.READY)
            }
            fun read(extras: Bundle) = pool.submit(Callable {
                HostMetadataBridge.read(extras, transport)?.getByteArray("bytes")
            }).get(5, TimeUnit.SECONDS)

            assertNull(read(next))
            assertEquals(0, fetched.get())
            assertTrue(PlaybackDiagnostics.report().contains("artwork=ENTRY_NOT_CURRENT"))
            val forged = Bundle(next).apply { putString("audioUri", "content://other/private") }
            assertNull(read(forged))
            assertTrue(PlaybackDiagnostics.report().contains("artwork=SESSION_OR_REQUEST_MISMATCH"))

            HostMetadataBridge.advance(snapshot.requestId, snapshot.queueId, snapshot.entries[1].entryId)
            assertArrayEquals(byteArrayOf(7), read(next))
            assertArrayEquals(byteArrayOf(7), read(next))
            assertNull(read(old))
            assertEquals(1, fetched.get())
            assertTrue(PlaybackDiagnostics.report().contains("artwork=CACHE_HIT"))
            assertFalse(PlaybackDiagnostics.report().contains("content://"))
            assertFalse(PlaybackDiagnostics.report().contains("synthetic-token"))
        } finally {
            HostMetadataBridge.clear()
            pool.shutdownNow()
            client.close()
        }
    }

    @Test fun timedOutArtworkWarmsOnlySameCurrentEntryAndDoesNotFetchTwice() = runBlocking {
        val client = NeteaseClient.create(sessionStore = InMemorySessionStore(StoredSession(
            accountId = 42, generation = 3, cookies = mapOf("MUSIC_U" to "synthetic-token"))))
        client.session.initialize()
        HostMetadataBridge.initialize(client)
        PlaybackDiagnostics.clearForTests()
        val pool = Executors.newSingleThreadExecutor()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val fetches = AtomicInteger()
        try {
            val snapshot = fixtureQueue()
            HostMetadataBridge.stage(snapshot)
            val extras = fixtureRequest(snapshot)
            val transport: (java.net.URI) -> ArtworkResult = {
                fetches.incrementAndGet()
                entered.countDown()
                check(release.await(8, TimeUnit.SECONDS))
                ArtworkResult(byteArrayOf(42), ArtworkOutcome.READY)
            }
            val first = pool.submit(Callable { HostMetadataBridge.read(extras, transport) })
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            assertNull(first.get(HostMetadataBridge.MAX_ART_WAIT_MS + 2000, TimeUnit.MILLISECONDS))
            assertTrue(PlaybackDiagnostics.report().contains("artwork=WAIT_TIMEOUT"))
            release.countDown()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (!PlaybackDiagnostics.report().contains("artwork=LATE_READY") &&
                System.nanoTime() < deadline) Thread.sleep(10)
            assertTrue(PlaybackDiagnostics.report().contains("artwork=LATE_READY"))

            val cached = pool.submit(Callable {
                HostMetadataBridge.read(extras, transport)?.getByteArray("bytes")
            }).get(5, TimeUnit.SECONDS)
            assertArrayEquals(byteArrayOf(42), cached)
            assertEquals(1, fetches.get())
            assertTrue(PlaybackDiagnostics.report().contains("artwork=CACHE_HIT"))
        } finally {
            release.countDown()
            HostMetadataBridge.clear()
            pool.shutdownNow()
            client.close()
        }
    }

    private fun fixtureQueue(count: Int = 1): QueueSnapshot {
        val songs = (0 until count).map { i ->
            Song(90L + i, "Fixture", "Fixture", "Fixture", "https://p1.music.126.net/fixture.png",
                3000, 0, true)
        }
        val request = PlaybackRequest.create(songs, 0, 3, "fixture")
        val entries = request.entries.mapIndexed { index, item ->
            QueueEntry.resolved(item.entryId, songs[index],
                "content://local.salt.netease.audio/audio/${songs[index].id}/synthetic", 100, null)
        }
        return QueueSnapshot.prepare(request, entries)
    }

    private fun fixtureRequest(queue: QueueSnapshot, index: Int = 0) = Bundle().apply {
        putString("kind", "art")
        putString("entryId", queue.entries[index].entryId)
        putString("audioUri", queue.entries[index].audioUri)
        putString("requestId", queue.requestId)
        putString("queueId", queue.queueId)
        putLong("epoch", queue.sessionEpoch)
    }
}

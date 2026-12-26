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
            HostMetadataBridge.stage(snapshot, null)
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
            HostMetadataBridge.stage(replacement, null)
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
            HostMetadataBridge.stage(snapshot, null)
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
            HostMetadataBridge.stage(replacement, null)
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
            HostMetadataBridge.stage(snapshot, null)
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
            HostMetadataBridge.stage(snapshot, null)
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

    @Test fun stageAndAdvancePrewarmOnlyCurrentAndReadUsesSameFlight() = runBlocking {
        val client = NeteaseClient.create(sessionStore = InMemorySessionStore(StoredSession(
            accountId = 42, generation = 3, cookies = mapOf("MUSIC_U" to "synthetic-token"))))
        client.session.initialize()
        HostMetadataBridge.initialize(client)
        val pool = Executors.newSingleThreadExecutor()
        val startedFirst = CountDownLatch(1)
        val startedSecond = CountDownLatch(1)
        val releaseFirst = CountDownLatch(1)
        val releaseSecond = CountDownLatch(1)
        val fetched = AtomicInteger()
        try {
            val snapshot = fixtureQueue(2)
            val transport: (java.net.URI) -> ArtworkResult = { uri ->
                fetched.incrementAndGet()
                when (uri.path) {
                    "/fixture0.png" -> {
                        startedFirst.countDown()
                        check(releaseFirst.await(5, TimeUnit.SECONDS))
                        ArtworkResult(byteArrayOf(10), ArtworkOutcome.READY)
                    }
                    "/fixture1.png" -> {
                        startedSecond.countDown()
                        check(releaseSecond.await(5, TimeUnit.SECONDS))
                        ArtworkResult(byteArrayOf(20), ArtworkOutcome.READY)
                    }
                    else -> error("unexpected synthetic image")
                }
            }
            HostMetadataBridge.stage(snapshot, transport)
            assertTrue(startedFirst.await(5, TimeUnit.SECONDS))
            assertEquals(1, fetched.get())
            assertEquals(1L, startedSecond.count) // No next song prefetch.
            HostMetadataBridge.stage(snapshot, transport) // Idempotent same active queue.
            val first = pool.submit(Callable { HostMetadataBridge.read(fixtureRequest(snapshot, 0), transport)?.getByteArray("bytes") })
            releaseFirst.countDown()
            assertArrayEquals(byteArrayOf(10), first.get(5, TimeUnit.SECONDS))
            assertEquals(1, fetched.get())

            HostMetadataBridge.advance(snapshot.requestId, snapshot.queueId, snapshot.entries[1].entryId)
            assertTrue(startedSecond.await(5, TimeUnit.SECONDS)) // No read triggered this.
            HostMetadataBridge.advance(snapshot.requestId, snapshot.queueId, snapshot.entries[1].entryId)
            releaseSecond.countDown()
            val second = pool.submit(Callable { HostMetadataBridge.read(fixtureRequest(snapshot, 1), transport)?.getByteArray("bytes") })
            assertArrayEquals(byteArrayOf(20), second.get(5, TimeUnit.SECONDS))
            val cache = pool.submit(Callable { HostMetadataBridge.read(fixtureRequest(snapshot, 1), transport)?.getByteArray("bytes") })
            assertArrayEquals(byteArrayOf(20), cache.get(5, TimeUnit.SECONDS))
            assertEquals(2, fetched.get())
        } finally {
            releaseFirst.countDown()
            releaseSecond.countDown()
            HostMetadataBridge.clear()
            pool.shutdownNow()
            client.close()
        }
    }

    @Test fun oldRunningPrewarmCannotPublishOnSwitchOrAfterLogout() = runBlocking {
        val client = NeteaseClient.create(sessionStore = InMemorySessionStore(StoredSession(
            accountId = 42, generation = 3, cookies = mapOf("MUSIC_U" to "synthetic-token"))))
        client.session.initialize()
        HostMetadataBridge.initialize(client)
        val pool = Executors.newSingleThreadExecutor()
        val oldStarted = CountDownLatch(1)
        val oldFinish = CountDownLatch(1)
        val newStarted = CountDownLatch(1)
        val newFinish = CountDownLatch(1)
        val oldFinished = CountDownLatch(1)
        val newFinished = CountDownLatch(1)
        val fetches = AtomicInteger()
        // Deliberately ignore cancellation inside synthetic transport to prove
        // cache commit checks protect even sockets that cannot interrupt promptly.
        fun waitUninterruptibly(latch: CountDownLatch) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(6)
            while (latch.count != 0L && System.nanoTime() < deadline) {
                try { latch.await(20, TimeUnit.MILLISECONDS) } catch (_: InterruptedException) {}
            }
            check(latch.count == 0L)
        }
        try {
            val snapshot = fixtureQueue(2)
            val transport: (java.net.URI) -> ArtworkResult = { uri ->
                fetches.incrementAndGet()
                if (uri.path == "/fixture0.png") {
                    oldStarted.countDown()
                    waitUninterruptibly(oldFinish)
                    oldFinished.countDown()
                    ArtworkResult(byteArrayOf(10), ArtworkOutcome.READY)
                } else {
                    newStarted.countDown()
                    waitUninterruptibly(newFinish)
                    newFinished.countDown()
                    ArtworkResult(byteArrayOf(20), ArtworkOutcome.READY)
                }
            }
            HostMetadataBridge.stage(snapshot, transport)
            assertTrue(oldStarted.await(5, TimeUnit.SECONDS))
            HostMetadataBridge.advance(snapshot.requestId, snapshot.queueId, snapshot.entries[1].entryId)
            assertTrue(newStarted.await(5, TimeUnit.SECONDS))
            oldFinish.countDown()
            assertTrue(oldFinished.await(5, TimeUnit.SECONDS))
            assertNull(pool.submit(Callable { HostMetadataBridge.read(fixtureRequest(snapshot, 0), transport) }).get(5, TimeUnit.SECONDS))
            client.session.clearLocal()
            HostMetadataBridge.clear()
            newFinish.countDown()
            assertTrue(newFinished.await(5, TimeUnit.SECONDS))
            assertNull(pool.submit(Callable { HostMetadataBridge.read(fixtureRequest(snapshot, 1), transport) }).get(5, TimeUnit.SECONDS))
            assertEquals(2, fetches.get())
        } finally {
            oldFinish.countDown()
            newFinish.countDown()
            HostMetadataBridge.clear()
            pool.shutdownNow()
            client.close()
        }
    }

    @Test fun coverReadBeforeReceiptWaitsForTheMatchingEntry() = race("advance")
    @Test fun delayedCoverRejectsAnInterveningDifferentEntry() = race("skip")
    @Test fun delayedCoverIsRevokedWithItsQueue() = race("revoke")
    @Test fun delayedCoverRejectsAccountChange() = race("logout")

    private fun race(action: String) = runBlocking {
        val client = NeteaseClient.create(sessionStore = InMemorySessionStore(StoredSession(
            accountId = 42, generation = 3, cookies = mapOf("MUSIC_U" to "synthetic-token"))))
        val pool = Executors.newSingleThreadExecutor()
        try {
            client.session.initialize()
            HostMetadataBridge.initialize(client)
            val queue = fixtureQueue(3)
            HostMetadataBridge.stage(queue, null)
            val requests = AtomicInteger()
            val started = CountDownLatch(1)
            val pending = pool.submit(Callable {
                val extras = fixtureRequest(queue, 1)
                started.countDown()
                HostMetadataBridge.read(extras) { uri ->
                    requests.incrementAndGet()
                    check(uri.path == "/fixture1.png")
                    ArtworkResult(byteArrayOf(42), ArtworkOutcome.READY)
                }?.getByteArray("bytes")
            })
            assertTrue(started.await(3, TimeUnit.SECONDS))
            assertThrows(java.util.concurrent.TimeoutException::class.java) { pending.get(150, TimeUnit.MILLISECONDS) }
            assertEquals(0, requests.get())
            fun confirm(i: Int) = HostMetadataBridge.advance(queue.requestId, queue.queueId, queue.entries[i].entryId)
            when (action) {
                "advance" -> confirm(1)
                "skip" -> { confirm(2); confirm(1) }
                "revoke" -> { HostMetadataBridge.clear(); HostMetadataBridge.stage(queue, null); confirm(1) }
                "logout" -> { client.session.clearLocal(); confirm(1) }
            }
            val result = pending.get(2, TimeUnit.SECONDS)
            if (action == "advance") assertArrayEquals(byteArrayOf(42), result) else assertNull(result)
            assertEquals(if (action == "advance") 1 else 0, requests.get())
        } finally {
            HostMetadataBridge.clear()
            pool.shutdownNow()
            client.close()
        }
    }

    private fun fixtureQueue(count: Int = 1): QueueSnapshot {
        val songs = (0 until count).map { i ->
            Song(90L + i, "Fixture", "Fixture", "Fixture", "https://p1.music.126.net/fixture$i.png",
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

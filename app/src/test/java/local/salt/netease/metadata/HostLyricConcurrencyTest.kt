package local.salt.netease.metadata

import android.os.Bundle
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import local.salt.netease.model.Song
import local.salt.netease.ncmapi.NeteaseClient
import local.salt.netease.ncmapi.session.InMemorySessionStore
import local.salt.netease.ncmapi.session.StoredSession
import local.salt.netease.ncmapi.transport.TransportConfig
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
class HostLyricConcurrencyTest {
    @Test fun concurrentReadersReceiveIndependentCopiesFromOneLookup() = checkReaders(clear = false)
    @Test fun queueReleaseWakesDuplicateReaderAndRejectsLateResult() = checkReaders(clear = true)

    @Test fun lyricReadBeforeReceiptWaitsWithoutSendingAnEarlyRequest() =
        checkReaders(clear = false, lateReceipt = true)

    private fun checkReaders(clear: Boolean, lateReceipt: Boolean = false) = runBlocking {
        val requests = AtomicInteger()
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/weapi/song/lyric") { exchange ->
            exchange.use {
                requests.incrementAndGet()
                it.requestBody.use { input -> input.readBytes() }
                entered.countDown()
                if (!release.await(8, TimeUnit.SECONDS)) return@use
                val body = """{"code":200,"lrc":{"lyric":"[00:01]fixture"}}""".toByteArray()
                it.sendResponseHeaders(200, body.size.toLong())
                it.responseBody.use { output -> output.write(body) }
            }
        }
        server.start()
        val local = "http://127.0.0.1:${server.address.port}"
        val client = NeteaseClient.create(
            sessionStore = InMemorySessionStore(StoredSession(accountId = 42, generation = 3,
                cookies = mapOf("MUSIC_U" to "synthetic-token"))),
            config = TransportConfig(baseUrl = local, eapiBaseUrl = local, maxRetries = 0))
        val pool = Executors.newFixedThreadPool(2)
        try {
            client.session.initialize()
            HostMetadataBridge.initialize(client)
            val song = Song(90, "Fixture", "", "", "", 3000, 0, true)
            val songs = if (lateReceipt) listOf(Song(89, "First", "", "", "", 3000, 0, true), song) else listOf(song)
            val request = PlaybackRequest.create(songs, 0, 3, "fixture")
            val entry = QueueEntry.resolved(request.entries.last().entryId, song,
                "content://local.salt.netease.audio/audio/90/synthetic", 100, null)
            val queue = QueueSnapshot.prepare(request, if (lateReceipt) listOf(
                request.entries.first().withAudio("content://local.salt.netease.audio/audio/89/synthetic",100,null),
                entry) else listOf(entry))
            HostMetadataBridge.stage(queue, false)
            fun read() = HostMetadataBridge.read(Bundle().apply {
                putString("kind", "lyric")
                putString("entryId", entry.entryId)
                putString("audioUri", entry.audioUri)
                putString("requestId", queue.requestId)
                putString("queueId", queue.queueId)
                putLong("epoch", queue.sessionEpoch)
            })?.getByteArray("bytes")
            val first = pool.submit(Callable { read() })
            if (lateReceipt) {
                assertThrows(TimeoutException::class.java) { first.get(150, TimeUnit.MILLISECONDS) }
                assertEquals(0, requests.get())
                HostMetadataBridge.advance(queue.requestId, queue.queueId, entry.entryId)
            }
            assertTrue(entered.await(6, TimeUnit.SECONDS))
            val joining = CountDownLatch(1)
            val second = pool.submit(Callable { joining.countDown(); read() })
            assertTrue(joining.await(3, TimeUnit.SECONDS))
            try {
                second.get(250, TimeUnit.MILLISECONDS)
                fail("Current lyric reader missed an in-flight lookup")
            } catch (_: TimeoutException) {
                // Both authorized reads are pending on the local fixture.
            }
            if (clear) {
                HostMetadataBridge.clear()
                assertNull(second.get(2, TimeUnit.SECONDS))
            }
            release.countDown()
            val a = first.get(5, TimeUnit.SECONDS)
            val b = second.get(5, TimeUnit.SECONDS)
            if (clear) {
                assertNull(a)
                assertNull(b)
            } else {
                assertNotNull(a)
                assertArrayEquals(a, b)
                assertNotSame(a, b)
            }
            assertEquals(1, requests.get())
        } finally {
            release.countDown()
            HostMetadataBridge.clear()
            pool.shutdownNow()
            client.close()
            server.stop(0)
        }
    }
}

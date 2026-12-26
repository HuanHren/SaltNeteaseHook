package local.salt.netease.metadata

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Looper
import local.salt.netease.diagnostics.PlaybackDiagnostics
import android.util.Log
import java.util.concurrent.CompletableFuture
import java.util.concurrent.FutureTask
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import local.salt.netease.ncmapi.NeteaseClient
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.playback.QueueSnapshot
import java.io.ByteArrayOutputStream
import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal class CurrentArtwork(
    private val request: String, private val queue: String, private val entry: String,
    private val session: SessionInfo, bytes: ByteArray,
) {
    private val image = bytes.copyOf()
    fun forEntry(requestId: String?, queueId: String?, entryId: String?, account: SessionInfo?): ByteArray? =
        image.takeIf { request == requestId && queue == queueId && entry == entryId && session == account }
}

/**
 * Module process only. Active request/account and entry identity gate the IPC metadata
 * read. No credentials, raw URL, or lyrics are returned except bounded current entry data.
 */
object HostMetadataBridge {
    const val METHOD = "bridgeMetadataV1"
    const val MAX_ART_BYTES = 192 * 1024
    const val MAX_ART_SOURCE_BYTES = 8 * 1024 * 1024
    // Applies to the entire Binder/host decoder wait, including sparse detail resolution.
    const val MAX_ART_WAIT_MS = 2200L
    private const val MAX_LYRIC_WAIT_MS = 6500L
    private val artworkExecutor = ThreadPoolExecutor(
        2, 2, 15L, TimeUnit.SECONDS, ArrayBlockingQueue(1),
        { task -> Thread(task, "SaltBridgeArtwork").apply { isDaemon = true } },
        ThreadPoolExecutor.AbortPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }
    private var client: NeteaseClient? = null
    private var active: Active? = null
    private val readyArtwork = MutableStateFlow<CurrentArtwork?>(null)
    internal val currentArtwork = readyArtwork.asStateFlow()

    private class ArtworkFlight {
        val result = CompletableFuture<ByteArray?>()
        var worker: FutureTask<Unit>? = null
        val startedNanos = System.nanoTime()
    }

    private class LyricFlight {
        val result = CompletableFuture<ByteArray?>()
        val job = Job()
        var waiters = 0
    }

    private class Active(val snapshot: QueueSnapshot, val account: SessionInfo,
        val prewarmTransport: ((URI) -> ArtworkResult)?) {
        var currentEntry = snapshot.entries[snapshot.startIndex].entryId
        var entryRevision = 0L
        var nextReceipt = CompletableFuture<Unit>()
        var receiptWaiters = 0
        val cache = mutableMapOf<String, ByteArray>()
        var lyricFlight: LyricFlight? = null
        val retryAfter = mutableMapOf<String, Long>()
        var artworkFlight: ArtworkFlight? = null
    }

    @JvmStatic @Synchronized fun initialize(value: NeteaseClient) {
        client = value
        clear()
    }

    @JvmStatic fun stage(snapshot: QueueSnapshot, nativeArtworkSupported: Boolean) =
        stage(snapshot, if (nativeArtworkSupported) ::fetchArtwork else null)

    /** The version-gated entry point prewarms for verified artwork ABI; synthetic fixtures inject an offline
     * transport (or null to isolate read-only behavior). */
    @Synchronized internal fun stage(snapshot: QueueSnapshot, artworkTransport: ((URI) -> ArtworkResult)?) {
        val account = client?.session?.state?.value
        if (active?.snapshot?.requestId == snapshot.requestId &&
            active?.snapshot?.queueId == snapshot.queueId && active?.account == account) return
        active?.let(::cancelMetadata)
        active = if (account != null && snapshot.sessionEpoch == account.generation &&
            account.loggedIn == (account.accountId != null)) Active(snapshot, account, artworkTransport) else null
        active?.let(::prewarmCurrentArtwork)
    }

    @JvmStatic @Synchronized fun advance(requestId: String, queueId: String, entryId: String?) {
        val state = active ?: return
        if (state.snapshot.requestId != requestId || state.snapshot.queueId != queueId) return
        if (entryId != null && state.snapshot.findEntry(entryId) != null && state.currentEntry != entryId) {
            state.currentEntry = entryId
            state.entryRevision++
            state.cache.clear()
            state.retryAfter.clear()
            cancelMetadata(state)
            prewarmCurrentArtwork(state)
        }
    }

    @JvmStatic @Synchronized fun clear() {
        active?.let(::cancelMetadata)
        active = null
    }

    @JvmStatic @Synchronized fun clearRequest(requestId: String) {
        if (active?.snapshot?.requestId == requestId) clear()
    }

    /** Caller holds the bridge monitor. Queued work is removed; a running socket may
     * not be interruptible, so its existing finite deadline and stale-result checks remain. */
    private fun cancelMetadata(state: Active) {
        state.nextReceipt.complete(Unit)
        state.nextReceipt = CompletableFuture()
        readyArtwork.value = null
        state.lyricFlight?.let { lookup ->
            state.lyricFlight = null
            lookup.result.complete(null)
            lookup.job.cancel()
        }
        val flight = state.artworkFlight ?: return
        state.artworkFlight = null
        flight.result.complete(null)
        flight.worker?.let { job ->
            job.cancel(true)
            artworkExecutor.remove(job)
        }
    }

    /** Prewarm only the already authorized current entry, never another queue item.
     * No network work or wait runs on the submit/receipt thread. */
    private fun prewarmCurrentArtwork(state: Active) {
        val transport = state.prewarmTransport ?: return
        val api = client ?: return
        val entry = state.snapshot.findEntry(state.currentEntry) ?: return
        val key = MetadataAccessKey(state.snapshot.requestId, state.snapshot.queueId,
            state.snapshot.sessionEpoch, state.currentEntry, entry.audioUri)
        if (!authorized(state.account, api.session.state.value, key, key)) return
        if (state.cache.containsKey("art") ||
            System.nanoTime() < (state.retryAfter["art"] ?: Long.MIN_VALUE)) return
        startArtwork(state, api, entry.song, state.currentEntry, state.entryRevision, transport)
    }

    /** Both read and prewarm enter under the same monitor and share the same flight. */
    private fun startArtwork(state: Active, api: NeteaseClient,
        song: local.salt.netease.model.Song, id: String, revision: Long,
        artworkTransport: (URI) -> ArtworkResult): ArtworkFlight {
        state.artworkFlight?.let { return it }
        val flight = ArtworkFlight()
        state.artworkFlight = flight
        fun stillCurrent(): Boolean = synchronized(this) {
            active === state && state.currentEntry == id && state.entryRevision == revision &&
                client === api && api.session.state.value == state.account &&
                state.artworkFlight === flight
        }

        // Deliver late bytes only to this same current entry. No native refresh is
        // scheduled: a validated cache hit is not a guarantee of rendered pixels.
        fun completeArtwork(bytes: ByteArray?, cooldownNanos: Long = 20_000_000_000L) {
            var deliver: ByteArray? = null
            synchronized(this) {
                if (stillCurrent()) {
                    state.artworkFlight = null
                    if (bytes == null) {
                        state.retryAfter["art"] = System.nanoTime() + cooldownNanos
                    } else {
                        state.cache["art"] = bytes
                        readyArtwork.value = CurrentArtwork(state.snapshot.requestId,
                            state.snapshot.queueId, id, state.account, bytes)
                        deliver = bytes
                    }
                }
            }
            if (deliver != null && System.nanoTime() - flight.startedNanos >=
                TimeUnit.MILLISECONDS.toNanos(MAX_ART_WAIT_MS)) {
                recordArtworkOutcome("LATE_READY", flight.startedNanos)
            } else if (bytes != null && deliver == null) {
                recordArtworkOutcome("STALE", flight.startedNanos)
            }
            flight.result.complete(deliver)
        }

        val worker = FutureTask<Unit> {
            var bytes: ByteArray? = null
            try {
                if (stillCurrent()) {
                    val result = runBlocking {
                        resolveAuthorizedArtwork(song.picUrl, ::stillCurrent,
                            detail = { withTimeout(1500L) {
                                api.songs.artworkForSession(song.id, state.account)
                            } },
                            fetch = artworkTransport,
                        )
                    }
                    recordArtworkOutcome(result.outcome.name, flight.startedNanos)
                    bytes = result.bytes
                }
            } catch (_: Throwable) {
                recordArtworkOutcome(if (stillCurrent()) "IO_FAILURE" else "STALE", flight.startedNanos)
            } finally {
                completeArtwork(bytes)
            }
        }
        flight.worker = worker
        try {
            artworkExecutor.execute(worker)
        } catch (error: Throwable) {
            worker.cancel(false)
            recordArtworkOutcome(if (error is RejectedExecutionException) "WORKER_BUSY" else "IO_FAILURE",
                flight.startedNanos)
            completeArtwork(null, cooldownNanos = 1_000_000_000L)
        }
        return flight
    }

    @JvmStatic fun read(extras: Bundle?): Bundle? = read(extras, ::fetchArtwork)

    /** Provider path with injectable artwork transport for offline fixture verification. */
    internal fun read(extras: Bundle?, artworkTransport: (URI) -> ArtworkResult): Bundle? {
        if (Looper.myLooper() == Looper.getMainLooper() || extras == null) return null
        val startedNanos = System.nanoTime()
        val kind = extras.getString("kind") ?: return null
        if (kind != "art" && kind != "lyric") return null
        val id = extras.getString("entryId") ?: return null
        val uri = extras.getString("audioUri") ?: return null
        val requestId = extras.getString("requestId") ?: return null
        val queueId = extras.getString("queueId") ?: return null
        val epoch = extras.getLong("epoch", -1)
        // Fixed reason tags only. Keep the authorization checks unchanged, including
        // exact request, queue, account generation, current entry and audio URI.
        fun outcome(reason: String) {
            if (kind == "art") recordArtworkOutcome(reason, startedNanos)
            else Log.i("SaltNeteaseMetadata", "lyric outcome=$reason")
        }
        val state: Active
        val api: NeteaseClient
        val song: local.salt.netease.model.Song
        val revision: Long
        var artworkFlight: ArtworkFlight? = null
        var lyricFlight: LyricFlight? = null
        var ownsLyric = false
        val request = MetadataAccessKey(requestId, queueId, epoch, id, uri)
        val expected: MetadataAccessKey
        val signal: CompletableFuture<Unit>?
        synchronized(this) {
            state = active ?: run { outcome("NO_ACTIVE_QUEUE"); return null }
            api = client ?: run { outcome("NO_ACTIVE_QUEUE"); return null }
            val entry = state.snapshot.findEntry(id) ?: run {
                outcome("SESSION_OR_REQUEST_MISMATCH")
                return null
            }
            expected = MetadataAccessKey(state.snapshot.requestId, state.snapshot.queueId,
                state.snapshot.sessionEpoch, id, entry.audioUri)
            if (!authorized(state.account, api.session.state.value, expected, request)) {
                outcome("SESSION_OR_REQUEST_MISMATCH")
                return null
            }
            song = entry.song
            // Salt can publish B to its renderers before the receipt crosses Binder.
            // Only one transition is admissible. No fetching until B is confirmed.
            if (state.currentEntry != id) {
                if (state.receiptWaiters >= 3) { outcome("RECEIPT_BUSY"); return null }
                state.receiptWaiters++
                signal = state.nextReceipt
                revision = state.entryRevision + 1
            } else {
                signal = null
                revision = state.entryRevision
            }
        }
        if (signal != null) {
            try {
                signal.get(1400, TimeUnit.MILLISECONDS)
            } catch (_: java.util.concurrent.TimeoutException) {
                outcome("ENTRY_NOT_CURRENT")
                return null
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return null
            } finally {
                synchronized(this) { state.receiptWaiters-- }
            }
        }
        synchronized(this) {
            if (active !== state || client !== api || state.entryRevision != revision ||
                state.currentEntry != id || !authorized(state.account, api.session.state.value, expected, request)) {
                outcome("STALE")
                return null
            }
            if (signal != null) outcome("RECEIPT_MATCHED")
            state.cache[kind]?.let {
                outcome("CACHE_HIT")
                return Bundle().apply { putByteArray("bytes", it.copyOf()) }
            }
            if (System.nanoTime() < (state.retryAfter[kind] ?: Long.MIN_VALUE)) {
                outcome("COOLDOWN")
                return null
            }
            if (kind == "art") {
                artworkFlight = startArtwork(state, api, song, id, revision, artworkTransport)
            } else {
                val existing = state.lyricFlight
                lyricFlight = if (existing == null) {
                    ownsLyric = true
                    LyricFlight().also { state.lyricFlight = it }
                } else {
                    // Keep Binder threads available for audio and queue operations.
                    if (existing.waiters >= 2) return null
                    existing.waiters++
                    existing
                }
            }
        }
        fun stillCurrent(): Boolean = synchronized(this) {
            active === state && state.currentEntry == id && state.entryRevision == revision &&
                api.session.state.value == state.account
        }
        if (kind == "art") {
            val flight = artworkFlight ?: return null
            val shared = try {
                val remainingNanos = TimeUnit.MILLISECONDS.toNanos(MAX_ART_WAIT_MS) -
                    (System.nanoTime() - startedNanos)
                flight.result.get(maxOf(0L, remainingNanos), TimeUnit.NANOSECONDS)
            } catch (_: java.util.concurrent.TimeoutException) {
                recordArtworkOutcome("WAIT_TIMEOUT", startedNanos)
                null
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            } catch (_: Exception) { null }
            return shared?.takeIf { stillCurrent() }?.let {
                Bundle().apply { putByteArray("bytes", it.copyOf()) }
            }
        }
        val lookup = lyricFlight ?: return null
        if (!ownsLyric) {
            val shared = try {
                val remaining = TimeUnit.MILLISECONDS.toNanos(MAX_LYRIC_WAIT_MS) -
                    (System.nanoTime() - startedNanos)
                lookup.result.get(maxOf(0L, remaining), TimeUnit.NANOSECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                null
            } catch (_: Exception) { null }
            finally { synchronized(this) { lookup.waiters-- } }
            return shared?.takeIf { stillCurrent() }?.let {
                Bundle().apply { putByteArray("bytes", it.copyOf()) }
            }
        }
        val bytes = try {
            runBlocking(lookup.job) {
                val elapsed = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedNanos)
                withTimeout(MAX_LYRIC_WAIT_MS - elapsed) {
                    val lyric = api.lyric.getForSession(song.id, state.account)
                    if (lyric.songId != song.id) null
                    else HostLyricZip.buildWithYrc(song.id, id, lyric.original, lyric.translated, lyric.romanized, lyric.yrc)
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            null
        } catch (_: Exception) { null }
        finally { lookup.job.complete() }
        synchronized(this) {
            if (state.lyricFlight === lookup) state.lyricFlight = null
            if (!stillCurrent()) {
                lookup.result.complete(null)
                return null
            }
            lookup.result.complete(bytes)
            if (bytes == null) {
                state.retryAfter[kind] = System.nanoTime() + 20_000_000_000L
                return null
            }
            state.cache[kind] = bytes
            return Bundle().apply { putByteArray("bytes", bytes.copyOf()) }
        }
    }

    /** Explicit service-provided artwork only; no arbitrary URL, redirects, cookies or media audio. */
    private fun fetchArtwork(uri: URI): ArtworkResult {
        if (!allowedArtworkUri(uri)) return ArtworkResult.failed(ArtworkOutcome.UNAPPROVED_URI)
        val connection = try { uri.toURL().openConnection() as? HttpsURLConnection }
            catch (_: Exception) { null }
            ?: return ArtworkResult.failed(ArtworkOutcome.IO_FAILURE)
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 1500
        connection.readTimeout = 1500
        connection.useCaches = false
        connection.setRequestProperty("Accept", "image/*")
        val deadline = System.nanoTime() + 4_000_000_000L
        try {
            val status = connection.responseCode
            if (status == 401 || status == 403 || status == 429)
                return ArtworkResult.failed(ArtworkOutcome.ACCESS_DENIED)
            if (status != 200) return ArtworkResult.failed(ArtworkOutcome.HTTP_FAILURE)
            if (connection.contentType?.startsWith("image/", ignoreCase = true) != true)
                return ArtworkResult.failed(ArtworkOutcome.BAD_MIME)
            if (connection.contentLengthLong > MAX_ART_SOURCE_BYTES)
                return ArtworkResult.failed(ArtworkOutcome.SOURCE_LIMIT)
            val inputBytes = connection.inputStream.use { input ->
                val stream = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    if (System.nanoTime() > deadline)
                        return ArtworkResult.failed(ArtworkOutcome.IO_FAILURE)
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (stream.size() + count > MAX_ART_SOURCE_BYTES)
                        return ArtworkResult.failed(ArtworkOutcome.SOURCE_LIMIT)
                    stream.write(buffer, 0, count)
                }
                stream.toByteArray()
            }
            if (System.nanoTime() > deadline) return ArtworkResult.failed(ArtworkOutcome.IO_FAILURE)
            return encodeArtworkResult(inputBytes, deadline)
        } catch (_: Exception) {
            return ArtworkResult.failed(ArtworkOutcome.IO_FAILURE)
        } finally { connection.disconnect() }
    }

    internal fun encodeArtworkForHost(inputBytes: ByteArray): ByteArray? = encodeArtworkResult(inputBytes).bytes

    private fun encodeArtworkResult(inputBytes: ByteArray, deadline: Long = Long.MAX_VALUE): ArtworkResult {
        if (inputBytes.isEmpty() || inputBytes.size > MAX_ART_SOURCE_BYTES)
            return ArtworkResult.failed(ArtworkOutcome.SOURCE_LIMIT)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(inputBytes, 0, inputBytes.size, options)
        if (options.outWidth !in 1..8192 || options.outHeight !in 1..8192)
            return ArtworkResult.failed(ArtworkOutcome.DECODE_FAILED)
        var sample = 1
        while ((maxOf(options.outWidth, options.outHeight) + sample - 1) / sample > 768) sample *= 2
        val bitmap = BitmapFactory.decodeByteArray(inputBytes, 0, inputBytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample })
            ?: return ArtworkResult.failed(ArtworkOutcome.DECODE_FAILED)
        try {
            val maxEdge = maxOf(bitmap.width, bitmap.height)
            val payload = fitArtworkPayload(minOf(768, maxEdge), MAX_ART_BYTES) { edge, quality ->
                if (System.nanoTime() > deadline) return@fitArtworkPayload null
                val scaled = if (edge < maxEdge) {
                    val ratio = edge.toDouble() / maxEdge
                    Bitmap.createScaledBitmap(bitmap, maxOf(1, (bitmap.width * ratio).toInt()),
                        maxOf(1, (bitmap.height * ratio).toInt()), true)
                } else bitmap
                try {
                    val output = ByteArrayOutputStream()
                    if (scaled.compress(Bitmap.CompressFormat.JPEG, quality, output)) output.toByteArray() else null
                } finally { if (scaled !== bitmap) scaled.recycle() }
            }
            return if (payload != null) ArtworkResult(payload, ArtworkOutcome.READY)
                else ArtworkResult.failed(ArtworkOutcome.PAYLOAD_LIMIT)
        } finally { bitmap.recycle() }
    }

    internal fun normalizedArtworkUri(raw: String): URI? {
        val original = try { URI(raw) } catch (_: java.net.URISyntaxException) { return null }
        if (allowedArtworkUri(original)) return original
        if (!original.scheme.equals("http", ignoreCase = true) || original.port != -1) return null
        // Keep the exact raw path/query bytes. Never attempt cleartext or follow redirects.
        val upgraded = URI("https" + raw.substring(raw.indexOf(':')))
        return upgraded.takeIf(::allowedArtworkUri)
    }

    internal fun allowedArtworkUri(uri: URI): Boolean {
        val host = uri.host?.lowercase() ?: return false
        return uri.scheme.equals("https", ignoreCase = true) && uri.userInfo == null &&
            uri.fragment == null && (uri.port == -1 || uri.port == 443) &&
            (host == "music.126.net" || host.endsWith(".music.126.net")) && !uri.rawPath.isNullOrBlank()
    }
}


internal data class MetadataAccessKey(
    val requestId: String, val queueId: String, val epoch: Long, val entryId: String, val audioUri: String,
)

internal fun authorized(expectedSession: SessionInfo, currentSession: SessionInfo,
    expected: MetadataAccessKey, received: MetadataAccessKey): Boolean =
    expectedSession == currentSession && expected.epoch == expectedSession.generation &&
        expectedSession.loggedIn == (expectedSession.accountId != null) && expected == received &&
        expected.audioUri.startsWith("content://local.salt.netease.audio/audio/")

private fun recordArtworkOutcome(outcome: String, startedNanos: Long) {
    Log.i("SaltNeteaseMetadata", "artwork outcome=$outcome")
    PlaybackDiagnostics.record(null, null, PlaybackDiagnostics.Stage.ARTWORK_DELIVERY,
        when (outcome) {
            "READY", "CACHE_HIT", "LATE_READY" -> PlaybackDiagnostics.Outcome.SUCCESS
            "COOLDOWN", "ENTRY_NOT_CURRENT", "SESSION_OR_REQUEST_MISMATCH", "NO_ACTIVE_QUEUE", "STALE" ->
                PlaybackDiagnostics.Outcome.SKIPPED
            else -> PlaybackDiagnostics.Outcome.FAILED
        },
        maxOf(0L, (System.nanoTime() - startedNanos) / 1_000_000L), "artwork=$outcome", null)
}

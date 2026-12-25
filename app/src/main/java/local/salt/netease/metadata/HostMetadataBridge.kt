package local.salt.netease.metadata

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import local.salt.netease.ncmapi.NeteaseClient
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.playback.QueueSnapshot
import java.io.ByteArrayOutputStream
import java.net.URI
import javax.net.ssl.HttpsURLConnection

/**
 * Module process only. Active request/account and entry identity gate the IPC metadata
 * read. No credentials, raw URL, or lyrics are returned except bounded current entry data.
 */
object HostMetadataBridge {
    const val METHOD = "bridgeMetadataV1"
    const val MAX_ART_BYTES = 192 * 1024
    private var client: NeteaseClient? = null
    private var active: Active? = null

    private class Active(val snapshot: QueueSnapshot, val account: SessionInfo) {
        var currentEntry = snapshot.entries[snapshot.startIndex].entryId
        var entryRevision = 0L
        val cache = mutableMapOf<String, ByteArray>()
        val loading = mutableSetOf<String>()
        val retryAfter = mutableMapOf<String, Long>()
    }

    @JvmStatic @Synchronized fun initialize(value: NeteaseClient) {
        client = value
        active = null
    }

    @JvmStatic @Synchronized fun stage(snapshot: QueueSnapshot) {
        val account = client?.session?.state?.value
        if (active?.snapshot?.requestId == snapshot.requestId &&
            active?.snapshot?.queueId == snapshot.queueId && active?.account == account) return
        active = if (account != null && snapshot.sessionEpoch == account.generation &&
            account.loggedIn == (account.accountId != null)) Active(snapshot, account) else null
    }

    @JvmStatic @Synchronized fun advance(requestId: String, queueId: String, entryId: String?) {
        val state = active ?: return
        if (state.snapshot.requestId != requestId || state.snapshot.queueId != queueId) return
        if (entryId != null && state.snapshot.findEntry(entryId) != null && state.currentEntry != entryId) {
            state.currentEntry = entryId
            state.entryRevision++
            state.cache.clear()
            state.loading.clear()
            state.retryAfter.clear()
        }
    }

    @JvmStatic @Synchronized fun clear() { active = null }

    @JvmStatic @Synchronized fun clearRequest(requestId: String) {
        if (active?.snapshot?.requestId == requestId) active = null
    }

    @JvmStatic fun read(extras: Bundle?): Bundle? {
        if (Looper.myLooper() == Looper.getMainLooper() || extras == null) return null
        val kind = extras.getString("kind") ?: return null
        if (kind != "art" && kind != "lyric") return null
        val id = extras.getString("entryId") ?: return null
        val uri = extras.getString("audioUri") ?: return null
        val requestId = extras.getString("requestId") ?: return null
        val queueId = extras.getString("queueId") ?: return null
        val epoch = extras.getLong("epoch", -1)
        val state: Active
        val api: NeteaseClient
        val song: local.salt.netease.model.Song
        val revision: Long
        synchronized(this) {
            state = active ?: return null
            api = client ?: return null
            val entry = state.snapshot.findEntry(id) ?: return null
            if (!authorized(state.account, api.session.state.value,
                    MetadataAccessKey(state.snapshot.requestId, state.snapshot.queueId, state.snapshot.sessionEpoch,
                        state.currentEntry, entry.audioUri),
                    MetadataAccessKey(requestId, queueId, epoch, id, uri))) return null
            song = entry.song
            revision = state.entryRevision
            state.cache[kind]?.let { return Bundle().apply { putByteArray("bytes", it.copyOf()) } }
            if (kind in state.loading || System.nanoTime() < (state.retryAfter[kind] ?: Long.MIN_VALUE)) return null
            state.loading.add(kind)
        }
        val bytes = try {
            when (kind) {
                "art" -> fetchArtwork(song.picUrl)
                "lyric" -> runBlocking {
                    withTimeout(6500L) {
                        val lyric = api.lyric.getForSession(song.id, state.account)
                        if (lyric.songId != song.id) null
                        else HostLyricZip.build(song.id, id, lyric.original, lyric.translated, lyric.romanized)
                    }
                }
                else -> null
            }
        } catch (_: Exception) {
            null
        }
        synchronized(this) {
            if (active !== state || state.currentEntry != id || state.entryRevision != revision || api.session.state.value != state.account) return null
            state.loading.remove(kind)
            if (bytes == null) {
                state.retryAfter[kind] = System.nanoTime() + 20_000_000_000L
                return null
            }
            state.cache[kind] = bytes
            return Bundle().apply { putByteArray("bytes", bytes.copyOf()) }
        }
    }

    /** Explicit service-provided artwork only; no arbitrary URL, redirects, cookies or media audio. */
    private fun fetchArtwork(raw: String?): ByteArray? {
        if (raw.isNullOrBlank() || raw.length > 8192) return null
        val uri = normalizedArtworkUri(raw) ?: return null
        val connection = uri.toURL().openConnection() as? HttpsURLConnection ?: return null
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 3500
        connection.readTimeout = 3500
        connection.useCaches = false
        connection.setRequestProperty("Accept", "image/*")
        try {
            if (connection.responseCode != 200 || connection.contentType?.startsWith("image/") != true) return null
            if (connection.contentLengthLong > 2L * 1024 * 1024) return null
            val deadline = System.nanoTime() + 5_000_000_000L
            val inputBytes = connection.inputStream.use { input ->
                val stream = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                while (true) {
                    if (System.nanoTime() > deadline) return null
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (stream.size() + count > 2 * 1024 * 1024) return null
                    stream.write(buffer, 0, count)
                }
                stream.toByteArray()
            }
            return encodeArtworkForHost(inputBytes)
        } finally { connection.disconnect() }
    }

    internal fun encodeArtworkForHost(inputBytes: ByteArray): ByteArray? {
            if (inputBytes.isEmpty() || inputBytes.size > 2 * 1024 * 1024) return null
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(inputBytes, 0, inputBytes.size, options)
            if (options.outWidth !in 1..8192 || options.outHeight !in 1..8192) return null
            var sample = 1
            while (maxOf(options.outWidth, options.outHeight) / sample > 768) sample *= 2
            val bitmap = BitmapFactory.decodeByteArray(inputBytes, 0, inputBytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
            try {
                val output = ByteArrayOutputStream()
                if (!bitmap.compress(Bitmap.CompressFormat.JPEG, 80, output)) return null
                return output.toByteArray().takeIf { it.size in 1..MAX_ART_BYTES }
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

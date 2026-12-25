package local.salt.netease.audio

import kotlinx.coroutines.runBlocking
import local.salt.netease.ncmapi.NeteaseClient
import local.salt.netease.ncmapi.model.AudioLevel
import local.salt.netease.net.NeteaseApi
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** Bridges the Kotlin API's real authorization fields into the lazy Provider runtime. */
class NcmAudioSourceResolver(
    private val client: NeteaseClient,
    private val legacyHeaders: NeteaseApi,
) : AudioSourceResolver {
    @Volatile private var initialized = false

    override fun requireCurrentAccount(accountKey: String) {
        if (!initialized) {
            runBlocking { client.session.initialize() }
            initialized = true
        }
        check(AudioSessionIdentity.matches(accountKey, client.session.state.value)) {
            "Audio authorization session changed"
        }
    }

    override fun resolve(
        accountId: String,
        songId: Long,
        requestedLevel: AudioSourceInfo.Level,
        token: CancellationToken,
    ): AudioGrant = runBlocking {
        token.throwIfCancelled()
        client.session.initialize()
        initialized = true
        // Capture session once; bound API checks it at every quality fallback. An anonymous
        // URI always uses SessionMode.NONE, never cookies from a later login.
        requireCurrentAccount(accountId)
        val expected = client.session.state.value
        check(AudioSessionIdentity.matches(accountId, expected)) { "Audio authorization session changed" }
        val level = AudioLevel.entries.first { it.wireValue == requestedLevel.apiValue() }
        val source = client.audio.urlWithFallback(songId, level, expected)
        token.throwIfCancelled()
        requireCurrentAccount(accountId)
        val uri = source.url
        check(uri != null && source.completePlaybackGranted) {
            "No complete authorized audio source is available"
        }
        val expi = source.expiSeconds ?: 0L
        val trialStart = source.freeTrialInfo?.startSeconds?.times(1000L) ?: 0L
        val trialEnd = source.freeTrialInfo?.endSeconds?.times(1000L) ?: 0L
        val info = AudioSourceInfo(
            requestedLevel,
            source.level ?: "unknown",
            source.format,
            source.bitrate ?: 0L,
            source.trialOnly,
            trialStart,
            trialEnd,
            expi.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
            versionOf(source.md5),
        )
        AudioGrant(
            accountId,
            songId,
            info,
            uri,
            legacyHeaders.playbackHeaders(),
            System.currentTimeMillis(),
        )
    }

    private fun versionOf(md5: String?): Long {
        if (md5.isNullOrBlank()) return 0L
        return runCatching {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(md5.trim().toByteArray(StandardCharsets.UTF_8))
            var value = 0L
            for (index in 0 until 8) value = (value shl 8) or (digest[index].toLong() and 0xff)
            value and Long.MAX_VALUE
        }.getOrDefault(0L)
    }
}

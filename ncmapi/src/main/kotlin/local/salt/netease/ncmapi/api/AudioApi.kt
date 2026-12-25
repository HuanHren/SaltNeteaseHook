package local.salt.netease.ncmapi.api

import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.idsJson
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.AudioLevel
import local.salt.netease.ncmapi.model.AudioSource
import local.salt.netease.ncmapi.model.FreeTrialInfo
import local.salt.netease.ncmapi.session.AccountSession
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class AudioApi internal constructor(private val transport: NcmTransport,
    private val sessions: AccountSession? = null) {
    public suspend fun url(songId: Long, level: AudioLevel = AudioLevel.EXHIGH): AudioSource =
        urls(listOf(songId), level)[songId]
            ?: throw NcmException(NcmException.Kind.NOT_FOUND, "No audio source was returned", businessCode = 404)

    public suspend fun urlWithFallback(songId: Long, preferred: AudioLevel): AudioSource =
        fallback(songId, preferred, null)

    /** Pin every authorized-quality fallback and final result to one account generation. */
    public suspend fun urlWithFallback(songId: Long, preferred: AudioLevel, expected: SessionInfo): AudioSource =
        fallback(songId, preferred, expected)

    private suspend fun fallback(songId: Long, preferred: AudioLevel, expected: SessionInfo?): AudioSource {
        var lastUnsupported: NcmException? = null
        for (level in fallbackLevels(preferred)) {
            try {
                ensureSession(expected)
                val source = requestUrls(listOf(songId), level, expected)[songId]
                    ?: throw NcmException(NcmException.Kind.NOT_FOUND, "No audio source was returned", businessCode = 404)
                ensureSession(expected)
                if (source.completePlaybackGranted) return source.copy(requestedLevel = preferred)
                // Explicit per-song authorization or throttling denials are terminal for
                // the bound playback request, not reasons to probe other qualities.
                if (expected != null && source.code != null && source.code !in setOf(200, 404)) {
                    val kind = when (source.code) {
                        401, 301 -> NcmException.Kind.AUTHENTICATION
                        403 -> NcmException.Kind.PERMISSION
                        429 -> NcmException.Kind.RATE_LIMITED
                        else -> NcmException.Kind.BUSINESS
                    }
                    throw NcmException(kind, "The service did not authorize this audio request",
                        businessCode = source.code)
                }
                if (!source.playable) lastUnsupported = NcmException(
                    NcmException.Kind.PERMISSION,
                    "No authorized source is available at $level",
                )
            } catch (error: NcmException) {
                if (expected != null && error.kind != NcmException.Kind.NOT_FOUND) throw error
                if (error.kind !in FALLBACK_ERROR_KINDS) throw error
                lastUnsupported = error
            }
        }
        throw lastUnsupported ?: NcmException(NcmException.Kind.NOT_FOUND, "No authorized audio source")
    }

    /** Returned level/url fields are preserved; no upgrade or fabricated fallback URL is attempted. */
    public suspend fun urls(songIds: List<Long>, level: AudioLevel = AudioLevel.EXHIGH): Map<Long, AudioSource> =
        requestUrls(songIds, level, null)

    private suspend fun requestUrls(songIds: List<Long>, level: AudioLevel, expected: SessionInfo?): Map<Long, AudioSource> {
        require(songIds.isNotEmpty() && songIds.size <= 500 && songIds.all { it > 0 })
        val encodeType = when (level) {
            AudioLevel.LOSSLESS, AudioLevel.HIRES, AudioLevel.SKY, AudioLevel.JY_MASTER,
            AudioLevel.JY_EFFECT, AudioLevel.DOLBY -> "flac"
            else -> "mp3"
        }
        val response = transport.request(
            NcmRequest(
                path = "/weapi/song/enhance/player/url/v1",
                sessionMode = when {
                    expected == null -> SessionMode.OPTIONAL
                    expected.loggedIn -> SessionMode.REQUIRED
                    else -> SessionMode.NONE
                },
                expectedAccountId = expected?.takeIf { it.loggedIn }?.accountId,
                expectedGeneration = expected?.takeIf { it.loggedIn }?.generation,
                maxRetries = if (expected == null) null else 0,
                data = mapOf(
                    "ids" to idsJson(songIds),
                    "level" to level.wireValue,
                    "encodeType" to encodeType,
                ),
            ),
        )
        return response.body.objects("data").mapNotNull { item ->
            val id = item.long("id") ?: return@mapNotNull null
            val trial = item.obj("freeTrialInfo")?.let {
                FreeTrialInfo(it.int("start"), it.int("end"))
            }
            id to AudioSource(
                songId = id,
                requestedLevel = level,
                url = item.string("url"),
                level = item.string("level"),
                bitrate = item.long("br"),
                sizeBytes = item.long("size"),
                format = item.string("type") ?: item.string("encodeType"),
                md5 = item.string("md5"),
                fee = item.int("fee"),
                payed = item.int("payed"),
                durationMs = item.long("time"),
                expiSeconds = item.long("expi"),
                freeTrialInfo = trial,
                code = item.int("code"),
            )
        }.toMap()
    }

    private suspend fun ensureSession(expected: SessionInfo?) {
        if (expected == null) return
        require(expected.loggedIn == (expected.accountId != null) && expected.generation >= 0)
        val owner = sessions ?: throw NcmException.unsupported("Bound audio session")
        owner.initialize()
        if (owner.state.value != expected) throw NcmException.stale()
    }

    private fun fallbackLevels(preferred: AudioLevel): List<AudioLevel> = when (preferred) {
        AudioLevel.DOLBY -> listOf(AudioLevel.DOLBY, AudioLevel.JY_EFFECT, AudioLevel.HIRES,
            AudioLevel.LOSSLESS, AudioLevel.EXHIGH, AudioLevel.HIGHER, AudioLevel.STANDARD)
        AudioLevel.JY_MASTER -> listOf(AudioLevel.JY_MASTER, AudioLevel.HIRES, AudioLevel.LOSSLESS,
            AudioLevel.EXHIGH, AudioLevel.HIGHER, AudioLevel.STANDARD)
        AudioLevel.JY_EFFECT -> listOf(AudioLevel.JY_EFFECT, AudioLevel.HIRES, AudioLevel.LOSSLESS,
            AudioLevel.EXHIGH, AudioLevel.HIGHER, AudioLevel.STANDARD)
        AudioLevel.SKY -> listOf(AudioLevel.SKY, AudioLevel.HIRES, AudioLevel.LOSSLESS,
            AudioLevel.EXHIGH, AudioLevel.HIGHER, AudioLevel.STANDARD)
        AudioLevel.HIRES -> listOf(AudioLevel.HIRES, AudioLevel.LOSSLESS, AudioLevel.EXHIGH,
            AudioLevel.HIGHER, AudioLevel.STANDARD)
        AudioLevel.LOSSLESS -> listOf(AudioLevel.LOSSLESS, AudioLevel.EXHIGH, AudioLevel.HIGHER,
            AudioLevel.STANDARD)
        AudioLevel.EXHIGH -> listOf(AudioLevel.EXHIGH, AudioLevel.HIGHER, AudioLevel.STANDARD)
        AudioLevel.HIGHER -> listOf(AudioLevel.HIGHER, AudioLevel.STANDARD)
        AudioLevel.STANDARD -> listOf(AudioLevel.STANDARD)
    }

    private companion object {
        val FALLBACK_ERROR_KINDS = setOf(NcmException.Kind.PERMISSION, NcmException.Kind.NOT_FOUND,
            NcmException.Kind.BUSINESS)
    }
}

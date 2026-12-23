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
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class AudioApi internal constructor(private val transport: NcmTransport) {
    public suspend fun url(songId: Long, level: AudioLevel = AudioLevel.EXHIGH): AudioSource =
        urls(listOf(songId), level)[songId]
            ?: throw NcmException(NcmException.Kind.NOT_FOUND, "No audio source was returned", businessCode = 404)

    public suspend fun urlWithFallback(songId: Long, preferred: AudioLevel): AudioSource {
        var lastUnsupported: NcmException? = null
        for (level in fallbackLevels(preferred)) {
            try {
                val source = url(songId, level)
                if (source.completePlaybackGranted) return source.copy(requestedLevel = preferred)
                if (!source.playable) lastUnsupported = NcmException(
                    NcmException.Kind.PERMISSION,
                    "No authorized source is available at $level",
                )
            } catch (error: NcmException) {
                if (error.kind !in FALLBACK_ERROR_KINDS) throw error
                lastUnsupported = error
            }
        }
        throw lastUnsupported ?: NcmException(NcmException.Kind.NOT_FOUND, "No authorized audio source")
    }

    /** Returned level/url fields are preserved; no upgrade or fabricated fallback URL is attempted. */
    public suspend fun urls(songIds: List<Long>, level: AudioLevel = AudioLevel.EXHIGH): Map<Long, AudioSource> {
        require(songIds.isNotEmpty() && songIds.size <= 500 && songIds.all { it > 0 })
        val encodeType = when (level) {
            AudioLevel.LOSSLESS, AudioLevel.HIRES, AudioLevel.SKY, AudioLevel.JY_MASTER,
            AudioLevel.JY_EFFECT, AudioLevel.DOLBY -> "flac"
            else -> "mp3"
        }
        val response = transport.request(
            NcmRequest(
                path = "/weapi/song/enhance/player/url/v1",
                sessionMode = SessionMode.OPTIONAL,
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

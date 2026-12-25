package local.salt.netease.ncmapi.api

import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.Lyric
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class LyricApi internal constructor(private val transport: NcmTransport) {
    public suspend fun get(songId: Long): Lyric = fetch(songId, enhanced = false)

    public suspend fun getEnhanced(songId: Long): Lyric {
        val lyric = try {
            fetch(songId, enhanced = true)
        } catch (error: NcmException) {
            if (error.kind != NcmException.Kind.NOT_FOUND) throw error
            return get(songId)
        }
        if (lyric.original.isNullOrBlank() && lyric.yrc.isNullOrBlank()) return get(songId)
        return lyric
    }

    private suspend fun fetch(songId: Long, enhanced: Boolean): Lyric {
        require(songId > 0)
        val fields = if (enhanced) {
            mapOf("id" to songId, "cp" to false, "lv" to 0, "kv" to 0, "tv" to 0,
                "rv" to 0, "yv" to 0, "ytv" to 0, "yrv" to 0)
        } else {
            mapOf("id" to songId, "lv" to -1, "kv" to -1, "tv" to -1, "rv" to -1, "_nmclfl" to 1)
        }
        val body = transport.request(
            NcmRequest(
                path = if (enhanced) "/weapi/song/lyric/v1" else "/weapi/song/lyric",
                sessionMode = SessionMode.OPTIONAL,
                data = fields,
            ),
        ).body
        return Lyric(
            songId = songId,
            original = body.obj("lrc")?.string("lyric"),
            translated = body.obj("tlyric")?.string("lyric"),
            romanized = body.obj("romalrc")?.string("lyric"),
            originalVersion = body.obj("lrc")?.int("version"),
            translatedVersion = body.obj("tlyric")?.int("version"),
            romanizedVersion = body.obj("romalrc")?.int("version"),
            yrc = body.obj("yrc")?.string("lyric"),
            yrcTranslated = body.obj("ytlrc")?.string("lyric"),
            yrcRomanized = body.obj("yromalrc")?.string("lyric"),
            yrcVersion = body.obj("yrc")?.int("version"),
        )
    }
}

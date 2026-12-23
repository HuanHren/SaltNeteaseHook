package local.salt.netease.ncmapi.api

import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.Lyric
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.SessionMode

public class LyricApi internal constructor(private val transport: NcmTransport) {
    public suspend fun get(songId: Long): Lyric {
        require(songId > 0)
        val response = transport.request(
            NcmRequest(
                path = "/weapi/song/lyric",
                sessionMode = SessionMode.OPTIONAL,
                data = mapOf(
                    "id" to songId.toString(),
                    "lv" to "-1",
                    "kv" to "-1",
                    "tv" to "-1",
                    "rv" to "-1",
                ),
            ),
        )
        return Lyric(
            songId = songId,
            original = response.body.obj("lrc")?.string("lyric"),
            translated = response.body.obj("tlyric")?.string("lyric"),
            romanized = response.body.obj("romalrc")?.string("lyric"),
            originalVersion = response.body.obj("lrc")?.int("version"),
            translatedVersion = response.body.obj("tlyric")?.int("version"),
            romanizedVersion = response.body.obj("romalrc")?.int("version"),
            yrc = response.body.obj("yrc")?.string("lyric"),
            yrcTranslated = response.body.obj("ytlrc")?.string("lyric"),
            yrcRomanized = response.body.obj("yromalrc")?.string("lyric"),
            yrcVersion = response.body.obj("yrc")?.int("version"),
        )
    }

    public suspend fun getEnhanced(songId: Long): Lyric {
        require(songId > 0)
        val response = transport.request(
            NcmRequest(
                path = "/weapi/song/lyric/new",
                sessionMode = SessionMode.OPTIONAL,
                data = mapOf("id" to songId.toString()),
            ),
        )
        return Lyric(
            songId = songId,
            original = response.body.obj("lrc")?.string("lyric"),
            translated = response.body.obj("tlyric")?.string("lyric"),
            romanized = response.body.obj("romalrc")?.string("lyric"),
            originalVersion = response.body.obj("lrc")?.int("version"),
            translatedVersion = response.body.obj("tlyric")?.int("version"),
            romanizedVersion = response.body.obj("romalrc")?.int("version"),
            yrc = response.body.obj("yrc")?.string("lyric"),
            yrcTranslated = response.body.obj("ytlrc")?.string("lyric"),
            yrcRomanized = response.body.obj("yromalrc")?.string("lyric"),
            yrcVersion = response.body.obj("yrc")?.int("version"),
        )
    }
}

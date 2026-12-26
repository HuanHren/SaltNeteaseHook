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

    /** Current host handoff only: pin authenticated metadata to its original session.
     * Anonymous handoffs use a truly anonymous request, never new-account cookies. */
    public suspend fun getForSession(songId: Long, session: local.salt.netease.ncmapi.session.SessionInfo): Lyric {
        require(!session.loggedIn || session.accountId != null)
        val standard = fetch(songId, enhanced = false, session = session)
        if (standard.original.hasLyricText() || standard.yrc.hasLyricText()) return standard
        // One enhanced lookup only after a successful but empty standard payload.
        // The session and zero-retry policy stay pinned across both calls.
        return fetch(songId, enhanced = true, session = session)
    }

    public suspend fun getEnhanced(songId: Long): Lyric {
        val lyric = try {
            fetch(songId, enhanced = true)
        } catch (error: NcmException) {
            if (error.kind != NcmException.Kind.NOT_FOUND) throw error
            return get(songId)
        }
        if (!lyric.original.hasLyricText() && !lyric.yrc.hasLyricText()) return get(songId)
        return lyric
    }

    /** Read-only personal lyric notebook, only for the active authenticated account. */
    public suspend fun marks(songId: Long): kotlinx.serialization.json.JsonObject {
        require(songId > 0)
        return transport.request(NcmRequest("/api/song/play/lyrics/mark/song",
            mapOf("songId" to songId), sessionMode = SessionMode.REQUIRED,
            crypto = local.salt.netease.ncmapi.transport.RequestCrypto.EAPI)).body
    }

    public suspend fun notebook(limit: Int = 10, offset: Int = 0): kotlinx.serialization.json.JsonObject {
        require(limit in 1..50 && offset >= 0)
        return transport.request(NcmRequest("/api/song/play/lyrics/mark/user/page",
            mapOf("limit" to limit, "offset" to offset), sessionMode = SessionMode.REQUIRED,
            crypto = local.salt.netease.ncmapi.transport.RequestCrypto.EAPI)).body
    }

    public suspend fun saveMark(songId: Long, lines: List<local.salt.netease.ncmapi.model.LyricMarkLine>,
        expectedAccountId: Long, expectedGeneration: Long,
        markId: String? = null): kotlinx.serialization.json.JsonObject {
        require(songId > 0 && lines.isNotEmpty() && lines.size <= 20)
        require(expectedAccountId > 0 && expectedGeneration >= 0)
        require(lines.all { it.startTimeStamp >= 0 && it.originalLyricsText.isNotBlank() })
        val data = local.salt.netease.ncmapi.internal.NcmJson.encodeToString(
            kotlinx.serialization.builtins.ListSerializer(local.salt.netease.ncmapi.model.LyricMarkLine.serializer()), lines)
        return transport.request(NcmRequest("/api/song/play/lyrics/mark/add",
            mapOf("songId" to songId, "data" to data, "markId" to markId.orEmpty()),
            sessionMode = SessionMode.REQUIRED, maxRetries = 0,
            expectedAccountId = expectedAccountId, expectedGeneration = expectedGeneration,
            crypto = local.salt.netease.ncmapi.transport.RequestCrypto.EAPI)).body
    }

    public suspend fun deleteMark(markId: String, expectedAccountId: Long, expectedGeneration: Long): kotlinx.serialization.json.JsonObject {
        require(markId.isNotBlank() && expectedAccountId > 0 && expectedGeneration >= 0)
        return transport.request(NcmRequest("/api/song/play/lyrics/mark/del",
            mapOf("markIds" to markId), sessionMode = SessionMode.REQUIRED, maxRetries = 0,
            expectedAccountId = expectedAccountId, expectedGeneration = expectedGeneration,
            crypto = local.salt.netease.ncmapi.transport.RequestCrypto.EAPI)).body
    }

    private suspend fun fetch(songId: Long, enhanced: Boolean,
        session: local.salt.netease.ncmapi.session.SessionInfo? = null): Lyric {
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
                sessionMode = when {
                    session == null -> SessionMode.OPTIONAL
                    session.loggedIn -> SessionMode.REQUIRED
                    else -> SessionMode.NONE
                },
                expectedAccountId = session?.takeIf { it.loggedIn }?.accountId,
                expectedGeneration = session?.takeIf { it.loggedIn }?.generation,
                maxRetries = if (session == null) null else 0,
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

private val timingTags = Regex("""\[[0-9:.,]+]|\([0-9]+,[0-9]+,[0-9]+\)""")

private fun String?.hasLyricText(): Boolean = this != null && lineSequence().any { line ->
    val text = line.trim().removePrefix("\uFEFF")
    !text.startsWith("{") && timingTags.replace(text, "").isNotBlank()
}

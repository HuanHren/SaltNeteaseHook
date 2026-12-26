package local.salt.netease.ncmapi.api

import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.longOrNull
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.array
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.objects
import local.salt.netease.ncmapi.internal.songFrom
import local.salt.netease.ncmapi.model.PlayRecord
import local.salt.netease.ncmapi.model.PlayRecordType
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport

public data class PlaybackReport(
    val songId: Long,
    val listenedDurationMs: Long,
    val startedAtEpochMs: Long,
    val sourceId: Long? = null,
    val completed: Boolean = false,
)

/** Boundary for a verified server-side reporting contract. No local-only fake success is provided. */
public interface PlaybackReportGateway {
    public suspend fun submit(report: PlaybackReport)
}

public object UnsupportedPlaybackReportGateway : PlaybackReportGateway {
    override suspend fun submit(report: PlaybackReport) {
        throw NcmException.unsupported("Server-authoritative playback reporting")
    }
}

public class UserActionApi internal constructor(
    private val transport: NcmTransport,
    private val playbackReports: PlaybackReportGateway,
) {
    public suspend fun setLiked(songId: Long, liked: Boolean, songDurationMs: Long = 0) =
        setLiked(songId, liked, songDurationMs, null)

    public suspend fun setLiked(songId: Long, liked: Boolean, songDurationMs: Long,
                                expected: SessionInfo?) {
        require(songId > 0 && songDurationMs >= 0)
        require(expected == null || (expected.loggedIn && expected.accountId != null))
        transport.request(
            NcmRequest(
                path = "/weapi/radio/like",
                maxRetries = 0,
                expectedAccountId = expected?.accountId,
                expectedGeneration = expected?.generation,
                data = mapOf(
                    "alg" to "itembased",
                    "trackId" to songId.toString(),
                    "like" to liked,
                    "time" to if (songDurationMs > 0) (songDurationMs / 1000).toString() else "3",
                ),
            ),
        )
    }

    public suspend fun likedSongIds(userId: Long): List<Long> {
        require(userId > 0)
        val response = transport.request(
            NcmRequest("/weapi/song/like/get", mapOf("uid" to userId.toString())),
        )
        return response.body.array("ids").orEmpty().mapNotNull {
            (it as? JsonPrimitive)?.longOrNull ?: (it as? JsonPrimitive)?.content?.toLongOrNull()
        }
    }

    public suspend fun playRecords(
        userId: Long,
        type: PlayRecordType = PlayRecordType.ALL,
    ): List<PlayRecord> {
        require(userId > 0)
        val response = transport.request(
            NcmRequest(
                path = "/weapi/v1/play/record",
                data = mapOf("uid" to userId.toString(), "type" to type.wireValue.toString()),
            ),
        )
        val records = if (type == PlayRecordType.ALL) {
            response.body.objects("allData")
        } else {
            response.body.objects("weekData")
        }
        return records.mapNotNull { record ->
            val song = record.obj("song")?.let { songFrom(it) } ?: return@mapNotNull null
            PlayRecord(
                song = song,
                playCount = record.int("playCount") ?: 0,
                playedAtEpochMs = record.long("playTime") ?: record.long("playedAt"),
            )
        }
    }

    public suspend fun recentSongRecords(limit: Int = 100, scope: local.salt.netease.ncmapi.session.SessionInfo? = null): List<local.salt.netease.ncmapi.model.ListeningRecord> {
        require(limit in 1..100)
        val data = transport.request(NcmRequest("/weapi/play-record/song/list",
            mapOf("limit" to limit), maxRetries = 0, expectedAccountId = scope?.accountId, expectedGeneration = scope?.generation)).body.obj("data")
            ?: throw NcmException(NcmException.Kind.DECODE, "The recent record response omitted data")
        if (data.array("list") == null) throw NcmException(NcmException.Kind.DECODE, "The recent record response omitted list")
        return data.objects("list").mapNotNull { item ->
            val song = item.obj("data")?.let { songFrom(it) } ?: return@mapNotNull null
            if (song.id <= 0) return@mapNotNull null
            local.salt.netease.ncmapi.model.ListeningRecord(song, item.long("playTime"), item.int("playCount")?.takeIf { it >= 0 }, null)
        }
    }

    public suspend fun listeningReport(
        userId: Long, period: local.salt.netease.ncmapi.model.ListeningPeriod,
        scope: local.salt.netease.ncmapi.session.SessionInfo? = null,
    ): local.salt.netease.ncmapi.model.ListeningReport {
        require(userId > 0 && (scope == null || (scope.loggedIn && scope.accountId == userId)))
        return if (period == local.salt.netease.ncmapi.model.ListeningPeriod.RECENT) {
            local.salt.netease.ncmapi.model.ListeningReport(period, recentSongRecords(scope = scope), null)
        } else ListeningReports(transport, scope).load(userId, period)
    }

    /** Delegates only to an explicitly injected, real gateway; the default always throws Unsupported. */
    public suspend fun reportPlayback(report: PlaybackReport) {
        require(report.songId > 0 && report.listenedDurationMs >= 0 && report.startedAtEpochMs >= 0)
        playbackReports.submit(report)
    }
}

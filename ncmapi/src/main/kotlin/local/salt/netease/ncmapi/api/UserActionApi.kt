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
    public suspend fun setLiked(songId: Long, liked: Boolean, songDurationMs: Long = 0) {
        require(songId > 0 && songDurationMs >= 0)
        transport.request(
            NcmRequest(
                path = "/weapi/radio/like",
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

    /** Delegates only to an explicitly injected, real gateway; the default always throws Unsupported. */
    public suspend fun reportPlayback(report: PlaybackReport) {
        require(report.songId > 0 && report.listenedDurationMs >= 0 && report.startedAtEpochMs >= 0)
        playbackReports.submit(report)
    }
}

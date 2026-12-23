package local.salt.netease.ncmapi.api

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import local.salt.netease.ncmapi.transport.NcmTransport

/** Real clientlog writer. It is only invoked for a position-supported PlaybackReport. */
internal class WeblogPlaybackReportGateway(
    private val transport: NcmTransport,
) : PlaybackReportGateway {
    override suspend fun submit(report: PlaybackReport) {
        require(report.songId > 0 && report.listenedDurationMs >= 1_000 && report.startedAtEpochMs > 0)
        val start = event("startplay", report, 0L)
        val play = event("play", report, report.listenedDurationMs / 1_000L)
        transport.postFormAbsolute(
            "https://clientlog.music.163.com/eapi/feedback/weblog",
            mapOf("logs" to JsonArray(listOf(start, play)).toString()),
        )
    }

    private fun event(action: String, report: PlaybackReport, seconds: Long): JsonObject = buildJsonObject {
        put("action", JsonPrimitive(action))
        put("source", JsonPrimitive("netease"))
        put("sourceId", JsonPrimitive(report.sourceId ?: report.songId))
        put("songId", JsonPrimitive(report.songId))
        put("time", JsonPrimitive(seconds))
        put("duration", JsonPrimitive(seconds))
        put("timestamp", JsonPrimitive(report.startedAtEpochMs))
        put("completed", JsonPrimitive(report.completed))
    }
}

package local.salt.netease.ncmapi.api

import kotlinx.serialization.json.JsonObject
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.*
import local.salt.netease.ncmapi.model.*
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ncmapi.transport.*

/** Read-only actual service records. Units differ by endpoint, not by magnitude. */
internal class ListeningReports(
    private val transport: NcmTransport,
    private val scope: SessionInfo?,
    private val todayDate: () -> String = {
        java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT).apply {
            timeZone = java.util.TimeZone.getTimeZone("Asia/Shanghai")
        }.format(java.util.Date())
    },
) {
    private suspend fun request(path: String, data: Map<String, Any> = emptyMap()): JsonObject =
        transport.request(NcmRequest(path, data, sessionMode = SessionMode.REQUIRED,
            crypto = if (path.startsWith("/api/")) RequestCrypto.EAPI else RequestCrypto.WEAPI,
            maxRetries = 0, expectedAccountId = scope?.accountId,
            expectedGeneration = scope?.generation)).body

    private suspend fun reportData(path: String, data: Map<String, Any> = emptyMap()) =
        request("/api/content/activity/listen/data/$path", data).obj("data")
            ?: throw NcmException(NcmException.Kind.DECODE, "Listening report omitted data")

    private fun unitsToMs(raw: Long?, unitMs: Long): Long? =
        raw?.takeIf { it in 0..(Long.MAX_VALUE / unitMs) }?.times(unitMs)

    private fun JsonObject.requiredRows(name: String): List<JsonObject> {
        if (array(name) == null) throw NcmException(NcmException.Kind.DECODE, "Listening report omitted $name")
        return objects(name)
    }

    private data class Distribution(val allDurationMs: Long?, val days: List<ListeningDayDuration>)
    private suspend fun distribution(type: String): Distribution {
        val block = reportData("realtime/report", mapOf("type" to type)).obj("listenTimeDistributionBlock")
            ?: throw NcmException(NcmException.Kind.DECODE, "Listening distribution missing")
        // Realtime week/month totals and daily fields are confirmed minutes, totals include
        // music, podcasts and audiobooks. Never derive music duration from other media.
        val days = block.objects("durationDetails").mapNotNull { day ->
            val label = day.string("period")?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
            ListeningDayDuration(label, unitsToMs(day.long("duration"), 60_000),
                unitsToMs(day.long("podcastDuration"), 60_000), unitsToMs(day.long("audiobookDuration"), 60_000))
        }
        return Distribution(unitsToMs(block.long("playDuration"), 60_000), days)
    }

    private suspend fun optionalDistribution(type: String): Pair<Distribution?, String?> = try {
        distribution(type) to null
    } catch (error: NcmException) {
        if (error.kind == NcmException.Kind.STALE_ACCOUNT) throw error
        null to "时长无法读取（${error.kind.name}），已停止后续请求"
    }

    suspend fun load(userId: Long, period: ListeningPeriod): ListeningReport = when (period) {
        ListeningPeriod.TODAY -> {
            val rows = reportData("today/song/play/rank").requiredRows("songDTOs").mapNotNull { item ->
                val id = item.long("songId")?.takeIf { it > 0 } ?: return@mapNotNull null
                val song = Song(id, item.string("songName") ?: "曲目 ID $id",
                    artists = item.objects("artists").mapNotNull { artist ->
                        val artistId = artist.long("artistId") ?: return@mapNotNull null
                        Artist(artistId, artist.string("artistName").orEmpty())
                    }, playable = false)
                ListeningRecord(song, unitsToMs(item.long("lastPlayTime"), 1000), null)
            }
            val (duration, failure) = optionalDistribution("week")
            val day = duration?.days?.firstOrNull { it.period == todayDate() }
            ListeningReport(period, rows, day?.musicMs,
                failure ?: "今日曲目为最近一次播放记录；时长仅显示实时周报中同一北京时间日期的音乐时长。",
                days = listOfNotNull(day))
        }
        ListeningPeriod.WEEK, ListeningPeriod.MONTH -> {
            val rank = reportData("song/play/rank", mapOf("type" to period.wireValue)).requiredRows("songItems")
                .mapNotNull { item ->
                    val id = item.long("songId")?.takeIf { it > 0 } ?: return@mapNotNull null
                    id to item.int("playCount")?.takeIf { it >= 0 }
                }.distinctBy { it.first }.take(20)
            val (duration, failure) = optionalDistribution(period.wireValue)
            var metadataError: String? = null
            val metadata = if (failure == null && rank.isNotEmpty()) {
                try {
                    val ids = rank.map { it.first }
                    request("/weapi/v3/song/detail", mapOf("ids" to idsJson(ids), "c" to idObjectsJson(ids)))
                        .objects("songs").map { songFrom(it) }.associateBy { it.id }
                } catch (error: NcmException) {
                    if (error.kind == NcmException.Kind.STALE_ACCOUNT) throw error
                    metadataError = "曲目详情暂不可用（${error.kind.name}），仅显示服务返回的 ID"
                    emptyMap()
                }
            } else emptyMap()
            val rows = rank.map { (id, count) ->
                ListeningRecord(metadata[id] ?: Song(id, "曲目 ID $id", playable = false), null, count)
            }
            ListeningReport(period, rows, duration?.allDurationMs,
                listOfNotNull("服务端 Top20；总时长包含音乐、播客及有声书，不等于纯音乐时长。",
                    failure, metadataError).joinToString(" "), duration?.days.orEmpty())
        }
        ListeningPeriod.YEAR -> {
            val years = reportData("year/report").requiredRows("yearItems").mapNotNull { item ->
                val year = item.int("year")?.takeIf { it in 1900..3000 } ?: return@mapNotNull null
                ListeningYear(year, unitsToMs(item.long("playDuration"), 1000),
                    item.long("playNum")?.takeIf { it >= 0 })
            }.distinctBy { it.year }.sortedByDescending { it.year }
            ListeningReport(period, emptyList(), null, "年度足迹逐年展示；听歌总数不推定为去重歌曲数或播放事件次数。",
                years = years)
        }
        ListeningPeriod.ALL -> {
            val rows = request("/weapi/v1/play/record", mapOf("uid" to userId.toString(), "type" to "0"))
                .requiredRows("allData").mapNotNull { item ->
                    val song = item.obj("song")?.let { songFrom(it) }?.takeIf { it.id > 0 } ?: return@mapNotNull null
                    ListeningRecord(song, item.long("playTime") ?: item.long("playedAt"),
                        item.int("playCount")?.takeIf { it >= 0 })
                }
            var failure: String? = null
            val total = try {
                unitsToMs(reportData("total").long("totalDuration"), 1000)
            } catch (error: NcmException) {
                if (error.kind == NcmException.Kind.STALE_ACCOUNT) throw error
                failure = "累计时长无法读取（${error.kind.name}）"
                null
            }
            ListeningReport(period, rows, total,
                listOfNotNull("服务端全部排行与累计收听总时长；累计统计范围及内容分类未确认。", failure).joinToString(" "))
        }
        ListeningPeriod.RECENT -> error("Recent records use their separate endpoint")
    }
}

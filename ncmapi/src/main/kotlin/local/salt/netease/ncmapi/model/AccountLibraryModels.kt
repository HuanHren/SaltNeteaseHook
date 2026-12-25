package local.salt.netease.ncmapi.model

public data class AccountLevel(
    val level: Int?,
    val loginCount: Long?,
    val playCount: Long?,
)

public data class ListeningRecord(
    val song: Song,
    val playedAtEpochMs: Long?,
    val playCount: Int?,
    val listenedDurationMs: Long? = null,
)

public enum class ListeningPeriod(public val label: String, public val wireValue: String) {
    RECENT("最近播放", "recent"), TODAY("今日", "day"), WEEK("本周", "week"),
    MONTH("本月", "month"), YEAR("年度", "year"), ALL("全部", "all"),
}

public data class ListeningDayDuration(
    val period: String,
    val musicMs: Long?,
    val podcastMs: Long?,
    val audiobookMs: Long?,
)

public data class ListeningYear(
    val year: Int,
    val durationMs: Long?,
    val listenCount: Long?,
)

public data class ListeningReport(
    val period: ListeningPeriod,
    val rows: List<ListeningRecord>,
    val durationMs: Long?,
    val notes: String? = null,
    val days: List<ListeningDayDuration> = emptyList(),
    val years: List<ListeningYear> = emptyList(),
)

public data class VipMembership(
    val category: String,
    val level: Int?,
    val code: Int?,
)

public data class VipDetails(
    val redVipLevel: Int?,
    val memberships: List<VipMembership>,
)

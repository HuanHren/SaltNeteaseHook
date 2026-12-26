package local.salt.netease.ncmapi.model

public data class DiscoveryBanner(
    val title: String,
    val imageUrl: String?,
    val targetId: Long?,
    val targetType: Int?,
)

public data class MusicStyle(val id: Long, val name: String)

/** A recommendation entry returned by smart playback; no fabricated score or eligibility. */
public data class HeartModeEntry(
    val song: Song,
    val recommended: Boolean?,
)

public data class PlaylistCategory(public val name: String, public val group: String?)

/** Position is the returned array index (one-based), never a fabricated rank movement. */
public data class RankingTrackPreview(public val position: Int, public val title: String, public val artist: String?)

public data class RankingSummary(public val playlist: PlaylistBrief, public val updateFrequency: String?)

public data class ArtistRanking(public val artist: Artist, public val rank: Int, public val lastRank: Int?, public val score: Long?)

public data class StylePreference(public val id: Long, public val name: String?, public val ratio: String?)

public data class DiscoveryPage<T>(public val items: List<T>, public val nextCursor: Long?)

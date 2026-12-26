package local.salt.netease.ncmapi.model

public data class Artist(
    val id: Long,
    val name: String,
    val aliases: List<String> = emptyList(),
    val pictureUrl: String? = null,
    val albumSize: Int? = null,
    val musicSize: Int? = null,
)

public data class Album(
    val id: Long,
    val name: String,
    val artists: List<Artist> = emptyList(),
    val pictureUrl: String? = null,
    val size: Int? = null,
    val publishTimeEpochMs: Long? = null,
)

public data class SongPrivilege(
    val id: Long,
    val fee: Int? = null,
    val payed: Int? = null,
    val maxBitrate: Long? = null,
    val playMaxBitrate: Long? = null,
    val downloadMaxBitrate: Long? = null,
    val flag: Int? = null,
    val st: Int? = null,
)

public data class Song(
    val id: Long,
    val name: String,
    val artists: List<Artist> = emptyList(),
    val album: Album? = null,
    val durationMs: Long = 0,
    val fee: Int? = null,
    val playable: Boolean = true,
    val recommendReason: String? = null,
    val privilege: SongPrivilege? = null,
)

public data class PlaylistBrief(
    val id: Long,
    val name: String,
    val coverUrl: String? = null,
    val trackCount: Int = 0,
    val playCount: Long = 0,
    val creatorId: Long? = null,
    val creatorName: String? = null,
    val subscribed: Boolean = false,
    val description: String? = null,
    val tags: List<String> = emptyList(),
    val rankingPreview: List<RankingTrackPreview> = emptyList(),
    val rankingUpdateFrequency: String? = null,
    val rankingRecommended: Boolean? = null,
    val rankingToplistType: String? = null,
)

public data class PlaylistDetail(
    val playlist: PlaylistBrief,
    val tracks: List<Song>,
    val trackIds: List<Long>,
) {
    init {
        require(trackIds.isEmpty() || tracks.size == trackIds.size) {
            "A complete PlaylistDetail must contain every requested track"
        }
    }
}

public data class PlaylistTrackPage(
    val playlist: PlaylistBrief,
    val songs: List<Song>,
    val total: Int,
    val nextOffset: Int,
)

public data class Page<T>(
    val items: List<T>,
    val offset: Int,
    val limit: Int,
    val hasMore: Boolean,
    val total: Int? = null,
)

public data class UserProfile(
    val accountId: Long,
    val nickname: String,
    val avatarUrl: String? = null,
    val signature: String? = null,
    val gender: Int? = null,
    val follows: Int? = null,
    val followers: Int? = null,
    val vipType: Int? = null,
)

public data class Lyric(
    val songId: Long,
    val original: String? = null,
    val translated: String? = null,
    val romanized: String? = null,
    val originalVersion: Int? = null,
    val translatedVersion: Int? = null,
    val romanizedVersion: Int? = null,
    val yrc: String? = null,
    val yrcTranslated: String? = null,
    val yrcRomanized: String? = null,
    val yrcVersion: Int? = null,
)

public enum class RoamingMode(public val wireValue: String) {
    DEFAULT("DEFAULT"),
    FAMILIAR("FAMILIAR"),
    EXPLORE("EXPLORE"),
    SCENE_RCMD("SCENE_RCMD"),
}

public data class PlayRecord(
    val song: Song,
    val playCount: Int,
    val playedAtEpochMs: Long? = null,
)

public enum class PlayRecordType(public val wireValue: Int) {
    ALL(0),
    LAST_WEEK(1),
}

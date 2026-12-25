package local.salt.netease.ui.model

/** An immutable preview tied to the account and session that generated it. */
data class HeartModeBatch(
    val accountId: Long,
    val sessionGeneration: Long,
    val playlistId: Long,
    val seedSongId: Long,
    val songs: List<SongUi>,
)

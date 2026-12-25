package local.salt.netease.ncmapi.model

import kotlinx.serialization.Serializable

@Serializable
public data class LyricMarkLine(
    val startTimeStamp: Long,
    val originalLyricsText: String,
    val translateType: Int = 1,
    val translateLyricsText: String = "",
)

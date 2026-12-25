package local.salt.netease.ncmapi.model

/** Milliseconds since the beginning of the selected song, not a seek command. */
public data class ChorusSegment(val songId: Long, val startTimeMs: Long, val endTimeMs: Long)

/** Only validated metadata. The short-lived signed media URL is deliberately not retained. */
public data class DynamicCoverMetadata(
    val height: Int?,
    val width: Int?,
    val needTransition: Boolean?,
)

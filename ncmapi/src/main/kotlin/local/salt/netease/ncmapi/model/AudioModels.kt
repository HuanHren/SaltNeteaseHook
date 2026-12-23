package local.salt.netease.ncmapi.model

/** All nine public level identifiers are preserved verbatim on the wire. */
public enum class AudioLevel(public val wireValue: String) {
    STANDARD("standard"),
    HIGHER("higher"),
    EXHIGH("exhigh"),
    LOSSLESS("lossless"),
    HIRES("hires"),
    JY_EFFECT("jyeffect"),
    SKY("sky"),
    JY_MASTER("jymaster"),
    DOLBY("dolby"),
}

public data class FreeTrialInfo(
    val startSeconds: Int? = null,
    val endSeconds: Int? = null,
)

public data class AudioSource(
    val songId: Long,
    val requestedLevel: AudioLevel,
    val url: String? = null,
    val level: String? = null,
    val bitrate: Long? = null,
    val sizeBytes: Long? = null,
    val format: String? = null,
    val md5: String? = null,
    val fee: Int? = null,
    val payed: Int? = null,
    val durationMs: Long? = null,
    val expiSeconds: Long? = null,
    val freeTrialInfo: FreeTrialInfo? = null,
    val code: Int? = null,
) {
    public val playable: Boolean get() = !url.isNullOrBlank()
    public val trialOnly: Boolean get() = freeTrialInfo != null
    public val completePlaybackGranted: Boolean get() = playable && !trialOnly && (code == null || code == 200)
}

public enum class Capability {
    SUPPORTED,
    UNSUPPORTED,
}

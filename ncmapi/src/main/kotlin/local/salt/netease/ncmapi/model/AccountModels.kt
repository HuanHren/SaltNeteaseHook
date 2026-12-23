package local.salt.netease.ncmapi.model

public data class QrChallenge(
    val key: String,
    val loginUrl: String,
) {
    // Only the anonymous cookie issued for this code. Never include it in UI text or logs.
    internal var anonymousId: String? = null

    override fun toString(): String = "QrChallenge(redacted)"
}

public enum class QrStatus {
    WAITING,
    SCANNED,
    EXPIRED,
    CONFIRMED,
}

public data class QrPoll(
    val status: QrStatus,
    val message: String? = null,
)

public sealed interface QrLoginEvent {
    public data class Created(val challenge: QrChallenge) : QrLoginEvent
    public data class Progress(val poll: QrPoll) : QrLoginEvent
    public data class LoggedIn(val profile: UserProfile) : QrLoginEvent
}

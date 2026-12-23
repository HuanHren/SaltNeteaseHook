package local.salt.netease.ncmapi.error

/** Stable, UI-friendly classification; response bodies and credentials are never included. */
public class NcmException internal constructor(
    public val kind: Kind,
    message: String,
    public val httpStatus: Int? = null,
    public val businessCode: Int? = null,
    cause: Throwable? = null,
) : Exception(message, cause) {
    public enum class Kind {
        NETWORK,
        TIMEOUT,
        HTTP,
        BUSINESS,
        AUTHENTICATION,
        PERMISSION,
        NOT_FOUND,
        RATE_LIMITED,
        SERVER,
        DECODE,
        STORAGE,
        STALE_ACCOUNT,
        UNSUPPORTED,
        INVALID_ARGUMENT,
    }

    override fun toString(): String =
        "NcmException(kind=$kind, httpStatus=$httpStatus, businessCode=$businessCode, message=$message)"

    internal companion object {
        fun unsupported(capability: String): NcmException =
            NcmException(Kind.UNSUPPORTED, "$capability is unsupported: no verified server contract")

        fun stale(): NcmException = NcmException(
            Kind.STALE_ACCOUNT,
            "The response belongs to a previous account generation",
        )
    }
}

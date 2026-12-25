package local.salt.netease.audio

import local.salt.netease.ncmapi.session.SessionInfo

/** Identity epoch embedded in signed lazy audio URI and grant/cache keys.
 * Older unscoped URI strings cannot match a current authorization. */
internal object AudioSessionIdentity {
    fun key(session: SessionInfo): String {
        val id = session.accountId
        require(session.generation >= 0L && session.loggedIn == (id != null)
            && (id == null || id > 0L)) { "The audio account is not verified" }
        return "${id ?: "anonymous"}@g${session.generation}"
    }

    fun matches(accountKey: String, session: SessionInfo): Boolean =
        runCatching { key(session) == accountKey }.getOrDefault(false)
}

package local.salt.netease.ncmapi.session

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import local.salt.netease.ncmapi.error.NcmException

internal data class SessionToken(
    val accountId: Long?,
    val generation: Long,
    val cookies: Map<String, String>,
) {
    val cookieHeader: String get() = Cookies.header(cookies)
    val csrf: String get() = cookies["__csrf"].orEmpty()
}

/** Serializes credential changes and rejects writes from an older account generation. */
public class AccountSession(public val store: SessionStore) {
    private val mutex = Mutex()
    @Volatile private var loaded = false
    @Volatile private var current = StoredSession()
    private val mutableState = MutableStateFlow(SessionInfo())
    public val state: StateFlow<SessionInfo> = mutableState.asStateFlow()

    public suspend fun initialize() {
        if (loaded) return
        mutex.withLock {
            if (loaded) return@withLock
            current = store.load() ?: StoredSession()
            publish()
            loaded = true
        }
    }

    internal suspend fun token(requireLogin: Boolean = true): SessionToken {
        initialize()
        val snapshot = mutex.withLock { current }
        if (requireLogin) {
            try {
                Cookies.requireLogin(snapshot.cookies)
            } catch (cause: IllegalArgumentException) {
                throw NcmException(
                    NcmException.Kind.AUTHENTICATION,
                    "A Netease MUSIC_U session is required",
                    cause = cause,
                )
            }
        }
        return SessionToken(snapshot.accountId, snapshot.generation, snapshot.cookies)
    }

    internal suspend fun replaceCookieHeader(raw: String): SessionToken {
        val cookies = Cookies.parseCookieHeader(raw, allowBareMusicU = true)
        return replaceCookies(cookies)
    }

    internal suspend fun snapshot(): StoredSession {
        initialize()
        return current
    }

    internal suspend fun restore(snapshot: StoredSession) {
        initialize()
        mutex.withLock {
            val restored = snapshot.copy(
                generation = maxOf(current.generation, snapshot.generation) + 1,
            )
            saveLocked(restored)
        }
    }

    internal suspend fun replaceSetCookies(headers: List<String>, bodyCookie: String? = null): SessionToken {
        val cookies = Cookies.parseSetCookie(headers).mapNotNull { (name, value) ->
            value?.let { name to it }
        }.toMap().toMutableMap()
        if (!bodyCookie.isNullOrBlank()) {
            Cookies.merge(cookies, Cookies.parseCookieHeader(bodyCookie).mapValues { it.value })
        }
        return replaceCookies(cookies)
    }

    private suspend fun replaceCookies(cookies: Map<String, String>): SessionToken {
        initialize()
        try {
            Cookies.requireLogin(cookies)
        } catch (cause: IllegalArgumentException) {
            throw NcmException(
                NcmException.Kind.AUTHENTICATION,
                "The login response did not contain MUSIC_U",
                cause = cause,
            )
        }
        return mutex.withLock {
            val replacement = StoredSession(
                accountId = null,
                generation = current.generation + 1,
                cookies = cookies.toMap(),
            )
            store.save(replacement)
            current = replacement
            publish()
            replacement.token()
        }
    }

    internal suspend fun absorb(token: SessionToken, headers: List<String>) {
        if (headers.isEmpty()) return
        val changes = Cookies.parseSetCookie(headers)
        if (changes.isEmpty()) return
        mutex.withLock {
            ensureCurrent(token)
            val cookies = current.cookies.toMutableMap()
            Cookies.merge(cookies, changes)
            saveLocked(current.copy(cookies = cookies.toMap()))
        }
    }

    internal suspend fun bindAccount(token: SessionToken, accountId: Long) {
        mutex.withLock {
            ensureCurrent(token)
            if (current.accountId != accountId) saveLocked(current.copy(accountId = accountId))
        }
    }

    internal fun ensureCurrent(token: SessionToken) {
        if (!loaded || current.generation != token.generation) throw NcmException.stale()
        val account = current.accountId
        if (token.accountId != null && account != null && token.accountId != account) {
            throw NcmException.stale()
        }
    }

    /** Clear an explicitly rejected session only if no concurrent login, refresh or cookie
     * update replaced its credentials. Never expose credentials in public session identity. */
    internal suspend fun clearLocalIfUnchanged(token: SessionToken): Boolean {
        initialize()
        return mutex.withLock {
            if (current.generation != token.generation || current.accountId != token.accountId ||
                current.cookies != token.cookies) return@withLock false
            saveLocked(StoredSession(generation = current.generation + 1))
            true
        }
    }

    public suspend fun clearLocal() {
        initialize()
        mutex.withLock {
            // A tombstone preserves monotonic generations without retaining credentials.
            saveLocked(StoredSession(generation = current.generation + 1))
        }
    }

    public suspend fun wipe() {
        initialize()
        mutex.withLock {
            store.clear()
            current = StoredSession(generation = current.generation + 1)
            publish()
        }
    }

    private suspend fun saveLocked(value: StoredSession) {
        store.save(value)
        current = value
        publish()
    }

    private fun publish() {
        mutableState.value = SessionInfo(
            accountId = current.accountId,
            generation = current.generation,
            loggedIn = !current.cookies["MUSIC_U"].isNullOrBlank(),
        )
    }

    private fun StoredSession.token(): SessionToken = SessionToken(accountId, generation, cookies)
}

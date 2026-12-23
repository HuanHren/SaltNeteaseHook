package local.salt.netease.ncmapi.session

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

/** Storage DTO. Implementations must encrypt credentials at rest on Android. */
@Serializable
public data class StoredSession(
    val accountId: Long? = null,
    val generation: Long = 0,
    val cookies: Map<String, String> = emptyMap(),
)

public interface SessionStore {
    public val updates: Flow<StoredSession?>
    public suspend fun load(): StoredSession?
    public suspend fun save(session: StoredSession)
    public suspend fun clear()
}

public class InMemorySessionStore(initial: StoredSession? = null) : SessionStore {
    private val state = kotlinx.coroutines.flow.MutableStateFlow(initial)
    override val updates: Flow<StoredSession?> = state
    override suspend fun load(): StoredSession? = state.value
    override suspend fun save(session: StoredSession) { state.value = session }
    override suspend fun clear() { state.value = null }
}

public data class SessionInfo(
    val accountId: Long? = null,
    val generation: Long = 0,
    val loggedIn: Boolean = false,
)

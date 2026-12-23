package local.salt.netease.ncmapi.api

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.builtins.ListSerializer
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.NcmJson
import local.salt.netease.ncmapi.model.SearchHistoryEntry

public interface SearchHistoryStore {
    public fun observe(accountId: Long?, generation: Long): Flow<List<SearchHistoryEntry>>
    public suspend fun add(accountId: Long?, generation: Long, keyword: String)
    public suspend fun remove(accountId: Long?, generation: Long, keyword: String)
    public suspend fun clear(accountId: Long?, generation: Long)
}

private data class Scope(val accountId: Long?, val generation: Long)

private fun historyScope(accountId: Long?, generation: Long) =
    Scope(accountId, if (accountId == null) generation else 0)

public class InMemorySearchHistoryStore(
    private val clock: () -> Long = System::currentTimeMillis,
) : SearchHistoryStore {
    private val mutex = Mutex()
    private val values = MutableStateFlow<Map<Scope, List<SearchHistoryEntry>>>(emptyMap())

    override fun observe(accountId: Long?, generation: Long): Flow<List<SearchHistoryEntry>> =
        values.map { it[historyScope(accountId, generation)].orEmpty() }.distinctUntilChanged()

    override suspend fun add(accountId: Long?, generation: Long, keyword: String) {
        mutex.withLock {
            val scope = historyScope(accountId, generation)
            val all = values.value.toMutableMap()
            val current = all[scope].orEmpty()
            all[scope] = (listOf(SearchHistoryEntry(accountId, generation, keyword, clock())) +
                current.filterNot { it.keyword == keyword }).take(MAX_HISTORY)
            values.value = all
        }
    }

    override suspend fun clear(accountId: Long?, generation: Long) {
        mutex.withLock { values.value = values.value - historyScope(accountId, generation) }
    }

    override suspend fun remove(accountId: Long?, generation: Long, keyword: String) {
        mutex.withLock {
            val scope = historyScope(accountId, generation)
            values.value = values.value + (scope to values.value[scope].orEmpty()
                .filterNot { it.keyword == keyword })
        }
    }

    private companion object { const val MAX_HISTORY = 50 }
}

private val Context.historyDataStore by preferencesDataStore(name = "ncmapi_search_history")

/** Lightweight JSON-in-DataStore history; Room/KSP is unnecessary for this small bounded list. */
public class AndroidSearchHistoryStore(
    context: Context,
    private val clock: () -> Long = System::currentTimeMillis,
) : SearchHistoryStore {
    private val store = context.applicationContext.historyDataStore
    private val serializer = ListSerializer(SearchHistoryEntry.serializer())

    override fun observe(accountId: Long?, generation: Long): Flow<List<SearchHistoryEntry>> {
        val key = key(accountId, generation)
        return store.data.map { preferences ->
            preferences[key]?.let { decode(it) }.orEmpty()
        }.distinctUntilChanged()
    }

    override suspend fun add(accountId: Long?, generation: Long, keyword: String) {
        try {
            val key = key(accountId, generation)
            store.edit { preferences ->
                val current = preferences[key]?.let { decode(it) }.orEmpty()
                val entry = SearchHistoryEntry(accountId, generation, keyword, clock())
                val updated = (listOf(entry) + current.filterNot { it.keyword == keyword }).take(MAX_HISTORY)
                preferences[key] = NcmJson.encodeToString(serializer, updated)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            throw NcmException(NcmException.Kind.STORAGE, "Unable to save search history", cause = error)
        }
    }

    override suspend fun clear(accountId: Long?, generation: Long) {
        try {
            val key = key(accountId, generation)
            store.edit { it.remove(key) }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            throw NcmException(NcmException.Kind.STORAGE, "Unable to clear search history", cause = error)
        }
    }

    override suspend fun remove(accountId: Long?, generation: Long, keyword: String) {
        try {
            val key = key(accountId, generation)
            store.edit { preferences ->
                val current = preferences[key]?.let { decode(it) }.orEmpty()
                val updated = current.filterNot { it.keyword == keyword }
                if (updated.isEmpty()) preferences.remove(key)
                else preferences[key] = NcmJson.encodeToString(serializer, updated)
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            throw NcmException(NcmException.Kind.STORAGE, "Unable to remove search history", cause = error)
        }
    }

    private fun decode(value: String): List<SearchHistoryEntry> = try {
        NcmJson.decodeFromString(serializer, value)
    } catch (error: Exception) {
        throw NcmException(NcmException.Kind.STORAGE, "Stored search history is malformed", cause = error)
    }

    private fun key(accountId: Long?, generation: Long) = stringPreferencesKey(
        if (accountId != null) "account_$accountId" else "anonymous_$generation",
    )

    private companion object { const val MAX_HISTORY = 50 }
}

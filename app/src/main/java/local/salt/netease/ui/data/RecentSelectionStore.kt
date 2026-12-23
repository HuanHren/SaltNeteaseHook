package local.salt.netease.ui.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import local.salt.netease.ui.model.SongUi

private val Context.recentDataStore by preferencesDataStore(name = "salt_recent_selections")

class RecentSelectionStore(context: Context) {
    private val store = context.applicationContext.recentDataStore
    private val json = Json { ignoreUnknownKeys = true }
    private val serializer = ListSerializer(SongUi.serializer())

    suspend fun list(accountId: Long?): List<SongUi> {
        val key = key(accountId)
        val raw = store.data.first()[key] ?: return emptyList()
        return runCatching { json.decodeFromString(serializer, raw) }.getOrDefault(emptyList())
    }

    suspend fun add(accountId: Long?, songs: List<SongUi>) {
        val key = key(accountId)
        store.edit { preferences ->
            val previous = preferences[key]?.let {
                runCatching { json.decodeFromString(serializer, it) }.getOrDefault(emptyList())
            }.orEmpty()
            val updated = (songs + previous).distinctBy { it.entryId }.take(5)
            preferences[key] = json.encodeToString(serializer, updated)
        }
    }

    private fun key(accountId: Long?) = stringPreferencesKey("account_${accountId ?: "anonymous"}")
}

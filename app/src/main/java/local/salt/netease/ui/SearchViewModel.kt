package local.salt.netease.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.ErrorMapper
import local.salt.netease.ui.model.SearchPage
import local.salt.netease.ui.model.SearchType
import local.salt.netease.ui.model.SearchUiState

class SearchViewModel(
    private val repository: BridgeRepository,
    private val savedState: SavedStateHandle = SavedStateHandle(),
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        SearchUiState(query = savedState["query"] ?: "")
    )
    val state: StateFlow<SearchUiState> = mutableState.asStateFlow()
    private var suggestionJob: Job? = null
    private var searchJob: Job? = null
    private var generation = 0L
    private var accountGeneration = 0L
    private var accountLoad: Job? = null
    private var historyGeneration = 0L

    private fun accountKey() = repository.account.value?.userId to repository.accountSessions.value

    init {
        val initialScope = accountKey()
        viewModelScope.launch {
            var observedScope = initialScope
            repository.account.combine(repository.accountSessions) { account, session ->
                account?.userId to session
            }.distinctUntilChanged().collect { scope ->
                // combine may have a queued stale emission; check live values.
                if (scope != accountKey()) return@collect
                accountLoad?.cancel()
                if (scope != observedScope) {
                    observedScope = scope
                    generation++
                    accountGeneration++
                    historyGeneration++
                    searchJob?.cancel()
                    suggestionJob?.cancel()
                    // Never leave the previous account's private history, query, or result visible.
                    savedState["query"] = ""
                    mutableState.value = SearchUiState(type = mutableState.value.type)
                }
                val request = accountGeneration
                val historyRequest = historyGeneration
                accountLoad = viewModelScope.launch {
                    val history = resultOf { repository.searchHistory() }.getOrDefault(emptyList())
                    val hot = resultOf { repository.hotSearch() }.getOrDefault(emptyList())
                    val default = resultOf { repository.defaultSearchKeyword() }.getOrNull()
                    ensureActive()
                    if (scope != accountKey() || request != accountGeneration) return@launch
                    val current = mutableState.value
                    mutableState.value = current.copy(
                        history = if (historyRequest == historyGeneration) history else current.history,
                        hot = hot, defaultKeyword = default,
                    )
                }
            }
        }
    }

    fun onQueryChange(value: String) {
        savedState["query"] = value
        mutableState.value = mutableState.value.copy(query = value, suggestions = emptyList())
        suggestionJob?.cancel()
        if (value.isBlank()) return
        val scope = accountKey()
        suggestionJob = viewModelScope.launch {
            delay(300)
            val suggestions = resultOf { repository.typedSearchSuggestions(value) }.getOrDefault(emptyList())
            ensureActive()
            if (scope == accountKey() && mutableState.value.query == value && mutableState.value.submittedQuery != value.trim()) {
                mutableState.value = mutableState.value.copy(suggestions = suggestions)
            }
        }
    }

    fun onTypeChange(type: SearchType) {
        mutableState.value = mutableState.value.copy(type = type)
        if (mutableState.value.submittedQuery.isNotBlank()) submit()
    }

    fun submit() {
        val query = mutableState.value.query.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        suggestionJob?.cancel()
        val request = ++generation
        val scope = accountKey()
        val historyRequest = ++historyGeneration
        val type = mutableState.value.type
        mutableState.value = mutableState.value.copy(
            submittedQuery = query,
            loading = true,
            loadingMore = false,
            error = null,
            suggestions = emptyList(),
            result = null,
        )
        searchJob = viewModelScope.launch {
            if (scope != accountKey()) return@launch
            resultOf { repository.addSearchHistory(query) }
            val result = resultOf {
                repository.search(query, type, 0, PAGE_SIZE)
            }
            val history = resultOf { repository.searchHistory() }.getOrNull()
            ensureActive()
            if (request != generation || scope != accountKey()) return@launch
            val current = mutableState.value
            mutableState.value = current.copy(
                result = result.getOrNull()?.deduplicated() ?: current.result,
                history = if (historyRequest == historyGeneration) history ?: current.history else current.history,
                loading = false,
                error = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun loadMore() {
        val current = mutableState.value
        val page = current.result ?: return
        if (current.loading || current.loadingMore || page.nextOffset < 0) return
        searchJob?.cancel()
        val request = ++generation
        val scope = accountKey()
        mutableState.value = current.copy(loadingMore = true, error = null)
        searchJob = viewModelScope.launch {
            val result = resultOf {
                repository.search(current.submittedQuery, current.type, page.nextOffset, PAGE_SIZE)
            }
            ensureActive()
            if (request != generation || scope != accountKey()) return@launch
            val next = result.getOrNull()
            mutableState.value = mutableState.value.copy(
                result = if (next == null) page else SearchPage(
                    songs = (page.songs + next.songs).distinctBy { it.songId },
                    artists = (page.artists + next.artists).distinctBy { it.id },
                    albums = (page.albums + next.albums).distinctBy { it.id },
                    playlists = (page.playlists + next.playlists).distinctBy { it.id },
                    titles = (page.titles + next.titles).distinct(),
                    totalCount = next.totalCount,
                    nextOffset = next.nextOffset,
                ),
                loadingMore = false,
                error = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun removeHistory(query: String) = changeHistory { repository.removeSearchHistory(query) }

    fun clearHistory() = changeHistory { repository.clearSearchHistory() }

    private fun changeHistory(action: suspend () -> Unit) {
        val scope = accountKey()
        val request = ++historyGeneration
        viewModelScope.launch {
            if (scope != accountKey()) return@launch
            val result = resultOf {
                action()
                repository.searchHistory()
            }
            ensureActive()
            if (scope != accountKey() || request != historyGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                history = result.getOrNull() ?: mutableState.value.history,
                error = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    private suspend fun <T> resultOf(block: suspend () -> T): Result<T> = try {
        Result.success(block())
    } catch (cancel: CancellationException) {
        throw cancel
    } catch (error: Exception) {
        Result.failure(error)
    }

    companion object {
        const val PAGE_SIZE = 50
    }
}

internal fun SearchPage.deduplicated() = copy(
    songs = songs.distinctBy { it.songId },
    artists = artists.distinctBy { it.id },
    albums = albums.distinctBy { it.id },
    playlists = playlists.distinctBy { it.id },
    titles = titles.distinct(),
)

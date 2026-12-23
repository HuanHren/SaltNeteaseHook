package local.salt.netease.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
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

    init {
        viewModelScope.launch {
            mutableState.value = mutableState.value.copy(
                history = repository.searchHistory(),
                hot = runCatching { repository.hotSearch() }.getOrDefault(emptyList()),
            )
        }
    }

    fun onQueryChange(value: String) {
        savedState["query"] = value
        mutableState.value = mutableState.value.copy(query = value, suggestions = emptyList())
        suggestionJob?.cancel()
        if (value.isBlank()) return
        suggestionJob = viewModelScope.launch {
            delay(300)
            val suggestions = runCatching { repository.searchSuggestions(value) }.getOrDefault(emptyList())
            if (mutableState.value.query == value) {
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
        val request = ++generation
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
            runCatching { repository.addSearchHistory(query) }
            val result = runCatching {
                repository.search(query, type, 0, PAGE_SIZE)
            }
            if (request != generation) return@launch
            mutableState.value = mutableState.value.copy(
                result = result.getOrNull() ?: mutableState.value.result,
                history = runCatching { repository.searchHistory() }
                    .getOrElse { mutableState.value.history },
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
        mutableState.value = current.copy(loadingMore = true, error = null)
        searchJob = viewModelScope.launch {
            val result = runCatching {
                repository.search(current.submittedQuery, current.type, page.nextOffset, PAGE_SIZE)
            }
            if (request != generation) return@launch
            val next = result.getOrNull()
            mutableState.value = mutableState.value.copy(
                result = if (next == null) page else SearchPage(
                    songs = page.songs + next.songs,
                    artists = page.artists + next.artists,
                    albums = page.albums + next.albums,
                    playlists = page.playlists + next.playlists,
                    titles = page.titles + next.titles,
                    totalCount = next.totalCount,
                    nextOffset = next.nextOffset,
                ),
                loadingMore = false,
                error = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun removeHistory(query: String) {
        viewModelScope.launch {
            repository.removeSearchHistory(query)
            mutableState.value = mutableState.value.copy(history = repository.searchHistory())
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            repository.clearSearchHistory()
            mutableState.value = mutableState.value.copy(history = emptyList())
        }
    }

    companion object {
        const val PAGE_SIZE = 50
    }
}

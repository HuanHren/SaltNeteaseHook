package local.salt.netease.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.supervisorScope
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.ErrorMapper
import local.salt.netease.ui.model.LibrarySort
import local.salt.netease.ui.model.LibraryUiState
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi

class LibraryViewModel(
    private val repository: BridgeRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(LibraryUiState())
    val state: StateFlow<LibraryUiState> = mutableState.asStateFlow()
    private var refreshGeneration = 0L
    private var detailGeneration = 0L
    private var requestedAccount: Long? = null
    private var initialized = false
    private val likeGenerations = mutableMapOf<Long, Long>()
    private var pendingWrites = 0

    init {
        viewModelScope.launch {
            repository.account.collect { account ->
                if (!initialized || requestedAccount != account?.userId) {
                    initialized = true
                    requestedAccount = account?.userId
                    likeGenerations.clear()
                    mutableState.value = LibraryUiState(handoff = mutableState.value.handoff)
                    refresh()
                }
            }
        }
        viewModelScope.launch {
            repository.handoff.collect { handoff ->
                mutableState.value = mutableState.value.copy(handoff = handoff)
            }
        }
    }

    fun refresh() {
        val request = ++refreshGeneration
        mutableState.value = mutableState.value.copy(loading = true, error = null)
        viewModelScope.launch {
            supervisorScope {
                val created = async { runCatching { repository.createdPlaylists() } }
                val collected = async { runCatching { repository.collectedPlaylists() } }
                val liked = async { runCatching { repository.likedSongs() } }
                val recent = async { runCatching { repository.recentSelections() } }
                val createdResult = created.await()
                val collectedResult = collected.await()
                val likedResult = liked.await()
                val recentResult = recent.await()
                if (request != refreshGeneration) return@supervisorScope
                val likedSongs = likedResult.getOrNull() ?: mutableState.value.likedSongs
                mutableState.value = mutableState.value.copy(
                    created = createdResult.getOrNull() ?: mutableState.value.created,
                    collected = collectedResult.getOrNull() ?: mutableState.value.collected,
                    likedSongs = likedSongs,
                    likedIds = likedSongs.mapTo(linkedSetOf()) { it.songId },
                    recent = recentResult.getOrNull() ?: mutableState.value.recent,
                    loading = false,
                    error = listOfNotNull(
                        createdResult.exceptionOrNull(),
                        collectedResult.exceptionOrNull(),
                        likedResult.exceptionOrNull(),
                        recentResult.exceptionOrNull(),
                    ).firstOrNull()?.let(ErrorMapper::message),
                )
            }
        }
    }

    fun openPlaylist(id: Long) {
        val request = ++detailGeneration
        mutableState.value = mutableState.value.copy(detail = null, detailLoading = true, detailError = null)
        viewModelScope.launch {
            val result = runCatching { repository.playlistDetail(id, 0, PAGE_SIZE) }
            if (request != detailGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                detail = result.getOrNull(),
                detailLoading = false,
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun openLiked() {
        detailGeneration++
        val songs = mutableState.value.likedSongs
        mutableState.value = mutableState.value.copy(
            detail = PlaylistDetailUi(
                playlist = PlaylistUi(
                    id = LIKED_PLAYLIST_ID,
                    name = "我喜欢的音乐",
                    coverUrl = songs.firstOrNull()?.coverUrl,
                    trackCount = songs.size,
                    creator = "我",
                    createdByMe = true,
                    subscribed = false,
                ),
                songs = songs,
                loadedCount = songs.size,
                totalCount = songs.size,
                updatedAt = System.currentTimeMillis(),
            ),
            detailLoading = false,
            detailError = null,
        )
    }

    fun loadMoreDetail() {
        val detail = mutableState.value.detail ?: return
        if (detail.playlist.id == LIKED_PLAYLIST_ID || detail.loadedCount >= detail.totalCount
            || mutableState.value.detailLoading) return
        val request = ++detailGeneration
        mutableState.value = mutableState.value.copy(detailLoading = true, detailError = null)
        viewModelScope.launch {
            val result = runCatching {
                repository.playlistDetail(detail.playlist.id, detail.loadedCount, PAGE_SIZE)
            }
            if (request != detailGeneration) return@launch
            val next = result.getOrNull()
            mutableState.value = mutableState.value.copy(
                detail = if (next == null) detail else detail.copy(
                    songs = detail.songs + next.songs,
                    loadedCount = detail.loadedCount + next.songs.size,
                ),
                detailLoading = false,
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun playPlaylist() {
        val detail = mutableState.value.detail ?: return
        playFrom(detail.songs, 0)
    }

    fun playFrom(songs: List<SongUi>, startIndex: Int) {
        if (songs.isEmpty() || startIndex !in songs.indices) return
        viewModelScope.launch {
            val result = runCatching { repository.playQueue(songs, startIndex) }
            mutableState.value = mutableState.value.copy(
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun toggleLiked(song: SongUi) {
        val id = song.songId
        val previous = mutableState.value.likedIds.contains(id) || song.liked == true
        val target = !previous
        val generation = (likeGenerations[id] ?: 0L) + 1L
        likeGenerations[id] = generation
        applyLiked(song, target)
        viewModelScope.launch {
            val result = runCatching { repository.setLiked(song, target) }
            if (likeGenerations[id] != generation) return@launch
            if (result.isFailure) {
                applyLiked(song, previous)
                mutableState.value = mutableState.value.copy(
                    detailError = ErrorMapper.message(result.exceptionOrNull()!!),
                )
            } else {
                applyLiked(song, target)
                mutableState.value = mutableState.value.copy(detailError = null)
            }
        }
    }

    private fun applyLiked(song: SongUi, liked: Boolean) {
        val id = song.songId
        val current = mutableState.value
        val ids = current.likedIds.toMutableSet().apply {
            if (liked) add(id) else remove(id)
        }
        val likedSongs = if (liked) {
            listOf(song.copy(liked = true)) + current.likedSongs.filterNot { it.songId == id }
        } else {
            current.likedSongs.filterNot { it.songId == id }
        }
        mutableState.value = current.copy(
            likedIds = ids,
            likedSongs = likedSongs,
            detail = current.detail?.let { detail ->
                detail.copy(songs = detail.songs.map {
                    if (it.songId == id) it.copy(liked = liked) else it
                })
            },
        )
    }

    fun onQueryChange(value: String) {
        mutableState.value = mutableState.value.copy(query = value)
    }

    fun setSort(sort: LibrarySort) {
        mutableState.value = mutableState.value.copy(sort = sort)
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        performWrite {
            val result = runCatching { repository.createPlaylist(name) }
            mutableState.value = mutableState.value.copy(
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
            if (result.isSuccess) refresh()
        }
    }

    fun deletePlaylist(id: Long) {
        performWrite {
            val result = runCatching { repository.deletePlaylist(id) }
            mutableState.value = mutableState.value.copy(
                detail = if (mutableState.value.detail?.playlist?.id == id) null else mutableState.value.detail,
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
            if (result.isSuccess) refresh()
        }
    }

    fun setSubscribed(id: Long, subscribed: Boolean) {
        performWrite {
            val result = runCatching { repository.setPlaylistSubscribed(id, subscribed) }
            mutableState.value = mutableState.value.copy(
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
            if (result.isSuccess) refresh()
        }
    }

    fun addSongs(id: Long, songs: List<SongUi>) {
        if (songs.isEmpty()) return
        performWrite {
            val result = runCatching { repository.addSongsToPlaylist(id, songs) }
            mutableState.value = mutableState.value.copy(
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
            if (result.isSuccess) openPlaylist(id)
        }
    }

    fun removeSongs(id: Long, songs: List<SongUi>) {
        if (songs.isEmpty()) return
        performWrite {
            if (id == LIKED_PLAYLIST_ID) {
                val result = runCatching {
                    songs.forEach { song -> repository.setLiked(song, false) }
                }
                if (result.isSuccess) {
                    songs.forEach { applyLiked(it, false) }
                    openLiked()
                } else {
                    mutableState.value = mutableState.value.copy(
                        detailError = ErrorMapper.message(result.exceptionOrNull()!!),
                    )
                }
            } else {
                val result = runCatching { repository.removeSongsFromPlaylist(id, songs) }
                mutableState.value = mutableState.value.copy(
                    detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
                )
                if (result.isSuccess) openPlaylist(id)
            }
        }
    }

    private fun performWrite(block: suspend () -> Unit) {
        pendingWrites++
        mutableState.value = mutableState.value.copy(operationPending = true)
        viewModelScope.launch {
            try {
                block()
            } finally {
                pendingWrites--
                mutableState.value = mutableState.value.copy(operationPending = pendingWrites > 0)
            }
        }
    }

    companion object {
        const val PAGE_SIZE = 500
        const val LIKED_PLAYLIST_ID = -2L
    }
}

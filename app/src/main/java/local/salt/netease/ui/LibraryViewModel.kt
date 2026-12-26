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
import local.salt.netease.ui.data.LibraryIdentity
import local.salt.netease.ui.data.libraryIdentities
import local.salt.netease.ui.data.libraryIdentity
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
    private var collectionGeneration = 0L
    private var requestedAccount: LibraryIdentity? = null
    private val likeGenerations = mutableMapOf<Long, Long>()
    private var pendingWrites = 0

    init {
        viewModelScope.launch {
            repository.libraryIdentities().collect { identity ->
                requestedAccount = identity
                likeGenerations.clear()
                pendingWrites = 0
                refreshGeneration++
                detailGeneration++
                collectionGeneration++
                mutableState.value = LibraryUiState(handoff = mutableState.value.handoff)
                if (identity.ready) refresh()
            }
        }
        viewModelScope.launch {
            repository.handoff.collect { handoff ->
                mutableState.value = mutableState.value.copy(handoff = handoff)
            }
        }
    }

    fun refresh() {
        if (!repository.libraryIdentity().ready) return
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
        val identity = requestedAccount ?: repository.libraryIdentity()
        if (!identity.ready) return
        viewModelScope.launch {
            if (identity != repository.libraryIdentity()) return@launch
            val result = runCatching { repository.playQueue(songs, startIndex) }
            if (identity != repository.libraryIdentity()) return@launch
            mutableState.value = mutableState.value.copy(
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun toggleLiked(song: SongUi) {
        val identity = requestedAccount ?: repository.libraryIdentity()
        if (!identity.ready || identity != repository.libraryIdentity()) return
        val id = song.songId
        val previous = mutableState.value.likedIds.contains(id) || song.liked == true
        val target = !previous
        val generation = (likeGenerations[id] ?: 0L) + 1L
        likeGenerations[id] = generation
        applyLiked(song, target)
        viewModelScope.launch {
            val result = runCatching { repository.setLiked(song, target, identity.session) }
            if (identity != repository.libraryIdentity() || likeGenerations[id] != generation) return@launch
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

    fun loadCollection(kind: String, more: Boolean = false) {
        val user = repository.account.value?.userId ?: run {
            mutableState.value = mutableState.value.copy(collectionError = "请先登录网易云账号", collectionKind = kind)
            return
        }
        val state = mutableState.value
        if (more && (state.collectionLoading || !state.collectionHasMore || state.collectionKind != kind)) return
        val request = ++collectionGeneration
        val offset = if (more) state.collectionOffset else 0
        mutableState.value = state.copy(collectionKind = kind, collectionLoading = true, collectionError = null,
            artists = if (more) state.artists else emptyList(), albums = if (more) state.albums else emptyList())
        viewModelScope.launch {
            val result = runCatching {
                when (kind) {
                    "artist" -> repository.collectedArtistPage(offset)
                    "album" -> repository.collectedAlbumPage(offset)
                    else -> error("Unknown collection")
                }
            }
            if (request != collectionGeneration || repository.account.value?.userId != user) return@launch
            val page = result.getOrNull()
            val now = mutableState.value
            mutableState.value = now.copy(
                artists = if (kind == "artist") (now.artists + page?.items.orEmpty().filterIsInstance<local.salt.netease.ncmapi.model.Artist>()).distinctBy { it.id } else emptyList(),
                albums = if (kind == "album") (now.albums + page?.items.orEmpty().filterIsInstance<local.salt.netease.ncmapi.model.Album>()).distinctBy { it.id } else emptyList(),
                collectionOffset = offset + (page?.items?.size ?: 0),
                collectionHasMore = page?.hasMore == true && page.items.isNotEmpty(),
                collectionLoading = false,
                collectionError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun captureAccountScope() = repository.captureAccountScope()

    fun updateCollection(kind: String, id: Long, subscribe: Boolean, scope: local.salt.netease.ncmapi.session.SessionInfo?) {
        if (scope?.accountId == null) return
        if (scope != repository.captureAccountScope()) return
        if (id <= 0 || mutableState.value.operationPending) return
        performWrite {
            val result = runCatching {
                when (kind) {
                    "artist" -> repository.setArtistCollection(id, subscribe, scope)
                    "album" -> repository.setAlbumCollection(id, subscribe, scope)
                    else -> error("Unknown collection")
                }
            }
            if (repository.captureAccountScope() != scope) return@performWrite
            mutableState.value = mutableState.value.copy(collectionError = result.exceptionOrNull()?.let(ErrorMapper::message))
            if (result.isSuccess) loadCollection(kind)
        }
    }

    fun updatePlaylistField(field: String, value: String, scope: local.salt.netease.ncmapi.session.SessionInfo?) {
        val detail = mutableState.value.detail ?: return
        if (scope?.accountId == null) return
        if (scope != repository.captureAccountScope()) return
        val id = detail.playlist.id
        if (id <= 0 || !detail.playlist.createdByMe || mutableState.value.operationPending) return
        performWrite {
            val result = runCatching {
                when (field) {
                    "name" -> repository.updatePlaylistName(id, value, scope)
                    "description" -> repository.updatePlaylistDescription(id, value, scope)
                    "tags" -> repository.updatePlaylistTags(id, value.split(';').map(String::trim).filter(String::isNotEmpty), scope)
                    "import" -> {
                        val ids = value.split(Regex("[,;\\s]+")).filter { it.isNotBlank() }.map { it.toLong() }
                        require(ids.isNotEmpty() && ids.size <= 100 && ids.all { it > 0 } && ids.distinct().size == ids.size)
                        repository.importPlaylistSongIds(id, ids, scope)
                    }
                    "order" -> {
                        require(detail.loadedCount == detail.totalCount)
                        val sorted = when (value) {
                            "name" -> detail.songs.sortedBy { it.title }
                            "reverse" -> detail.songs.reversed()
                            else -> error("Unknown order")
                        }
                        repository.reorderPlaylistTracks(id, sorted.map { it.songId }, scope)
                    }
                    else -> error("Unknown playlist field")
                }
            }
            if (repository.captureAccountScope() != scope) return@performWrite
            mutableState.value = mutableState.value.copy(detailError = result.exceptionOrNull()?.let(ErrorMapper::message))
            if (result.isSuccess) {
                if (mutableState.value.detail?.playlist?.id == id) openPlaylist(id)
                refresh()
            }
        }
    }

    fun createPlaylist(name: String) {
        if (name.isBlank()) return
        performWrite { identity ->
            val result = runCatching { repository.createPlaylist(name) }
            if (identity != repository.libraryIdentity()) return@performWrite
            mutableState.value = mutableState.value.copy(
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
            if (result.isSuccess) refresh()
        }
    }

    fun deletePlaylist(id: Long) {
        performWrite { identity ->
            val result = runCatching { repository.deletePlaylist(id) }
            if (identity != repository.libraryIdentity()) return@performWrite
            mutableState.value = mutableState.value.copy(
                detail = if (mutableState.value.detail?.playlist?.id == id) null else mutableState.value.detail,
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
            if (result.isSuccess) refresh()
        }
    }

    fun setSubscribed(id: Long, subscribed: Boolean) {
        performWrite { identity ->
            val result = runCatching { repository.setPlaylistSubscribed(id, subscribed) }
            if (identity != repository.libraryIdentity()) return@performWrite
            mutableState.value = mutableState.value.copy(
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
            if (result.isSuccess) refresh()
        }
    }

    fun addSongs(id: Long, songs: List<SongUi>) {
        if (songs.isEmpty()) return
        performWrite { identity ->
            val result = runCatching { repository.addSongsToPlaylist(id, songs) }
            if (identity != repository.libraryIdentity()) return@performWrite
            mutableState.value = mutableState.value.copy(
                detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
            if (result.isSuccess) openPlaylist(id)
        }
    }

    fun removeSongs(id: Long, songs: List<SongUi>) {
        if (songs.isEmpty()) return
        performWrite { identity ->
            if (id == LIKED_PLAYLIST_ID) {
                val result = runCatching {
                    for (song in songs) {
                        if (identity != repository.libraryIdentity()) return@performWrite
                        repository.setLiked(song, false, identity.session)
                    }
                }
                if (identity != repository.libraryIdentity()) return@performWrite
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
                if (identity != repository.libraryIdentity()) return@performWrite
                mutableState.value = mutableState.value.copy(
                    detailError = result.exceptionOrNull()?.let(ErrorMapper::message),
                )
                if (result.isSuccess) openPlaylist(id)
            }
        }
    }

    private fun performWrite(block: suspend (LibraryIdentity) -> Unit) {
        val identity = requestedAccount ?: repository.libraryIdentity()
        if (!identity.ready || identity != repository.libraryIdentity()) return
        pendingWrites++
        mutableState.value = mutableState.value.copy(operationPending = true)
        viewModelScope.launch {
            try {
                if (identity == repository.libraryIdentity()) block(identity)
            } finally {
                if (identity == repository.libraryIdentity()) {
                    pendingWrites--
                    mutableState.value = mutableState.value.copy(operationPending = pendingWrites > 0)
                }
            }
        }
    }

    companion object {
        const val PAGE_SIZE = 500
        const val LIKED_PLAYLIST_ID = -2L
    }
}

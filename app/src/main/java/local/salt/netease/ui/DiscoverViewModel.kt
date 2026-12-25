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
import local.salt.netease.ui.model.DiscoverUiState
import local.salt.netease.ui.model.DiscoveryExtras
import local.salt.netease.ui.model.DiscoverySection
import local.salt.netease.ncmapi.model.RoamingMode
import local.salt.netease.ui.model.RoamResult
import local.salt.netease.ui.model.SongUi

class DiscoverViewModel(
    private val repository: BridgeRepository,
) : ViewModel() {
    private val mutableState = MutableStateFlow(DiscoverUiState())
    val state: StateFlow<DiscoverUiState> = mutableState.asStateFlow()
    private var generation = 0L
    private var requestedAccount: Long? = null
    private var initialized = false
    private var roamGeneration = 0L
    private var personalFmGeneration = 0L
    private var dailyGeneration = 0L
    private var extraGeneration = 0L
    private var previewGeneration = 0L
    private val consumedExtraCursors = mutableSetOf<Long>()

    init {
        viewModelScope.launch {
            repository.account.collect { account ->
                if (!initialized || requestedAccount != account?.userId) {
                    generation++
                    dailyGeneration++
                    extraGeneration++
                    previewGeneration++
                    roamGeneration++
                    personalFmGeneration++
                    initialized = true
                    requestedAccount = account?.userId
                    mutableState.value = DiscoverUiState(handoff = mutableState.value.handoff)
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
        refreshHomeNewMusic()
        val request = ++generation
        val dailyRequest = ++dailyGeneration
        mutableState.value = mutableState.value.copy(
            dailyLoading = true,
            dailyFeedbackPending = false,
            dailyError = null,
            recommendationError = null,
        )
        viewModelScope.launch {
            supervisorScope {
                val daily = async { runCatching { repository.dailySongs() } }
                val recommended = async { runCatching { repository.recommendedPlaylists() } }
                val hot = async { runCatching { repository.hotPlaylists() } }
                val rankings = async { runCatching { repository.rankings() } }
                val recentPlays = async { runCatching { repository.recentPlays() } }
                val recentSelections = async { runCatching { repository.recentSelections() } }
                val dailyResult = daily.await()
                val recommendedResult = recommended.await()
                val hotResult = hot.await()
                val rankingsResult = rankings.await()
                val recentPlaysResult = recentPlays.await()
                val recentSelectionsResult = recentSelections.await()
                if (request != generation) return@supervisorScope
                // Daily songs belong to the independent daily screen. Report every failed
                // homepage list by name; a list endpoint's 404 does not identify a removed song.
                val errors = listOf(
                    "推荐歌单" to recommendedResult.exceptionOrNull(),
                    "热门歌单" to hotResult.exceptionOrNull(),
                    "排行榜" to rankingsResult.exceptionOrNull(),
                ).mapNotNull { (section, error) ->
                    error?.let { "$section：${ErrorMapper.discoveryListMessage(it)}" }
                }
                mutableState.value = mutableState.value.copy(
                    dailySongs = if (dailyRequest == dailyGeneration) dailyResult.getOrNull() ?: mutableState.value.dailySongs else mutableState.value.dailySongs,
                    recommended = recommendedResult.getOrNull() ?: mutableState.value.recommended,
                    hot = hotResult.getOrNull() ?: mutableState.value.hot,
                    rankings = rankingsResult.getOrNull() ?: mutableState.value.rankings,
                    recentPlays = recentPlaysResult.getOrNull() ?: mutableState.value.recentPlays,
                    recentSelections = recentSelectionsResult.getOrNull()
                        ?: mutableState.value.recentSelections,
                    dailyLoading = if (dailyRequest == dailyGeneration) false else mutableState.value.dailyLoading,
                    dailyError = if (dailyRequest == dailyGeneration) dailyResult.exceptionOrNull()?.let(ErrorMapper::discoveryListMessage) else mutableState.value.dailyError,
                    recommendationError = errors.takeIf { it.isNotEmpty() }?.joinToString("\n"),
                )
            }
        }
    }

    /** Independent homepage previews never replace the active full discovery section. */
    private fun refreshHomeNewMusic() {
        val request = ++previewGeneration
        mutableState.value = mutableState.value.copy(homeNewMusicLoading = true, homeNewMusicError = null)
        viewModelScope.launch {
            supervisorScope {
                val songs = async { runCatching { repository.discoverExtras(DiscoverySection.NEW_SONGS).songs } }
                val albums = async { runCatching { repository.discoverExtras(DiscoverySection.NEW_ALBUMS).albums } }
                val songResult = songs.await()
                val albumResult = albums.await()
                if (request != previewGeneration) return@supervisorScope
                mutableState.value = mutableState.value.copy(
                    homeNewSongs = songResult.getOrNull() ?: mutableState.value.homeNewSongs,
                    homeNewAlbums = albumResult.getOrNull() ?: mutableState.value.homeNewAlbums,
                    homeNewMusicLoading = false,
                    homeNewMusicError = (songResult.exceptionOrNull() ?: albumResult.exceptionOrNull())?.let(ErrorMapper::message),
                )
            }
        }
    }

    fun loadRoam() {
        if (mutableState.value.roamLoading) return
        val request = ++roamGeneration
        mutableState.value = mutableState.value.copy(roamLoading = true)
        viewModelScope.launch {
            val mode = mutableState.value.roamMode
            val scene = mutableState.value.roamScene
            val result = runCatching { repository.personalRoamMode(mode, scene) }
            if (request != roamGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                roam = result.getOrNull()?.let { batch ->
                    batch.copy(songs = mergeBatches(mutableState.value.roam?.songs.orEmpty(), batch.songs))
                } ?: RoamResult(
                    supported = true,
                    songs = mutableState.value.roam?.songs.orEmpty(),
                    message = result.exceptionOrNull()?.let(ErrorMapper::message),
                ),
                roamLoading = false,
            )
        }
    }

    fun loadPersonalFm() {
        if (mutableState.value.personalFmLoading || mutableState.value.fmTrashPending) return
        val request = ++personalFmGeneration
        mutableState.value = mutableState.value.copy(personalFmLoading = true, personalFmError = null)
        viewModelScope.launch {
            val result = runCatching { repository.personalFm() }
            if (request != personalFmGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                personalFmSongs = result.getOrNull()?.let { mergeBatches(mutableState.value.personalFmSongs, it) } ?: mutableState.value.personalFmSongs,
                personalFmLoading = false,
                personalFmError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun trashFmSong(target: local.salt.netease.ui.model.FmTrashTarget) {
        val current = mutableState.value
        if (current.personalFmLoading || current.fmTrashPending ||
            current.personalFmSongs.none { it.songId == target.song.songId && it.entryId == target.song.entryId }) return
        if (repository.captureAccountScope() != target.scope || target.positionSeconds(repository.handoff.value) == null) {
            mutableState.value = current.copy(fmTrashMessage = "当前账号或播放歌曲已变化，请重新确认")
            return
        }
        val request = ++personalFmGeneration
        mutableState.value = current.copy(fmTrashPending = true, fmTrashMessage = null)
        viewModelScope.launch {
            val result = runCatching { repository.trashFmSong(target) }
            if (request != personalFmGeneration) return@launch
            val latest = mutableState.value
            mutableState.value = latest.copy(fmTrashPending = false,
                personalFmSongs = if (result.isSuccess) latest.personalFmSongs.filterNot { it.songId == target.song.songId } else latest.personalFmSongs,
                fmTrashMessage = result.exceptionOrNull()?.let(ErrorMapper::message)
                    ?: "已提交 FM 垃圾桶反馈，当前椒盐播放队列保持不变")
        }
    }

    fun selectRoamingMode(mode: RoamingMode, scene: String? = null) {
        if (mode == mutableState.value.roamMode && scene == mutableState.value.roamScene) return
        roamGeneration++
        mutableState.value = mutableState.value.copy(roamMode = mode, roamScene = scene, roam = null, roamLoading = false)
    }

    fun refreshDaily() {
        if (mutableState.value.dailyLoading || mutableState.value.dailyFeedbackPending) return
        val request = ++dailyGeneration
        mutableState.value = mutableState.value.copy(dailyLoading = true, dailyError = null)
        viewModelScope.launch {
            val result = runCatching { repository.refreshDailySongs() }
            if (request != dailyGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                dailySongs = result.getOrNull() ?: mutableState.value.dailySongs,
                dailyLoading = false, dailyError = result.exceptionOrNull()?.let(ErrorMapper::discoveryListMessage))
        }
    }

    /** The screen calls this only after the user confirms the account feedback. */
    fun dislikeDaily(song: SongUi, scope: local.salt.netease.ncmapi.session.SessionInfo?) {
        if (scope == null || repository.captureAccountScope() != scope) {
            mutableState.value = mutableState.value.copy(dailyError = "账号已变化或未登录，请重新确认")
            return
        }
        if (mutableState.value.dailyLoading || mutableState.value.dailyFeedbackPending ||
            mutableState.value.dailySongs.none { it.songId == song.songId }) return
        val request = ++dailyGeneration
        mutableState.value = mutableState.value.copy(dailyFeedbackPending = true, dailyError = null)
        viewModelScope.launch {
            val result = runCatching { repository.dislikeDailySong(song.songId, scope) }
            if (request != dailyGeneration) return@launch
            val previous = mutableState.value.dailySongs
            val next = if (result.isSuccess) {
                val replacement = result.getOrNull()
                previous.flatMap {
                    if (it.songId != song.songId) listOf(it)
                    else if (replacement != null && replacement.songId != song.songId &&
                        previous.none { current -> current.songId == replacement.songId })
                        listOf(replacement.copy(entryId = "daily:${replacement.songId}:feedback"))
                    else emptyList()
                }
            } else previous
            mutableState.value = mutableState.value.copy(dailySongs = next, dailyFeedbackPending = false,
                dailyError = result.exceptionOrNull()?.let(ErrorMapper::message))
        }
    }

    fun openDiscovery(section: DiscoverySection, selection: String? = null) {
        if (section == DiscoverySection.HISTORY && selection != null &&
            (mutableState.value.discoveryExtras.section != section || selection !in mutableState.value.discoveryExtras.choices)) return
        val request = ++extraGeneration
        consumedExtraCursors.clear()
        val choices = mutableState.value.discoveryExtras.takeIf { it.section == section }?.choices.orEmpty()
        mutableState.value = mutableState.value.copy(discoveryExtras =
            DiscoveryExtras(section = section, selected = selection, loading = true, choices = choices))
        viewModelScope.launch {
            val result = runCatching { repository.discoverExtras(section, selection) }
            if (request != extraGeneration) return@launch
            mutableState.value = mutableState.value.copy(discoveryExtras = result.getOrNull()
                ?: DiscoveryExtras(section = section, selected = selection, choices = choices,
                    error = result.exceptionOrNull()?.let(ErrorMapper::message)))
        }
    }

    fun loadMoreDiscovery() {
        val original = mutableState.value.discoveryExtras
        val section = original.section ?: return
        val cursor = original.nextCursor ?: return
        if (original.loading || original.loadingMore || cursor in consumedExtraCursors) return
        val request = ++extraGeneration
        mutableState.value = mutableState.value.copy(discoveryExtras = original.copy(loadingMore = true, moreError = null))
        viewModelScope.launch {
            val result = runCatching { repository.discoverMore(section, original.selected, cursor) }
            if (request != extraGeneration) return@launch
            val page = result.getOrNull()
            if (page != null) consumedExtraCursors.add(cursor)
            val songs = (original.songs + page?.songs.orEmpty()).distinctBy { it.songId }
            val playlists = (original.playlists + page?.playlists.orEmpty()).distinctBy { it.id }
            val madeProgress = songs.size > original.songs.size || playlists.size > original.playlists.size
            val next = if (page == null) cursor else page.nextCursor?.takeIf {
                it !in consumedExtraCursors && madeProgress && songs.size + playlists.size < 500
            }
            mutableState.value = mutableState.value.copy(discoveryExtras = original.copy(
                songs = songs, playlists = playlists, nextCursor = next, loadingMore = false,
                moreError = result.exceptionOrNull()?.let(ErrorMapper::message),
            ))
        }
    }

    private fun mergeBatches(previous: List<SongUi>, next: List<SongUi>): List<SongUi> =
        (previous + next).distinctBy { it.songId }.takeLast(120)

    fun playDaily() = playFrom(mutableState.value.dailySongs.distinctBy { it.songId }, 0)

    fun playPersonalFm() = playFrom(mutableState.value.personalFmSongs, 0)

    fun playSong(song: SongUi) {
        if (!song.playable) return
        val accountId = requestedAccount
        viewModelScope.launch {
            val result = runCatching { repository.playQueue(listOf(song), 0) }
            if (requestedAccount != accountId) return@launch
            mutableState.value = mutableState.value.copy(
                playbackError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun playFrom(songs: List<SongUi>, startIndex: Int) {
        if (songs.isEmpty() || startIndex !in songs.indices) return
        val accountId = requestedAccount
        viewModelScope.launch {
            val result = runCatching { repository.playQueue(songs, startIndex) }
            if (requestedAccount != accountId) return@launch
            mutableState.value = mutableState.value.copy(
                playbackError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }
}

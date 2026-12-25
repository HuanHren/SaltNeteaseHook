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

    init {
        viewModelScope.launch {
            repository.account.collect { account ->
                if (!initialized || requestedAccount != account?.userId) {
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
        val request = ++generation
        mutableState.value = mutableState.value.copy(
            dailyLoading = true,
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
                val errors = listOfNotNull(
                    dailyResult.exceptionOrNull(),
                    recommendedResult.exceptionOrNull(),
                    hotResult.exceptionOrNull(),
                    rankingsResult.exceptionOrNull(),
                )
                mutableState.value = mutableState.value.copy(
                    dailySongs = dailyResult.getOrNull() ?: mutableState.value.dailySongs,
                    recommended = recommendedResult.getOrNull() ?: mutableState.value.recommended,
                    hot = hotResult.getOrNull() ?: mutableState.value.hot,
                    rankings = rankingsResult.getOrNull() ?: mutableState.value.rankings,
                    recentPlays = recentPlaysResult.getOrNull() ?: mutableState.value.recentPlays,
                    recentSelections = recentSelectionsResult.getOrNull()
                        ?: mutableState.value.recentSelections,
                    dailyLoading = false,
                    dailyError = dailyResult.exceptionOrNull()?.let(ErrorMapper::message),
                    recommendationError = errors.firstOrNull()?.let(ErrorMapper::message),
                )
            }
        }
    }

    fun loadRoam() {
        if (mutableState.value.roamLoading) return
        val request = ++roamGeneration
        mutableState.value = mutableState.value.copy(roamLoading = true)
        viewModelScope.launch {
            val result = runCatching { repository.personalRoam() }
            if (request != roamGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                roam = result.getOrNull() ?: RoamResult(
                    supported = true,
                    message = ErrorMapper.message(result.exceptionOrNull()!!),
                ),
                roamLoading = false,
            )
        }
    }

    fun loadPersonalFm() {
        if (mutableState.value.personalFmLoading) return
        val request = ++personalFmGeneration
        mutableState.value = mutableState.value.copy(personalFmLoading = true, personalFmError = null)
        viewModelScope.launch {
            val result = runCatching { repository.personalFm() }
            if (request != personalFmGeneration) return@launch
            mutableState.value = mutableState.value.copy(
                personalFmSongs = result.getOrNull() ?: mutableState.value.personalFmSongs,
                personalFmLoading = false,
                personalFmError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun playDaily() = playFrom(mutableState.value.dailySongs, 0)

    fun playPersonalFm() = playFrom(mutableState.value.personalFmSongs, 0)

    fun playSong(song: SongUi) {
        if (!song.playable) return
        viewModelScope.launch {
            val result = runCatching { repository.playQueue(listOf(song), 0) }
            mutableState.value = mutableState.value.copy(
                playbackError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }

    fun playFrom(songs: List<SongUi>, startIndex: Int) {
        if (songs.isEmpty() || startIndex !in songs.indices) return
        viewModelScope.launch {
            val result = runCatching { repository.playQueue(songs, startIndex) }
            mutableState.value = mutableState.value.copy(
                playbackError = result.exceptionOrNull()?.let(ErrorMapper::message),
            )
        }
    }
}

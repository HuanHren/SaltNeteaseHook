package local.salt.netease.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.ErrorMapper
import local.salt.netease.ui.model.HeartModeBatch
import local.salt.netease.ui.model.PlaylistDetailUi

data class HeartModeState(
    val seedId: Long?,
    val loading: Boolean = false,
    val batch: HeartModeBatch? = null,
    val message: String? = null,
)

/** A preview is never a command to replace the active native queue. */
class HeartModeSession(
    private val repository: BridgeRepository,
    private val accountId: Long,
    private val playlist: PlaylistDetailUi,
) {
    private val mutable = MutableStateFlow(HeartModeState(playlist.songs.firstOrNull { it.playable }?.songId))
    val state: StateFlow<HeartModeState> = mutable.asStateFlow()

    fun selectSeed(id: Long) {
        if (!mutable.value.loading && playlist.songs.any { it.songId == id && it.playable }) {
            mutable.value = HeartModeState(seedId = id)
        }
    }

    suspend fun load() {
        val current = mutable.value
        val seed = current.seedId ?: return
        if (current.loading || repository.account.value?.userId != accountId || playlist.playlist.id <= 0) return
        mutable.value = current.copy(loading = true, batch = null, message = null)
        try {
            val batch = repository.heartModeBatch(accountId, playlist.playlist.id, seed)
            if (repository.account.value?.userId != accountId || batch.accountId != accountId ||
                batch.playlistId != playlist.playlist.id || batch.seedSongId != seed) return
            mutable.value = HeartModeState(seed, batch = batch,
                message = if (batch.songs.none { it.playable }) "服务未返回可播放的心动歌曲" else null)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            mutable.value = HeartModeState(seed, message = "心动模式暂不可用：${ErrorMapper.message(error)}")
        } finally {
            mutable.value = mutable.value.copy(loading = false)
        }
    }

    suspend fun play() {
        val current = mutable.value
        val batch = current.batch ?: return
        if (current.loading || repository.account.value?.userId != accountId || batch.songs.none { it.playable }) return
        mutable.value = current.copy(loading = true, message = null)
        try {
            repository.playHeartModeBatch(batch)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            mutable.value = current.copy(message = "播放交接未完成：${ErrorMapper.message(error)}")
        } finally {
            mutable.value = mutable.value.copy(loading = false)
        }
    }
}

package local.salt.netease.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.ExperimentalCoroutinesApi
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.FakeBridgeRepository
import local.salt.netease.ui.model.AccountUi
import local.salt.netease.ui.model.HeartModeBatch
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class HeartModeSessionTest {
    private val song = SongUi("seed", 7, "synthetic", "", "", null, 100, true)
    private val playlist = PlaylistDetailUi(PlaylistUi(10, "fixture", null, 1, "test", true, false),
        listOf(song), 1, 1, 0)
    private val fake = FakeBridgeRepository().apply { account.value = AccountUi(3, "test", null, false) }

    @Test fun loadingNeverSubmitsQueueUntilExplicitPlay() = runTest {
        var loads = 0
        var plays = 0
        val repository = object : BridgeRepository by fake {
            override suspend fun heartModeBatch(accountId: Long, playlistId: Long, seedSongId: Long): HeartModeBatch {
                loads++
                return HeartModeBatch(accountId, 1, playlistId, seedSongId, listOf(song))
            }
            override suspend fun playHeartModeBatch(batch: HeartModeBatch) { plays++ }
        }
        val session = HeartModeSession(repository, 3, playlist)
        session.selectSeed(999)
        assertEquals(7L, session.state.value.seedId)
        session.play()
        assertEquals(0, plays)
        session.load()
        assertEquals(1, loads)
        assertEquals(0, plays)
        assertEquals(listOf(song), session.state.value.batch?.songs)
        session.play()
        assertEquals(1, plays)
        fake.account.value = AccountUi(4, "different", null, false)
        session.play()
        assertEquals(1, plays)
    }

    @Test fun resultForOldAccountIsDiscardedAndNeverPlayable() = runTest {
        val pending = CompletableDeferred<HeartModeBatch>()
        var plays = 0
        val repository = object : BridgeRepository by fake {
            override suspend fun heartModeBatch(accountId: Long, playlistId: Long, seedSongId: Long) = pending.await()
            override suspend fun playHeartModeBatch(batch: HeartModeBatch) { plays++ }
        }
        val session = HeartModeSession(repository, 3, playlist)
        val job = launch { session.load() }
        runCurrent()
        fake.account.value = null
        pending.complete(HeartModeBatch(3, 1, 10, 7, listOf(song)))
        job.join()
        assertNull(session.state.value.batch)
        assertFalse(session.state.value.loading)
        session.play()
        assertEquals(0, plays)
    }
}

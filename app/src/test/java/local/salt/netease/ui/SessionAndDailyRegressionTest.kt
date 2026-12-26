package local.salt.netease.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.FakeBridgeRepository
import local.salt.netease.ui.model.AccountUi
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.SongUi
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SessionAndDailyRegressionTest {
    private val fake = FakeBridgeRepository().apply {
        account.value = AccountUi(42, "fixture", null, false)
        accountSessions.value = SessionInfo(42, 1, true)
    }
    private val song = SongUi("fm:1", 1, "one", "", "", null, 1000, true)
    @Before fun setMain() = Dispatchers.setMain(UnconfinedTestDispatcher())
    @After fun resetMain() = Dispatchers.resetMain()

    @Test fun slowRankingsCannotBlockDailyOrOverwriteManualRefresh() = runTest {
        val ranking = CompletableDeferred<Unit>()
        val next = song.copy(songId = 2, entryId = "daily:2")
        val repository = object : BridgeRepository by fake {
            override suspend fun rankings() = ranking.await().let { fake.rankings() }
            override suspend fun dailySongs() = listOf(song)
            override suspend fun refreshDailySongs() = listOf(next)
        }
        val vm = DiscoverViewModel(repository)
        advanceUntilIdle()
        try {
            assertFalse(vm.state.value.dailyLoading)
            assertEquals(listOf(song), vm.state.value.dailySongs)
            vm.refreshDaily()
            advanceUntilIdle()
        } finally {
            ranking.complete(Unit)
        }
        advanceUntilIdle()
        assertEquals(listOf(next), vm.state.value.dailySongs)
    }

    @Test fun sameAccountReloginDiscardsPendingFmAndOldDailyList() = runTest {
        val fm = CompletableDeferred<List<SongUi>>()
        fake.personalFmImpl = { fm.await() }
        val repository = object : BridgeRepository by fake {
            override suspend fun dailySongs() = if (accountSessions.value.generation == 1L) listOf(song) else emptyList()
        }
        val vm = DiscoverViewModel(repository)
        advanceUntilIdle()
        assertEquals(listOf(song), vm.state.value.dailySongs)
        vm.loadPersonalFm()
        advanceUntilIdle()
        fake.accountSessions.value = SessionInfo(42, 2, true)
        fm.complete(listOf(song))
        advanceUntilIdle()
        assertTrue(vm.state.value.personalFmSongs.isEmpty())
        assertFalse(vm.state.value.personalFmLoading)
        assertTrue(vm.state.value.dailySongs.isEmpty())
    }

    @Test fun sameAccountReloginDiscardsPendingPlaylistAndOldLikes() = runTest {
        fake.likedSongsResult = listOf(song)
        val playlist = CompletableDeferred<PlaylistDetailUi>()
        fake.detailImpl = { _, _, _ -> playlist.await() }
        val vm = LibraryViewModel(fake)
        advanceUntilIdle()
        assertEquals(listOf(song), vm.state.value.likedSongs)
        vm.openPlaylist(1)
        advanceUntilIdle()
        fake.likedSongsResult = emptyList()
        fake.accountSessions.value = SessionInfo(42, 2, true)
        playlist.complete(PlaylistDetailUi(fake.likedPlaylist, listOf(song), 1, 1, 0))
        advanceUntilIdle()
        assertNull(vm.state.value.detail)
        assertFalse(vm.state.value.detailLoading)
        assertTrue(vm.state.value.likedSongs.isEmpty())
    }

    @Test fun rowSelectionAndExplicitPlayAllSubmitDifferentQueues() = runTest {
        val next = song.copy(songId = 2, entryId = "daily:2")
        val submissions = mutableListOf<Pair<List<SongUi>, Int>>()
        val repository = object : BridgeRepository by fake {
            override suspend fun dailySongs() = listOf(song, next)
            override suspend fun playQueue(songs: List<SongUi>, startIndex: Int) {
                submissions.add(songs to startIndex)
            }
        }
        val vm = DiscoverViewModel(repository)
        advanceUntilIdle()
        vm.playSong(next)
        vm.playDaily()
        advanceUntilIdle()
        assertEquals(listOf(listOf(next) to 0, listOf(song, next) to 0), submissions)
    }

    @Test fun unlikingBatchStopsBeforeWritingForNextAccount() = runTest {
        val pending = CompletableDeferred<Unit>()
        val calls = mutableListOf<Long>()
        fake.likeImpl = { item, _ ->
            calls.add(item.songId)
            pending.await()
        }
        val vm = LibraryViewModel(fake)
        advanceUntilIdle()
        vm.removeSongs(LibraryViewModel.LIKED_PLAYLIST_ID, listOf(song, song.copy(songId = 2)))
        advanceUntilIdle()
        assertEquals(listOf(1L), calls)
        fake.accountSessions.value = SessionInfo(43, 2, true)
        fake.account.value = AccountUi(43, "second", null, false)
        pending.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf(1L), calls)
        assertNull(vm.state.value.detail)
        assertFalse(vm.state.value.operationPending)
    }

    @Test fun sessionCannotRefreshPrivateListsUnderUnrelatedProfile() = runTest {
        val profiles = mutableListOf<Long?>()
        val repository = object : BridgeRepository by fake {
            override suspend fun likedSongs(): List<SongUi> {
                profiles.add(account.value?.userId)
                return listOf(song)
            }
        }
        val vm = LibraryViewModel(repository)
        advanceUntilIdle()
        fake.accountSessions.value = SessionInfo(null, 2, true)
        advanceUntilIdle()
        assertTrue(vm.state.value.likedSongs.isEmpty())
        fake.accountSessions.value = SessionInfo(43, 2, true)
        advanceUntilIdle()
        vm.refresh()
        advanceUntilIdle()
        assertEquals(listOf(42L), profiles)
        fake.account.value = AccountUi(43, "second", null, false)
        advanceUntilIdle()
        assertEquals(listOf(42L, 43L), profiles)
    }
}

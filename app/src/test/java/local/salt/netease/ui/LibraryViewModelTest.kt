package local.salt.netease.ui

import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.delay
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import local.salt.netease.ui.data.FakeBridgeRepository
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.PlaylistUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.Before
import org.junit.After

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryViewModelTest {
    @Before
    fun setMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun resetMainDispatcher() {
        Dispatchers.resetMain()
    }

    @Test
    fun failedLikeRestoresOptimisticValue() = runTest {
        val repository = FakeBridgeRepository()
        val viewModel = LibraryViewModel(repository)
        val song = SongUi("s1", 1, "Song", "artist", "album", null, 1000, true, liked = false)
        repository.detailSongs = listOf(song)
        viewModel.openPlaylist(1)
        advanceUntilIdle()
        repository.likeError = IllegalStateException("write failed")
        viewModel.toggleLiked(song)
        advanceUntilIdle()
        assertEquals(false, viewModel.state.value.detail?.songs?.single()?.liked)
        assertNotNull(viewModel.state.value.detailError)
    }

    @Test
    fun rapidLikeOnlyLatestOperationCanChangeState() = runTest {
        val repository = FakeBridgeRepository()
        val viewModel = LibraryViewModel(repository)
        val song = SongUi("s1", 1, "Song", "artist", "album", null, 1000, true, liked = false)
        repository.detailSongs = listOf(song)
        viewModel.openPlaylist(1)
        advanceUntilIdle()
        var calls = 0
        repository.likeImpl = { _, _ ->
            if (calls++ == 0) {
                delay(200)
                throw IllegalStateException("old failure")
            }
        }
        viewModel.toggleLiked(song)
        viewModel.toggleLiked(song.copy(liked = true))
        advanceUntilIdle()
        assertEquals(false, viewModel.state.value.detail?.songs?.single()?.liked)
        assertEquals(null, viewModel.state.value.detailError)
    }

    @Test
    fun accountChangeClearsPreviousLikedSongs() = runTest {
        val repository = FakeBridgeRepository()
        val song = SongUi("s1", 1, "Song", "artist", "album", null, 1000, true, liked = true)
        repository.likedSongsResult = listOf(song)
        repository.account.value = local.salt.netease.ui.model.AccountUi(42, "A", null, false)
        val viewModel = LibraryViewModel(repository)
        advanceUntilIdle()
        assertEquals(1, viewModel.state.value.likedSongs.size)
        repository.account.value = null
        advanceUntilIdle()
        assertEquals(0, viewModel.state.value.likedSongs.size)
        assertEquals(0, viewModel.state.value.likedIds.size)
    }

    @Test
    fun slowPlaylistCannotOverwriteLikedDetail() = runTest {
        val repository = FakeBridgeRepository()
        val viewModel = LibraryViewModel(repository)
        advanceUntilIdle()
        val slow = CompletableDeferred<PlaylistDetailUi>()
        repository.detailImpl = { _, _, _ -> slow.await() }

        viewModel.openPlaylist(1)
        runCurrent()
        viewModel.openLiked()
        assertEquals(LibraryViewModel.LIKED_PLAYLIST_ID,
            viewModel.state.value.detail?.playlist?.id)

        slow.complete(PlaylistDetailUi(
            PlaylistUi(1, "Old", null, 0, "other", false, false),
            emptyList(), 0, 0, 0,
        ))
        advanceUntilIdle()
        assertEquals(LibraryViewModel.LIKED_PLAYLIST_ID,
            viewModel.state.value.detail?.playlist?.id)
        assertEquals(false, viewModel.state.value.detailLoading)
    }
}

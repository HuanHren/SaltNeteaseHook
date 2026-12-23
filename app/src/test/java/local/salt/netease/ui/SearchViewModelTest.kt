package local.salt.netease.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.resetMain
import local.salt.netease.ui.data.FakeBridgeRepository
import local.salt.netease.ui.model.SearchPage
import local.salt.netease.ui.model.SearchType
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.ArtistUi
import local.salt.netease.ui.model.AlbumUi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.Before
import org.junit.After

@OptIn(ExperimentalCoroutinesApi::class)
class SearchViewModelTest {
    @Before
    fun setMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun resetMainDispatcher() {
        Dispatchers.resetMain()
    }

    @Test
    fun lateResultCannotOverwriteNewerQuery() = runTest {
        val repository = FakeBridgeRepository()
        repository.searchImpl = { query, _, _, _ ->
            if (query == "周") delay(500)
            SearchPage(songs = listOf(SongUi(query, 1, query, "artist", "album", null, 1000, true)),
                totalCount = 1, nextOffset = -1)
        }
        val viewModel = SearchViewModel(repository)
        viewModel.onQueryChange("周")
        viewModel.submit()
        viewModel.onQueryChange("周杰伦")
        viewModel.submit()
        advanceTimeBy(600)
        assertEquals("周杰伦", viewModel.state.value.submittedQuery)
        assertEquals("周杰伦", viewModel.state.value.result?.songs?.single()?.title)
    }

    @Test
    fun loadMoreAppendsNextPage() = runTest {
        val repository = FakeBridgeRepository()
        repository.searchImpl = { _, _, offset, _ ->
            SearchPage(
                songs = listOf(SongUi("song:$offset", offset.toLong(), "Song$offset", "a", "b", null, 1000, true)),
                totalCount = 100,
                nextOffset = if (offset == 0) 50 else -1,
            )
        }
        val viewModel = SearchViewModel(repository)
        viewModel.onQueryChange("salt")
        viewModel.submit()
        advanceUntilIdle()
        viewModel.loadMore()
        advanceUntilIdle()
        assertEquals(2, viewModel.state.value.result?.songs?.size)
        assertEquals(listOf("salt:0", "salt:50"), repository.searchCalls)
    }

    @Test
    fun historyCanBeRemovedAndCleared() = runTest {
        val repository = FakeBridgeRepository()
        repository.addSearchHistory("one")
        repository.addSearchHistory("two")
        val viewModel = SearchViewModel(repository)
        viewModel.removeHistory("one")
        assertEquals(listOf("two"), viewModel.state.value.history)
        viewModel.clearHistory()
        assertTrue(viewModel.state.value.history.isEmpty())
    }

    @Test
    fun blankQueryDoesNotSearch() = runTest {
        val repository = FakeBridgeRepository()
        val viewModel = SearchViewModel(repository)
        viewModel.submit()
        assertTrue(repository.searchCalls.isEmpty())
    }

    @Test
    fun loadMoreKeepsArtistAndAlbumResults() = runTest {
        val repository = FakeBridgeRepository()
        repository.searchImpl = { _, _, offset, _ ->
            SearchPage(
                artists = listOf(ArtistUi(offset.toLong(), "Artist$offset", null, 1, 1)),
                albums = listOf(AlbumUi(offset.toLong(), "Album$offset", "A", null, 1)),
                totalCount = 100,
                nextOffset = if (offset == 0) 50 else -1,
            )
        }
        val viewModel = SearchViewModel(repository)
        viewModel.onQueryChange("salt")
        viewModel.submit()
        advanceUntilIdle()
        viewModel.loadMore()
        advanceUntilIdle()
        assertEquals(2, viewModel.state.value.result?.artists?.size)
        assertEquals(2, viewModel.state.value.result?.albums?.size)
    }
}

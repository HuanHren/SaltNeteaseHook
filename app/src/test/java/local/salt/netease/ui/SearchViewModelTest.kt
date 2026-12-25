package local.salt.netease.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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
import local.salt.netease.ui.model.AccountUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ui.screen.searchResultKey
import local.salt.netease.ui.screen.KeyedSheetContent
import local.salt.netease.ui.screen.SheetContentKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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

    @Test fun lateInitializationDoesNotEraseSubmittedSearch() = runTest {
        val repository = FakeBridgeRepository()
        val gate = CompletableDeferred<Unit>()
        repository.hotSearchLookup = { gate.await(); listOf("hot") }
        repository.searchImpl = { query, _, _, _ ->
            SearchPage(songs = listOf(SongUi(query, 1, query, "a", "b", null, 1000, true)), totalCount = 1, nextOffset = -1)
        }
        val viewModel = SearchViewModel(repository)
        viewModel.onQueryChange("current")
        viewModel.submit()
        assertEquals("current", viewModel.state.value.result?.songs?.single()?.title)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals("current", viewModel.state.value.submittedQuery)
        assertEquals("current", viewModel.state.value.result?.songs?.single()?.title)
        assertEquals(listOf("hot"), viewModel.state.value.hot)
    }

    @Test fun oldHistoryReadCannotPublishAfterNewerSearch() = runTest {
        val repository = FakeBridgeRepository()
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        repository.historyLookup = {
            if (repository.history.firstOrNull() == "old") {
                started.complete(Unit)
                withContext(NonCancellable) { gate.await() }
                listOf("old")
            } else repository.history.toList()
        }
        repository.searchImpl = { query, _, _, _ ->
            SearchPage(songs = listOf(SongUi(query, 1, query, "a", "b", null, 1000, true)), totalCount = 1, nextOffset = -1)
        }
        val viewModel = SearchViewModel(repository)
        viewModel.onQueryChange("old")
        viewModel.submit()
        started.await()
        viewModel.onQueryChange("new")
        viewModel.submit()
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals("new", viewModel.state.value.submittedQuery)
        assertEquals("new", viewModel.state.value.result?.songs?.single()?.title)
        assertEquals("new", viewModel.state.value.history.first())
    }

    @Test fun accountGenerationChangeClearsPrivateHistoryAndLateResult() = runTest {
        val repository = FakeBridgeRepository()
        repository.account.value = AccountUi(42, "A", null, false)
        repository.accountSessions.value = SessionInfo(42, 1, true)
        repository.historyLookup = { if (repository.accountSessions.value.generation == 1L) listOf("private A") else listOf("new scope") }
        val gate = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        repository.searchImpl = { query, _, _, _ ->
            started.complete(Unit)
            withContext(NonCancellable) { gate.await() }
            SearchPage(songs = listOf(SongUi(query, 1, query, "a", "b", null, 1000, true)), totalCount = 1, nextOffset = -1)
        }
        val viewModel = SearchViewModel(repository)
        advanceUntilIdle()
        assertEquals(listOf("private A"), viewModel.state.value.history)
        viewModel.onQueryChange("old private query")
        viewModel.submit()
        started.await()
        repository.accountSessions.value = SessionInfo(42, 2, true)
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(listOf("new scope"), viewModel.state.value.history)
        assertEquals("", viewModel.state.value.query)
        assertNull(viewModel.state.value.result)
    }

    @Test fun multimatchDuplicateIdsAcrossKindsAreDistinctAndFirstPageDeduped() = runTest {
        val repository = FakeBridgeRepository()
        val artist = ArtistUi(1, "Artist", null, 1, 1)
        val album = AlbumUi(1, "Album", "A", null, 1)
        val playlist = PlaylistUi(1, "Playlist", null, 1, "A", false, false)
        repository.searchImpl = { _, _, _, _ -> SearchPage(artists = listOf(artist,artist), albums = listOf(album,album),
            playlists = listOf(playlist,playlist), totalCount = 3, nextOffset = -1) }
        val viewModel = SearchViewModel(repository)
        viewModel.onTypeChange(SearchType.All)
        viewModel.onQueryChange("current")
        viewModel.submit()
        advanceUntilIdle()
        val page = requireNotNull(viewModel.state.value.result)
        assertEquals(1, page.artists.size)
        assertEquals(1, page.albums.size)
        assertEquals(1, page.playlists.size)
        assertEquals(4, listOf("song", "artist", "album", "playlist").map { searchResultKey(it, 1) }.toSet().size)
    }

    @Test fun sheetPayloadHiddenAcrossSongAccountAndGeneration() {
        val original = SheetContentKey(9, 42, SessionInfo(42, 1, true))
        val payload = KeyedSheetContent(original, "fixture")
        assertEquals("fixture", payload.visibleFor(original))
        assertNull(payload.visibleFor(original.copy(songId = 10)))
        assertNull(payload.visibleFor(original.copy(userId = 43, session = SessionInfo(43, 2, true))))
        assertNull(payload.visibleFor(original.copy(session = SessionInfo(42, 2, true))))
        assertNull(payload.visibleFor(original.copy(userId = null, session = SessionInfo(null, 3, false))))
    }
}

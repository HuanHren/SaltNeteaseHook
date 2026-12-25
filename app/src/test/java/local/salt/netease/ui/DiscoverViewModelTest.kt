package local.salt.netease.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.setMain
import local.salt.netease.ui.data.FakeBridgeRepository
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.RoamResult
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DiscoverViewModelTest {
    @Before
    fun setMainDispatcher() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
    }

    @After
    fun resetMainDispatcher() {
        Dispatchers.resetMain()
    }

    @Test
    fun oneFailedSectionDoesNotCancelOtherRecommendations() = runTest {
        val repository = FakeBridgeRepository()
        repository.dailyError = IllegalStateException("daily unavailable")
        repository.recommendedResult = listOf(PlaylistUi(1, "Recommended", null, 3, "N", false, false))
        val viewModel = DiscoverViewModel(repository)
        viewModel.refresh()
        advanceUntilIdle()
        assertEquals(1, viewModel.state.value.recommended.size)
        assertNotNull(viewModel.state.value.dailyError)
    }

    @Test
    fun fmAndRoamClearTheirOwnLoadingStates() = runTest {
        val repository = FakeBridgeRepository()
        val fmResult = CompletableDeferred<List<local.salt.netease.ui.model.SongUi>>()
        repository.personalFmImpl = { fmResult.await() }
        repository.personalRoamImpl = { RoamResult(supported = true) }
        val viewModel = DiscoverViewModel(repository)

        viewModel.loadPersonalFm()
        viewModel.loadRoam()
        runCurrent()
        assertTrue(viewModel.state.value.personalFmLoading)
        assertFalse(viewModel.state.value.roamLoading)

        fmResult.complete(emptyList())
        advanceUntilIdle()
        assertFalse(viewModel.state.value.personalFmLoading)
    }

    @Test
    fun fmNextBatchDeduplicatesAndLogoutDiscardsInflightResult() = runTest {
        val repository = FakeBridgeRepository()
        repository.account.value = local.salt.netease.ui.model.AccountUi(1, "one", null, false)
        val first = local.salt.netease.ui.model.SongUi("fm:1", 1, "one", "", "", null, 0, true)
        val second = first.copy(entryId = "fm:2", songId = 2)
        repository.personalFmImpl = { listOf(first) }
        val vm = DiscoverViewModel(repository)
        vm.loadPersonalFm()
        advanceUntilIdle()
        repository.personalFmImpl = { listOf(first.copy(entryId = "duplicate"), second) }
        vm.loadPersonalFm()
        advanceUntilIdle()
        assertEquals(listOf(1L, 2L), vm.state.value.personalFmSongs.map { it.songId })
        val pending = CompletableDeferred<List<local.salt.netease.ui.model.SongUi>>()
        repository.personalFmImpl = { pending.await() }
        vm.loadPersonalFm()
        repository.account.value = null
        pending.complete(listOf(first))
        advanceUntilIdle()
        assertTrue(vm.state.value.personalFmSongs.isEmpty())
    }
}

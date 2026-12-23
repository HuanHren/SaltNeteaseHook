package local.salt.netease.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import local.salt.netease.ui.data.FakeBridgeRepository
import local.salt.netease.ui.model.PlaylistUi
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
}

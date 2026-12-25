package local.salt.netease.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.runTest
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.FakeBridgeRepository
import local.salt.netease.ui.model.DiscoveryExtras
import local.salt.netease.ui.model.DiscoverySection
import local.salt.netease.ui.model.PlaylistUi
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DiscoveryPaginationTest {
    @Test fun repeatedCursorStopsAndFailedPageKeepsPreviousItems() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        try {
            val fake = FakeBridgeRepository()
            val one = PlaylistUi(1, "one", null, 0, "", false, false)
            val two = one.copy(id = 2)
            var calls = 0
            val repository = object : BridgeRepository by fake {
                override suspend fun discoverExtras(section: DiscoverySection, selection: String?) =
                    DiscoveryExtras(section = section, playlists = listOf(one), nextCursor = 30)
                override suspend fun discoverMore(section: DiscoverySection, selection: String?, cursor: Long): DiscoveryExtras {
                    calls++
                    assertEquals(30L, cursor)
                    if (calls == 1) error("synthetic")
                    return DiscoveryExtras(section = section, playlists = listOf(one, two), nextCursor = 30)
                }
            }
            val vm = DiscoverViewModel(repository)
            vm.openDiscovery(DiscoverySection.QUALITY, "爵士")
            vm.loadMoreDiscovery()
            assertEquals(listOf(1L), vm.state.value.discoveryExtras.playlists.map { it.id })
            assertNotNull(vm.state.value.discoveryExtras.moreError)
            vm.loadMoreDiscovery()
            assertEquals(listOf(1L, 2L), vm.state.value.discoveryExtras.playlists.map { it.id })
            assertNull(vm.state.value.discoveryExtras.nextCursor)
            vm.loadMoreDiscovery()
            assertEquals(2, calls)
        } finally { Dispatchers.resetMain() }
    }
}

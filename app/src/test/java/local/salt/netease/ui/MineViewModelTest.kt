package local.salt.netease.ui

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import local.salt.netease.ncmapi.model.QrChallenge
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.FakeBridgeRepository
import local.salt.netease.ui.model.QrLoginUiState
import local.salt.netease.ui.model.AccountUi
import local.salt.netease.audio.ManagedCacheDirectory
import local.salt.netease.audio.ManagedCacheStatus
import local.salt.netease.audio.CacheManagementException
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class MineViewModelTest {
    @Before fun setUp() = Dispatchers.setMain(StandardTestDispatcher())
    @After fun tearDown() = Dispatchers.resetMain()

    private fun login(poll: suspend () -> QrLoginUiState) = MineViewModel(
        object : BridgeRepository by FakeBridgeRepository() {
            override suspend fun createQrChallenge() =
                QrLoginUiState(challenge = QrChallenge("test", "test-url"), waiting = true)
            override suspend fun pollQrChallenge(state: QrLoginUiState) = poll()
        },
    )

    @Test fun failedPollClearsUnusableQrCode() = runTest {
        val vm = login { throw IOException() }
        vm.startQrLogin()
        runCurrent()
        val result = vm.state.value.qrLogin
        assertNotNull(result.error)
        assertFalse(result.waiting)
        assertNull(result.qrUrl)
        assertNull(result.challenge)
    }

    @Test fun failedAccountSwitchKeepsPreviousProfileAndRedactsErrors() = runTest {
        val original = AccountUi(9, "existing", null, false)
        val fake = FakeBridgeRepository().apply { account.value = original }
        val vm = MineViewModel(object : BridgeRepository by fake {
            override suspend fun loginWithCookie(raw: String): AccountUi =
                throw IllegalArgumentException("unexpected input: $raw")
        })
        runCurrent()
        vm.loginCookie("test-secret")
        runCurrent()
        assertEquals(original, vm.state.value.account)
        assertFalse(vm.state.value.accountLoading)
        assertFalse(vm.state.value.accountError!!.contains("test-secret"))
    }

    @Test fun cancellingInFlightPollDoesNotRestoreStaleQr() = runTest {
        val vm = login { awaitCancellation() }
        vm.startQrLogin()
        runCurrent()
        assertTrue(vm.state.value.qrLogin.waiting)
        vm.stopQrLogin()
        runCurrent()
        assertEquals(QrLoginUiState(), vm.state.value.qrLogin)
    }

    @Test fun cacheLocationOnlySavesChoiceAndNeverClaimsImmediateMove() = runTest {
        val fake = FakeBridgeRepository()
        var selected = ManagedCacheDirectory.Location.INTERNAL
        fun snapshot() = ManagedCacheStatus(selected, ManagedCacheDirectory.Location.INTERNAL,
            "/internal/authorized_audio", "/internal/authorized_audio", "/external/authorized_audio",
            200L, 50L, false, null)
        val vm = MineViewModel(object : BridgeRepository by fake {
            override suspend fun managedCacheStatus() = snapshot()
            override suspend fun selectCacheLocation(location: ManagedCacheDirectory.Location): ManagedCacheStatus {
                selected = location
                return snapshot()
            }
        })
        runCurrent()
        vm.selectCacheLocation(ManagedCacheDirectory.Location.APP_EXTERNAL)
        runCurrent()
        assertEquals(ManagedCacheDirectory.Location.APP_EXTERNAL, vm.state.value.managedCache?.selectedLocation)
        assertEquals(ManagedCacheDirectory.Location.INTERNAL, vm.state.value.managedCache?.activeLocation)
        assertEquals(200L, vm.state.value.cacheBytes)
        assertTrue(vm.state.value.cacheMessage.orEmpty().contains("下次启动"))
        vm.selectCacheLocation(ManagedCacheDirectory.Location.INTERNAL)
        runCurrent()
        assertEquals(ManagedCacheDirectory.Location.INTERNAL, vm.state.value.managedCache?.selectedLocation)
    }

    @Test fun cacheClearBusyStillDisplaysActualRemainingSpace() = runTest {
        val fake = FakeBridgeRepository()
        val snapshot = ManagedCacheStatus(ManagedCacheDirectory.Location.INTERNAL,
            ManagedCacheDirectory.Location.INTERNAL, "/internal/authorized_audio", "/internal/authorized_audio",
            null, 123L, 0L, true, null)
        var clearCalls = 0
        val vm = MineViewModel(object : BridgeRepository by fake {
            override suspend fun managedCacheStatus() = snapshot
            override suspend fun clearCache(): Long {
                clearCalls++
                throw CacheManagementException("播放正在进行")
            }
        })
        runCurrent()
        vm.clearCache()
        runCurrent()
        assertEquals(1, clearCalls)
        assertEquals(123L, vm.state.value.cacheBytes)
        assertEquals("播放正在进行", vm.state.value.cacheError)
        assertNull(vm.state.value.cacheMessage)
        assertFalse(vm.state.value.cacheUpdating)
    }

    @Test fun coverCacheClearRefreshesOnlyCoverAndPreservesAudio() = runTest {
        val fake = FakeBridgeRepository()
        var covers = 118L * 1024 * 1024
        var coverClearCalls = 0
        var audioClearCalls = 0
        val snapshot = ManagedCacheStatus(ManagedCacheDirectory.Location.INTERNAL,
            ManagedCacheDirectory.Location.INTERNAL, "/cache/audio", "/cache/audio", null,
            123L, 50L, true, null, 140L * 1024 * 1024)
        val vm = MineViewModel(object : BridgeRepository by fake {
            override suspend fun managedCacheStatus() = snapshot
            override suspend fun coverCacheUsage() = covers
            override suspend fun clearCoverCache() { coverClearCalls++; covers = 0L }
            override suspend fun clearCache(): Long { audioClearCalls++; return 0L }
        })
        runCurrent()
        vm.refreshCache()
        runCurrent()
        assertEquals(118L * 1024 * 1024, vm.state.value.coverCacheBytes)
        vm.clearCoverCache()
        runCurrent()
        assertEquals(1, coverClearCalls)
        assertEquals(0, audioClearCalls)
        assertEquals(0L, vm.state.value.coverCacheBytes)
        assertEquals(123L, vm.state.value.cacheBytes)
        assertTrue(vm.state.value.cacheMessage.orEmpty().contains("封面图片缓存"))
        assertNull(vm.state.value.cacheError)
    }

    @Test fun coverUsageFailureNeverReportsZero() = runTest {
        val fake = FakeBridgeRepository()
        val vm = MineViewModel(object : BridgeRepository by fake {
            override suspend fun coverCacheUsage(): Long = throw java.io.IOException("unavailable")
        })
        runCurrent()
        vm.refreshCache()
        runCurrent()
        assertEquals(-1L, vm.state.value.coverCacheBytes)
        assertFalse(vm.state.value.cacheUpdating)
    }

}

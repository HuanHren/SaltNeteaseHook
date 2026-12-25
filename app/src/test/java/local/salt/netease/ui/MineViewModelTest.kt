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
}

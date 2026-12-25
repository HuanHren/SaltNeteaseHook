package local.salt.netease.ui

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ui.data.withPinnedHandoffAccount
import org.junit.Assert.*
import org.junit.Test
import kotlin.test.assertFailsWith

@OptIn(ExperimentalCoroutinesApi::class)
class HeartHandoffAccountTest {
    @Test fun accountChangeDuringInitializationPreventsQueueSubmission() = runTest {
        val captured = SessionInfo(7, 12, true)
        var current = captured
        var calls = 0
        val initialized = CompletableDeferred<Unit>()
        val job = launch {
            assertFailsWith<IllegalStateException> {
                withPinnedHandoffAccount(captured, { initialized.await() }, { current }) { calls++ }
            }
        }
        runCurrent()
        current = SessionInfo(8, 13, true)
        initialized.complete(Unit)
        job.join()
        assertEquals(0, calls)
    }

    @Test fun sameAccountNewGenerationRejectsOldBatchButExactMatchSubmitsOnce() = runTest {
        val captured = SessionInfo(7, 12, true)
        var calls = 0
        assertFailsWith<IllegalStateException> {
            withPinnedHandoffAccount(captured, {}, { captured.copy(generation = 13) }) { calls++ }
        }
        withPinnedHandoffAccount(captured, {}, { captured }) { result ->
            assertEquals(captured, result)
            calls++
        }
        assertEquals(1, calls)
    }
}

package local.salt.netease.ncmapi

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import kotlinx.coroutines.test.runTest
import local.salt.netease.ncmapi.api.LyricApi
import local.salt.netease.ncmapi.model.LyricMarkLine
import local.salt.netease.ncmapi.error.NcmException
import org.junit.Assert.*
import org.junit.Test
import kotlin.test.assertFailsWith

class LyricMarksTest {
    @Test fun explicitBookmarkWriteDoesNotRetryServerFailure() = runTest {
        var count = 0
        val transport = mockTransport(MockEngine { req ->
            count++
            assertEquals("/eapi/song/play/lyrics/mark/add", req.url.encodedPath)
            respond("""{"code":500}""")
        }, config = local.salt.netease.ncmapi.transport.TransportConfig(
            baseUrl = "http://localhost", eapiBaseUrl = "http://localhost",
            maxRetries = 2, retryBaseDelayMillis = 0))
        val api = LyricApi(transport)
        assertFailsWith<NcmException> { api.saveMark(9, listOf(LyricMarkLine(12, "Synthetic line")), 42, 1) }
        assertEquals(1, count)
    }
}

package local.salt.netease.ncmapi

import org.junit.Test

class OkHttpEngineTest {
    @Test
    fun constrainedOkHttpEngineCanBeCreatedAndClosed() {
        // Instantiates the real engine without making any network request.
        NeteaseClient.create().close()
    }
}

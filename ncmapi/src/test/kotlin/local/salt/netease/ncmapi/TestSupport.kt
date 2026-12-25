package local.salt.netease.ncmapi

import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.plugins.HttpTimeout
import local.salt.netease.ncmapi.crypto.WeapiCodec
import local.salt.netease.ncmapi.session.AccountSession
import local.salt.netease.ncmapi.session.InMemorySessionStore
import local.salt.netease.ncmapi.session.StoredSession
import local.salt.netease.ncmapi.transport.NcmLogger
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.TransportConfig

internal const val TEST_SECRET = "0123456789abcdef"

internal fun testSession(
    accountId: Long? = 42,
    generation: Long = 1,
    musicU: String = "token-A",
): AccountSession = AccountSession(
    InMemorySessionStore(
        StoredSession(
            accountId = accountId,
            generation = generation,
            cookies = mapOf("MUSIC_U" to musicU, "__csrf" to "csrf-A"),
        ),
    ),
)

internal fun mockTransport(
    engine: MockEngine,
    sessions: AccountSession = testSession(),
    config: TransportConfig = TransportConfig(
        baseUrl = "http://localhost",
        eapiBaseUrl = "http://localhost",
        maxRetries = 0,
        retryBaseDelayMillis = 0,
        maxRetryDelayMillis = 0,
    ),
    logger: NcmLogger = NcmLogger.None,
): NcmTransport {
    val client = HttpClient(engine) {
        expectSuccess = false
        install(HttpTimeout) {
            connectTimeoutMillis = config.connectTimeoutMillis
            requestTimeoutMillis = config.requestTimeoutMillis
            socketTimeoutMillis = config.socketTimeoutMillis
        }
    }
    return NcmTransport(
        client = client,
        config = config,
        sessions = sessions,
        logger = logger,
        closeClient = true,
        codec = WeapiCodec(secretOverrideForTest = TEST_SECRET),
    )
}

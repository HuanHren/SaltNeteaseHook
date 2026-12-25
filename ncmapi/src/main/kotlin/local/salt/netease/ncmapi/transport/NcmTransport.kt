package local.salt.netease.ncmapi.transport

import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpRequestTimeoutException
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.forms.FormDataContent
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsChannel
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.Parameters
import io.ktor.http.contentType
import io.ktor.utils.io.core.readBytes
import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import local.salt.netease.ncmapi.crypto.WeapiCodec
import local.salt.netease.ncmapi.crypto.EapiCodec
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.NcmJson
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.session.AccountSession
import local.salt.netease.ncmapi.session.Cookies
import local.salt.netease.ncmapi.session.SessionToken
import java.io.Closeable
import java.io.IOException
import java.net.SocketTimeoutException
import kotlin.math.min

public data class TransportConfig(
    val baseUrl: String = "https://music.163.com",
    val eapiBaseUrl: String = "https://interfacepc.music.163.com",
    val connectTimeoutMillis: Long = 10_000,
    val requestTimeoutMillis: Long = 20_000,
    val socketTimeoutMillis: Long = 20_000,
    val maxRetries: Int = 2,
    val retryBaseDelayMillis: Long = 200,
    val maxRetryDelayMillis: Long = 2_000,
) {
    init {
        require(connectTimeoutMillis > 0 && requestTimeoutMillis > 0 && socketTimeoutMillis > 0)
        require(maxRetries in 0..3)
        require(retryBaseDelayMillis >= 0 && maxRetryDelayMillis >= retryBaseDelayMillis)
        require(baseUrl.startsWith("https://") || baseUrl.startsWith("http://127.0.0.1") ||
            baseUrl.startsWith("http://localhost"))
        require(eapiBaseUrl.startsWith("https://") || eapiBaseUrl.startsWith("http://127.0.0.1") ||
            eapiBaseUrl.startsWith("http://localhost"))
    }
}

public interface NcmLogger {
    public fun debug(message: String)
    public fun warn(message: String)

    public object None : NcmLogger {
        override fun debug(message: String) = Unit
        override fun warn(message: String) = Unit
    }
}

internal enum class SessionMode { NONE, OPTIONAL, REQUIRED }
internal enum class ResponseCookieMode { ABSORB, DISCARD }
internal enum class RequestCrypto { WEAPI, EAPI }

internal data class NcmRequest(
    val path: String,
    val data: Map<String, Any> = emptyMap(),
    val sessionMode: SessionMode = SessionMode.REQUIRED,
    val acceptedCodes: Set<Int> = setOf(200),
    val cookieMode: ResponseCookieMode = ResponseCookieMode.ABSORB,
    val getParameters: Map<String, String>? = null,
    val anonymousId: String? = null,
    val csrfInQuery: Boolean = false,
    val crypto: RequestCrypto = RequestCrypto.WEAPI,
    val maxRetries: Int? = null,
    val expectedAccountId: Long? = null,
    val expectedGeneration: Long? = null,
)

internal data class NcmResponse(
    val body: JsonObject,
    val code: Int,
    val setCookies: List<String>,
)

internal class NcmTransport(
    private val client: HttpClient,
    private val config: TransportConfig,
    private val sessions: AccountSession,
    private val logger: NcmLogger,
    private val closeClient: Boolean,
    private val codec: WeapiCodec = WeapiCodec(),
) : Closeable {
    constructor(
        config: TransportConfig = TransportConfig(),
        sessions: AccountSession,
        logger: NcmLogger = NcmLogger.None,
    ) : this(createClient(config), config, sessions, logger, closeClient = true)

    suspend fun request(request: NcmRequest): NcmResponse {
        val maxRetries = request.maxRetries ?: config.maxRetries
        require(maxRetries in 0..3)
        val token = when (request.sessionMode) {
            SessionMode.NONE -> null
            SessionMode.OPTIONAL -> sessions.token(requireLogin = false)
            SessionMode.REQUIRED -> sessions.token(requireLogin = true)
        }
        // The confirming UI may pin a mutation to a specific account generation.
        // Fail before sending when either identity no longer matches.
        if (request.expectedAccountId != null || request.expectedGeneration != null) {
            if (request.expectedAccountId == null || request.expectedGeneration == null
                || token?.accountId != request.expectedAccountId
                || token?.generation != request.expectedGeneration) {
                throw NcmException.stale()
            }
        }
        var attempt = 0
        while (true) {
            currentCoroutineContext().ensureActive()
            // Never replay a request with an account token invalidated during backoff.
            if (token != null) sessions.ensureCurrent(token)
            try {
                val response = executeOnce(request, token)
                val bytes = response.bodyAsChannel().readRemaining(MAX_RESPONSE_BYTES + 1L).readBytes()
                if (bytes.size > MAX_RESPONSE_BYTES) {
                    throw NcmException(NcmException.Kind.DECODE, "The response exceeded the size limit")
                }
                val text = bytes.decodeToString()
                if (token != null) sessions.ensureCurrent(token)
                if (response.status == HttpStatusCode.TooManyRequests || response.status.value >= 500) {
                    throw retryableHttp(response, statusCode(text, response))
                }
                if (!response.status.isSuccess()) throw httpError(response, statusCode(text, response))
                val body = decode(text)
                val code = body.int("code")
                    ?: request.getParameters?.let { body.obj("data")?.int("code") }
                    ?: response.status.value
                logger.debug("NCM ${request.path} attempt=$attempt http=${response.status.value} code=$code")
                if (code !in request.acceptedCodes) throw businessError(code)
                if (token != null) {
                    if (request.cookieMode == ResponseCookieMode.ABSORB) {
                        sessions.absorb(token, response.headers.getAll(HttpHeaders.SetCookie).orEmpty())
                    }
                    sessions.ensureCurrent(token)
                }
                return NcmResponse(body, code, response.headers.getAll(HttpHeaders.SetCookie).orEmpty())
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (error: NcmException) {
                if (attempt < maxRetries && error.kind in RETRYABLE_KINDS) {
                    retry(request, attempt++, error.kind.name)
                } else throw error
            } catch (error: HttpRequestTimeoutException) {
                if (attempt < maxRetries) {
                    retry(request, attempt++, "TIMEOUT")
                } else throw NcmException(NcmException.Kind.TIMEOUT, "The request timed out", cause = error)
            } catch (error: SocketTimeoutException) {
                if (attempt < maxRetries) {
                    retry(request, attempt++, "TIMEOUT")
                } else throw NcmException(NcmException.Kind.TIMEOUT, "The request timed out", cause = error)
            } catch (error: IOException) {
                if (attempt < maxRetries) {
                    retry(request, attempt++, "NETWORK")
                } else throw NcmException(NcmException.Kind.NETWORK, "The network request failed", cause = error)
            }
        }
    }

    /** Official Netease clientlog channel; no WEAPI encryption or third-party endpoint is used. */
    suspend fun postFormAbsolute(url: String, fields: Map<String, String>): JsonObject {
        require(url == CLIENT_LOG_WEBLOG_URL)
        val response = client.post(url) {
            header(HttpHeaders.UserAgent, USER_AGENT)
            header(HttpHeaders.Accept, "application/json")
            contentType(ContentType.Application.FormUrlEncoded)
            setBody(FormDataContent(Parameters.build {
                fields.forEach { (key, value) -> append(key, value) }
            }))
        }
        val bytes = response.bodyAsChannel().readRemaining(MAX_RESPONSE_BYTES + 1L).readBytes()
        if (bytes.size > MAX_RESPONSE_BYTES) {
            throw NcmException(NcmException.Kind.DECODE, "The response exceeded the size limit")
        }
        if (!response.status.isSuccess()) {
            throw NcmException(NcmException.Kind.HTTP, "Netease clientlog HTTP ${response.status.value}",
                httpStatus = response.status.value)
        }
        val root = NcmJson.parseToJsonElement(bytes.decodeToString()).jsonObject
        val code = root.int("code") ?: 200
        if (code != 200) {
            throw NcmException(NcmException.Kind.BUSINESS, "Netease clientlog error $code",
                businessCode = code)
        }
        return root
    }

    private suspend fun executeOnce(request: NcmRequest, token: SessionToken?): HttpResponse {
        if (request.crypto == RequestCrypto.EAPI) return executeEapiOnce(request, token)
        val base = config.baseUrl.trimEnd('/')
        val url = base + request.path
        // Keep query values out of request.path, which is used by diagnostics and retries.
        if (request.getParameters != null) {
            require(request.sessionMode == SessionMode.NONE && request.data.isEmpty())
            val anonymous = request.anonymousId?.let { mapOf("NMTID" to it) }.orEmpty()
            return client.get(url) {
                request.getParameters.forEach { (name, value) -> parameter(name, value) }
                header(HttpHeaders.UserAgent, USER_AGENT)
                header(HttpHeaders.Referrer, "$base/")
                header(HttpHeaders.Accept, "application/json, text/plain, */*")
                header(HttpHeaders.CacheControl, "no-store")
                header(HttpHeaders.Cookie, Cookies.header(anonymous))
            }
        }
        val data = request.data.toMutableMap()
        if (token != null && !request.csrfInQuery) data["csrf_token"] = token.csrf
        val plaintext = NcmJson.encodeToString(
            JsonObject.serializer(),
            JsonObject(data.mapValues { (_, value) -> value.toJsonElement() }),
        )
        val form = codec.encrypt(plaintext)
        return client.post(url) {
            header(HttpHeaders.UserAgent, USER_AGENT)
            header(HttpHeaders.Referrer, "$base/")
            if (request.csrfInQuery) {
                parameter("csrf_token", token?.csrf.orEmpty())
                header(HttpHeaders.Origin, base)
                header(HttpHeaders.Accept, "application/json, text/plain, */*")
                if (token == null) header(HttpHeaders.Cookie, Cookies.header(emptyMap()))
            }
            if (token != null) header(HttpHeaders.Cookie, token.cookieHeader)
            contentType(ContentType.Application.FormUrlEncoded)
            setBody(FormDataContent(Parameters.build {
                append("params", form.params)
                append("encSecKey", form.encSecKey)
            }))
        }
    }

    private suspend fun executeEapiOnce(request: NcmRequest, token: SessionToken?): HttpResponse {
        require(request.getParameters == null && request.path.startsWith("/api/"))
        val headerValues = linkedMapOf<String, String>()
        headerValues["os"] = token?.cookies?.get("os") ?: "android"
        headerValues["appver"] = token?.cookies?.get("appver") ?: "9.5.61.260802021928"
        headerValues["osver"] = token?.cookies?.get("osver") ?: "14"
        headerValues["channel"] = token?.cookies?.get("channel") ?: "xiaomi"
        headerValues["__csrf"] = token?.csrf.orEmpty()
        headerValues["requestId"] = "${System.currentTimeMillis()}_" +
            "%04d".format(java.util.concurrent.ThreadLocalRandom.current().nextInt(10_000))
        token?.cookies?.get("MUSIC_U")?.takeIf { it.isNotBlank() }?.let {
            headerValues["MUSIC_U"] = it
        }
        token?.cookies?.get("NMTID")?.takeIf { it.isNotBlank() }?.let {
            headerValues["NMTID"] = it
        }
        val payload = JsonObject(request.data.mapValues { (_, value) -> value.toJsonElement() } +
            ("header" to JsonObject(headerValues.mapValues { (_, value) -> JsonPrimitive(value) })))
        val url = config.eapiBaseUrl.trimEnd('/') + "/eapi" + request.path.removePrefix("/api")
        return client.post(url) {
            header(HttpHeaders.UserAgent, EAPI_USER_AGENT)
            header(HttpHeaders.Accept, "application/json")
            header(HttpHeaders.Cookie, Cookies.header(headerValues))
            contentType(ContentType.Application.FormUrlEncoded)
            setBody(FormDataContent(Parameters.build {
                append("params", EapiCodec.encrypt(request.path, payload))
            }))
        }
    }

    private fun decode(text: String): JsonObject = try {
        NcmJson.parseToJsonElement(text) as? JsonObject
            ?: throw NcmException(NcmException.Kind.DECODE, "The server returned a non-object response")
    } catch (error: NcmException) {
        throw error
    } catch (error: Exception) {
        throw NcmException(NcmException.Kind.DECODE, "The server returned malformed JSON", cause = error)
    }

    private fun statusCode(text: String, response: HttpResponse): Int = try {
        (NcmJson.parseToJsonElement(text) as? JsonObject)?.int("code") ?: response.status.value
    } catch (_: Exception) {
        response.status.value
    }

    private suspend fun retry(request: NcmRequest, attempt: Int, reason: String) {
        val backoff = min(
            config.maxRetryDelayMillis,
            config.retryBaseDelayMillis * (1L shl attempt),
        )
        logger.warn("NCM ${request.path} retry=${attempt + 1} reason=$reason")
        delay(backoff)
    }

    private fun retryableHttp(response: HttpResponse, code: Int): NcmException {
        val kind = if (response.status == HttpStatusCode.TooManyRequests) {
            NcmException.Kind.RATE_LIMITED
        } else NcmException.Kind.SERVER
        val message = if (kind == NcmException.Kind.RATE_LIMITED)
            "The service rate-limited the request; try again later"
        else "A retryable HTTP error occurred"
        return NcmException(kind, message, response.status.value, code)
    }

    private fun httpError(response: HttpResponse, code: Int): NcmException {
        val kind = when (response.status.value) {
            401 -> NcmException.Kind.AUTHENTICATION
            403 -> NcmException.Kind.PERMISSION
            404 -> NcmException.Kind.NOT_FOUND
            else -> NcmException.Kind.HTTP
        }
        return NcmException(kind, "The server rejected the HTTP request", response.status.value, code)
    }

    private fun businessError(code: Int): NcmException {
        val kind = when (code) {
            301, 302, 401 -> NcmException.Kind.AUTHENTICATION
            403 -> NcmException.Kind.PERMISSION
            404 -> NcmException.Kind.NOT_FOUND
            405, 406, 429 -> NcmException.Kind.RATE_LIMITED
            in 500..599 -> NcmException.Kind.SERVER
            else -> NcmException.Kind.BUSINESS
        }
        return NcmException(kind, "Netease returned business code $code", businessCode = code)
    }

    override fun close() {
        if (closeClient) client.close()
    }

    private companion object {
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val EAPI_USER_AGENT = "NeteaseMusic/9.5.61.260802021928(9005061); " +
            "Dalvik/2.1.0 (Linux; U; Android 14)"
        // A rate limit is a stop signal. Do not retry 429 or its business-code equivalents.
        val RETRYABLE_KINDS = setOf(NcmException.Kind.SERVER)
    }
}

private fun Any.toJsonElement(): JsonElement = when (this) {
    is JsonElement -> this
    is String -> JsonPrimitive(this)
    is Number -> JsonPrimitive(this)
    is Boolean -> JsonPrimitive(this)
    is Char -> JsonPrimitive(this.toString())
    else -> throw IllegalArgumentException("Unsupported request value type: ${this::class.java.name}")
}

private fun createClient(config: TransportConfig): HttpClient = HttpClient(OkHttp) {
    expectSuccess = false
    install(HttpTimeout) {
        connectTimeoutMillis = config.connectTimeoutMillis
        requestTimeoutMillis = config.requestTimeoutMillis
        socketTimeoutMillis = config.socketTimeoutMillis
    }
    engine {
        config {
            connectTimeout(config.connectTimeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
            readTimeout(config.socketTimeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
            writeTimeout(config.socketTimeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS)
        }
    }
}

private fun HttpStatusCode.isSuccess(): Boolean = value in 200..299

private const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024
private const val CLIENT_LOG_WEBLOG_URL = "https://clientlog.music.163.com/eapi/feedback/weblog"

package local.salt.netease.ncmapi.api

import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withTimeout
import local.salt.netease.ncmapi.error.NcmException
import local.salt.netease.ncmapi.internal.int
import local.salt.netease.ncmapi.internal.long
import local.salt.netease.ncmapi.internal.obj
import local.salt.netease.ncmapi.internal.profileFrom
import local.salt.netease.ncmapi.internal.string
import local.salt.netease.ncmapi.model.QrChallenge
import local.salt.netease.ncmapi.model.QrLoginEvent
import local.salt.netease.ncmapi.model.QrPoll
import local.salt.netease.ncmapi.model.QrStatus
import local.salt.netease.ncmapi.model.UserProfile
import local.salt.netease.ncmapi.session.AccountSession
import local.salt.netease.ncmapi.session.Cookies
import local.salt.netease.ncmapi.transport.NcmRequest
import local.salt.netease.ncmapi.transport.NcmTransport
import local.salt.netease.ncmapi.transport.ResponseCookieMode
import local.salt.netease.ncmapi.transport.SessionMode
import java.net.URLEncoder

public class AccountApi internal constructor(
    private val transport: NcmTransport,
    private val sessions: AccountSession,
) {
    public suspend fun createQrChallenge(): QrChallenge {
        val response = transport.request(
            NcmRequest(
                path = "/weapi/login/qrcode/unikey/",
                data = mapOf("type" to 1),
                csrfInQuery = true,
                sessionMode = SessionMode.NONE,
                cookieMode = ResponseCookieMode.DISCARD,
            ),
        )
        val key = (response.body.string("unikey")?.takeIf { it.isNotBlank() }
            ?: response.body.obj("data")?.string("unikey"))?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw NcmException(NcmException.Kind.DECODE, "The QR response omitted unikey")
        val encodedKey = URLEncoder.encode(key, Charsets.UTF_8.name())
        return QrChallenge(key, "https://music.163.com/login?codekey=$encodedKey").apply {
            anonymousId = Cookies.parseSetCookie(response.setCookies)["NMTID"]
        }
    }

    public suspend fun pollQr(challenge: QrChallenge): QrPoll {
        val response = transport.request(
            NcmRequest(
                path = "/api/login/qrcode/client/login",
                getParameters = mapOf("key" to challenge.key, "type" to "1"),
                anonymousId = challenge.anonymousId,
                sessionMode = SessionMode.NONE,
                acceptedCodes = setOf(800, 801, 802, 803),
                cookieMode = ResponseCookieMode.DISCARD,
            ),
        )
        val status = when (response.code) {
            800 -> QrStatus.EXPIRED
            801 -> QrStatus.WAITING
            802 -> QrStatus.SCANNED
            803 -> QrStatus.CONFIRMED
            else -> throw NcmException(NcmException.Kind.DECODE, "Unknown QR status")
        }
        if (status == QrStatus.CONFIRMED) {
            sessions.replaceSetCookies(response.setCookies, response.body.string("cookie"))
        } else if (status == QrStatus.WAITING || status == QrStatus.SCANNED) {
            val changes = Cookies.parseSetCookie(response.setCookies)
            if ("NMTID" in changes) challenge.anonymousId = changes["NMTID"]
        }
        return QrPoll(status, response.body.string("message"))
    }

    /** Starts collection on demand; closing the collector cancels polling and HTTP calls. */
    public fun qrLogin(
        pollIntervalMillis: Long = 2_000,
        timeoutMillis: Long = 180_000,
    ): Flow<QrLoginEvent> = flow {
        require(pollIntervalMillis > 0 && timeoutMillis > 0)
        val challenge = createQrChallenge()
        emit(QrLoginEvent.Created(challenge))
        withTimeout(timeoutMillis) {
            while (true) {
                val poll = pollQr(challenge)
                emit(QrLoginEvent.Progress(poll))
                when (poll.status) {
                    QrStatus.CONFIRMED -> {
                        emit(QrLoginEvent.LoggedIn(profile()))
                        return@withTimeout
                    }
                    QrStatus.EXPIRED -> throw NcmException(
                        NcmException.Kind.BUSINESS,
                        "The QR challenge expired",
                        businessCode = 800,
                    )
                    QrStatus.WAITING, QrStatus.SCANNED -> delay(pollIntervalMillis)
                }
            }
        }
    }

    /** Imports a user-supplied Cookie/MUSIC_U, then validates it with the real profile endpoint. */
    public suspend fun loginWithCookie(rawCookie: String): UserProfile {
        val previous = sessions.snapshot()
        var verified = false
        try {
            sessions.replaceCookieHeader(rawCookie)
            val profile = profile()
            verified = true
            return profile
        } finally {
            if (!verified) sessions.restore(previous)
        }
    }

    public suspend fun profile(): UserProfile {
        val token = sessions.token()
        val response = transport.request(NcmRequest("/weapi/nuser/account/get/", csrfInQuery = true))
        sessions.ensureCurrent(token)
        val account = response.body.obj("account")
        val profileJson = response.body.obj("profile")
            ?: throw NcmException(NcmException.Kind.DECODE, "The account response omitted profile")
        val profile = profileFrom(profileJson, account)
        if (profile.accountId == 0L) {
            throw NcmException(NcmException.Kind.DECODE, "The account response omitted user id")
        }
        sessions.bindAccount(token, profile.accountId)
        return profile
    }

    /** Profile refresh used by the module UI. Explicit service authentication rejection
     * invalidates only the exact rejected credentials; concurrent renewals are preserved. */
    public suspend fun refreshProfile(): UserProfile {
        val token = sessions.token()
        return try {
            profile()
        } catch (error: NcmException) {
            if (error.kind == NcmException.Kind.AUTHENTICATION) sessions.clearLocalIfUnchanged(token)
            throw error
        }
    }

    /** Explicit refresh of the existing session; no credential acquisition or fallback. */
    public suspend fun refreshSession(): UserProfile {
        val token = sessions.token()
        try {
            transport.request(NcmRequest("/api/login/token/refresh",
                crypto = local.salt.netease.ncmapi.transport.RequestCrypto.EAPI, maxRetries = 0))
            sessions.ensureCurrent(token)
            return refreshProfile().also { sessions.ensureCurrent(token) }
        } catch (error: NcmException) {
            if (error.kind == NcmException.Kind.AUTHENTICATION) sessions.clearLocalIfUnchanged(token)
            throw error
        }
    }

    public suspend fun level(): local.salt.netease.ncmapi.model.AccountLevel {
        val token = sessions.token()
        val root = transport.request(NcmRequest("/weapi/user/level", maxRetries = 0)).body
        sessions.ensureCurrent(token)
        val data = root.obj("data")
            ?: throw NcmException(NcmException.Kind.DECODE, "The account level response omitted data")
        return local.salt.netease.ncmapi.model.AccountLevel(
            data.int("level"), data.long("nowLoginCount"), data.long("nowPlayCount"))
    }

    /** Read only: categories/levels reported by the current authenticated account. */
    public suspend fun vipDetails(scope: local.salt.netease.ncmapi.session.SessionInfo): local.salt.netease.ncmapi.model.VipDetails {
        require(scope.loggedIn && scope.accountId != null && scope.accountId > 0)
        val data = transport.request(NcmRequest("/weapi/music-vip-membership/front/vip/info",
            mapOf("userId" to scope.accountId.toString()), maxRetries = 0,
            expectedAccountId = scope.accountId, expectedGeneration = scope.generation,
        )).body.obj("data") ?: throw NcmException(NcmException.Kind.DECODE, "VIP response omitted data")
        val memberships = listOf("associator" to "associator", "familyVip" to "familyVip",
            "musicPackage" to "musicPackage", "redplus" to "redplus").mapNotNull { (field, category) ->
            val value = data.obj(field) ?: return@mapNotNull null
            val level = value.int("vipLevel")
            val code = value.int("vipCode")
            if (level == null && code == null) return@mapNotNull null
            local.salt.netease.ncmapi.model.VipMembership(category, level, code)
        }
        return local.salt.netease.ncmapi.model.VipDetails(data.int("redVipLevel"), memberships)
    }

    public suspend fun logout() {
        try {
            transport.request(NcmRequest("/weapi/logout"))
        } finally {
            sessions.clearLocal()
        }
    }
}

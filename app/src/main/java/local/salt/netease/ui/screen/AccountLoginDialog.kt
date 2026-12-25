@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui.screen

import android.annotation.SuppressLint
import android.webkit.CookieManager
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import java.net.URI

private const val MUSIC_ORIGIN = "https://music.163.com"
private const val LOGIN_URL = "$MUSIC_ORIGIN/m/login"
private const val MOBILE_HINT = "在网易云官网登录后，点「完成登录」连接此账号。"
private const val DESKTOP_HINT = "放大网页，点右上角「登录」→「选择其他登录模式」→「网易邮箱账号登录」。登录后点「完成登录」。"

private fun WebView.openLoginPage(desktop: Boolean) {
    // The site redirects mobile browsers to a music feed without the desktop login menu.
    val defaultAgent = WebSettings.getDefaultUserAgent(context)
    settings.apply {
        useWideViewPort = desktop
        loadWithOverviewMode = desktop
        builtInZoomControls = true
        displayZoomControls = false
        userAgentString = if (desktop) defaultAgent
            .replace(Regex("\\(Linux[^)]*Android[^)]*\\)"), "(X11; Linux x86_64)")
            .replace(" Mobile", "") else defaultAgent
    }
    loadUrl(if (desktop) "$MUSIC_ORIGIN/" else LOGIN_URL)
}

internal fun isMusicLoginUrl(url: String): Boolean {
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return uri.scheme == "https" && uri.rawUserInfo == null && uri.port in setOf(-1, 443) &&
        uri.host in setOf("music.163.com", "y.music.163.com")
}

/** Only the official page handles passwords. Connect the session on an explicit user action. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun AccountLoginDialog(onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var browser by remember { mutableStateOf<WebView?>(null) }
    var desktop by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf(MOBILE_HINT) }
    var failed by remember { mutableStateOf(false) }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnClickOutside = false,
            securePolicy = SecureFlagPolicy.SecureOn,
        ),
    ) {
        Column(Modifier.fillMaxSize().background(SaltTheme.colors.background).imePadding()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Button(onClick = onDismiss, text = "取消", appearance = ButtonAppearance.Subtle)
                Button(
                    text = if (desktop) "手机版" else "电脑版",
                    appearance = ButtonAppearance.Subtle,
                    onClick = {
                        desktop = !desktop
                        failed = false
                        hint = if (desktop) DESKTOP_HINT else MOBILE_HINT
                        browser?.openLoginPage(desktop)
                    },
                )
                Button(
                    text = if (failed) "重新加载" else "完成登录",
                    onClick = {
                        if (failed) {
                            failed = false
                            hint = if (desktop) DESKTOP_HINT else MOBILE_HINT
                            browser?.openLoginPage(desktop)
                        } else if (isMusicLoginUrl(browser?.url.orEmpty())) {
                            val session = CookieManager.getInstance().getCookie(MUSIC_ORIGIN).orEmpty()
                                .split(';').map { it.trim() }
                                .filter { it.substringBefore('=') in setOf("MUSIC_U", "__csrf", "NMTID") }
                            if (session.any { it.startsWith("MUSIC_U=") && it.substringAfter('=').isNotBlank() }) {
                                onConfirm(session.joinToString("; "))
                            } else {
                                hint = "尚未检测到登录成功，请先在下方完成网易云验证。"
                            }
                        } else {
                            hint = "请等待网易云登录页加载完成。"
                        }
                    },
                )
            }
            Text(
                text = hint, color = SaltTheme.colors.subText, fontSize = 13.sp,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp),
            )
            AndroidView(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                factory = { context ->
                    WebView(context).apply {
                        browser = this
                        isSaveEnabled = false
                        settings.apply {
                            javaScriptEnabled = true
                            domStorageEnabled = true
                            allowFileAccess = false
                            allowContentAccess = false
                            mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                            cacheMode = WebSettings.LOAD_NO_CACHE
                        }
                        webViewClient = object : WebViewClient() {
                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (!request.isForMainFrame) return request.url.scheme != "https" &&
                                    request.url.toString() != "about:blank"
                                val allowed = isMusicLoginUrl(request.url.toString())
                                if (!allowed) hint = "此页面只支持网易云网页登录，可返回使用扫码登录。"
                                return !allowed
                            }

                            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                                if (request.isForMainFrame) {
                                    failed = true
                                    hint = "网易云登录页加载失败，请检查网络或返回扫码登录。"
                                }
                            }
                        }
                        // This is the module's only WebView. Its jar is separate from AndroidSessionStore.
                        val page = this
                        CookieManager.getInstance().removeAllCookies {
                            if (browser === page) page.openLoginPage(desktop)
                        }
                    }
                },
                onRelease = {
                    browser = null
                    it.stopLoading()
                    it.destroy()
                    CookieManager.getInstance().removeAllCookies(null)
                },
                update = {},
            )
        }
    }
}

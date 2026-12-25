@file:OptIn(
    com.moriafly.salt.ui.UnstableSaltUiApi::class,
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
)

package local.salt.netease.ui.screen

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.createBitmap
import androidx.core.graphics.set
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.Item
import com.moriafly.salt.ui.ItemArrowType
import com.moriafly.salt.ui.ItemEditPassword
import com.moriafly.salt.ui.ItemSwitcher
import com.moriafly.salt.ui.ItemValue
import com.moriafly.salt.ui.RoundedColumn
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import local.salt.netease.ui.model.MineUiState
import local.salt.netease.ui.model.QrLoginUiState

@Composable
fun MineScreen(
    state: MineUiState,
    onCookieLogin: (String) -> Unit,
    onStartQr: () -> Unit,
    onStopQr: () -> Unit,
    onLogout: () -> Unit,
    onQuality: () -> Unit,
    onClearCache: () -> Unit,
    onGlass: (Boolean) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onPlaybackReporting: (Boolean) -> Unit,
    onDark: (Boolean?) -> Unit,
    onOpenSalt: () -> Unit,
    onRefreshSession: () -> Unit = {},
    onVipDetails: () -> Unit = {},
    onListeningReport: (local.salt.netease.ncmapi.model.ListeningPeriod) -> Unit = {},
) {
    var webLogin by remember { mutableStateOf(false) }
    var manualLogin by remember { mutableStateOf(false) }
    if (webLogin) {
        AccountLoginDialog(
            onDismiss = { webLogin = false },
            onConfirm = { session ->
                webLogin = false
                onCookieLogin(session)
            },
        )
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 144.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { SectionTitle("我的") }
        item {
            val account = state.account
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (account != null) {
                        Artwork(url = account.avatarUrl, title = account.nickname, size = 64.dp, corner = 20.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = account.nickname, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = if (account.vip) "网易云音乐会员" else if (account.vipType == null) "会员状态未返回" else "网易云音乐账号",
                                color = SaltTheme.colors.subText,
                                fontSize = 13.sp,
                            )
                        }
                        Button(onClick = onLogout, text = "退出", enabled = !state.accountLoading,
                            appearance = ButtonAppearance.Subtle)
                    } else {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "连接你的网易云音乐", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "同步喜欢、歌单和最近播放",
                                color = SaltTheme.colors.subText,
                                fontSize = 13.sp,
                            )
                        }
                        LineIcon(BridgeIcon.Mine, tint = SaltTheme.colors.highlight)
                    }
                }
            }
        }
        state.accountError?.let { error ->
            item { MessageBlock("账号状态需要处理", error) }
        }
        item {
            RoundedColumn {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Button(
                        modifier = Modifier.weight(1f),
                        text = "账号登录",
                        enabled = !state.accountLoading,
                        onClick = {
                            onStopQr()
                            manualLogin = false
                            webLogin = true
                        },
                        appearance = ButtonAppearance.Subtle,
                    )
                    Button(
                        modifier = Modifier.weight(1f),
                        text = "扫码登录",
                        enabled = !state.accountLoading && !state.qrLogin.waiting,
                        onClick = { manualLogin = false; onStartQr() },
                    )
                }
                if (state.accountLoading) LoadingBlock("正在验证网易云账号…")
                QrLoginSection(state.qrLogin, onStartQr, onStopQr)
                if (!state.qrLogin.waiting && !state.accountLoading) {
                    Item(
                        onClick = { manualLogin = !manualLogin },
                        text = if (manualLogin) "收起 Cookie 登录" else "其他登录方式",
                        arrowType = ItemArrowType.Arrow,
                    )
                    if (manualLogin) CookieLoginSection(onCookieLogin, false)
                }
            }
        }
        if (state.account != null) {
            item {
                RoundedColumn {
                    Item(onClick = onRefreshSession, text = "刷新登录状态及等级",
                        sub = if (state.accountLoading) "正在刷新…" else "手动刷新现有会话")
                    state.account.signature?.takeIf { it.isNotBlank() }?.let { ItemValue(text = "签名", sub = it) }
                    Item(onClick = onVipDetails, text = "会员权益详情", sub = if (state.vipLoading) "读取中…" else "只读服务端状态")
                    state.vipError?.let { Text(it, color = SaltTheme.colors.subText) }
                    state.vipDetails?.let { vip ->
                        ItemValue(text = "黑胶等级", sub = vip.redVipLevel?.toString() ?: "未返回")
                        vip.memberships.forEach { membership ->
                            ItemValue(text = membership.category, sub = listOfNotNull(
                                membership.level?.let { "等级 $it" }, membership.code?.let { "类型 $it" }
                            ).joinToString(" · "))
                        }
                    }
                    state.accountLevel?.let { level ->
                        ItemValue(text = "等级", sub = level.level?.toString() ?: "未返回")
                        ItemValue(text = "累计播放次数", sub = level.playCount?.toString() ?: "未返回")
                        ItemValue(text = "登录天数", sub = level.loginCount?.toString() ?: "未返回")
                    }
                }
            }
            item {
                RoundedColumn {
                    SectionTitle("我的听歌报告")
                    local.salt.netease.ncmapi.model.ListeningPeriod.entries.forEach { period ->
                        Item(onClick = { onListeningReport(period) }, text = period.label, arrowType = ItemArrowType.Arrow)
                    }
                    if (state.reportLoading) Text("正在获取实际服务端记录…", color = SaltTheme.colors.subText)
                    state.reportError?.let { Text(it, color = SaltTheme.colors.subText) }
                    state.report?.let { report ->
                        ItemValue(text = report.period.label, sub = report.durationMs?.let { "${it / 60000} 分钟" } ?: "收听时长未返回")
                        report.notes?.let { Text(it, color = SaltTheme.colors.subText) }
                        if (report.years.isNotEmpty()) report.years.forEach { year ->
                            ItemValue(text = "${year.year} 年",
                                sub = listOf(year.durationMs?.let { "${it / 60000} 分钟" } ?: "时长未返回",
                                    year.listenCount?.let { "听歌总数 $it" } ?: "听歌总数未返回").joinToString(" · "))
                        }
                        report.days.forEach { day ->
                            ItemValue(text = day.period, sub = listOfNotNull(
                                day.musicMs?.let { "音乐 ${it / 60000} 分钟" },
                                day.podcastMs?.let { "播客 ${it / 60000} 分钟" },
                                day.audiobookMs?.let { "有声书 ${it / 60000} 分钟" },
                            ).joinToString(" · ").ifBlank { "分类时长未返回" })
                        }
                        if (report.rows.isEmpty() && report.years.isEmpty() && report.days.isEmpty())
                            Text("服务端没有返回相应统计", color = SaltTheme.colors.subText)
                        report.rows.forEach { record ->
                            ItemValue(text = record.song.name, sub = record.playCount?.let { "${it} 次" }
                                ?: record.playedAtEpochMs?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) }
                                ?: "次数及日期未返回")
                        }
                    }
                }
            }
        }
        item {
            RoundedColumn {
                Item(onClick = onQuality, text = "默认音质", sub = qualityLabel(state.quality), arrowType = ItemArrowType.Arrow)
                Item(
                    onClick = onClearCache,
                    text = "缓存管理",
                    sub = "${formatCacheBytes(state.cacheBytes)} · 点击清理",
                    arrowType = ItemArrowType.Arrow,
                )
            }
        }
        item {
            RoundedColumn {
                ItemSwitcher(state = state.glassEnabled, onChange = onGlass, text = "液态玻璃效果")
                ItemSwitcher(state = state.reduceMotion, onChange = onReduceMotion, text = "减少动态效果")
                ItemSwitcher(state = state.playbackReportingEnabled, onChange = onPlaybackReporting, text = "同步真实听歌记录")
                Item(
                    onClick = {
                        onDark(when (state.darkTheme) {
                            null -> true
                            true -> false
                            false -> null
                        })
                    },
                    text = "外观",
                    sub = when (state.darkTheme) {
                        null -> "跟随系统"
                        true -> "深色模式"
                        false -> "浅色模式"
                    },
                )
            }
        }
        item {
            RoundedColumn {
                Item(onClick = onOpenSalt, text = "椒盐连接", sub = state.hostVersion, arrowType = ItemArrowType.Arrow)
                ItemValue(text = "适配状态", sub = if (state.hostCompatible) "已适配当前版本" else "当前版本待验证")
                ItemValue(text = "队列能力", sub = if (state.queueCapability) "宿主已声明支持" else "未连接或未声明")
                ItemValue(text = "播放回执", sub = if (state.playbackCapability) "宿主已声明支持" else "未连接或未声明")
                state.diagnostics.forEach { line -> Text(text = line, color = SaltTheme.colors.subText) }
            }
        }
        item {
            Text(
                text = "椒盐网易云桥 · 独立非官方模块\n网易云负责授权曲库，椒盐负责原生播放",
                color = SaltTheme.colors.subText,
                fontSize = 12.sp,
            )
        }
    }
}

@Composable
private fun QrLoginSection(state: QrLoginUiState, onStartQr: () -> Unit, onStopQr: () -> Unit) {
    if (!state.waiting && !state.expired && state.error == null) return
    Text(text = state.error ?: state.status, color = SaltTheme.colors.subText)
    if (state.waiting) {
        state.qrUrl?.let { QrImage(value = it) }
        Button(onClick = onStopQr, text = "取消", appearance = ButtonAppearance.Subtle)
    } else {
        Button(onClick = onStartQr, text = "刷新二维码")
    }
}

@Composable
private fun QrImage(value: String) {
    val bitmap by produceState<Bitmap?>(initialValue = null, value) {
        this.value = withContext(Dispatchers.Default) {
            val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 512, 512)
            createBitmap(512, 512).apply {
                for (y in 0 until 512) {
                    for (x in 0 until 512) {
                        this[x, y] = if (matrix[x, y]) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
                    }
                }
            }
        }
    }
    bitmap?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = "网易云登录二维码",
            modifier = Modifier
                .padding(vertical = 8.dp)
                .size(220.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.White)
                .padding(12.dp),
        )
    }
}

@Composable
private fun CookieLoginSection(onLogin: (String) -> Unit, loading: Boolean) {
    val (cookie, setCookie) = remember { mutableStateOf("") }
    ItemEditPassword(text = cookie, onChange = setCookie, hint = "完整 Cookie 或 MUSIC_U")
    Button(
        onClick = {
            onLogin(cookie)
            setCookie("")
        },
        text = if (loading) "正在验证…" else "使用 Cookie 登录",
        enabled = cookie.isNotBlank() && !loading,
    )
}

private fun qualityLabel(level: String): String = when (level) {
    "standard" -> "标准 128K"
    "higher" -> "较高 192K"
    "exhigh" -> "极高 320K"
    "lossless" -> "无损"
    "hires" -> "Hi-Res"
    "sky" -> "高清臻音"
    "jymaster" -> "超清母带"
    "jyeffect" -> "沉浸环绕声"
    "dolby" -> "杜比全景声"
    else -> level
}

private fun formatCacheBytes(bytes: Long): String = when {
    bytes >= 1024 * 1024 -> "%.1f MiB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.1f KiB".format(bytes / 1024.0)
    else -> "$bytes B"
}

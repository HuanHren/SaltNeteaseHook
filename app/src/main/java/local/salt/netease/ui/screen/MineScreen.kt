@file:OptIn(
    com.moriafly.salt.ui.UnstableSaltUiApi::class,
    androidx.compose.animation.ExperimentalSharedTransitionApi::class,
)

package local.salt.netease.ui.screen

import android.graphics.Bitmap
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.ui.platform.LocalContext
import local.salt.netease.diagnostics.PlaybackDiagnostics
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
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
import local.salt.netease.audio.ManagedCacheDirectory
import local.salt.netease.ncmapi.model.ListeningPeriod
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
    onClearCoverCache: () -> Unit,
    onGlass: (Boolean) -> Unit,
    onReduceMotion: (Boolean) -> Unit,
    onPlaybackReporting: (Boolean) -> Unit,
    onDark: (Boolean?) -> Unit,
    onOpenSalt: () -> Unit,
    onRefreshSession: () -> Unit = {},
    onVipDetails: () -> Unit = {},
    onListeningReport: (local.salt.netease.ncmapi.model.ListeningPeriod) -> Unit = {},
    onRefreshCache: () -> Unit = {},
    onSelectCacheLocation: (ManagedCacheDirectory.Location) -> Unit = {},
    navigationMaterialMode: NavigationMaterialMode? = null,
) {
    var webLogin by remember { mutableStateOf(false) }
    var manualLogin by remember { mutableStateOf(false) }
    var clearCacheDialog by rememberSaveable { mutableStateOf(false) }
    var clearCoverCacheDialog by rememberSaveable { mutableStateOf(false) }
    var backgroundGuide by rememberSaveable { mutableStateOf(false) }
    val batteryExemption = rememberBackgroundBatteryExemption()
    var loginNotice by remember { mutableStateOf(false) }
    var savedPage by rememberSaveable { mutableStateOf(MinePage.HOME.name) }
    var savedOwner by rememberSaveable { mutableStateOf<Long?>(null) }
    var savedPeriod by rememberSaveable { mutableStateOf<String?>(null) }
    val accountId = state.account?.userId
    val requested = MineRoute(
        MinePage.entries.firstOrNull { it.name == savedPage } ?: MinePage.HOME,
        savedOwner,
        ListeningPeriod.entries.firstOrNull { it.name == savedPeriod },
    )
    val route = requested.validFor(accountId)

    fun navigate(next: MineRoute) {
        savedPage = next.page.name
        savedOwner = next.accountId
        savedPeriod = next.period?.name
    }
    fun open(page: MinePage) {
        if (page.accountBound && accountId == null) {
            loginNotice = true
            return
        }
        if (state.qrLogin.waiting) onStopQr()
        manualLogin = false
        navigate(MineRoute(page, accountId.takeIf { page.accountBound }))
        if (page == MinePage.CACHE) onRefreshCache()
    }
    fun goBack() {
        when {
            route.page != MinePage.HOME -> navigate(route.back())
            state.qrLogin.waiting -> onStopQr()
            manualLogin -> manualLogin = false
        }
    }

    // A restored route must never display another account's report or membership data.
    LaunchedEffect(accountId, requested) {
        if (requested != route) navigate(route)
        if (route.page != MinePage.CACHE) {
            clearCacheDialog = false
            clearCoverCacheDialog = false
        }
        if (accountId != null) loginNotice = false
    }
    if (LocalOnBackPressedDispatcherOwner.current != null) {
        BackHandler(
            enabled = !webLogin && (route.page != MinePage.HOME || state.qrLogin.waiting || manualLogin),
            onBack = ::goBack,
        )
    }
    if (clearCacheDialog && route.page == MinePage.CACHE) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { clearCacheDialog = false }) {
            OpaqueDialogSurface {
                    Text("清理授权音频缓存？", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text("仅清理桥在内部及可访问应用专属外部目录中的可再生成授权缓存。不会删除封面、系统代码缓存、个人歌曲、账号、收藏或椒盐原生缓存。", color = SaltTheme.colors.subText)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { clearCacheDialog = false }, text = "取消", appearance = ButtonAppearance.Subtle,
                            modifier = Modifier.weight(1f))
                        Button(onClick = { clearCacheDialog = false; onClearCache() }, text = "确认清理",
                            enabled = !state.cacheUpdating, modifier = Modifier.weight(1f))
                    }
            }
        }
    }
    if (clearCoverCacheDialog && route.page == MinePage.CACHE) {
        androidx.compose.ui.window.Dialog(onDismissRequest = { clearCoverCacheDialog = false }) {
            OpaqueDialogSurface {
                    Text("清理封面图片缓存？", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                    Text("只清理本桥接应用的可再生成封面磁盘缓存，不影响正在播放的音频、账号、收藏或其它数据。正在读取的图片释放后才清除，下次访问可能重新加载封面。", color = SaltTheme.colors.subText)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { clearCoverCacheDialog = false }, text = "取消", appearance = ButtonAppearance.Subtle,
                            modifier = Modifier.weight(1f))
                        Button(onClick = { clearCoverCacheDialog = false; onClearCoverCache() }, text = "确认清理封面",
                            enabled = !state.cacheUpdating, modifier = Modifier.weight(1f))
                    }
            }
        }
    }
    if (backgroundGuide) BackgroundPlaybackGuide { backgroundGuide = false }
    if (webLogin) {
        AccountLoginDialog(
            onDismiss = { webLogin = false },
            onConfirm = { session ->
                webLogin = false
                onCookieLogin(session)
            },
        )
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        // Separate destinations reset list scroll; long listening reports never burden the home page.
        key(route.page, route.period) {
            LazyColumn(
                modifier = Modifier.widthIn(max = 560.dp).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bridgeFooterInset(144.dp)),
                verticalArrangement = Arrangement.spacedBy(if (route.page == MinePage.REPORT) 8.dp else 12.dp),
            ) {
                item("heading") {
                    MinePageHeader(
                        title = if (route.page == MinePage.REPORT) route.period?.label ?: route.page.title else route.page.title,
                        onBack = if (route.page == MinePage.HOME) null else ::goBack,
                    )
                }
                when (route.page) {
                    MinePage.HOME -> {
                        item("account") {
                            AccountSummaryCard(state)
                        }
                        item("login") {
                            RoundedColumn {
                                Row(
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Button(
                                        modifier = Modifier.weight(1f),
                                        text = "账号登录",
                                        enabled = !state.accountLoading,
                                        onClick = {
                                            onStopQr()
                                            manualLogin = false
                                            loginNotice = false
                                            webLogin = true
                                        },
                                        appearance = ButtonAppearance.Subtle,
                                    )
                                    Button(
                                        modifier = Modifier.weight(1f),
                                        text = "扫码登录",
                                        enabled = !state.accountLoading && !state.qrLogin.waiting,
                                        onClick = {
                                            manualLogin = false
                                            loginNotice = false
                                            onStartQr()
                                        },
                                    )
                                }
                                if (state.accountLoading) LoadingBlock("正在验证网易云账号…")
                                if (loginNotice && accountId == null) {
                                    Text("请先连接网易云账号", modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                                        color = SaltTheme.colors.subText)
                                }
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
                        state.accountError?.let { error ->
                            item("account-error") { MessageBlock("账号状态需要处理", error) }
                        }
                        item("account-group") {
                            MinePreferenceGroup("账号与记录") {
                                MineCategoryRow(MinePage.ACCOUNT, if (accountId == null) "登录后可用" else
                                    if (state.accountLoading) "验证中…" else "已连接", ::open)
                                MineCategoryRow(MinePage.REPORTS, if (accountId == null) "登录后可用" else "服务端记录", ::open)
                            }
                        }
                        item("experience-group") {
                            MinePreferenceGroup("使用体验") {
                                Item(onClick = { backgroundGuide = true }, text = "后台播放设置",
                                    sub = batteryExemption.label + " · 管理电池无限制", arrowType = ItemArrowType.Arrow)
                                MineCategoryRow(MinePage.PLAYBACK, qualityLabel(state.quality), ::open)
                                MineCategoryRow(MinePage.APPEARANCE, appearanceLabel(state.darkTheme), ::open)
                            }
                        }
                        item("connection-group") {
                            MinePreferenceGroup("应用与连接") {
                                MineCategoryRow(MinePage.CONNECTION, hostLabel(state), ::open)
                            }
                        }
                        item("footer") { MineFooter() }
                    }
                    MinePage.ACCOUNT -> {
                        item("account-summary") { AccountSummaryCard(state) }
                        state.accountError?.let { error ->
                            item("account-error") { MessageBlock("账号状态需要处理", error) }
                        }
                        item("session") {
                            MinePreferenceGroup("账号资料") {
                                state.account?.signature?.takeIf { it.isNotBlank() }?.let {
                                    ItemValue(text = "签名", sub = it)
                                }
                                Item(
                                    onClick = { if (!state.accountLoading) onRefreshSession() },
                                    text = "刷新登录状态及等级",
                                    sub = if (state.accountLoading) "正在刷新…" else "手动刷新现有会话",
                                    arrowType = ItemArrowType.Arrow,
                                )
                                if (state.accountLoading) LoadingBlock("正在刷新账号…")
                                state.accountLevel?.let { level ->
                                    ItemValue(text = "等级", sub = level.level?.toString() ?: "未返回")
                                    ItemValue(text = "累计播放次数", sub = level.playCount?.toString() ?: "未返回")
                                    ItemValue(text = "登录天数", sub = level.loginCount?.toString() ?: "未返回")
                                }
                            }
                        }
                        item("vip") {
                            MinePreferenceGroup("会员权益") {
                                Item(onClick = { if (!state.vipLoading) onVipDetails() }, text = "会员权益详情",
                                    sub = if (state.vipLoading) "读取中…" else "只读服务端状态", arrowType = ItemArrowType.Arrow)
                                if (state.vipLoading) LoadingBlock("正在读取会员详情…")
                                state.vipError?.let { Text(it, color = SaltTheme.colors.subText,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
                                state.vipDetails?.let { vip ->
                                    ItemValue(text = "黑胶等级", sub = vip.redVipLevel?.toString() ?: "未返回")
                                    vip.memberships.forEach { membership ->
                                        ItemValue(text = membership.category, sub = listOfNotNull(
                                            membership.level?.let { "等级 $it" }, membership.code?.let { "类型 $it" }
                                        ).joinToString(" · "))
                                    }
                                }
                            }
                        }
                        item("session-actions") {
                            MinePreferenceGroup("会话管理") {
                                Item(onClick = { if (!state.accountLoading) { navigate(MineRoute()); onStopQr(); webLogin = true } },
                                    text = "切换账号", arrowType = ItemArrowType.Arrow)
                                Button(onClick = onLogout, text = "退出登录", enabled = !state.accountLoading,
                                    appearance = ButtonAppearance.Subtle, modifier = Modifier.fillMaxWidth().padding(12.dp))
                            }
                        }
                    }
                    MinePage.REPORTS -> {
                        item("periods") {
                            MinePreferenceGroup("选择统计时间") {
                                ListeningPeriod.entries.forEach { period ->
                                    Item(onClick = {
                                        if (accountId != null) {
                                            navigate(MineRoute(MinePage.REPORT, accountId, period))
                                            onListeningReport(period)
                                        }
                                    }, text = period.label, arrowType = ItemArrowType.Arrow)
                                }
                            }
                        }
                        item("report-note") {
                            Text("仅显示网易云服务端返回的实际记录，未返回的数据标记为未知。",
                                modifier = Modifier.padding(horizontal = 4.dp), color = SaltTheme.colors.subText, fontSize = 13.sp)
                        }
                    }
                    MinePage.REPORT -> listeningReportPage(state, route.period, onListeningReport)
                    MinePage.PLAYBACK -> {
                        item("audio") {
                            MinePreferenceGroup("播放") {
                                Item(onClick = onQuality, text = "默认音质", sub = qualityLabel(state.quality),
                                    arrowType = ItemArrowType.Arrow)
                                ItemSwitcher(state = state.playbackReportingEnabled, onChange = onPlaybackReporting, text = "同步真实听歌记录")
                                Item(onClick = { backgroundGuide = true }, text = "后台播放设置",
                                    sub = batteryExemption.label + " · 管理电池无限制", arrowType = ItemArrowType.Arrow)
                            }
                        }
                        item("cache") {
                            MinePreferenceGroup("存储") {
                                Item(onClick = { open(MinePage.CACHE) }, text = "缓存管理",
                                    sub = "系统缓存：" + formatCacheBytes(state.managedCache?.systemCacheBytes ?: -1L), arrowType = ItemArrowType.Arrow)
                            }
                        }
                        if (state.diagnostics.isNotEmpty()) item("playback-diagnostics") {
                            MinePreferenceGroup("操作结果") {
                                state.diagnostics.forEach { Text(it, color = SaltTheme.colors.subText,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
                            }
                        }
                    }
                    MinePage.CACHE -> {
                        item("system-cache") {
                            MinePreferenceGroup("应用系统缓存") {
                                ItemValue(text = "Android 系统统计", sub = formatCacheBytes(state.managedCache?.systemCacheBytes ?: -1L))
                                Text("统计本桥接应用所在存储卷的全部系统缓存，包括授权音频、封面图片、代码缓存等；不包含 APK 或非缓存用户数据。其他存储卷可能不在此统计中。此数值不等于本页两项可清理缓存的总和，清理后系统统计可能有延迟。",
                                    color = SaltTheme.colors.subText, fontSize = 13.sp, modifier = Modifier.padding(14.dp))
                            }
                        }
                        item("cache-path") {
                            MinePreferenceGroup("授权音频缓存（可管理部分）") {
                                val snapshot = state.managedCache
                                if (snapshot == null) {
                                    Text("缓存状态尚未读取", color = SaltTheme.colors.subText,
                                        modifier = Modifier.padding(14.dp))
                                } else {
                                    ItemValue(text = "当前：" + cacheLocationLabel(snapshot.activeLocation), sub = formatCacheBytes(snapshot.currentBytes))
                                    Text(snapshot.activePath, color = SaltTheme.colors.subText,
                                        fontSize = 12.sp, modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp))
                                    ItemValue(text = "其他可访问的授权音频缓存", sub = formatCacheBytes(snapshot.otherBytes))
                                    Text("这里只统计磁盘授权音频文件；播放时的临时内存分段缓冲不计入磁盘容量，故播放中也可能显示 0 B。",
                                        color = SaltTheme.colors.subText, fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp))
                                    snapshot.notice?.let { Text(it, color = SaltTheme.colors.subText,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
                                }
                                Item(onClick = onRefreshCache, text = "刷新缓存状态",
                                    sub = if (state.cacheUpdating) "正在处理…" else "读取真实容量", arrowType = ItemArrowType.Arrow)
                            }
                        }
                        item("cover-cache") {
                            MinePreferenceGroup("封面图片缓存（磁盘）") {
                                ItemValue(text = "Coil 封面条目容量", sub = formatCacheBytes(state.coverCacheBytes))
                                Text("使用图片加载器自身的缓存接口统计与清理。正在读取的条目可能稍后释放；不清理内存图片或授权音频，也不包含缓存日志占用。",
                                    modifier = Modifier.padding(14.dp), color = SaltTheme.colors.subText, fontSize = 13.sp)
                                Button(onClick = { clearCoverCacheDialog = true }, text = "清理封面图片缓存",
                                    enabled = !state.cacheUpdating && state.coverCacheBytes >= 0,
                                    modifier = Modifier.fillMaxWidth().padding(12.dp))
                            }
                        }
                        if (state.cacheMessage != null || state.cacheError != null) item("cache-operation-result") {
                            MinePreferenceGroup("缓存操作结果") {
                                state.cacheMessage?.let { Text(it, color = SaltTheme.colors.subText, modifier = Modifier.padding(14.dp)) }
                                state.cacheError?.let { Text(it, color = SaltTheme.colors.subText, modifier = Modifier.padding(14.dp)) }
                            }
                        }
                        item("choose-cache-location") {
                            MinePreferenceGroup("选择缓存存档位置") {
                                val snapshot = state.managedCache
                                if (snapshot != null) {
                                    ItemValue(text = "下次启动所选位置", sub = cacheLocationLabel(snapshot.selectedLocation))
                                    Item(onClick = { if (!state.cacheUpdating) onSelectCacheLocation(ManagedCacheDirectory.Location.INTERNAL) },
                                        text = "恢复默认（应用内部缓存）", arrowType = ItemArrowType.Arrow)
                                    Text(snapshot.internalPath, color = SaltTheme.colors.subText, fontSize = 12.sp,
                                        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp))
                                    if (snapshot.externalPath != null) {
                                        Item(onClick = { if (!state.cacheUpdating) onSelectCacheLocation(ManagedCacheDirectory.Location.APP_EXTERNAL) },
                                            text = "应用专属外部缓存", arrowType = ItemArrowType.Arrow)
                                        Text(snapshot.externalPath, color = SaltTheme.colors.subText, fontSize = 12.sp,
                                            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp))
                                    } else ItemValue(text = "应用专属外部缓存", sub = "当前不可用")
                                }
                                Text("仅支持系统提供的应用专属缓存目录，不支持任意共享文件夹。切换将在模块进程下次启动后生效，旧缓存保留并可清理。",
                                    modifier = Modifier.padding(14.dp), color = SaltTheme.colors.subText, fontSize = 13.sp)
                            }
                        }
                        item("clear-managed-cache") {
                            MinePreferenceGroup("缓存清理") {
                                if (state.managedCache?.busy == true) Text("正在播放或读取，停止后刷新缓存状态再清理。",
                                    modifier = Modifier.padding(14.dp), color = SaltTheme.colors.subText)
                                Text("此按钮只清理可再生成授权音频缓存。封面可用独立按钮清理；代码缓存、其他未识别缓存、椒盐原生缓存和用户数据不受影响。如需系统缓存清理，请使用 Android 应用存储设置，不要选择清除用户数据。",
                                    modifier = Modifier.padding(14.dp), color = SaltTheme.colors.subText, fontSize = 13.sp)
                                Button(onClick = { clearCacheDialog = true }, text = "清理授权音频缓存",
                                    enabled = !state.cacheUpdating && state.managedCache != null && state.managedCache.busy != true,
                                    modifier = Modifier.fillMaxWidth().padding(12.dp))
                            }
                        }
                    }
                    MinePage.APPEARANCE -> {
                        item("appearance") {
                            MinePreferenceGroup("显示") {
                                Item(onClick = {
                                    onDark(when (state.darkTheme) {
                                        null -> true
                                        true -> false
                                        false -> null
                                    })
                                }, text = "外观", sub = appearanceLabel(state.darkTheme), arrowType = ItemArrowType.Arrow)
                            }
                        }
                        item("effects") {
                            MinePreferenceGroup("视觉与动画") {
                                ItemSwitcher(state = state.glassEnabled, onChange = onGlass, text = "液态玻璃效果")
                                Text(
                                    navigationMaterialStatusLabel(state.glassEnabled, navigationMaterialMode),
                                    color = SaltTheme.colors.subText, fontSize = 13.sp,
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp),
                                )
                                ItemSwitcher(state = state.reduceMotion, onChange = onReduceMotion, text = "减少动态效果")
                            }
                        }
                    }
                    MinePage.CONNECTION -> {
                        item("host") {
                            MinePreferenceGroup("椒盐连接") {
                                Item(onClick = onOpenSalt, text = "打开椒盐音乐", sub = state.hostVersion, arrowType = ItemArrowType.Arrow)
                                ItemValue(text = "适配状态", sub = if (state.hostCompatible) "已适配当前版本" else "当前版本待验证")
                                ItemValue(text = "队列能力", sub = if (state.queueCapability) "宿主已声明支持" else "未连接或未声明")
                                ItemValue(text = "播放回执", sub = if (state.playbackCapability) "宿主已声明支持" else "未连接或未声明")
                            }
                        }
                        item("playback-stability") {
                            MinePreferenceGroup("播放稳定性") {
                                ItemValue(text = "自适应预缓冲", sub = "24 秒目标 · 16 MiB 上限")
                                Text("在已核验的椒盐 13.1.0 中，对已确认且仍授权的当前解码文件自动尝试提前读取；实际缓冲随音质、内存及服务响应变化。不是整首下载，也不保证断网后必然连续播放。",
                                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
                                    fontSize = 13.sp, color = SaltTheme.colors.subText)
                                OutputProtectionExperimentSetting()
                            }
                        }
                        item("descriptor-diagnostics") {
                            MinePreferenceGroup("高级诊断") {
                                FdTraceExperimentSetting()
                            }
                        }
                        item("sidebar-experiment") {
                            MinePreferenceGroup("原生入口") {
                                NativeSidebarExperimentSetting()
                            }
                        }
                        item("copy-playback-diagnostics") {
                            PlaybackDiagnosticsCopy()
                        }
                        if (state.diagnostics.isNotEmpty()) item("diagnostics") {
                            MinePreferenceGroup("诊断信息") {
                                state.diagnostics.forEach { Text(it, color = SaltTheme.colors.subText,
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) }
                            }
                        }
                        item("connection-footer") { MineFooter() }
                    }
                }
            }
        }
    }
}

internal enum class MinePage(val title: String, val accountBound: Boolean = false) {
    HOME("我的"), ACCOUNT("账号与会员", true), REPORTS("听歌报告", true),
    REPORT("听歌详情", true), PLAYBACK("播放与缓存"), CACHE("缓存管理"), APPEARANCE("外观与交互"),
    CONNECTION("连接与诊断"),
}

internal data class MineRoute(
    val page: MinePage = MinePage.HOME,
    val accountId: Long? = null,
    val period: ListeningPeriod? = null,
) {
    fun validFor(currentAccountId: Long?): MineRoute = when {
        page.accountBound && (currentAccountId == null || accountId != currentAccountId) -> MineRoute()
        page == MinePage.REPORT && period == null -> MineRoute(MinePage.REPORTS, accountId)
        else -> this
    }

    fun back(): MineRoute = when (page) {
        MinePage.REPORT -> MineRoute(MinePage.REPORTS, accountId)
        MinePage.CACHE -> MineRoute(MinePage.PLAYBACK)
        else -> MineRoute()
    }
}

@Composable
private fun PlaybackDiagnosticsCopy() {
    val context = LocalContext.current
    var notice by remember { mutableStateOf<String?>(null) }
    MinePreferenceGroup("播放诊断报告") {
        Item(
            onClick = {
                notice = try {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    if (clipboard == null) {
                        "剪贴板暂不可用"
                    } else {
                        val clip = ClipData.newPlainText("SaltNetease 播放诊断", PlaybackDiagnostics.report())
                        if (Build.VERSION.SDK_INT >= 24) {
                            clip.description.extras = PersistableBundle().apply {
                                putBoolean("android.content.extra.IS_SENSITIVE", true)
                            }
                        }
                        clipboard.setPrimaryClip(clip)
                        "已复制，可粘贴回传。"
                    }
                } catch (_: Exception) {
                    "复制失败，请重试"
                }
            },
            text = "复制播放诊断",
            sub = "仅模块当前进程的阶段、状态与读取异常",
            arrowType = ItemArrowType.Arrow,
        )
        Text(
            "复现问题后复制；报告不含账号、签名、链接或凭据。椒盐宿主日志请另从 LSPosed 导出。模块进程重启后旧报告不保留。",
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            color = SaltTheme.colors.subText, fontSize = 13.sp,
        )
        notice?.let { Text(it, modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            color = SaltTheme.colors.subText) }
    }
}

@Composable
private fun MinePageHeader(title: String, onBack: (() -> Unit)?) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            Box(modifier = Modifier.size(48.dp).clip(RoundedCornerShape(24.dp))
                .clickable(role = Role.Button, onClick = onBack), contentAlignment = Alignment.Center) {
                LineIcon(BridgeIcon.Back, contentDescription = "返回")
            }
        }
        Text(title, fontSize = 28.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp))
    }
}

@Composable
private fun AccountSummaryCard(state: MineUiState) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val account = state.account
            if (account != null) {
                Artwork(url = account.avatarUrl, title = account.nickname, size = 56.dp, corner = 18.dp)
            } else {
                Box(modifier = Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)),
                    contentAlignment = Alignment.Center) {
                    LineIcon(BridgeIcon.Mine, tint = SaltTheme.colors.highlight, modifier = Modifier.size(28.dp))
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(text = account?.nickname ?: "连接你的网易云音乐",
                    fontSize = 20.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(text = when {
                    account == null -> "同步喜欢、歌单和最近播放"
                    account.vip -> "网易云音乐会员"
                    account.vipType == null -> "会员状态未返回"
                    else -> "网易云音乐账号"
                }, color = SaltTheme.colors.subText, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun MinePreferenceGroup(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, modifier = Modifier.padding(start = 12.dp), fontSize = 13.sp, fontWeight = FontWeight.Medium,
            color = SaltTheme.colors.subText)
        RoundedColumn { content() }
    }
}

@Composable
private fun MineCategoryRow(page: MinePage, subtitle: String, onOpen: (MinePage) -> Unit) {
    Item(onClick = { onOpen(page) }, text = page.title, sub = subtitle, arrowType = ItemArrowType.Arrow)
}

private fun LazyListScope.listeningReportPage(state: MineUiState, period: ListeningPeriod?, onLoad: (ListeningPeriod) -> Unit) {
    if (period == null) return
    item("report-actions") {
        RoundedColumn {
            Item(onClick = { if (!state.reportLoading) onLoad(period) }, text = "刷新报告",
                sub = if (state.reportLoading) "正在读取…" else "重新获取服务端记录", arrowType = ItemArrowType.Arrow)
        }
    }
    if (state.reportLoading) {
        item("report-loading") { LoadingBlock("正在获取实际服务端记录…") }
        return
    }
    state.reportError?.let {
        item("report-error") { MessageBlock("报告暂不可用", it, "重试") { onLoad(period) } }
        return
    }
    val report = state.report?.takeIf { it.period == period }
    if (report == null) {
        item("report-empty") { MessageBlock("暂无报告", "刷新后查看所选时间范围的记录", "读取报告") { onLoad(period) } }
        return
    }
    item("report-overview") {
        MinePreferenceGroup("报告概览") {
            ItemValue(text = report.period.label, sub = report.durationMs?.let { "${it / 60000} 分钟" } ?: "收听时长未返回")
            report.notes?.let { Text(it, color = SaltTheme.colors.subText,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp), fontSize = 13.sp) }
        }
    }
    if (report.years.isNotEmpty()) {
        item("years-heading") { SectionTitle("年度足迹") }
        itemsIndexed(report.years, key = { index, _ -> "year:$index" }) { _, year ->
            RoundedColumn {
                ItemValue(text = "${year.year} 年", sub = listOf(year.durationMs?.let { "${it / 60000} 分钟" } ?: "时长未返回",
                    year.listenCount?.let { "听歌总数 $it" } ?: "听歌总数未返回").joinToString(" · "))
            }
        }
    }
    if (report.days.isNotEmpty()) {
        item("days-heading") { SectionTitle("分类时长") }
        itemsIndexed(report.days, key = { index, _ -> "day:$index" }) { _, day ->
            RoundedColumn {
                ItemValue(text = day.period, sub = listOfNotNull(
                    day.musicMs?.let { "音乐 ${it / 60000} 分钟" },
                    day.podcastMs?.let { "播客 ${it / 60000} 分钟" },
                    day.audiobookMs?.let { "有声书 ${it / 60000} 分钟" },
                ).joinToString(" · ").ifBlank { "分类时长未返回" })
            }
        }
    }
    if (report.rows.isNotEmpty()) {
        item("songs-heading") { SectionTitle("曲目记录") }
        itemsIndexed(report.rows, key = { index, _ -> "song:$index" }) { _, record ->
            RoundedColumn {
                ItemValue(text = record.song.name, sub = record.playCount?.let { "$it 次" }
                    ?: record.playedAtEpochMs?.let { java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it)) }
                    ?: "次数及日期未返回")
            }
        }
    }
    if (report.rows.isEmpty() && report.years.isEmpty() && report.days.isEmpty()) {
        item("statistics-empty") { Text("服务端没有返回相应统计", color = SaltTheme.colors.subText) }
    }
}

@Composable
private fun MineFooter() {
    Text(
        text = "椒盐网易云桥 · 独立非官方模块\n网易云负责授权曲库，椒盐负责原生播放",
        color = SaltTheme.colors.subText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp),
    )
}

private fun appearanceLabel(dark: Boolean?) = when (dark) {
    null -> "跟随系统"
    true -> "深色模式"
    false -> "浅色模式"
}

private fun hostLabel(state: MineUiState) = when {
    !state.hostInstalled -> "未检测到椒盐"
    state.hostCompatible -> "已适配"
    else -> "版本待验证"
}

@Composable
private fun QrLoginSection(state: QrLoginUiState, onStartQr: () -> Unit, onStopQr: () -> Unit) {
    if (!state.waiting && !state.expired && state.error == null) return
    Text(text = state.error ?: state.status, color = SaltTheme.colors.subText, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp))
    if (state.waiting) {
        state.qrUrl?.let { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { QrImage(value = it) } }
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

private fun cacheLocationLabel(location: ManagedCacheDirectory.Location) = when (location) {
    ManagedCacheDirectory.Location.INTERNAL -> "应用内部缓存"
    ManagedCacheDirectory.Location.APP_EXTERNAL -> "应用专属外部缓存"
}

private fun formatCacheBytes(bytes: Long): String = when {
    bytes < 0 -> "容量未能读取"
    bytes >= 1024 * 1024 -> "%.1f MiB".format(bytes / 1024.0 / 1024.0)
    bytes >= 1024 -> "%.1f KiB".format(bytes / 1024.0)
    else -> "$bytes B"
}

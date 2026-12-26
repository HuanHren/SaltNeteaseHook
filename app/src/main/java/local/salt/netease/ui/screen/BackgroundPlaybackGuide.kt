@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui.screen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import local.salt.netease.ui.BackgroundGuidePolicy

/** Android Doze status only. Vendor per-app power policy is not a public Android API. */
internal enum class AndroidBatteryExemption(val label: String) {
    EXEMPT("Android 电池优化：已豁免"),
    NOT_EXEMPT("Android 电池优化：未豁免"),
    UNKNOWN("Android 电池优化：状态无法读取"),
}

internal enum class SettingsOpenResult { OPENED, FALLBACK, UNAVAILABLE }

/** No permission request, private API, or system setting writes. Only user navigation. */
internal object BackgroundPlaybackSettings {
    fun appDetailsIntent(packageName: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

    fun androidBatteryIntent(): Intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)

    // General MIUI power-management page only. PowerDetailActivity is proprietary and may
    // be private or require undocumented extras; do not target it.
    fun miuiPowerIntent(): Intent = Intent().setComponent(
        ComponentName("com.miui.securitycenter", "com.miui.powercenter.PowerMainActivity"),
    )

    fun exemption(context: Context): AndroidBatteryExemption =
        readExemption {
            context.getSystemService(PowerManager::class.java)
                ?.isIgnoringBatteryOptimizations(context.packageName)
        }

    internal fun readExemption(read: () -> Boolean?): AndroidBatteryExemption = try {
        when (read()) {
            true -> AndroidBatteryExemption.EXEMPT
            false -> AndroidBatteryExemption.NOT_EXEMPT
            null -> AndroidBatteryExemption.UNKNOWN
        }
    } catch (_: RuntimeException) {
        AndroidBatteryExemption.UNKNOWN
    }

    fun open(context: Context, primary: Intent, fallback: Intent? = null): SettingsOpenResult =
        openWithFallback(primary, fallback) { intent ->
            // Android enforces exported components/permissions; never bypass those checks.
            context.startActivity(Intent(intent).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }

    internal fun openWithFallback(
        primary: Intent,
        fallback: Intent?,
        launch: (Intent) -> Unit,
    ): SettingsOpenResult {
        try {
            launch(primary)
            return SettingsOpenResult.OPENED
        } catch (_: RuntimeException) {
            // OEM or Android Settings may not provide a resolvable/exported page.
        }
        if (fallback != null) {
            try {
                launch(fallback)
                return SettingsOpenResult.FALLBACK
            } catch (_: RuntimeException) {
                // Keep the panel available and leave manual instructions visible.
            }
        }
        return SettingsOpenResult.UNAVAILABLE
    }
}

/** The real Android reader is the default; layout-only previews explicitly provide
 * UNKNOWN because layoutlib does not implement the power exemption service. */
internal val LocalBatteryExemptionReader = staticCompositionLocalOf<(Context) -> AndroidBatteryExemption> {
    BackgroundPlaybackSettings::exemption
}

/** Read the actual Android status on entry and on returning from system settings. */
@Composable
internal fun rememberBackgroundBatteryExemption(refreshGeneration: Int = 0): AndroidBatteryExemption {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val readExemption = LocalBatteryExemptionReader.current
    var exemption by remember(context, refreshGeneration, readExemption) { mutableStateOf(readExemption(context)) }
    DisposableEffect(context, lifecycleOwner, refreshGeneration, readExemption) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                exemption = readExemption(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    return exemption
}

/** Glass belongs to the underlying page, never the text-bearing confirmation surface. */
@Composable
internal fun OpaqueDialogSurface(content: @Composable () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(SaltTheme.colors.background.copy(alpha = 1f))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) { content() }
}

@Composable
internal fun BackgroundPlaybackGuide(firstUse: Boolean = false, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val isMiui = BackgroundGuidePolicy.isAffectedOem(Build.MANUFACTURER)
    var refreshGeneration by remember { mutableStateOf(0) }
    val exemption = rememberBackgroundBatteryExemption(refreshGeneration)
    var notice by remember { mutableStateOf<String?>(null) }
    fun open(primary: Intent, fallback: Intent? = null) {
        notice = when (BackgroundPlaybackSettings.open(context, primary, fallback)) {
            SettingsOpenResult.OPENED -> null
            SettingsOpenResult.FALLBACK -> "首选设置页不可用，已打开备选系统设置。"
            SettingsOpenResult.UNAVAILABLE -> "无法打开系统设置，请按照上方路径手动操作。"
        }
        // Deliberately keep the panel open so the status can refresh on return
        // and the user can try another route without losing the guide.
    }
    Dialog(onDismissRequest = onDismiss) {
        OpaqueDialogSurface {
            Column(
                modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("后台播放设置", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                Text(exemption.label, fontWeight = FontWeight.Medium, color = SaltTheme.colors.text)
                Text(
                    if (isMiui) "Android 豁免状态不等于小米系统的「无限制」状态；后者无法通过公开接口准确读取，请在系统页面确认。"
                    else "这是 Android 电池优化豁免状态；厂商另设的后台限制可能无法读取，请在系统页面确认。",
                    color = SaltTheme.colors.subText, fontSize = 13.sp,
                )
                Button(text = "刷新电池状态", onClick = { refreshGeneration++ },
                    appearance = ButtonAppearance.Subtle, modifier = Modifier.fillMaxWidth())
                Text("切换应用或锁屏无声时，可尝试仅为「椒盐网易云桥」设置电池「无限制」（部分系统称不受限制或允许后台活动）。无需修改椒盐音乐的电池设置。", color = SaltTheme.colors.text)
                Text("操作：系统设置 → 应用管理 → 椒盐网易云桥 → 电池 / 省电策略 → 无限制",
                    color = SaltTheme.colors.subText, fontSize = 13.sp)
                Text("实际开关由系统提供，你自行选择。此设置可能增加后台耗电，也不保证解决所有播放问题。",
                    color = SaltTheme.colors.subText, fontSize = 13.sp)
                notice?.let { Text(it, color = SaltTheme.colors.text) }
                Button(text = "打开本应用设置", onClick = {
                    open(BackgroundPlaybackSettings.appDetailsIntent(context.packageName),
                        BackgroundPlaybackSettings.androidBatteryIntent())
                }, modifier = Modifier.fillMaxWidth())
                if (isMiui) Button(text = "打开小米电池管理（备选）", onClick = {
                    open(BackgroundPlaybackSettings.miuiPowerIntent(),
                        BackgroundPlaybackSettings.appDetailsIntent(context.packageName))
                }, appearance = ButtonAppearance.Subtle, modifier = Modifier.fillMaxWidth())
                Button(text = "打开 Android 电池优化列表", onClick = {
                    open(BackgroundPlaybackSettings.androidBatteryIntent(),
                        BackgroundPlaybackSettings.appDetailsIntent(context.packageName))
                }, appearance = ButtonAppearance.Subtle, modifier = Modifier.fillMaxWidth())
                if (firstUse) Text("以后也能在「我的 → 后台播放设置」重新打开本页面。",
                    color = SaltTheme.colors.subText, fontSize = 13.sp)
                Button(text = if (firstUse) "稍后设置" else "关闭", onClick = onDismiss,
                    appearance = ButtonAppearance.Subtle, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}

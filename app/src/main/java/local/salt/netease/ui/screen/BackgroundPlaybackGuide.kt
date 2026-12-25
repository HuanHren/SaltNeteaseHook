@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui.screen

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import local.salt.netease.ui.BackgroundGuidePolicy

/** No permission request and no system setting writes. Only user-initiated navigation. */
internal object BackgroundPlaybackSettings {
    fun appDetailsIntent(packageName: String): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null))

    fun miuiPowerIntent(): Intent = Intent().setComponent(
        ComponentName("com.miui.securitycenter", "com.miui.powercenter.PowerMainActivity"),
    )

    fun open(context: Context, intent: Intent): Boolean {
        return try {
            // Use the ordinary Android permission boundary; never start an unexported Activity.
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: RuntimeException) {
            false
        }
    }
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
internal fun BackgroundPlaybackGuide(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val isMiui = BackgroundGuidePolicy.isAffectedOem(Build.MANUFACTURER)
    var failed by remember { mutableStateOf(false) }
    fun open(intent: Intent) {
        if (BackgroundPlaybackSettings.open(context, intent)) onDismiss()
        else failed = true
    }
    Dialog(onDismissRequest = onDismiss) {
        OpaqueDialogSurface {
            Text("后台播放设置", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("系统可能在切换应用或锁屏时限制网易云桥的网络读取，导致椒盐仍显示播放却没有声音。", color = SaltTheme.colors.text)
            Text("请仅为「椒盐网易云桥」设置电池「无限制」（部分系统称不受限制或允许后台活动）。不需要修改椒盐音乐的电池设置。", color = SaltTheme.colors.text)
            Text("操作：系统设置 → 应用管理 → 椒盐网易云桥 → 电池 / 省电策略 → 无限制",
                color = SaltTheme.colors.subText, fontSize = 13.sp)
            Text("此设置由你自行选择，可能增加后台耗电。应用不会自动修改系统电池策略。", color = SaltTheme.colors.subText, fontSize = 13.sp)
            if (failed) Text("无法打开此设置入口，请按照上方路径手动操作。", color = SaltTheme.colors.text)
            Button(text = "打开本应用设置", onClick = {
                open(BackgroundPlaybackSettings.appDetailsIntent(context.packageName))
            }, modifier = Modifier.fillMaxWidth())
            if (isMiui) Button(text = "打开小米电池管理（备选）", onClick = {
                open(BackgroundPlaybackSettings.miuiPowerIntent())
            }, appearance = ButtonAppearance.Subtle, modifier = Modifier.fillMaxWidth())
            Button(text = "稍后设置", onClick = onDismiss, appearance = ButtonAppearance.Subtle,
                modifier = Modifier.fillMaxWidth())
        }
    }
}

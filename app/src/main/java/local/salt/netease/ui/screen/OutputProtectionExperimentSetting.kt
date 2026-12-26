@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui.screen

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.ItemSwitcher
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import local.salt.netease.host.OutputProtectionPreferences

/** Prevention of a false-running playhead is distinct from network/OS keepalive. */
@Composable
internal fun OutputProtectionExperimentSetting() {
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(OutputProtectionPreferences.requested(context)) }
    var notice by remember { mutableStateOf<String?>(null) }
    ItemSwitcher(
        state = enabled,
        text = "持续无输出时暂停（实验）",
        onChange = { value ->
            notice = if (runCatching { OutputProtectionPreferences.setRequested(context, value) }.getOrDefault(false)) {
                enabled = value
                "已保存，完全退出并重启椒盐后生效。"
            } else "保存失败，请重试。"
        },
    )
    Text("仅当椒盐已确认播放过当前桥接曲目、持续至少 4 秒未报告输出且播放进度仍前进，尝试请求暂停一次。正常缓冲不干预；不会自动恢复或跳歌。此状态不是实测声音或网络断开的证明。默认关闭。",
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp, color = SaltTheme.colors.subText)
    notice?.let { Text(it, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = SaltTheme.colors.subText, fontSize = 13.sp) }
}

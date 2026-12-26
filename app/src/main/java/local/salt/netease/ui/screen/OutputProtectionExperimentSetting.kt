@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.ItemSwitcher
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import local.salt.netease.host.OutputProtectionPreferences

/** Prevention of a false-running playhead is distinct from network/OS keepalive. */
@Composable
internal fun OutputProtectionExperimentSetting() {
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(OutputProtectionPreferences.requested(context)) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun setRequested(value: Boolean) {
        notice = if (runCatching { OutputProtectionPreferences.setRequested(context, value) }.getOrDefault(false)) {
            enabled = value
            "已保存，完全退出并重启椒盐后生效。"
        } else "保存失败，请重试。"
    }
    ItemSwitcher(
        state = enabled,
        text = "持续无输出时暂停（实验）",
        onChange = { value -> if (value) confirm = true else setRequested(false) },
    )
    Text("默认关闭。仅对已确认的桥接曲目，在持续至少 4 秒未报告输出且进度仍前进时尝试暂停一次。正常缓冲不干预；不会自动恢复或跳歌，不是保活或防断网开关。",
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp, color = SaltTheme.colors.subText)
    notice?.let { Text(it, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = SaltTheme.colors.subText, fontSize = 13.sp) }
    if (confirm) Dialog(onDismissRequest = { confirm = false }) {
        OpaqueDialogSurface {
            Text("启用播放输出保护？", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("宿主输出状态不是实际听感，可能存在误判。启用后符合条件时会请求暂停，需你手动继续播放。默认关闭；普通预缓冲不受此开关影响。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(text = "取消", onClick = { confirm = false }, appearance = ButtonAppearance.Subtle,
                    modifier = Modifier.weight(1f))
                Button(text = "确认启用", onClick = { setRequested(true); confirm = false },
                    modifier = Modifier.weight(1f))
            }
        }
    }
}

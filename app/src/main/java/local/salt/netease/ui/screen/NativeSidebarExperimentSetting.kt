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
import local.salt.netease.host.NativeSidebarPreferences

/** Prefer the verified native row, never claim that the host row has already mounted. */
@Composable
internal fun NativeSidebarExperimentSetting() {
    val context = LocalContext.current
    var requested by remember(context) { mutableStateOf(NativeSidebarPreferences.requested(context)) }
    var confirm by rememberSaveable { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    fun setRequested(value: Boolean) {
        notice = try {
            if (NativeSidebarPreferences.setRequested(context, value)) {
                requested = value
                "已保存，请完全退出椒盐音乐并重新启动。"
            } else "保存失败，请重试。"
        } catch (_: RuntimeException) { "保存失败，请重试。" }
    }
    ItemSwitcher(state = requested, onChange = { enabled ->
        if (enabled) confirm = true else setRequested(false)
    }, text = "原生侧栏入口（13.1.0）")
    Text(
        if (requested) "侧栏优先，仅适用于已核验的官方椒盐 13.1.0。打开侧栏并确认网易云音乐入口成功挂载后自动隐藏浮动入口；未挂载或打开失败则保留浮动入口。"
        else "已关闭固定侧栏，重启椒盐后保留浮动入口。其他版本或安装包不匹配时，也不会隐藏浮动入口。",
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp, color = SaltTheme.colors.subText,
    )
    notice?.let { Text(it, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = SaltTheme.colors.subText, fontSize = 13.sp) }
    if (confirm) Dialog(onDismissRequest = { confirm = false }) {
        OpaqueDialogSurface {
            Text("启用原生侧栏入口？", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("此入口已在指定官方 13.1.0 真机验证；不同安装包或 Compose 状态可能不显示，极端情况下可能导致宿主界面重启。设置、关于不改变；只有确认原生入口成功挂载才隐藏浮动入口。")
            Text("完全退出并重启椒盐才会生效。遇到异常请独立打开网易云桥关闭此选项，再重启椒盐。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(text = "取消", onClick = { confirm = false }, appearance = ButtonAppearance.Subtle,
                    modifier = Modifier.weight(1f))
                Button(text = "启用入口", onClick = { setRequested(true); confirm = false },
                    modifier = Modifier.weight(1f))
            }
        }
    }
}

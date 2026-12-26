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

/** An explicit opt-in, never a claim that the host row has already mounted. */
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
    }, text = "原生侧栏入口（实验）")
    Text(
        if (requested) "已申请启用实验，尚不代表入口已显示。仅适用于已核验的椒盐 13.1.0 安装包；重启椒盐后重新打开侧栏。"
        else "默认关闭。启用后尝试在椒盐原生侧栏的设置、关于之间添加入口；保留浮动入口。",
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp, color = SaltTheme.colors.subText,
    )
    notice?.let { Text(it, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = SaltTheme.colors.subText, fontSize = 13.sp) }
    if (confirm) Dialog(onDismissRequest = { confirm = false }) {
        OpaqueDialogSurface {
            Text("启用原生侧栏实验？", fontWeight = FontWeight.Bold, fontSize = 20.sp)
            Text("这是尚未经过真机验收的原生 Compose 注入。可能不显示，甚至导致椒盐界面重启。设置、关于及原浮动入口均保留。")
            Text("完全退出并重启椒盐才会生效。遇到异常请独立打开网易云桥关闭此选项，再重启椒盐。")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(text = "取消", onClick = { confirm = false }, appearance = ButtonAppearance.Subtle,
                    modifier = Modifier.weight(1f))
                Button(text = "启用实验", onClick = { setRequested(true); confirm = false },
                    modifier = Modifier.weight(1f))
            }
        }
    }
}

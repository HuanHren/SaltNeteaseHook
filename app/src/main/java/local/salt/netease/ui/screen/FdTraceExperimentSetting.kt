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
import local.salt.netease.audio.FdTracePreferences

@Composable
internal fun FdTraceExperimentSetting() {
    val context = LocalContext.current
    var enabled by remember(context) { mutableStateOf(FdTracePreferences.requested(context)) }
    var notice by remember { mutableStateOf<String?>(null) }
    ItemSwitcher(state = enabled, text = "播放文件诊断（限时）", onChange = { value ->
        notice = if (runCatching { FdTracePreferences.setRequested(context, value) }.getOrDefault(false)) {
            enabled = value
            "已保存；完全退出并重启椒盐与桥接后生效。"
        } else "保存失败，请重试。"
    })
    Text("默认关闭。只记录已授权文件的匿名打开、拖动、关闭与当前曲目变化；不会改变播放或自动预缓冲。每次会话最多 15 分钟或 512 条，关闭后请完全退出并重启椒盐。排障结束建议关闭。",
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
        fontSize = 13.sp, color = SaltTheme.colors.subText)
    notice?.let { Text(it, modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
        color = SaltTheme.colors.subText, fontSize = 13.sp) }
}

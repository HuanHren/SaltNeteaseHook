@file:OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)

package local.salt.netease.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.Text
import kotlinx.coroutines.CancellationException
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.data.ErrorMapper
import local.salt.netease.ui.model.SongUi

private enum class SupplementKind { CHORUS, WIKI, COVER }
private data class SupplementRequest(val kind: SupplementKind, val sequence: Int)

/**
 * Each request is initiated explicitly. URLs, actions and animation playback are not
 * accepted as commands; the native Salt player stays the sole audio owner.
 */
@Composable
internal fun SongSupplementPanel(song: SongUi, repository: BridgeRepository) {
    val account by repository.account.collectAsState()
    var request by remember(song.songId, account?.userId) { mutableStateOf<SupplementRequest?>(null) }
    val result by produceState<Pair<SupplementRequest, List<String>>?>(null, request, song.songId, account?.userId) {
        value = null
        val selected = request ?: return@produceState
        val messages = try {
            when (selected.kind) {
                SupplementKind.CHORUS -> repository.chorusSegment(song)?.let {
                    listOf("副歌：${formatDuration(it.startTimeMs)} – ${formatDuration(it.endTimeMs)}",
                        "仅提供时间参考，不改变正在播放的进度")
                } ?: listOf("服务未返回有效的副歌区间")
                SupplementKind.WIKI -> repository.wikiSummaryText(song).ifEmpty {
                    listOf("暂无可显示的音乐百科摘要")
                }
                SupplementKind.COVER -> repository.dynamicCoverMetadata(song)?.let { cover ->
                    val size = if (cover.width != null && cover.height != null)
                        "（${cover.width} × ${cover.height}）" else ""
                    listOf("服务返回有效动态封面链接$size", "当前仍使用静态封面，未开启动画播放")
                } ?: listOf("当前无可用动态封面，继续使用静态封面")
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            listOf(ErrorMapper.message(error))
        }
        value = selected to messages
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Button(text = "副歌", onClick = {
                request = SupplementRequest(SupplementKind.CHORUS, (request?.sequence ?: 0) + 1)
            })
            Button(text = "百科", onClick = {
                request = SupplementRequest(SupplementKind.WIKI, (request?.sequence ?: 0) + 1)
            })
            Button(text = "动态封面", enabled = account != null, onClick = {
                request = SupplementRequest(SupplementKind.COVER, (request?.sequence ?: 0) + 1)
            })
        }
        if (request != null) {
            val current = result
            if (current?.first != request) Text("正在读取…")
            else current?.second.orEmpty().forEach { Text(it) }
        }
    }
}

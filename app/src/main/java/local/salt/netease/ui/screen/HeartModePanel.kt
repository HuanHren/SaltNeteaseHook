package local.salt.netease.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.Text
import kotlinx.coroutines.launch
import local.salt.netease.ui.HeartModeSession
import local.salt.netease.ui.data.BridgeRepository
import local.salt.netease.ui.model.PlaylistDetailUi

@OptIn(com.moriafly.salt.ui.UnstableSaltUiApi::class)
@Composable
fun HeartModePanel(repository: BridgeRepository, detail: PlaylistDetailUi) {
    val account by repository.account.collectAsState()
    val accountId = account?.userId ?: return
    val candidates = detail.songs.filter { it.playable }.distinctBy { it.songId }
    // Synthetic daily/liked views do not expose real playlist IDs.
    if (detail.playlist.id <= 0 || candidates.isEmpty()) return
    val session = remember(accountId, detail.playlist.id, candidates.map { it.songId }) {
        HeartModeSession(repository, accountId, detail)
    }
    val state by session.state.collectAsState()
    val scope = rememberCoroutineScope()
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SectionTitle("心动模式")
            Text("选一首种子歌曲，预览服务推荐的批次。部分歌单可能不受支持。")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(candidates, key = { it.songId }) { song ->
                    Button(
                        onClick = { session.selectSeed(song.songId) },
                        text = if (song.songId == state.seedId) "✓ ${song.title}" else song.title,
                        enabled = !state.loading,
                        appearance = ButtonAppearance.Subtle,
                    )
                }
            }
            Button(onClick = { scope.launch { session.load() } },
                text = if (state.loading) "正在处理…" else "获取推荐批次",
                enabled = !state.loading && state.seedId != null)
            state.message?.let { Text(it) }
            state.batch?.let { batch ->
                Text("已收到 ${batch.songs.size} 首 · ${batch.songs.count { it.playable }} 首可交接")
                batch.songs.take(5).forEach { song ->
                    Text("${song.title} · ${song.artists}${if (song.playable) "" else "（不可用）"}")
                }
                if (batch.songs.size > 5) Text("及另外 ${batch.songs.size - 5} 首")
                Button(onClick = { scope.launch { session.play() } }, text = "播放该批次（替换当前播放队列）",
                    enabled = !state.loading && batch.songs.any { it.playable })
            }
        }
    }
}

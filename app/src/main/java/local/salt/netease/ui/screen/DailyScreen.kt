@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import local.salt.netease.ncmapi.session.SessionInfo
import local.salt.netease.ui.model.DiscoverUiState
import local.salt.netease.ui.model.SongUi
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Not a synthetic editable playlist: daily recommendation actions have their own page. */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun DailyScreen(
    state: DiscoverUiState,
    onBack: () -> Unit,
    onPlayAll: () -> Unit,
    onRefreshDaily: () -> Unit,
    onHistory: () -> Unit,
    onSong: (SongUi) -> Unit,
    onMore: (SongUi, Int, List<SongUi>) -> Unit,
    onDislikeDaily: (SongUi, SessionInfo?) -> Unit,
    onCaptureAccountScope: () -> SessionInfo?,
) {
    val today = SimpleDateFormat("d/MM", Locale.getDefault()).format(Date())
    val songs = state.dailySongs.distinctBy { it.songId }
    var pendingDislike by remember(songs) { mutableStateOf<SongUi?>(null) }
    var pendingScope by remember(songs) { mutableStateOf<SessionInfo?>(null) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val horizontal = if (maxWidth >= 600.dp) 24.dp else 16.dp
        LazyColumn(
            Modifier.widthIn(max = 880.dp).fillMaxSize().align(Alignment.TopCenter).testTag("daily-detail"),
            contentPadding = PaddingValues(start = horizontal, end = horizontal, top = 8.dp, bottom = bridgeFooterInset(144.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item { DiscoveryPageHeader("每日推荐", onBack) }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(
                        SaltTheme.colors.highlight.copy(alpha = 0.12f), SaltTheme.colors.subBackground.copy(alpha = 0f)
                    ))).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(today, fontSize = 36.sp, fontWeight = FontWeight.Bold, color = SaltTheme.colors.highlight)
                                Text("今天的推荐", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                                Text(if (songs.isEmpty()) "每日发现新音乐" else "${songs.size} 首 · 为你推荐",
                                    color = SaltTheme.colors.subText, fontSize = 13.sp)
                            }
                            Artwork(songs.firstOrNull()?.coverUrl, "每日推荐", 88.dp, corner = 18.dp)
                        }
                        Button(onClick = onPlayAll, text = "播放全部",
                            enabled = songs.any { it.playable } && !state.dailyFeedbackPending)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onRefreshDaily, text = if (state.dailyLoading) "正在刷新…" else "刷新今日推荐",
                                enabled = !state.dailyLoading && !state.dailyFeedbackPending,
                                appearance = ButtonAppearance.Subtle)
                            Button(onClick = onHistory, text = "历史日推", appearance = ButtonAppearance.Subtle)
                        }
                    }
                }
            }
            if (state.dailyLoading && songs.isEmpty()) item { LoadingBlock("正在获取今日推荐…") }
            state.dailyError?.let { error -> item { MessageBlock("每日推荐暂不可用", error, "重试", onRefreshDaily) } }
            if (!state.dailyLoading && state.dailyError == null && songs.isEmpty()) item {
                MessageBlock("暂无今日推荐", "登录后可获取每日推荐歌曲。")
            }
            pendingDislike?.let { song ->
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("确认向网易云账号提交「不感兴趣」：${song.title}？")
                            if (pendingScope == null) Text("请先登录账号。", color = SaltTheme.colors.subText)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = {
                                    onDislikeDaily(song, pendingScope)
                                    pendingDislike = null
                                    pendingScope = null
                                }, text = "确认提交", enabled = pendingScope != null)
                                Button(onClick = { pendingDislike = null; pendingScope = null }, text = "取消",
                                    appearance = ButtonAppearance.Subtle)
                            }
                        }
                    }
                }
            }
            if (songs.isNotEmpty()) item { SectionTitle("今日推荐") }
            itemsIndexed(songs, key = { _, song -> "daily:${song.songId}" }) { index, song ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        // Single track by default: the only whole-list operation is the explicit play-all button.
                        SongRow(song = song, onClick = { if (song.playable) onSong(song) },
                            onMore = { onMore(song, index, songs) }, playing = state.handoff.currentEntryId == song.entryId)
                    }
                    Text("不感兴趣", fontSize = 12.sp, color = SaltTheme.colors.subText,
                        modifier = Modifier.clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = !state.dailyLoading && !state.dailyFeedbackPending) {
                                pendingScope = onCaptureAccountScope()
                                pendingDislike = song
                            }.padding(vertical = 12.dp, horizontal = 6.dp))
                }
            }
            state.playbackError?.let { item { MessageBlock("播放交接未完成", it) } }
        }
    }
}

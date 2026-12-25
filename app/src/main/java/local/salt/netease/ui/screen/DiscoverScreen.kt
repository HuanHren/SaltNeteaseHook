@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import local.salt.netease.ui.model.DiscoverUiState
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi

@OptIn(UnstableSaltUiApi::class)
@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    onRefresh: () -> Unit,
    onRoam: () -> Unit,
    onPersonalFm: () -> Unit,
    onPlayPersonalFm: () -> Unit,
    onOpenDaily: () -> Unit,
    onPlayDaily: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenSalt: () -> Unit,
    onSong: (SongUi) -> Unit,
    onMore: (SongUi, Int, List<SongUi>) -> Unit,
    coverKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    reduceMotion: Boolean = false,
) {
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 960.dp)
                .align(Alignment.TopCenter),
            contentPadding = PaddingValues(
                start = if (wide) 24.dp else 16.dp,
                end = if (wide) 24.dp else 16.dp,
                top = 8.dp,
                bottom = 144.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                SectionTitle("发现")
                Text(
                    text = "今天想听什么？",
                    color = com.moriafly.salt.ui.SaltTheme.colors.subText,
                    fontSize = 13.sp,
                )
            }
            item {
                DailyCard(
                    songs = state.dailySongs,
                    loading = state.dailyLoading,
                    onOpen = onOpenDaily,
                    onPlayAll = onPlayDaily,
                    coverKey = coverKey,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
            if (state.dailyLoading && state.dailySongs.isEmpty()) {
                item { LoadingBlock("正在获取今日推荐…") }
            }
            state.dailyError?.let { error ->
                item { MessageBlock("每日推荐暂不可用", error, "重试", onRefresh) }
            }
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.padding(16.dp),
                    ) {
                        SectionTitle("私人 FM")
                        Text(
                            text = "连续发现你可能喜欢的歌曲，一批一批慢慢听。",
                            color = com.moriafly.salt.ui.SaltTheme.colors.subText,
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = if (state.personalFmSongs.isEmpty()) onPersonalFm else onPlayPersonalFm,
                            text = if (state.personalFmLoading) "正在获取…"
                            else if (state.personalFmSongs.isEmpty()) "获取私人 FM" else "播放当前批次",
                            enabled = !state.personalFmLoading,
                        )
                    }
                }
            }
            state.personalFmError?.let { error ->
                item { MessageBlock("私人 FM 暂不可用", error, "重试", onPersonalFm) }
            }
            if (state.personalFmSongs.isNotEmpty()) {
                item { SectionTitle("私人 FM 当前批次") }
                items(state.personalFmSongs, key = { it.entryId }) { song ->
                    SongRow(
                        song = song,
                        onClick = { onSong(song) },
                        onMore = { onMore(song, state.personalFmSongs.indexOf(song), state.personalFmSongs) },
                    )
                }
            }
            item {
                Button(
                    onClick = onRoam,
                    text = if (state.roamLoading) "正在获取漫游…"
                    else if (state.roam == null) "获取私人漫游" else "获取下一批漫游",
                    enabled = !state.roamLoading,
                    appearance = ButtonAppearance.Subtle,
                )
            }
            state.roam?.let { roam ->
                if (!roam.supported) {
                    item {
                        MessageBlock(
                            title = "私人漫游暂不可用",
                            detail = roam.message ?: "当前账号或服务暂未提供可靠漫游能力",
                        )
                    }
                } else {
                    if (!roam.message.isNullOrBlank()) {
                        item { MessageBlock("私人漫游加载失败", roam.message, "重试", onRoam) }
                    }
                    if (roam.songs.isNotEmpty()) {
                        item { SectionTitle("私人漫游") }
                        items(roam.songs, key = { it.entryId }) { song ->
                            SongRow(song = song, onClick = { onSong(song) },
                                onMore = { onMore(song, roam.songs.indexOf(song), roam.songs) })
                        }
                    }
                }
            }
            if (state.rankings.isNotEmpty()) {
                item { SectionTitle("排行榜") }
                item { PlaylistRail(state.rankings, onOpenPlaylist, sharedTransitionScope, animatedVisibilityScope) }
            }
            if (state.recommended.isNotEmpty()) {
                item { SectionTitle("推荐歌单") }
                item { PlaylistRail(state.recommended, onOpenPlaylist, sharedTransitionScope, animatedVisibilityScope) }
            }
            if (state.hot.isNotEmpty()) {
                item { SectionTitle("热门歌单") }
                item { PlaylistRail(state.hot, onOpenPlaylist, sharedTransitionScope, animatedVisibilityScope) }
            }
            if (state.recentPlays.isNotEmpty()) {
                item { SectionTitle("最近播放") }
                items(state.recentPlays, key = { it.entryId }) { song ->
                    SongRow(song = song, onClick = { onSong(song) },
                        onMore = { onMore(song, state.recentPlays.indexOf(song), state.recentPlays) })
                }
            }
            if (state.recentSelections.isNotEmpty()) {
                item { SectionTitle("最近选择") }
                items(state.recentSelections, key = { it.entryId }) { song ->
                    SongRow(song = song, onClick = { onSong(song) },
                        onMore = { onMore(song, state.recentSelections.indexOf(song), state.recentSelections) })
                }
            }
            state.recommendationError?.let { error ->
                item { MessageBlock("部分内容暂未同步", error, "重试", onRefresh) }
            }
            state.playbackError?.let { error ->
                item { MessageBlock("播放交接未完成", error) }
            }
        }
    }
}

@Composable
private fun PlaylistRail(
    playlists: List<PlaylistUi>,
    onOpenPlaylist: (Long) -> Unit,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(playlists, key = { it.id }) { playlist ->
            PlaylistCard(
                playlist = playlist,
                onClick = { onOpenPlaylist(playlist.id) },
                sharedKey = "playlist:${playlist.id}",
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
            )
        }
    }
}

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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import local.salt.netease.ui.model.DiscoverySection
import local.salt.netease.ncmapi.model.RoamingMode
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
    onRefreshDaily: () -> Unit = onRefresh,
    onDislikeDaily: (SongUi, local.salt.netease.ncmapi.session.SessionInfo?) -> Unit = { _, _ -> },
    onCaptureAccountScope: () -> local.salt.netease.ncmapi.session.SessionInfo? = { null },
    onOpenDiscovery: (DiscoverySection, String?) -> Unit = { _, _ -> },
    onRoamingMode: (RoamingMode, String?) -> Unit = { _, _ -> },
    onOpenAlbum: (Long) -> Unit = {},
    onOpenArtist: (Long) -> Unit = {},
    onLoadMoreDiscovery: () -> Unit = {},
    onPlayRoam: () -> Unit = {},
    onTrashFm: (local.salt.netease.ui.model.FmTrashTarget) -> Unit = {},
) {
    var pendingDislike by remember(state.dailySongs) { mutableStateOf<SongUi?>(null) }
    var pendingDislikeScope by remember(state.dailySongs) { mutableStateOf<local.salt.netease.ncmapi.session.SessionInfo?>(null) }
    var pendingFmTrash by remember(state.personalFmSongs, state.handoff.requestId, state.handoff.queueId) {
        mutableStateOf<local.salt.netease.ui.model.FmTrashTarget?>(null)
    }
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
            item {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    item {
                        Button(onClick = onRefreshDaily, text = "刷新今日推荐",
                            enabled = !state.dailyLoading && !state.dailyFeedbackPending)
                    }
                    item {
                        Button(onClick = { onOpenDiscovery(DiscoverySection.HISTORY, null) },
                            text = "历史日推", appearance = ButtonAppearance.Subtle)
                    }
                }
            }
            if (state.dailySongs.isNotEmpty()) {
                item { SectionTitle("日推反馈") }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.dailySongs.distinctBy { it.songId }, key = { "feedback:${it.songId}" }) { song ->
                            Button(onClick = { pendingDislikeScope = onCaptureAccountScope(); pendingDislike = song }, text = "不感兴趣 · ${song.title}",
                                enabled = !state.dailyLoading && !state.dailyFeedbackPending,
                                appearance = ButtonAppearance.Subtle)
                        }
                    }
                }
            }
            pendingDislike?.let { song ->
                item {
                    Text("确认向网易云账号提交「不感兴趣」：${song.title}？")
                    Button(onClick = { pendingDislike = null; onDislikeDaily(song, pendingDislikeScope); pendingDislikeScope = null }, text = "确认提交", enabled = pendingDislikeScope != null)
                    Button(onClick = { pendingDislike = null; pendingDislikeScope = null }, text = "取消", appearance = ButtonAppearance.Subtle)
                }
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
                            enabled = !state.personalFmLoading && !state.fmTrashPending,
                        )
                        if (state.personalFmSongs.isNotEmpty()) {
                            Button(onClick = onPersonalFm, text = "获取下一批 FM（不切换正在播放的队列）",
                                enabled = !state.personalFmLoading && !state.fmTrashPending, appearance = ButtonAppearance.Subtle)
                        }
                    }
                }
            }
            state.personalFmSongs.firstOrNull { it.entryId == state.handoff.currentEntryId }?.let { song ->
                if (state.handoff.playing && state.handoff.positionMs >= 1000 && state.handoff.durationMs >= state.handoff.positionMs) item {
                    Button(onClick = {
                        pendingFmTrash = local.salt.netease.ui.model.createFmTrashTarget(song, state.handoff, onCaptureAccountScope())
                    }, text = "将当前 FM 歌曲移入垃圾桶",
                        enabled = !state.personalFmLoading && !state.fmTrashPending, appearance = ButtonAppearance.Subtle)
                }
            }
            pendingFmTrash?.let { target ->
                item {
                    Text("确认向网易云私人 FM 提交垃圾桶反馈：${target.song.title}？不会自动切换或修改椒盐当前队列。")
                    Button(onClick = { pendingFmTrash = null; onTrashFm(target) }, text = "确认提交")
                    Button(onClick = { pendingFmTrash = null }, text = "取消", appearance = ButtonAppearance.Subtle)
                }
            }
            state.fmTrashMessage?.let { text -> item { Text(text) } }
            state.personalFmError?.let { error ->
                item { MessageBlock("私人 FM 暂不可用", error, "重试", onPersonalFm) }
            }
            if (state.personalFmSongs.isNotEmpty()) {
                item { SectionTitle("私人 FM 当前批次") }
                items(state.personalFmSongs, key = { "fm-row:${it.entryId}" }) { song ->
                    SongRow(
                        song = song,
                        onClick = { onSong(song) },
                        onMore = { onMore(song, state.personalFmSongs.indexOf(song), state.personalFmSongs) },
                    )
                }
            }
            item {
                SectionTitle("私人漫游模式")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val modes = listOf(
                        Triple(RoamingMode.DEFAULT, null, "默认"),
                        Triple(RoamingMode.FAMILIAR, null, "熟悉"),
                        Triple(RoamingMode.EXPLORE, null, "探索"),
                        Triple(RoamingMode.SCENE_RCMD, "FOCUS", "专注"),
                        Triple(RoamingMode.SCENE_RCMD, "RELAX", "放松"),
                        Triple(RoamingMode.SCENE_RCMD, "EXERCISE", "运动"),
                    )
                    items(modes) { (mode, scene, label) ->
                        Button(onClick = { onRoamingMode(mode, scene) }, enabled = !state.roamLoading,
                            text = if (state.roamMode == mode && state.roamScene == scene) "✓ $label" else label,
                            appearance = ButtonAppearance.Subtle)
                    }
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
                        item {
                            SectionTitle("私人漫游")
                            Button(onClick = onPlayRoam, text = "播放已获取漫游批次")
                        }
                        items(roam.songs, key = { "roam-row:${it.entryId}" }) { song ->
                            SongRow(song = song, onClick = { onSong(song) },
                                onMore = { onMore(song, roam.songs.indexOf(song), roam.songs) })
                        }
                    }
                }
            }
            item {
                SectionTitle("更多发现")
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(DiscoverySection.entries.filter { it != DiscoverySection.SIMILAR }) { section ->
                        Button(onClick = { onOpenDiscovery(section, null) }, text = section.title,
                            appearance = ButtonAppearance.Subtle)
                    }
                }
            }
            state.discoveryExtras.section?.let { section ->
                val extras = state.discoveryExtras
                item { SectionTitle(section.title) }
                if (extras.loading) item { LoadingBlock("正在加载…") }
                extras.error?.let { error -> item { MessageBlock("当前分区暂不可用", error,
                    "重试", { onOpenDiscovery(section, extras.selected) }) } }
                if (extras.choices.isNotEmpty()) item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(extras.choices) { choice ->
                            val label = when (section) {
                                DiscoverySection.NEW_SONGS -> mapOf("0" to "全部", "7" to "华语",
                                    "96" to "欧美", "8" to "日本", "16" to "韩国")[choice] ?: choice
                                DiscoverySection.NEW_ALBUMS -> mapOf("ALL" to "全部", "ZH" to "华语",
                                    "EA" to "欧美", "JP" to "日本", "KR" to "韩国")[choice] ?: choice
                                else -> extras.choiceLabels[choice] ?: choice
                            }
                            Button(onClick = { onOpenDiscovery(section, choice) },
                                text = if (choice == extras.selected) "✓ $label" else label,
                                appearance = ButtonAppearance.Subtle)
                        }
                    }
                }
                if (extras.banners.isNotEmpty()) item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(extras.banners) { banner ->
                            Card {
                                androidx.compose.foundation.layout.Column(modifier = Modifier.padding(8.dp)) {
                                    Artwork(url = banner.imageUrl, title = banner.title, size = 120.dp)
                                    Text(banner.title)
                                    val id = banner.targetId
                                    // Only local destinations, no arbitrary external advertising links.
                                    if (id != null && banner.targetType == 10) {
                                        Button(onClick = { onOpenAlbum(id) }, text = "打开专辑")
                                    } else if (id != null && banner.targetType == 1000) {
                                        Button(onClick = { onOpenPlaylist(id) }, text = "打开歌单")
                                    }
                                }
                            }
                        }
                    }
                }
                if (extras.playlists.isNotEmpty()) item {
                    if (section == DiscoverySection.RANKINGS) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(extras.playlists, key = { it.id }) { playlist ->
                                androidx.compose.foundation.layout.Column {
                                    PlaylistCard(playlist = playlist, onClick = { onOpenPlaylist(playlist.id) })
                                    extras.rankingSummaries[playlist.id]?.let { Text(it) }
                                }
                            }
                        }
                    } else PlaylistRail(extras.playlists, onOpenPlaylist, sharedTransitionScope, animatedVisibilityScope)
                }
                items(extras.artistRankings, key = { "artist-rank:${it.artist.id}" }) { ranked ->
                    Card(modifier = Modifier.fillMaxWidth()) {
                        androidx.compose.foundation.layout.Column(modifier = Modifier.padding(10.dp)) {
                            Text("${ranked.rank}. ${ranked.artist.name}")
                            ranked.lastRank?.takeIf { it > 0 }?.let { Text("上期第 $it 名") }
                            Button(onClick = { onOpenArtist(ranked.artist.id) }, text = "打开歌手")
                        }
                    }
                }
                if (section == DiscoverySection.STYLE_PREFERENCES && !extras.loading && extras.error == null && extras.choices.isEmpty()) {
                    item { Text("当前账号暂无曲风偏好数据") }
                }
                if (extras.nextCursor != null || extras.loadingMore) item {
                    Button(onClick = onLoadMoreDiscovery, text = if (extras.loadingMore) "正在加载…" else "加载更多",
                        enabled = !extras.loadingMore)
                }
                extras.moreError?.let { error -> item { MessageBlock("加载下一页失败", error, "重试", onLoadMoreDiscovery) } }

                if (extras.albums.isNotEmpty()) item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(extras.albums, key = { it.id }) { album ->
                            Button(onClick = { onOpenAlbum(album.id) }, text = "${album.name} · ${album.artist}")
                        }
                    }
                }
                items(extras.songs, key = { "extra:${it.songId}" }) { song ->
                    SongRow(song = song, onClick = { onSong(song) },
                        onMore = { onMore(song, extras.songs.indexOf(song), extras.songs) })
                }
                if (extras.songs.isNotEmpty() && section != DiscoverySection.SIMILAR) item {
                    Button(onClick = { onOpenDiscovery(DiscoverySection.SIMILAR, extras.songs.first().songId.toString()) },
                        text = "发现相似歌曲 · ${extras.songs.first().title}", appearance = ButtonAppearance.Subtle)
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
                items(state.recentPlays, key = { "plays-row:${it.entryId}" }) { song ->
                    SongRow(song = song, onClick = { onSong(song) },
                        onMore = { onMore(song, state.recentPlays.indexOf(song), state.recentPlays) })
                }
            }
            if (state.recentSelections.isNotEmpty()) {
                item { SectionTitle("最近选择") }
                items(state.recentSelections, key = { "selections-row:${it.entryId}" }) { song ->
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

@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import local.salt.netease.ui.model.DiscoverUiState
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi
import local.salt.netease.ui.model.playlistGridRows
import local.salt.netease.ui.model.rankingPreviewGroups


@OptIn(UnstableSaltUiApi::class)
@Composable
fun RadioDiscoverScreen(
    state: DiscoverUiState,
    onBack: () -> Unit,
    onRoam: () -> Unit,
    onPersonalFm: () -> Unit,
    onPlayPersonalFm: () -> Unit,
    onRoamingMode: (RoamingMode, String?) -> Unit,
    onPlayRoam: () -> Unit,
    onSong: (SongUi) -> Unit,
    onMore: (SongUi, Int, List<SongUi>) -> Unit,
    onCaptureAccountScope: () -> local.salt.netease.ncmapi.session.SessionInfo?,
    onTrashFm: (local.salt.netease.ui.model.FmTrashTarget) -> Unit,
) {
    var fmSelected by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var pendingFmTrash by remember(state.personalFmSongs, state.handoff.requestId, state.handoff.queueId) {
        mutableStateOf<local.salt.netease.ui.model.FmTrashTarget?>(null)
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag("discover-radio-page"),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bridgeFooterInset(144.dp)),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { DiscoveryPageHeader("私人漫游", onBack) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DiscoveryFilterChip("私人漫游", !fmSelected) { fmSelected = false; pendingFmTrash = null }
                DiscoveryFilterChip("私人 FM", fmSelected) { fmSelected = true }
            }
        }
        if (fmSelected) {
            val fmSongs = state.personalFmSongs
            item {
                RadioBatchCard(
                    title = "私人 FM",
                    description = "按批次探索歌曲，获取新批次不会改变当前播放队列。",
                    songs = fmSongs,
                    loading = state.personalFmLoading,
                    actionBusy = state.fmTrashPending,
                    onLoad = onPersonalFm,
                    onPlay = onPlayPersonalFm,
                )
            }
            state.personalFmError?.let { error ->
                item { MessageBlock("私人 FM 暂不可用", error, "重试", onPersonalFm) }
            }
            fmSongs.firstOrNull { it.entryId == state.handoff.currentEntryId }?.let { song ->
                if (state.handoff.playing && state.handoff.positionMs >= 1000 &&
                    state.handoff.durationMs >= state.handoff.positionMs) item {
                    Button(onClick = {
                        pendingFmTrash = local.salt.netease.ui.model.createFmTrashTarget(song, state.handoff, onCaptureAccountScope())
                    }, text = "将当前 FM 歌曲移入垃圾桶",
                        enabled = !state.personalFmLoading && !state.fmTrashPending,
                        appearance = ButtonAppearance.Subtle)
                }
            }
            pendingFmTrash?.let { target -> item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("确认向网易云私人 FM 提交垃圾桶反馈：${target.song.title}？不会自动切换或修改椒盐当前队列。")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = { pendingFmTrash = null; onTrashFm(target) }, text = "确认提交")
                            Button(onClick = { pendingFmTrash = null }, text = "取消", appearance = ButtonAppearance.Subtle)
                        }
                    }
                }
            } }
            state.fmTrashMessage?.let { text -> item { Text(text) } }
            if (fmSongs.isNotEmpty()) item { SectionTitle("私人 FM 当前批次") }
            items(fmSongs, key = { "fm-row:${it.entryId}" }) { song ->
                SongRow(song = song, onClick = { onSong(song) },
                    onMore = { onMore(song, fmSongs.indexOf(song), fmSongs) },
                    playing = state.handoff.playing && state.handoff.currentEntryId == song.entryId)
            }
        } else {
            item {
                SectionTitle("漫游模式")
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
                        DiscoveryFilterChip(label, state.roamMode == mode && state.roamScene == scene,
                            enabled = !state.roamLoading) { onRoamingMode(mode, scene) }
                    }
                }
            }
            val roam = state.roam
            val songs = roam?.songs.orEmpty()
            item {
                RadioBatchCard(
                    title = "私人漫游",
                    description = "选择模式，获取新的歌曲批次。",
                    songs = songs,
                    loading = state.roamLoading,
                    actionBusy = false,
                    onLoad = onRoam,
                    onPlay = onPlayRoam,
                    supported = roam?.supported != false,
                )
            }
            if (roam?.supported == false) item {
                MessageBlock("私人漫游暂不可用", roam.message ?: "当前账号或服务暂未提供可靠漫游能力",
                    "重试", onRoam)
            } else {
                if (!roam?.message.isNullOrBlank()) item {
                    MessageBlock("私人漫游加载失败", roam?.message, "重试", onRoam)
                }
                if (songs.isNotEmpty()) item { SectionTitle("漫游当前批次") }
                items(songs, key = { "roam-row:${it.entryId}" }) { song ->
                    SongRow(song = song, onClick = { onSong(song) },
                        onMore = { onMore(song, songs.indexOf(song), songs) },
                        playing = state.handoff.playing && state.handoff.currentEntryId == song.entryId)
                }
            }
        }
        state.playbackError?.let { error -> item { MessageBlock("播放交接未完成", error) } }
    }

}

@OptIn(UnstableSaltUiApi::class)
@Composable
private fun RadioBatchCard(
    title: String,
    description: String,
    songs: List<SongUi>,
    loading: Boolean,
    actionBusy: Boolean,
    onLoad: () -> Unit,
    onPlay: () -> Unit,
    supported: Boolean = true,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val first = songs.firstOrNull()
                if (first != null) Artwork(first.coverUrl, first.title, 58.dp, 13.dp)
                else androidx.compose.foundation.layout.Box(
                    Modifier.width(58.dp).height(58.dp).clip(RoundedCornerShape(13.dp))
                        .background(SaltTheme.colors.highlight.copy(alpha = .12f)),
                    contentAlignment = Alignment.Center,
                ) { LineIcon(BridgeIcon.Music, Modifier.width(28.dp).height(28.dp), tint = SaltTheme.colors.highlight) }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(if (loading) "正在获取…" else if (!supported) "当前服务暂不可用"
                        else if (songs.isNotEmpty()) "已获取 ${songs.size} 首" else "尚未获取歌曲",
                        fontSize = 12.sp, color = SaltTheme.colors.subText)
                }
            }
            Text(description, fontSize = 13.sp, color = SaltTheme.colors.subText)
            if (supported && songs.isNotEmpty()) {
                Button(onClick = onPlay, text = "播放当前批次", enabled = !loading && !actionBusy)
            }
            Button(onClick = onLoad,
                text = if (loading) "正在获取…" else if (songs.isEmpty()) "获取$title" else "获取下一批",
                enabled = !loading && !actionBusy, appearance = ButtonAppearance.Subtle)
        }
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun DiscoverySectionScreen(
    state: DiscoverUiState,
    requestedSection: DiscoverySection,
    onBack: () -> Unit,
    onOpenDiscovery: (DiscoverySection, String?) -> Unit,
    onLoadMoreDiscovery: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onSong: (SongUi) -> Unit,
    onMore: (SongUi, Int, List<SongUi>) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    var rankingTag by remember(requestedSection) { mutableStateOf<String?>(null) }
    val gridTag = when (requestedSection) {
        DiscoverySection.RANKINGS -> "discover-ranking-page"
        DiscoverySection.CATEGORIES, DiscoverySection.QUALITY -> "discover-playlist-grid"
        else -> "discover-section-page"
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize().testTag(gridTag),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bridgeFooterInset(144.dp)),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { DiscoveryPageHeader(requestedSection.title, onBack) }
        if (state.discoveryExtras.section != requestedSection) {
            item { LoadingBlock("正在获取…") }
        } else {
            state.discoveryExtras.section?.let { section ->
                val extras = state.discoveryExtras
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
                            val defaultChoice = when (section) {
                                DiscoverySection.CATEGORIES, DiscoverySection.QUALITY -> "全部"
                                DiscoverySection.NEW_SONGS -> "0"
                                DiscoverySection.NEW_ALBUMS -> "ALL"
                                DiscoverySection.ARTIST_RANKINGS -> "1"
                                else -> null
                            }
                            DiscoveryFilterChip(label, (extras.selected ?: defaultChoice) == choice,
                                enabled = !extras.loading) { onOpenDiscovery(section, choice) }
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
                if (section == DiscoverySection.RANKINGS) {
                    val charts = extras.playlists.filter { it.id > 0 }.distinctBy { it.id }
                    // Only server-returned tags create category tabs. The all tab is always valid.
                    val tags = charts.flatMap { it.tags }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
                    val selectedTag = rankingTag?.takeIf { it in tags }
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier.testTag("discover-ranking-tabs")) {
                            item { DiscoveryFilterChip("全部", selectedTag == null) { rankingTag = null } }
                            items(tags, key = { it }) { tag ->
                                DiscoveryFilterChip(tag, selectedTag == tag) { rankingTag = tag }
                            }
                            item {
                                DiscoveryFilterChip("歌手榜", false) { onOpenDiscovery(DiscoverySection.ARTIST_RANKINGS, null) }
                            }
                        }
                    }
                    val filtered = if (selectedTag == null) charts else charts.filter { chart ->
                        chart.tags.any { it.trim() == selectedTag }
                    }
                    val recommended = filtered.filter { it.rankingRecommended == true }
                    if (recommended.isNotEmpty()) item {
                        SectionTitle("推荐榜单")
                        DiscoveryRankingRail(recommended, onOpenPlaylist)
                    }
                    val rest = filtered.filterNot { it.rankingRecommended == true }
                    val mainCharts = rest.filter { it.rankingToplistType in setOf("S", "N", "O", "H") }
                    if (mainCharts.isNotEmpty()) item { SectionTitle("主榜") }
                    items(mainCharts, key = { "main-ranking:${it.id}" }) { chart ->
                        DiscoveryRankingCard(chart, { onOpenPlaylist(chart.id) }, Modifier.fillMaxWidth())
                    }
                    val groups = rest.filterNot { it.rankingToplistType in setOf("S", "N", "O", "H") }.rankingPreviewGroups()
                    if (groups.withPreview.isNotEmpty()) item { SectionTitle("榜单速览") }
                    items(groups.withPreview, key = { "ranking-card:${it.id}" }) { chart ->
                        DiscoveryRankingCard(chart, { onOpenPlaylist(chart.id) }, Modifier.fillMaxWidth())
                    }
                    if (groups.withoutPreview.isNotEmpty()) item { SectionTitle("更多榜单") }
                    items(groups.withoutPreview.playlistGridRows(), key = { row -> "ranking-grid:${row.first().id}" }) { row ->
                        DiscoveryPlaylistGridRow(row, onOpenPlaylist, sharedTransitionScope, animatedVisibilityScope)
                    }
                    if (filtered.isEmpty() && !extras.loading && extras.error == null) item {
                        MessageBlock("暂无榜单", "服务未返回当前分类的榜单", "刷新",
                            { onOpenDiscovery(section, extras.selected) })
                    }
                } else if (section == DiscoverySection.CATEGORIES || section == DiscoverySection.QUALITY) {
                    val rows = extras.playlists.playlistGridRows()
                    items(rows, key = { row -> "playlist-grid:${row.first().id}" }) { row ->
                        DiscoveryPlaylistGridRow(row, onOpenPlaylist, sharedTransitionScope, animatedVisibilityScope)
                    }
                    if (rows.isEmpty() && !extras.loading && extras.error == null) item {
                        MessageBlock("暂无歌单", "当前分类未返回歌单", "刷新",
                            { onOpenDiscovery(section, extras.selected) })
                    }
                } else if (extras.playlists.isNotEmpty()) item {
                    DiscoveryPlaylistRail(extras.playlists, onOpenPlaylist,
                        sharedTransitionScope = sharedTransitionScope, animatedVisibilityScope = animatedVisibilityScope)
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
                if (extras.nextCursor != null || extras.loadingMore) item {
                    Button(onClick = onLoadMoreDiscovery, text = if (extras.loadingMore) "正在加载…" else "加载更多",
                        enabled = !extras.loadingMore)
                }
                extras.moreError?.let { error -> item { MessageBlock("加载下一页失败", error, "重试", onLoadMoreDiscovery) } }

                if (extras.songs.isNotEmpty() && section != DiscoverySection.SIMILAR) item {
                    Button(onClick = { onOpenDiscovery(DiscoverySection.SIMILAR, extras.songs.first().songId.toString()) },
                        text = "发现相似歌曲 · ${extras.songs.first().title}", appearance = ButtonAppearance.Subtle)
                }
            }

        }
        state.playbackError?.let { error -> item { MessageBlock("播放交接未完成", error) } }
    }
}


@Composable
internal fun DiscoveryFilterChip(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    androidx.compose.foundation.layout.Box(
        Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
            .background(if (selected) SaltTheme.colors.highlight.copy(alpha = .14f) else SaltTheme.colors.subBackground)
            .selectable(selected = selected, enabled = enabled, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, fontSize = 13.sp, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

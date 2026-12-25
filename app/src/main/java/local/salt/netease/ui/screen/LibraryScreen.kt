@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.ItemEdit
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import local.salt.netease.ui.model.LibrarySort
import local.salt.netease.ui.model.LibraryUiState
import local.salt.netease.ui.model.PlaylistDetailUi
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi

@OptIn(UnstableSaltUiApi::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    onRefresh: () -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenLiked: () -> Unit,
    onCreate: () -> Unit,
    onQuery: (String) -> Unit,
    onSort: (LibrarySort) -> Unit,
    onSong: (SongUi) -> Unit,
    onMore: (SongUi, Int) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    val created = state.created.visible(state.query, state.sort)
    val collected = state.collected.visible(state.query, state.sort)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 144.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { SectionTitle("音乐库", "新建", onCreate) }
        item {
            ItemEdit(text = state.query, onChange = onQuery, hint = "搜索我的歌单")
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items(LibrarySort.entries) { sort ->
                    Button(
                        onClick = { onSort(sort) },
                        text = sort.label,
                        appearance = if (state.sort == sort) ButtonAppearance.Filled else ButtonAppearance.Subtle,
                    )
                }
            }
        }
        if (state.likedSongs.isNotEmpty()) {
            item {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(onClick = onOpenLiked),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Artwork(
                            url = state.likedSongs.firstOrNull()?.coverUrl,
                            title = "我喜欢的音乐",
                            size = 72.dp,
                            corner = 16.dp,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = "我喜欢的音乐", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Text(
                                text = "${state.likedSongs.size} 首 · 与网易云同步",
                                color = SaltTheme.colors.subText,
                                fontSize = 13.sp,
                            )
                        }
                        LineIcon(BridgeIcon.HeartFilled, tint = SaltTheme.colors.highlight)
                    }
                }
            }
        }
        if (state.loading && state.created.isEmpty() && state.collected.isEmpty()) {
            item { LoadingBlock("正在同步音乐库…") }
        }
        state.error?.let { error ->
            item { MessageBlock("部分内容暂未同步", error, "重试", onRefresh) }
        }
        if (created.isNotEmpty()) {
            item { SectionTitle("我创建的歌单") }
            items(created, key = { it.id }) { playlist ->
                PlaylistListRow(
                    playlist = playlist,
                    onClick = { onOpenPlaylist(playlist.id) },
                    sharedKey = "playlist:${playlist.id}",
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
        }
        if (collected.isNotEmpty()) {
            item { SectionTitle("收藏的歌单") }
            items(collected, key = { it.id }) { playlist ->
                PlaylistListRow(
                    playlist = playlist,
                    onClick = { onOpenPlaylist(playlist.id) },
                    sharedKey = "playlist:${playlist.id}",
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
        }
        if (state.recent.isNotEmpty() && state.query.isBlank()) {
            item { SectionTitle("最近选择") }
            itemsIndexed(state.recent, key = { _, song -> song.entryId }) { index, song ->
                SongRow(song = song, onClick = { onSong(song) }, onMore = { onMore(song, index) })
            }
        }
        if (!state.loading && created.isEmpty() && collected.isEmpty()
            && state.recent.isEmpty() && state.likedSongs.isEmpty()) {
            item { MessageBlock("还没有歌单", "登录后可同步创建、收藏和喜欢的音乐") }
        } else if (state.query.isNotBlank() && created.isEmpty() && collected.isEmpty()) {
            item { MessageBlock("没有匹配的歌单", "试试歌单名称或创建者") }
        }
    }
}

@Composable
fun PlaylistDetailScreen(
    state: LibraryUiState,
    onBack: () -> Unit,
    onLoadMore: () -> Unit,
    onPlayAll: () -> Unit,
    onPlayFrom: (List<SongUi>, Int) -> Unit,
    onMore: (SongUi, Int) -> Unit,
    onBatchRemove: (List<SongUi>) -> Unit = {},
    coverKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    reduceMotion: Boolean = false,
) {
    val detail: PlaylistDetailUi = state.detail ?: run {
        if (state.detailLoading) LoadingBlock("正在读取歌单…")
        else MessageBlock("歌单暂不可用", state.detailError ?: "返回后重试", "返回", onBack)
        return
    }
    val listState = rememberLazyListState()
    var selectionMode by remember(detail.playlist.id) { mutableStateOf(false) }
    var selectedIds by remember(detail.playlist.id) { mutableStateOf(setOf<String>()) }
    val collapse = if (listState.firstVisibleItemIndex > 0) 1f
    else (listState.firstVisibleItemScrollOffset / 260f).coerceIn(0f, 1f)
    val coverSize by animateDpAsState(
        targetValue = androidx.compose.ui.unit.lerp(160.dp, 92.dp, collapse),
        animationSpec = tween(if (reduceMotion) 0 else 220),
        label = "playlistCover",
    )
    val selectedSongs = detail.songs.filter { selectedIds.contains(it.entryId) }
    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(onClick = onBack),
                contentAlignment = Alignment.Center,
            ) {
                LineIcon(BridgeIcon.Back, contentDescription = "返回")
            }
            Artwork(
                url = detail.playlist.coverUrl,
                title = detail.playlist.name,
                size = coverSize,
                corner = 18.dp,
                sharedKey = coverKey,
                sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope,
            )
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = detail.playlist.name,
                    fontSize = (22f - collapse * 6f).sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${detail.loadedCount} / ${detail.totalCount} 首 · ${detail.playlist.creator}",
                    color = SaltTheme.colors.subText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Box(modifier = Modifier.weight(1f)) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 144.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = onPlayAll,
                            text = "播放全部",
                            enabled = detail.songs.isNotEmpty() && !state.operationPending,
                        )
                        Button(
                            onClick = {
                                selectionMode = !selectionMode
                                if (!selectionMode) selectedIds = emptySet()
                            },
                            text = if (selectionMode) "完成" else "批量操作",
                            appearance = ButtonAppearance.Subtle,
                        )
                    }
                }
                if (selectionMode) {
                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(text = "已选 ${selectedSongs.size} 首", modifier = Modifier.weight(1f))
                            Button(
                                onClick = {
                                    onBatchRemove(selectedSongs)
                                    selectedIds = emptySet()
                                    selectionMode = false
                                },
                                text = "移除所选",
                                enabled = selectedSongs.isNotEmpty() && !state.operationPending,
                                appearance = ButtonAppearance.Subtle,
                            )
                        }
                    }
                }
                itemsIndexed(detail.songs, key = { _, song -> song.entryId }) { index, song ->
                    val selected = selectedIds.contains(song.entryId)
                    SongRow(
                        song = song,
                        onClick = { onPlayFrom(detail.songs, index) },
                        onMore = { onMore(song, index) },
                        playing = state.handoff.currentEntryId == song.entryId,
                        selectionMode = selectionMode,
                        selected = selected,
                        onSelectedChange = { checked ->
                            selectedIds = if (checked) selectedIds + song.entryId else selectedIds - song.entryId
                        },
                    )
                }
                if (detail.loadedCount < detail.totalCount) {
                    item {
                        Button(
                            onClick = onLoadMore,
                            text = if (state.detailLoading) "正在加载…" else "加载更多",
                            enabled = !state.detailLoading,
                            appearance = ButtonAppearance.Subtle,
                        )
                    }
                }
                state.detailError?.let { error ->
                    item { MessageBlock("部分内容加载失败", error, "重试", onLoadMore) }
                }
            }
        }
    }
}

private fun List<PlaylistUi>.visible(query: String, sort: LibrarySort): List<PlaylistUi> {
    val filtered = if (query.isBlank()) this else filter {
        it.name.contains(query.trim(), ignoreCase = true)
            || it.creator.contains(query.trim(), ignoreCase = true)
    }
    return when (sort) {
        LibrarySort.DEFAULT -> filtered
        LibrarySort.NAME -> filtered.sortedBy { it.name.lowercase() }
        LibrarySort.COUNT -> filtered.sortedByDescending { it.trackCount }
        LibrarySort.CREATOR -> filtered.sortedBy { it.creator.lowercase() }
    }
}

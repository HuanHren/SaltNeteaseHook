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
import local.salt.netease.ncmapi.session.SessionInfo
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
    onLoadCollection: (String, Boolean) -> Unit = { _, _ -> },
    onUpdateCollection: (String, Long, Boolean, SessionInfo?) -> Unit = { _, _, _, _ -> },
    onCaptureAccountScope: () -> SessionInfo? = { null },
    onOpenArtist: (Long) -> Unit = {},
    onOpenAlbum: (Long) -> Unit = {},
) {
    var collectionAction by remember(state.collectionKind) { mutableStateOf< Triple<String, Long, Boolean>?>(null) }
    var inputId by remember(state.collectionKind) { mutableStateOf("") }
    var collectionScope by remember(state.collectionKind) { mutableStateOf<SessionInfo?>(null) }
    collectionAction?.let { (kind, id, subscribe) ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { collectionAction = null }) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(if (subscribe) "确认收藏" else "确认取消收藏", fontWeight = FontWeight.Bold)
                    Text("将修改网易云账号中的${if (kind == "artist") "歌手" else "专辑"}收藏。")
                    if (subscribe) ItemEdit(text = inputId, onChange = { inputId = it }, hint = "网易云${if(kind == "artist") "歌手" else "专辑"} ID")
                    val target = if (subscribe) inputId.trim().toLongOrNull() ?: 0L else id
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { collectionAction = null }, text = "取消", appearance = ButtonAppearance.Subtle)
                        Button(onClick = { onUpdateCollection(kind, target, subscribe, collectionScope); collectionAction = null },
                            text = "确认", enabled = collectionScope != null && target > 0 && !state.operationPending)
                    }
                }
            }
        }
    }
    val created = state.created.visible(state.query, state.sort)
    val collected = state.collected.visible(state.query, state.sort)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bridgeFooterInset(144.dp)),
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
        item {
            SectionTitle("歌手与专辑收藏")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(onClick = { onLoadCollection("artist", false) }, text = "收藏歌手")
                Button(onClick = { onLoadCollection("album", false) }, text = "收藏专辑")
            }
        }
        state.collectionKind?.let { kind ->
            item {
                Button(onClick = { inputId = ""; collectionScope = onCaptureAccountScope(); collectionAction = Triple(kind, 0L, true) },
                    text = "按网易云 ID 收藏", enabled = !state.operationPending)
            }
            if (state.collectionLoading) item { LoadingBlock("正在读取收藏…") }
            state.collectionError?.let { error -> item { MessageBlock("收藏暂不可用", error, "重试", { onLoadCollection(kind, false) }) } }
            items(state.artists, key = { "artist:${it.id}" }) { artist ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(artist.name, modifier = Modifier.weight(1f).clickable { onOpenArtist(artist.id) })
                    Button(onClick = { collectionScope = onCaptureAccountScope(); collectionAction = Triple("artist", artist.id, false) }, text = "取消收藏", enabled = !state.operationPending)
                }
            }
            items(state.albums, key = { "album:${it.id}" }) { album ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(album.name, modifier = Modifier.weight(1f).clickable { onOpenAlbum(album.id) })
                    Button(onClick = { collectionScope = onCaptureAccountScope(); collectionAction = Triple("album", album.id, false) }, text = "取消收藏", enabled = !state.operationPending)
                }
            }
            if (state.collectionHasMore) item { Button(onClick = { onLoadCollection(kind, true) }, text = "加载更多", enabled = !state.collectionLoading) }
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

@OptIn(UnstableSaltUiApi::class)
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
    onEditField: (String, String, SessionInfo?) -> Unit = { _, _, _ -> },
    onCaptureAccountScope: () -> SessionInfo? = { null },
    heartModeContent: @Composable (PlaylistDetailUi) -> Unit = {},
) {
    val detail: PlaylistDetailUi = state.detail ?: run {
        if (state.detailLoading) LoadingBlock("正在读取歌单…")
        else MessageBlock("歌单暂不可用", state.detailError ?: "返回后重试", "返回", onBack)
        return
    }
    var editField by remember(detail.playlist.id) { mutableStateOf<String?>(null) }
    var editValue by remember(detail.playlist.id) { mutableStateOf("") }
    var editScope by remember(detail.playlist.id) { mutableStateOf<SessionInfo?>(null) }
    editField?.let { field ->
        androidx.compose.ui.window.Dialog(onDismissRequest = { editField = null }) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(text = when(field) {
                        "name" -> "确认修改歌单名称"
                        "description" -> "确认修改歌单描述"
                        "tags" -> "确认修改歌单标签（最多3个，以;分隔）"
                        "import" -> "导入网易云曲目 ID（最多100个，逗号分隔）"
                        else -> "确认更改网易云歌单歌曲顺序"
                    }, fontWeight = FontWeight.Bold)
                    if (field != "order") ItemEdit(text = editValue, onChange = { editValue = it }, hint = "请输入")
                    else {
                        Text(text = if (editValue == "name") "按歌曲名称排序" else "反转当前顺序", color = SaltTheme.colors.subText)
                    }
                    Text("此操作将修改你的网易云账号数据。", color = SaltTheme.colors.subText)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { editField = null }, text = "取消", appearance = ButtonAppearance.Subtle)
                        Button(onClick = { onEditField(field, editValue, editScope); editField = null },
                            text = "确认", enabled = editScope != null && (field != "name" || editValue.isNotBlank()))
                    }
                }
            }
        }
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
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = bridgeFooterInset(144.dp)),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (detail.playlist.description?.isNotBlank() == true || detail.playlist.tags.isNotEmpty()) {
                    item { Text(text = listOfNotNull(detail.playlist.description, detail.playlist.tags.joinToString(" / ").takeIf { it.isNotBlank() }).joinToString("\n"), color = SaltTheme.colors.subText) }
                }
                if (detail.playlist.createdByMe && detail.playlist.id > 0) {
                    item {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            item { Button(onClick = { editValue = detail.playlist.name; editScope = onCaptureAccountScope(); editField = "name" }, text = "改名", enabled = !state.operationPending) }
                            item { Button(onClick = { editValue = detail.playlist.description.orEmpty(); editScope = onCaptureAccountScope(); editField = "description" }, text = "描述", enabled = !state.operationPending) }
                            item { Button(onClick = { editValue = detail.playlist.tags.joinToString(";"); editScope = onCaptureAccountScope(); editField = "tags" }, text = "标签", enabled = !state.operationPending) }
                            item { Button(onClick = { editValue = ""; editScope = onCaptureAccountScope(); editField = "import" }, text = "导入 ID", enabled = !state.operationPending) }
                            item { Button(onClick = { editValue = "name"; editScope = onCaptureAccountScope(); editField = "order" }, text = "名称排序",
                                enabled = !state.operationPending && detail.loadedCount == detail.totalCount && detail.totalCount > 0) }
                            item { Button(onClick = { editValue = "reverse"; editScope = onCaptureAccountScope(); editField = "order" }, text = "反转排序",
                                enabled = !state.operationPending && detail.loadedCount == detail.totalCount && detail.totalCount > 0) }
                        }
                    }
                }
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
                if (!selectionMode) item { heartModeContent(detail) }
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
                        // A row means one song; full queue transfer requires an explicit action.
                        onClick = { onPlayFrom(listOf(song), 0) },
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

@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import local.salt.netease.ui.model.*

/** Overview only: detail actions and full lists belong to dedicated screens. */
@OptIn(UnstableSaltUiApi::class)
@Composable
fun DiscoverScreen(
    state: DiscoverUiState,
    onRefresh: () -> Unit,
    onSearch: () -> Unit,
    onOpenDaily: () -> Unit,
    onOpenRadio: () -> Unit,
    onOpenDiscovery: (DiscoverySection, String?) -> Unit,
    onOpenPlaylist: (Long) -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onSong: (SongUi) -> Unit,
    onMore: (SongUi, Int, List<SongUi>) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    var albumsSelected by remember { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 600.dp
        val previewWidth = if (wide) 330.dp else (maxWidth - 48.dp).coerceIn(210.dp, 340.dp)
        LazyColumn(
            modifier = Modifier.widthIn(max = 880.dp).fillMaxSize().align(Alignment.TopCenter).testTag("discover-home"),
            contentPadding = PaddingValues(start = if (wide) 24.dp else 16.dp,
                end = if (wide) 24.dp else 16.dp, top = 8.dp, bottom = bridgeFooterInset(132.dp)),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("发现", modifier = Modifier.weight(1f), fontWeight = FontWeight.Bold, fontSize = 25.sp)
                    Text("刷新发现", color = SaltTheme.colors.highlight, fontSize = 13.sp,
                        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onRefresh)
                            .padding(horizontal = 10.dp, vertical = 10.dp))
                }
            }
            item {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp))
                        .background(SaltTheme.colors.subBackground).clickable(onClick = onSearch)
                        .padding(horizontal = 16.dp, vertical = 10.dp).testTag("discover-search"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    LineIcon(BridgeIcon.Search, Modifier.size(22.dp), tint = SaltTheme.colors.subText)
                    Spacer(Modifier.width(10.dp))
                    Text("搜索歌曲、歌手、专辑", fontSize = 15.sp, color = SaltTheme.colors.subText,
                        modifier = Modifier.weight(1f))
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Shortcut("每日推荐", BridgeIcon.Clock, Modifier.weight(1f), onOpenDaily)
                    Shortcut("私人漫游", BridgeIcon.Music, Modifier.weight(1f), onOpenRadio)
                    Shortcut("歌单", BridgeIcon.Queue, Modifier.weight(1f)) { onOpenDiscovery(DiscoverySection.CATEGORIES, null) }
                    Shortcut("排行榜", BridgeIcon.Rank, Modifier.weight(1f)) { onOpenDiscovery(DiscoverySection.RANKINGS, null) }
                }
            }
            item {
                SectionTitle("推荐歌单", "更多 ›") { onOpenDiscovery(DiscoverySection.QUALITY, null) }
                if (state.recommended.any { it.id > 0 }) {
                    DiscoveryPlaylistRail(state.recommended.filter { it.id > 0 }.distinctBy { it.id }.take(12), onOpenPlaylist,
                        Modifier.testTag("discover-recommendation-rail"), sharedTransitionScope, animatedVisibilityScope)
                } else {
                    EmptyPreview(if (state.dailyLoading) "正在整理推荐歌单…" else "暂无推荐歌单", onRefresh)
                }
            }
            item {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("新歌", fontSize = if (!albumsSelected) 20.sp else 16.sp,
                        fontWeight = if (!albumsSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (!albumsSelected) SaltTheme.colors.text else SaltTheme.colors.subText,
                        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).selectable(
                            selected = !albumsSelected, role = Role.Tab) { albumsSelected = false }.padding(vertical = 10.dp))
                    Text("新碟", fontSize = if (albumsSelected) 20.sp else 16.sp,
                        fontWeight = if (albumsSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (albumsSelected) SaltTheme.colors.text else SaltTheme.colors.subText,
                        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).selectable(
                            selected = albumsSelected, role = Role.Tab) { albumsSelected = true }.padding(vertical = 10.dp))
                    Spacer(Modifier.weight(1f))
                    Text("更多 ›", fontSize = 13.sp, color = SaltTheme.colors.highlight,
                        modifier = Modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(12.dp)).clickable {
                            onOpenDiscovery(if (albumsSelected) DiscoverySection.NEW_ALBUMS else DiscoverySection.NEW_SONGS, null)
                        }.padding(10.dp))
                }
                if (albumsSelected) {
                    val groups = state.homePreviewAlbumGroups()
                    if (groups.isNotEmpty()) {
                        LazyRow(modifier = Modifier.testTag("discover-new-music-rail"),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(groups) { group ->
                                Card(modifier = Modifier.width(previewWidth)) {
                                    Column(Modifier.padding(4.dp)) {
                                        group.forEach { album ->
                                            MusicAlbumPreview(album, onClick = { onOpenAlbum(album.id) })
                                        }
                                    }
                                }
                            }
                        }
                    } else EmptyPreview(if (state.homeNewMusicLoading) "正在获取新碟…" else "暂无新碟", onRefresh)
                } else {
                    val groups = state.homePreviewSongGroups()
                    val songs = groups.flatten()
                    if (groups.isNotEmpty()) {
                        LazyRow(modifier = Modifier.testTag("discover-new-music-rail"),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(groups) { group ->
                                Card(modifier = Modifier.width(previewWidth)) {
                                    Column(Modifier.padding(4.dp)) {
                                        group.forEach { song ->
                                            DiscoveryCompactSongRow(song, onClick = { onSong(song) },
                                                onMore = { onMore(song, songs.indexOf(song), songs) })
                                        }
                                    }
                                }
                            }
                        }
                    } else EmptyPreview(if (state.homeNewMusicLoading) "正在获取新歌…" else "暂无新歌", onRefresh)
                }
                state.homeNewMusicError?.let {
                    Text(it, fontSize = 12.sp, color = SaltTheme.colors.subText, modifier = Modifier.padding(top = 4.dp))
                }
            }
            item {
                SectionTitle("排行榜", "更多 ›") { onOpenDiscovery(DiscoverySection.RANKINGS, null) }
                if (state.rankings.any { it.id > 0 }) {
                    DiscoveryRankingRail(state.rankings.filter { it.id > 0 }.distinctBy { it.id }.take(8), onOpenPlaylist,
                        Modifier.testTag("discover-rankings-rail"))
                } else EmptyPreview("暂无榜单", onRefresh)
            }
            if (state.hot.any { it.id > 0 }) item {
                SectionTitle("热门歌单", "更多 ›") { onOpenDiscovery(DiscoverySection.CATEGORIES, null) }
                DiscoveryPlaylistRail(state.hot.filter { it.id > 0 }.distinctBy { it.id }.take(9), onOpenPlaylist)
            }
            item {
                SectionTitle("探索音乐")
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                        listOf(DiscoverySection.BANNERS, DiscoverySection.STYLES, DiscoverySection.STYLE_PREFERENCES,
                            DiscoverySection.FOLLOWED, DiscoverySection.ARTIST_RANKINGS, DiscoverySection.QUALITY).forEach { section ->
                            Row(Modifier.fillMaxWidth().height(48.dp).clickable { onOpenDiscovery(section, null) },
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(section.title, modifier = Modifier.weight(1f), fontSize = 15.sp)
                                LineIcon(BridgeIcon.Chevron, Modifier.size(18.dp), tint = SaltTheme.colors.subText)
                            }
                        }
                    }
                }
            }
            // Only lightweight previews from the listener's own history appear below discovery content.
            if (state.recentPlays.isNotEmpty()) {
                item { SectionTitle("最近播放") }
                val songs = state.recentPlays.distinctBy { it.songId }.take(3)
                items(songs, key = { "recent:${it.entryId}" }) { song ->
                    SongRow(song, onClick = { onSong(song) }, onMore = { onMore(song, songs.indexOf(song), songs) })
                }
            }
            if (state.recentSelections.isNotEmpty()) {
                item { SectionTitle("最近选择") }
                val songs = state.recentSelections.distinctBy { it.songId }.take(3)
                items(songs, key = { "selection:${it.entryId}" }) { song ->
                    SongRow(song, onClick = { onSong(song) }, onMore = { onMore(song, songs.indexOf(song), songs) })
                }
            }
            state.recommendationError?.let { item { MessageBlock("部分内容暂未同步", it, "重试", onRefresh) } }
            state.playbackError?.let { item { MessageBlock("播放交接未完成", it) } }

        }
    }
}

@Composable
private fun Shortcut(title: String, icon: BridgeIcon, modifier: Modifier, action: () -> Unit) {
    Column(modifier = modifier.clip(RoundedCornerShape(16.dp)).clickable(onClick = action)
        .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Box(Modifier.size(49.dp).clip(RoundedCornerShape(18.dp)).background(SaltTheme.colors.highlight.copy(alpha = .12f)),
            contentAlignment = Alignment.Center) {
            LineIcon(icon, Modifier.size(24.dp), tint = SaltTheme.colors.highlight)
        }
        Text(title, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
private fun EmptyPreview(message: String, onRetry: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(message, Modifier.weight(1f), color = SaltTheme.colors.subText, fontSize = 13.sp)
            Button(onClick = onRetry, text = "刷新", appearance = ButtonAppearance.Subtle)
        }
    }
}

@Composable
private fun MusicAlbumPreview(album: AlbumUi, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clickable(onClick = onClick).padding(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Artwork(album.coverUrl, album.name, 40.dp, 8.dp)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(album.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(album.artist, color = SaltTheme.colors.subText, fontSize = 12.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        LineIcon(BridgeIcon.Chevron, Modifier.size(20.dp), tint = SaltTheme.colors.subText)
    }
}

@Composable
internal fun DiscoveryPageHeader(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).clickable(onClick = onBack),
            contentAlignment = Alignment.Center) {
            LineIcon(BridgeIcon.Back, contentDescription = "返回")
        }
        Text(title, fontWeight = FontWeight.Bold, fontSize = 26.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
internal fun PlaylistRail(
    playlists: List<PlaylistUi>,
    onOpenPlaylist: (Long) -> Unit,
    sharedTransitionScope: SharedTransitionScope?,
    animatedVisibilityScope: AnimatedVisibilityScope?,
) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(playlists, key = { it.id }) { playlist ->
            PlaylistCard(playlist = playlist, onClick = { onOpenPlaylist(playlist.id) },
                sharedKey = "playlist:${playlist.id}", sharedTransitionScope = sharedTransitionScope,
                animatedVisibilityScope = animatedVisibilityScope)
        }
    }
}

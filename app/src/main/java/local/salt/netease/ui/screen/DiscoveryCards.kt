@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi

/** The same three-column card geometry for discovery rails and the full playlist square. */
@Composable
internal fun DiscoveryPlaylistTile(
    playlist: PlaylistUi,
    coverSize: Dp,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    Column(
        modifier = modifier.clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .testTag("discover-playlist:${playlist.id}"),
    ) {
        Artwork(playlist.coverUrl, playlist.name, coverSize, 12.dp,
            sharedKey = "playlist:${playlist.id}", sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope)
        Spacer(Modifier.height(5.dp))
        // Reserve two measured text lines, not a fixed dp height. The count row
        // stays aligned with neighboring tiles at the user's actual font scale.
        Text(playlist.name, modifier = Modifier.fillMaxWidth(), fontSize = 13.sp,
            minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (playlist.trackCount > 0) {
            Spacer(Modifier.height(2.dp))
            Text("${playlist.trackCount} 首", modifier = Modifier.fillMaxWidth(),
                fontSize = 11.sp, color = SaltTheme.colors.subText,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun DiscoveryPlaylistRail(
    playlists: List<PlaylistUi>,
    onOpenPlaylist: (Long) -> Unit,
    modifier: Modifier = Modifier,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val tileSize = ((maxWidth - 16.dp) / 3).coerceAtMost(164.dp)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(playlists.filter { it.id > 0 }.distinctBy { it.id }, key = { it.id }) { playlist ->
                DiscoveryPlaylistTile(playlist, tileSize, { onOpenPlaylist(playlist.id) },
                    Modifier.width(tileSize), sharedTransitionScope, animatedVisibilityScope)
            }
        }
    }
}

@Composable
internal fun DiscoveryPlaylistGridRow(
    playlists: List<PlaylistUi>,
    onOpenPlaylist: (Long) -> Unit,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        playlists.forEach { playlist ->
            BoxWithConstraints(Modifier.weight(1f)) {
                DiscoveryPlaylistTile(playlist, maxWidth, { onOpenPlaylist(playlist.id) },
                    Modifier.fillMaxWidth(), sharedTransitionScope, animatedVisibilityScope)
            }
        }
        // Layout-only spacing maintains the three-column alignment of a partial final row.
        repeat(3 - playlists.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
internal fun DiscoveryRankingCard(
    playlist: PlaylistUi,
    onOpenPlaylist: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier.clip(RoundedCornerShape(16.dp)).background(SaltTheme.colors.subBackground)
            .clickable(role = Role.Button, onClick = onOpenPlaylist)
            .testTag("discover-ranking:${playlist.id}").padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(playlist.name, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                playlist.rankingUpdateFrequency?.let { frequency ->
                    Text(frequency, fontSize = 11.sp, color = SaltTheme.colors.subText,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            LineIcon(BridgeIcon.Chevron, Modifier.size(20.dp), tint = SaltTheme.colors.subText)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Artwork(playlist.coverUrl, playlist.name, 66.dp, 10.dp)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (playlist.rankingPreview.isEmpty()) {
                    Text("暂无曲目预览", fontSize = 12.sp, color = SaltTheme.colors.subText)
                    Text("打开查看完整榜单", fontSize = 12.sp, color = SaltTheme.colors.subText)
                } else playlist.rankingPreview.take(3).forEach { track ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(track.position.toString(), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            color = SaltTheme.colors.highlight, modifier = Modifier.width(20.dp))
                        Text(listOfNotNull(track.title, track.artist).joinToString(" · "),
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

@Composable
internal fun DiscoveryRankingRail(playlists: List<PlaylistUi>, onOpenPlaylist: (Long) -> Unit,
    modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val cardWidth = (maxWidth * 0.83f).coerceAtMost(350.dp)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(playlists.filter { it.id > 0 }.distinctBy { it.id }, key = { it.id }) { playlist ->
                DiscoveryRankingCard(playlist, { onOpenPlaylist(playlist.id) }, Modifier.width(cardWidth))
            }
        }
    }
}

@Composable
internal fun DiscoveryCompactSongRow(song: SongUi, onClick: () -> Unit, onMore: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(vertical = 4.dp, horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Artwork(song.coverUrl, song.title, 40.dp, 8.dp)
        Spacer(Modifier.width(9.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(song.title, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(song.unavailableReason ?: if (!song.playable) "当前曲目不可播放"
                else if (song.playAuthorizationUnverified) "播放权限待确认"
                else listOf(song.artists, song.album).filter { it.isNotBlank() }.joinToString(" · "),
                fontSize = 12.sp, color = SaltTheme.colors.subText,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (song.liked == true) LineIcon(BridgeIcon.HeartFilled, Modifier.size(18.dp),
            tint = SaltTheme.colors.highlight, contentDescription = "已喜欢")
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button, onClick = onMore), contentAlignment = Alignment.Center) {
            LineIcon(BridgeIcon.More, Modifier.size(20.dp), tint = SaltTheme.colors.subText,
                contentDescription = "更多")
        }
    }
}

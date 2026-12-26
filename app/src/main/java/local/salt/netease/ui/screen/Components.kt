@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.moriafly.salt.ui.Button
import com.moriafly.salt.ui.ButtonAppearance
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import local.salt.netease.playback.PlaybackState
import local.salt.netease.ui.model.HandoffUiState
import local.salt.netease.ui.model.PlaylistUi
import local.salt.netease.ui.model.SongUi

@Composable
@OptIn(ExperimentalSharedTransitionApi::class)
fun Artwork(
    url: String?,
    title: String,
    size: androidx.compose.ui.unit.Dp,
    corner: androidx.compose.ui.unit.Dp = 10.dp,
    sharedKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
    imageBytes: ByteArray? = null,
) {
    val shape = RoundedCornerShape(corner)
    // Neutral, theme-derived surfaces (including dark mode), not arbitrary album colors.
    val placeholderColor = SaltTheme.colors.subBackground
    val imageModel = imageBytes ?: url?.takeIf { it.isNotBlank() }
    var loaded by remember(imageModel) { mutableStateOf(false) }
    val imageAlpha by animateFloatAsState(targetValue = if (loaded) 1f else 0f, label = "artwork")
    val baseModifier = Modifier.size(size)
    val sharedModifier = if (sharedKey != null && animatedVisibilityScope != null) {
        with(animatedVisibilityScope) {
            baseModifier.animateEnterExit(
                enter = scaleIn(initialScale = 0.92f) + fadeIn(),
                exit = scaleOut(targetScale = 1.08f) + fadeOut(),
            )
        }
    } else {
        baseModifier
    }
    Box(
        modifier = sharedModifier
            .clip(shape)
            .background(placeholderColor),
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(
            icon = BridgeIcon.Music,
            modifier = Modifier.size(24.dp),
            tint = SaltTheme.colors.subText,
        )
        if (imageModel != null) {
            AsyncImage(
                model = imageModel,
                contentDescription = title,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(shape)
                    .graphicsLayer { alpha = imageAlpha },
                contentScale = ContentScale.Crop,
                onSuccess = { loaded = true },
                onError = { loaded = false },
            )
        }
    }
}

@Composable
fun SectionTitle(text: String, action: String? = null, onAction: (() -> Unit)? = null) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = text,
            modifier = Modifier.weight(1f),
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
        )
        if (action != null && onAction != null) {
            Text(
                text = action,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onAction)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                color = SaltTheme.colors.highlight,
                fontSize = 13.sp,
            )
        }
    }
}

@Composable
fun LoadingBlock(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = text, color = SaltTheme.colors.subText, fontSize = 13.sp)
    }
}

@Composable
fun MessageBlock(title: String, detail: String? = null, action: String? = null, onAction: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = title, fontWeight = FontWeight.Medium)
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(text = detail, color = SaltTheme.colors.subText, fontSize = 13.sp)
        }
        if (action != null && onAction != null) {
            Spacer(Modifier.height(12.dp))
            Button(onClick = onAction, text = action, appearance = ButtonAppearance.Subtle)
        }
    }
}

@Composable
fun SongRow(
    song: SongUi,
    onClick: () -> Unit,
    onMore: () -> Unit,
    playing: Boolean = false,
    selectionMode: Boolean = false,
    selected: Boolean = false,
    onSelectedChange: ((Boolean) -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable {
                if (selectionMode) onSelectedChange?.invoke(!selected) else onClick()
            }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (selectionMode) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(
                        if (selected) SaltTheme.colors.highlight else SaltTheme.colors.subBackground,
                    )
                    .clickable { onSelectedChange?.invoke(!selected) },
                contentAlignment = Alignment.Center,
            ) {
                if (selected) {
                    LineIcon(
                        icon = BridgeIcon.Check,
                        modifier = Modifier.size(18.dp),
                        tint = SaltTheme.colors.onHighlight,
                        contentDescription = "已选择",
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
        }
        Artwork(url = song.coverUrl, title = song.title, size = 46.dp, corner = 10.dp)
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                color = if (playing) SaltTheme.colors.highlight else SaltTheme.colors.text,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = song.unavailableReason ?: listOf(song.artists, song.album)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                color = SaltTheme.colors.subText,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!song.recommendReason.isNullOrBlank()) {
                Text(
                    text = song.recommendReason,
                    color = SaltTheme.colors.highlight,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(4.dp))
        if (song.liked == true) {
            LineIcon(
                icon = BridgeIcon.HeartFilled,
                modifier = Modifier.size(18.dp),
                tint = SaltTheme.colors.highlight,
                contentDescription = "已喜欢",
            )
        }
        if (song.durationMs > 0L) {
            Text(
                text = formatDuration(song.durationMs),
                color = SaltTheme.colors.subText,
                fontSize = 12.sp,
            )
        }
        if (!selectionMode) {
            LineIcon(
                icon = BridgeIcon.More,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .clickable(onClick = onMore)
                    .padding(12.dp),
                tint = SaltTheme.colors.subText,
                contentDescription = "更多操作",
            )
        }
    }
}

@Composable
fun PlaylistCard(
    playlist: PlaylistUi,
    onClick: () -> Unit,
    sharedKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    Column(
        modifier = Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick),
    ) {
        Artwork(
            url = playlist.coverUrl,
            title = playlist.name,
            size = 148.dp,
            corner = 16.dp,
            sharedKey = sharedKey,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = playlist.name,
            fontSize = 14.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (playlist.creator.isNotBlank()) {
            Text(
                text = playlist.creator,
                color = SaltTheme.colors.subText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            text = "${playlist.trackCount} 首",
            color = SaltTheme.colors.subText,
            fontSize = 12.sp,
        )
    }
}

@Composable
fun PlaylistListRow(
    playlist: PlaylistUi,
    onClick: () -> Unit,
    sharedKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Artwork(
            url = playlist.coverUrl,
            title = playlist.name,
            size = 64.dp,
            corner = 14.dp,
            sharedKey = sharedKey,
            sharedTransitionScope = sharedTransitionScope,
            animatedVisibilityScope = animatedVisibilityScope,
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = playlist.name, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(3.dp))
            Text(
                text = listOf("${playlist.trackCount} 首", playlist.creator)
                    .filter { it.isNotBlank() }.joinToString(" · "),
                color = SaltTheme.colors.subText,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        LineIcon(BridgeIcon.Chevron, tint = SaltTheme.colors.subText)
    }
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun DailyCard(
    songs: List<SongUi>,
    loading: Boolean,
    onOpen: () -> Unit,
    onPlayAll: () -> Unit,
    coverKey: String? = null,
    sharedTransitionScope: SharedTransitionScope? = null,
    animatedVisibilityScope: AnimatedVisibilityScope? = null,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Row(modifier = Modifier.padding(16.dp)) {
            Box(modifier = Modifier.clickable(onClick = onOpen)) {
                Artwork(
                    url = songs.firstOrNull()?.coverUrl,
                    title = "每日推荐",
                    size = 112.dp,
                    corner = 16.dp,
                    sharedKey = coverKey,
                    sharedTransitionScope = sharedTransitionScope,
                    animatedVisibilityScope = animatedVisibilityScope,
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Box(modifier = Modifier.clickable(onClick = onOpen)) {
                    Column {
                        Text(text = "每日推荐", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = if (songs.isEmpty()) "根据你的口味每日更新" else "共 ${songs.size} 首 · 今日更新",
                            color = SaltTheme.colors.subText,
                            fontSize = 13.sp,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Button(
                    onClick = onPlayAll,
                    text = "播放全部",
                    enabled = songs.isNotEmpty() && !loading,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

fun formatDuration(durationMs: Long): String {
    val totalSeconds = (durationMs / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return "%d:%02d".format(minutes, seconds)
}

@OptIn(UnstableSaltUiApi::class)
@Composable
fun PlaybackStatusBar(state: HandoffUiState, onOpenSalt: () -> Unit, reduceMotion: Boolean = false) {
    AnimatedVisibility(
        visible = state.stage != PlaybackState.IDLE,
        enter = if (reduceMotion) fadeIn() else fadeIn() + slideInVertically { it / 4 },
        exit = if (reduceMotion) fadeOut() else fadeOut() + slideOutVertically { it / 4 },
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .clickable(onClick = onOpenSalt),
        ) {
            Row(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = when (state.stage) {
                            PlaybackState.PLAYING -> "椒盐正在播放"
                            PlaybackState.PAUSED -> "椒盐已暂停"
                            PlaybackState.BUFFERING -> "椒盐缓冲中"
                            PlaybackState.OUTPUT_UNCONFIRMED -> "椒盐音频输出未确认"
                            PlaybackState.QUEUE_CONFIRMED -> "椒盐已接收 ${state.acceptedCount} 首"
                            PlaybackState.FAILED -> "交接失败"
                            PlaybackState.TIMEOUT -> "尚未收到椒盐确认"
                            else -> "正在交接至椒盐"
                        },
                        fontWeight = FontWeight.Medium,
                    )
                    if (state.skippedCount > 0 || !state.message.isNullOrBlank()) {
                        Text(
                            text = state.message ?: "跳过 ${state.skippedCount} 首不可用",
                            color = SaltTheme.colors.subText,
                            fontSize = 12.sp,
                        )
                    }
                    if (!state.actualQuality.isNullOrBlank()) {
                        Text(
                            text = state.actualQuality,
                            color = SaltTheme.colors.subText,
                            fontSize = 12.sp,
                        )
                    }
                }
                Text(text = "›", color = SaltTheme.colors.subText, fontSize = 24.sp)
            }
        }
    }
}

@file:OptIn(androidx.compose.animation.ExperimentalSharedTransitionApi::class)

package local.salt.netease.ui.screen

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.Card
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.Text
import com.moriafly.salt.ui.UnstableSaltUiApi
import local.salt.netease.playback.PlaybackState
import local.salt.netease.ui.model.HandoffUiState

@OptIn(UnstableSaltUiApi::class)
@Composable
fun NowPlayingBar(
    state: HandoffUiState,
    onToggle: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onOpenSalt: () -> Unit,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
    artworkBytes: ByteArray? = null,
) {
    AnimatedVisibility(
        visible = state.stage != PlaybackState.IDLE,
        enter = if (reduceMotion) fadeIn() else fadeIn() + slideInVertically { it / 3 },
        exit = if (reduceMotion) fadeOut() else fadeOut() + slideOutVertically { it / 3 },
        modifier = modifier,
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(SaltTheme.colors.background.copy(alpha = 1f))
                .clickable(onClick = onOpenSalt),
        ) {
            Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (state.coverUrl != null || artworkBytes != null) {
                        Artwork(url = state.coverUrl, imageBytes = artworkBytes, title = state.title ?: "当前歌曲", size = 44.dp, corner = 10.dp)
                    } else {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(SaltTheme.colors.subBackground),
                            contentAlignment = Alignment.Center,
                        ) {
                            LineIcon(BridgeIcon.Music, tint = SaltTheme.colors.subText)
                        }
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.title ?: "正在交接至椒盐",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = when {
                                state.stage == PlaybackState.FAILED -> state.message ?: "交接失败"
                                state.stage == PlaybackState.OUTPUT_UNCONFIRMED -> state.message ?: "音频输出未确认"
                                state.stage == PlaybackState.BUFFERING -> "正在缓冲"
                                state.artists != null -> state.artists
                                state.acceptedCount > 0 -> "已提交 ${state.acceptedCount} 首 · 等待真实播放状态"
                                else -> state.message ?: "等待椒盐确认"
                            },
                            color = SaltTheme.colors.subText,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PlaybackIconButton(BridgeIcon.Previous, "上一首", onPrevious)
                    PlaybackIconButton(
                        if (state.playing || state.stage == PlaybackState.OUTPUT_UNCONFIRMED) BridgeIcon.Pause else BridgeIcon.Play,
                        if (state.playing || state.stage == PlaybackState.OUTPUT_UNCONFIRMED) "暂停" else "播放",
                        onToggle,
                    )
                    PlaybackIconButton(BridgeIcon.Next, "下一首", onNext)
                }
                if (state.durationMs > 0L) {
                    Spacer(Modifier.height(7.dp))
                    val fraction = (state.positionMs.toFloat() / state.durationMs.toFloat())
                        .coerceIn(0f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(2.dp)
                            .clip(RoundedCornerShape(1.dp))
                            .background(SaltTheme.colors.subBackground),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(fraction)
                                .height(2.dp)
                                .background(SaltTheme.colors.highlight),
                        )
                    }
                }
                if (!state.actualQuality.isNullOrBlank()) {
                    Text(
                        text = state.actualQuality,
                        color = SaltTheme.colors.subText,
                        fontSize = 11.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun PlaybackIconButton(icon: BridgeIcon, description: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .clickable(onClick = onClick, role = Role.Button),
        contentAlignment = Alignment.Center,
    ) {
        LineIcon(
            icon = icon,
            modifier = Modifier.size(20.dp),
            tint = SaltTheme.colors.text,
            contentDescription = description,
        )
    }
}

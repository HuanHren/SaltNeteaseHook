package local.salt.netease.ui.screen

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.SaltTheme
import com.moriafly.salt.ui.UnstableSaltUiApi
import com.moriafly.salt.ui.bar.FloatingBottomBar
import com.moriafly.salt.ui.material.GlassSource
import local.salt.netease.ui.model.Destination
import kotlin.math.roundToInt

@OptIn(UnstableSaltUiApi::class)
@Composable
fun LiquidBottomBar(
    selected: Destination,
    onSelect: (Destination) -> Unit,
    glassSource: GlassSource,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    var position by remember { androidx.compose.runtime.mutableFloatStateOf(selected.ordinal.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    LaunchedEffect(selected.ordinal, dragging, reduceMotion) {
        if (!dragging) {
            if (reduceMotion) {
                position = selected.ordinal.toFloat()
            } else {
                animate(
                    initialValue = position,
                    targetValue = selected.ordinal.toFloat(),
                    animationSpec = spring(dampingRatio = 0.8f, stiffness = 380f),
                ) { value, _ -> position = value }
            }
        }
    }
    val scaleX by animateFloatAsState(targetValue = if (dragging) 1.08f else 1f, label = "navScaleX")
    val scaleY by animateFloatAsState(targetValue = if (dragging) 0.92f else 1f, label = "navScaleY")
    BoxWithConstraints(modifier = modifier.width(320.dp).height(56.dp)) {
        val itemWidth = with(androidx.compose.ui.platform.LocalDensity.current) { 80.dp.toPx() }
        Box(
            modifier = Modifier
                .width(80.dp)
                .fillMaxHeight()
                .graphicsLayer {
                    translationX = position * itemWidth
                    this.scaleX = scaleX
                    this.scaleY = scaleY
                }
                .background(
                    color = SaltTheme.colors.highlight.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(28.dp),
                ),
        )
        FloatingBottomBar(
            glassSource = glassSource,
            modifier = Modifier
                .pointerInput(constraints.maxWidth, reduceMotion) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            position = (offset.x / itemWidth - 0.5f).coerceIn(0f, 3f)
                        },
                        onDragEnd = {
                            val target = Destination.entries[position.roundToInt().coerceIn(0, 3)]
                            dragging = false
                            onSelect(target)
                        },
                        onDragCancel = { dragging = false },
                        onHorizontalDrag = { change, _ ->
                            position = (change.position.x / itemWidth - 0.5f).coerceIn(0f, 3f)
                            change.consume()
                        },
                    )
                },
        ) {
            Destination.entries.forEach { item ->
                LiquidBottomBarItem(item, selected == item, onSelect)
            }
        }
    }
}

@Composable
private fun LiquidBottomBarItem(
    item: Destination,
    selected: Boolean,
    onSelect: (Destination) -> Unit,
) {
    Box(
        modifier = Modifier
            .width(80.dp)
            .fillMaxHeight()
            .pointerInput(item) {
                detectTapGestures {
                    android.util.Log.i("SaltNeteaseNav", "custom tap=$item")
                    onSelect(item)
                }
            }
            .clickable(role = Role.Tab) {
                android.util.Log.i("SaltNeteaseNav", "custom clickable=$item")
                onSelect(item)
            }
            .semantics(mergeDescendants = true) {
                this.selected = selected
                role = Role.Tab
                onClick {
                    android.util.Log.i("SaltNeteaseNav", "semantic click=$item")
                    onSelect(item)
                    true
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            LineIcon(
                item.bridgeIcon(),
                tint = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                modifier = Modifier.size(24.dp),
            )
            com.moriafly.salt.ui.Text(
                text = item.label,
                color = if (selected) SaltTheme.colors.highlight else SaltTheme.colors.subText,
                fontSize = 12.sp,
            )
        }
    }
}

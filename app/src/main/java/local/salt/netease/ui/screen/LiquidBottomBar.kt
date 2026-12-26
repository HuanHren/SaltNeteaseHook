package local.salt.netease.ui.screen

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moriafly.salt.ui.SaltTheme
import local.salt.netease.ui.model.Destination
import kotlin.math.ceil
import kotlin.math.roundToInt

internal val NavigationMaxWidth = 420.dp
private val iconSize = 24.dp
private val labelGap = 4.dp
private val labelLineHeight = 16.sp

/** The same actual width/height is used by the bottom bar and the floating player. */
internal data class NavBarGeometry(
    val width: Dp,
    val height: Dp,
    val itemWidth: Dp,
    val labelHeight: Dp,
    val labelLines: Int,
)

internal fun navBarGeometry(availableWidth: Dp, density: Density): NavBarGeometry {
    val width = availableWidth.coerceIn(1.dp, NavigationMaxWidth)
    val itemWidth = width / Destination.entries.size
    val glyphWidth = with(density) { 12.sp.toDp() }
    // The longest tab label has three CJK glyphs. Permit wrapping for genuinely
    // narrow cells/large type rather than keeping a tiny fixed-height text row.
    val charsThatFit = ((itemWidth - 8.dp).coerceAtLeast(1.dp) / glyphWidth)
        .toInt().coerceAtLeast(1)
    val lines = ceil(3f / charsThatFit).toInt().coerceIn(1, 3)
    val textHeight = with(density) { labelLineHeight.toDp() } * lines
    return NavBarGeometry(width, (iconSize + labelGap + textHeight + 16.dp).coerceAtLeast(64.dp),
        itemWidth, textHeight, lines)
}

/** One geometry and one interaction path, regardless of which rendering flavor is installed. */
@Composable
internal fun LiquidBottomBar(
    selected: Destination,
    onSelect: (Destination) -> Unit,
    material: NavigationMaterial,
    reduceMotion: Boolean,
    modifier: Modifier = Modifier,
) {
    var position by remember { mutableFloatStateOf(selected.ordinal.toFloat()) }
    var dragging by remember { mutableStateOf(false) }
    val currentOnSelect by rememberUpdatedState(onSelect)
    val lastIndex = Destination.entries.lastIndex
    LaunchedEffect(selected, dragging, reduceMotion) {
        if (!dragging) {
            if (reduceMotion) {
                position = selected.ordinal.toFloat()
            } else {
                animate(position, selected.ordinal.toFloat(), animationSpec =
                    spring(dampingRatio = 0.74f, stiffness = 380f)) { value, _ -> position = value }
            }
        }
    }
    val stretchX by animateFloatAsState(
        targetValue = if (dragging && !reduceMotion) 1.08f else 1f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = .7f, stiffness = 420f),
        label = "navigation-lens-width",
    )
    val stretchY by animateFloatAsState(
        targetValue = if (dragging && !reduceMotion) .92f else 1f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = .7f, stiffness = 420f),
        label = "navigation-lens-height",
    )

    BoxWithConstraints(modifier.widthIn(max = NavigationMaxWidth).fillMaxWidth()) {
        val density = LocalDensity.current
        val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
        val geometry = navBarGeometry(maxWidth, density)
        val itemPx = with(density) { geometry.itemWidth.toPx() }
        val totalPx = with(density) { geometry.width.toPx() }
        fun indexAt(x: Float): Float = (((if (rtl) totalPx - x else x) / itemPx) - .5f)
            .coerceIn(0f, lastIndex.toFloat())
        val indicatorWidth = (geometry.itemWidth - 6.dp) * stretchX
        val indicatorHeight = (geometry.height - 6.dp) * stretchY
        val indicatorX = geometry.itemWidth * (position + .5f) - indicatorWidth / 2
        val indicatorY = (geometry.height - indicatorHeight) / 2

        Box(
            Modifier.fillMaxWidth().height(geometry.height)
                .clip(NavigationPillShape)
                .then(material.bar)
                .testTag("liquid-nav")
                .selectableGroup()
                .pointerInput(itemPx, totalPx, rtl) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            dragging = true
                            position = indexAt(offset.x)
                        },
                        onDragEnd = {
                            val target = Destination.entries[position.roundToInt().coerceIn(0, lastIndex)]
                            dragging = false
                            currentOnSelect(target)
                        },
                        onDragCancel = { dragging = false },
                        onHorizontalDrag = { change, _ ->
                            position = indexAt(change.position.x)
                            change.consume()
                        },
                    )
                },
        ) {
            // Place and size the optical selection lens with real layout bounds.
            // A post-draw scale/translation would desynchronise its backdrop coordinates.
            Box(Modifier.offset {
                IntOffset(indicatorX.roundToPx(), indicatorY.roundToPx())
            }.width(indicatorWidth.coerceAtLeast(1.dp))
                .height(indicatorHeight.coerceAtLeast(1.dp))
                .clip(NavigationPillShape)
                .then(material.selection))
            Row(Modifier.fillMaxSize()) {
                Destination.entries.forEach { item ->
                    val tint = if (selected == item) SaltTheme.colors.highlight else SaltTheme.colors.subText
                    val interactionSource = remember { MutableInteractionSource() }
                    val pressed by interactionSource.collectIsPressedAsState()
                    val hovered by interactionSource.collectIsHoveredAsState()
                    val focused by interactionSource.collectIsFocusedAsState()
                    val feedbackOpacity by animateFloatAsState(
                        targetValue = when {
                            pressed -> .14f
                            hovered -> .07f
                            else -> 0f
                        },
                        animationSpec = if (reduceMotion) snap() else tween(durationMillis = 90),
                        label = "navigation-feedback-${item.name}",
                    )
                    Box(
                        Modifier.weight(1f).fillMaxHeight()
                            .testTag("nav-tab-${item.name}")
                            // The default indication is bounded to the entire rectangular
                            // weighted cell. On a glass bar, that shows as an opaque square
                            // over the optical layer. Suppress only the indication, not the
                            // selectable node or its click/focus/press interactions.
                            .selectable(
                                selected = selected == item,
                                interactionSource = interactionSource,
                                indication = null,
                                role = Role.Tab,
                                onClick = { currentOnSelect(item) },
                            ),
                    ) {
                        if (feedbackOpacity > .001f) {
                            Box(
                                Modifier.matchParentSize()
                                    .padding(4.dp)
                                    .clip(NavigationPillShape)
                                    .background(SaltTheme.colors.highlight.copy(alpha = feedbackOpacity),
                                        NavigationPillShape)
                                    .testTag("nav-feedback-fill-${item.name}"),
                            )
                        }
                        Column(
                            Modifier.fillMaxSize().padding(horizontal = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(labelGap, Alignment.CenterVertically),
                        ) {
                            // Separate fixed-size icon row and measured line-height text row.
                            // Both child bounds are centred in the identical weighted cell.
                            LineIcon(item.bridgeIcon(),
                                modifier = Modifier.requiredSize(iconSize).testTag("nav-icon-${item.name}"),
                                tint = tint)
                            BasicText(
                                text = item.label,
                                modifier = Modifier.fillMaxWidth().height(geometry.labelHeight)
                                    .testTag("nav-label-${item.name}"),
                                style = TextStyle(color = tint, fontSize = 12.sp,
                                    lineHeight = labelLineHeight, textAlign = TextAlign.Center),
                                maxLines = geometry.labelLines,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        // Keyboard/remote navigation still gets a clearly visible focus
                        // outline independently of press or hover; no hit target is reduced.
                        if (focused) {
                            Box(
                                Modifier.matchParentSize()
                                    .padding(4.dp)
                                    .clip(NavigationPillShape)
                                    .border(1.5.dp, SaltTheme.colors.highlight, NavigationPillShape)
                                    .testTag("nav-feedback-focus-${item.name}"),
                            )
                        }
                    }
                }
            }
        }
    }
}

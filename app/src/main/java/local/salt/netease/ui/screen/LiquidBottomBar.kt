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
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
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
import kotlinx.coroutines.delay
import local.salt.netease.ui.model.Destination
import kotlin.math.ceil
import kotlin.math.roundToInt

internal val NavigationMaxWidth = 420.dp
internal val NavigationEdgeInset = 16.dp
private val lensOverhang = 15.dp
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

internal data class NavigationLensBounds(val width: Dp, val height: Dp)

internal fun NavBarGeometry.playerBottomInset(optical: Boolean): Dp {
    val clearance = if (optical) lensOverhang + 5.dp else 8.dp
    return height + NavigationEdgeInset + clearance
}

internal fun navigationLensBounds(geometry: NavBarGeometry, pressure: Float, speed: Float): NavigationLensBounds {
    val lift = 1f + (78f / 56f - 1f) * pressure.coerceIn(0f, 1.15f)
    val tension = speed.coerceIn(-8f, 8f)
    val x = lift / (1f - (.075f * tension).coerceIn(-.2f, .2f))
    val y = lift * (1f - (.025f * tension).coerceIn(-.2f, .2f))
    // The footer has 16.dp of external clearance. Keep the lens on screen,
    // even at the first/last tab and with large-font navigation geometry.
    return NavigationLensBounds(
        (geometry.itemWidth * x).coerceIn(1.dp, geometry.itemWidth + lensOverhang * 2),
        ((geometry.height - 8.dp) * y).coerceIn(1.dp, geometry.height + lensOverhang * 2),
    )
}

private fun Modifier.outsideNavigationLens(bounds: NavigationLensBounds, centerFraction: Float) =
    drawWithContent {
        val x = size.width * centerFraction
        val w = bounds.width.toPx() / 2
        val h = bounds.height.toPx() / 2
        val path = Path().apply {
            addRoundRect(RoundRect(x - w, center.y - h, x + w, center.y + h, CornerRadius(minOf(w, h))))
        }
        // Capture modifier is INNER: only the on-screen copy is cut out;
        // a complete row is still recorded for the independent lens sampler.
        clipPath(path, ClipOp.Difference) { this@drawWithContent.drawContent() }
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
    var dragRelease by remember { mutableIntStateOf(0) }
    var tapPulse by remember { mutableIntStateOf(0) }
    var speed by remember { mutableFloatStateOf(0f) }
    val interactions = remember { Destination.entries.map { MutableInteractionSource() } }
    val pressedIndex = interactions.map { it.collectIsPressedAsState().value }.indexOf(true)
    val optical = material.opticalLens != null
    val preview = if (optical && pressedIndex >= 0) pressedIndex else selected.ordinal
    // Press and release may both arrive before the next frame. Keep the
    // optical response visible without delaying or duplicating the click.
    LaunchedEffect(tapPulse) {
        if (tapPulse > 0) {
            delay(100)
            tapPulse = 0
        }
    }
    val pressure by animateFloatAsState(
        targetValue = if (optical && !reduceMotion &&
            (pressedIndex >= 0 || dragging || tapPulse > 0)) 1f else 0f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = .6f, stiffness = 250f),
        label = "navigation-optical-lift",
    )
    val tension by animateFloatAsState(
        targetValue = if (dragging && !reduceMotion) speed else 0f,
        animationSpec = if (reduceMotion) snap() else spring(dampingRatio = .5f, stiffness = 300f),
        label = "navigation-optical-tension",
    )
    val currentOnSelect by rememberUpdatedState(onSelect)
    val lastIndex = Destination.entries.lastIndex
    // On a cancelled same-frame swipe, neither dragging nor preview may
    // change between compositions. Always restart tracking on release.
    fun finishDrag() {
        dragging = false
        speed = 0f
        dragRelease++
    }
    LaunchedEffect(preview, dragging, dragRelease, reduceMotion) {
        if (!dragging) {
            if (reduceMotion) {
                position = preview.toFloat()
            } else {
                animate(position, preview.toFloat(), animationSpec =
                    spring(dampingRatio = 0.74f, stiffness = 380f)) { value, _ ->
                    position = value.coerceIn(0f, lastIndex.toFloat())
                }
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

        val opticalBounds = navigationLensBounds(geometry, pressure, tension)
        val centerFraction = (position + .5f) / Destination.entries.size
        Box(
            Modifier.fillMaxWidth().height(geometry.height)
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
                            finishDrag()
                            currentOnSelect(target)
                        },
                        onDragCancel = { finishDrag() },
                        onHorizontalDrag = { change, _ ->
                            position = indexAt(change.position.x)
                            val elapsed = (change.uptimeMillis - change.previousUptimeMillis).coerceAtLeast(1L)
                            val direction = if (rtl) -1f else 1f
                            speed = ((change.position.x - change.previousPosition.x) * direction * 1000f / elapsed / totalPx)
                                .coerceIn(-8f, 8f)
                            change.consume()
                        },
                    )
                },
        ) {
            // Place and size the optical selection lens with real layout bounds.
            // A post-draw scale/translation would desynchronise its backdrop coordinates.
            Box(Modifier.matchParentSize().clip(NavigationPillShape).then(material.bar))
            if (!optical) Box(Modifier.offset {
                IntOffset(indicatorX.roundToPx(), indicatorY.roundToPx())
            }.width(indicatorWidth.coerceAtLeast(1.dp))
                .height(indicatorHeight.coerceAtLeast(1.dp))
                .clip(NavigationPillShape)
                .then(material.selection))
            val inkLayer = if (optical) Modifier.outsideNavigationLens(opticalBounds,
                if (rtl) 1f - centerFraction else centerFraction).then(material.inkSource) else Modifier
            Row(Modifier.fillMaxSize().then(inkLayer)) {
                Destination.entries.forEachIndexed { index, item ->
                    val tint = if (!optical && selected == item) SaltTheme.colors.highlight else SaltTheme.colors.subText
                    val interactionSource = interactions[index]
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
                                onClick = {
                                    if (optical && !reduceMotion && pressure < .1f) tapPulse++
                                    currentOnSelect(item)
                                },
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
            material.opticalLens?.let { renderer ->
                // The optical lens is a sibling of the clipped base surface and
                // has no pointer handlers/semantics competing with the tab row.
                Box(
                    Modifier.offset { IntOffset((geometry.itemWidth * position).roundToPx(), 0) }
                        .width(geometry.itemWidth).height(geometry.height),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(Modifier.requiredSize(opticalBounds.width, opticalBounds.height)
                        .testTag("navigation-optical-lens")
                        .then(renderer(pressure.coerceIn(0f, 1f))))
                }
            }
        }
    }
}

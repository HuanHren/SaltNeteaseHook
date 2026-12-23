package local.salt.netease.ui.screen

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.moriafly.salt.ui.SaltTheme
import local.salt.netease.ui.model.Destination

fun Destination.bridgeIcon(): BridgeIcon = when (this) {
    Destination.Discover -> BridgeIcon.Discover
    Destination.Search -> BridgeIcon.Search
    Destination.Library -> BridgeIcon.Library
    Destination.Mine -> BridgeIcon.Mine
}

enum class BridgeIcon {
    Discover, Search, Library, Mine, Play, Pause, Next, Previous, More,
    Heart, HeartFilled, Plus, Back, Close, Check, Music, Clock, Queue, Rank, Download, Chevron,
}

/** Small, dependency-free line icons with one stroke, grid and optical size. */
@Composable
fun LineIcon(
    icon: BridgeIcon,
    modifier: Modifier = Modifier,
    tint: Color = SaltTheme.colors.text,
    contentDescription: String? = null,
) {
    val semanticModifier = if (contentDescription == null) modifier else modifier.semantics {
        this.contentDescription = contentDescription
    }
    Canvas(modifier = semanticModifier.defaultMinSize(24.dp, 24.dp)) {
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        fun path(fill: Boolean = false, build: Path.() -> Unit) {
            val value = Path().apply(build)
            if (fill) drawPath(value, tint) else drawPath(value, tint, style = stroke)
        }
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(tint, Offset(x1.dp.toPx(), y1.dp.toPx()), Offset(x2.dp.toPx(), y2.dp.toPx()),
                strokeWidth = stroke.width, cap = StrokeCap.Round)
        }
        fun circle(x: Float, y: Float, radius: Float, fill: Boolean = false) {
            drawCircle(tint, radius.dp.toPx(), Offset(x.dp.toPx(), y.dp.toPx()),
                style = if (fill) androidx.compose.ui.graphics.drawscope.Fill else stroke)
        }
        when (icon) {
            BridgeIcon.Discover -> {
                circle(12f, 12f, 8.5f)
                path {
                    moveTo(15.5f.dp.toPx(), 8.5f.dp.toPx())
                    lineTo(10f.dp.toPx(), 14f.dp.toPx())
                    lineTo(8.5f.dp.toPx(), 18.5f.dp.toPx())
                    lineTo(14f.dp.toPx(), 15.5f.dp.toPx())
                    lineTo(18.5f.dp.toPx(), 14f.dp.toPx())
                    close()
                }
            }
            BridgeIcon.Search -> {
                circle(10f, 10f, 6f)
                line(14.5f, 14.5f, 20f, 20f)
            }
            BridgeIcon.Library -> {
                path {
                    moveTo(5f.dp.toPx(), 4f.dp.toPx())
                    lineTo(19f.dp.toPx(), 4f.dp.toPx())
                    lineTo(19f.dp.toPx(), 20f.dp.toPx())
                    lineTo(5f.dp.toPx(), 20f.dp.toPx())
                    close()
                }
                line(9f, 4f, 9f, 20f)
                line(12f, 8f, 16f, 8f)
                line(12f, 12f, 16f, 12f)
                line(12f, 16f, 15f, 16f)
            }
            BridgeIcon.Mine -> {
                circle(12f, 8f, 3.5f)
                path {
                    moveTo(4f.dp.toPx(), 20f.dp.toPx())
                    cubicTo(5f.dp.toPx(), 15f.dp.toPx(), 19f.dp.toPx(), 15f.dp.toPx(), 20f.dp.toPx(), 20f.dp.toPx())
                }
            }
            BridgeIcon.Play -> path(fill = true) {
                moveTo(8f.dp.toPx(), 5f.dp.toPx())
                lineTo(19f.dp.toPx(), 12f.dp.toPx())
                lineTo(8f.dp.toPx(), 19f.dp.toPx())
                close()
            }
            BridgeIcon.Pause -> {
                line(8f, 5f, 8f, 19f)
                line(16f, 5f, 16f, 19f)
            }
            BridgeIcon.Next -> {
                path {
                    moveTo(5f.dp.toPx(), 6f.dp.toPx())
                    lineTo(14f.dp.toPx(), 12f.dp.toPx())
                    lineTo(5f.dp.toPx(), 18f.dp.toPx())
                    close()
                }
                line(19f, 6f, 19f, 18f)
            }
            BridgeIcon.Previous -> {
                path {
                    moveTo(19f.dp.toPx(), 6f.dp.toPx())
                    lineTo(10f.dp.toPx(), 12f.dp.toPx())
                    lineTo(19f.dp.toPx(), 18f.dp.toPx())
                    close()
                }
                line(5f, 6f, 5f, 18f)
            }
            BridgeIcon.More -> {
                circle(5f, 12f, 1f, true)
                circle(12f, 12f, 1f, true)
                circle(19f, 12f, 1f, true)
            }
            BridgeIcon.Heart, BridgeIcon.HeartFilled -> path(fill = icon == BridgeIcon.HeartFilled) {
                moveTo(12f.dp.toPx(), 20f.dp.toPx())
                lineTo(5f.dp.toPx(), 13f.dp.toPx())
                cubicTo(0f.dp.toPx(), 8f.dp.toPx(), 5f.dp.toPx(), 3f.dp.toPx(), 9f.dp.toPx(), 7f.dp.toPx())
                lineTo(12f.dp.toPx(), 10f.dp.toPx())
                lineTo(15f.dp.toPx(), 7f.dp.toPx())
                cubicTo(19f.dp.toPx(), 3f.dp.toPx(), 24f.dp.toPx(), 8f.dp.toPx(), 19f.dp.toPx(), 13f.dp.toPx())
                close()
            }
            BridgeIcon.Plus -> {
                line(12f, 5f, 12f, 19f)
                line(5f, 12f, 19f, 12f)
            }
            BridgeIcon.Back -> {
                line(12f, 4f, 4f, 12f)
                line(4f, 12f, 12f, 20f)
                line(4f, 12f, 20f, 12f)
            }
            BridgeIcon.Close -> {
                line(6f, 6f, 18f, 18f)
                line(18f, 6f, 6f, 18f)
            }
            BridgeIcon.Check -> path {
                moveTo(5f.dp.toPx(), 12f.dp.toPx())
                lineTo(10f.dp.toPx(), 17f.dp.toPx())
                lineTo(19f.dp.toPx(), 7f.dp.toPx())
            }
            BridgeIcon.Music -> {
                line(15f, 5f, 15f, 16f)
                line(15f, 5f, 20f, 3f)
                line(20f, 3f, 20f, 13f)
                circle(11f, 17f, 3f)
                circle(17f, 15f, 3f)
            }
            BridgeIcon.Clock -> {
                circle(12f, 12f, 8f)
                line(12f, 7f, 12f, 12f)
                line(12f, 12f, 16f, 14f)
            }
            BridgeIcon.Queue -> {
                line(4f, 6f, 16f, 6f)
                line(4f, 12f, 13f, 12f)
                line(4f, 18f, 13f, 18f)
                path(fill = true) {
                    moveTo(17f.dp.toPx(), 10f.dp.toPx())
                    lineTo(22f.dp.toPx(), 14f.dp.toPx())
                    lineTo(17f.dp.toPx(), 18f.dp.toPx())
                    close()
                }
            }
            BridgeIcon.Rank -> {
                line(5f, 18f, 5f, 12f)
                line(12f, 18f, 12f, 6f)
                line(19f, 18f, 19f, 10f)
            }
            BridgeIcon.Download -> {
                line(12f, 4f, 12f, 15f)
                line(7f, 10f, 12f, 15f)
                line(17f, 10f, 12f, 15f)
                path {
                    moveTo(4f.dp.toPx(), 16f.dp.toPx())
                    lineTo(4f.dp.toPx(), 20f.dp.toPx())
                    lineTo(20f.dp.toPx(), 20f.dp.toPx())
                    lineTo(20f.dp.toPx(), 16f.dp.toPx())
                }
            }
            BridgeIcon.Chevron -> {
                line(8f, 5f, 14f, 12f)
                line(14f, 12f, 8f, 19f)
            }
        }
    }
}

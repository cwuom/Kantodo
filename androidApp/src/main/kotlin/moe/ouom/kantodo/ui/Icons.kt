package moe.ouom.kantodo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** 线条图标，24×24。 */
enum class Icon(internal val path: String, internal val stroke: Float = 1.8f) {
    Today("M3 18h18M6.5 18a5.5 5.5 0 0 1 11 0M12 5v3M4.6 9.6l1.9 1.6M19.4 9.6l-1.9 1.6"),
    Plan("M7.5 5.5h9a3.5 3.5 0 0 1 3.5 3.5v7.5a3.5 3.5 0 0 1-3.5 3.5h-9a3.5 3.5 0 0 1-3.5-3.5v-7.5a3.5 3.5 0 0 1 3.5-3.5zM4 10.5h16M8.5 3.5v3.5M15.5 3.5v3.5"),
    Focus("M12 5.5a7.5 7.5 0 1 1 0 15a7.5 7.5 0 1 1 0-15zM12 9v4l2.6 1.8M9.8 2.8h4.4"),
    Sleep("M20 14.2A8.2 8.2 0 0 1 9.8 4a8.2 8.2 0 1 0 10.2 10.2Z"),
    Add("M12 4v16M4 12h16", 2.2f),
    Minus("M5 12h14", 2f),
    Plus("M5 12h14M12 5v14", 2f),
    Forward("M9 5l6 7-6 7"),
    Back("M15 4 7.5 12l7.5 8", 2f),
    Lock("M7 11h10a2.5 2.5 0 0 1 2.5 2.5v4a2.5 2.5 0 0 1-2.5 2.5h-10a2.5 2.5 0 0 1-2.5-2.5v-4a2.5 2.5 0 0 1 2.5-2.5zM8 11v-3a4 4 0 0 1 8 0v3"),
    Phone("M6.6 4h2.2a1.4 1.4 0 0 1 1.35 1.02l.7 2.5a1.4 1.4 0 0 1-.42 1.42l-1.3 1.14a12 12 0 0 0 4.8 4.8l1.14-1.3a1.4 1.4 0 0 1 1.42-.42l2.5.7a1.4 1.4 0 0 1 1.02 1.35v2.2a2 2 0 0 1-2.1 2a15.8 15.8 0 0 1-13.3-13.3a2 2 0 0 1 2-2.1z"),
    Globe("M12 3.5a8.5 8.5 0 1 0 0 17 8.5 8.5 0 1 0 0-17M3.5 12h17M12 3.5c2.5 2.4 3.6 5.4 3.6 8.5s-1.1 6.1-3.6 8.5c-2.5-2.4-3.6-5.4-3.6-8.5s1.1-6.1 3.6-8.5"),
    Swap("M8 10l4-4 4 4M8 14l4 4 4-4"),
    Close("M6.5 6.5l11 11M17.5 6.5l-11 11", 2f),
    Check("M5.5 12.5l4.3 4.3L18.5 7.8", 2.2f),
    List("M9 6.5h11M9 12h11M9 17.5h11M4.4 6.5h.01M4.4 12h.01M4.4 17.5h.01", 2f),
    More("M5.5 12h.01M12 12h.01M18.5 12h.01", 3.2f),
    Search("M10.8 4.2a6.6 6.6 0 1 1 0 13.2a6.6 6.6 0 1 1 0-13.2zM15.7 15.7l4.3 4.3", 2f),
    Repeat("M5 11V9.5A3.5 3.5 0 0 1 8.5 6H18M15 3l3 3-3 3M19 13v1.5a3.5 3.5 0 0 1-3.5 3.5H6M9 21l-3-3 3-3"),
    Bell("M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15zM10 21.2h4"),
    Share("M12 15V3.8M8 7.5l4-4 4 4M6 11.5v6a2.5 2.5 0 0 0 2.5 2.5h7a2.5 2.5 0 0 0 2.5-2.5v-6"),
    Export("M12 15.2V4M8 7.8l4-4 4 4M6 11.5v6a2.5 2.5 0 0 0 2.5 2.5h7a2.5 2.5 0 0 0 2.5-2.5v-6"),
    Import("M12 3.8V15M8 11.2l4 4 4-4M6 11.5v6a2.5 2.5 0 0 0 2.5 2.5h7a2.5 2.5 0 0 0 2.5-2.5v-6"),
    Down("M5 9l7 6.5L19 9", 2f),
    Grip("M5 9.5h14M5 14.5h14", 2f),
    Flag("M6 21V4M6 4.5c4-2.4 7.4 2.2 12 0v8.8c-4.6 2.2-8-2.4-12 0"),
    Play("M8 5.4v13.2L18.6 12z", 0f),
    Pause("M7 5h3.6v14H7zM13.4 5H17v14h-3.6z", 0f),
}

@Composable
fun IconView(icon: Icon, color: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) = IconView(icon, { color }, modifier, size)

/** [color] 在绘制阶段读取，颜色变化不触发重组。 */
@Composable
fun IconView(icon: Icon, color: () -> Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val path = remember(icon) { PathParser().parsePathString(icon.path).toPath() }
    Canvas(modifier.size(size)) {
        val k = this.size.width / 24f
        scale(k, k, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            drawPath(path, color(), style = if (icon.stroke == 0f) Fill else Stroke(icon.stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

package moe.ouom.kantodo.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** 推入页面的覆盖进度，0 到 1。 */
@Stable
class PushState {
    internal val progress = Animatable(0f)
    val value: Float get() = progress.value
}

/** 从右侧推入的整页，支持预测性返回手势。下层页面用 [under] 联动。 */
@Composable
fun Push(open: Boolean, state: PushState, onBack: () -> Unit, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    val scope = rememberCoroutineScope()
    val back by rememberUpdatedState(onBack)
    val alive by remember { derivedStateOf { state.progress.value > 0f || state.progress.isRunning } }
    LaunchedEffect(open) {
        // 首帧开销较大，绘制完成后再开始动画
        if (open) repeat(2) { withFrameNanos {} }
        state.progress.animateTo(if (open) 1f else 0f, Motion.page)
    }
    if (!open && !alive) return
    PredictiveBackHandler(open) { events ->
        try {
            events.collect { state.progress.snapTo(1f - FastOutSlowInEasing.transform(it.progress) * .4f) }
            back()
        } catch (e: CancellationException) {
            scope.launch { state.progress.animateTo(1f, Motion.page) }
            throw e
        }
    }
    Box(
        modifier.fillMaxSize()
            .graphicsLayer {
                translationX = size.width * (1f - state.value)
            }
            .drawBehind {
                // 左侧边缘阴影
                if (state.value < 1f) {
                    val w = 26.dp.toPx()
                    drawRect(Brush.horizontalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = .13f)), -w, 0f), Offset(-w, 0f), Size(w + 40.dp.toPx(), size.height))
                }
            }
            .graphicsLayer {
                clip = state.value < 1f
                shape = RoundedCornerShape(topStart = CORNER, bottomStart = CORNER)
            }
            .pointerInput(Unit) {},
    ) { content() }
}

private val CORNER = 38.dp

/** 被覆盖的页面：左移并压暗，完全覆盖后停止绘制。 */
fun Modifier.under(covered: () -> Float): Modifier = graphicsLayer {
    val v = covered()
    translationX = -size.width * .25f * v
    alpha = if (v >= 1f) 0f else 1f
}.drawWithContent {
    drawContent()
    val v = covered()
    if (v > 0f) drawRect(Color.Black, alpha = .18f * v.coerceAtMost(1f))
}

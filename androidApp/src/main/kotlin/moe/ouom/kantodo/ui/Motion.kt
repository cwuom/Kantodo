package moe.ouom.kantodo.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyItemScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.layout
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.offset

/** 全局动效参数。位移和尺寸用弹簧，淡出快于淡入。 */
object Motion {
    val size: FiniteAnimationSpec<IntSize> = spring(.92f, 420f, IntSize.VisibilityThreshold)
    val offset: FiniteAnimationSpec<IntOffset> = spring(.88f, 420f, IntOffset.VisibilityThreshold)
    val appear: FiniteAnimationSpec<Float> = tween(220, 70)
    val vanish: FiniteAnimationSpec<Float> = tween(120)

    val page: FiniteAnimationSpec<Float> = spring(1f, 300f, .0008f)
}

fun LazyItemScope.flow(): Modifier = Modifier.animateItem(Motion.appear, Motion.offset, Motion.vanish)

/** 展开和收起。间距放在内容内部，收起后不留空隙。 */
@Composable
fun ColumnScope.Reveal(visible: Boolean, modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = AnimatedVisibility(
    visible, modifier,
    enter = expandVertically(Motion.size, Alignment.Top) + fadeIn(Motion.appear),
    exit = shrinkVertically(Motion.size, Alignment.Top) + fadeOut(Motion.vanish),
) { Column(content = content) }

/** 值非空时展开，收起过程中保留最后的内容。 */
@Composable
fun <T : Any> ColumnScope.RevealValue(value: T?, modifier: Modifier = Modifier, content: @Composable ColumnScope.(T) -> Unit) {
    val shown = rememberLast(value)
    Reveal(value != null, modifier) { if (shown != null) content(shown) }
}

/** 玻璃元素的显隐。图层按内容裁剪，四周预留空间以免阴影被切掉，不影响布局尺寸。 */
@Composable
fun Appear(
    visible: Boolean,
    modifier: Modifier = Modifier,
    enter: EnterTransition = fadeIn(Motion.appear) + scaleIn(spring(.75f, 420f), .88f),
    exit: ExitTransition = fadeOut(Motion.vanish) + scaleOut(tween(160), .92f),
    content: @Composable () -> Unit,
) = AnimatedVisibility(
    visible,
    modifier.layout { measurable, constraints ->
        val e = SHADOW.roundToPx() * 2
        val p = measurable.measure(constraints.offset(e, e))
        layout((p.width - e).coerceAtLeast(0), (p.height - e).coerceAtLeast(0)) { p.place(-e / 2, -e / 2) }
    },
    enter, exit,
) { Box(Modifier.padding(SHADOW)) { content() } }

private val SHADOW = 28.dp

/** 退场动画期间保留的内容。 */
@Composable
fun <T : Any> rememberLast(value: T?): T? {
    var last by remember { mutableStateOf(value) }
    if (value != null && value != last) last = value
    return value ?: last
}

/** 内容切换，尺寸平滑过渡。[forward] 决定移入方向。 */
@Composable
fun <T> Swap(
    value: T,
    modifier: Modifier = Modifier,
    align: Alignment = Alignment.TopStart,
    key: (T) -> Any? = { it },
    forward: (T, T) -> Boolean = { _, _ -> true },
    content: @Composable (T) -> Unit,
) = AnimatedContent(
    value, modifier,
    transitionSpec = {
        val d = if (forward(initialState, targetState)) 1 else -1
        (fadeIn(Motion.appear) + slideInVertically(Motion.offset) { d * (it / 3).coerceAtMost(48) }) togetherWith
            (fadeOut(Motion.vanish) + slideOutVertically(tween(120)) { -d * (it / 5).coerceAtMost(32) }) using SizeTransform(clip = false) { _, _ -> Motion.size }
    },
    contentAlignment = align,
    contentKey = key,
    label = "swap",
) { content(it) }

@Composable
fun SwapText(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Palette.Ink,
    weight: FontWeight = FontWeight.Normal,
    line: TextUnit = 1.34.em,
    align: Alignment = Alignment.TopStart,
    maxLines: Int = Int.MAX_VALUE,
    fit: Boolean = false,
) = Swap(text, modifier, align) { Text(it, size, color = color, weight = weight, line = line, maxLines = maxLines, fit = fit) }

/** 数字滚动，按位从右对齐。 */
@Composable
fun Roll(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Palette.Ink,
    weight: FontWeight = FontWeight.Normal,
    line: TextUnit = 1.34.em,
    spacing: TextUnit = TextUnit.Unspecified,
) {
    var before by remember { mutableStateOf(text) }
    val up = remember(text) { (digits(text) ?: 0) >= (digits(before) ?: 0) }
    var started by remember { mutableStateOf(false) }
    SideEffect {
        before = text
        started = true
    }
    Row(modifier.clearAndSetSemantics { contentDescription = text }.animateContentSize(Motion.size)) {
        text.forEachIndexed { i, c ->
            key(text.length - i) {
                val show = remember { Animatable(if (started) 0f else 1f) }
                LaunchedEffect(Unit) { show.animateTo(1f, Motion.appear) }
                AnimatedContent(
                    c, Modifier.graphicsLayer { alpha = show.value },
                    transitionSpec = {
                        val d = if (up) 1 else -1
                        (fadeIn(tween(200, 40)) + slideInVertically(spring(.8f, 320f, IntOffset.VisibilityThreshold)) { d * it * 2 / 3 }) togetherWith
                            (fadeOut(tween(140)) + slideOutVertically(tween(180)) { -d * it * 2 / 3 }) using SizeTransform(clip = false) { _, _ -> Motion.size }
                    },
                    contentAlignment = Alignment.BottomCenter,
                    label = "digit",
                ) { Text("$it", size, color = color, weight = weight, line = line, spacing = spacing, maxLines = 1) }
            }
        }
    }
}

private fun digits(text: String): Int? = text.filter(Char::isDigit).take(9).toIntOrNull()

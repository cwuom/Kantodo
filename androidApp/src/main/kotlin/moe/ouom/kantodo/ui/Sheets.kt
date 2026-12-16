package moe.ouom.kantodo.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.roundToInt
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import moe.ouom.kantodo.R
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.glass.Backdrop
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.glass

/** 底部弹层。切换弹层时容器不变，只替换内容并过渡高度。支持下拉关闭和返回手势。 */
@Composable
fun <T : Any> SheetHost(sheet: T?, backdrop: Backdrop, onDismiss: () -> Unit, content: @Composable (T) -> Unit) {
    val scope = rememberCoroutineScope()
    val open = sheet != null
    val shown = rememberLast(sheet)
    val dismiss by rememberUpdatedState(onDismiss)
    val enter = remember { Animatable(0f) }
    val pull = remember(scope) { Pull(scope) }
    var height by remember { mutableIntStateOf(0) }
    val alive by remember { derivedStateOf { enter.value > 0f || enter.isRunning } }
    LaunchedEffect(open) {
        if (open) {
            pull.home()
            enter.animateTo(1f, spring(.84f, 360f, .0008f))
        } else {
            enter.animateTo(0f, spring(1f, 420f, .0008f))
            pull.to(0f)
        }
    }
    if (!open && !alive) return

    PredictiveBackHandler(open) { events ->
        try {
            events.collect { pull.to(FastOutSlowInEasing.transform(it.progress) * height * .22f) }
            dismiss()
        } catch (e: CancellationException) {
            pull.home()
            throw e
        }
    }
    fun settle(v: Float) = if (pull.value > height * .3f || v > 2200f && pull.value > 0f) dismiss() else pull.home(v)
    val nested = remember(pull) {
        object : NestedScrollConnection {
            /** 嵌套滚动：列表到顶后继续下拉则拖动弹层，上推时先复位弹层。 */
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || pull.value <= 0f || available.y >= 0f) return Offset.Zero
                val take = available.y.coerceAtLeast(-pull.value)
                pull.by(take)
                return Offset(0f, take)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                pull.by(available.y)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull.value <= 0f) return Velocity.Zero
                settle(available.y)
                return available
            }
        }
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = (enter.value * (1f - .8f * pull.value / height.coerceAtLeast(1))).coerceIn(0f, 1f) }
                .background(Palette.Ink.copy(alpha = .36f))
                .clickable(null, indication = null, enabled = open, onClickLabel = str(R.string.close), onClick = onDismiss),
        )
        Box(
            Modifier
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.ime.union(WindowInsets.navigationBars))
                .padding(horizontal = 10.dp, vertical = 8.dp)
                .widthIn(max = 460.dp)
                .fillMaxWidth()
                // 用布局位置而不是图层位移，玻璃背景才能同步
                .offset { IntOffset(0, ((1f - enter.value) * (height + 120.dp.toPx()) + pull.value).roundToInt()) }
                .onSizeChanged { height = it.height }
                .nestedScroll(nested)
                .draggable(rememberDraggableState(pull::by), Orientation.Vertical, enabled = open, onDragStopped = { settle(it) })
                .glass(backdrop, 40.dp, GlassStyle.Sheet, LocalGlassEnabled.current)
                .pointerInput(Unit) {},  // 拦截点击，避免穿透到遮罩
        ) {
            if (shown != null) AnimatedContent(
                shown,
                transitionSpec = {
                    (fadeIn(tween(240, 90)) + slideInVertically(Motion.offset) { 40 }) togetherWith fadeOut(tween(110)) using SizeTransform { _, _ -> Motion.size }
                },
                contentAlignment = Alignment.TopCenter,
                label = "sheet",
            ) { content(it) }
            Box(Modifier.align(Alignment.TopCenter).padding(top = 8.dp).size(36.dp, 5.dp).background(Palette.Ink.copy(alpha = .16f), CircleShape))
        }
    }
}

/** 弹层下拉的像素，跟手时直接赋值，松手后用弹簧。 */
@Stable
private class Pull(private val scope: CoroutineScope) {
    var value by mutableFloatStateOf(0f)
        private set
    private var job: Job? = null

    fun to(v: Float) {
        job?.cancel()
        value = v
    }

    /** 上拉阻尼。 */
    fun by(dy: Float) = to((value + if (value <= 0f && dy < 0f) dy * .18f else dy).coerceAtLeast(-60f))

    fun home(velocity: Float = 0f) {
        job?.cancel()
        if (value != 0f) job = scope.launch { animate(value, 0f, velocity, spring(.78f, 380f)) { v, _ -> value = v } }
    }
}

/** 弹层布局：内容滚动，[footer] 固定在底部。内容自带滚动时关闭 [scrolls]。 */
@Composable
fun SheetBody(
    scrolls: Boolean = true,
    gap: Arrangement.Vertical = Arrangement.spacedBy(14.dp),
    footer: (@Composable ColumnScope.() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val scroll = rememberScrollState()
    Column(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .then(if (scrolls) Modifier.fadeEnd(scroll).verticalScroll(scroll) else Modifier)
                .padding(start = 20.dp, end = 20.dp, top = 26.dp, bottom = if (footer == null) 20.dp else 12.dp),
            verticalArrangement = gap,
            content = content,
        )
        if (footer != null) Column(
            Modifier.padding(start = 20.dp, end = 20.dp, bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            content = footer,
        )
    }
}

/** 下方还有内容时底部渐隐。 */
private fun Modifier.fadeEnd(scroll: ScrollState): Modifier = graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
    drawContent()
    val rest = scroll.maxValue - scroll.value
    if (rest > 0) {
        val h = 26.dp.toPx().coerceAtMost(rest.toFloat() + 6.dp.toPx())
        drawRect(Brush.verticalGradient(listOf(Color.Black, Color.Transparent), size.height - h, size.height), Offset(0f, size.height - h), Size(size.width, h), blendMode = BlendMode.DstIn)
    }
}

@Composable
fun SheetTitle(text: String, action: @Composable () -> Unit = {}) = Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
    Text(text, 24.sp, Modifier.weight(1f).semantics { heading() }, weight = FontWeight.SemiBold, maxLines = 2)
    action()
}

package moe.ouom.kantodo.ui

import androidx.annotation.StringRes
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.floor
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.ouom.kantodo.R
import moe.ouom.kantodo.text.str

enum class Tab(@param:StringRes private val name_: Int, val icon: Icon) {
    TODAY(R.string.today, Icon.Today), PLAN(R.string.tab_plan, Icon.Plan), FOCUS(R.string.tab_focus, Icon.Focus), SLEEP(R.string.tab_sleep, Icon.Sleep);

    val label: String get() = str(name_)

    /** 内容直接放在风景上，没有纸面。 */
    val bare: Boolean get() = this >= FOCUS
}

/**
 * [mix] 为起止两页之间的进度，跨页切换时不经过中间页的内容。
 */
@Stable
class TabState(initial: Tab, private val scope: CoroutineScope) {
    var pos by mutableFloatStateOf(initial.ordinal.toFloat())
        private set
    var mix by mutableFloatStateOf(1f)
        private set

    /** 镜头速度，页/秒。 */
    var speed by mutableFloatStateOf(0f)
        private set

    /** 纸面下沉的比例，先于内容变化。 */
    var sunk by mutableFloatStateOf(if (initial.bare) 1f else 0f)
        private set
    var from by mutableIntStateOf(initial.ordinal)
        private set
    var to by mutableIntStateOf(initial.ordinal)
        private set
    var tab by mutableStateOf(initial)
        private set
    var dragging by mutableStateOf(false)
        private set

    private var job: Job? = null

    val visible by derivedStateOf { if (from == to) setOf(to) else setOf(from, to) }

    fun go(target: Tab) {
        if (!dragging && target == tab) return
        val goal = target.ordinal
        // 切换被打断时从占比较大的一页继续
        val start = when (goal) {
            to -> mix
            from -> 1 - mix
            else -> if (mix >= .5f) 1 - mix else mix
        }
        from = if (goal == to) from else if (goal == from || mix >= .5f) to else from
        to = goal
        tab = target
        settle(start)
    }

    /** 拖动选中块，两端有阻尼。 */
    fun drag(position: Float) {
        val last = Tab.entries.lastIndex
        val p = when {
            position < 0 -> position * .25f
            position > last -> last + (position - last) * .25f
            else -> position
        }
        job?.cancel()
        dragging = true
        speed = 0f
        val a = floor(p).toInt().coerceIn(0, last - 1)
        pos = p
        from = a
        to = a + 1
        mix = (p - a).coerceIn(0f, 1f)
        sunk = ((p - 1.05f) / .55f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        tab = Tab.entries[if (p - a < .5f) a else a + 1]
    }

    fun release() {
        if (!dragging) return
        val goal = tab.ordinal
        val start = if (goal == to) mix else 1 - mix
        if (goal == from) from = to
        to = goal
        settle(start)
    }

    private fun settle(start: Float) {
        dragging = false
        mix = start
        job?.cancel()
        job = scope.launch {
            launch {
                animate(pos, to.toFloat(), speed, SPEC) { v, s ->
                    pos = v
                    speed = s
                }
                speed = 0f
            }
            launch {
                val down = Tab.entries[to].bare
                animate(sunk, if (down) 1f else 0f, 0f, spring(1f, if (down) 700f else 520f, .0005f)) { v, _ -> sunk = v }
            }
            animate(start, 1f, 0f, SPEC) { v, _ -> mix = v }
            from = to
        }
    }

    private companion object {
        val SPEC: FiniteAnimationSpec<Float> = spring(dampingRatio = .9f, stiffness = 240f, visibilityThreshold = .0005f)
    }
}

@Composable
fun rememberTabs(): TabState {
    val scope = rememberCoroutineScope()
    var saved by rememberSaveable { mutableStateOf(Tab.TODAY) }
    val state = remember { TabState(saved, scope) }
    LaunchedEffect(state.tab) { saved = state.tab }
    return state
}

/** 四页内容。不可见的页面保留状态但不布局，切换只改图层属性。 */
@Composable
fun Pages(state: TabState, modifier: Modifier = Modifier, page: @Composable (Tab) -> Unit) {
    // 先绘制当前页，空闲时再预热其余页面
    var ready by remember { mutableStateOf(setOf(state.tab)) }
    LaunchedEffect(Unit) {
        delay(700)
        for (t in Tab.entries) {
            ready = ready + t
            delay(120)
        }
    }
    val shown = state.visible
    Layout(
        modifier = modifier,
        content = { Tab.entries.forEach { t -> Box { if (t in ready || t.ordinal in shown) page(t) } } },
    ) { measurables, constraints ->
        val placeables = measurables.map { it.measure(constraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            val shift = 84.dp.toPx()
            placeables.forEachIndexed { i, p ->
                if (i !in state.visible) return@forEachIndexed
                p.placeWithLayer(0, 0) {
                    val entering = i == state.to
                    val m = if (state.from == state.to) 1f else state.mix.coerceIn(0f, 1f)
                    val dir = if (state.to >= state.from) 1f else -1f
                    val away = if (entering) 1 - m else m
                    translationX = (if (entering) dir else -dir) * away * shift
                    // 不使用整屏离屏图层，减少首帧开销
                    compositingStrategy = CompositingStrategy.ModulateAlpha
                    alpha = if (entering) ((m - .36f) / .54f).coerceIn(0f, 1f) else (1f - m / .36f).coerceIn(0f, 1f)
                }
            }
        }
    }
}

/** 与 [tab] 的接近程度，1 为停在该页，相隔一页为 0。 */
fun TabState.near(tab: Tab): Float = (1f - abs(pos - tab.ordinal)).coerceIn(0f, 1f)

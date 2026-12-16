package moe.ouom.kantodo.ui.stats

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import moe.ouom.kantodo.core.AppClass
import moe.ouom.kantodo.core.Attendance
import moe.ouom.kantodo.core.Count
import moe.ouom.kantodo.core.Entry
import moe.ouom.kantodo.core.Mark
import moe.ouom.kantodo.core.Nap
import moe.ouom.kantodo.core.Night
import moe.ouom.kantodo.core.Outcome
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.core.Report
import moe.ouom.kantodo.core.Rhythm
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.SleepReport
import moe.ouom.kantodo.core.SleepStats
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.core.Usage
import moe.ouom.kantodo.core.UseDay
import moe.ouom.kantodo.core.UseLimit
import moe.ouom.kantodo.core.UseReport
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.ui.Appear
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.RoundGlassButton
import moe.ouom.kantodo.ui.SegmentStyle
import moe.ouom.kantodo.ui.Segmented
import moe.ouom.kantodo.ui.Swap
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.WORLD_WIDTH
import moe.ouom.kantodo.ui.glass.Backdrop
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.backdropSource
import moe.ouom.kantodo.ui.glass.glass
import moe.ouom.kantodo.ui.glass.rememberBackdrop
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.rememberLast
import moe.ouom.kantodo.ui.weekdayShort

/** 页面数据，已按范围和时间段计算。 */
internal class Board(
    val report: Report,
    val rounds: List<Tree>,
    val sleep: SleepReport,
    val rhythm: Rhythm,
    /** 最早有记录的一天。 */
    val start: LocalDate,
    val use: UseReport,
    private val used: List<UseDay>,
    private val limit: UseLimit,
    private val kind: (String) -> AppClass,
) {
    private val parts = ConcurrentHashMap<Period, UseReport>()

    /** 只看某一天（周、月）的应用。 */
    fun useOf(p: Period): UseReport = if (p == use.period) use else parts.getOrPut(p) { Usage.report(used, p, limit, kind) }
}

/** 统计页。顶部为数据图，下方为明细，可选择内容、任务范围和时间段。 */
@Composable
fun StatsScreen(
    state: StatsState,
    tasks: List<Task>,
    marks: List<Mark>,
    trees: List<Tree>,
    nights: List<Night>,
    slept: List<SleepNight>,
    naps: List<Nap>,
    used: List<UseDay>,
    settings: Settings,
    today: LocalDate,
    sleep: SleepActions,
    use: UseActions,
    onBack: () -> Unit,
    onExcuse: (List<Entry>, Outcome) -> Unit,
    onOpen: (Task) -> Unit,
    onEdit: (Task) -> Unit,
) {
    val period = state.period(today)
    val scope = state.scope
    val need = settings.sleepNeed
    val plan = settings.sleep
    val goal = settings.need
    val limit = settings.useLimit
    val kinds = settings.kinds
    val board by produceState<Board?>(null, tasks, marks, trees, nights, slept, naps, need, plan, goal, today, period, scope, used, limit, kinds) {
        value = withContext(Dispatchers.Default) { board(tasks, marks, trees, nights, slept, naps, need, plan, goal, today, period, scope, used, limit, use.kind) }
    }
    val list = rememberLazyListState()
    val density = LocalDensity.current
    val page = rememberBackdrop()
    val status = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var head by remember { mutableIntStateOf(0) }
    val scroll = { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset else head }

    // 切换内容时先淡出再从对应方向进入
    val target = if (state.metric == Metric.ATTEND) state.section.ordinal else 9 + state.metric.ordinal
    var shown by remember { mutableIntStateOf(target) }
    val turn = remember { Animatable(1f) }
    var side by remember { mutableIntStateOf(1) }
    val pinned = status + 60.dp
    LaunchedEffect(target) {
        if (target != shown) {
            side = if (target > shown) 1 else -1
            turn.animateTo(0f, tween(110))
            shown = target
            // 已向下滚动时回到新内容的开头
            if (list.firstVisibleItemIndex > 0) try {
                list.scrollToItem(1, -with(density) { pinned.roundToPx() })
            } catch (_: CancellationException) {
                // 滚动被手势取消时仍要恢复显示，自身被取消则继续抛出
                ensureActive()
            }
        }
        turn.animateTo(1f, tween(260))
    }
    val jumps = state.jumps
    val seen = remember { intArrayOf(jumps) }
    LaunchedEffect(jumps) {
        if (jumps == seen[0]) return@LaunchedEffect
        seen[0] = jumps
        snapshotFlow { shown }.first { it == Section.RECORDS.ordinal }
        list.animateScrollToItem(1, -with(density) { pinned.roundToPx() })
    }
    val swing = Modifier.graphicsLayer {
        alpha = turn.value
        translationX = side * (1f - turn.value) * 28.dp.toPx() * if (shown == target) 1f else -1f
    }
    LaunchedEffect(Unit) { snapshotFlow { head == 0 || scroll() < head - with(density) { (status + 55.dp).toPx() } }.collect { state.uncovered = it } }

    Box(Modifier.fillMaxSize().background(Palette.Paper)) {
        LazyColumn(Modifier.fillMaxSize().backdropSource(page).background(Palette.Paper), list, contentPadding = PaddingValues(bottom = bottom + 32.dp)) {
            item(key = "scene") { Scene(state, board, settings.goal, limit, today, status, scroll, Modifier.onSizeChanged { head = it.height }) }
            val b = board ?: return@LazyColumn
            when (shown) {
                Section.VIEW.ordinal -> viewSection(b, state, settings, today, tasks, swing, onEdit, onOpen, onExcuse)
                Section.ITEMS.ordinal -> itemSection(b, state, tasks, swing, onEdit)
                Section.RECORDS.ordinal -> recordSection(b, state, tasks, today, swing, onOpen, onExcuse)
                9 + Metric.FOCUS.ordinal -> focusSection(b, state, today, swing)
                9 + Metric.NIGHT.ordinal -> sleepSection(b, state, settings, today, swing, sleep)
                9 + Metric.USE.ordinal -> useSection(b, state, settings, today, swing, use)
            }
        }
        TopShade(status) { if (head == 0) 0f else (1f - (head - scroll()) / (status.toPx() + 110.dp.toPx())).coerceIn(0f, 1f) }
        TopBar(state, page, status, scroll, onBack)
        Appear(
            state.metric == Metric.ATTEND,
            Modifier.offset { IntOffset(0, maxOf(pinned.roundToPx(), head - scroll() + 4.dp.roundToPx())) },
            enter = fadeIn(tween(220, 120)) + scaleIn(tween(260, 120), .96f), exit = fadeOut(tween(120)) + scaleOut(tween(160), .96f),
        ) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).glass(page, 22.dp, GlassStyle.Bright, LocalGlassEnabled.current, scroll)) {
                Segmented(Section.entries.map { it to it.label }, state.section, height = 44.dp, style = SegmentStyle.Glass) { state.section = it }
            }
        }
    }
}

private fun board(
    tasks: List<Task>, marks: List<Mark>, trees: List<Tree>, nights: List<Night>, slept: List<SleepNight>, naps: List<Nap>, need: Int, plan: SleepWindow?, goal: Int?, today: LocalDate, period: Period, scope: Scope,
    used: List<UseDay>, limit: UseLimit, kind: (String) -> AppClass,
): Board {
    val zone = ZoneId.systemDefault()
    val all = Attendance.entries(tasks, marks, today, zone)
    val byId = tasks.associateBy { it.id }
    val tags = if (scope is Scope.Tag) tasks.filter { scope.name in it.tags }.mapTo(HashSet()) { it.series ?: it.id } else emptySet()
    val entries = when (scope) {
        Scope.All -> all
        Scope.Must -> all.filter { it.must }
        is Scope.Tag -> all.filter { it.series in tags }
        // 单看一天多次的任务时按普通任务统计
        is Scope.Item -> all.filter { it.series == scope.series }.map { it.copy(hourly = false) }
    }
    val rounds = when (scope) {
        Scope.All -> trees
        Scope.Must -> trees.filter { byId[it.taskId]?.must == true }
        is Scope.Tag -> trees.filter { t -> byId[t.taskId]?.let { (it.series ?: it.id) in tags } == true }
        is Scope.Item -> trees.filter { t -> byId[t.taskId]?.let { (it.series ?: it.id) == scope.series } == true }
    }
    fun dayOf(t: Tree) = Instant.ofEpochMilli(t.startedAt).atZone(zone).toLocalDate()
    val start = listOfNotNull(all.lastOrNull()?.day, trees.minOfOrNull(::dayOf), nights.minOfOrNull { it.day }, slept.minOfOrNull { it.day }, used.minOfOrNull { it.day }, today).min()
    // 分类查询需要访问系统，缓存结果
    val known = HashMap<String, AppClass>()
    val kindOf = { app: String -> synchronized(known) { known.getOrPut(app) { kind(app) } } }
    // 睡眠不受任务范围影响
    val sleep = SleepStats.report(slept, period, need, all, zone, naps)
    return Board(
        Stats.report(entries, rounds, nights, period, zone), rounds.filter { dayOf(it) in period }.sortedByDescending { it.startedAt }, sleep, SleepStats.rhythm(slept, plan, goal, today, zone, naps), start,
        Usage.report(used, period, limit, kindOf), used, limit, kindOf,
    )
}

/** 滚动后顶栏的背景。 */
@Composable
private fun TopShade(status: Dp, show: Density.() -> Float) = Box(
    Modifier.fillMaxWidth().height(status + 118.dp).graphicsLayer { alpha = show() }
        .background(Brush.verticalGradient(0f to Palette.Paper, .62f to Palette.Paper.copy(alpha = .94f), 1f to Palette.Paper.copy(alpha = 0f))),
)

@Composable
private fun TopBar(state: StatsState, page: Backdrop, status: Dp, scroll: () -> Int, onBack: () -> Unit) = Row(
    Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = status + 6.dp),
    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
) {
    // 玻璃颜色分档变化，减少重组
    val dusk = animateFloatAsState(if (state.dark) 1f else 0f, tween(600), label = "dusk")
    val dark by remember { derivedStateOf { (dusk.value * 12).roundToInt() / 12f } }
    val style = GlassStyle.lerp(GlassStyle.Bright, GlassStyle.Night, dark)
    val ink = lerp(Palette.Ink, Palette.OnNight, dark)
    RoundGlassButton(Icon.Back, "返回", page, style, ink = ink, redrawOn = scroll, onClick = onBack)
    Box(Modifier.weight(1f).semantics { contentDescription = "自律统计，选择看什么"; heading() }.glass(page, 23.dp, style, LocalGlassEnabled.current, scroll)) {
        Segmented(Metric.entries.map { it to it.label }, state.metric, height = 46.dp, style = SegmentStyle.lerp(SegmentStyle.Glass, SegmentStyle.GlassNight, dark)) { state.switch(it) }
    }
    RoundGlassButton(Icon.More, "目标、指标和导出", page, style, ink = ink, redrawOn = scroll) { state.sheet = StatsSheet.MORE }
}

/** 顶部图表区：主指标、数据图和时间段。 */
@Composable
private fun Scene(state: StatsState, board: Board?, goal: Int, limit: UseLimit, today: LocalDate, status: Dp, scroll: () -> Int, modifier: Modifier) {
    val sky = rememberBackdrop()
    val haptic = LocalHapticFeedback.current
    val r = board?.report
    val peaks = remember(board, state.metric, today) { r?.let { peaks(it, state.metric, today, board.sleep.nights, board.use) }.orEmpty() }
    val index = peaks.indexOfFirst { it.period == state.picked }.takeIf { it >= 0 }
    val use = remember(board, index, peaks) { board?.let { b -> peaks.getOrNull(index ?: -1)?.let { b.useOf(it.period) } ?: b.use } }
    val live by rememberUpdatedState(peaks)
    val night = state.metric == Metric.NIGHT
    val ink by animateColorAsState(if (night) Palette.OnNight else Palette.Ink, tween(500), label = "ink")
    val soft by animateColorAsState(if (night) Palette.OnNightMuted else Palette.InkSoft, tween(500), label = "soft")
    var foot by remember { mutableIntStateOf(0) }
    var box by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Box(modifier.fillMaxWidth().clipToBounds().onPlaced { box = it }) {
        Hills(
            peaks, state.metric, index, { foot.toFloat() }, PLOT, status + 112.dp,
            Modifier.matchParentSize().graphicsLayer {
                // 视差
                translationY = scroll() * .32f
            }.backdropSource(sky),
        )
        Column(Modifier.graphicsLayer { alpha = (1f - scroll() / 190.dp.toPx()).coerceIn(0f, 1f) }) {
            Box(Modifier.height(status + 64.dp))
            Hero(state, r, board?.sleep, use, limit, peaks.getOrNull(index ?: -1), goal, today, ink, soft, sky, scroll)
            Column(
                Modifier.fillMaxWidth()
                    .pointerInput(Unit) {
                        detectTapGestures { at ->
                            val n = live.size
                            if (n == 0) return@detectTapGestures
                            val p = live[peakAt(at.x / size.width, n)].period
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                            state.picked = if (state.picked == p) null else p
                        }
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures { change, _ ->
                            change.consume()
                            val n = live.size
                            if (n == 0) return@detectHorizontalDragGestures
                            val p = live[peakAt(change.position.x / size.width, n)].period
                            if (state.picked != p) {
                                state.picked = p
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            }
                        }
                    }
                    .clearAndSetSemantics { contentDescription = peaks.filter { it.total > 0 }.joinToString("；") { "${spell(it.period, today)} ${tell(it, state.metric)}" } },
            ) {
                Box(Modifier.fillMaxWidth().height(PLOT + 22.dp)) {
                    // 参考线数值
                    val most = niceMax(peaks, state.metric)
                    if (peaks.isNotEmpty()) SwapText(unit(most, state.metric), 12.sp, Modifier.align(Alignment.TopEnd).padding(end = 24.dp, top = 4.dp), color = soft, align = Alignment.TopEnd)
                }
                Axis(peaks, index, Modifier.onPlaced { foot = box?.localPositionOf(it, Offset.Zero)?.y?.roundToInt() ?: 0 })
            }
            PeriodBar(state, board, today, sky, scroll)
            Box(Modifier.height(18.dp + CAP))
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(CAP).background(Palette.Paper, RoundedCornerShape(topStart = CAP, topEnd = CAP)))
    }
}

private val PLOT = 138.dp

private val CAP = 30.dp

private fun unit(n: Int, metric: Metric) = when (metric) {
    Metric.ATTEND -> "$n 件"
    Metric.FOCUS, Metric.NIGHT, Metric.USE -> if (n >= 60 && n % 60 == 0) "${n / 60} 小时" else "$n 分钟"
}

private fun tell(p: Peak, metric: Metric) = when (metric) {
    Metric.ATTEND -> "按时 ${p.parts[0]}，补做 ${p.parts[1]}，缺勤 ${p.parts[2]}"
    Metric.FOCUS -> Stats.span(p.total)
    Metric.NIGHT -> if (p.total == 0) "没有记录" else "睡了 ${Stats.span(p.total)}"
    Metric.USE -> if (p.total == 0) "没有记录" else "用了 ${Stats.span(p.total)}，娱乐 ${Stats.span(p.parts[2])}"
}

/** 日期区间的文字。 */
internal fun spell(p: Period, today: LocalDate): String {
    fun day(d: LocalDate) = (if (d.year == today.year) "" else "${d.year}年") + "${d.monthValue}月${d.dayOfMonth}日"
    return when {
        p.days == 1 -> if (p.from == today) "今天" else "${day(p.from)} 周${weekdayShort(p.from)}"
        p.from.year == p.to.year && p.from.month == p.to.month -> "${day(p.from)}到${p.to.dayOfMonth}日"
        else -> "${day(p.from)}到${if (p.from.year == p.to.year) "${p.to.monthValue}月${p.to.dayOfMonth}日" else day(p.to)}"
    }
}

/** 横轴日期，过密时间隔显示，选中的始终显示。 */
@Composable
private fun Axis(peaks: List<Peak>, index: Int?, modifier: Modifier) = Swap(peaks.map { it.axis }, modifier.fillMaxWidth().height(30.dp), align = Alignment.TopCenter) { names ->
    Box(Modifier.fillMaxWidth().height(30.dp)) {
        val n = names.size
        val step = if (n <= 10) 1 else (n + 4) / 5
        names.forEachIndexed { i, name ->
            val on = i == index
            // 与选中项过近的隐藏
            val show = on || i % step == 0 && (index == null || abs(i - index) * 2 >= step || step == 1)
            if (show) Text(
                name, 12.sp,
                Modifier.centerAt(peakX(i.toFloat(), n)).padding(top = 8.dp),
                color = if (on) Color.White else Palette.OnNightMuted, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, align = TextAlign.Center, maxLines = 1,
            )
        }
    }
}

/** 以画布横坐标 [x] 为中心摆放。 */
private fun Modifier.centerAt(x: Float) = layout { measurable, constraints ->
    val p = measurable.measure(Constraints())
    layout(constraints.maxWidth, p.height) { p.place((constraints.maxWidth * x / WORLD_WIDTH - p.width / 2f).roundToInt(), 0) }
}

@Composable
private fun Hero(state: StatsState, r: Report?, sleep: SleepReport?, use: UseReport?, limit: UseLimit, peak: Peak?, goal: Int, today: LocalDate, ink: Color, soft: Color, sky: Backdrop, scroll: () -> Int) = Row(
    Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp).heightIn(min = 128.dp),
) {
    val metric = state.metric
    val count = if (peak == null) r?.count else Count(peak.parts[0], peak.parts[1], peak.parts[2])
    val slept = sleep?.nights.orEmpty().filter { peak == null || it.day in peak.period }
    val (number, unit) = when (metric) {
        Metric.ATTEND -> count?.absence.let { if (it == null) "" to "" else "$it" to "%" }
        Metric.FOCUS -> (peak?.total ?: r?.focus?.minutes ?: 0).let { m -> if (m < 60) "$m" to "分钟" else if (m % 60 == 0) "${m / 60}" to "小时" else if (m < 600) "${m / 60}:${"%02d".format(m % 60)}" to "小时" else "%.1f".format(m / 60f) to "小时" }
        Metric.NIGHT -> if (slept.isEmpty()) "" to "" else (slept.sumOf { it.minutes } / slept.size).let { m -> if (m % 60 == 0) "${m / 60}" to "小时" else "${m / 60}:${"%02d".format(m % 60)}" to "小时" }
        Metric.USE -> use?.share?.percent.let { if (it == null) "" to "" else "$it" to "%" }
    }
    Column(Modifier.weight(1f)) {
        val title = when (metric) { Metric.ATTEND -> "缺勤率"; Metric.FOCUS -> "专注"; Metric.NIGHT -> if (slept.size == 1 && peak != null) "这晚睡了" else "平均每晚睡"; Metric.USE -> "娱乐占比" }
        SwapText(if (peak == null) title else "${spell(peak.period, today)} $title", 15.sp, color = soft, weight = FontWeight.Medium)
        if (r != null) {
            val hot = metric == Metric.ATTEND && (count?.absence ?: 0) > goal || metric == Metric.USE && use != null && Usage.over(use.share, limit)
            val big by animateColorAsState(if (hot) HOT else if (metric == Metric.NIGHT) Palette.OnNight else Palette.Ink, tween(400), label = "big")
            Swap(number.isEmpty(), align = Alignment.BottomStart) { none ->
                if (none) Text(if (metric == Metric.NIGHT || metric == Metric.USE && peak != null) "没有记录" else if (peak != null) "没有安排" else "还没有记录", 34.sp, Modifier.padding(vertical = 18.dp), color = ink, weight = FontWeight.SemiBold)
                else Row(verticalAlignment = Alignment.Bottom) {
                    Roll(number, 76.sp, color = big, weight = FontWeight.SemiBold, line = 1.1.em, spacing = (-2.5).sp)
                    // 单位切换动画中按底边对齐，避免基线跳动
                    SwapText(unit, if (unit == "%") 30.sp else 20.sp, Modifier.padding(start = if (unit == "%") 0.dp else 5.dp, bottom = if (unit == "%") 6.dp else 9.dp), color = big, weight = FontWeight.SemiBold, align = Alignment.BottomStart, maxLines = 1)
                }
            }
        }
        SwapText(if (r == null) "" else about(metric, r, peak, count, sleep, slept, use), 15.sp, color = soft, line = 1.4.em)
    }
    // 太阳下方的按钮：默认选择任务范围，选中日期后用于返回
    val pill = if (peak != null) "看整段" else if (metric == Metric.NIGHT || metric == Metric.USE) null else state.scope.label.let { if (it.length > 7) it.take(6) + "…" else it }
    val shown = rememberLast(pill)
    Appear(pill != null, Modifier.padding(top = 92.dp)) {
        Box(
            Modifier.press { if (peak != null) state.picked = null else state.sheet = StatsSheet.SCOPE }
                .glass(sky, 18.dp, if (metric == Metric.NIGHT) GlassStyle.Night else GlassStyle.Bright, LocalGlassEnabled.current, scroll),
        ) { Swap(shown.orEmpty(), align = Alignment.Center) { Text(it, 14.sp, Modifier.padding(horizontal = 14.dp, vertical = 8.dp), color = ink, weight = FontWeight.Medium, maxLines = 1) } }
    }
}

internal val HOT = Color(0xFFB5330F)

private fun about(metric: Metric, r: Report, peak: Peak?, count: Count?, sleep: SleepReport?, slept: List<SleepNight>, use: UseReport?): String = when (metric) {
    Metric.USE -> {
        val s = use?.share
        when {
            use == null || s == null || s.total == 0 -> if (peak != null) "这天没有记录" else "每天各个应用用了多久，画在这里"
            use.days.size == 1 -> "用了 ${Usage.span(s.total)}，娱乐 ${Usage.span(s.play)}"
            else -> "平均每天用 ${Usage.span(s.total / use.days.size)}" + if (use.overDays > 0) "，${use.overDays} 天娱乐过多" else ""
        }
    }
    Metric.ATTEND -> if (count == null || count.due == 0) (if (peak == null) "给任务定个日期，过了那天就会记进来" else "这天没有该做的事")
    else if (peak != null) "该做 ${count.due} 件，缺了 ${count.missed} 件"
    else "该做 ${count.due} 件" + when (val c = r.change) { null -> ""; 0 -> "，和前 ${r.period.days} 天一样"; else -> "，比前 ${r.period.days} 天${if (c > 0) "高" else "低"} ${abs(c)} 个点" }
    Metric.FOCUS -> if (peak != null) (if (peak.total == 0) "这天没有专注" else "种下了树") else if (r.focus.rounds == 0) "这段时间还没种过树" else "${r.focus.rounds} 轮，平均每轮 ${r.focus.average} 分钟"
    Metric.NIGHT -> {
        val zone = ZoneId.systemDefault()
        val one = slept.singleOrNull()?.takeIf { peak != null }
        val onset = sleep?.onset
        val wake = sleep?.wake
        when {
            slept.isEmpty() -> if (peak != null) "这晚没有记录" else "开了记录以后，每晚睡了多久画在这里"
            one != null -> if (one.none) "整晚手机都在用" else "${SleepStats.hm(one.asleep, zone)} 睡着，${SleepStats.hm(one.woke, zone)} 醒"
            peak != null || onset == null || wake == null -> "${slept.size} 晚的平均"
            else -> "平均 ${SleepStats.clock(onset)} 睡着，${SleepStats.clock(wake)} 醒" + (sleep.change?.takeIf { abs(it) >= 10 }?.let { "，比前 ${r.period.days} 天${if (it > 0) "多" else "少"}睡 ${Stats.span(abs(it))}" } ?: "")
        }
    }
}

/** 时间段选择：前后翻页、自定义和常用区间。 */
@Composable
private fun PeriodBar(state: StatsState, board: Board?, today: LocalDate, sky: Backdrop, scroll: () -> Int) {
    val period = state.period(today)
    val next = period.next(today, state.monthly)
    val more = board != null && period.from > board.start
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().glass(sky, 30.dp, GlassStyle.Night, LocalGlassEnabled.current, scroll).padding(6.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Arrow(Icon.Back, "前一段", more) { state.show(period.back(today, state.monthly), today, state.monthly) }
            Box(Modifier.weight(1f).press(label = "选时间段") { state.sheet = StatsSheet.PERIOD }.height(44.dp), Alignment.Center) {
                Swap(period, align = Alignment.Center, forward = { a, b -> b.from >= a.from }) { p ->
                    Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(spell(p, today), 17.sp, color = Palette.OnNight, weight = FontWeight.SemiBold, maxLines = 1)
                        IconView(Icon.Down, Palette.OnNightMuted, size = 13.dp)
                    }
                }
            }
            Arrow(Icon.Forward, "后一段", next != null) { next?.let { state.show(it, today, state.monthly) } }
        }
        val lengths = listOf(7, 30, 90)
        Segmented(lengths.map { it to "$it 天" } + (0 to "自选"), period.days.takeIf { it in lengths && !state.monthly } ?: 0, height = 38.dp, size = 14.sp, style = SegmentStyle.Scene) { n ->
            if (n == 0) state.sheet = StatsSheet.PERIOD else state.show(Period.last(n, today), today)
        }
    }
}

@Composable
private fun Arrow(icon: Icon, label: String, enabled: Boolean, onClick: () -> Unit) {
    val ink by animateColorAsState(if (enabled) Palette.OnNight else Palette.OnNight.copy(alpha = .28f), label = "ink")
    Box(Modifier.press(enabled = enabled, depth = .9f, onClick = onClick).semantics { contentDescription = label }.size(48.dp, 44.dp), Alignment.Center) { IconView(icon, ink, size = 19.dp) }
}

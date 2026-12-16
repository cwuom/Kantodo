package moe.ouom.kantodo.ui.stats

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import kotlin.math.roundToInt
import moe.ouom.kantodo.core.Attendance
import moe.ouom.kantodo.core.Count
import moe.ouom.kantodo.core.Entry
import moe.ouom.kantodo.core.Figure
import moe.ouom.kantodo.core.Mark
import moe.ouom.kantodo.core.Nap
import moe.ouom.kantodo.core.Night
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.SleepStats
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.ui.ActionRow
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Knob
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.PrimaryButton
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.SheetBody
import moe.ouom.kantodo.ui.SheetTitle
import moe.ouom.kantodo.ui.Slide
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.SwitchRow
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.add.MonthGrid
import moe.ouom.kantodo.ui.press

@Composable
fun StatsSheetView(
    kind: StatsSheet,
    state: StatsState,
    tasks: List<Task>,
    marks: List<Mark>,
    nights: List<Night>,
    slept: List<SleepNight>,
    naps: List<Nap>,
    settings: Settings,
    today: LocalDate,
    sleep: SleepActions,
    use: UseActions,
    onChange: ((Settings) -> Settings) -> Unit,
    onExport: () -> Unit,
) = when (kind) {
    StatsSheet.LIMIT -> LimitSheet(settings, onChange)
    StatsSheet.APP -> AppSheet(state.app.orEmpty(), use, settings, onChange)
    StatsSheet.ARCHIVE -> ArchiveSheet(slept, today, sleep) { state.sheet = null }
    StatsSheet.NIGHT -> NightSheet(state.night ?: today.minusDays(1), slept, nights, settings, today, sleep) { state.sheet = null }
    StatsSheet.NEED -> NeedSheet(settings, remember(slept, naps, settings.sleep, today) { SleepStats.rhythm(slept, settings.sleep, null, today, ZoneId.systemDefault(), naps) }, sleep, onChange)
    StatsSheet.PERIOD -> PeriodSheet(state, today)
    StatsSheet.SCOPE -> ScopeSheet(state, rememberEntries(tasks, marks, today), tasks)
    StatsSheet.GOAL -> GoalSheet(rememberEntries(tasks, marks, today), settings.goal, today) { g -> onChange { it.copy(goal = g) } }
    StatsSheet.FIGURES -> FigureSheet(settings.figures) { f -> onChange { it.copy(figures = f) } }
    StatsSheet.MORE -> MoreSheet(state, settings, onChange, onExport)
}

@Composable
private fun rememberEntries(tasks: List<Task>, marks: List<Mark>, today: LocalDate): List<Entry> =
    remember(tasks, marks, today) { Attendance.entries(tasks, marks, today, ZoneId.systemDefault()) }

/** 时间段选择，常用区间或在日历上选起止。 */
@Composable
private fun PeriodSheet(state: StatsState, today: LocalDate) {
    val now = state.period(today)
    var from by remember { mutableStateOf<LocalDate?>(now.from) }
    var to by remember { mutableStateOf<LocalDate?>(now.to) }
    var month by remember { mutableStateOf(YearMonth.from(now.to)) }
    val a = from
    val period = if (a == null) null else Period(a, to ?: a)
    fun go(p: Period, monthly: Boolean = false) {
        state.show(p, today, monthly)
        state.sheet = null
    }
    SheetBody(footer = {
        PrimaryButton(if (period == null) "点头一天" else "看${spell(period, today)}" + if (period.days > 1) "，${period.days} 天" else "", Modifier.fillMaxWidth(), period != null) { period?.let { go(it, state.monthly && it == now) } }
    }) {
        SheetTitle("看哪一段时间")
        val monday = today.minusDays(today.dayOfWeek.ordinal.toLong())
        val thisMonth = YearMonth.from(today)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            // 以下两项按月翻页
            val months = listOf("本月" to Period.month(thisMonth, today), "上月" to Period.month(thisMonth.minusMonths(1), today))
            (listOf(
                "近 7 天" to Period.last(7, today), "近 30 天" to Period.last(30, today), "近 90 天" to Period.last(90, today),
                "本周" to Period(monday, today), "上周" to Period(monday.minusDays(7), monday.minusDays(1)),
            ) + months + ("今年" to Period(today.withDayOfYear(1), today))).forEach { preset -> Choice(preset.first, preset.second == period, height = 38.dp) { go(preset.second, preset in months) } }
        }
        MonthGrid(month, { month = it }, to = thisMonth) { d ->
            val end = to ?: from
            val inside = from.let { it != null && end != null && d in it..end }
            val edge = d == from || d == end
            val bg by animateColorAsState(if (edge) Palette.Teal else Palette.Teal.copy(alpha = 0f), label = "bg")
            val band by animateFloatAsState(if (inside) 1f else 0f, label = "band")
            val ink by animateColorAsState(when { edge -> Color.White; d > today -> Palette.Ring; d == today -> Palette.Accent; else -> Palette.Ink }, label = "ink")
            Box(
                Modifier.fillMaxWidth().height(40.dp)
                    .drawBehind {
                        // 区间底色
                        val left = if (d == from) size.width / 2 else 0f
                        val right = if (d == end) size.width / 2 else size.width
                        if (right > left) drawRect(Palette.Teal.copy(alpha = .14f * band), Offset(left, 2.dp.toPx()), Size(right - left, size.height - 4.dp.toPx()))
                    }
                    .selectable(edge, null, indication = null, enabled = d <= today, role = Role.Button) {
                        val start = from
                        if (start == null || to != null || d < start) {
                            from = d
                            to = null
                        } else to = d
                    }
                    .semantics { contentDescription = "${d.monthValue}月${d.dayOfMonth}日" },
                Alignment.Center,
            ) {
                Box(Modifier.size(36.dp).background(bg, CircleShape), Alignment.Center) { Text("${d.dayOfMonth}", 16.sp, color = ink, weight = if (edge || d == today) FontWeight.SemiBold else FontWeight.Normal) }
            }
        }
        SwapText(if (from != null && to == null) "再点末一天，或者就看这一天" else "点头一天重新选，左右划翻月", 14.sp, color = Palette.InkMuted)
    }
}

/** 任务范围选择。 */
@Composable
private fun ScopeSheet(state: StatsState, entries: List<Entry>, tasks: List<Task>) = SheetBody(scrolls = false) {
    val tags = remember(tasks) { tasks.flatMap { it.tags }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key } }
    val items = remember(entries) { entries.groupBy { it.series }.map { (series, list) -> Triple(series, list[0].title, list.size) }.sortedByDescending { it.third } }
    fun go(s: Scope) {
        state.scope = s
        state.sheet = null
    }
    SheetTitle("看哪些事")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        (listOf(Scope.All, Scope.Must) + tags.take(12).map(Scope::Tag)).forEach { s -> Choice(s.label, s == state.scope, height = 38.dp) { go(s) } }
    }
    if (items.isNotEmpty()) Text("单看一件", 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
    LazyColumn(Modifier.weight(1f, fill = false)) {
        items(items, key = { it.first }) { (series, title, n) ->
            val on = (state.scope as? Scope.Item)?.series == series
            Row(
                Modifier.fillMaxWidth().press(depth = .98f) { go(Scope.Item(series, title)) }.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 5.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Text(title, 17.sp, Modifier.weight(1f), color = if (on) Palette.Accent else Palette.Ink, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                Text("记了 $n 次", 14.sp, color = Palette.InkMuted)
            }
        }
    }
}

/** 缺勤率目标，换算成本月剩余可缺次数。 */
@Composable
private fun GoalSheet(entries: List<Entry>, goal: Int, today: LocalDate, onGoal: (Int) -> Unit) = SheetBody {
    val period = Period.last(30, today)
    val count = remember(entries, today) { Count.of(entries.filter { it.day in period && !it.hourly }) }
    SheetTitle("缺勤率目标")
    Row(Modifier.fillMaxWidth(), Arrangement.Center) {
        Roll("$goal", 64.sp, Modifier.alignByBaseline(), weight = FontWeight.SemiBold, line = 1.1.em)
        Text("% 以内", 22.sp, Modifier.alignByBaseline().padding(start = 4.dp), color = Palette.InkSoft, weight = FontWeight.Medium)
    }
    Slide(goal, 0..50, "缺勤率目标，百分之 $goal", onChange = onGoal)
    val most = count.due * goal / 100
    SwapText(
        when {
            count.due == 0 -> "最近 30 天还没有该做的事，先定一个，以后照这个提醒。"
            count.missed <= most -> "照最近 30 天该做 ${count.due} 件算，最多能缺 $most 件。现在缺了 ${count.missed} 件，达标。"
            else -> "照最近 30 天该做 ${count.due} 件算，最多能缺 $most 件。现在缺了 ${count.missed} 件，多了 ${count.missed - most} 件。"
        },
        16.sp, color = Palette.InkSoft, line = 1.5.em,
    )
}

private val ROW = 54.dp

/** 指标的显示和排序，关闭的排在后面。 */
@Composable
private fun FigureSheet(shown: List<Figure>, onChange: (List<Figure>) -> Unit) = SheetBody {
    val haptic = LocalHapticFeedback.current
    var held by remember { mutableStateOf<Figure?>(null) }
    var lift by remember { mutableFloatStateOf(0f) }
    val order = shown + Figure.entries.filter { it !in shown }
    val live by rememberUpdatedState(shown)
    val report by rememberUpdatedState(onChange)
    fun move(f: Figure, to: Int) {
        val i = live.indexOf(f)
        if (i < 0 || to !in live.indices || to == i) return
        report(live.toMutableList().apply { add(to, removeAt(i)) })
    }
    SheetTitle("要看哪些指标")
    Box(Modifier.fillMaxWidth().height(ROW * order.size)) {
        Figure.entries.forEach { f ->
            key(f) {
                val index = order.indexOf(f)
                val on = f in shown
                val place by animateFloatAsState(index.toFloat(), spring(.82f, 420f), label = "place")
                val up by animateFloatAsState(if (held == f) 1f else 0f, spring(.7f, 500f), label = "up")
                Row(
                    Modifier.zIndex(if (held == f) 2f else up)
                        .offset { IntOffset(0, ((if (held == f) lift else place) * ROW.toPx()).roundToInt()) }
                        .graphicsLayer {
                            scaleX = 1f + .02f * up
                            scaleY = 1f + .02f * up
                        }
                        .fillMaxWidth().height(ROW)
                        .drawBehind { if (up > 0f) drawRoundRect(Palette.Card.copy(alpha = up), cornerRadius = androidx.compose.ui.geometry.CornerRadius(16.dp.toPx())) }
                        .padding(start = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        Modifier.weight(1f).height(ROW).toggleable(on, null, indication = null, role = Role.Switch) { v -> onChange(if (v) shown + f else shown - f) }
                            .semantics {
                                if (on) customActions = listOf(
                                    CustomAccessibilityAction("往前挪") { move(f, live.indexOf(f) - 1); true },
                                    CustomAccessibilityAction("往后挪") { move(f, live.indexOf(f) + 1); true },
                                )
                            },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(f.label, 17.sp, Modifier.weight(1f), color = if (on) Palette.Ink else Palette.InkMuted, maxLines = 1)
                        Knob(on, true)
                    }
                    val grip by animateFloatAsState(if (on) .55f else 0f, label = "grip")
                    Box(
                        Modifier.size(46.dp, ROW).then(
                            if (!on) Modifier else Modifier.pointerInput(f) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        lift = live.indexOf(f).toFloat()
                                        held = f
                                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    },
                                    onDragEnd = { held = null }, onDragCancel = { held = null },
                                ) { change, dy ->
                                    change.consume()
                                    lift = (lift + dy / ROW.toPx()).coerceIn(-.3f, live.size - .7f)
                                    val to = lift.roundToInt().coerceIn(live.indices)
                                    if (to != live.indexOf(f)) {
                                        haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                        move(f, to)
                                    }
                                }
                            },
                        ),
                        Alignment.Center,
                    ) { IconView(Icon.Grip, Palette.Ink.copy(alpha = grip), size = 20.dp) }
                }
            }
        }
    }
}

@Composable
private fun MoreSheet(state: StatsState, settings: Settings, onChange: ((Settings) -> Settings) -> Unit, onExport: () -> Unit) = SheetBody {
    SheetTitle("自律统计")
    Column {
        ActionRow(Icon.Flag, "缺勤率目标", "${settings.goal}% 以内") { state.sheet = StatsSheet.GOAL }
        ActionRow(Icon.List, "要看哪些指标", if (settings.figures.isEmpty()) "都收起来了" else settings.figures.take(3).joinToString("、") { it.label } + if (settings.figures.size > 3) "等 ${settings.figures.size} 项" else "") { state.sheet = StatsSheet.FIGURES }
        ActionRow(Icon.Bell, "娱乐上限", "${settings.funLimit}%" + if (settings.funWarn) "，超了提醒" else "，不提醒") { state.sheet = StatsSheet.LIMIT }
        ActionRow(Icon.Export, "导出明细", "全部记录，用 Excel 或 WPS 打开") {
            state.sheet = null
            onExport()
        }
        SwitchRow("每周小结", "周一早上发上周的情况", settings.weekly, icon = Icon.Plan) { v -> onChange { it.copy(weekly = v) } }
    }
}

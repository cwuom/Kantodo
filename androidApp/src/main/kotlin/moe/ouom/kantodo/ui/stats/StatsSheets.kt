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
import moe.ouom.kantodo.R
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
import moe.ouom.kantodo.core.listing
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.text.monthDay
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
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
        PrimaryButton(if (period == null) str(R.string.tap_first_day) else if (period.days == 1) str(R.string.view_period, spell(period, today)) else qty(R.plurals.view_period_days, period.days, spell(period, today)), Modifier.fillMaxWidth(), period != null) { period?.let { go(it, state.monthly && it == now) } }
    }) {
        SheetTitle(str(R.string.which_period))
        val monday = today.minusDays(today.dayOfWeek.ordinal.toLong())
        val thisMonth = YearMonth.from(today)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            // 以下两项按月翻页
            val months = listOf(str(R.string.this_month) to Period.month(thisMonth, today), str(R.string.last_month) to Period.month(thisMonth.minusMonths(1), today))
            (listOf(
                str(R.string.last_7_days) to Period.last(7, today), str(R.string.last_30_days) to Period.last(30, today), str(R.string.last_90_days) to Period.last(90, today),
                str(R.string.this_week_period) to Period(monday, today), str(R.string.last_week_period) to Period(monday.minusDays(7), monday.minusDays(1)),
            ) + months + (str(R.string.this_year) to Period(today.withDayOfYear(1), today))).forEach { preset -> Choice(preset.first, preset.second == period, height = 38.dp) { go(preset.second, preset in months) } }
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
                    .semantics { contentDescription = monthDay(d) },
                Alignment.Center,
            ) {
                Box(Modifier.size(36.dp).background(bg, CircleShape), Alignment.Center) { Text("${d.dayOfMonth}", 16.sp, color = ink, weight = if (edge || d == today) FontWeight.SemiBold else FontWeight.Normal) }
            }
        }
        SwapText(if (from != null && to == null) str(R.string.tap_last_day) else str(R.string.tap_again), 14.sp, color = Palette.InkMuted)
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
    SheetTitle(str(R.string.which_tasks))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        (listOf(Scope.All, Scope.Must) + tags.take(12).map(Scope::Tag)).forEach { s -> Choice(s.label, s == state.scope, height = 38.dp) { go(s) } }
    }
    if (items.isNotEmpty()) Text(str(R.string.single_task), 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
    LazyColumn(Modifier.weight(1f, fill = false)) {
        items(items, key = { it.first }) { (series, title, n) ->
            val on = (state.scope as? Scope.Item)?.series == series
            Row(
                Modifier.fillMaxWidth().press(depth = .98f) { go(Scope.Item(series, title)) }.heightIn(min = 48.dp).padding(horizontal = 4.dp, vertical = 5.dp),
                Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
            ) {
                Text(title, 17.sp, Modifier.weight(1f), color = if (on) Palette.Accent else Palette.Ink, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
                Text(qty(R.plurals.recorded_times, n), 14.sp, color = Palette.InkMuted)
            }
        }
    }
}

/** 缺勤率目标，换算成本月剩余可缺次数。 */
@Composable
private fun GoalSheet(entries: List<Entry>, goal: Int, today: LocalDate, onGoal: (Int) -> Unit) = SheetBody {
    val period = Period.last(30, today)
    val count = remember(entries, today) { Count.of(entries.filter { it.day in period && !it.hourly }) }
    SheetTitle(str(R.string.miss_goal))
    Row(Modifier.fillMaxWidth(), Arrangement.Center) {
        Roll("$goal", 64.sp, Modifier.alignByBaseline(), weight = FontWeight.SemiBold, line = 1.1.em)
        Text(str(R.string.percent_or_less), 22.sp, Modifier.alignByBaseline().padding(start = 4.dp), color = Palette.InkSoft, weight = FontWeight.Medium)
    }
    Slide(goal, 0..50, str(R.string.miss_goal_spoken, goal), onChange = onGoal)
    val most = count.due * goal / 100
    SwapText(
        when {
            count.due == 0 -> str(R.string.goal_no_data)
            count.missed <= most -> str(R.string.goal_met, count.due, most, count.missed)
            else -> str(R.string.goal_not_met, count.due, most, count.missed, count.missed - most)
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
    SheetTitle(str(R.string.which_figures))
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
                                    CustomAccessibilityAction(str(R.string.move_up)) { move(f, live.indexOf(f) - 1); true },
                                    CustomAccessibilityAction(str(R.string.move_down)) { move(f, live.indexOf(f) + 1); true },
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
    SheetTitle(str(R.string.stats_title))
    Column {
        ActionRow(Icon.Flag, str(R.string.miss_goal), str(R.string.goal_value, settings.goal)) { state.sheet = StatsSheet.GOAL }
        ActionRow(Icon.List, str(R.string.which_figures), if (settings.figures.isEmpty()) str(R.string.all_hidden) else listing(settings.figures.take(3).map { it.label }).let { if (settings.figures.size > 3) str(R.string.figures_and_more, it, settings.figures.size) else it }) { state.sheet = StatsSheet.FIGURES }
        ActionRow(Icon.Bell, str(R.string.fun_limit), if (settings.funWarn) str(R.string.fun_limit_warn, settings.funLimit) else str(R.string.fun_limit_quiet, settings.funLimit)) { state.sheet = StatsSheet.LIMIT }
        ActionRow(Icon.Export, str(R.string.export_details), str(R.string.export_details_about)) {
            state.sheet = null
            onExport()
        }
        SwitchRow(str(R.string.weekly_brief), str(R.string.weekly_brief_short), settings.weekly, icon = Icon.Plan) { v -> onChange { it.copy(weekly = v) } }
    }
}

package moe.ouom.kantodo.ui.plan

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.DragInteraction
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import kotlin.math.abs
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.DayPlan
import moe.ouom.kantodo.core.Planner
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Words
import moe.ouom.kantodo.core.WorkCalendar
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.text.chinese
import moe.ouom.kantodo.text.dayLetter
import moe.ouom.kantodo.text.dayName
import moe.ouom.kantodo.text.dayShort
import moe.ouom.kantodo.text.monthDay
import moe.ouom.kantodo.text.monthYear
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.BottomFade
import moe.ouom.kantodo.ui.DayMark
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.RevealValue
import moe.ouom.kantodo.ui.Swap
import moe.ouom.kantodo.ui.TaskActions
import moe.ouom.kantodo.ui.TaskTitle
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.WorldState
import moe.ouom.kantodo.ui.about
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.dayMark
import moe.ouom.kantodo.ui.flow
import moe.ouom.kantodo.ui.glass.Backdrop
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.glass
import moe.ouom.kantodo.ui.label
import moe.ouom.kantodo.ui.navSpace
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.segment
import moe.ouom.kantodo.ui.spanText

private const val DAYS = 7
private const val WEEKS = 26

/** 未来计划，每次显示七天，左右滑动切换。 */
@Composable
fun PlanScreen(tasks: List<Task>, sleep: SleepWindow?, now: LocalDateTime, world: WorldState, scene: Backdrop, actions: TaskActions, onAdd: (LocalDate) -> Unit) {
    val today = now.toLocalDate()
    val weeks = rememberPagerState { WEEKS }
    val week = weeks.currentPage
    val days = remember(tasks, today, week) { Planner.days(tasks, today.plusDays(week * 7L), DAYS) }
    // 每天在列表中的起始位置
    val starts = remember(days) { days.runningFold(0) { n, d -> n + 2 + d.tasks.size.coerceAtLeast(1) }.dropLast(1) }
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    var header by remember { mutableIntStateOf(0) }
    val current by remember(starts) {
        derivedStateOf {
            val first = if (!list.canScrollForward && list.canScrollBackward) Int.MAX_VALUE else list.firstVisibleItemIndex
            starts.indexOfLast { it <= first }.coerceAtLeast(0)
        }
    }
    // 列表滚不到顶时仍高亮点击的日期
    var picked by remember { mutableIntStateOf(-1) }
    val selected = picked.takeIf { it >= 0 } ?: current
    LaunchedEffect(Unit) { world.planPaper = { if (header == 0) Float.MAX_VALUE else header.toFloat() } }
    LaunchedEffect(list) { list.interactionSource.interactions.collect { if (it is DragInteraction.Start) picked = -1 } }
    LaunchedEffect(weeks) {
        snapshotFlow { weeks.currentPage }.drop(1).collect {
            picked = -1
            // 单独启动，避免滚动被手势取消时连带取消后续逻辑
            scope.launch { list.scrollToItem(0) }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.onSizeChanged { header = it.height }.padding(top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp, bottom = 18.dp)) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(50.dp), Arrangement.SpaceBetween, Alignment.Bottom) {
                Text(str(R.string.tab_plan), 40.sp, Modifier.semantics { heading() }, weight = FontWeight.SemiBold, line = 1.2.em, spacing = (-.5).sp)
                Box(Modifier.press(enabled = week > 0) { scope.launch { weeks.animateScrollToPage(0) } }.padding(bottom = 7.dp)) {
                    Swap(week, align = Alignment.BottomEnd, forward = { a, b -> b > a }) {
                        // 退场的一行保留原来的日期
                        val shown = today.plusDays(it * 7L)
                        Text(if (it == 0) monthYear(YearMonth.from(shown)) else str(R.string.plan_from, monthDay(shown)), 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
                    }
                }
            }
            HorizontalPager(
                weeks,
                Modifier.padding(start = 14.dp, end = 14.dp, top = 14.dp).fillMaxWidth().glass(scene, 32.dp, GlassStyle.Bright, LocalGlassEnabled.current).clip(RoundedCornerShape(32.dp)),
            ) { page ->
                val strip = remember(tasks, today, page) { Planner.days(tasks, today.plusDays(page * 7L), DAYS) }
                WeekStrip(strip, today, if (page == week) selected else 0) { i ->
                    picked = i
                    scope.launch { list.animateScrollToItem(starts[i]) }
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            LazyColumn(
                Modifier.fillMaxSize().clip(RoundedCornerShape(topStart = 34.dp, topEnd = 34.dp)).graphicsLayer {
                    // 随日期条淡出淡入
                    val f = weeks.currentPageOffsetFraction
                    alpha = (1f - abs(f) * 2.2f).coerceIn(0f, 1f)
                    translationX = -f * 110.dp.toPx()
                },
                state = list, contentPadding = PaddingValues(top = 12.dp, bottom = navSpace() + 10.dp),
            ) {
                days.forEach { day ->
                    val id = day.date.toEpochDay()
                    item(key = "head-$id") { DayHead(day, today, flow()) }
                    if (day.tasks.isEmpty()) item(key = "none-$id") {
                        Row(
                            flow().padding(horizontal = 16.dp).segment(true, sleep == null, rule = Dp.Unspecified).fillMaxWidth().press(depth = .98f) { onAdd(day.date) }.heightIn(min = 54.dp).padding(horizontal = 18.dp),
                            Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                        ) {
                            IconView(Icon.Add, Palette.Far, size = 17.dp)
                            Text(str(R.string.plan_empty), 16.sp, color = Palette.InkMuted)
                        }
                    }
                    // 当前时间标记
                    val next = if (day.date != today) -1 else day.tasks.indexOfFirst { t -> t.time.let { it != null && it > now.toLocalTime() } }
                    itemsIndexed(day.tasks, key = { _, t -> "${t.id}-$id-${t.time}" }) { i, t ->
                        Moment(t, i == 0, i == day.tasks.lastIndex, if (i == next) clockText(now.toLocalTime()) else null, actions, flow().padding(horizontal = 16.dp).segment(i == 0, i == day.tasks.lastIndex && sleep == null, rule = Dp.Unspecified))
                    }
                    item(key = "night-$id") { Box(flow().padding(horizontal = 16.dp)) { if (sleep != null) NightStrip(sleep) else Box(Modifier.height(1.dp)) } }
                }
            }
            BottomFade(Modifier.align(Alignment.BottomCenter))
        }
    }
}

@Composable
private fun WeekStrip(days: List<DayPlan>, today: LocalDate, selected: Int, onPick: (Int) -> Unit) {
    val pos = remember { Animatable(selected.toFloat()) }
    LaunchedEffect(selected) { pos.animateTo(selected.toFloat(), spring(.82f, 420f)) }
    Row(
        Modifier.fillMaxWidth().padding(6.dp).drawBehind {
            val cell = size.width / DAYS
            val w = cell * (1 + (abs(pos.velocity) * .03f).coerceAtMost(.5f))
            val x = (cell * (pos.value + .5f) - w / 2).coerceIn(0f, size.width - w)
            drawRoundRect(Palette.Teal, Offset(x, 0f), Size(w, size.height), CornerRadius(26.dp.toPx()))
        },
    ) { days.forEachIndexed { i, day -> DayCell(day, today, i == selected, Modifier.weight(1f)) { onPick(i) } } }
}

@Composable
private fun DayCell(day: DayPlan, today: LocalDate, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val ink by animateColorAsState(if (on) Color.White else Palette.Ink, label = "ink")
    val bar by animateColorAsState(if (on) Palette.AccentOnDark else Color(0xFF55848B), label = "bar")
    val open = day.tasks.count { !it.done }
    val mark = dayMark(day.date)
    Column(
        modifier
            .heightIn(min = 76.dp)
            .selectable(on, null, indication = null, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = clauses(dayName(day.date, today), mark?.about(), qty(R.plurals.open_count, open)) }
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(if (Words.chinese) dayLetter(day.date.dayOfWeek) else dayShort(day.date.dayOfWeek), 13.sp, color = ink)
            if (mark != null) Text(mark.label(), 11.sp, color = if (on) Palette.AccentOnDark else if (mark == DayMark.REST) Palette.Accent else Palette.InkMuted, weight = FontWeight.SemiBold)
        }
        Text("${day.date.dayOfMonth}", 20.sp, color = ink, weight = FontWeight.SemiBold)
        // 横条长度表示当天的安排量
        val w by animateDpAsState(if (open == 0) 4.dp else (6 + open * 4).coerceAtMost(26).dp, label = "load")
        val shade by animateColorAsState(if (open == 0) bar.copy(alpha = .35f) else bar, label = "shade")
        Box(Modifier.width(w).height(4.dp).background(shade, CircleShape))
    }
}

@Composable
private fun DayHead(day: DayPlan, today: LocalDate, modifier: Modifier) = Row(
    modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 8.dp), Arrangement.SpaceBetween,
) {
    Row(Modifier.alignByBaseline(), Arrangement.spacedBy(8.dp)) {
        Text(dayName(day.date, today), 20.sp, Modifier.alignByBaseline().semantics { heading() }, weight = FontWeight.SemiBold, line = 1.4.em)
        val mark = dayMark(day.date)
        if (mark != null) Text(
            WorkCalendar.holiday(day.date)?.takeIf { mark == DayMark.REST }?.let { str(R.string.holiday_named, it.name) } ?: mark.about(),
            14.sp, Modifier.alignByBaseline(), color = if (mark == DayMark.WORK) Palette.InkMuted else Palette.Accent, weight = FontWeight.Medium)
    }
    if (day.totalMinutes > 0) Text(spanText(day.totalMinutes), 14.sp, Modifier.alignByBaseline(), color = Palette.InkMuted)
}

/** 时间线上的任务，[now] 非空时在其前方标出当前时间。 */
@Composable
private fun Moment(t: Task, first: Boolean, last: Boolean, now: String?, actions: TaskActions, modifier: Modifier) = Column(
    modifier.drawBehind {
        // 连接当天任务的竖线
        val x = LINE.toPx()
        val mid = size.height - 27.dp.toPx()
        val from = if (first) mid else 0f
        val to = if (last) mid else size.height
        if (to > from) drawLine(Palette.Ink.copy(alpha = .12f), Offset(x, from), Offset(x, to), 1.5.dp.toPx())
    },
) {
    RevealValue(now) {
        Row(Modifier.fillMaxWidth().height(22.dp).padding(start = 18.dp, end = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(it, 13.sp, Modifier.width(46.dp), color = Palette.Accent, weight = FontWeight.SemiBold)
            Canvas(Modifier.fillMaxWidth().height(8.dp)) {
                val y = size.height / 2
                drawLine(Palette.Accent.copy(alpha = .5f), Offset(8.dp.toPx(), y), Offset(size.width, y), 1.5.dp.toPx(), StrokeCap.Round)
                drawCircle(Palette.Accent, 4.dp.toPx(), Offset(LINE.toPx() - 64.dp.toPx(), y))
            }
        }
    }
    Row(
        Modifier.fillMaxWidth().press(label = str(R.string.edit), depth = .98f, onLongClick = { actions.menu(t) }) { actions.open(t) }.height(54.dp).padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 没有时间的写“全天”，有的语言要分两行
        val time = t.time
        if (time != null) Text(clockText(time), 15.sp, Modifier.width(46.dp), color = Palette.InkMuted)
        else Text(str(R.string.all_day), if (chinese) 15.sp else 13.sp, Modifier.width(46.dp), color = Palette.InkMuted, line = 1.2.em, maxLines = 2)
        val dot by animateColorAsState(if (t.done) Palette.Ring else if (t.must) Palette.Accent else Palette.Far, label = "dot")
        Box(Modifier.padding(start = 4.dp).size(10.dp).background(Palette.Card, CircleShape).padding(1.dp).background(dot, CircleShape))
        Column(Modifier.weight(1f).padding(start = 13.dp)) {
            TaskTitle(t, 16, FontWeight.Normal, lines = if (t.repeat == null) 2 else 1)
            t.repeat?.let { Text(it.text, 13.sp, color = Palette.InkMuted, maxLines = 1) }
        }
        t.durationMin?.let { Text(spanText(it), 14.sp, Modifier.padding(start = 12.dp), color = Palette.InkMuted) }
    }
}

/** 圆点和竖线到卡片左侧的距离。 */
private val LINE = 73.dp

private val back = PathParser().parsePathString("M0 40 C40 28 70 36 110 30 C150 24 170 34 210 27 C250 20 290 32 342 22 V60 H0Z").toPath()
private val front = PathParser().parsePathString("M0 44 C60 34 110 42 170 37 C230 32 280 40 342 34 V60 H0Z").toPath()

/** 当天末尾的睡觉时间。 */
@Composable
private fun NightStrip(sleep: SleepWindow) = Box(Modifier.fillMaxWidth().height(50.dp).clip(RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp)).background(Color(0xFF152A36))) {
    Canvas(Modifier.fillMaxSize()) {
        val k = size.width / 342f
        scale(k, size.height / 50f, pivot = Offset.Zero) {
            drawPath(back, Color(0xFF274451))
            drawPath(front, Color(0xFF1B333F))
        }
        drawCircle(Palette.Moon, 8.dp.toPx(), Offset(size.width * .69f, 18.dp.toPx()))
    }
    Row(Modifier.fillMaxSize().padding(horizontal = 18.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(str(R.string.bed_at, clockText(sleep.bed)), 14.sp, color = Palette.OnNight, weight = FontWeight.Medium)
        Text(clockText(sleep.wake), 14.sp, color = Palette.OnNight)
    }
}

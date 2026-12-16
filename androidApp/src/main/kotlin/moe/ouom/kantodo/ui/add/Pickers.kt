package moe.ouom.kantodo.ui.add

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import kotlin.math.abs
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import moe.ouom.kantodo.core.AlertPlan
import moe.ouom.kantodo.core.Except
import moe.ouom.kantodo.core.Lead
import moe.ouom.kantodo.core.Priority
import moe.ouom.kantodo.core.Repeat
import moe.ouom.kantodo.core.RepeatUnit
import moe.ouom.kantodo.core.Shift
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.WorkCalendar
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Motion
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.RevealValue
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.Segmented
import moe.ouom.kantodo.ui.Swap
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.dayMark
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.spanText

@Composable
private fun Chips(content: @Composable () -> Unit) = FlowRow(
    Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
) { content() }

@Composable
fun DatePicker(value: LocalDate?, today: LocalDate, busy: (LocalDate) -> Int, onPick: (LocalDate?) -> Unit) {
    var month by remember { mutableStateOf(YearMonth.from(value ?: today)) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Chips {
            val weekend = today.plusDays((6L - today.dayOfWeek.value).let { if (it < 0) 6 else it })
            val monday = today.plusDays(8L - today.dayOfWeek.value)
            listOf("今天" to today, "明天" to today.plusDays(1), "后天" to today.plusDays(2), "周六" to weekend, "下周一" to monday).forEach { (name, d) ->
                Choice(name, value == d, height = 38.dp) {
                    onPick(d)
                    month = YearMonth.from(d)
                }
            }
            Choice("不定日期", value == null, height = 38.dp) { onPick(null) }
        }
        MonthGrid(month, { month = it }, from = YearMonth.from(today)) { d ->
            val on = d == value
            val past = d < today
            val mark = dayMark(d)
            val bg by animateColorAsState(if (on) Palette.Teal else Palette.Teal.copy(alpha = 0f), label = "bg")
            val ink by animateColorAsState(when { on -> Color.White; past -> Palette.Ring; d == today -> Palette.Accent; else -> Palette.Ink }, label = "ink")
            Column(
                Modifier.size(38.dp).background(bg, CircleShape)
                    .selectable(on, null, indication = null, enabled = !past, role = Role.Button) { onPick(d) }
                    .semantics { contentDescription = "${d.monthValue}月${d.dayOfMonth}日" + if (mark == "休") "，放假" else if (mark == "班") "，调休上班" else "" },
                Arrangement.Center, Alignment.CenterHorizontally,
            ) {
                Text("${d.dayOfMonth}", 16.sp, color = ink, weight = if (on || d == today) FontWeight.SemiBold else FontWeight.Normal, line = 1.1.em)
                // 有安排的日期
                Box(Modifier.size(4.dp).background(if (!past && busy(d) > 0) (if (on) Color.White else Palette.Far) else Color.Transparent, CircleShape))
            }
            if (mark != null && !past) Text(mark, 10.sp, Modifier.align(Alignment.TopEnd), color = if (mark == "休") Palette.Accent else Palette.InkMuted, weight = FontWeight.SemiBold)
        }
    }
}

/** 月历，支持左右滑动翻月。[cell] 绘制单日。 */
@Composable
internal fun MonthGrid(month: YearMonth, onMonth: (YearMonth) -> Unit, from: YearMonth? = null, to: YearMonth? = null, cell: @Composable BoxScope.(LocalDate) -> Unit) {
    val back = from == null || month > from
    val next = to == null || month < to
    val now by rememberUpdatedState(month)
    val turn by rememberUpdatedState(onMonth)
    var moved by remember { mutableFloatStateOf(0f) }
    Column(
        Modifier.pointerInput(from, to) {
            detectHorizontalDragGestures(onDragStart = { moved = 0f }, onDragEnd = {
                if (moved > 48.dp.toPx() && (from == null || now > from)) turn(now.minusMonths(1))
                else if (moved < -48.dp.toPx() && (to == null || now < to)) turn(now.plusMonths(1))
            }) { change, dx ->
                change.consume()
                moved += dx
            }
        },
        Arrangement.spacedBy(10.dp),
    ) {
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            MonthArrow(Icon.Back, "上个月", back) { onMonth(month.minusMonths(1)) }
            Swap(month, align = Alignment.Center, forward = { a, b -> b >= a }) { Text("${it.year}年${it.monthValue}月", 16.sp, weight = FontWeight.SemiBold) }
            MonthArrow(Icon.Forward, "下个月", next) { onMonth(month.plusMonths(1)) }
        }
        Column {
            Row(Modifier.fillMaxWidth()) { "一二三四五六日".forEach { Box(Modifier.weight(1f), Alignment.Center) { Text("$it", 13.sp, color = Palette.InkMuted) } } }
            AnimatedContent(
                month,
                transitionSpec = {
                    val d = if (targetState >= initialState) 1 else -1
                    (slideInHorizontally(Motion.offset) { d * it / 2 } + fadeIn(Motion.appear)) togetherWith
                        (slideOutHorizontally(Motion.offset) { -d * it / 2 } + fadeOut(Motion.vanish)) using SizeTransform { _, _ -> Motion.size }
                },
                label = "month",
            ) { m ->
                val lead = m.atDay(1).dayOfWeek.ordinal
                Column {
                    for (w in 0 until (lead + m.lengthOfMonth() + 6) / 7) Row(Modifier.fillMaxWidth()) {
                        for (c in 0..6) {
                            val n = w * 7 + c - lead + 1
                            Box(Modifier.weight(1f).height(40.dp), Alignment.Center) { if (n in 1..m.lengthOfMonth()) cell(m.atDay(n)) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MonthArrow(icon: Icon, label: String, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.press(enabled = enabled, onClick = onClick).semantics { contentDescription = label }.size(44.dp, 36.dp),
    Alignment.Center,
) { IconView(icon, if (enabled) Palette.Ink else Palette.Ring, size = 18.dp) }

@Composable
fun TimePicker(value: LocalTime?, onPick: (LocalTime?) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Chips {
        Choice("不定时间", value == null, height = 38.dp) { onPick(null) }
        listOf(8, 12, 14, 18, 20, 22).forEach { h -> Choice("$h:00", value == LocalTime.of(h, 0), height = 38.dp) { onPick(LocalTime.of(h, 0)) } }
    }
    ClockWheel(value ?: LocalTime.of(9, 0), onPick)
}

@Composable
fun ClockWheel(value: LocalTime, onPick: (LocalTime) -> Unit) = Box(Modifier.fillMaxWidth().height(WHEEL_ROW * 5), Alignment.Center) {
    Box(Modifier.fillMaxWidth().height(WHEEL_ROW).background(Palette.Teal.copy(alpha = .10f), RoundedCornerShape(14.dp)))
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        Wheel(24, value.hour, "小时", Modifier.width(96.dp)) { onPick(value.withHour(it)) }
        Text(":", 24.sp, weight = FontWeight.SemiBold)
        Wheel(60, value.minute, "分钟", Modifier.width(96.dp)) { onPick(value.withMinute(it)) }
    }
}

private val WHEEL_ROW = 36.dp

/** 循环滚轮，停止后才回调。 */
@Composable
private fun Wheel(count: Int, value: Int, label: String, modifier: Modifier, onPick: (Int) -> Unit) {
    val middle = count * 100
    val state = rememberLazyListState(middle + value)
    val row = with(LocalDensity.current) { WHEEL_ROW.toPx() }
    val haptic = LocalHapticFeedback.current
    val pick by rememberUpdatedState(onPick)
    val current by rememberUpdatedState(value)
    fun center() = state.firstVisibleItemIndex + if (state.firstVisibleItemScrollOffset > row / 2) 1 else 0
    LaunchedEffect(state) {
        snapshotFlow { center() }.distinctUntilChanged().drop(1).collect { if (state.isScrollInProgress) haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick) }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.distinctUntilChanged().drop(1).collect { if (!it && center() % count != current) pick(center() % count) }
    }
    LaunchedEffect(value) {
        // 外部改值时沿最近的方向滚动
        if (!state.isScrollInProgress && center() % count != value) {
            val d = Math.floorMod(value - center() % count + count / 2, count) - count / 2
            state.animateScrollToItem(center() + d)
        }
    }
    LazyColumn(
        modifier.height(WHEEL_ROW * 5).semantics { contentDescription = "$label $value" },
        state = state,
        contentPadding = PaddingValues(vertical = WHEEL_ROW * 2),
        flingBehavior = rememberSnapFlingBehavior(state),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        items(count * 200) { i ->
            Box(
                Modifier.fillMaxWidth().height(WHEEL_ROW).graphicsLayer {
                    val d = i - state.firstVisibleItemIndex - state.firstVisibleItemScrollOffset / row
                    alpha = (1f - abs(d) * .36f).coerceIn(.08f, 1f)
                    rotationX = -d * 18f
                    val s = 1f - abs(d) * .06f
                    scaleX = s
                    scaleY = s
                },
                Alignment.Center,
            ) { Text("%02d".format(i % count), 24.sp, weight = FontWeight.Medium) }
        }
    }
}

@Composable
fun RepeatPicker(value: Repeat?, start: LocalDate, onPick: (Repeat?) -> Unit) = Column {
    val plain = value?.copy(until = null)
    fun set(r: Repeat?) = onPick(r?.copy(until = value?.until))
    // 顺延会改变实际日期，选项仍按规则日期显示
    val monthDay = value?.monthDays?.singleOrNull()?.takeIf { it > 0 } ?: start.dayOfMonth
    val monthly = Repeat(RepeatUnit.MONTH, monthDays = setOf(monthDay))
    val weekly = Repeat(RepeatUnit.WEEK, weekdays = setOf(value?.weekdays?.singleOrNull() ?: start.dayOfWeek))
    val presets = listOf(
        "每天" to Repeat(RepeatUnit.DAY), "工作日" to Repeat.WORKING, "休息日" to Repeat.RESTING,
        weekly.text to weekly, monthly.text to monthly, "每年" to Repeat(RepeatUnit.YEAR),
    )
    Chips {
        Choice("不重复", value == null, height = 38.dp) { onPick(null) }
        // 带排除的每周、每月仍算选中该项，“每天”排除休息日等同“工作日”
        val bare = plain?.takeIf { it.shiftable || it.except == Except.HOLIDAY }?.copy(except = Except.NONE, shift = Shift.SKIP)
        presets.forEach { (name, r) -> Choice(name, plain == r || bare == r, height = 38.dp) { set(r) } }
    }
    val unit = value?.unit ?: RepeatUnit.DAY
    val every = value?.every ?: 1
    // 切换单位时清除星期和日期，保留排除项
    fun custom(u: RepeatUnit, n: Int) = set(
        (if (value != null && value.unit == u) value.copy(every = n) else if (value == null || u == RepeatUnit.YEAR) Repeat(u, n) else Repeat(u, n, except = value.except, shift = value.shift)).let { if (it.unit == RepeatUnit.MONTH || it.unit == RepeatUnit.WEEK) it.anchoredTo(start) else it },
    )
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text("每", 16.sp)
        Stepper(every, 1..99) { custom(unit, it) }
        Segmented(listOf(RepeatUnit.HOUR to "时", RepeatUnit.DAY to "天", RepeatUnit.WEEK to "周", RepeatUnit.MONTH to "月", RepeatUnit.YEAR to "年"), value?.unit, Modifier.weight(1f)) { custom(it, every) }
    }
    RevealValue(value?.takeIf { it.unit == RepeatUnit.WEEK }) { v ->
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.SpaceBetween) {
            DayOfWeek.entries.forEach { d ->
                val on = d in v.weekdays
                val bg by animateColorAsState(if (on) Palette.Teal else Palette.Teal.copy(alpha = .11f), label = "bg")
                val ink by animateColorAsState(if (on) Color.White else Palette.Ink, label = "ink")
                Box(
                    Modifier.size(40.dp).background(bg, CircleShape)
                        .selectable(on, null, indication = null, role = Role.Checkbox) {
                            val next = if (on) v.weekdays - d else v.weekdays + d
                            if (next.isNotEmpty()) onPick(v.copy(weekdays = next))
                        }.semantics { contentDescription = "周${"一二三四五六日"[d.ordinal]}" },
                    Alignment.Center,
                ) { Text("${"一二三四五六日"[d.ordinal]}", 15.sp, color = ink, weight = FontWeight.Medium) }
            }
        }
    }
    RevealValue(value?.takeIf { it.unit == RepeatUnit.MONTH }) { v ->
        Box(Modifier.padding(top = 12.dp)) {
            Chips {
                val last = v.monthDays == setOf(-1)
                Choice("${monthDay}号", !last && v.nth == null, height = 38.dp) { onPick(v.copy(monthDays = setOf(monthDay), nth = null)) }
                Choice("最后一天", last, height = 38.dp) { onPick(v.copy(monthDays = setOf(-1), nth = null)) }
            }
        }
    }
    RevealValue(value?.takeIf { it.unit != RepeatUnit.YEAR }) { v -> Exclude(v, start, onPick) }
    RevealValue(value?.takeIf { !it.intraday }) { v ->
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text("做到", 16.sp)
            val ends = listOf(null to "一直", start.plusMonths(1) to "1个月", start.plusMonths(3) to "3个月", start.plusMonths(6) to "半年", start.plusYears(1) to "一年")
            val own = v.until?.takeIf { d -> ends.none { it.first == d } }
            Segmented(if (own == null) ends else ends.take(3) + (own to "${own.monthValue}/${own.dayOfMonth}"), v.until, Modifier.weight(1f)) { onPick(v.copy(until = it)) }
        }
    }
}

/** 排除的日子及处理方式。 */
@Composable
private fun Exclude(value: Repeat, start: LocalDate, onPick: (Repeat?) -> Unit) = Column {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        Text("排除", 16.sp)
        Segmented(listOf(Except.NONE to "无", Except.WORKDAY to "工作日", Except.REST to "休息日", Except.HOLIDAY to "节假日"), value.except, Modifier.weight(1f)) {
            // 每月一次的跳过会漏掉整月，默认顺延
            onPick(value.copy(except = it, shift = if (it == Except.NONE) Shift.SKIP else if (value.except == Except.NONE && value.unit == RepeatUnit.MONTH) Shift.LATER else value.shift))
        }
    }
    RevealValue(value.takeIf { it.except != Except.NONE && it.shiftable }) { v ->
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
            Text("碰上", 16.sp)
            Segmented(listOf(Shift.SKIP to "跳过", Shift.LATER to "顺延", Shift.EARLIER to "提前"), v.shift, Modifier.weight(1f)) { onPick(v.copy(shift = it)) }
        }
    }
    RevealValue(value.takeIf { it.except != Except.NONE }) { v ->
        val rare = remember(v, start) { v.rare(start) }
        val beyond = remember(v, start) { if (rare) null else v.preview(start.atStartOfDay(), 4).last().year.takeIf { it > WorkCalendar.lastYear } }
        SwapText(
            if (rare) "这样几乎轮不到。换一种排除" + if (v.shiftable) "，或者选顺延。" else "。"
            else (if (v.except == Except.HOLIDAY) "只排除法定假期，普通周末照常。" else "按国务院放假安排，调休上班的周末算工作日。") +
                if (beyond != null) "$beyond 年的还没公布，先按法定节日当天算。" else "",
            14.sp, Modifier.padding(top = 8.dp), color = if (rare) Palette.Accent else Palette.InkSoft, weight = if (rare) FontWeight.Medium else FontWeight.Normal, line = 1.45.em,
        )
    }
}

@Composable
fun Stepper(value: Int, range: IntRange, onChange: (Int) -> Unit) = Row(
    Modifier.height(40.dp).background(Palette.Teal.copy(alpha = .11f), CircleShape),
    verticalAlignment = Alignment.CenterVertically,
) {
    Box(Modifier.press(enabled = value > range.first) { onChange(value - 1) }.semantics { contentDescription = "减少" }.size(40.dp), Alignment.Center) { IconView(Icon.Minus, Palette.Ink, size = 18.dp) }
    Box(Modifier.width(26.dp), Alignment.Center) { Roll("$value", 17.sp, weight = FontWeight.SemiBold) }
    Box(Modifier.press(enabled = value < range.last) { onChange(value + 1) }.semantics { contentDescription = "增加" }.size(40.dp), Alignment.Center) { IconView(Icon.Plus, Palette.Ink, size = 18.dp) }
}

@Composable
fun AlertPicker(task: Task, onPick: (List<Int>?) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val auto = AlertPlan.autoLeads(task)
    val now = task.alerts
    Chips {
        Choice("自动", now == null, height = 38.dp) { onPick(null) }
        Choice("不用提前", now != null && now.isEmpty(), height = 38.dp) { onPick(emptyList()) }
        val leads = if (task.time == null) listOf(Lead.EVENING, 2880, 4320, 10080) else listOf(5, 10, 15, 30, 60, 120, 1440, Lead.EVENING)
        (leads + now.orEmpty()).distinct().sortedBy(Lead::weight).forEach { lead ->
            val on = now != null && lead in now
            Choice(if (lead == Lead.EVENING) "前一天 20:00" else Lead.span(lead), on, height = 38.dp) {
                val next = if (on) now.orEmpty() - lead else now.orEmpty() + lead
                onPick(next.sortedByDescending(Lead::weight))
            }
        }
    }
    SwapText(
        when {
            now == null && auto.isEmpty() -> "自动：这类事到点提醒就够了。"
            now == null -> "自动：看内容决定，这件事${auto.joinToString("和") { Lead.text(it) }}先说一声。"
            now.isEmpty() -> "只在到点时提醒。"
            else -> "提前这么久先说一声，可以多选。到点时还会再提醒。"
        },
        14.sp, color = Palette.InkSoft, line = 1.5.em,
    )
}

@Composable
fun DurationPicker(value: Int?, onPick: (Int?) -> Unit) = Chips {
    Choice("不定", value == null, height = 40.dp) { onPick(null) }
    (listOf(10, 15, 25, 30, 45, 60, 90, 120, 180) + listOfNotNull(value)).distinct().sorted().forEach { m -> Choice(spanText(m), value == m, height = 40.dp) { onPick(m) } }
}

@Composable
fun PriorityPicker(value: Priority, onPick: (Priority) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    listOf(Priority.NONE to "无", Priority.LOW to "低", Priority.MEDIUM to "中", Priority.HIGH to "高").forEach { (p, name) -> Choice(name, value == p, Modifier.weight(1f)) { onPick(p) } }
}

@Composable
fun TagPicker(value: List<String>, known: List<String>, onPick: (List<String>) -> Unit) = Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
    val input = rememberSaveable(saver = TextFieldState.Saver) { TextFieldState() }
    Chips {
        (value + known).distinct().take(24).forEach { tag ->
            val on = tag in value
            Choice(tag, on, height = 38.dp) { onPick(if (on) value - tag else value + tag) }
        }
    }
    Field(input, "新标签", Modifier, ImeAction.Done) {
        val tag = input.text.toString().trim().removePrefix("#").replace(Regex("\\s+"), "_")
        if (tag.isNotEmpty() && tag !in value) onPick(value + tag)
        input.clearText()
    }
}

/** 预览接下来的几次。 */
fun upcomingText(rule: Repeat, start: LocalDateTime): String {
    val all = rule.preview(start, 4)
    val text = if (rule.intraday) all.joinToString("、") { "%02d:%02d".format(it.hour, it.minute) }
    else all.joinToString("、") { "${it.monthValue}/${it.dayOfMonth} 周${"一二三四五六日"[it.dayOfWeek.ordinal]}" + if (rule.except == Except.REST && WorkCalendar.makeup(it.toLocalDate())) "（调休）" else "" }
    return if (all.size < 4) "只剩 ${all.size} 次：$text" else text
}

fun holidayText(rule: Repeat, start: LocalDate): String? = rule.holidayAhead(start)?.let { h ->
    fun day(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth}"
    val span = if (h.from == h.to) day(h.from) else "${day(h.from)} 到 ${day(h.to)}"
    "${h.name} $span 放假，" + when { !rule.shiftable || rule.shift == Shift.SKIP -> "跳过。"; rule.shift == Shift.LATER -> "碰上就顺延。"; else -> "碰上就提前。" }
}

package moe.ouom.kantodo.ui.stats

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import moe.ouom.kantodo.core.Attendance
import moe.ouom.kantodo.core.Count
import moe.ouom.kantodo.core.DayPart
import moe.ouom.kantodo.core.Entry
import moe.ouom.kantodo.core.Figure
import moe.ouom.kantodo.core.Fix
import moe.ouom.kantodo.core.ItemStat
import moe.ouom.kantodo.core.Outcome
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.core.Report
import moe.ouom.kantodo.core.Slot
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.Reveal
import moe.ouom.kantodo.ui.RevealValue
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.card
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.flow
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.segment

internal val SIDE = 16.dp

private fun Task.isOf(series: String) = !done && (this.series ?: id) == series

@Composable
internal fun Head(title: String, modifier: Modifier = Modifier, top: Dp = 34.dp, action: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = top, bottom = 6.dp).heightIn(min = 36.dp), Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    Text(title, 20.sp, Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
    action()
}

@Composable
internal fun Link(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) = Row(
    modifier.press(onClick = onClick).heightIn(min = 40.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically,
) {
    Text(text, 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold)
    IconView(Icon.Forward, Palette.Accent, size = 12.dp)
}

@Composable
internal fun Sheet(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) = Column(modifier.padding(horizontal = SIDE).fillMaxWidth().card().padding(horizontal = 20.dp, vertical = 20.dp), content = content)

@Composable
internal fun Line() = Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.Ink.copy(alpha = .07f)))

internal fun LazyListScope.viewSection(
    b: Board, state: StatsState, settings: Settings, today: LocalDate, tasks: List<Task>, swing: Modifier,
    onEdit: (Task) -> Unit, onOpen: (Task) -> Unit, onExcuse: (List<Entry>, Outcome) -> Unit,
) {
    val r = b.report
    item(key = "view-tabs") { Box(Modifier.height(64.dp)) }
    item(key = "view-day") {
        Column(swing) {
            RevealValue(state.picked) { p -> PickedDay(p, r.entries.filter { it.day in p }, today, tasks, onOpen, onExcuse) }
            Makeup(r.count) { state.look(it) }
        }
    }
    val tips = if (r.period.to == today) Stats.advice(r) else emptyList()
    if (tips.isNotEmpty()) item(key = "view-tips") {
        Column(flow().then(swing)) {
            Head("该改什么")
            Sheet {
                tips.forEachIndexed { i, tip ->
                    if (i > 0) Line()
                    Column(Modifier.padding(top = if (i > 0) 12.dp else 2.dp, bottom = if (i < tips.lastIndex) 6.dp else 0.dp)) {
                        Text(tip.text, 16.sp, line = 1.5.em)
                        val fix = tip.fix
                        val task = (fix as? Fix.Edit)?.let { f -> tasks.find { it.isOf(f.series) } }
                        if (task != null) Link("现在就改") { onEdit(task) }
                        else if (fix != null && fix !is Fix.Edit) Link(if (fix == Fix.Nights) "看是哪几晚" else "看是哪些") { state.follow(fix) }
                        else Box(Modifier.height(6.dp))
                    }
                }
            }
        }
    }
    item(key = "view-figures") {
        Column(flow().then(swing)) {
            Head("各项指标") { Box(Modifier.press { state.sheet = StatsSheet.FIGURES }.height(40.dp).padding(start = 12.dp, end = 4.dp), Alignment.Center) { Text("调整", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) } }
            Figures(settings.figures.map { figure(it, r, state) })
        }
    }
    if (r.slots.sumOf { it.count.missed } > 0) item(key = "view-slots") {
        Column(flow().then(swing)) {
            Head("什么时候容易缺")
            Sheet { SlotGrid(r.slots) { d, p -> state.look(Kind.MISSED, d to p) } }
        }
    }
    item(key = "view-how") { How(flow().then(swing)) }
}

/** 选中日期的任务。 */
@Composable
private fun PickedDay(p: Period, list: List<Entry>, today: LocalDate, tasks: List<Task>, onOpen: (Task) -> Unit, onExcuse: (List<Entry>, Outcome) -> Unit) = Column(Modifier.padding(bottom = 12.dp)) {
    val can = list.filter { Attendance.canLeave(it, today) && !it.open }
    Head(spell(p, today), Modifier.padding(bottom = 4.dp), top = 4.dp) {
        if (can.size > 1) Box(Modifier.press { onExcuse(can, Outcome.LEAVE) }.height(40.dp).padding(start = 12.dp, end = 4.dp), Alignment.Center) { Text("缺的都算请假", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
    }
    Column(Modifier.padding(horizontal = SIDE).fillMaxWidth().card()) {
        if (list.isEmpty()) Text("这天没有记录。", 16.sp, Modifier.padding(18.dp), color = Palette.InkSoft)
        list.take(20).forEachIndexed { i, e ->
            key(e.id) { RecordRow(e, today, p.days > 1, Modifier.segment(i == 0, i == minOf(list.size, 20) - 1, Color.Transparent), onExcuse) { tasks.find { it.id == e.taskId }?.let(onOpen) } }
        }
    }
}

/** 结果分布，点击数字查看明细。 */
@Composable
private fun Makeup(c: Count, onLook: (Kind) -> Unit) = Column(Modifier.padding(horizontal = SIDE).fillMaxWidth().card().padding(horizontal = 18.dp, vertical = 16.dp)) {
    Share(listOf(c.onTime to Ink.OnTime, c.late to Ink.Late, c.missed to Ink.Missed))
    Row(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        listOf(Triple(Kind.ON_TIME, c.onTime, Ink.OnTime), Triple(Kind.LATE, c.late, Ink.Late), Triple(Kind.MISSED, c.missed, Ink.Missed), Triple(Kind.LEAVE, c.leave, Ink.Leave)).forEach { (kind, n, color) ->
            Column(Modifier.weight(1f).press(label = "看是哪些", depth = .95f) { onLook(kind) }.padding(vertical = 4.dp).semantics(mergeDescendants = true) {}) {
                Roll("$n", 26.sp, weight = FontWeight.SemiBold, line = 1.25.em)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).background(color, RoundedCornerShape(3.dp)))
                    Text(kind.label, 14.sp, color = Palette.InkSoft)
                }
            }
        }
    }
}

/** 按比例分段的横条，比例变化有过渡。 */
@Composable
internal fun Share(parts: List<Pair<Int, Color>>) {
    val all = parts.sumOf { it.first }.coerceAtLeast(1).toFloat()
    val sizes = parts.map { (n, _) -> animateFloatAsState(n / all, spring(.9f, 180f), label = "share") }
    Canvas(Modifier.fillMaxWidth().height(12.dp).clearAndSetSemantics {}) {
        drawRoundRect(Palette.Ink.copy(alpha = .06f), cornerRadius = CornerRadius(size.height / 2))
        var x = 0f
        val gap = 2.dp.toPx()
        parts.forEachIndexed { i, (_, color) ->
            val w = size.width * sizes[i].value
            if (w > gap + 1f) drawRoundRect(color, Offset(x, 0f), Size(w - gap, size.height), CornerRadius(minOf(size.height, w) / 2))
            x += w
        }
    }
}

internal class Cell(val name: String, val value: String, val note: String, val about: String = "", val action: String = "", val onAction: () -> Unit = {})

private fun percent(part: Int, all: Int) = Count.percent(part, all)?.let { "$it%" } ?: "暂无"

private fun figure(f: Figure, r: Report, state: StatsState): Cell = when (f) {
    Figure.PUNCTUAL -> Cell(f.label, percent(r.punctual, r.timed), if (r.timed == 0) "没有定了几点的事" else "${r.timed} 件里准点 ${r.punctual} 件", f.about, "看拖过点的") { state.look(Kind.TARDY) }
    Figure.MUST -> Cell(f.label, percent(r.must.done, r.must.due), if (r.must.due == 0) "没有设过必做" else "${r.must.due} 件里做完 ${r.must.done} 件", f.about, "整页只看必做") { state.scope = Scope.Must }
    Figure.FULL -> Cell(f.label, "${r.fullDays} 天", "最长 ${r.bestFullDays} 天", f.about)
    Figure.DELAY -> Cell(f.label, r.delay?.let(Stats::span) ?: if (r.timed == 0) "暂无" else "没有", "没准点的那些", f.about, "看是哪些") { state.look(Kind.TARDY) }
    Figure.FOCUS -> Cell(f.label, Stats.span(r.focus.minutes), if (r.focus.rounds == 0) "还没种过树" else "${r.focus.rounds} 轮，最长 ${r.focus.longest} 分钟", f.about, "看每天专注多久") { state.switch(Metric.FOCUS) }
    Figure.NIGHTS -> Cell(f.label, if (r.nights.isEmpty()) "暂无" else "${r.nights.sumOf { it.locks }} 次", if (r.nights.isEmpty()) "设好睡觉时间后开始记" else "${r.nights.size} 晚里有 ${r.nights.count { it.locks > 0 }} 晚", f.about, "看是哪几晚") { state.switch(Metric.NIGHT) }
    Figure.MOVED -> Cell(f.label, "${r.count.moved} 次", "提前往后挪的", f.about, "看是哪些") { state.look(Kind.MOVED) }
    Figure.LEAVE -> Cell(f.label, "${r.count.leave} 次", "不算缺勤", f.about, "看是哪些") { state.look(Kind.LEAVE) }
}

/** 指标卡片，点击展开说明。 */
@Composable
internal fun Figures(cells: List<Cell>) {
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    Column(Modifier.padding(horizontal = SIDE).fillMaxWidth().card().padding(horizontal = 20.dp, vertical = 6.dp)) {
        if (cells.isEmpty()) Text("都收起来了。点“调整”挑几项。", 15.sp, Modifier.padding(vertical = 12.dp), color = Palette.InkSoft)
        cells.chunked(2).forEachIndexed { i, pair ->
            if (i > 0) Line()
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(16.dp)) {
                pair.forEach { c -> CellView(c, c.name == open) { open = if (open == c.name || c.about.isEmpty()) null else c.name } }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
            RevealValue(pair.find { it.name == open }) { c ->
                Column(Modifier.fillMaxWidth().padding(bottom = 10.dp).background(Palette.Teal.copy(alpha = .07f), RoundedCornerShape(16.dp)).padding(start = 14.dp, end = 14.dp, top = 11.dp, bottom = if (c.action.isEmpty()) 11.dp else 3.dp)) {
                    Text(c.about, 14.sp, color = Palette.InkSoft, line = 1.55.em)
                    if (c.action.isNotEmpty()) Link(c.action, onClick = c.onAction)
                }
            }
        }
    }
}

@Composable
private fun RowScope.CellView(c: Cell, on: Boolean, onClick: () -> Unit) {
    val ink by animateColorAsState(if (on) Palette.Accent else Palette.InkSoft, label = "name")
    Column(Modifier.weight(1f).press(enabled = c.about.isNotEmpty(), label = "怎么算的", depth = .97f, onClick = onClick).padding(vertical = 16.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(3.dp)) {
        Text(c.name, 13.sp, color = ink)
        SwapText(c.value, 22.sp, weight = FontWeight.Medium, maxLines = 1)
        Text(c.note, 13.sp, color = Palette.InkMuted, maxLines = 1, fit = true)
    }
}

private val Wash = Color(0xFFF8E8DA)

/** 星期 × 时段的缺勤热力图，点击查看明细。 */
@Composable
private fun SlotGrid(slots: List<Slot>, onLook: (DayOfWeek, DayPart) -> Unit) {
    val map = slots.associateBy { it.day to it.part }
    var on by remember { mutableStateOf<Pair<DayOfWeek, DayPart>?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            Box(Modifier.width(34.dp))
            DayOfWeek.entries.forEach { d -> Text("一二三四五六日"[d.ordinal].toString(), 13.sp, Modifier.weight(1f), color = Palette.InkMuted, align = TextAlign.Center) }
        }
        DayPart.entries.forEach { p ->
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
                Text(p.label, 13.sp, Modifier.width(30.dp), color = Palette.InkMuted)
                DayOfWeek.entries.forEach { d ->
                    val c = map[d to p]?.count
                    val rate = if (c == null) 0f else c.missed.toFloat() / c.due
                    val bg by animateColorAsState(if (c == null) Palette.Ink.copy(alpha = .035f) else if (c.missed == 0) Palette.Teal.copy(alpha = .11f) else lerp(Wash, Ink.Missed, .10f + rate * .90f), spring(1f, 200f), label = "slot")
                    val ring by animateFloatAsState(if (on == d to p) 1f else 0f, label = "ring")
                    Box(
                        Modifier.weight(1f).height(38.dp).then(if (c == null) Modifier else Modifier.press(depth = .9f) { on = if (on == d to p) null else d to p })
                            .background(bg, RoundedCornerShape(10.dp)).border(2.dp, Palette.Ink.copy(alpha = ring), RoundedCornerShape(10.dp))
                            .clearAndSetSemantics { if (c != null) contentDescription = "周${"一二三四五六日"[d.ordinal]}${p.label}，${c.due} 次里缺 ${c.missed} 次" },
                        Alignment.Center,
                    ) { if (c != null) Text("${c.missed}/${c.due}", 13.sp, color = if (rate > .5f) Color.White else Palette.Ink, weight = if (c.missed > 0) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, fit = true) }
                }
            }
        }
        val sel = on?.let { map[it] }
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            SwapText(if (sel == null) "缺勤 / 该做，只算定了几点的事" else "周${"一二三四五六日"[sel.day.ordinal]}${sel.part.label}，${sel.count.due} 次里缺了 ${sel.count.missed} 次", 14.sp, color = Palette.InkMuted)
            if (sel != null && sel.count.missed > 0) Link("看是哪些") { onLook(sel.day, sel.part) }
        }
    }
}

@Composable
private fun How(modifier: Modifier) = Column(modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp)) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.press(depth = .98f) { open = !open }.heightIn(min = 44.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        val turn by animateFloatAsState(if (open) 180f else 0f, spring(.8f, 400f), label = "turn")
        Text("缺勤率怎么算", 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
        IconView(Icon.Down, Palette.InkMuted, Modifier.graphicsLayer { rotationZ = turn }, 13.dp)
    }
    Reveal(open) {
        Text(
            "缺勤率 = 没做的 ÷ 该做的。该做的是有日期的事，过完当天才算，今天没做的要到明天才记缺勤。\n" +
                "隔天才做完算补做。跳过算请假，提前改日期算改期，这两种不进缺勤率。过期以后再改日期，原来那天仍然算缺勤。\n" +
                "忘了点完成，${Attendance.MADE_UP_DAYS} 天内可以补签；病了、有事，${Attendance.LEAVE_DAYS} 天内可以算请假。\n" +
                "一天要做好几次的事（比如每两小时喝水）只在“每件事”里单独列，不进总数。没日期的事不算。",
            14.sp, Modifier.padding(bottom = 8.dp), color = Palette.InkSoft, line = 1.6.em,
        )
    }
}

private val NUM = 44.dp
private val widths = mapOf(Sort.DUE to NUM, Sort.MISSED to NUM, Sort.RATE to 58.dp, Sort.STREAK to NUM)

internal fun LazyListScope.itemSection(b: Board, state: StatsState, tasks: List<Task>, swing: Modifier, onEdit: (Task) -> Unit) {
    item(key = "item-tabs") { Box(Modifier.height(60.dp)) }
    val list = b.report.items.let { all ->
        val by: Comparator<ItemStat> = when (state.sort) {
            Sort.NAME -> compareBy(java.text.Collator.getInstance(java.util.Locale.CHINA)) { it.title }
            Sort.DUE -> compareBy { it.count.due }
            Sort.MISSED -> compareBy({ it.count.missed }, { it.count.absence ?: -1 })
            Sort.RATE -> compareBy({ it.count.absence ?: -1 }, { it.count.due })
            Sort.STREAK -> compareBy { it.streak }
        }
        all.sortedWith(if (state.rising) by else by.reversed())
    }
    if (list.isEmpty()) return item(key = "item-none") { Nothing("这段时间没有该做的事", Modifier.animateItem().then(swing)) }
    item(key = "item-head") { ItemHead(state, swing) }
    itemsIndexed(list, key = { _, s -> "item-" + s.series }) { i, s ->
        ItemRow(s, tasks.find { it.isOf(s.series) }, flow().then(swing).padding(horizontal = SIDE).segment(i == 0, i == list.lastIndex), onEdit, onLook = {
            state.scope = Scope.Item(s.series, s.title)
            state.look(Kind.ALL)
        }) { state.scope = Scope.Item(s.series, s.title); state.section = Section.VIEW }
    }
}

@Composable
private fun ItemHead(state: StatsState, modifier: Modifier) = Row(modifier.fillMaxWidth().padding(start = 34.dp, end = 34.dp), verticalAlignment = Alignment.CenterVertically) {
    Sort.entries.forEach { s ->
        val on = s == state.sort
        val ink by animateColorAsState(if (on) Palette.Accent else Palette.InkMuted, label = "sort")
        val turn by animateFloatAsState(if (state.rising) 180f else 0f, spring(.8f, 400f), label = "turn")
        Row(
            (if (s == Sort.NAME) Modifier.weight(1f) else Modifier.width(widths.getValue(s))).press(label = "按${s.label}排序", depth = .92f) { state.order(s) }.height(40.dp),
            if (s == Sort.NAME) Arrangement.spacedBy(3.dp) else Arrangement.End, Alignment.CenterVertically,
        ) {
            Text(s.label, 13.sp, color = ink, weight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1)
            if (on) IconView(Icon.Down, ink, Modifier.padding(start = 2.dp).graphicsLayer { rotationZ = turn }, 8.dp)
        }
    }
}

/** 展开显示最近十次，可筛选单个任务。 */
@Composable
private fun ItemRow(s: ItemStat, task: Task?, modifier: Modifier, onEdit: (Task) -> Unit, onLook: () -> Unit, onOnly: () -> Unit) {
    var open by rememberSaveable(s.series) { mutableStateOf(false) }
    val rate = s.count.absence
    Column(modifier.press(label = if (open) "收起" else "看最近十次", depth = .99f) { open = !open }.padding(horizontal = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp)
                .clearAndSetSemantics { contentDescription = "${s.title}，该做 ${s.count.due} 次，缺勤 ${s.count.missed} 次，缺勤率 ${rate ?: 0}%，连续 ${s.streak} 次" },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f).padding(end = 6.dp)) {
                Text(s.title, 16.sp, maxLines = 2)
                if (s.missing >= 2) Text("连着缺 ${s.missing} 次", 13.sp, color = Palette.Accent, maxLines = 1)
                else if (s.hourly) Text("一天几次，不进总数", 13.sp, color = Palette.InkMuted, maxLines = 1)
            }
            Number("${s.count.due}", NUM)
            Number("${s.count.missed}", NUM)
            Number(rate?.let { "$it%" } ?: "", 58.dp, strong = true, hot = rate != null && rate >= 30)
            Number("${s.streak}", NUM)
        }
        Reveal(open) {
            Column(Modifier.fillMaxWidth().padding(bottom = 14.dp), Arrangement.spacedBy(11.dp)) {
                Row(Modifier.semantics { contentDescription = "最近几次：" + s.recent.joinToString("、") { it.label } }, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
                    s.recent.forEach { o -> Box(Modifier.size(22.dp).background(Ink.of(o), RoundedCornerShape(7.dp)), Alignment.Center) { Text(if (o == Outcome.MISSED) "缺" else if (o == Outcome.LATE) "补" else if (o == Outcome.LEAVE) "假" else "", 11.sp, color = if (o == Outcome.LEAVE) Palette.Ink else Color.White, weight = FontWeight.SemiBold) } }
                }
                Text("按时 ${s.count.onTime}，补做 ${s.count.late}，请假 ${s.count.leave}，改期 ${s.count.moved}", 14.sp, color = Palette.InkSoft)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (task != null) Choice(if (s.missing >= 2) "改小一点" else "改一改", s.missing >= 2, height = 38.dp) { onEdit(task) }
                    Choice("看记录", false, height = 38.dp, onClick = onLook)
                    Choice("整页只看它", false, height = 38.dp, onClick = onOnly)
                }
            }
        }
    }
}

@Composable
private fun Number(text: String, width: Dp, strong: Boolean = false, hot: Boolean = false) =
    Text(text, 16.sp, Modifier.width(width), color = if (hot) Palette.Accent else Palette.Ink, weight = if (strong) FontWeight.SemiBold else FontWeight.Normal, align = TextAlign.End, maxLines = 1)

@Composable
internal fun Nothing(text: String, modifier: Modifier) = Text(text, 16.sp, modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 36.dp), color = Palette.InkMuted, align = TextAlign.Center)

internal fun LazyListScope.recordSection(b: Board, state: StatsState, tasks: List<Task>, today: LocalDate, swing: Modifier, onOpen: (Task) -> Unit, onExcuse: (List<Entry>, Outcome) -> Unit) {
    item(key = "record-tabs") { Box(Modifier.height(60.dp)) }
    val slot = state.slot
    val picked = state.picked
    val base = b.report.entries.filter { e -> (picked == null || e.day in picked) && (slot == null || e.time?.let { e.day.dayOfWeek == slot.first && DayPart.of(it) == slot.second } == true) }
    item(key = "record-filter") { Filters(state, base, today, swing) }
    val list = base.filter(state.kind::test)
    val can = list.filter { Attendance.canLeave(it, today) && !it.open }
    if (can.size > 1) item(key = "record-bulk") {
        Row(flow().then(swing).fillMaxWidth().padding(start = 24.dp, end = 20.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            SwapText("有 ${can.size} 条还能算请假", 14.sp, color = Palette.InkSoft)
            Box(Modifier.press { onExcuse(can, Outcome.LEAVE) }.height(40.dp).padding(horizontal = 4.dp), Alignment.Center) { Text("都算请假", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
        }
    }
    if (list.isEmpty()) return item(key = "record-none") { Nothing(if (state.kind == Kind.MISSED) "一件没缺，很好" else "没有这样的记录", flow().then(swing)) }
    list.take(400).groupBy { it.day }.forEach { (day, rows) ->
        item(key = "record-day-$day") { Text(spell(Period(day, day), today), 15.sp, flow().then(swing).padding(start = 24.dp, end = 24.dp, top = 16.dp, bottom = 7.dp), color = Palette.InkSoft, weight = FontWeight.Medium) }
        itemsIndexed(rows, key = { _, e -> "record-" + e.id }) { i, e ->
            RecordRow(e, today, false, flow().then(swing).padding(horizontal = SIDE).segment(i == 0, i == rows.lastIndex), onExcuse) { tasks.find { it.id == e.taskId }?.let(onOpen) }
        }
    }
}

@Composable
private fun Filters(state: StatsState, base: List<Entry>, today: LocalDate, modifier: Modifier) = Column(modifier) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = SIDE), Arrangement.spacedBy(7.dp)) {
        Kind.entries.forEach { k ->
            val n = base.count(k::test)
            if (k == Kind.ALL || n > 0 || k == state.kind) Choice(if (k == Kind.ALL) k.label else "${k.label} $n", k == state.kind, height = 38.dp) { state.kind = k }
        }
    }
    // 附加的筛选条件，点击移除
    val more = listOfNotNull(
        state.picked?.let { spell(it, today) to { state.picked = null } },
        state.slot?.let { (d, p) -> "周${"一二三四五六日"[d.ordinal]}${p.label}" to { state.slot = null } },
        state.scope.takeIf { it != Scope.All }?.let { it.label to { state.scope = Scope.All } },
    )
    RevealValue(more.takeIf { it.isNotEmpty() }) { list ->
        FlowRow(Modifier.padding(start = SIDE, end = SIDE, top = 8.dp), horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            list.forEach { (name, clear) ->
                Row(Modifier.press(label = "去掉这个条件", onClick = clear).height(34.dp).background(Palette.AccentWash, CircleShape).padding(start = 13.dp, end = 10.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
                    Text("只看$name", 14.sp, color = Palette.AccentInk, weight = FontWeight.Medium, maxLines = 1)
                    IconView(Icon.Close, Palette.AccentInk, size = 11.dp)
                }
            }
        }
    }
}

@Composable
private fun RecordRow(e: Entry, today: LocalDate, dated: Boolean, modifier: Modifier, onExcuse: (List<Entry>, Outcome) -> Unit, onOpen: () -> Unit) {
    var open by rememberSaveable(e.id) { mutableStateOf(false) }
    val act = e.outcome == Outcome.MISSED && (e.open || Attendance.canLeave(e, today))
    val turn by animateFloatAsState(if (open && !e.open) 180f else 0f, spring(.8f, 400f), label = "turn")
    Column(modifier.padding(horizontal = 18.dp)) {
        Row(
            Modifier.fillMaxWidth().then(if (act) Modifier.press(label = "处理", depth = .985f) { if (e.open) onOpen() else open = !open } else Modifier).heightIn(min = 54.dp).padding(vertical = 8.dp),
            Arrangement.spacedBy(11.dp), Alignment.CenterVertically,
        ) {
            val dot by animateColorAsState(Ink.of(e.outcome), label = "dot")
            Box(Modifier.size(10.dp).background(dot, RoundedCornerShape(3.5.dp)))
            Column(Modifier.weight(1f)) {
                Text(e.title, 16.sp, maxLines = 1)
                val time = listOfNotNull(
                    "${e.day.monthValue}月${e.day.dayOfMonth}日".takeIf { dated }, e.time?.let(::clockText),
                    e.delayMin?.takeIf { it > 30 && e.outcome == Outcome.ON_TIME }?.let { "晚了 ${Stats.span(it)}" }, "必做".takeIf { e.must },
                ).joinToString("，")
                if (time.isNotEmpty()) Text(time, 13.sp, color = Palette.InkMuted, maxLines = 1)
            }
            SwapText(e.outcome.label, 14.sp, color = if (e.outcome == Outcome.MISSED) Palette.Accent else Palette.InkSoft, weight = FontWeight.Medium)
            if (act) IconView(if (e.open) Icon.Forward else Icon.Down, Palette.InkMuted, Modifier.graphicsLayer { rotationZ = turn }, 13.dp)
        }
        Reveal(open && act && !e.open) {
            Row(Modifier.padding(start = 21.dp, bottom = 13.dp), Arrangement.spacedBy(8.dp)) {
                if (Attendance.canMakeUp(e, today)) Choice("其实做了，补签", false, height = 38.dp) { onExcuse(listOf(e), Outcome.LATE) }
                Choice("算请假", false, height = 38.dp) { onExcuse(listOf(e), Outcome.LEAVE) }
            }
        }
    }
}

internal fun LazyListScope.focusSection(b: Board, state: StatsState, today: LocalDate, swing: Modifier) {
    val r = b.report
    val f = r.focus
    item(key = "focus-cells") {
        Box(swing.padding(top = 8.dp)) {
            Figures(
                listOf(
                    Cell("种过树的日子", "${f.days} 天", "一共 ${r.period.days} 天"), Cell("平均每轮", Stats.span(f.average), "最长 ${f.longest} 分钟"),
                    Cell("平均每天", Stats.span(f.minutes / r.period.days), "没专注的日子也算进去"), Cell("前 ${r.period.days} 天", Stats.span(r.focusBefore), if (f.minutes >= r.focusBefore) "这段多了 ${Stats.span(f.minutes - r.focusBefore)}" else "这段少了 ${Stats.span(r.focusBefore - f.minutes)}"),
                ),
            )
        }
    }
    val zone = ZoneId.systemDefault()
    val rounds = b.rounds.filter { t -> state.picked?.let { Instant.ofEpochMilli(t.startedAt).atZone(zone).toLocalDate() in it } ?: true }
    val sums = rounds.groupBy { it.title.ifEmpty { "自由专注" } }.mapValues { (_, l) -> l.sumOf { it.minutes } }.entries.sortedByDescending { it.value }
    if (sums.isNotEmpty()) item(key = "focus-on") {
        Column(flow().then(swing)) {
            Head("花在哪些事上")
            Sheet { sums.take(8).forEach { (name, m) -> key(name) { Meter(name, Stats.span(m), m / sums[0].value.toFloat(), Ink.OnTime) } } }
        }
    }
    if (rounds.isEmpty()) return item(key = "focus-none") { Nothing("没有专注记录", flow().then(swing)) }
    item(key = "focus-head") { Head(state.picked?.let { spell(it, today) } ?: "每一轮", flow().then(swing).padding(bottom = 4.dp)) }
    val shown = rounds.take(60)
    itemsIndexed(shown, key = { _, t -> "round-" + t.id }) { i, t ->
        Row(flow().then(swing).padding(horizontal = SIDE).segment(i == 0, i == shown.lastIndex).fillMaxWidth().heightIn(min = 54.dp).padding(horizontal = 18.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val at = Instant.ofEpochMilli(t.startedAt).atZone(zone)
            Column(Modifier.weight(1f)) {
                Text(t.title.ifEmpty { "自由专注" }, 16.sp, maxLines = 1)
                Text("${spell(Period(at.toLocalDate(), at.toLocalDate()), today)} ${clockText(at.toLocalTime())}，${t.species.label}", 13.sp, color = Palette.InkMuted, maxLines = 1)
            }
            Text("${t.minutes} 分钟", 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
        }
    }
}

/** 名称、数值和比例条。 */
@Composable
internal fun Meter(name: String, value: String, part: Float, color: Color) = Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), Arrangement.spacedBy(6.dp)) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ready = true }
    val w by animateFloatAsState(if (ready) part else 0f, spring(.9f, 140f), label = "meter")
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        Text(name, 15.sp, Modifier.weight(1f), maxLines = 1)
        SwapText(value, 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
    }
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(Palette.Ink.copy(alpha = .06f), cornerRadius = round)
        drawRoundRect(color, size = Size((size.width * w).coerceAtLeast(size.height), size.height), cornerRadius = round)
    }
}

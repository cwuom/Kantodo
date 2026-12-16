package moe.ouom.kantodo.ui.today

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import moe.ouom.kantodo.core.Planner
import moe.ouom.kantodo.core.Report
import moe.ouom.kantodo.core.Series
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Usage
import moe.ouom.kantodo.core.UseShare
import moe.ouom.kantodo.ui.BottomFade
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.RoundGlassButton
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.TaskActions
import moe.ouom.kantodo.ui.TaskRow
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.WorldState
import moe.ouom.kantodo.ui.card
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.dayName
import moe.ouom.kantodo.ui.flow
import moe.ouom.kantodo.ui.glass.Backdrop
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.glass
import moe.ouom.kantodo.ui.navSpace
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.segment
import moe.ouom.kantodo.ui.spanText
import moe.ouom.kantodo.ui.stats.HillsThumb
import moe.ouom.kantodo.ui.timeNote
import moe.ouom.kantodo.ui.weekdayShort

@Composable
fun TodayScreen(
    tasks: List<Task>?,
    sleep: SleepWindow?,
    now: LocalDateTime,
    world: WorldState,
    scene: Backdrop,
    actions: TaskActions,
    /** 通知权限被关闭。 */
    muted: Boolean,
    onUnmute: () -> Unit,
    onSleep: () -> Unit,
    onAll: () -> Unit,
    week: Report,
    /** 今天娱乐超限时的分类用时，未超为 null。 */
    play: UseShare?,
    onUse: () -> Unit,
    onStats: () -> Unit,
    onMore: () -> Unit,
    onMoveOverdue: (List<Task>) -> Unit,
) {
    val today = now.toLocalDate()
    val plan = remember(tasks, today) { Planner.today(tasks.orEmpty(), today, ZoneId.systemDefault()) }
    val streaks = remember(tasks) { tasks.orEmpty().filter { it.repeat != null }.associate { it.id to Series.streak(it, tasks.orEmpty()) } }
    val list = rememberLazyListState()
    var headerHeight by remember { mutableIntStateOf(0) }
    var risen by rememberSaveable { mutableStateOf(false) }
    val rise = remember { Animatable(if (risen) 1f else 0f) }
    val scroll = { if (list.firstVisibleItemIndex == 0) list.firstVisibleItemScrollOffset else headerHeight }
    LaunchedEffect(Unit) {
        world.rise = { rise.value }
        world.todayPaper = { if (headerHeight == 0) Float.MAX_VALUE else (headerHeight - scroll()).toFloat() }
        rise.animateTo(1f, tween(900, easing = FastOutSlowInEasing))
        risen = true
    }

    Box(Modifier.fillMaxSize()) {
        // 加载完成后再建列表，避免已有任务触发新增动画
        key(tasks == null) {
            LazyColumn(Modifier.fillMaxSize(), state = list, contentPadding = PaddingValues(bottom = navSpace() + 20.dp)) {
                item(key = "header") {
                    Column(Modifier.onSizeChanged { headerHeight = it.height }.padding(bottom = 24.dp)) {
                        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
                        Row(
                            Modifier.graphicsLayer { alpha = (1f - scroll() / 72.dp.toPx()).coerceIn(0f, 1f) }.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = top + 10.dp),
                            Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text("${today.monthValue}月${today.dayOfMonth}日 星期${weekdayShort(today)}", 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
                                Text("今天", 40.sp, Modifier.semantics { heading() }, weight = FontWeight.SemiBold, line = 1.2.em, spacing = (-.5).sp)
                            }
                            RoundGlassButton(Icon.List, "全部任务", scene, GlassStyle.Bright, redrawOn = scroll, onClick = onAll)
                            RoundGlassButton(Icon.More, "导入导出和提醒设置", scene, GlassStyle.Bright, redrawOn = scroll, onClick = onMore)
                        }
                        Box(Modifier.height(56.dp))
                        BedtimePill(sleep, now, scene, scroll, onSleep)
                    }
                }
                if (muted) item(key = "muted") {
                    Row(
                        flow().padding(start = 16.dp, end = 16.dp, top = 16.dp).fillMaxWidth().press(depth = .98f, onClick = onUnmute).background(Palette.AccentWash, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 12.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        IconView(Icon.Bell, Palette.AccentInk, size = 22.dp)
                        Text("系统不让 Kantodo 发通知，提醒都不会响。", 15.sp, Modifier.weight(1f), color = Palette.AccentInk)
                        Text("去打开", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold)
                    }
                }
                if (play != null) item(key = "play") {
                    Row(
                        flow().padding(start = 16.dp, end = 16.dp, top = if (muted) 10.dp else 16.dp).fillMaxWidth().press(label = "看是哪些应用", depth = .98f, onClick = onUse)
                            .background(Palette.AccentWash, RoundedCornerShape(22.dp)).padding(horizontal = 18.dp, vertical = 14.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Text("今天娱乐占了 ${play.percent ?: 0}%，已经 ${Usage.span(play.play)}。", 15.sp, Modifier.weight(1f), color = Palette.AccentInk)
                        Text("看看", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold)
                    }
                }
                item(key = "week") { WeekCard(week, today, onStats, flow().padding(top = if (muted || play != null) 10.dp else 16.dp)) }
                item(key = "must-head") { SectionHead("今日必做", flow(), big = true) { if (plan.must.isNotEmpty()) Progress(plan.must.count { it.done }, plan.must.size) } }
                if (tasks != null && plan.must.isEmpty()) item(key = "must-empty") {
                    Text(
                        if (tasks.isEmpty()) "点右下角的加号，写下今天最重要的一件事。" else "还没定。长按一件最重要的，设为必做。", 16.sp,
                        flow().padding(horizontal = 16.dp).fillMaxWidth().card().padding(horizontal = 18.dp, vertical = 16.dp), color = Palette.InkMuted, line = 1.5.em,
                    )
                }
                fun rows(list: List<Task>, big: Boolean = false, note: (Task) -> String = ::timeNote) = itemsIndexed(list, key = { _, t -> t.id }) { i, t ->
                    TaskRow(t, note(t), actions, flow().padding(horizontal = 16.dp).segment(i == 0, i == list.lastIndex, rule = 56.dp), big, streaks[t.id] ?: 0)
                }
                rows(plan.must, big = true)
                if (plan.overdue.isNotEmpty()) {
                    item(key = "overdue-head") {
                        SectionHead("之前没做完", flow()) {
                            if (plan.overdue.any { !it.done }) Box(
                                Modifier.heightIn(min = 44.dp).press { onMoveOverdue(plan.overdue) }.padding(start = 12.dp),
                                contentAlignment = Alignment.Center,
                            ) { Text("移到今天", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
                        }
                    }
                    rows(plan.overdue) { dayName(it.date!!, today) }
                }
                val (dated, undated) = plan.rest.partition { it.date != null }
                if (dated.isNotEmpty()) {
                    item(key = "dated-head") { SectionHead("其他安排", flow()) }
                    rows(dated)
                }
                if (undated.isNotEmpty()) {
                    item(key = "rest-head") { SectionHead("有空再做", flow()) }
                    rows(undated)
                }
            }
        }
        // 滚动到顶后遮住状态栏下方的内容
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        Box(
            Modifier.fillMaxWidth().height(top + 14.dp)
                .graphicsLayer { alpha = if (headerHeight == 0) 0f else (1f - (headerHeight - scroll()) / (top.toPx() + 30.dp.toPx())).coerceIn(0f, 1f) }
                .background(Brush.verticalGradient(.6f to Palette.Paper, 1f to Palette.Paper.copy(alpha = 0f))),
        )
        BottomFade(Modifier.align(Alignment.BottomCenter))
    }
}

@Composable
private fun BedtimePill(sleep: SleepWindow?, now: LocalDateTime, scene: Backdrop, scroll: () -> Int, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 20.dp)
            .press(label = "打开睡眠设置", depth = .98f, onClick = onClick)
            .fillMaxWidth()
            .heightIn(min = 66.dp)
            .glass(scene, 33.dp, GlassStyle.Bright, LocalGlassEnabled.current, redrawOn = scroll)
            .padding(start = 19.dp, end = 18.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        IconView(Icon.Sleep, Palette.Ink)
        Column(Modifier.weight(1f)) {
            val title: String
            val sub: String
            if (sleep == null) {
                title = "几点睡觉？"
                sub = "设好以后，到点屏幕自动变灰"
            } else {
                val left = sleep.minutesUntilBed(now)
                title = if (left == 0) "该睡觉了" else "离睡觉还有 ${spanText(left)}"
                sub = "${clockText(sleep.bed)} 屏幕变灰，${clockText(sleep.wake)} 恢复"
            }
            SwapText(title, 17.sp, weight = FontWeight.SemiBold, maxLines = 1, fit = true)
            SwapText(sub, 14.sp, maxLines = 1, fit = true)
        }
        IconView(Icon.Forward, Palette.Ink, size = 20.dp)
    }
}

/** 近七天的缩略图，点击进入统计。 */
@Composable
private fun WeekCard(week: Report, today: LocalDate, onClick: () -> Unit, modifier: Modifier) = Row(
    modifier.padding(horizontal = 16.dp).fillMaxWidth().press(label = "打开自律统计", depth = .98f, onClick = onClick).card().padding(start = 10.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
    Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
) {
    HillsThumb(week, today, Modifier.size(104.dp, 54.dp).clip(RoundedCornerShape(16.dp)))
    val rate = week.count.absence
    Column(Modifier.weight(1f)) {
        // 宽度约 150 dp，文字需简短
        SwapText(if (rate == null) "自律统计" else if (week.count.missed == 0) "近 7 天全勤" else "近 7 天缺勤 $rate%", 17.sp, weight = FontWeight.SemiBold, maxLines = 1, fit = true)
        SwapText(
            when {
                rate == null -> "从今天开始记"
                week.count.missed == 0 -> "${week.count.due} 件都做了"
                else -> "该做 ${week.count.due} 件，缺 ${week.count.missed} 件"
            },
            14.sp, color = Palette.InkMuted, maxLines = 1, fit = true,
        )
    }
    IconView(Icon.Forward, Palette.InkMuted, size = 15.dp)
}

/** 完成进度环。 */
@Composable
private fun Progress(done: Int, all: Int) = Row(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
    val part by animateFloatAsState(done / all.toFloat(), spring(.8f, 160f), label = "part")
    val ring by animateColorAsState(if (done == all) Palette.Teal else Palette.Accent, tween(400), label = "ring")
    Row {
        Roll("$done", 16.sp, color = Palette.InkSoft, weight = FontWeight.SemiBold)
        Text(" / $all", 16.sp, color = Palette.InkMuted)
    }
    Canvas(Modifier.size(22.dp)) {
        val w = 3.5.dp.toPx()
        val box = Size(size.width - w, size.height - w)
        drawArc(Palette.Ink.copy(alpha = .10f), 0f, 360f, false, Offset(w / 2, w / 2), box, style = Stroke(w))
        if (part > .001f) drawArc(ring, -90f, 360f * part.coerceAtMost(1f), false, Offset(w / 2, w / 2), box, style = Stroke(w, cap = StrokeCap.Round))
    }
}

@Composable
private fun SectionHead(title: String, modifier: Modifier, big: Boolean = false, action: @Composable () -> Unit = {}) = Row(
    modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = if (big) 18.dp else 16.dp, bottom = if (big) 4.dp else 0.dp).heightIn(min = 44.dp),
    Arrangement.SpaceBetween, Alignment.CenterVertically,
) {
    Text(title, if (big) 22.sp else 17.sp, Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
    action()
}

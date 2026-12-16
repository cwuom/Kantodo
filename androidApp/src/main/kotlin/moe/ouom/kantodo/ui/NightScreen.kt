package moe.ouom.kantodo.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.ZoneId
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.GuardStatus
import moe.ouom.kantodo.core.LockKind
import moe.ouom.kantodo.core.Planner
import moe.ouom.kantodo.core.Sum
import moe.ouom.kantodo.core.Sums
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.core.minuteOfDay
import moe.ouom.kantodo.text.chinese
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.backdropSource
import moe.ouom.kantodo.ui.glass.glass
import moe.ouom.kantodo.ui.glass.rememberBackdrop

private val White = Color(0xFFF2F2F2)
private val Soft = Color(0xFFD6D6D6)

/** 锁定期间的界面。[onCall] 仅强制锁定时提供；[onSkip] 为强制关闭今晚的灰屏，强制锁定时不提供。 */
@Composable
fun NightScreen(guard: GuardStatus, tasks: List<Task>, now: LocalDateTime, onCall: (() -> Unit)? = null, busy: Boolean = false, onSkip: (() -> Unit)? = null) {
    val scene = rememberBackdrop()
    val sleeping = guard.kind == LockKind.SLEEP || guard.rule?.contains(now.toLocalTime()) == true
    val seconds = if (guard.holding) guard.holdSec else guard.remainingSec
    val end = clockText(now.plusSeconds(seconds + 30L).toLocalTime().minuteOfDay)
    // 已答对的题数，-1 为未开始，重建后保留
    var solved by rememberSaveable { mutableStateOf(-1) }
    var sum by rememberSaveable(stateSaver = SumSaver) { mutableStateOf(Sum(0, 0, true)) }
    val canSkip = onSkip != null && guard.nightOn && !guard.holding && (guard.passLeft ?: 0) > 0
    val solving = solved >= 0 && canSkip && !busy

    Box(Modifier.fillMaxSize()) {
        val moon by animateFloatAsState(if (solving) 0f else 1f, tween(350), label = "moon")
        GrayScene(Modifier.fillMaxSize().backdropSource(scene)) { moon }
        Column(
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.statusBars).windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 20.dp),
            verticalArrangement = Ends,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (solving) SumPad(
                solved, sum,
                onRight = {
                    if (solved + 1 >= Sums.NEEDED) { solved = -1; onSkip?.invoke() } else { solved++; sum = Sums.next(not = sum) }
                },
                onWrong = { sum = Sums.next(not = sum) },
                onQuit = { solved = -1 },
            ) else Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (sleeping) str(R.string.time_to_sleep) else str(R.string.put_phone_down), if (chinese) 52.sp else 42.sp, Modifier.semantics { heading() }, color = White, weight = FontWeight.SemiBold, line = 1.2.em, spacing = (-1).sp, balanced = true)
                Text(
                    when {
                        guard.holding -> if (sleeping) str(R.string.lock_until_sleep, end, leftText(seconds)) else str(R.string.lock_until_work, end, leftText(seconds))
                        sleeping -> str(R.string.gray_until_sleep, end)
                        else -> str(R.string.gray_until_work, end)
                    },
                    19.sp, color = Color(0xFFDADADA), line = 1.58.em,
                )
            }
            if (!solving) Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                val until = guard.untilLockSec
                // 剩余时间短于锁屏间隔时不显示倒计时
                if (until != null && (!guard.holding || until < guard.holdSec)) Row(
                    Modifier.fillMaxWidth().glass(scene, 32.dp, GlassStyle.Gray, LocalGlassEnabled.current).padding(horizontal = 22.dp, vertical = 20.dp),
                    Arrangement.spacedBy(18.dp),
                    Alignment.CenterVertically,
                ) {
                    Ring(until, guard.everySec)
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(if (until > 0) str(R.string.locks_in, until) else str(R.string.locks_now), 19.sp, color = White, weight = FontWeight.SemiBold)
                        Text(str(R.string.locks_every, spanText((guard.everySec / 60).coerceAtLeast(1))), 14.sp, color = Soft)
                    }
                }
                val next = nextTask(tasks, now, sleeping)
                if (next != null) Column(
                    Modifier.fillMaxWidth().glass(scene, 32.dp, GlassStyle.Gray, LocalGlassEnabled.current).padding(horizontal = 22.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(if (sleeping) str(R.string.first_thing) else str(R.string.most_important_now), 14.sp, color = Soft)
                    Text(clauses(next.title, next.time?.let(::clockText)), 19.sp, color = White, weight = FontWeight.SemiBold, maxLines = 2)
                    if (!sleeping && next.firstStep.isNotEmpty()) Text(str(R.string.first_step_is, next.firstStep), 15.sp, color = Soft, maxLines = 2)
                }
                if (onCall != null) Row(
                    Modifier.press(onClick = onCall).fillMaxWidth().height(58.dp).glass(scene, 29.dp, GlassStyle.Gray, LocalGlassEnabled.current),
                    Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    Alignment.CenterVertically,
                ) {
                    IconView(Icon.Phone, White, size = 21.dp)
                    Text(str(R.string.call), 17.sp, color = White, weight = FontWeight.SemiBold)
                }
                val left = guard.passLeft
                if (onSkip != null && guard.nightOn && !guard.holding && left != null) {
                    if (left > 0) Box(
                        Modifier.press(enabled = !busy) { sum = Sums.next(); solved = 0 }.fillMaxWidth().height(58.dp)
                            .glass(scene, 29.dp, GlassStyle.Gray, LocalGlassEnabled.current),
                        Alignment.Center,
                    ) { SwapText(if (busy) str(R.string.turning_off) else str(R.string.force_off), 17.sp, color = White, weight = FontWeight.SemiBold, maxLines = 1) }
                    Text(
                        if (left > 0) qty(R.plurals.force_off_about, left, Sums.NEEDED) else str(R.string.force_off_used),
                        14.sp, Modifier.fillMaxWidth().padding(top = 2.dp), color = Soft, align = TextAlign.Center,
                    )
                }
                Text(str(R.string.calls_and_alarms), 14.sp, Modifier.fillMaxWidth().padding(top = 6.dp), color = Color(0xFFBDBDBD), align = TextAlign.Center)
            }
        }
    }
}

/** 标题在月亮下方，其余贴底。内容多时标题上移，不挤掉底部。 */
private object Ends : Arrangement.Vertical {
    override fun Density.arrange(totalSize: Int, sizes: IntArray, outPositions: IntArray) {
        if (sizes.size != 2) return with(Arrangement.Top) { arrange(totalSize, sizes, outPositions) }
        outPositions[0] = (totalSize - sizes.sum() - 20.dp.roundToPx()).coerceIn(0, 164.dp.roundToPx())
        outPositions[1] = totalSize - sizes[1]
    }
}

private val SumSaver = listSaver<Sum, Int>(save = { listOf(it.a, it.b, if (it.plus) 1 else 0) }, restore = { Sum(it[0], it[1], it[2] == 1) })

/** 强制关闭前的口算，使用自绘键盘。 */
@Composable
private fun ColumnScope.SumPad(solved: Int, sum: Sum, onRight: () -> Unit, onWrong: () -> Unit, onQuit: () -> Unit) {
    var typed by remember(sum) { mutableStateOf("") }
    var missed by remember { mutableStateOf(false) }
    fun enter() {
        if (typed.isEmpty()) return
        if (Sums.right(sum, typed)) { missed = false; onRight() } else { missed = true; onWrong() }
    }
    Column(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 40.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(str(R.string.sums_title, Sums.NEEDED), 19.sp, Modifier.semantics { heading() }, color = White, weight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().semantics { contentDescription = str(R.string.sums_done, solved) }, Arrangement.spacedBy(5.dp)) {
            repeat(Sums.NEEDED) { i -> Box(Modifier.weight(1f).height(4.dp).background(White.copy(alpha = if (i < solved) 1f else .2f), CircleShape)) }
        }
    }
    Column(Modifier.weight(1f).fillMaxWidth(), Arrangement.Center, Alignment.CenterHorizontally) {
        Text("${sum.text} =", 26.sp, color = Soft)
        Text(typed.ifEmpty { "?" }, 64.sp, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = if (typed.isEmpty()) White.copy(alpha = .35f) else White, weight = FontWeight.Light, line = 1.2.em)
        Text(if (missed) str(R.string.sums_wrong) else str(R.string.sums_at, solved + 1), 14.sp, Modifier.padding(top = 4.dp), color = Soft)
    }
    Column(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (row in listOf("123", "456", "789")) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (c in row) Key(c.toString()) { if (typed.length < 3) typed += c }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Key(str(R.string.backspace), small = true) { typed = typed.dropLast(1) }
            Key("0") { if (typed.isNotEmpty() && typed.length < 3) typed += "0" }
            Key(str(R.string.confirm), small = true, strong = true, onClick = ::enter)
        }
        Box(Modifier.fillMaxWidth().press(role = Role.Button, onClick = onQuit).height(48.dp), Alignment.Center) { Text(str(R.string.force_off_cancel), 16.sp, color = Soft, weight = FontWeight.Medium) }
    }
}

@Composable
private fun RowScope.Key(label: String, small: Boolean = false, strong: Boolean = false, onClick: () -> Unit) = Box(
    Modifier.weight(1f).press(depth = .93f, role = Role.Button, onClick = onClick).height(58.dp).background(White.copy(alpha = if (strong) .24f else .11f), CircleShape),
    Alignment.Center,
) { Text(label, if (small) 17.sp else 26.sp, color = White, weight = if (small) FontWeight.SemiBold else FontWeight.Normal) }

private fun leftText(seconds: Int) = if (seconds < 60) str(R.string.seconds, seconds) else spanText((seconds + 59) / 60)

private fun nextTask(tasks: List<Task>, now: LocalDateTime, sleeping: Boolean): Task? {
    val today = now.toLocalDate()
    if (!sleeping) return Planner.queue(Planner.today(tasks, today, ZoneId.systemDefault())).firstOrNull()
    val day = if (now.hour >= 12) today.plusDays(1) else today
    val plan = Planner.today(tasks, day, ZoneId.systemDefault())
    return (plan.must + plan.rest).filter { !it.done && it.date == day }.minByOrNull { it.time?.minuteOfDay ?: 1440 }
}

@Composable
private fun Ring(left: Int, total: Int) {
    val sweep by animateFloatAsState(if (total == 0) 0f else left / total.toFloat(), tween(900, easing = LinearEasing), label = "ring")
    Box(Modifier.size(60.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 4.dp.toPx()
            val box = Size(size.width - w * 2, size.height - w * 2)
            drawArc(Color.White.copy(alpha = .2f), 0f, 360f, false, Offset(w, w), box, style = Stroke(w))
            drawArc(White, -90f, 360f * sweep, false, Offset(w, w), box, style = Stroke(w, cap = StrokeCap.Round))
        }
        Text("$left", 21.sp, color = White, weight = FontWeight.Medium, maxLines = 1)
    }
}

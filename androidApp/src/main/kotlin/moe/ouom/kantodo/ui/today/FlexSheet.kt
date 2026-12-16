package moe.ouom.kantodo.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import kotlin.math.abs
import moe.ouom.kantodo.core.Flex
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.PrimaryButton
import moe.ouom.kantodo.ui.Reveal
import moe.ouom.kantodo.ui.SheetBody
import moe.ouom.kantodo.ui.SheetTitle
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.SwitchRow
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.add.ClockWheel
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.spanText
import moe.ouom.kantodo.ui.usualText

/** “只改今天”弹层。[onApply] 接收有变化的任务和提示文字。 */
@Composable
fun FlexSheet(task: Task, all: List<Task>, now: LocalDateTime, sleep: SleepWindow?, onApply: (changed: List<Task>, message: String) -> Unit) {
    val today = now.toLocalDate()
    // 以打开时的时间为准
    val opened = remember(task.id) { now }
    var time by remember(task.id) { mutableStateOf(task.time ?: Flex.later(task, opened, 0)) }
    var length by remember(task.id) { mutableStateOf(task.durationMin) }
    var withLater by remember(task.id) { mutableStateOf(false) }
    val behind = remember(all, task, today) { Flex.after(all, task, today) }
    val changed = remember(all, task, time, length, withLater, today) { Flex.move(all, task, time, length, withLater, today) }
    val by = task.time?.let { (time.hour - it.hour) * 60 + time.minute - it.minute } ?: 0
    SheetBody(
        footer = { PrimaryButton("改好了", Modifier.fillMaxWidth(), changed.isNotEmpty()) { onApply(changed, flexText(task, changed)) } },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            SheetTitle("只改今天") {
                // 顺延开启时，后续任务同幅度移回
                task.usual?.let { u ->
                    Box(
                        Modifier.height(44.dp).press {
                            val back = Flex.move(all, task, u.time, u.durationMin, withLater, today)
                            onApply(back, flexText(task, back))
                        }.padding(horizontal = 6.dp),
                        Alignment.Center,
                    ) { Text("改回原定", 16.sp, color = Palette.Accent, weight = FontWeight.Medium) }
                }
            }
            Text(listOfNotNull(task.title, usualText(task), "下次照旧".takeIf { task.repeat != null }).joinToString(" · "), 14.sp, color = Palette.InkSoft, maxLines = 2)
        }
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("往后推", 14.sp, Modifier.padding(horizontal = 4.dp), color = Palette.InkSoft)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Flex.LATER.forEach { m ->
                    val at = Flex.later(task, opened, m)
                    Choice(spanText(m), time == at, Modifier.weight(1f), height = 40.dp) { time = at }
                }
            }
        }
        ClockWheel(time) { time = it }
        length?.let { l ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("这次做多久", 17.sp, Modifier.weight(1f))
                SpanStepper(l) { length = it }
            }
        }
        if (behind.isNotEmpty()) SwitchRow(
            "后面 ${behind.size} 件也顺延",
            if (withLater && by != 0) "都${if (by > 0) "推后" else "提前"} ${spanText(abs(by))}" else "",
            withLater,
        ) { withLater = it }
        val asleep = changed.count { c -> c.time?.let { sleep?.contains(it) } == true }
        Reveal(asleep > 0) { Text(if (changed.size == 1) "这个钟点在睡觉时间里。" else "有 $asleep 件排进了睡觉时间。", 14.sp, Modifier.padding(horizontal = 4.dp), color = Palette.Accent) }
    }
}

/** 调整后的提示文字。 */
fun flexText(task: Task, changed: List<Task>): String {
    val mine = changed.find { it.id == task.id }
    val rest = changed.size - if (mine == null) 0 else 1
    val to = mine?.time
    val from = task.time
    val earlier = to != null && from != null && to < from
    val tail = if (earlier) "后面 $rest 件跟着提前" else "后面 $rest 件顺延"
    val head = when {
        mine == null -> return "$tail 了"
        mine.usual == null && task.usual != null -> if (rest > 0) "改回原定" else "改回原定了"
        to != null && to != from -> "今天改到 ${clockText(to)}"
        mine.durationMin != null -> "今天做 ${spanText(mine.durationMin!!)}"
        else -> "今天改好了"
    }
    return if (rest > 0) "$head，$tail" else head
}

/** 时长步进，时长越长步长越大。 */
@Composable
private fun SpanStepper(value: Int, onChange: (Int) -> Unit) = Row(
    Modifier.height(40.dp).background(Palette.Teal.copy(alpha = .11f), CircleShape),
    verticalAlignment = Alignment.CenterVertically,
) {
    fun step(v: Int) = if (v < 30) 5 else if (v < 120) 15 else 30
    val down = (value - step(value - 1)).coerceAtLeast(MIN_SPAN)
    val up = (value + step(value)).coerceAtMost(MAX_SPAN)
    Box(Modifier.press(enabled = value > MIN_SPAN) { onChange(down) }.semantics { contentDescription = "短一点" }.size(40.dp), Alignment.Center) { IconView(Icon.Minus, Palette.Ink, size = 18.dp) }
    Box(Modifier.widthIn(min = 84.dp), Alignment.Center) { SwapText(spanText(value), 16.sp, weight = FontWeight.SemiBold, align = Alignment.Center, maxLines = 1) }
    Box(Modifier.press(enabled = value < MAX_SPAN) { onChange(up) }.semantics { contentDescription = "长一点" }.size(40.dp), Alignment.Center) { IconView(Icon.Plus, Palette.Ink, size = 18.dp) }
}

private const val MIN_SPAN = 5
private const val MAX_SPAN = 480

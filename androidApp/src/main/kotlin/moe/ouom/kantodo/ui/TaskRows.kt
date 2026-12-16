package moe.ouom.kantodo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.delay
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str

/** 任务操作的回调。 */
class TaskActions(val toggle: (Task) -> Unit, val open: (Task) -> Unit, val menu: (Task) -> Unit)

/** 当天调整前的原定时间，只列出变化的项。 */
fun usualText(t: Task): String? {
    val u = t.usual ?: return null
    val was = listOfNotNull(
        if (u.time != t.time) u.time?.let(::clockText) ?: str(R.string.any_time) else null,
        if (u.durationMin != t.durationMin) u.durationMin?.let(::spanText) ?: str(R.string.any_length) else null,
    ).joinToString(" · ")
    return str(R.string.was_planned, was)
}

/** 标题下的说明文字。 */
fun aboutText(t: Task, streak: Int = 0): String = listOfNotNull(
    usualText(t).takeIf { !t.done },
    t.firstStep.takeIf { it.isNotEmpty() && !t.done }?.let { str(R.string.first_step_is, it) },
    t.repeat?.text?.let { if (streak > 1) qty(R.plurals.repeat_streak, streak, it) else it },
    t.tags.takeIf { it.isNotEmpty() }?.joinToString(" ") { "#$it" },
).joinToString("  ")

/** [big] 用于必做，尺寸更大并加朱红描边。 */
@Composable
fun TaskRow(t: Task, note: String, actions: TaskActions, modifier: Modifier = Modifier, big: Boolean = false, streak: Int = 0, checked: Boolean = t.done) = Row(
    modifier.fillMaxWidth().padding(start = 6.dp, end = 18.dp).heightIn(min = if (big) 68.dp else 54.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    val ring = ringOf(t)
    CheckCircle(
        checked, if (ring != null) str(R.string.state_running, t.title) else if (t.lasting && !t.done) str(R.string.state_check_in, t.title) else str(R.string.state_done, t.title),
        if (big) 28.dp else 24.dp, if (big) Palette.Accent else Palette.Ring, ring?.first,
    ) { actions.toggle(t) }
    Row(
        Modifier.weight(1f).press(label = str(R.string.edit), depth = .98f, onLongClick = { actions.menu(t) }) { actions.open(t) }.padding(start = 2.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            TaskTitle(t, if (big) 17 else 16, if (big) FontWeight.Medium else FontWeight.Normal)
            if (big) {
                RevealValue(t.firstStep.takeIf { it.isNotEmpty() && !t.done }) { Text(str(R.string.first_step_is, it), 14.sp, Modifier.padding(top = 2.dp), color = Palette.InkMuted, maxLines = 2) }
                val rest = aboutText(t.copy(firstStep = ""), streak)
                if (rest.isNotEmpty()) Text(rest, 13.sp, Modifier.padding(top = 2.dp), color = Palette.InkMuted, maxLines = 1)
            } else {
                val about = aboutText(t, streak)
                if (about.isNotEmpty()) SwapText(about, 13.sp, Modifier.padding(top = 2.dp), color = Palette.InkMuted, maxLines = 1)
            }
        }
        val ink by animateColorAsState(if (t.done) Palette.InkDone else if (ring != null) Palette.Accent else if (big) Palette.Ink else Palette.InkMuted, label = "time")
        // 签到后显示预计完成时间
        val end = if (ring != null) t.endsAt?.let { clockText(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalTime()) } else null
        val size = if (big) 15.sp else 14.sp
        val weight = if (big) FontWeight.Medium else FontWeight.Normal
        if (end != null) Row(Modifier.padding(start = 12.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            SwapText(end, size, color = ink, weight = weight, maxLines = 1)
            Text(str(R.string.keyboard_done), 12.sp, color = ink)
        } else if (note.isNotEmpty()) SwapText(note, size, Modifier.padding(start = 12.dp), color = ink, weight = weight, maxLines = 1)
    }
}

/** 完成时的划线动画。 */
@Composable
fun TaskTitle(t: Task, size: Int, weight: FontWeight, lines: Int = 2) {
    val ink by animateColorAsState(if (t.done) Palette.InkDone else Palette.Ink, label = "ink")
    val strike by animateFloatAsState(if (t.done) 1f else 0f, tween(if (t.done) 320 else 160, if (t.done) 80 else 0), label = "strike")
    var laid by remember { mutableStateOf<TextLayoutResult?>(null) }
    BasicText(
        t.title,
        Modifier.drawWithContent {
            drawContent()
            val l = laid
            if (strike <= 0f || l == null) return@drawWithContent
            val all = (0 until l.lineCount).sumOf { (l.getLineRight(it) - l.getLineLeft(it)).toDouble() }.toFloat()
            var rest = all * strike
            for (i in 0 until l.lineCount) {
                val w = (l.getLineRight(i) - l.getLineLeft(i)).coerceAtMost(rest)
                if (w <= 0f) break
                val y = (l.getLineTop(i) + l.getLineBottom(i)) / 2 + 1.dp.toPx()
                drawLine(ink, Offset(l.getLineLeft(i), y), Offset(l.getLineLeft(i) + w, y), 1.3.dp.toPx(), StrokeCap.Round)
                rest -= w
            }
        },
        style = textStyle(size.sp, weight = weight), color = { ink }, maxLines = lines, overflow = TextOverflow.Ellipsis, onTextLayout = { laid = it },
    )
}

/** 签到进度（0 到 1）和剩余分钟数，未进行为 null。每秒更新。 */
@Composable
fun ringOf(t: Task): Pair<Float, Int>? {
    val end = t.endsAt?.takeIf { t.running } ?: return null
    val now by produceState(System.currentTimeMillis(), end) {
        while (true) {
            value = System.currentTimeMillis()
            if (value >= end) break
            delay(1000)
        }
    }
    return (t.progress(now) ?: 0f) to (t.minutesLeft(now) ?: 0)
}

/** 完成按钮。[progress] 非空时为签到后的进度环。 */
@Composable
fun CheckCircle(on: Boolean, label: String, size: Dp = 24.dp, ring: Color = Palette.Ring, progress: Float? = null, onToggle: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val run by animateFloatAsState(progress ?: 0f, tween(if (progress == null) 0 else 1000, easing = LinearEasing), label = "run")
    val going by animateFloatAsState(if (progress != null && !on) 1f else 0f, spring(.7f, 500f), label = "going")
    val fill by animateFloatAsState(if (on) 1f else 0f, spring(.6f, 500f), label = "fill")
    val tick by animateFloatAsState(if (on) 1f else 0f, tween(if (on) 260 else 80, delayMillis = if (on) 90 else 0), label = "tick")
    Box(
        Modifier
            .size(48.dp)
            .toggleable(on, null, indication = null, role = Role.Checkbox) {
                haptic.performHapticFeedback(if (it) HapticFeedbackType.Confirm else HapticFeedbackType.ToggleOff)
                onToggle()
            }
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(size)) {
            val k = this.size.width / 28f
            val c = Offset(14f * k, 14f * k)
            if (fill < .99f) drawCircle(ring.copy(alpha = ring.alpha * (1f - .65f * going)), 12.5f * k, c, style = Stroke(1.8f * k))
            if (going > .01f) {
                drawCircle(Palette.Accent, 3.4f * k * going, c)
                drawArc(Palette.Accent, -90f, 360f * run, false, Offset(1.5f * k, 1.5f * k), Size(25f * k, 25f * k), alpha = going, style = Stroke(2.6f * k, cap = StrokeCap.Round))
            }
            if (fill > .01f) drawCircle(Palette.Teal, 13.4f * k * fill, c)
            if (tick > 0f) {
                val full = Path().apply {
                    moveTo(8.6f * k, 14.4f * k)
                    lineTo(12.3f * k, 18.1f * k)
                    lineTo(19.5f * k, 10.2f * k)
                }
                val m = PathMeasure().apply { setPath(full, false) }
                val part = Path()
                m.getSegment(0f, m.length * tick, part, true)
                drawPath(part, Color.White, style = Stroke(2.2f * k, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
    }
}

fun timeNote(t: Task) = t.time?.let(::clockText) ?: t.durationMin?.let(::spanText).orEmpty()

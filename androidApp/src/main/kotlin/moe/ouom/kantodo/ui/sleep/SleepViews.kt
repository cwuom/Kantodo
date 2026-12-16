package moe.ouom.kantodo.ui.sleep

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.ZoneId
import kotlin.math.max
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Awake
import moe.ouom.kantodo.core.NightScore
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.SleepStats
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.text.cap
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.press

/** 时间条配色，已检查对比度和色弱可辨性。 */
class SleepLook(val asleep: Color, val late: Color, val track: Color) {
    companion object {
        val Day = SleepLook(Color(0xFF3565A8), Color(0xFFC2703A), Palette.Ink.copy(alpha = .06f))
        val Night = SleepLook(Color(0xFF6F9BE6), Color(0xFFE0694A), Palette.OnNight.copy(alpha = .1f))
    }
}

/** 时间条的显示范围，从当天中午起的分钟数，多晚共用以便对比。 */
class SleepAxis(val from: Int, val to: Int) {
    val fromClock: String get() = SleepStats.clock(Math.floorMod(from + 720, 1440))
    val toClock: String get() = SleepStats.clock(Math.floorMod(to + 720, 1440))

    companion object {
        fun since(n: SleepNight, at: Long, zone: ZoneId): Int = ((at - n.day.atTime(12, 0).atZone(zone).toEpochSecond()) / 60).toInt()

        fun of(nights: List<SleepNight>, zone: ZoneId): SleepAxis {
            val real = nights.filter { !it.none }
            if (real.isEmpty()) return SleepAxis(9 * 60, 21 * 60)
            val a = real.minOf { n -> since(n, minOf(n.asleep, n.bedAt(zone) ?: n.asleep), zone) }
            val b = real.maxOf { since(it, it.woke, zone) }
            val from = Math.floorDiv(a - 20, 60) * 60
            return SleepAxis(from, max(Math.floorDiv(b + 79, 60) * 60, from + 360))
        }
    }
}

/** 单晚的时间条：蓝色为睡着，断开处为醒来，橙色为超过计划仍未睡。 */
@Composable
fun SleepBar(n: SleepNight, axis: SleepAxis, look: SleepLook, modifier: Modifier = Modifier, height: Dp = 12.dp) {
    val zone = remember { ZoneId.systemDefault() }
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ready = true }
    val grow by animateFloatAsState(if (ready) 1f else 0f, spring(.9f, 110f), label = "bar")
    val bed = n.bedAt(zone)
    val wakes = remember(n) { n.wakes.sortedBy { it.at } }
    Canvas(modifier.fillMaxWidth().height(height).clearAndSetSemantics { contentDescription = describe(n, zone) }) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(look.track, cornerRadius = r)
        if (n.none) return@Canvas
        val noon = n.day.atTime(12, 0).atZone(zone).toEpochSecond()
        val gap = 2.dp.toPx()
        fun x(at: Long) = (((at - noon) / 60f - axis.from) / (axis.to - axis.from)).coerceIn(0f, 1f) * size.width
        val a = x(n.asleep)
        val b = a + (x(n.woke) - a) * grow
        if (bed != null && n.asleep - bed > 600) {
            val l = x(bed)
            if (a - gap - l > size.height / 2) drawRoundRect(look.late, Offset(l, 0f), Size(a - gap - l, size.height), r)
        }
        var from = a
        for (w in wakes) {
            val w0 = x(w.at)
            if (w0 >= b) break
            if (w0 - from > 1f) drawRoundRect(look.asleep, Offset(from, 0f), Size(w0 - from, size.height), r)
            from = max(x(w.at + w.minutes * 60L), w0 + gap)
        }
        if (b - from > 1f) drawRoundRect(look.asleep, Offset(from, 0f), Size(b - from, size.height), r)
    }
}

private fun describe(n: SleepNight, zone: ZoneId): String =
    if (n.none) str(R.string.no_sleep) else str(R.string.night_spoken, SleepStats.hm(n.asleep, zone), SleepStats.hm(n.woke, zone), Stats.span(n.minutes))

@Composable
fun SleepLegend(look: SleepLook, ink: Color, modifier: Modifier = Modifier) = Row(modifier, Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
    listOf(look.asleep to str(R.string.asleep), look.late to str(R.string.up_late)).forEach { (c, name) ->
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(9.dp).background(c, CircleShape))
            Text(name, 13.sp, color = ink)
        }
    }
}

/** 这一晚的主要问题。 */
fun remarks(n: SleepNight, need: Int, zone: ZoneId, label: (String) -> String): String {
    if (n.none) return str(R.string.be_on_time)
    val late = n.lateBy(zone)
    val uses = n.wakes.count { it.kind == Awake.USE }
    return listOfNotNull(
        if (n.minutes < need - 30) str(R.string.short_by, Stats.span(need - n.minutes)) else if (n.minutes >= need) str(R.string.slept_enough) else null,
        if (late != null && late >= 30) str(R.string.late_by, Stats.span(late)) else if (late != null && late <= 15) str(R.string.on_time_bed) else null,
        if (n.lateMin >= 10) str(R.string.played_late, n.lateMin) else null,
        if (uses > 0) qty(R.plurals.night_checks, uses) else null,
        if (n.has(SleepNight.SNOOZE)) str(R.string.slept_after_alarm) else null,
    ).take(2).let { parts -> if (parts.any { it[0].isUpperCase() }) parts.joinToString(" · ") { it.cap() } else clauses(*parts.toTypedArray()) }.ifEmpty { str(R.string.as_usual) }
}

/** 睡眠页的“昨晚”卡片，未开启记录时显示开关。 */
@Composable
fun SleepCard(
    night: SleepNight?,
    score: NightScore?,
    tracking: Boolean,
    started: Boolean,
    need: Int,
    hint: String?,
    label: (String) -> String,
    onTrack: () -> Unit,
    onReport: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val zone = remember { ZoneId.systemDefault() }
    Column(modifier.fillMaxWidth().background(Palette.NightCard, RoundedCornerShape(26.dp)).padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 6.dp)) {
        if (!tracking) {
            Text(str(R.string.track_sleep), 20.sp, Modifier.semantics { heading() }, color = Palette.OnNight, weight = FontWeight.SemiBold)
            Text(
                str(R.string.track_sleep_about),
                15.sp, Modifier.padding(top = 6.dp), color = Palette.OnNightMuted, line = 1.5.em,
            )
            Box(Modifier.padding(top = 14.dp, bottom = 12.dp).press(onClick = onTrack).fillMaxWidth().height(50.dp).background(Palette.Accent, CircleShape), Alignment.Center) {
                Text(str(R.string.start_tracking), 17.sp, color = Color.White, weight = FontWeight.SemiBold)
            }
            return@Column
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(str(R.string.last_night), 15.sp, Modifier.semantics { heading() }, color = Palette.OnNightMuted, weight = FontWeight.Medium)
            if (night != null && score != null && !night.none) Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
                Roll("${score.total}", 22.sp, color = Palette.OnNight, weight = FontWeight.SemiBold)
                Text(str(R.string.unit_points), 13.sp, Modifier.padding(start = 2.dp, bottom = 3.dp), color = Palette.OnNightMuted)
            }
        }
        if (night == null) {
            Text(str(R.string.night_unknown), 26.sp, Modifier.padding(top = 4.dp), color = Palette.OnNight, weight = FontWeight.SemiBold, line = 1.25.em)
            Text(if (started) str(R.string.night_tomorrow) else str(R.string.night_from_tonight), 15.sp, Modifier.padding(top = 4.dp, bottom = 10.dp), color = Palette.OnNightMuted, line = 1.5.em)
        } else {
            Row(Modifier.padding(top = 2.dp).semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
                if (night.none) Text(str(R.string.hardly_slept), 30.sp, color = Palette.OnNight, weight = FontWeight.SemiBold, line = 1.25.em)
                else {
                    Roll("${night.minutes / 60}", 38.sp, color = Palette.OnNight, weight = FontWeight.SemiBold, line = 1.15.em)
                    Text(str(R.string.unit_hours), 15.sp, Modifier.padding(start = 3.dp, end = 7.dp, bottom = 7.dp), color = Palette.OnNightMuted)
                    Roll("${night.minutes % 60}", 38.sp, color = Palette.OnNight, weight = FontWeight.SemiBold, line = 1.15.em)
                    Text(str(R.string.unit_minutes), 15.sp, Modifier.padding(start = 3.dp, bottom = 7.dp), color = Palette.OnNightMuted)
                }
            }
            if (!night.none) {
                SleepBar(night, remember(night) { SleepAxis.of(listOf(night), zone) }, SleepLook.Night, Modifier.padding(top = 10.dp), 12.dp)
                Row(Modifier.fillMaxWidth().padding(top = 7.dp), Arrangement.SpaceBetween) {
                    Text(str(R.string.asleep_at, SleepStats.hm(night.asleep, zone)), 14.sp, color = Palette.OnNight)
                    Text(str(R.string.awake_at, SleepStats.hm(night.woke, zone)), 14.sp, color = Palette.OnNight)
                }
            }
            SwapText(remarks(night, need, zone, label), 15.sp, Modifier.padding(top = 10.dp, bottom = 10.dp), color = Palette.OnNightMuted, line = 1.5.em)
        }
        if (hint != null) {
            Box(Modifier.fillMaxWidth().height(.5.dp).background(Palette.OnNight.copy(alpha = .14f)))
            Row(Modifier.fillMaxWidth().padding(vertical = 12.dp), Arrangement.spacedBy(10.dp), Alignment.CenterVertically) {
                IconView(Icon.Sleep, Palette.Moon, size = 20.dp)
                SwapText(hint, 15.sp, Modifier.weight(1f), color = Palette.OnNight, line = 1.45.em)
            }
        }
        Box(Modifier.fillMaxWidth().height(.5.dp).background(Palette.OnNight.copy(alpha = .14f)))
        Row(Modifier.press(depth = .98f, onClick = onReport).fillMaxWidth().heightIn(min = 52.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(str(R.string.sleep_report), 16.sp, color = Palette.OnNight)
            IconView(Icon.Forward, Palette.OnNightMuted, size = 14.dp)
        }
    }
}

package moe.ouom.kantodo.ui.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Awake
import moe.ouom.kantodo.core.Nap
import moe.ouom.kantodo.core.Naps
import moe.ouom.kantodo.core.Night
import moe.ouom.kantodo.core.NightScore
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.core.Rhythm
import moe.ouom.kantodo.core.Sensing
import moe.ouom.kantodo.core.Sleep
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.SleepReport
import moe.ouom.kantodo.core.SleepStats
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.core.listing
import moe.ouom.kantodo.core.sentences
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.text.dayShort
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.PrimaryButton
import moe.ouom.kantodo.ui.Reveal
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.SheetBody
import moe.ouom.kantodo.ui.SheetTitle
import moe.ouom.kantodo.ui.Slide
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.SwitchRow
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.flow
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.segment
import moe.ouom.kantodo.ui.sleep.SleepAxis
import moe.ouom.kantodo.ui.sleep.SleepBar
import moe.ouom.kantodo.ui.sleep.SleepLegend
import moe.ouom.kantodo.ui.sleep.SleepLook

/** 睡眠记录的操作回调。 */
class SleepActions(
    /** 已开启且有权限。 */
    val tracking: Boolean,
    val label: (String) -> String,
    val onTrack: () -> Unit,
    val onStop: () -> Unit,
    val onEdit: (LocalDate, Long, Long) -> Unit,
    val onSkip: (LocalDate, Boolean) -> Unit,
    val onReset: (LocalDate) -> Unit,
    /** 确认小睡。 */
    val onNap: (Nap, Boolean?) -> Unit,
    val onBed: () -> Unit,
    /** 感知进程是否运行。 */
    val sense: Sensing? = null,
)

private fun nightName(d: LocalDate, today: LocalDate) = when (d) {
    today.minusDays(1) -> str(R.string.last_night)
    today -> str(R.string.tonight)
    else -> spell(Period(d, d), today)
}

/** 统计页的睡眠部分：建议、指标、睡前应用、逐晚列表。 */
internal fun LazyListScope.sleepSection(b: Board, state: StatsState, settings: Settings, today: LocalDate, swing: Modifier, sleep: SleepActions) {
    val r = b.sleep
    val zone = ZoneId.systemDefault()
    if (!sleep.tracking) item(key = "sleep-off") {
        Sheet(flow().then(swing).padding(top = 8.dp)) {
            Text(str(R.string.track_sleep), 18.sp, weight = FontWeight.SemiBold)
            Text(str(R.string.track_sleep_about), 15.sp, Modifier.padding(top = 6.dp, bottom = 16.dp), color = Palette.InkSoft, line = 1.5.em)
            PrimaryButton(str(R.string.start_tracking), onClick = sleep.onTrack)
        }
    }
    // 归档入口
    fun archive() {
        if (r.archived > 0) item(key = "sleep-archive") {
            Box(flow().then(swing).fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = 6.dp)) {
                Link(qty(R.plurals.archive_nights, r.archived)) { state.sheet = StatsSheet.ARCHIVE }
            }
        }
    }
    if (r.nights.isEmpty()) {
        item(key = "sleep-none") {
            Nothing(
                when {
                    !sleep.tracking -> str(R.string.sleep_off_hint)
                    // 区间内全部归档时不显示“还没有记录”
                    r.archived > 0 -> str(R.string.sleep_all_archived)
                    else -> str(R.string.sleep_no_records)
                },
                flow().then(swing),
            )
        }
        // 归档入口在全部归档时仍需保留
        archive()
        return
    }
    val axis = SleepAxis.of(r.nights, zone)
    val locks = b.report.nights.associateBy { it.day }
    val picked = state.picked?.takeIf { it.days == 1 }?.let { p -> r.nights.find { it.day == p.from } }
    if (picked != null) item(key = "sleep-picked") {
        Column(flow().then(swing).padding(top = 8.dp)) {
            Sheet {
                NightDetail(picked, r.scores[picked.day] ?: NightScore(0, 0, 0, 0), r.need, locks[picked.day], axis, zone, sleep.label)
                Line()
                Link(str(R.string.edit_night)) { state.edit(picked.day) }
            }
        }
    }
    val current = picked == null && r.period.to >= today.minusDays(1)
    if (current) item(key = "sleep-rhythm") {
        Column(flow().then(swing)) {
            Head(str(R.string.tonight), top = 8.dp)
            RhythmCard(b.rhythm, settings, today, sleep) { state.sheet = StatsSheet.NEED }
        }
    }
    val tips = if (current) SleepStats.advice(r, sleep.label) else emptyList()
    if (tips.isNotEmpty()) item(key = "sleep-tips") {
        Column(flow().then(swing)) {
            Head(str(R.string.advice))
            Sheet {
                tips.take(2).forEachIndexed { i, tip ->
                    if (i > 0) Line()
                    Text(tip.text, 16.sp, Modifier.padding(top = if (i > 0) 14.dp else 0.dp, bottom = if (i == 0 && tips.size > 1) 14.dp else 0.dp), line = 1.5.em)
                }
            }
        }
    }
    val naps = r.naps.filter { n -> state.picked?.let { n.day.minusDays(1) in it } ?: true }.sortedByDescending { it.asleep }
    if (naps.isNotEmpty()) item(key = "sleep-naps") {
        Column(flow().then(swing)) {
            Head(str(R.string.naps))
            Sheet {
                naps.take(NAPS).forEachIndexed { i, n ->
                    if (i > 0) Line()
                    NapLine(n, today, zone, sleep.onNap)
                }
                if (naps.size > NAPS) Text(qty(R.plurals.more_naps, naps.size - NAPS), 13.sp, Modifier.padding(top = 10.dp), color = Palette.InkMuted)
            }
        }
    }
    item(key = "sleep-cells") {
        Column(flow().then(swing)) {
            Head(str(R.string.measures)) {
                Box(Modifier.press { state.sheet = StatsSheet.NEED }.height(40.dp).padding(start = 12.dp, end = 4.dp), Alignment.Center) { Text(str(R.string.goal_is, Stats.span(r.need)), 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
            }
            Figures(cells(r))
        }
    }
    if (r.apps.isNotEmpty()) item(key = "sleep-apps") {
        Column(flow().then(swing)) {
            Head(str(R.string.before_bed))
            Sheet {
                r.apps.forEachIndexed { i, a ->
                    if (i > 0) Line()
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(sleep.label(a.app), 16.sp, maxLines = 1)
                            val delay = a.delay
                            if (delay != null && abs(delay) >= 15) Text(if (delay > 0) str(R.string.later_by_min, delay) else str(R.string.earlier_by_min, -delay), 13.sp, color = if (delay > 0) Palette.Accent else Palette.InkMuted)
                        }
                        Text(qty(R.plurals.app_nights, a.nights, a.minutes), 14.sp, color = Palette.InkSoft)
                    }
                }
            }
        }
    }
    item(key = "sleep-head") {
        Column(flow().then(swing)) {
            Head(str(R.string.each_night))
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                SleepLegend(SleepLook.Day, Palette.InkSoft)
                Text(str(R.string.from_to, axis.fromClock, axis.toClock), 13.sp, color = Palette.InkMuted)
            }
        }
    }
    val shown = r.nights.filter { n -> state.picked?.let { n.day in it } ?: true }.sortedByDescending { it.day }
    if (shown.isEmpty()) item(key = "sleep-empty") { Nothing(str(R.string.nothing_this_night), flow().then(swing)) }
    itemsIndexed(shown, key = { _, n -> "sleep-" + n.day }) { i, n ->
        Row(
            flow().then(swing).padding(horizontal = SIDE).segment(i == 0, i == shown.lastIndex).press(depth = .985f, label = str(R.string.see_night)) { state.edit(n.day) }
                .fillMaxWidth().heightIn(min = 64.dp).padding(start = 18.dp, end = 14.dp, top = 11.dp, bottom = 12.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(nightName(n.day, today), 16.sp, maxLines = 1)
                    Text(if (n.none) str(R.string.no_sleep) else Stats.span(n.minutes), 15.sp, color = if (n.none || n.minutes < r.need - 60) Palette.Accent else Palette.InkSoft, weight = FontWeight.Medium)
                }
                SleepBar(n, axis, SleepLook.Day, height = 10.dp)
            }
            Column(Modifier.width(30.dp).semantics(mergeDescendants = true) { contentDescription = str(R.string.points, r.scores[n.day]?.total ?: 0) }, horizontalAlignment = Alignment.End) {
                Text("${r.scores[n.day]?.total ?: 0}", 17.sp, weight = FontWeight.SemiBold)
                Text(str(R.string.unit_points), 11.sp, color = Palette.InkMuted)
            }
        }
    }
    archive()
    item(key = "sleep-how") { SleepHow(flow().then(swing)) }
}

private const val NAPS = 5

/** 换行时不从中间断开。 */
private fun whole(text: String) = text.replace(' ', '\u00A0')

/** 小睡，置信度不足时询问。 */
@Composable
private fun NapLine(n: Nap, today: LocalDate, zone: ZoneId, onNap: (Nap, Boolean?) -> Unit) {
    val d = remember(n.asleep) { Sleep.time(n.asleep, zone).toLocalDate() }
    val name = if (d == today) str(R.string.today) else if (d == today.minusDays(1)) str(R.string.yesterday) else spell(Period(d, d), today)
    val note = listOfNotNull(Stats.span(n.minutes), if (n.asking) whole(str(R.string.not_sure)) else if (n.has(Nap.ALARM)) str(R.string.woken_by_alarm) else null).joinToString(" · ")
    val title = "$name ${whole(Naps.say(n, zone))}"
    // 两个按钮会挤掉结束时间，待确认时标题单独一行
    if (n.asking) Column(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp)) {
        Text(title, 16.sp)
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
            Text(note, 13.sp, Modifier.weight(1f), color = Palette.Accent)
            NapButton(str(R.string.count_it), true) { onNap(n, true) }
            NapButton(str(R.string.dont_count), false) { onNap(n, false) }
        }
    } else Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(3.dp)) {
            Text(title, 16.sp, maxLines = 2)
            Text(note, 13.sp, color = Palette.InkMuted)
        }
        NapButton(str(R.string.dont_count), false) { onNap(n, false) }
    }
}

@Composable
private fun NapButton(text: String, strong: Boolean, onClick: () -> Unit) = Box(
    Modifier.press(depth = .94f, role = Role.Button, onClick = onClick).heightIn(min = 44.dp).widthIn(min = 48.dp).padding(horizontal = 8.dp), Alignment.Center,
) { Text(text, 15.sp, color = if (strong) Palette.Accent else Palette.InkSoft, weight = if (strong) FontWeight.SemiBold else FontWeight.Medium) }

private fun cells(r: SleepReport): List<Cell> {
    val onset = r.onset
    val wake = r.wake
    val swing = r.swing
    val reg = r.regularity
    val jet = r.jetlag
    val type = r.chronotype
    val late = r.late
    val slept = r.nights.count { !it.none }
    return listOfNotNull(
        Cell(str(R.string.avg_onset), onset?.let(SleepStats::clock) ?: str(R.string.no_value), if (swing == null) str(R.string.need_four_nights) else str(R.string.swing_of, Stats.span(swing)), str(R.string.avg_onset_about)),
        Cell(str(R.string.avg_wake), wake?.let(SleepStats::clock) ?: str(R.string.no_value), qty(R.plurals.nights_average, slept), str(R.string.avg_wake_about)),
        Cell(str(R.string.on_time_bed), if (r.planned == 0) str(R.string.no_value) else qty(R.plurals.nights, r.onTime), if (r.planned == 0) str(R.string.no_bedtime) else clauses(qty(R.plurals.of_nights, r.planned), if (r.streak >= 2) qty(R.plurals.nights_in_a_row, r.streak) else null), str(R.string.on_time_bed_about)),
        Cell(str(R.string.sleep_debt), if (r.debt == 0) str(R.string.no_debt) else Stats.span(r.debt), str(R.string.last_seven_nights), str(R.string.sleep_debt_about, Stats.span(r.need))),
        Cell(str(R.string.regularity), reg?.let { "$it" } ?: str(R.string.no_value), reg?.let { if (it >= 85) str(R.string.very_regular) else if (it >= 70) str(R.string.fairly_regular) else str(R.string.irregular) } ?: str(R.string.need_more_nights), str(R.string.regularity_about)),
        Cell(str(R.string.jetlag), jet?.let { Stats.span(abs(it)) } ?: str(R.string.no_value), jet?.let { if (it >= 0) str(R.string.later_than_workdays) else str(R.string.earlier_than_workdays) } ?: str(R.string.need_both_days), str(R.string.jetlag_about)),
        Cell(str(R.string.past_bedtime), late?.let { str(R.string.minutes, it) } ?: str(R.string.no_value), str(R.string.per_night), str(R.string.past_bedtime_about)),
        Cell(str(R.string.woke_at_night), qty(R.plurals.times, r.wakes), if (r.snoozes > 0) qty(R.plurals.snoozed, r.snoozes) else str(R.string.unlocked_phone), str(R.string.woke_at_night_about)),
        type?.let { Cell(str(R.string.chronotype), SleepStats.type(it), str(R.string.natural_mid, SleepStats.clock(it)), str(R.string.chronotype_about)) },
        r.score?.let { Cell(str(R.string.avg_score), str(R.string.points, it), str(R.string.out_of_100), str(R.string.score_about)) },
    )
}

/** 单晚的详细信息。 */
@Composable
internal fun NightDetail(n: SleepNight, score: NightScore, need: Int, locks: Night?, axis: SleepAxis, zone: ZoneId, label: (String) -> String) = Column(Modifier.padding(top = 2.dp, bottom = 10.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(if (n.none) str(R.string.hardly_slept) else Stats.span(n.minutes), 30.sp, weight = FontWeight.SemiBold, line = 1.2.em, maxLines = 1, fit = true)
            Text(
                if (n.none) str(R.string.up_all_night) else if (n.minutes >= need) str(R.string.enough_goal, Stats.span(need)) else str(R.string.below_goal, Stats.span(need - n.minutes)),
                14.sp, color = Palette.InkSoft,
            )
        }
        Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
            Roll("${score.total}", 30.sp, weight = FontWeight.SemiBold, line = 1.2.em)
            Text(str(R.string.unit_points), 14.sp, Modifier.padding(start = 2.dp, bottom = 5.dp), color = Palette.InkSoft)
        }
    }
    if (n.none) return@Column
    SleepBar(n, axis, SleepLook.Day, Modifier.padding(top = 14.dp), 14.dp)
    Row(Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 8.dp), Arrangement.SpaceBetween) {
        Text(str(R.string.asleep_at, SleepStats.hm(n.asleep, zone)), 14.sp, weight = FontWeight.Medium)
        Text(if (n.has(SleepNight.ALARM)) str(R.string.awake_at_alarm, SleepStats.hm(n.woke, zone)) else str(R.string.awake_at, SleepStats.hm(n.woke, zone)), 14.sp, weight = FontWeight.Medium)
    }
    Meter(str(R.string.score_length), "${score.length} / 40", score.length / 40f, SleepLook.Day.asleep)
    Meter(str(R.string.on_time_bed), "${score.timing} / 25", score.timing / 25f, SleepLook.Day.asleep)
    Meter(str(R.string.score_calm), "${score.calm} / 20", score.calm / 20f, SleepLook.Day.asleep)
    Meter(str(R.string.score_screen), "${score.screen} / 15", score.screen / 15f, SleepLook.Day.asleep)
    val late = n.lateBy(zone)
    val facts = listOfNotNull(
        str(R.string.put_phone_down) to SleepStats.hm(n.down, zone),
        late?.let { str(R.string.against_plan) to if (it > 5) str(R.string.late_fact, Stats.span(it)) else if (it < -5) str(R.string.early_fact, Stats.span(-it)) else str(R.string.right_on_time) },
        if (n.lateMin > 0) str(R.string.still_using) to str(R.string.minutes, n.lateMin) else null,
        if (n.apps.isNotEmpty()) str(R.string.used_before_bed) to listing(n.apps.map { "${label(it.app)} ${Stats.span(it.minutes)}" }) else null,
        locks?.takeIf { it.locks > 0 }?.let { str(R.string.forced_locks) to qty(R.plurals.times, it.locks) },
        if (n.stirs > 0) str(R.string.phone_moved) to qty(R.plurals.times, n.stirs) else null,
    ) + n.wakes.map { w ->
        str(R.string.awake_at, SleepStats.hm(w.at, zone)) to when (w.kind) {
            Awake.USE -> clauses(str(R.string.awake_used, w.minutes), w.app?.let(label))
            Awake.FOCUS -> str(R.string.awake_focused, w.minutes)
            Awake.ALARM -> str(R.string.awake_alarm)
            Awake.GLANCE -> str(R.string.awake_glance)
            Awake.MOVE -> str(R.string.awake_moved, w.minutes)
            Awake.DESK -> str(R.string.awake_desk, w.minutes)
        }
    }
    Column(Modifier.padding(top = 6.dp)) {
        facts.forEach { (name, value) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), Arrangement.spacedBy(16.dp)) {
                Text(name, 14.sp, color = Palette.InkSoft)
                Text(value, 14.sp, Modifier.weight(1f), weight = FontWeight.Medium, align = TextAlign.End, line = 1.4.em)
            }
        }
    }
    val why = listOfNotNull(
        if (n.edited) str(R.string.why_edited) else null,
        if (n.has(SleepNight.SCREEN)) str(R.string.why_screen, SleepStats.hm(n.down, zone)) else null,
        if (n.has(SleepNight.SENSED)) str(R.string.why_sensed) else null,
        if (n.has(SleepNight.EST_ONSET)) str(R.string.why_onset) else null,
        if (n.has(SleepNight.EST_WAKE)) str(R.string.why_wake) else null,
        if (n.has(SleepNight.BLIND)) str(R.string.why_blind) else null,
        if (n.has(SleepNight.UNSURE)) str(R.string.why_unsure) else null,
    )
    Text(
        sentences(if (n.edited) null else SleepStats.level(n.confidence), *why.map { str(R.string.sentence, it) }.toTypedArray()),
        13.sp, Modifier.padding(top = 8.dp), color = Palette.InkMuted, line = 1.5.em,
    )
}

@Composable
private fun SleepHow(modifier: Modifier) = Column(modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp)) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.press(depth = .98f) { open = !open }.heightIn(min = 44.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        val turn by animateFloatAsState(if (open) 180f else 0f, spring(.8f, 400f), label = "turn")
        Text(str(R.string.how_measured), 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
        IconView(Icon.Down, Palette.InkMuted, Modifier.graphicsLayer { rotationZ = turn }, 13.dp)
    }
    Reveal(open) {
        Text(
            str(R.string.how_measured_1) +
                str(R.string.how_measured_2) +
                str(R.string.how_measured_3) +
                str(R.string.how_measured_4) +
                str(R.string.how_measured_5),
            14.sp, Modifier.padding(bottom = 8.dp), color = Palette.InkSoft, line = 1.6.em,
        )
    }
}

/** 查看和修正单晚记录。 */
@Composable
internal fun NightSheet(day: LocalDate, slept: List<SleepNight>, locks: List<Night>, settings: Settings, today: LocalDate, sleep: SleepActions, onClose: () -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val n = slept.find { it.day == day }
    val plan = settings.sleep
    val base = n ?: SleepNight(day, 0, Sleep.clock(day, plan?.bed ?: (23 * 60), zone), Sleep.clock(day, plan?.bed ?: (23 * 60), zone) + (plan?.lengthMin ?: 480) * 60L, planBed = plan?.bed, planWake = plan?.wake)
    var asleep by remember(day, n) { mutableStateOf(base.asleep) }
    var woke by remember(day, n) { mutableStateOf(base.woke) }
    val dirty = n == null || asleep != base.asleep || woke != base.woke
    val draft = remember(asleep, woke, n) { base.copy(asleep = asleep, woke = woke, wakes = base.wakes.filter { it.at > asleep && it.at < woke }, flags = base.flags and SleepNight.NONE.inv()) }
    SheetBody(
        footer = {
            Reveal(dirty) { PrimaryButton(if (n == null) str(R.string.save_night) else str(R.string.save_changes), enabled = woke - asleep >= 30 * 60) { sleep.onEdit(day, asleep, woke); onClose() } }
            if (n != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                Choice(if (n.skipped) str(R.string.put_back_stats) else str(R.string.skip_night), false, Modifier.weight(1f)) { sleep.onSkip(day, !n.skipped); onClose() }
                if (n.edited) Choice(str(R.string.reset_night), false, Modifier.weight(1f)) { sleep.onReset(day); onClose() }
            }
        },
    ) {
        SheetTitle(nightName(day, today))
        if (n == null) Text(str(R.string.night_fill_in), 15.sp, color = Palette.InkSoft, line = 1.5.em)
        else if (n.skipped) Text(str(R.string.night_archived), 15.sp, color = Palette.InkSoft)
        val axis = remember(draft) { SleepAxis.of(listOf(draft), zone) }
        NightDetail(draft, remember(draft) { SleepStats.score(draft, settings.sleepNeed, null, zone) }, settings.sleepNeed, locks.find { it.day == day }, axis, zone, sleep.label)
        Column(Modifier.fillMaxWidth().background(Palette.Teal.copy(alpha = .07f), RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Shift(str(R.string.asleep), asleep, zone) { d -> (asleep + d).takeIf { it < woke - 30 * 60 }?.let { asleep = it } }
            Line()
            Shift(str(R.string.woke_up), woke, zone) { d -> (woke + d).takeIf { it > asleep + 30 * 60 }?.let { woke = it } }
        }
    }
}

/** 归档的夜晚，可恢复到统计。 */
@Composable
internal fun ArchiveSheet(slept: List<SleepNight>, today: LocalDate, sleep: SleepActions, onEmpty: () -> Unit) = SheetBody {
    val zone = remember { ZoneId.systemDefault() }
    val list = remember(slept) { slept.filter { it.skipped }.sortedByDescending { it.day } }
    // 归档清空后自动关闭
    LaunchedEffect(list.isEmpty()) { if (list.isEmpty()) onEmpty() }
    SheetTitle(str(R.string.archive))
    SwapText(if (list.isEmpty()) str(R.string.archive_empty) else str(R.string.archive_about), 15.sp, color = Palette.InkSoft, line = 1.5.em)
    if (list.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Palette.Teal.copy(alpha = .07f), RoundedCornerShape(18.dp)).padding(start = 16.dp, end = 6.dp)) {
        list.forEachIndexed { i, n ->
            key(n.day) {
                if (i > 0) Line()
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(3.dp)) {
                        Text(nightName(n.day, today), 16.sp)
                        Text(if (n.none) str(R.string.no_sleep) else str(R.string.archive_line, SleepStats.hm(n.asleep, zone), SleepStats.hm(n.woke, zone), Stats.span(n.minutes)), 13.sp, color = Palette.InkMuted)
                    }
                    NapButton(str(R.string.put_back), true) { sleep.onSkip(n.day, false) }
                }
            }
        }
    }
}

/** 时间调整行，每次 5 或 30 分钟。 */
@Composable
private fun Shift(name: String, at: Long, zone: ZoneId, onShift: (Long) -> Unit) = Row(Modifier.fillMaxWidth().heightIn(min = 68.dp), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    Column(Modifier.weight(1f)) {
        Text(name, 13.sp, color = Palette.InkSoft, maxLines = 1)
        Roll(SleepStats.hm(at, zone), 21.sp, weight = FontWeight.SemiBold)
    }
    Nudge("−30", str(R.string.earlier_30, name)) { onShift(-1800) }
    Nudge("−5", str(R.string.earlier_5, name)) { onShift(-300) }
    Nudge("+5", str(R.string.later_5, name)) { onShift(300) }
    Nudge("+30", str(R.string.later_30, name)) { onShift(1800) }
}

@Composable
private fun Nudge(text: String, label: String, onClick: () -> Unit) = Box(
    Modifier.press(depth = .92f, onClick = onClick).semantics { contentDescription = label }.size(width = 44.dp, height = 40.dp).background(Palette.Card, CircleShape),
    Alignment.Center,
) { Text(text, 14.sp, color = Palette.InkSoft, weight = FontWeight.SemiBold) }

@Composable
internal fun NeedSheet(settings: Settings, rhythm: Rhythm, sleep: SleepActions, onChange: ((Settings) -> Settings) -> Unit) = SheetBody {
    val need = settings.sleepNeed
    SheetTitle(str(R.string.need_title))
    Row(Modifier.fillMaxWidth(), Arrangement.Center) {
        Roll("${need / 60}", 60.sp, Modifier.alignByBaseline(), weight = FontWeight.SemiBold, line = 1.1.em)
        Text(str(R.string.unit_hours), 20.sp, Modifier.alignByBaseline().padding(start = 4.dp, end = 8.dp), color = Palette.InkSoft, weight = FontWeight.Medium)
        Roll("%02d".format(need % 60), 60.sp, Modifier.alignByBaseline(), weight = FontWeight.SemiBold, line = 1.1.em)
        Text(str(R.string.unit_minutes), 20.sp, Modifier.alignByBaseline().padding(start = 4.dp), color = Palette.InkSoft, weight = FontWeight.Medium)
    }
    Slide(need, 300..600, str(R.string.need_spoken, Stats.span(need)), step = 15) { v -> onChange { it.copy(need = v) } }
    SwapText(
        sentences(
            if (settings.need == null) str(R.string.need_from_schedule) else str(R.string.schedule_is, Stats.span(Sleep.need(settings.sleep))),
            if (rhythm.basis > 0) qty(R.plurals.need_estimate, rhythm.basis, Stats.span(rhythm.need)) else null,
        ),
        15.sp, color = Palette.InkSoft, line = 1.5.em,
    )
    if (rhythm.basis > 0 && kotlin.math.abs(rhythm.need - need) >= 15) Box(Modifier.press { onChange { it.copy(need = rhythm.need) } }.heightIn(min = 40.dp), Alignment.CenterStart) { Text(str(R.string.change_to, Stats.span(rhythm.need)), 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
    if (settings.need != null) Box(Modifier.press { onChange { it.copy(need = null) } }.heightIn(min = 40.dp), Alignment.CenterStart) { Text(str(R.string.use_schedule), 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
    Line()
    SwitchRow(str(R.string.track_sleep), if (sleep.tracking) str(R.string.tracking_on_about) else str(R.string.tracking_off_about), sleep.tracking) { on -> if (on) sleep.onTrack() else sleep.onStop() }
    if (sleep.tracking && sleep.sense != null) Text(
        when (sleep.sense) {
            Sensing.ON -> str(R.string.sense_on)
            Sensing.IDLE, Sensing.OFF -> str(R.string.sense_waiting)
            Sensing.NONE -> str(R.string.sense_update)
        },
        13.sp, color = Palette.InkMuted, line = 1.5.em,
    )
}

/** 今晚的作息和逐步调整的计划。 */
@Composable
private fun RhythmCard(r: Rhythm, settings: Settings, today: LocalDate, sleep: SleepActions, onNeed: () -> Unit) = Sheet {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        listOf(str(R.string.lights_out) to SleepStats.clock(r.lights), str(R.string.asleep) to SleepStats.clock(r.tonight), str(R.string.wake_up) to SleepStats.clock(r.rise)).forEach { (name, value) ->
            Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
                Text(name, 13.sp, color = Palette.InkMuted)
                Roll(value, 28.sp, weight = FontWeight.Medium, line = 1.2.em, spacing = (-.5).sp)
            }
        }
    }
    SwapText(SleepStats.say(r), 15.sp, Modifier.padding(top = 14.dp), color = Palette.InkSoft, line = 1.5.em)
    if (r.step > 0) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(top = 18.dp), Arrangement.spacedBy(26.dp)) {
            r.path.forEachIndexed { i, at ->
                val day = today.plusDays(i.toLong())
                Column(Modifier.semantics(mergeDescendants = true) {}, Arrangement.spacedBy(3.dp)) {
                    Text(if (i == 0) str(R.string.tonight) else if (i == 1) str(R.string.tomorrow_night) else dayShort(day.dayOfWeek), 12.sp, color = Palette.InkMuted)
                    Text(SleepStats.clock(at), 15.sp, color = if (i == 0) Palette.Ink else Palette.InkSoft, weight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
    Box(Modifier.padding(top = 20.dp, bottom = 8.dp)) { Line() }
    listOf(
        str(R.string.sleep_need) to Stats.span(r.need),
        str(R.string.ideal_schedule) to "${SleepStats.clock(r.asleep)} – ${SleepStats.clock(r.rise)}",
        str(R.string.latest_rise) to SleepStats.clock(r.lie),
    ).forEach { (name, value) ->
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp).semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Text(name, 15.sp, color = Palette.InkSoft)
            Text(value, 15.sp, weight = FontWeight.Medium)
        }
    }
    val plan = settings.sleep
    val bed = plan == null || kotlin.math.abs(Sleep.turn(plan.bed - r.lights)) >= 20
    val goal = r.basis > 0 && kotlin.math.abs(r.need - settings.sleepNeed) >= 15
    if (bed || goal) Row(Modifier.fillMaxWidth().padding(top = 4.dp), Arrangement.spacedBy(24.dp)) {
        if (bed) Link(str(R.string.set_bedtime), onClick = sleep.onBed)
        if (goal) Link(str(R.string.set_goal), onClick = onNeed)
    }
}

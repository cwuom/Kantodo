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
import moe.ouom.kantodo.data.Settings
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
import moe.ouom.kantodo.ui.weekdayShort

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
    val sense: Sensing = Sensing.NONE,
)

private fun nightName(d: LocalDate, today: LocalDate) = when (d) {
    today.minusDays(1) -> "昨晚"
    today -> "今晚"
    else -> spell(Period(d, d), today)
}

/** 统计页的睡眠部分：建议、指标、睡前应用、逐晚列表。 */
internal fun LazyListScope.sleepSection(b: Board, state: StatsState, settings: Settings, today: LocalDate, swing: Modifier, sleep: SleepActions) {
    val r = b.sleep
    val zone = ZoneId.systemDefault()
    if (!sleep.tracking) item(key = "sleep-off") {
        Sheet(flow().then(swing).padding(top = 8.dp)) {
            Text("记录睡眠", 18.sp, weight = FontWeight.SemiBold)
            Text("从亮屏和解锁认出几点睡、几点醒。数据只留在手机上。", 15.sp, Modifier.padding(top = 6.dp, bottom = 16.dp), color = Palette.InkSoft, line = 1.5.em)
            PrimaryButton("开始记录", onClick = sleep.onTrack)
        }
    }
    // 归档入口
    fun archive() {
        if (r.archived > 0) item(key = "sleep-archive") {
            Box(flow().then(swing).fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = 6.dp)) {
                Link("归档 ${r.archived} 晚") { state.sheet = StatsSheet.ARCHIVE }
            }
        }
    }
    if (r.nights.isEmpty()) {
        item(key = "sleep-none") {
            Nothing(
                when {
                    !sleep.tracking -> "开启后，这里显示每晚睡了多久。"
                    // 区间内全部归档时不显示“还没有记录”
                    r.archived > 0 -> "这段时间没有算数的晚上。"
                    else -> "还没有记录。明早用过手机后就有了。"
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
                Link("改这一晚") { state.edit(picked.day) }
            }
        }
    }
    val current = picked == null && r.period.to >= today.minusDays(1)
    if (current) item(key = "sleep-rhythm") {
        Column(flow().then(swing)) {
            Head("今晚", top = 8.dp)
            RhythmCard(b.rhythm, settings, today, sleep) { state.sheet = StatsSheet.NEED }
        }
    }
    val tips = if (current) SleepStats.advice(r, sleep.label) else emptyList()
    if (tips.isNotEmpty()) item(key = "sleep-tips") {
        Column(flow().then(swing)) {
            Head("建议")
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
            Head("白天睡的")
            Sheet {
                naps.take(NAPS).forEachIndexed { i, n ->
                    if (i > 0) Line()
                    NapLine(n, today, zone, sleep.onNap)
                }
                if (naps.size > NAPS) Text("还有 ${naps.size - NAPS} 次", 13.sp, Modifier.padding(top = 10.dp), color = Palette.InkMuted)
            }
        }
    }
    item(key = "sleep-cells") {
        Column(flow().then(swing)) {
            Head("指标") {
                Box(Modifier.press { state.sheet = StatsSheet.NEED }.height(40.dp).padding(start = 12.dp, end = 4.dp), Alignment.Center) { Text("目标 ${Stats.span(r.need)}", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
            }
            Figures(cells(r))
        }
    }
    if (r.apps.isNotEmpty()) item(key = "sleep-apps") {
        Column(flow().then(swing)) {
            Head("睡前常开")
            Sheet {
                r.apps.forEachIndexed { i, a ->
                    if (i > 0) Line()
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(sleep.label(a.app), 16.sp, maxLines = 1)
                            val delay = a.delay
                            if (delay != null && abs(delay) >= 15) Text(if (delay > 0) "晚睡 $delay 分钟" else "早睡 ${-delay} 分钟", 13.sp, color = if (delay > 0) Palette.Accent else Palette.InkMuted)
                        }
                        Text("${a.nights} 晚 · ${a.minutes} 分钟", 14.sp, color = Palette.InkSoft)
                    }
                }
            }
        }
    }
    item(key = "sleep-head") {
        Column(flow().then(swing)) {
            Head("每一晚")
            Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 10.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                SleepLegend(SleepLook.Day, Palette.InkSoft)
                Text("${axis.fromClock} 到 ${axis.toClock}", 13.sp, color = Palette.InkMuted)
            }
        }
    }
    val shown = r.nights.filter { n -> state.picked?.let { n.day in it } ?: true }.sortedByDescending { it.day }
    if (shown.isEmpty()) item(key = "sleep-empty") { Nothing("这晚没有记录", flow().then(swing)) }
    itemsIndexed(shown, key = { _, n -> "sleep-" + n.day }) { i, n ->
        Row(
            flow().then(swing).padding(horizontal = SIDE).segment(i == 0, i == shown.lastIndex).press(depth = .985f, label = "看这一晚") { state.edit(n.day) }
                .fillMaxWidth().heightIn(min = 64.dp).padding(start = 18.dp, end = 14.dp, top = 11.dp, bottom = 12.dp),
            Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Text(nightName(n.day, today), 16.sp, maxLines = 1)
                    Text(if (n.none) "没睡" else Stats.span(n.minutes), 15.sp, color = if (n.none || n.minutes < r.need - 60) Palette.Accent else Palette.InkSoft, weight = FontWeight.Medium)
                }
                SleepBar(n, axis, SleepLook.Day, height = 10.dp)
            }
            Column(Modifier.width(30.dp).semantics(mergeDescendants = true) { contentDescription = "${r.scores[n.day]?.total ?: 0} 分" }, horizontalAlignment = Alignment.End) {
                Text("${r.scores[n.day]?.total ?: 0}", 17.sp, weight = FontWeight.SemiBold)
                Text("分", 11.sp, color = Palette.InkMuted)
            }
        }
    }
    archive()
    item(key = "sleep-how") { SleepHow(flow().then(swing)) }
}

private const val NAPS = 5

/** 小睡，置信度不足时询问。 */
@Composable
private fun NapLine(n: Nap, today: LocalDate, zone: ZoneId, onNap: (Nap, Boolean?) -> Unit) {
    val d = remember(n.asleep) { Sleep.time(n.asleep, zone).toLocalDate() }
    val name = if (d == today) "今天" else if (d == today.minusDays(1)) "昨天" else spell(Period(d, d), today)
    val note = Stats.span(n.minutes) + when {
        n.asking -> " · 拿不准"
        n.has(Nap.ALARM) -> " · 闹钟叫醒"
        else -> ""
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 8.dp), Arrangement.spacedBy(4.dp), Alignment.CenterVertically) {
        Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(3.dp)) {
            Text("$name ${Naps.say(n, zone)}", 16.sp, maxLines = 1)
            Text(note, 13.sp, color = if (n.asking) Palette.Accent else Palette.InkMuted)
        }
        if (n.asking) NapButton("算", true) { onNap(n, true) }
        NapButton("不算", false) { onNap(n, false) }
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
        Cell("平均入睡", onset?.let(SleepStats::clock) ?: "暂无", if (swing == null) "记够四晚看浮动" else "浮动 ${Stats.span(swing)}", "每晚入睡时间的平均。放下手机后按 12 分钟入睡算。"),
        Cell("平均醒来", wake?.let(SleepStats::clock) ?: "暂无", "$slept 晚平均", "闹钟响、解锁、拔充电线，先发生的算醒。"),
        Cell("按时睡", if (r.planned == 0) "暂无" else "${r.onTime} 晚", if (r.planned == 0) "先定一个睡觉时间" else "${r.planned} 晚里" + if (r.streak >= 2) "，连续 ${r.streak} 晚" else "", "计划时间后半小时内睡着，算按时。"),
        Cell("欠的觉", if (r.debt == 0) "不欠" else Stats.span(r.debt), "近七晚", "每晚少睡的累加，多睡只抵一半。按每晚 ${Stats.span(r.need)} 算。"),
        Cell("规律指数", reg?.let { "$it" } ?: "暂无", reg?.let { if (it >= 85) "很规律" else if (it >= 70) "还算规律" else "不规律" } ?: "要连着记几晚", "相隔 24 小时，同一时刻是睡是醒的一致程度。满分 100。"),
        Cell("休息日时差", jet?.let { Stats.span(abs(it)) } ?: "暂无", jet?.let { if (it >= 0) "比工作日晚" else "比工作日早" } ?: "要有工作日也有休息日", "休息日的睡眠中点比工作日晚多少。超过 1 小时，周一像倒时差。"),
        Cell("过点还在玩", late?.let { "$it 分钟" } ?: "暂无", "每晚平均", "过了睡觉时间到放下手机之间的亮屏时间。"),
        Cell("夜里醒来", "${r.wakes} 次", if (r.snoozes > 0) "赖床 ${r.snoozes} 次" else "解锁过手机", "睡着后又解锁手机的次数。通知亮屏不算。"),
        type?.let { Cell("作息类型", SleepStats.type(it), "自然中点 ${SleepStats.clock(it)}", "按休息日不上闹钟时的睡眠中点算，已扣掉补觉。") },
        r.score?.let { Cell("平均得分", "$it 分", "满分 100", "时长 40，按时 25，安稳 20，过点没玩手机 15。") },
    )
}

/** 单晚的详细信息。 */
@Composable
internal fun NightDetail(n: SleepNight, score: NightScore, need: Int, locks: Night?, axis: SleepAxis, zone: ZoneId, label: (String) -> String) = Column(Modifier.padding(top = 2.dp, bottom = 10.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(if (n.none) "几乎没睡" else Stats.span(n.minutes), 30.sp, weight = FontWeight.SemiBold, line = 1.2.em, maxLines = 1, fit = true)
            Text(
                if (n.none) "整晚手机都在用" else if (n.minutes >= need) "睡够了，目标 ${Stats.span(need)}" else "比目标少 ${Stats.span(need - n.minutes)}",
                14.sp, color = Palette.InkSoft,
            )
        }
        Row(Modifier.semantics(mergeDescendants = true) {}, verticalAlignment = Alignment.Bottom) {
            Roll("${score.total}", 30.sp, weight = FontWeight.SemiBold, line = 1.2.em)
            Text("分", 14.sp, Modifier.padding(start = 2.dp, bottom = 5.dp), color = Palette.InkSoft)
        }
    }
    if (n.none) return@Column
    SleepBar(n, axis, SleepLook.Day, Modifier.padding(top = 14.dp), 14.dp)
    Row(Modifier.fillMaxWidth().padding(top = 7.dp, bottom = 8.dp), Arrangement.SpaceBetween) {
        Text("${SleepStats.hm(n.asleep, zone)} 睡着", 14.sp, weight = FontWeight.Medium)
        Text("${SleepStats.hm(n.woke, zone)} 醒" + if (n.has(SleepNight.ALARM)) "（闹钟）" else "", 14.sp, weight = FontWeight.Medium)
    }
    Meter("睡够了没有", "${score.length} / 40", score.length / 40f, SleepLook.Day.asleep)
    Meter("按时睡", "${score.timing} / 25", score.timing / 25f, SleepLook.Day.asleep)
    Meter("中间安稳", "${score.calm} / 20", score.calm / 20f, SleepLook.Day.asleep)
    Meter("过点没玩手机", "${score.screen} / 15", score.screen / 15f, SleepLook.Day.asleep)
    val late = n.lateBy(zone)
    val facts = listOfNotNull(
        "放下手机" to SleepStats.hm(n.down, zone),
        late?.let { "和计划比" to if (it > 5) "晚 ${Stats.span(it)}" else if (it < -5) "早 ${Stats.span(-it)}" else "正好" },
        if (n.lateMin > 0) "过了点还在用" to "${n.lateMin} 分钟" else null,
        if (n.apps.isNotEmpty()) "睡前在用" to n.apps.joinToString("、") { "${label(it.app)} ${it.minutes} 分钟" } else null,
        locks?.takeIf { it.locks > 0 }?.let { "被强制锁屏" to "${it.locks} 次" },
        if (n.stirs > 0) "睡着后手机被动过" to "${n.stirs} 次" else null,
    ) + n.wakes.map { w ->
        "${SleepStats.hm(w.at, zone)} 醒" to when (w.kind) {
            Awake.USE -> "用了 ${w.minutes} 分钟手机" + (w.app?.let { "，${label(it)}" } ?: "")
            Awake.FOCUS -> "起来专注了 ${w.minutes} 分钟"
            Awake.ALARM -> "闹钟响了，又睡回去"
            Awake.GLANCE -> "看了一眼"
            Awake.MOVE -> "没亮屏，拿着手机走动了 ${w.minutes} 分钟"
            Awake.DESK -> "在用电脑，${w.minutes} 分钟"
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
        if (n.edited) "手动改过" else null,
        if (n.has(SleepNight.SCREEN)) "屏幕亮着，但 ${SleepStats.hm(n.down, zone)} 起没人碰，按那时睡着算" else null,
        if (n.has(SleepNight.SENSED)) "整晚有动作记录" else null,
        if (n.has(SleepNight.EST_ONSET)) "手机放下得早，入睡时间是估的" else null,
        if (n.has(SleepNight.EST_WAKE)) "很晚才碰手机，醒来时间是估的" else null,
        if (n.has(SleepNight.BLIND)) "中间关过机" else null,
        if (n.has(SleepNight.UNSURE)) "还有别的时段也像在睡" else null,
    )
    Text(
        (if (n.edited) "" else "这个结果${SleepStats.level(n.confidence)}。") + why.joinToString("；").let { if (it.isEmpty()) "" else "$it。" },
        13.sp, Modifier.padding(top = 8.dp), color = Palette.InkMuted, line = 1.5.em,
    )
}

@Composable
private fun SleepHow(modifier: Modifier) = Column(modifier.padding(start = 24.dp, end = 24.dp, top = 18.dp)) {
    var open by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.press(depth = .98f) { open = !open }.heightIn(min = 44.dp), Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        val turn by animateFloatAsState(if (open) 180f else 0f, spring(.8f, 400f), label = "turn")
        Text("怎么测的", 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
        IconView(Icon.Down, Palette.InkMuted, Modifier.graphicsLayer { rotationZ = turn }, 13.dp)
    }
    Reveal(open) {
        Text(
            "从亮屏、解锁和应用使用记录里，找出夜里最长的安静时段。\n" +
                "开着感知时，还看手机有没有动、屏幕有没有人碰，开着视频睡着也认得出。\n" +
                "白天睡的也记：手机一动没动、前一晚欠了觉、午后的钟点，加起来够像才算；拿不准的问一句，你答过的下次就认得。\n" +
                "手机放一边去看电视，会被当成睡着。认错了点那一晚改。\n" +
                "数据只存在这台手机上。",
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
            Reveal(dirty) { PrimaryButton(if (n == null) "记下这一晚" else "保存修改", enabled = woke - asleep >= 30 * 60) { sleep.onEdit(day, asleep, woke); onClose() } }
            if (n != null) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                Choice(if (n.skipped) "放回统计" else "这晚不算", false, Modifier.weight(1f)) { sleep.onSkip(day, !n.skipped); onClose() }
                if (n.edited) Choice("恢复自动识别", false, Modifier.weight(1f)) { sleep.onReset(day); onClose() }
            }
        },
    ) {
        SheetTitle(nightName(day, today))
        if (n == null) Text("这晚没认出来，可以自己填。", 15.sp, color = Palette.InkSoft, line = 1.5.em)
        else if (n.skipped) Text("这晚在归档里，不计入统计。", 15.sp, color = Palette.InkSoft)
        val axis = remember(draft) { SleepAxis.of(listOf(draft), zone) }
        NightDetail(draft, remember(draft) { SleepStats.score(draft, settings.sleepNeed, null, zone) }, settings.sleepNeed, locks.find { it.day == day }, axis, zone, sleep.label)
        Column(Modifier.fillMaxWidth().background(Palette.Teal.copy(alpha = .07f), RoundedCornerShape(18.dp)).padding(horizontal = 14.dp, vertical = 6.dp)) {
            Shift("睡着", asleep, zone) { d -> (asleep + d).takeIf { it < woke - 30 * 60 }?.let { asleep = it } }
            Line()
            Shift("醒来", woke, zone) { d -> (woke + d).takeIf { it > asleep + 30 * 60 }?.let { woke = it } }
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
    SheetTitle("归档")
    SwapText(if (list.isEmpty()) "归档空了。" else "不算的晚上放在这里，不计入统计。", 15.sp, color = Palette.InkSoft, line = 1.5.em)
    if (list.isNotEmpty()) Column(Modifier.fillMaxWidth().background(Palette.Teal.copy(alpha = .07f), RoundedCornerShape(18.dp)).padding(start = 16.dp, end = 6.dp)) {
        list.forEachIndexed { i, n ->
            key(n.day) {
                if (i > 0) Line()
                Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(3.dp)) {
                        Text(nightName(n.day, today), 16.sp)
                        Text(if (n.none) "没睡" else "${SleepStats.hm(n.asleep, zone)} 到 ${SleepStats.hm(n.woke, zone)}，${Stats.span(n.minutes)}", 13.sp, color = Palette.InkMuted)
                    }
                    NapButton("放回", true) { sleep.onSkip(n.day, false) }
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
    Nudge("−30", "$name 提早半小时") { onShift(-1800) }
    Nudge("−5", "$name 提早 5 分钟") { onShift(-300) }
    Nudge("+5", "$name 推迟 5 分钟") { onShift(300) }
    Nudge("+30", "$name 推迟半小时") { onShift(1800) }
}

@Composable
private fun Nudge(text: String, label: String, onClick: () -> Unit) = Box(
    Modifier.press(depth = .92f, onClick = onClick).semantics { contentDescription = label }.size(width = 44.dp, height = 40.dp).background(Palette.Card, CircleShape),
    Alignment.Center,
) { Text(text, 14.sp, color = Palette.InkSoft, weight = FontWeight.SemiBold) }

@Composable
internal fun NeedSheet(settings: Settings, rhythm: Rhythm, sleep: SleepActions, onChange: ((Settings) -> Settings) -> Unit) = SheetBody {
    val need = settings.sleepNeed
    SheetTitle("一晚想睡多久")
    Row(Modifier.fillMaxWidth(), Arrangement.Center) {
        Roll("${need / 60}", 60.sp, Modifier.alignByBaseline(), weight = FontWeight.SemiBold, line = 1.1.em)
        Text("小时", 20.sp, Modifier.alignByBaseline().padding(start = 4.dp, end = 8.dp), color = Palette.InkSoft, weight = FontWeight.Medium)
        Roll("%02d".format(need % 60), 60.sp, Modifier.alignByBaseline(), weight = FontWeight.SemiBold, line = 1.1.em)
        Text("分", 20.sp, Modifier.alignByBaseline().padding(start = 4.dp), color = Palette.InkSoft, weight = FontWeight.Medium)
    }
    Slide(need, 300..600, "一晚想睡 ${Stats.span(need)}", step = 15) { v -> onChange { it.copy(need = v) } }
    SwapText(
        (if (settings.need == null) "按睡眠时段的长度算。" else "睡眠时段是 ${Stats.span(Sleep.need(settings.sleep))}。") +
            (if (rhythm.basis > 0) "按 ${rhythm.basis} 个自然醒的晚上估，你需要 ${Stats.span(rhythm.need)}。" else ""),
        15.sp, color = Palette.InkSoft, line = 1.5.em,
    )
    if (rhythm.basis > 0 && kotlin.math.abs(rhythm.need - need) >= 15) Box(Modifier.press { onChange { it.copy(need = rhythm.need) } }.heightIn(min = 40.dp), Alignment.CenterStart) { Text("改成 ${Stats.span(rhythm.need)}", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
    if (settings.need != null) Box(Modifier.press { onChange { it.copy(need = null) } }.heightIn(min = 40.dp), Alignment.CenterStart) { Text("改回按睡眠时段算", 15.sp, color = Palette.Accent, weight = FontWeight.SemiBold) }
    Line()
    SwitchRow("记录睡眠", if (sleep.tracking) "每天早上认一次，不常驻后台" else "关闭时不读取任何记录", sleep.tracking) { on -> if (on) sleep.onTrack() else sleep.onStop() }
    if (sleep.tracking) Text(
        when (sleep.sense) {
            Sensing.ON -> "动作和触屏感知已开启。"
            Sensing.IDLE, Sensing.OFF -> "感知还没启动，稍后再看。"
            Sensing.NONE -> "更新守护模块后，可用动作和触屏辅助判断。"
        },
        13.sp, color = Palette.InkMuted, line = 1.5.em,
    )
}

/** 今晚的作息和逐步调整的计划。 */
@Composable
private fun RhythmCard(r: Rhythm, settings: Settings, today: LocalDate, sleep: SleepActions, onNeed: () -> Unit) = Sheet {
    Row(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        listOf("躺下" to SleepStats.clock(r.lights), "睡着" to SleepStats.clock(r.tonight), "起床" to SleepStats.clock(r.rise)).forEach { (name, value) ->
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
                    Text(if (i == 0) "今晚" else if (i == 1) "明晚" else "周${weekdayShort(day)}", 12.sp, color = Palette.InkMuted)
                    Text(SleepStats.clock(at), 15.sp, color = if (i == 0) Palette.Ink else Palette.InkSoft, weight = if (i == 0) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    }
    Box(Modifier.padding(top = 20.dp, bottom = 8.dp)) { Line() }
    listOf(
        "需要睡" to Stats.span(r.need),
        "理想作息" to "${SleepStats.clock(r.asleep)} – ${SleepStats.clock(r.rise)}",
        "休息日最晚起" to SleepStats.clock(r.lie),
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
        if (bed) Link("调睡觉时间", onClick = sleep.onBed)
        if (goal) Link("调睡眠目标", onClick = onNeed)
    }
}

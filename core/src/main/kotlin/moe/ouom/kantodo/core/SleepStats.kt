package moe.ouom.kantodo.core

import kotlin.math.min
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.roundToInt

/** 单晚评分，满分 100：时长 40，按时 25，连续 20，睡前使用 15。 */
data class NightScore(val length: Int, val timing: Int, val calm: Int, val screen: Int) {
    val total: Int get() = length + timing + calm + screen

    companion object {
        val FULL = NightScore(40, 25, 20, 15)
    }
}

/** 睡前常用的应用。[delay] 是使用它的夜晚平均晚睡的分钟数，样本不足为 null。 */
data class AppHabit(val app: String, val nights: Int, val minutes: Int, val delay: Int?)

/** 睡眠不足和充足的次日缺勤率。 */
data class NextDay(val short: Int, val enough: Int, val nights: Int)

data class SleepReport(
    val period: Period,
    /** 应睡分钟数。 */
    val need: Int,
    /** 有记录的夜晚，从旧到新。 */
    val nights: List<SleepNight>,
    val scores: Map<LocalDate, NightScore>,
    val score: Int?,
    /** 平均睡眠分钟数，通宵按 0。 */
    val average: Int?,
    val before: Int?,
    /** 平均入睡和起床，当天第几分钟。 */
    val onset: Int?,
    val wake: Int?,
    /** 最近七晚的睡眠欠账，多睡的按一半抵扣。 */
    val debt: Int,
    /** 设了时段的夜晚中，计划后半小时内入睡的比例。 */
    val onTime: Int,
    val planned: Int,
    /** 截至最近一晚的连续按时天数。 */
    val streak: Int,
    /** 规律指数：相隔 24 小时处于相同状态的概率，0 到 100。 */
    val regularity: Int?,
    val swing: Int?,
    /** 休息日与工作日睡眠中点的差，分钟。 */
    val jetlag: Int?,
    /** 无睡眠欠账、不设闹钟时的睡眠中点。 */
    val chronotype: Int?,
    val late: Int?,
    val apps: List<AppHabit>,
    val wakes: Int,
    val snoozes: Int,
    val sleepless: Int,
    /** 入睡时间每周后移的分钟数，前移为负。 */
    val drift: Int?,
    val nextDay: NextDay?,
    /** 期间的小睡，含待确认，不含已否认的。 */
    val naps: List<Nap> = emptyList(),
    /** 标为不算的晚数，不限时间段。 */
    val archived: Int = 0,
) {
    val change: Int? get() = average?.let { a -> before?.let { a - it } }
}

/** 作息建议：所需时长、长期目标和今晚的步骤。钟点均为当天第几分钟。 */
data class Rhythm(
    /** 由记录估计的所需睡眠分钟数。 */
    val need: Int,
    /** 估计所依据的夜晚数，0 表示记录不足，按 8 小时。 */
    val basis: Int,
    /** 实际采用的时长：有目标用目标，否则用估计值。 */
    val length: Int,
    /** 最近的实际入睡时间。 */
    val onset: Int?,
    /** 长期目标的入睡和起床时间。 */
    val asleep: Int,
    val rise: Int,
    /** 今晚的上床和入睡时间。 */
    val lights: Int,
    val tonight: Int,
    /** 每晚提前的分钟数，0 为无需调整。 */
    val step: Int,
    /** 今晚起每晚的入睡目标，末项为长期目标。 */
    val path: List<Int>,
    /** 今晚为补觉提前的分钟数。 */
    val extra: Int,
    val debt: Int,
    /** 休息日的最晚起床时间，避免社交时差。 */
    val lie: Int,
) {
    val minutes: Int get() = Math.floorMod(rise - tonight, 1440)
}

/** 今晚的上床时间。[late] 表示已经过了，此时 [bed] 为当前时间。 */
data class Tonight(val bed: LocalDateTime, val wake: LocalDateTime, val minutes: Int, val byAlarm: Boolean, val extra: Int, val late: Boolean = false)

object SleepStats {
    private const val DAY = 1440

    fun score(n: SleepNight, need: Int, habit: Habit?, zone: ZoneId): NightScore {
        if (n.none) return NightScore(0, 0, 0, 0)
        val r = n.minutes.toDouble() / need
        val length = if (r >= 1.3) 36.0 else if (r >= 0.97) 40.0 else 40 * ((r - 0.5) / 0.47).coerceIn(0.0, 1.0)
        val late = n.lateBy(zone) ?: habit?.let { Sleep.turn(Sleep.minuteOf(n.asleep, zone) - it.onset) } ?: 0
        val timing = 25 * (1 - (late - 20).coerceAtLeast(0) / 120.0).coerceIn(0.0, 1.0)
        val uses = n.wakes.count { it.kind.strong }
        val calm = (20 - 3 * uses - (n.wakes.size - uses) - 0.3 * n.awakeMin).coerceIn(0.0, 20.0)
        val screen = 15 * (1 - n.lateMin / 60.0).coerceIn(0.0, 1.0)
        return NightScore(length.roundToInt(), timing.roundToInt(), calm.roundToInt(), screen.roundToInt())
    }

    fun onTime(n: SleepNight, zone: ZoneId): Boolean? = if (n.none) false else n.lateBy(zone)?.let { it <= 30 }

    fun report(all: List<SleepNight>, period: Period, need: Int, entries: List<Entry>, zone: ZoneId, naps: List<Nap> = emptyList()): SleepReport {
        val known = all.filter { !it.skipped && it.day <= period.to }.sortedBy { it.day }
        val mine = known.filter { it.day in period }
        val slept = mine.filter { !it.none }
        val prev = known.filter { it.day in period.before() }
        val habit = if (slept.size >= 3) Habit(Sleep.mean(slept.map { Sleep.minuteOf(it.asleep, zone) }), Sleep.mean(slept.map { Sleep.minuteOf(it.woke, zone) })) else null
        val scores = mine.associate { it.day to score(it, need, habit, zone) }
        val timed = mine.mapNotNull { onTime(it, zone) }
        val onsets = slept.map { Sleep.minuteOf(it.asleep, zone) }
        return SleepReport(
            period, need, mine, scores,
            scores.values.map { it.total }.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            mine.takeIf { it.isNotEmpty() }?.map { it.minutes }?.average()?.roundToInt(),
            prev.takeIf { it.size >= 2 }?.map { it.minutes }?.average()?.roundToInt(),
            onsets.takeIf { it.isNotEmpty() }?.let(Sleep::mean),
            slept.takeIf { it.isNotEmpty() }?.let { s -> Sleep.mean(s.map { Sleep.minuteOf(it.woke, zone) }) },
            debt(known, need, naps),
            timed.count { it }, timed.size,
            known.asReversed().takeWhile { onTime(it, zone) == true }.size,
            regularity(mine, zone),
            onsets.takeIf { it.size >= 4 }?.let { Sleep.center(it).second },
            jetlag(slept, zone),
            chronotype(slept, zone),
            mine.filter { it.planBed != null && !it.none }.takeIf { it.isNotEmpty() }?.map { it.lateMin }?.average()?.roundToInt(),
            apps(slept, zone),
            slept.sumOf { n -> n.wakes.count { it.kind == Awake.USE } },
            slept.count { it.has(SleepNight.SNOOZE) },
            mine.count { it.none },
            drift(slept, zone),
            nextDay(mine, need, entries),
            // 小睡记在醒着的那天，最后一晚之后的白天也包含在内
            naps.filter { it.real != false && it.day > period.from && it.day <= period.to.plusDays(1) }.sortedBy { it.asleep },
            all.count { it.skipped },
        )
    }

    /** 最近七晚的睡眠欠账。小睡可抵扣，每天最多一个半小时。 */
    fun debt(known: List<SleepNight>, need: Int, naps: List<Nap> = emptyList()): Int {
        val recent = known.takeLast(7)
        if (recent.size < 3) return 0
        val day = Naps.minutes(naps)
        return recent.sumOf { n -> (need - n.minutes - min(day[n.day.plusDays(1)] ?: 0, 90)).let { if (it > 0) it else it / 2 } }.coerceAtLeast(0)
    }

    private fun asleepAt(n: SleepNight, t: Long) = !n.none && t >= n.asleep && t < n.woke && n.wakes.none { t >= it.at && t < it.at + it.minutes * 60 }

    private fun regularity(nights: List<SleepNight>, zone: ZoneId): Int? {
        val byDay = nights.associateBy { it.day }
        var same = 0
        var pairs = 0
        for (n in nights) {
            val next = byDay[n.day.plusDays(1)] ?: continue
            val start = n.day.atTime(12, 0).atZone(zone).toEpochSecond()
            for (k in 0 until 144) {
                val t = start + k * 600 + 300
                if (asleepAt(n, t) == asleepAt(next, t + 86400)) same++
            }
            pairs++
        }
        if (pairs < 4) return null
        return (-100 + 200.0 * same / (pairs * 144)).roundToInt().coerceIn(0, 100)
    }

    private fun mid(n: SleepNight, zone: ZoneId) = Sleep.minuteOf((n.asleep + n.woke) / 2, zone)

    private fun jetlag(slept: List<SleepNight>, zone: ZoneId): Int? {
        val (rest, work) = slept.partition { Sleep.free(it.day) }
        if (rest.size < 2 || work.size < 2) return null
        return Sleep.turn(Sleep.mean(rest.map { mid(it, zone) }) - Sleep.mean(work.map { mid(it, zone) }))
    }

    /** 休息日睡眠中点，扣除一半补觉时长。 */
    private fun chronotype(slept: List<SleepNight>, zone: ZoneId): Int? {
        val (rest, work) = slept.partition { Sleep.free(it.day) }
        if (rest.size < 2 || work.size < 3) return null
        val long = rest.map { it.minutes }.average()
        val week = (5 * work.map { it.minutes }.average() + 2 * long) / 7
        val shift = if (long > week) ((long - week) / 2).roundToInt() else 0
        return Math.floorMod(Sleep.mean(rest.map { mid(it, zone) }) - shift, DAY)
    }

    private fun apps(slept: List<SleepNight>, zone: ZoneId): List<AppHabit> {
        if (slept.isEmpty()) return emptyList()
        val base = Sleep.mean(slept.map { Sleep.minuteOf(it.asleep, zone) })
        fun lateness(n: SleepNight) = n.lateBy(zone) ?: Sleep.turn(Sleep.minuteOf(n.asleep, zone) - base)
        return slept.flatMap { n -> n.apps.filter { it.minutes >= 5 }.map { it.app to n } }.groupBy({ it.first }, { it.second }).map { (app, with) ->
            val rest = slept - with.toSet()
            val delay = if (with.size >= 3 && rest.size >= 3) (with.map(::lateness).average() - rest.map(::lateness).average()).roundToInt() else null
            AppHabit(app, with.size, with.sumOf { n -> n.apps.first { it.app == app }.minutes } / with.size, delay)
        }.sortedWith(compareByDescending<AppHabit> { it.nights }.thenByDescending { it.minutes }).take(5)
    }

    /** 两两斜率的中位数（Theil–Sen），不受个别熬夜影响。 */
    private fun drift(slept: List<SleepNight>, zone: ZoneId): Int? {
        val use = slept.filter { !it.has(SleepNight.EST_ONSET) || it.edited }
        if (use.size < 7) return null
        val base = Sleep.mean(use.map { Sleep.minuteOf(it.asleep, zone) })
        val pts = use.map { it.day.toEpochDay() to Sleep.turn(Sleep.minuteOf(it.asleep, zone) - base) }
        val slopes = ArrayList<Double>()
        for (a in pts.indices) for (b in a + 1 until pts.size) slopes += (pts[b].second - pts[a].second).toDouble() / (pts[b].first - pts[a].first)
        return (slopes.sorted()[slopes.size / 2] * 7).roundToInt()
    }

    private fun nextDay(nights: List<SleepNight>, need: Int, entries: List<Entry>): NextDay? {
        val byDay = entries.filter { !it.hourly }.groupBy { it.day }
        fun rate(list: List<SleepNight>): Int? {
            if (list.size < 3) return null
            val c = Count.of(list.flatMap { byDay[it.day.plusDays(1)].orEmpty() })
            return if (c.due >= 5) c.absence else null
        }
        val short = nights.filter { it.minutes < need - 60 }
        return NextDay(rate(short) ?: return null, rate(nights.filter { it.minutes >= need - 30 }) ?: return null, short.size)
    }

    /** 最多三条建议，样本不足的不给。[label] 把包名换成应用名。 */
    fun advice(r: SleepReport, label: (String) -> String = { it }): List<Tip> = buildList {
        val n = r.nights.size
        if (n < 3) return@buildList
        val avg = r.average ?: return@buildList
        if (r.sleepless > 0) add(Tip(Qty.TIP_SLEEPLESS(r.sleepless)))
        if (r.debt >= 180) add(Tip(Txt.TIP_DEBT(Stats.span(r.debt))))
        val late = r.late
        val onset = r.onset
        if (r.planned >= 4 && r.onTime * 2 < r.planned && onset != null) {
            val top = r.apps.firstOrNull()
            val play = if (late == null || late < 15) null else if (top == null) Txt.TIP_PAST_BED(late) else Txt.TIP_PAST_BED_APP(late, label(top.app))
            add(Tip(sentences(Txt.TIP_LATE(n, r.onTime, clock(onset)), play), Fix.Bed))
        }
        r.apps.filter { (it.delay ?: 0) >= 20 }.maxByOrNull { it.delay ?: 0 }?.let { add(Tip(Qty.TIP_APP(it.nights, label(it.app), it.delay), Fix.Nights)) }
        r.nextDay?.let { d -> if (d.short - d.enough >= 10) add(Tip(Txt.TIP_NEXT_DAY(d.short, d.enough))) }
        r.jetlag?.let { if (it >= 60) add(Tip(Txt.TIP_JETLAG(Stats.span(it)))) }
        val reg = r.regularity
        val swing = r.swing
        if (reg != null && reg < 70 && swing != null && swing >= 45) add(Tip(Txt.TIP_SWING(Stats.span(swing)), Fix.Bed))
        r.drift?.let { if (it >= 20) add(Tip(Txt.TIP_DRIFT(it), Fix.Bed)) }
        if (r.wakes >= n * 3 / 2 && r.wakes >= 4) add(Tip(Qty.TIP_CHECKS(r.wakes), Fix.Nights))
        if (r.snoozes >= 3) add(Tip(Qty.TIP_SNOOZE(r.snoozes), Fix.Nights))
        val long = r.naps.count { it.counted && it.minutes >= 90 }
        if (long >= 2) add(Tip(Qty.TIP_LONG_NAPS(long)))
        if (avg < r.need - 45 && none { it.fix == Fix.Bed }) add(Tip(Txt.TIP_SHORT(Stats.span(avg), Stats.span(r.need - avg)), Fix.Bed))
        if (size < 3 && r.streak >= 3) add(Tip(Qty.TIP_STREAK(r.streak)))
        val change = r.change
        if (size < 3 && change != null && change >= 20) add(Tip(Txt.TIP_BETTER(Stats.span(change))))
    }.take(3)

    /** 上床到入睡的预留分钟数。 */
    const val LATENCY = 15

    private fun median(x: List<Int>): Int = x.sorted().let { if (it.size % 2 == 1) it[it.size / 2] else (it[it.size / 2 - 1] + it[it.size / 2]) / 2 }

    /**
     * 限制在 7 到 9 小时，记录少时偏向 8 小时。返回分钟数和样本数。
     */
    fun needOf(nights: List<SleepNight>): Pair<Int, Int> {
        val ok = nights.filter { !it.skipped && !it.none && (it.edited || it.confidence >= 50) }
        val natural = ok.filter { Sleep.free(it.day) && !it.has(SleepNight.ALARM) && !it.has(SleepNight.EST_ONSET) && !it.has(SleepNight.EST_WAKE) }.map { it.minutes }
        if (natural.size < 3) return 480 to 0
        val work = ok.filter { !Sleep.free(it.day) }.map { it.minutes }
        val free = median(natural)
        // 休息日也不足七小时的多半是被打断，不能说明需求少
        if (free < 420) return 480 to 0
        val week = if (work.size >= 3) (5 * median(work) + 2 * free) / 7 else free
        val est = (if (free > week) (free + week) / 2 else free).coerceIn(420, 540)
        val w = (natural.size / 6.0).coerceAtMost(1.0)
        return ((480 + w * (est - 480)) / 5).roundToInt() * 5 to natural.size
    }

    /**
     * [goal] 是用户设定的睡眠时长，未设为 null。
     */
    fun rhythm(all: List<SleepNight>, plan: SleepWindow?, goal: Int?, today: LocalDate, zone: ZoneId, naps: List<Nap> = emptyList()): Rhythm {
        val known = all.filter { !it.skipped && it.day < today && it.day >= today.minusDays(56) }.sortedBy { it.day }
        val slept = known.filter { !it.none && (it.edited || it.confidence >= 50) }
        val (need, basis) = needOf(slept)
        val length = goal ?: need
        val recent = slept.takeLast(10)
        val onset = recent.takeIf { it.size >= 3 }?.let { r -> Sleep.center(r.map { Sleep.minuteOf(it.asleep, zone) }).first }
        val wakes = slept.takeLast(21).filter { !Sleep.free(it.day) }.ifEmpty { recent }.map { Sleep.minuteOf(it.woke, zone) }
        val rise = plan?.wake ?: wakes.takeIf { it.size >= 3 }?.let { Sleep.center(it).first / 5 * 5 } ?: (7 * 60 + 30)
        val asleep = Math.floorMod(rise - length, DAY)
        val debt = debt(known, length, naps)
        val gap = onset?.let { Sleep.turn(it - asleep) } ?: 0
        val step = if (gap <= 20) 0 else if (gap <= 90) 15 else 20
        val extra = if (step > 0) 0 else if (debt >= 300) 30 else if (debt >= 150) 15 else 0
        val path = ArrayList<Int>()
        if (step == 0 || onset == null) {
            // 已经接近目标，或本来就睡得更早
            path += if (gap < -20 && onset != null) onset else Math.floorMod(asleep - extra, DAY)
        } else {
            var left = gap
            while (left > 0 && path.size < 14) {
                left = (left - step).coerceAtLeast(0)
                path += Math.floorMod(asleep + left, DAY)
            }
        }
        val tonight = path.first()
        return Rhythm(need, basis, length, onset, asleep, rise, Math.floorMod(tonight - LATENCY, DAY), tonight, step, path, extra, debt, Math.floorMod(rise + 60, DAY))
    }

    fun say(r: Rhythm): String {
        val onset = r.onset
        return sentences(
            Txt.CAN_SLEEP_FULL(Stats.span(r.minutes)),
            when {
                // 偏差过大时只排两周，说明届时的进度而不是最终目标
                r.step > 0 -> Qty.RHYTHM_STEP(r.path.size, r.step, clock(r.path.last()))
                r.extra > 0 -> Txt.RHYTHM_DEBT(Stats.span(r.debt), r.extra)
                onset == null -> Txt.RHYTHM_UNKNOWN()
                else -> Txt.RHYTHM_GOOD()
            },
        )
    }

    /** 今晚的上床时间。有闹钟按闹钟倒推，否则按睡眠时段；有欠账时提前，不会晚于设定的睡觉时间。 */
    fun tonight(now: LocalDateTime, plan: SleepWindow?, need: Int, debt: Int, alarm: LocalDateTime?): Tonight? {
        val inBed = plan != null && plan.contains(now.toLocalTime())
        val rise = plan?.let { p -> now.toLocalDate().atTime(p.wakeTime).let { if (it > now) it else it.plusDays(1) } }
        val ring = alarm?.takeIf { it > now && it < now.plusHours(20) && it.hour in 3..12 }
        val wake = listOfNotNull(ring, rise).minOrNull() ?: return null
        val extra = if (debt >= 300) 45 else if (debt >= 150) 30 else 0
        var bed = wake.minusMinutes(need + extra + 15L)
        val rule = plan?.let { p -> rise?.minusMinutes(p.lengthMin.toLong()) }
        if (rule != null && bed > rule) bed = rule
        // 已过上床时间则从现在算
        val late = bed < now
        if (late) bed = now
        return Tonight(bed, wake, (java.time.Duration.between(bed, wake).toMinutes().toInt() - 15).coerceAtLeast(0), ring != null && wake == ring, extra, late && !inBed)
    }

    fun evening(t: Tonight): String = clauses(
        if (t.late) Txt.GO_TO_BED_NOW() else Txt.BED_BEFORE(clock(t.bed.hour * 60 + t.bed.minute)),
        Txt.CAN_SLEEP(Stats.span(t.minutes)),
        if (t.byAlarm) Txt.ALARM_TOMORROW(clock(t.wake.hour * 60 + t.wake.minute)) else null,
    )

    fun morning(n: SleepNight, need: Int, zone: ZoneId, label: (String) -> String = { it }): String {
        if (n.none) return Txt.MORNING_NONE()
        val late = n.lateBy(zone)
        val parts = listOfNotNull(
            Txt.MORNING_NIGHT(hm(n.asleep, zone), hm(n.woke, zone), Stats.span(n.minutes)),
            if (n.minutes < need - 30) Txt.MORNING_SHORT(Stats.span(need - n.minutes)) else null,
            if (late != null && late >= 30) Txt.MORNING_LATE(Stats.span(late)) else null,
            if (n.lateMin >= 15) clauses(Txt.MORNING_USED(n.lateMin), n.apps.firstOrNull()?.let { Txt.MOSTLY(label(it.app)) }) else null,
        )
        return Txt.SENTENCE(clauses(*parts.toTypedArray()))
    }

    fun weekly(r: SleepReport): String? {
        val avg = r.average ?: return null
        if (r.nights.size < 3) return null
        return clauses(Txt.WEEKLY_SLEEP(Stats.span(avg)), if (r.planned > 0) Txt.WEEKLY_ON_TIME(r.planned, r.onTime) else null)
    }

    fun hm(at: Long, zone: ZoneId): String = clock(Sleep.minuteOf(at, zone))

    fun clock(minute: Int): String = "${(minute / 60).toString().padStart(2, '0')}:${(minute % 60).toString().padStart(2, '0')}"

    /** 作息类型，依据自然睡眠中点。 */
    fun type(mid: Int): String = Sleep.turn(mid - 4 * 60).let { if (it < -60) Txt.TYPE_EARLY() else if (it > 60) Txt.TYPE_LATE() else Txt.TYPE_MIDDLE() }

    fun level(confidence: Int): String = if (confidence >= 75) Txt.LEVEL_SURE() else if (confidence >= 50) Txt.LEVEL_FAIR() else Txt.LEVEL_GUESS()
}

package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt

/** 某一天的结果。前三种计入应做次数，请假和改期不计。 */
enum class Outcome(val label: String) {
    ON_TIME("按时"), LATE("补做"), MISSED("缺勤"), LEAVE("请假"), MOVED("改期");

    val due: Boolean get() = this <= MISSED
}

/** 未完成的记录。任务会推进到下一次，需要单独保存。 */
data class Mark(
    val id: String,
    val taskId: String,
    val series: String,
    val title: String,
    val day: LocalDate,
    val time: LocalTime?,
    val outcome: Outcome,
    val must: Boolean = false,
    /** 一天多次的任务单独统计。 */
    val hourly: Boolean = false,
    /** 因推进到这一天而产生，撤销时据此删除。 */
    val to: LocalDate? = null,
) {
    companion object {
        fun of(t: Task, at: LocalDateTime, outcome: Outcome, to: LocalDate? = null): Mark {
            val series = t.series ?: t.id
            val time = if (t.time == null) null else at.toLocalTime()
            return Mark("$series@${at.toLocalDate()}${time?.let { "T$it" } ?: ""}", t.id, series, t.title, at.toLocalDate(), time, outcome, t.must, t.repeat?.intraday == true, to)
        }
    }
}

/** 明细的一行。 */
data class Entry(
    val id: String,
    val taskId: String,
    val series: String,
    val title: String,
    val day: LocalDate,
    val time: LocalTime?,
    val outcome: Outcome,
    val must: Boolean,
    val hourly: Boolean,
    val doneAt: LocalDateTime? = null,
    /** 比计划结束时间晚的分钟数，提前为负，未定时间为 null。 */
    val delayMin: Int? = null,
    /** 仍在清单里，可以直接勾选，不需要补签。 */
    val open: Boolean = false,
)

/** 一晚的锁屏记录，[day] 是入睡那天。 */
data class Night(val day: LocalDate, val locks: Int, val awakeSec: Int, val last: LocalTime?)

object Attendance {
    const val MADE_UP_DAYS = 2
    const val LEAVE_DAYS = 7
    private const val GRACE_MIN = 30

    /** 重复任务推进到 [to] 之前漏掉的每一次。 */
    fun passed(task: Task, to: LocalDateTime, zone: ZoneId): List<Mark> {
        val rule = task.repeat ?: return emptyList()
        val day = task.date ?: return emptyList()
        // 临时调整的当天按调整后的时间记，之后按原定
        val plain = task.regular()
        return generateSequence(day.atTime(plain.time ?: LocalTime.MIDNIGHT)) { rule.next(it) }.takeWhile { it < to }.take(400)
            .filter { counts(task, it.toLocalDate(), zone) }
            .map { if (it.toLocalDate() == day) Mark.of(task, day.atTime(task.time ?: LocalTime.MIDNIGHT), Outcome.MISSED) else Mark.of(plain, it, Outcome.MISSED) }.toList()
    }

    /** 创建时就已过期的不计。 */
    fun counts(t: Task, day: LocalDate, zone: ZoneId): Boolean = t.createdAt <= 0 || day >= Instant.ofEpochMilli(t.createdAt).atZone(zone).toLocalDate()

    /** 合并完成、未完成和已记录的条目，从新到旧。导入时已过期的不计。 */
    fun entries(tasks: List<Task>, marks: List<Mark>, today: LocalDate, zone: ZoneId): List<Entry> {
        val out = LinkedHashMap<String, Entry>()
        for (m in marks) out[m.id] = Entry(m.id, m.taskId, m.series, m.title, m.day, m.time, m.outcome, m.must, m.hourly)
        for (t in tasks) {
            val day = t.date ?: continue
            if (!counts(t, day, zone)) continue
            val time = t.time
            val done = t.doneAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() }
            if (done == null && day >= today) continue
            // 按签到那天计算，跨零点完成的不算补做
            val begun = t.startedAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
            val outcome = if (done == null) Outcome.MISSED else if ((begun ?: done.toLocalDate()) <= day) Outcome.ON_TIME else Outcome.LATE
            val delay = if (done == null || time == null) null else ChronoUnit.MINUTES.between(day.atTime(time).plusMinutes((t.durationMin ?: 30).toLong()), done).toInt()
            val id = Mark.of(t, day.atTime(time ?: LocalTime.MIDNIGHT), outcome).id
            out[id] = Entry(id, t.id, t.series ?: t.id, t.title, day, time, outcome, t.must, t.repeat?.intraday == true, done, delay, open = done == null)
        }
        return out.values.sortedWith(compareByDescending<Entry> { it.day }.thenByDescending { it.time ?: LocalTime.MIN })
    }

    fun punctual(e: Entry): Boolean = e.outcome == Outcome.ON_TIME && (e.delayMin ?: 0) <= GRACE_MIN

    /** 次日内可以补签。 */
    fun canMakeUp(e: Entry, today: LocalDate): Boolean = e.outcome == Outcome.MISSED && e.day >= today.minusDays(MADE_UP_DAYS.toLong())
    fun canLeave(e: Entry, today: LocalDate): Boolean = e.outcome == Outcome.MISSED && e.day >= today.minusDays(LEAVE_DAYS.toLong())
}

data class Count(val onTime: Int = 0, val late: Int = 0, val missed: Int = 0, val leave: Int = 0, val moved: Int = 0) {
    val due: Int get() = onTime + late + missed
    val done: Int get() = onTime + late

    /** 缺勤率，0 到 100，无应做任务为 null。 */
    val absence: Int? get() = percent(missed, due)

    companion object {
        fun of(entries: Iterable<Entry>): Count {
            val n = entries.groupingBy { it.outcome }.eachCount()
            return Count(n[Outcome.ON_TIME] ?: 0, n[Outcome.LATE] ?: 0, n[Outcome.MISSED] ?: 0, n[Outcome.LEAVE] ?: 0, n[Outcome.MOVED] ?: 0)
        }

        fun percent(part: Int, all: Int): Int? = if (all == 0) null else (part * 100f / all).roundToInt()
    }
}

/** 单个任务的考勤，重复任务合并为一个。 */
data class ItemStat(
    val series: String,
    val title: String,
    val count: Count,
    val streak: Int,
    val missing: Int,
    val hourly: Boolean,
    /** 最近几次的结果，从旧到新。 */
    val recent: List<Outcome>,
)

enum class DayPart(val label: String, val from: Int) {
    MORNING("早上", 5), FORENOON("上午", 9), AFTERNOON("下午", 12), EVENING("晚上", 18);

    companion object {
        fun of(t: LocalTime): DayPart = entries.lastOrNull { t.hour >= it.from } ?: EVENING
    }
}

/** 统计区间，含两端。 */
data class Period(val from: LocalDate, val to: LocalDate) {
    val days: Int get() = (to.toEpochDay() - from.toEpochDay()).toInt() + 1
    operator fun contains(day: LocalDate): Boolean = day in from..to

    /** 等长的前一段，用于比较。 */
    fun before(): Period = Period(from.minusDays(days.toLong()), from.minusDays(1))

    /**
     * 不能从日期推断：7 号的“近 7 天”和“本月”是同一段。
     */
    fun back(today: LocalDate, monthly: Boolean = false): Period = if (monthly) month(YearMonth.from(from).minusMonths(1), today) else before()

    /** 后一段，已到今天为 null。 */
    fun next(today: LocalDate, monthly: Boolean = false): Period? = when {
        to >= today -> null
        monthly -> month(YearMonth.from(from).plusMonths(1), today)
        to.plusDays(days.toLong()) > today -> last(days, today)
        else -> Period(to.plusDays(1), to.plusDays(days.toLong()))
    }

    companion object {
        fun last(days: Int, today: LocalDate) = Period(today.minusDays(days - 1L), today)
        fun month(m: YearMonth, today: LocalDate) = Period(m.atDay(1), minOf(m.atEndOfMonth(), maxOf(today, m.atDay(1))))
    }
}

data class Slot(val day: DayOfWeek, val part: DayPart, val count: Count)

data class DayStat(val day: LocalDate, val count: Count, val focusMin: Int, val night: Night?)

data class FocusStat(val minutes: Int, val rounds: Int, val longest: Int, val days: Int) {
    val average: Int get() = if (rounds == 0) 0 else minutes / rounds
}

data class Report(
    val period: Period,
    val count: Count,
    val before: Count,
    val must: Count,
    /** 有计划时间的任务中，准时数和完成数。 */
    val punctual: Int,
    val timed: Int,
    /** 未准时的平均延迟，分钟。 */
    val delay: Int?,
    /** 截至区间末尾的连续全勤天数，没有安排的日子跳过。 */
    val fullDays: Int,
    val bestFullDays: Int,
    val days: List<DayStat>,
    val items: List<ItemStat>,
    val slots: List<Slot>,
    val entries: List<Entry>,
    val focus: FocusStat,
    val focusBefore: Int,
    val nights: List<Night>,
) {
    /** 与前一段相比缺勤率变化的百分点，两边样本都足够才有值。 */
    val change: Int? get() = count.absence?.let { a -> before.absence?.takeIf { before.due >= 3 && count.due >= 3 }?.let { a - it } }

    /** 最容易缺勤的时段，至少出现三次且缺两次。分母加 2 以抑制小样本。 */
    val worst: Slot? get() = slots.filter { it.count.due >= 3 && it.count.missed >= 2 }.maxByOrNull { it.count.missed / (it.count.due + 2f) }
}

/** 统计页可选的指标，[about] 是计算说明。 */
enum class Figure(val label: String, val about: String) {
    PUNCTUAL("准点率", "定了几点的事里，当天做完、而且没比计划结束晚过 30 分钟的占多少。没写时长的按 30 分钟算。"),
    MUST("必做完成率", "设为必做的事，最后做完了多少，隔天补做的也算。"),
    FULL("连续全勤", "连着几天一件没缺。没安排的日子不算，也不打断。"),
    DELAY("平均拖延", "没准点做完的那些，平均晚了多久。"),
    FOCUS("专注", "每一轮专注的时长加起来，不到 3 分钟的不算。"),
    NIGHTS("夜里又拿起手机", "睡觉时间里每亮屏一分钟会被锁一次，这里是一共锁了几次。"),
    MOVED("改期", "没到那天就往后挪的次数，不算缺勤。过期以后再改，原来那天仍然算缺勤。"),
    LEAVE("请假", "跳过的和事后算请假的，不进缺勤率。"),
}

sealed interface Fix {
    data class Edit(val series: String) : Fix
    data class At(val day: DayOfWeek, val part: DayPart) : Fix
    data object Tardy : Fix
    data object Moved : Fix
    data object Nights : Fix
    data object Bed : Fix
}

data class Tip(val text: String, val fix: Fix? = null)

object Stats {
    fun report(entries: List<Entry>, trees: List<Tree>, nights: List<Night>, period: Period, zone: ZoneId): Report {
        val before = period.before()
        val known = entries.filter { it.day <= period.to }
        val main = known.filter { !it.hourly }
        val mine = main.filter { it.day in period }
        val byDay = mine.groupBy { it.day }
        fun dayOf(t: Tree) = Instant.ofEpochMilli(t.startedAt).atZone(zone).toLocalDate()
        val rounds = trees.filter { dayOf(it) in period }
        val planted = rounds.groupBy(::dayOf)
        val sleep = nights.associateBy { it.day }
        val timed = mine.filter { it.delayMin != null }
        val tardy = timed.filterNot(Attendance::punctual).mapNotNull { it.delayMin?.takeIf { m -> m > 0 } }
        val (now, best) = fullDays(main)
        return Report(
            period, Count.of(mine), Count.of(main.filter { it.day in before }), Count.of(mine.filter { it.must }),
            timed.count(Attendance::punctual), timed.size, tardy.takeIf { it.isNotEmpty() }?.average()?.roundToInt(),
            now, best,
            generateSequence(period.from) { it.plusDays(1) }.takeWhile { it <= period.to }.map { d ->
                DayStat(d, Count.of(byDay[d].orEmpty()), (planted[d].orEmpty().sumOf { it.spentMs } / 60_000).toInt(), sleep[d])
            }.toList(),
            items(known.filter { it.day in period }, known),
            mine.filter { it.time != null && it.outcome.due }.groupBy { it.day.dayOfWeek to DayPart.of(it.time!!) }.map { (k, v) -> Slot(k.first, k.second, Count.of(v)) },
            known.filter { it.day in period },
            FocusStat((rounds.sumOf { it.spentMs } / 60_000).toInt(), rounds.size, rounds.maxOfOrNull { it.minutes } ?: 0, planted.size),
            (trees.filter { dayOf(it) in before }.sumOf { it.spentMs } / 60_000).toInt(),
            nights.filter { it.day in period }.sortedBy { it.day },
        )
    }

    /** 缺勤多的在前。连续次数基于全部历史。 */
    private fun items(shown: List<Entry>, all: List<Entry>): List<ItemStat> {
        val history = all.groupBy { it.series }
        return shown.groupBy { it.series }.mapNotNull { (id, list) ->
            val count = Count.of(list)
            if (count.due + count.leave == 0) return@mapNotNull null
            val real = history.getValue(id).filter { it.outcome != Outcome.LEAVE && it.outcome != Outcome.MOVED }
            ItemStat(
                id, list.first().title, count,
                real.takeWhile { it.outcome != Outcome.MISSED }.size, real.takeWhile { it.outcome == Outcome.MISSED }.size,
                list.first().hourly, list.filter { it.outcome != Outcome.MOVED }.take(10).map { it.outcome }.reversed(),
            )
        }.sortedWith(compareByDescending<ItemStat> { it.count.missed }.thenByDescending { it.count.absence ?: -1 }.thenByDescending { it.count.due })
    }

    private fun fullDays(entries: List<Entry>): Pair<Int, Int> {
        val days = entries.filter { it.outcome.due }.groupBy { it.day }.toSortedMap().values.map { d -> d.none { it.outcome == Outcome.MISSED } }
        var best = 0
        var run = 0
        for (full in days) {
            run = if (full) run + 1 else 0
            best = maxOf(best, run)
        }
        return run to best
    }

    /** 最多三条建议，样本不足的不给。 */
    fun advice(r: Report): List<Tip> = buildList {
        r.items.filter { !it.hourly && it.missing >= 3 }.maxByOrNull { it.missing }?.let { add(Tip("「${it.title}」连着 ${it.missing} 次没做。先把它改小，比如只做 10 分钟，或者换个时间。", Fix.Edit(it.series))) }
        r.worst?.let { s -> add(Tip("${CN_DAY[s.day.ordinal]}${s.part.label}最容易缺，${s.count.due} 次里缺了 ${s.count.missed} 次。别把要紧的事排在这时候。", Fix.At(s.day, s.part))) }
        val delay = r.delay
        if (r.timed >= 4 && delay != null && r.punctual * 2 < r.timed) add(Tip("做完的事有一半以上拖过了点，平均晚 ${span(delay)}。开始时间往后挪一点，或者把预备提醒提早。", Fix.Tardy))
        if (size < 3 && r.count.moved >= 4) add(Tip("改期了 ${r.count.moved} 次。一改再改的事，拆小一点，或者干脆删掉。", Fix.Moved))
        val late = r.nights.filter { it.locks >= 5 }
        if (size < 3 && late.size >= 2) add(Tip("有 ${late.size} 个晚上锁屏后还在反复拿起手机，充电线放到够不着的地方试试。", Fix.Nights))
        if (size < 3) r.change?.let { c -> if (c <= -5) add(Tip("缺勤率比上一段低了 ${-c} 个百分点，照这样继续。")) }
    }.take(3)

    /** 周报，[sunday] 是上周最后一天。没有应做任务时不发。 */
    fun weekly(entries: List<Entry>, trees: List<Tree>, nights: List<Night>, sunday: LocalDate, goal: Int, zone: ZoneId): Brief? {
        val r = report(entries, trees, nights, Period.last(7, sunday), zone)
        val rate = r.count.absence ?: return null
        val change = r.change
        val lines = listOfNotNull(
            "该做 ${r.count.due} 件，缺了 ${r.count.missed} 件" + if (r.count.late > 0) "，补做 ${r.count.late} 件" else "",
            if (change == null || change == 0) null else if (change > 0) "比前一周高了 $change 个百分点" else "比前一周低了 ${-change} 个百分点",
            r.items.firstOrNull { !it.hourly && it.count.missed > 0 }?.let { "缺得最多：${it.title}，${it.count.due} 次缺 ${it.count.missed} 次" },
            r.items.filter { !it.hourly && it.streak >= 3 }.maxByOrNull { it.streak }?.let { "最稳：${it.title}，连续 ${it.streak} 次" },
            if (r.focus.minutes > 0) "专注 ${span(r.focus.minutes)}" else null,
        ) + advice(r).take(1).map { it.text }
        return Brief(if (rate <= goal) "上周缺勤率 $rate%，达标了" else "上周缺勤率 $rate%，目标是 $goal%", lines)
    }

    /** 到点提醒里附加的一句，依据最近的连续完成或缺勤。 */
    fun pressure(entries: List<Entry>, task: Task): String? {
        if (task.repeat == null || task.repeat.intraday) return null
        val mine = entries.filter { it.series == (task.series ?: task.id) && it.outcome.due && it.day < (task.date ?: return null) }
        val missing = mine.takeWhile { it.outcome == Outcome.MISSED }.size
        val streak = mine.takeWhile { it.outcome != Outcome.MISSED }.size
        return if (missing >= 2) "已经连着 $missing 次没做了。" else if (missing == 1) "上次没做，这次别再缺。" else if (streak >= 3) "已经连续 $streak 次，别断在今天。" else null
    }

    fun span(m: Int): String = if (m < 60) "$m 分钟" else if (m % 60 == 0) "${m / 60} 小时" else "${m / 60} 小时 ${m % 60} 分"

    fun csv(entries: List<Entry>): String = entries.joinToString("\r\n", "﻿日期,星期,时间,事项,结果,必做,完成时间,晚了(分钟)\r\n", "\r\n") { e ->
        listOf(
            e.day.toString(), CN_DAY[e.day.dayOfWeek.ordinal], e.time?.let { "%02d:%02d".format(it.hour, it.minute) }.orEmpty(), e.title, e.outcome.label, if (e.must) "是" else "",
            e.doneAt?.let { "%s %02d:%02d".format(it.toLocalDate(), it.hour, it.minute) }.orEmpty(), e.delayMin?.takeIf { it > 0 }?.toString().orEmpty(),
        ).joinToString(",") { Csv.cell(it) }
    }

    private val CN_DAY = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
}

/** 从守护进程日志统计每晚锁屏次数。日志只有月日，没有年份。 */
object NightLog {
    private val line = Regex("(\\d{2})-(\\d{2}) (\\d{2}):(\\d{2}):\\d{2} (.*)")
    private val lock = Regex("强制锁屏（已亮屏 (\\d+)s）")

    fun parse(text: String, today: LocalDate): List<Night> {
        val nights = sortedMapOf<LocalDate, Night>()
        // 日志被截断、看不到开头时无法判断类型
        var sleeping = false
        for (raw in text.lineSequence()) {
            val m = line.matchEntire(raw.trim()) ?: continue
            val (mo, d, h, mi, what) = m.destructured
            val date = runCatching { LocalDate.of(today.year, mo.toInt(), d.toInt()) }.getOrNull()?.let { if (it > today.plusDays(1)) it.minusYears(1) else it } ?: continue
            val at = date.atTime(h.toInt(), mi.toInt())
            val night = at.minusHours(12).toLocalDate()
            when {
                what.startsWith("锁定（sleep") -> {
                    sleeping = true
                    if (night !in nights) nights[night] = Night(night, 0, 0, null)
                }
                what.startsWith("锁定（") || what.startsWith("到点恢复") -> sleeping = false
                sleeping -> lock.find(what)?.let { x ->
                    val n = nights[night] ?: Night(night, 0, 0, null)
                    nights[night] = n.copy(locks = n.locks + 1, awakeSec = n.awakeSec + x.groupValues[1].toInt(), last = at.toLocalTime())
                }
            }
        }
        return nights.values.toList()
    }
}

package moe.ouom.kantodo.core

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit

enum class RepeatUnit { MINUTE, HOUR, DAY, WEEK, MONTH, YEAR }

/** 排除的日子，[label] 为其名称。调休上班的周末算工作日，见 [WorkCalendar]。 */
enum class Except(private val key: Txt?) {
    NONE(null), WORKDAY(Txt.EXCEPT_WORKDAYS), REST(Txt.EXCEPT_DAYS_OFF), HOLIDAY(Txt.EXCEPT_HOLIDAYS);

    val label: String get() = key?.invoke().orEmpty()

    fun allows(d: LocalDate): Boolean = when (this) {
        NONE -> true
        WORKDAY -> !WorkCalendar.workday(d)
        REST -> WorkCalendar.workday(d)
        HOLIDAY -> WorkCalendar.holiday(d) == null
    }
}

/** 每周、每月的任务落在被排除的日子时：跳过、顺延或提前。 */
enum class Shift { SKIP, LATER, EARLIER }

/** 每月第几个星期几。[nth] 是 1 到 5，-1 表示最后一个。 */
data class NthWeekday(val nth: Int, val day: DayOfWeek)

/**
 * 按分钟、小时重复时只在 [from] 到 [to] 之间触发，次日从 [from] 重新开始。
 */
data class Repeat(
    val unit: RepeatUnit,
    val every: Int = 1,
    val weekdays: Set<DayOfWeek> = emptySet(),
    /** 每月的日期，-1 为最后一天。31 在小月落到月底。 */
    val monthDays: Set<Int> = emptySet(),
    val nth: NthWeekday? = null,
    val until: LocalDate? = null,
    val from: LocalTime = DAY_START,
    val to: LocalTime = DAY_END,
    val except: Except = Except.NONE,
    val shift: Shift = Shift.SKIP,
) {
    init {
        require(every in 1..MAX_EVERY)
    }

    val intraday: Boolean get() = unit == RepeatUnit.MINUTE || unit == RepeatUnit.HOUR

    /** 每周、每月固定某天的规则才支持顺延或提前。 */
    val shiftable: Boolean get() = unit == RepeatUnit.WEEK || unit == RepeatUnit.MONTH
    internal val shifts: Boolean get() = shiftable && except != Except.NONE && shift != Shift.SKIP

    /** 未写具体日期时用首次日期补全，避免漂移。 */
    fun anchoredTo(date: LocalDate): Repeat = when {
        unit == RepeatUnit.WEEK && weekdays.isEmpty() -> copy(weekdays = setOf(date.dayOfWeek))
        unit == RepeatUnit.MONTH && monthDays.isEmpty() && nth == null -> copy(monthDays = setOf(date.dayOfMonth))
        else -> this
    }

    fun firstOnOrAfter(date: LocalDate): LocalDate {
        if (!shifts && allows(date)) return date
        if (!shifts) return generateSequence(date) { it.plusDays(1) }.take(400).firstOrNull(::allows) ?: date
        return generateSequence(date.minusDays(MAX_SHIFT)) { it.plusDays(1) }.take(400).filter(::plain).mapNotNull(::land).firstOrNull { it >= date } ?: date
    }

    private fun allows(d: LocalDate): Boolean = plain(d) && except.allows(d)

    /** 不考虑排除时，规则是否包含这一天。 */
    private fun plain(d: LocalDate): Boolean = when (unit) {
        RepeatUnit.MONTH -> if (monthDays.isEmpty() && nth == null) true else d in daysOf(YearMonth.from(d))
        else -> weekdays.isEmpty() || d.dayOfWeek in weekdays
    }

    /** [base] 实际落在哪天，跳过时为 null。 */
    private fun land(base: LocalDate): LocalDate? = when {
        except.allows(base) -> base
        !shifts -> null
        else -> generateSequence(base) { it.plusDays(if (shift == Shift.LATER) 1 else -1) }.take(MAX_SHIFT.toInt()).firstOrNull(except::allows)
    }

    /** 由实际日期还原规则日期，否则隔周、隔月的规则会逐次偏移。 */
    private fun origin(date: LocalDate): LocalDate =
        (0..MAX_SHIFT).asSequence().flatMap { sequenceOf(date.minusDays(it), date.plusDays(it)) }.firstOrNull { plain(it) && land(it) == date } ?: date

    /** 下一次，超过截止日期为 null。 */
    fun next(at: LocalDateTime): LocalDateTime? {
        if (!intraday) return nextDate(at.toLocalDate())?.atTime(at.toLocalTime())
        val step = if (unit == RepeatUnit.HOUR) every * 60L else every.toLong()
        val same = at.plusMinutes(step)
        val n = if (same.toLocalDate() == at.toLocalDate() && same.toLocalTime() <= to) same
        else firstOnOrAfter(at.toLocalDate().plusDays(1)).atTime(from)
        return n.takeIf { until == null || it.toLocalDate() <= until }
    }

    fun nextDate(date: LocalDate): LocalDate? {
        var base = if (shifts) origin(date) else date
        repeat(MAX_TRY) {
            base = after(base) ?: return null
            val d = land(base)
            if (d != null && d > date) return d.takeIf { until == null || it <= until }
            if (until != null && base > until.plusDays(MAX_SHIFT)) return null
        }
        return null
    }

    private fun after(date: LocalDate): LocalDate? {
        return when (unit) {
            RepeatUnit.MINUTE, RepeatUnit.HOUR -> firstOnOrAfter(date.plusDays(1))
            RepeatUnit.DAY -> firstOnOrAfter(date.plusDays(every.toLong()))
            RepeatUnit.WEEK -> {
                val days = weekdays.ifEmpty { setOf(date.dayOfWeek) }
                val monday = date.minusDays(date.dayOfWeek.ordinal.toLong())
                days.filter { it > date.dayOfWeek }.minOrNull()?.let { monday.plusDays(it.ordinal.toLong()) }
                    ?: monday.plusWeeks(every.toLong()).plusDays(days.min().ordinal.toLong())
            }
            RepeatUnit.MONTH -> {
                val month = YearMonth.from(date)
                val rule = anchoredTo(date)
                rule.daysOf(month).firstOrNull { it > date }
                    ?: (1..MAX_SKIP).firstNotNullOfOrNull { rule.daysOf(month.plusMonths(it.toLong() * every)).firstOrNull() }
                    ?: return null
            }
            RepeatUnit.YEAR -> date.plusYears(every.toLong())
        }
    }

    private fun daysOf(month: YearMonth): List<LocalDate> {
        val n = nth
        if (n != null) {
            val all = (1..month.lengthOfMonth()).map(month::atDay).filter { it.dayOfWeek == n.day }
            return listOfNotNull(if (n.nth < 0) all.last() else all.getOrNull(n.nth - 1))
        }
        return monthDays.map { if (it < 0) month.atEndOfMonth() else month.atDay(it.coerceAtMost(month.lengthOfMonth())) }.distinct().sorted()
    }

    /** 从 [start]（含）起的前几次，用于预览。 */
    fun preview(start: LocalDateTime, count: Int): List<LocalDateTime> = generateSequence(start) { next(it) }.take(count).toList()

    /** [start] 起两个月内首个影响该规则的假期。 */
    fun holidayAhead(start: LocalDate): Holiday? {
        if (except != Except.REST && except != Except.HOLIDAY) return null
        return WorkCalendar.upcoming(start, 60).find { h ->
            (until == null || h.from <= until) && generateSequence(h.from) { it.plusDays(1) }.takeWhile { it <= h.to }.any { it >= start && plain(it) && (except == Except.HOLIDAY || it.dayOfWeek < DayOfWeek.SATURDAY) }
        }
    }

    /** 排除后几乎不会触发，例如“每周六”又排除休息日。 */
    fun rare(start: LocalDate): Boolean {
        if (except == Except.NONE || shifts || unit == RepeatUnit.YEAR) return false
        val open = copy(until = null)
        val usual = copy(except = Except.NONE, until = null)
        fun third(r: Repeat): LocalDate? = generateSequence(r.firstOnOrAfter(start)) { r.nextDate(it) }.elementAtOrNull(2)
        val a = third(open) ?: return true
        val b = third(usual) ?: return false
        return ChronoUnit.DAYS.between(start, a) > 4 * ChronoUnit.DAYS.between(start, b) + 14
    }

    /** 次数换算成截止日期。 */
    fun limitedTo(times: Int, start: LocalDate): Repeat {
        if (intraday) return this
        val open = copy(until = null)
        return copy(until = generateSequence(start) { open.nextDate(it) }.take(times.coerceIn(1, 2000)).last())
    }

    /** 文字描述。 */
    val text: String
        get() {
            if (unit == RepeatUnit.DAY && every == 1 && weekdays.isEmpty()) {
                if (except == Except.REST) return Txt.EVERY_WORKDAY()
                if (except == Except.WORKDAY) return Txt.EVERY_DAY_OFF()
            }
            val base = when (unit) {
                RepeatUnit.MINUTE -> Qty.EVERY_N_MINUTES(every)
                RepeatUnit.HOUR -> if (every == 1) Txt.EVERY_HOUR() else Qty.EVERY_N_HOURS(every)
                RepeatUnit.DAY -> if (every == 1) Txt.EVERY_DAY() else Qty.EVERY_N_DAYS(every)
                RepeatUnit.WEEK -> when {
                    every == 1 && weekdays.size == 7 -> Txt.EVERY_DAY()
                    every == 1 && weekdays == WEEKEND -> Txt.EVERY_WEEKEND()
                    weekdays.isEmpty() -> if (every == 1) Txt.EVERY_WEEK() else Qty.EVERY_N_WEEKS(every)
                    every == 1 -> Txt.EVERY_WEEK_ON(dayNames())
                    else -> Txt.N_WEEKS_ON(Qty.EVERY_N_WEEKS(every), dayNames())
                }
                RepeatUnit.MONTH -> {
                    val months = if (every == 1) Txt.EVERY_MONTH() else Qty.EVERY_N_MONTHS(every)
                    when {
                        nth != null -> Txt.MONTH_ON(months, NTH.getValue(nth.nth)(dayIn(nth.day, TextStyle.FULL_STANDALONE)))
                        monthDays.isEmpty() -> months
                        else -> Txt.MONTH_ON(months, listing(monthDays.filter { it > 0 }.sorted().map { Txt.MONTH_DAY(it) } + monthDays.filter { it < 0 }.map { Txt.MONTH_LAST_DAY() }))
                    }
                }
                RepeatUnit.YEAR -> if (every == 1) Txt.EVERY_YEAR() else Qty.EVERY_N_YEARS(every)
            }
            return clauses(
                base,
                if (unit != RepeatUnit.WEEK && weekdays.isNotEmpty()) Txt.ONLY_ON(dayNames()) else null,
                when {
                    except == Except.NONE -> null
                    !shifts -> Txt.EXCEPT_SKIP(except.label)
                    shift == Shift.LATER -> Txt.EXCEPT_LATER(except.label)
                    else -> Txt.EXCEPT_EARLIER(except.label)
                },
            )
        }

    /** 连续四天以上写成区间。 */
    private fun dayNames(): String {
        val days = weekdays.sorted()
        fun name(d: DayOfWeek) = dayIn(d, TextStyle.SHORT_STANDALONE)
        return if (days.size in 4..6 && days.last().ordinal - days.first().ordinal == days.size - 1) Txt.DAY_RANGE(name(days.first()), name(days.last()))
        else listing(days.map(::name))
    }

    /** 中文的“周”写在模板里，这里只取一个字。 */
    private fun dayIn(d: DayOfWeek, style: TextStyle) = if (Words.chinese) CN_WEEK[d.ordinal].toString() else d.getDisplayName(style, Words.current.locale)

    /** RRULE，用于存储和导出。 */
    fun toRule(): String = buildList {
        add("FREQ=" + FREQ.getValue(unit))
        if (every > 1) add("INTERVAL=$every")
        nth?.let { add("BYDAY=${it.nth}${DAY_CODES[it.day.ordinal]}") }
        if (weekdays.isNotEmpty()) add("BYDAY=" + weekdays.sorted().joinToString(",") { DAY_CODES[it.ordinal] })
        if (monthDays.isNotEmpty()) add("BYMONTHDAY=" + monthDays.sorted().joinToString(","))
        until?.let { add("UNTIL=" + it.format(BASIC)) }
        if (except != Except.NONE) add("X-EXCEPT=$except")
        if (except != Except.NONE && shift != Shift.SKIP) add("X-SHIFT=$shift")
        if (intraday && from != DAY_START) add("X-FROM=%02d%02d".format(from.hour, from.minute))
        if (intraday && to != DAY_END) add("X-TO=%02d%02d".format(to.hour, to.minute))
    }.joinToString(";")

    companion object {
        const val MAX_EVERY = 999
        private const val MAX_SKIP = 48
        private const val MAX_SHIFT = 15L
        private const val MAX_TRY = 400
        val DAY_START: LocalTime = LocalTime.of(9, 0)
        val DAY_END: LocalTime = LocalTime.of(21, 0)
        val WORKDAYS: Set<DayOfWeek> = (1..5).map(DayOfWeek::of).toSet()
        val WEEKEND: Set<DayOfWeek> = setOf(DayOfWeek.SATURDAY, DayOfWeek.SUNDAY)
        /** 必须放在 [DAY_START] 之后初始化。工作日以放假安排为准。 */
        val WORKING: Repeat = Repeat(RepeatUnit.DAY, except = Except.REST)
        val RESTING: Repeat = Repeat(RepeatUnit.DAY, except = Except.WORKDAY)
        private val NTH = mapOf(1 to Txt.NTH_FIRST, 2 to Txt.NTH_SECOND, 3 to Txt.NTH_THIRD, 4 to Txt.NTH_FOURTH, 5 to Txt.NTH_FIFTH, -1 to Txt.NTH_LAST)
        private const val CN_WEEK = "一二三四五六日"
        private val BASIC = DateTimeFormatter.BASIC_ISO_DATE
        private val DAY_CODES = listOf("MO", "TU", "WE", "TH", "FR", "SA", "SU")
        private val FREQ = mapOf(
            RepeatUnit.MINUTE to "MINUTELY", RepeatUnit.HOUR to "HOURLY", RepeatUnit.DAY to "DAILY",
            RepeatUnit.WEEK to "WEEKLY", RepeatUnit.MONTH to "MONTHLY", RepeatUnit.YEAR to "YEARLY",
        )

        /** 解析 RRULE，[start] 用来把 COUNT 换成截止日期。无法识别返回 null。 */
        fun parseRule(rule: String, start: LocalDate? = null): Repeat? {
            val m = rule.trim().removePrefix("RRULE:").split(';').mapNotNull {
                val i = it.indexOf('=')
                if (i <= 0) null else it.substring(0, i).uppercase() to it.substring(i + 1).uppercase()
            }.toMap()
            val unit = FREQ.entries.find { it.value == m["FREQ"] }?.key ?: return null
            val days = m["BYDAY"]?.split(',').orEmpty().mapNotNull { Regex("([+-]?\\d+)?(MO|TU|WE|TH|FR|SA|SU)").matchEntire(it.trim()) }
            val ordinal = days.firstOrNull { it.groupValues[1].isNotEmpty() }?.groupValues?.get(1)?.toIntOrNull()
                ?: m["BYSETPOS"]?.toIntOrNull()?.takeIf { days.size == 1 }
            fun day(x: MatchResult) = DayOfWeek.of(DAY_CODES.indexOf(x.groupValues[2]) + 1)
            return try {
                val r = Repeat(
                    unit = unit,
                    every = m["INTERVAL"]?.toIntOrNull() ?: 1,
                    weekdays = if (unit == RepeatUnit.MONTH || unit == RepeatUnit.YEAR) emptySet() else days.map(::day).toSet(),
                    monthDays = if (unit != RepeatUnit.MONTH) emptySet() else m["BYMONTHDAY"]?.split(',').orEmpty().mapNotNull { it.toIntOrNull()?.takeIf { d -> d == -1 || d in 1..31 } }.toSet(),
                    nth = if (unit == RepeatUnit.MONTH && ordinal != null && (ordinal == -1 || ordinal in 1..5)) NthWeekday(ordinal, day(days.first())) else null,
                    until = m["UNTIL"]?.take(8)?.let { LocalDate.parse(it, BASIC) },
                    from = m["X-FROM"]?.let(::clock) ?: DAY_START,
                    to = m["X-TO"]?.let(::clock) ?: DAY_END,
                    except = Except.entries.find { it.name == m["X-EXCEPT"] } ?: Except.NONE,
                    shift = Shift.entries.find { it.name == m["X-SHIFT"] } ?: Shift.SKIP,
                )
                val count = m["COUNT"]?.toIntOrNull()
                if (count != null && start != null) r.anchoredTo(start).limitedTo(count, start) else r
            } catch (_: DateTimeException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

        private fun clock(s: String): LocalTime = LocalTime.of(s.take(2).toInt(), s.drop(2).take(2).toInt())
    }
}

/** 重复任务的推进。完成后留下记录并生成下一条，错过的不堆积。 */
object Series {
    /** [done] 之后的下一次，规则结束为 null。 */
    fun nextAfter(done: Task, now: LocalDateTime): Task? {
        val rule = done.repeat ?: return null
        val date = done.date ?: return null
        // 下一次恢复原定时间
        val plain = done.regular()
        val time = plain.time ?: LocalTime.MIDNIGHT
        var at = rule.next(date.atTime(time)) ?: return null
        // 跳过以前错过的；今天已完成，至少从明天开始
        while (if (rule.intraday) at <= now else at.toLocalDate() <= now.toLocalDate()) at = rule.next(at) ?: return null
        val series = done.series ?: done.id
        return plain.copy(
            id = "$series@${at.toLocalDate()}" + if (rule.intraday) "T${at.toLocalTime()}" else "",
            series = series,
            date = at.toLocalDate(),
            time = if (plain.time == null) null else at.toLocalTime(),
            doneAt = null,
            startedAt = null,
        )
    }

    /** 过期的重复任务挪到最近一次，不需要挪时返回原对象。 */
    fun roll(task: Task, now: LocalDateTime): Task {
        // 已签到的跨过零点仍属于昨天
        if (task.done || task.running) return task
        // 当天的临时调整到期，恢复原定
        val plain = task.regular()
        val day = task.date ?: return task
        val rule = task.repeat
        var at = day.atTime(plain.time ?: LocalTime.MIDNIGHT)
        val start = at
        while (rule != null) {
            val n = rule.next(at) ?: break
            if (if (rule.intraday) n > now else n.toLocalDate() > now.toLocalDate()) break
            at = n
        }
        return when {
            at != start -> plain.copy(date = at.toLocalDate(), time = plain.time?.let { at.toLocalTime() })
            // 没有下一次：保留日期，恢复原定时间
            plain !== task && day < now.toLocalDate() -> plain
            else -> task
        }
    }

    /** 尚未生成的后几次。按小时重复的每天只列第一次。 */
    fun upcoming(task: Task, until: LocalDate): List<Task> {
        val rule = task.repeat ?: return emptyList()
        val date = task.date ?: return emptyList()
        if (task.done) return emptyList()
        val plain = task.regular()
        val time = plain.time ?: LocalTime.MIDNIGHT
        return generateSequence(rule.nextDate(date)) { rule.nextDate(it) }.takeWhile { it <= until }.map {
            plain.copy(date = it, time = if (plain.time == null) null else if (rule.intraday) rule.from else time)
        }.toList()
    }

    /** 连续完成次数，今天未完成不算中断。 */
    fun streak(task: Task, all: List<Task>): Int {
        val rule = task.repeat?.takeIf { !it.intraday }?.copy(until = null) ?: return 0
        val id = task.series ?: task.id
        val days = all.filter { it.done && (it.series ?: it.id) == id }.mapNotNull { it.date }.toSortedSet().reversed()
        var count = 0
        var later = if (task.done) null else task.date
        for (d in days) {
            if (later != null && (rule.nextDate(d) ?: later) < later) break
            count++
            later = d
        }
        return count
    }
}

/** 根据标题给出的重复建议，点击后才生效。 */
data class DayHint(val ask: String, val action: String, val repeat: Repeat) {
    companion object {
        fun of(title: String, rule: Repeat?): DayHint? {
            if (rule == null || rule.except != Except.NONE || rule.weekdays.any { it >= DayOfWeek.SATURDAY }) return null
            val daily = rule.intraday || rule.unit == RepeatUnit.DAY
            return when {
                daily && rule.weekdays.isEmpty() && title in Topic.WORK -> DayHint(Txt.HINT_DAYS_OFF(), Txt.HINT_DAYS_OFF_DO(), rule.copy(except = Except.REST))
                rule.unit == RepeatUnit.WEEK && WorkCalendar.observed && (title in Topic.WORK || title in Topic.ROUTINE) -> DayHint(Txt.HINT_HOLIDAY(), Txt.HINT_HOLIDAY_DO(), rule.copy(except = Except.HOLIDAY))
                rule.unit == RepeatUnit.MONTH && rule.nth == null && title in Topic.PAYMENT -> DayHint(Txt.HINT_PAY(), Txt.HINT_PAY_DO(), rule.copy(except = Except.REST, shift = Shift.EARLIER))
                else -> null
            }
        }
    }
}

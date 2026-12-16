package moe.ouom.kantodo.core

import java.time.Instant
import java.time.ZoneId
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 提前多久提醒，单位分钟。[EVENING] 是特殊值：前一天晚上 8 点。 */
object Lead {
    const val EVENING = -1
    val EVENING_TIME: LocalTime = LocalTime.of(20, 0)

    fun weight(lead: Int) = if (lead == EVENING) 14 * 60 else lead

    fun text(lead: Int): String = when {
        lead == EVENING -> Txt.EVENING_BEFORE()
        lead == 0 -> Txt.LEAD_ON_TIME()
        else -> Txt.LEAD_AHEAD(span(lead))
    }

    fun span(minutes: Int): String = when {
        minutes >= 1440 && minutes % 1440 == 0 -> Qty.DAYS(minutes / 1440)
        minutes < 60 -> Txt.MINUTES(minutes)
        minutes % 60 == 0 -> Txt.HOURS(minutes / 60)
        else -> Txt.HOURS_MINUTES(minutes / 60, minutes % 60)
    }
}

enum class Occasion(internal val topic: Topic?, internal val timed: List<Int>, internal val allDay: List<Int>, private val hint: Txt?) {
    FLIGHT(Topic.FLIGHT, listOf(Lead.EVENING, 180), listOf(Lead.EVENING), Txt.TIP_FLIGHT),
    TRAIN(Topic.TRAIN, listOf(Lead.EVENING, 90), listOf(Lead.EVENING), Txt.TIP_TRAIN),
    EXAM(Topic.EXAM, listOf(Lead.EVENING, 60), listOf(Lead.EVENING), Txt.TIP_EXAM),
    DEADLINE(Topic.DEADLINE, listOf(120, 30), listOf(Lead.EVENING), Txt.TIP_DEADLINE),
    APPOINTMENT(Topic.APPOINTMENT, listOf(60), listOf(Lead.EVENING), Txt.TIP_APPOINTMENT),
    MEETING(Topic.MEETING, listOf(15), emptyList(), Txt.TIP_MEETING),
    QUICK(Topic.QUICK, emptyList(), emptyList(), null),
    OTHER(null, listOf(10), emptyList(), Txt.TIP_OTHER),
    ;

    val tip: String get() = hint?.invoke().orEmpty()

    companion object {
        fun of(title: String): Occasion = entries.firstOrNull { it.topic != null && title in it.topic } ?: OTHER
    }
}

/** [FINISH]：签到以后圆环走完的那一刻。存的是序号，新的只能加在最后。 */
enum class AlertKind { PREP, DUE, NUDGE, FINISH }

/** 一次要发的通知。[start] 是任务本身的时间，没写几点的按当天 0 点。 */
data class Alert(val at: LocalDateTime, val kind: AlertKind, val start: LocalDateTime, val lead: Int = 0)

/** 提醒分三段：预备、到点、催促。预备落在睡眠时段时挪到睡前，任务本身就在该时段的除外。 */
object AlertPlan {
    /** 未指定时按任务内容决定提前量。 */
    fun autoLeads(task: Task): List<Int> {
        val occasion = Occasion.of(task.title)
        val rule = task.repeat
        return when {
            rule?.intraday == true -> emptyList()
            task.time == null -> occasion.allDay
            rule != null && (rule.unit == RepeatUnit.DAY || rule.unit == RepeatUnit.WEEK && rule.weekdays.size >= 3) ->
                occasion.timed.filter { it in 0..30 }.ifEmpty { if (occasion == Occasion.QUICK) emptyList() else listOf(10) }
            else -> occasion.timed
        }
    }

    fun leads(task: Task): List<Int> = task.alerts ?: autoLeads(task)

    fun of(task: Task, date: LocalDate, sleep: SleepWindow?, nudge: Boolean = true): List<Alert> {
        val time = task.time
        val start = date.atTime(time ?: LocalTime.MIDNIGHT)
        val prep = leads(task).map { lead ->
            val at = when {
                lead == Lead.EVENING -> date.minusDays(1).atTime(Lead.EVENING_TIME)
                time == null -> date.minusDays((lead / 1440).toLong()).atTime(if (lead >= 1440) Lead.EVENING_TIME else LocalTime.of(9, 0))
                else -> start.minusMinutes(lead.toLong())
            }
            Alert(awake(at, start, sleep), if (time != null && lead == 0) AlertKind.DUE else AlertKind.PREP, start, lead)
        }
        if (time == null) return prep.sortedBy { it.at }.distinctBy { it.at }
        val due = Alert(start, AlertKind.DUE, start)
        val nudges = if (!nudge || task.repeat?.intraday == true || Occasion.of(task.title) == Occasion.QUICK) emptyList()
        else (if (task.must || task.priority == Priority.HIGH) listOf(10L, 30L, 60L) else listOf(15L)).map { start.plusMinutes(it) }
            // 不在睡觉时段催，也不拖到第二天
            .filter { it.toLocalDate() == date && sleep?.contains(it.toLocalTime()) != true }
            .map { Alert(it, AlertKind.NUDGE, start) }
        return (prep.filter { it.at < start } + due + nudges).sortedBy { it.at }.distinctBy { it.at }
    }

    /** [after] 之后的第一个提醒，重复任务会一直往后找。 */
    fun next(task: Task, after: LocalDateTime, sleep: SleepWindow?, nudge: Boolean = true, zone: ZoneId = ZoneId.systemDefault()): Alert? {
        if (task.done) return null
        // 已签到的只在走完时提醒一次
        task.endsAt?.let { end ->
            val at = Instant.ofEpochMilli(end).atZone(zone).toLocalDateTime()
            return if (at > after) Alert(at, AlertKind.FINISH, at) else null
        }
        var date = task.date ?: return null
        val rule = task.repeat
        var at = date.atTime(task.time ?: LocalTime.MIDNIGHT)
        // 当天用调整后的时间，之后的用原定时间
        var plan = task
        repeat(500) {
            val one = if (rule?.intraday == true) plan.copy(time = at.toLocalTime()) else plan
            of(one, date, sleep, nudge).firstOrNull { it.at > after }?.let { return it }
            if (plan.usual != null) {
                plan = plan.regular()
                at = date.atTime(plan.time ?: LocalTime.MIDNIGHT)
            }
            at = rule?.next(at) ?: return null
            date = at.toLocalDate()
        }
        return null
    }

    private fun awake(at: LocalDateTime, start: LocalDateTime, sleep: SleepWindow?): LocalDateTime {
        if (sleep == null || at == start || !sleep.contains(at.toLocalTime()) || sleep.contains(start.toLocalTime())) return at
        val asleep = Math.floorMod(at.toLocalTime().minuteOfDay - sleep.bed, 1440)
        return at.minusMinutes(asleep + 30L)
    }
}

/** 早上和晚上的汇总通知。没有内容就不发。 */
data class Brief(val title: String, val lines: List<String>, val openIds: List<String> = emptyList())

object Briefs {
    fun morningAt(sleep: SleepWindow?): LocalTime = sleep?.wakeTime?.plusMinutes(10) ?: LocalTime.of(8, 0)
    fun eveningAt(sleep: SleepWindow?): LocalTime = sleep?.bedTime?.minusMinutes(60) ?: LocalTime.of(21, 30)

    fun morning(tasks: List<Task>, today: LocalDate, missed: List<String> = emptyList()): Brief {
        val open = tasks.filter { !it.done && it.date == today }.sortedWith(compareBy({ it.time ?: LocalTime.MAX }, { !it.must }))
        val late = tasks.count { !it.done && it.date != null && it.date < today }
        val absent = if (missed.isEmpty()) null else listing(missed.take(3)).let { if (missed.size > 3) Txt.BRIEF_MISSED_MORE(missed.size, it) else Txt.BRIEF_MISSED(missed.size, it) }
        if (open.isEmpty()) return Brief(if (late > 0) Qty.BRIEF_OVERDUE(late) else Txt.BRIEF_EMPTY(), listOfNotNull(absent, Txt.BRIEF_EMPTY_ABOUT()))
        val must = open.count { it.must }
        return Brief(
            if (must > 0) Qty.BRIEF_MUST(open.size, must) else Qty.BRIEF_TODAY(open.size),
            listOfNotNull(absent) + open.take(if (absent == null) 6 else 5).map(::line) + listOfNotNull(if (late > 0) Qty.BRIEF_ALSO_OVERDUE(late) else null),
            open.map { it.id },
        )
    }

    /** [risk] 是各任务最近的表现，拼在任务名后面。 */
    fun evening(tasks: List<Task>, today: LocalDate, focusMinutes: Int, risk: Map<String, String> = emptyMap()): Brief? {
        val mine = tasks.filter { it.date == today }
        val open = mine.filter { !it.done }.sortedWith(compareBy({ !it.must }, { it.time ?: LocalTime.MAX }))
        val done = mine.size - open.size
        val focus = if (focusMinutes > 0) Txt.BRIEF_FOCUSED(focusMinutes) else null
        if (mine.isEmpty()) return null
        if (open.isEmpty()) return Brief(Qty.BRIEF_ALL_DONE(done), listOf(sentences(focus, Txt.REST_EARLY())))
        val must = open.count { it.must }
        return Brief(
            if (must > 0) Qty.BRIEF_MUST_LEFT(must) else Qty.BRIEF_LEFT(open.size),
            open.take(5).map { t -> clauses(line(t), risk[t.id]?.trimEnd('。', '.')) } + listOfNotNull(focus),
            open.filter { it.repeat == null }.map { it.id },
        )
    }

    private fun line(t: Task) = listOfNotNull(t.time?.let { "%02d:%02d".format(it.hour, it.minute) }, t.title).joinToString(" ")
}

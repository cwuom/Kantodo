package moe.ouom.kantodo.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

enum class Priority { NONE, LOW, MEDIUM, HIGH }

data class Task(
    val id: String,
    val title: String,
    val firstStep: String = "",
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val durationMin: Int? = null,
    val must: Boolean = false,
    val priority: Priority = Priority.NONE,
    val tags: List<String> = emptyList(),
    val createdAt: Long = 0,
    val doneAt: Long? = null,
    val note: String = "",
    val repeat: Repeat? = null,
    /** 同一重复任务的各次共用。 */
    val series: String? = null,
    /** 提前提醒的分钟数，见 [Lead]。null 为自动，空列表为不提醒。 */
    val alerts: List<Int>? = null,
    /** 签到时间。有时长的任务签到后满 [durationMin] 才算完成。 */
    val startedAt: Long? = null,
    /** 当天临时调整时保存的原定值，见 [Flex]。 */
    val usual: Usual? = null,
) {
    val done: Boolean get() = doneAt != null

    /** 按原定时间和时长还原，推算下一次时使用。 */
    fun regular(): Task = usual?.let { copy(time = it.time, durationMin = it.durationMin, usual = null) } ?: this

    val lasting: Boolean get() = (durationMin ?: 0) > 0

    val endsAt: Long? get() = startedAt?.let { s -> durationMin?.takeIf { it > 0 }?.let { s + it * 60_000L } }

    val running: Boolean get() = doneAt == null && endsAt != null

    /** 签到后的进度，0 到 1，未签到为 null。 */
    fun progress(now: Long): Float? {
        val from = startedAt ?: return null
        val end = endsAt ?: return null
        return ((now - from).toFloat() / (end - from)).coerceIn(0f, 1f)
    }

    /** 剩余分钟数，向上取整。 */
    fun minutesLeft(now: Long): Int? = endsAt?.let { ((it - now + 59_999) / 60_000).toInt().coerceAtLeast(0) }

    fun doneDate(zone: ZoneId): LocalDate? = doneAt?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
}

/** 每天必做的上限。 */
const val MAX_MUST_PER_DAY = 3

data class TodayPlan(
    val must: List<Task>,
    val overdue: List<Task>,
    val rest: List<Task>,
)

data class DayPlan(val date: LocalDate, val tasks: List<Task>) {
    val totalMinutes: Int get() = tasks.filterNot { it.done }.sumOf { it.durationMin ?: 0 }
}

private val byTime = compareBy<Task>({ it.time ?: LocalTime.MAX }, { -it.priority.ordinal }, { it.createdAt })

object Planner {
    /**
     * 过期和无日期的任务在完成当天仍显示，便于撤销。
     */
    fun today(tasks: List<Task>, today: LocalDate, zone: ZoneId): TodayPlan = TodayPlan(
        must = tasks.filter { it.must && it.date == today }.sortedWith(byTime),
        overdue = tasks.filter { it.date != null && it.date < today && it.openOrDoneOn(today, zone) }
            .sortedWith(compareBy<Task> { it.date }.then(byTime)),
        rest = tasks.filter { !it.must && it.date == today || it.date == null && it.openOrDoneOn(today, zone) }
            .sortedWith(compareBy<Task> { it.done }.then(byTime)),
    )

    private fun Task.openOrDoneOn(day: LocalDate, zone: ZoneId) = !done || doneDate(zone) == day

    /** 当前优先的任务：今天的必做，其次过期，最后其他。 */
    fun queue(plan: TodayPlan): List<Task> = (plan.must + plan.overdue + plan.rest).filterNot { it.done }

    /** 包含重复任务尚未生成的后几次。 */
    fun days(tasks: List<Task>, from: LocalDate, count: Int): List<DayPlan> {
        val last = from.plusDays(count - 1L)
        val byDate = (tasks + tasks.flatMap { Series.upcoming(it, last) }).filter { it.date != null }.groupBy { it.date }
        return (0 until count).map { offset ->
            val day = from.plusDays(offset.toLong())
            DayPlan(day, byDate[day].orEmpty().sortedWith(byTime))
        }
    }

    /** 与 [task] 时间重叠的任务，未写时长按 30 分钟。 */
    fun conflict(tasks: List<Task>, task: Task): Task? {
        val day = task.date ?: return null
        val start = task.time?.minuteOfDay ?: return null
        val end = start + (task.durationMin ?: 30)
        return (tasks + tasks.flatMap { Series.upcoming(it, day) }).firstOrNull {
            it.id != task.id && !it.done && it.date == day && it.repeat?.intraday != true && it.time != null &&
                it.time.minuteOfDay < end && it.time.minuteOfDay + (it.durationMin ?: 30) > start
        }
    }

    /** 当天是否还有必做名额，[editing] 不计入。 */
    fun canAddMust(tasks: List<Task>, day: LocalDate, editing: String? = null): Boolean =
        mustCount(tasks, day, editing) < MAX_MUST_PER_DAY

    fun mustCount(tasks: List<Task>, day: LocalDate, except: String? = null): Int =
        tasks.count { it.must && it.date == day && it.id != except }
}

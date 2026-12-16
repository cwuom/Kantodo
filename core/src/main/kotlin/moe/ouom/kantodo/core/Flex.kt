package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 原定的时间和时长，仅在当天临时调整期间存在。 */
data class Usual(val time: LocalTime?, val durationMin: Int?)

/** 只调整当天的时间或时长，之后的重复仍按原定执行。排在后面的任务可以一起顺延。 */
object Flex {
    /** 从当前时间往后推时，取整到几分钟。 */
    const val STEP = 5

    /** 快捷推后的档位，分钟。 */
    val LATER = listOf(15, 30, 60, 120)

    private const val LAST = 23 * 60 + 59

    /** 仅限今天、未完成、未签到，且不是一天多次的任务。 */
    fun allowed(task: Task, today: LocalDate): Boolean = task.date == today && !task.done && !task.running && task.repeat?.intraday != true

    /** 与原定相同时等于撤销调整。 */
    fun set(task: Task, time: LocalTime?, durationMin: Int?): Task {
        val usual = task.usual ?: Usual(task.time, task.durationMin)
        return task.copy(time = time, durationMin = durationMin, usual = usual.takeIf { time != it.time || durationMin != it.durationMin })
    }

    /** 未到点的从原定时间算，已过点的从当前时间算并取整。不跨天。 */
    fun later(task: Task, now: LocalDateTime, minutes: Int): LocalTime {
        val planned = task.time?.minuteOfDay
        val current = now.toLocalTime().minuteOfDay
        val from = if (planned != null && planned >= current) planned else (current + STEP - 1) / STEP * STEP
        return clock(from + minutes)
    }

    /** 当天排在 [anchor] 之后、可以一起挪的任务，按时间排序。 */
    fun after(tasks: List<Task>, anchor: Task, today: LocalDate): List<Task> {
        val from = anchor.time ?: return emptyList()
        return tasks.filter { it.id != anchor.id && allowed(it, today) && it.time != null && it.time >= from }.sortedBy { it.time }
    }

    /** 修改 [anchor]，[withLater] 为真时后面的任务同幅度移动，不跨天。只返回有变化的任务，[anchor] 在最前。 */
    fun move(tasks: List<Task>, anchor: Task, time: LocalTime?, durationMin: Int?, withLater: Boolean, today: LocalDate): List<Task> {
        val from = anchor.time
        val by = if (from != null && time != null) time.minuteOfDay - from.minuteOfDay else 0
        val rest = if (!withLater || by == 0) emptyList() else after(tasks, anchor, today).mapNotNull { t ->
            set(t, clock(t.time!!.minuteOfDay + by), t.durationMin).takeIf { it != t }
        }
        return listOfNotNull(set(anchor, time, durationMin).takeIf { it != anchor }) + rest
    }

    private fun clock(minute: Int): LocalTime = minute.coerceIn(0, LAST).let { LocalTime.of(it / 60, it % 60) }
}

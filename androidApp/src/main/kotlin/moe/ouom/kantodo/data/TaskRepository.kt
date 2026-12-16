package moe.ouom.kantodo.data

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.ouom.kantodo.core.Attendance
import moe.ouom.kantodo.core.Entry
import moe.ouom.kantodo.core.Mark
import moe.ouom.kantodo.core.Night
import moe.ouom.kantodo.core.Outcome
import moe.ouom.kantodo.core.Series
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.notify.Reminders

class TaskRepository(private val dao: TaskDao, private val marks: MarkDao, private val reminders: Reminders) {
    val tasks: Flow<List<Task>> = dao.observe().map { rows -> rows.map { it.toTask() } }
    val marked: Flow<List<Mark>> = marks.observe().map { rows -> rows.map { it.toMark() } }
    val nights: Flow<List<Night>> = marks.observeNights().map { rows -> rows.map { it.toNight() } }
    private val writing = Mutex()
    private val zone get() = ZoneId.systemDefault()

    suspend fun get(id: String): Task? = dao.get(id)?.toTask()
    suspend fun all(): List<Task> = dao.all().map { it.toTask() }

    suspend fun save(task: Task) = saveAll(listOf(task))

    /** [moved] 表示主动改日期，重复任务也记一笔改期。 */
    suspend fun saveAll(tasks: List<Task>, moved: Boolean = false) = writing.withLock {
        val kept = tasks.map { home(it) }
        kept.forEach { note(it, if (moved) Outcome.MOVED else null) }
        write(kept.map { fresh(it) })
    }

    /** 日期变了但仍带着库中的 usual 时恢复原定时间。撤销操作不经过这里。 */
    private suspend fun home(new: Task): Task {
        val usual = new.usual ?: return new
        val old = get(new.id) ?: return new
        return if (old.usual == usual && old.date != new.date) new.regular() else new
    }

    /** 签到后改了日期、时间或时长，签到作废。 */
    private suspend fun fresh(new: Task): Task {
        if (new.startedAt == null || new.done) return new
        val old = get(new.id) ?: return new
        return if (old.date != new.date || old.time != new.time || old.durationMin != new.durationMin) new.copy(startedAt = null) else new
    }

    /**
     * 重复规则变化带来的日期变化不算，[reason] 标记主动跳过。
     */
    private suspend fun note(new: Task, reason: Outcome? = null) {
        val old = get(new.id) ?: return
        if (old.done || new.done) return
        val from = old.date
        val to = new.date
        when {
            from == to -> Unit
            from == null -> marks.undo(new.id, to!!.toEpochDay(), null)
            to != null && to < from -> marks.undo(new.id, to.toEpochDay(), from.toEpochDay())
            else -> {
                val outcome = if (from < LocalDate.now() && reason != Outcome.LEAVE) Outcome.MISSED else reason ?: if (old.repeat == null) Outcome.MOVED else return
                if (Attendance.counts(old, from, zone)) marks.add(listOf(Mark.of(old, from.atTime(old.time ?: LocalTime.MIDNIGHT), outcome, to).toRow()))
            }
        }
    }

    private suspend fun write(tasks: List<Task>) {
        val now = System.currentTimeMillis()
        dao.put(tasks.map { it.toRow(now) })
        tasks.forEach { reminders.sync(it) }
    }

    /** 签到或取消签到，之后由 [settle] 结算。[at] 默认为当前时间。 */
    suspend fun start(id: String, on: Boolean, at: Long? = null) = writing.withLock {
        val task = get(id)?.takeIf { !it.done } ?: return@withLock
        if ((task.startedAt != null) == on) return@withLock
        val now = System.currentTimeMillis()
        dao.setStarted(id, if (on) at ?: now else null, now)
        // 一并取消稍后提醒
        if (on) reminders.cancel(id)
        get(id)?.let { reminders.sync(it) }
    }

    suspend fun check(id: String) {
        val task = get(id) ?: return
        if (task.lasting) start(id, true) else setDone(id, true)
    }

    /**
     * 只返回本次实际结算的任务，闹钟和前台可能并发调用，避免重复通知。
     */
    suspend fun settle(now: Long = System.currentTimeMillis()): List<Task> =
        dao.started().map { it.toTask() }.filter { t -> t.endsAt?.let { it <= now } == true }.filter { t -> setDone(t.id, true, t.endsAt) }

    /** 完成重复任务时生成下一次，取消完成时收回。返回是否有改动。 */
    suspend fun setDone(id: String, done: Boolean, at: Long? = null): Boolean = writing.withLock {
        val task = get(id) ?: return@withLock false
        if (task.done == done) return@withLock false
        val now = System.currentTimeMillis()
        dao.setDone(id, if (done) at ?: now else null, now)
        // 取消完成时同时清除签到
        if (!done && task.startedAt != null) dao.setStarted(id, null, now)
        if (done) {
            reminders.cancel(id)
            // 从签到当天推算下一次，跨零点完成时不漏掉次日
            val base = task.startedAt?.takeIf { at != null }?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDateTime() } ?: LocalDateTime.now()
            val next = Series.nextAfter(task, base)
            if (next != null && dao.get(next.id) == null && dao.openInSeries(next.series!!, id).isEmpty()) write(listOf(next))
        } else {
            if (task.repeat != null) {
                val later = dao.openInSeries(task.series ?: task.id, id).map { it.id }
                dao.setDeleted(later, now, now)
                later.forEach(reminders::cancel)
            }
            get(id)?.let { reminders.sync(it) }
        }
        true
    }

    /** 跳过这一次。 */
    suspend fun skip(task: Task): Task? = writing.withLock {
        val rule = task.repeat ?: return@withLock null
        val plain = task.regular()
        val at = (task.date ?: return@withLock null).atTime(plain.time ?: LocalTime.MIDNIGHT)
        val next = rule.next(at) ?: return@withLock null
        plain.copy(date = next.toLocalDate(), time = plain.time?.let { next.toLocalTime() }, startedAt = null).also {
            note(it, Outcome.LEAVE)
            write(listOf(it))
        }
    }

    suspend fun delete(ids: List<String>) {
        val now = System.currentTimeMillis()
        ids.chunked(500).forEach { dao.setDeleted(it, now, now) }
        ids.forEach(reminders::cancel)
    }

    suspend fun restore(ids: List<String>) {
        val now = System.currentTimeMillis()
        ids.chunked(500).forEach { dao.setDeleted(it, null, now) }
        ids.forEach { id -> get(id)?.let { reminders.sync(it) } }
    }

    /** 把错过的重复任务推进到最近一次。 */
    suspend fun rollForward(now: LocalDateTime = LocalDateTime.now()) = writing.withLock {
        roll(dao.dated().map { it.toTask() }, now)
    }

    suspend fun rollForward(id: String, now: LocalDateTime = LocalDateTime.now()): Task? = writing.withLock {
        val task = get(id) ?: return@withLock null
        roll(listOf(task), now).singleOrNull() ?: task
    }

    private suspend fun roll(tasks: List<Task>, now: LocalDateTime): List<Task> {
        val moved = tasks.mapNotNull { t -> Series.roll(t, now).takeIf { it !== t }?.let { t to it } }
        if (moved.isEmpty()) return emptyList()
        marks.add(moved.flatMap { (old, new) -> Attendance.passed(old, new.date!!.atTime(new.time ?: LocalTime.MIDNIGHT), zone) }.map { it.toRow() })
        return moved.map { it.second }.also { write(it) }
    }

    suspend fun setOutcome(markId: String, outcome: Outcome) = marks.setOutcome(markId, outcome.ordinal)

    suspend fun entries(today: LocalDate = LocalDate.now()): List<Entry> = Attendance.entries(all(), marks.all().map { it.toMark() }, today, zone)

    suspend fun allNights(): List<Night> = marks.nights().map { it.toNight() }

    /** 日志轮转后次数会变少，保留较大的值。 */
    suspend fun saveNights(nights: List<Night>) {
        val have = marks.nights().associateBy { it.epochDay }
        val fresh = nights.map { it.toRow() }.filter { n -> have[n.epochDay].let { it == null || n.locks > it.locks } }
        if (fresh.isNotEmpty()) marks.putNights(fresh)
    }

    /** 重启、改时间或更新应用后需要重新登记闹钟。 */
    suspend fun resyncReminders() = (dao.dated() + dao.started()).distinctBy { it.id }.forEach { reminders.sync(it.toTask()) }
}

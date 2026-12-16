package moe.ouom.kantodo.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.edit
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.math.abs
import moe.ouom.kantodo.MainActivity
import moe.ouom.kantodo.core.AlertKind
import moe.ouom.kantodo.core.AlertPlan
import moe.ouom.kantodo.core.Briefs
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.data.SettingsStore

/** 精确闹钟。每个任务只登记最近的一个提醒，触发后登记下一个。 */
class Reminders(private val context: Context, private val settings: SettingsStore, private val onWakes: () -> Unit = {}) {
    private val alarms = context.getSystemService(AlarmManager::class.java)

    /**
     * 部分系统（一加、OPPO）会冻结后台应用及其闹钟，此表同时提交给守护进程，由它到点唤醒。
     */
    private val wakes = context.getSharedPreferences("wakes", Context.MODE_PRIVATE)

    /** 稍后提醒的任务，值为响铃时间和当时的开始时间，任务改期后失效。 */
    private val snoozed = context.getSharedPreferences("snooze", Context.MODE_PRIVATE)

    /** 内部日程单独存放，避免和任务编号冲突。 */
    private val plan = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)

    init {
        // 0.5.1 存放位置的迁移
        if (snoozed.contains(USE_NEXT)) snoozed.edit { remove(USE_NEXT) }
    }

    /** 登记 [after] 之后的下一个提醒。 */
    fun sync(task: Task, after: LocalDateTime = LocalDateTime.now()) {
        val s = settings.values.value
        val from = maxOf(after, LocalDateTime.now())
        if (task.done) {
            cancel(task.id)
            return
        }
        val until = snoozedUntil(task)
        if (until != null) schedule(SNOOZE + task.id, until, task(AlarmReceiver.TASK_SNOOZED, task.id))
        var next = AlertPlan.next(task, from, s.sleep, s.nudge)
        // 稍后提醒之后不立刻催促
        while (next != null && until != null && next.kind == AlertKind.NUDGE && millis(next.at) < until + QUIET_MS) next = AlertPlan.next(task, next.at, s.sleep, s.nudge)
        if (next == null) {
            drop(ALERT + task.id, task(AlarmReceiver.TASK_ALERT, task.id))
            return
        }
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.TASK_ALERT).setData(taskUri(task.id))
            .putExtra(AlarmReceiver.KIND, next.kind.ordinal)
            .putExtra(AlarmReceiver.START, next.start.toString())
            .putExtra(AlarmReceiver.AT, next.at.toString())
        // 不用 setAlarmClock，否则会覆盖系统的“下一个闹钟”，影响起床时间的读取
        schedule(ALERT + task.id, millis(next.at), intent, loud = next.kind != AlertKind.NUDGE && next.kind != AlertKind.FINISH, extra = "|${next.kind.ordinal}|${next.start}|${next.at}")
    }

    fun snooze(task: Task, minutes: Int) {
        snoozed.edit().putString(task.id, "${System.currentTimeMillis() + minutes * 60_000L},${task.date}T${task.time}").apply()
        sync(task)
    }

    private fun snoozedUntil(task: Task): Long? {
        val (at, start) = snoozed.getString(task.id, null)?.split(',', limit = 2) ?: return null
        val until = at.toLongOrNull()
        if (until != null && until > System.currentTimeMillis() && start == "${task.date}T${task.time}") return until
        snoozed.edit().remove(task.id).apply()
        if (until != null && until > System.currentTimeMillis()) drop(SNOOZE + task.id, task(AlarmReceiver.TASK_SNOOZED, task.id))
        else note(SNOOZE + task.id, null)
        return null
    }

    fun cancel(id: String) {
        snoozed.edit().remove(id).apply()
        drop(ALERT + id, task(AlarmReceiver.TASK_ALERT, id))
        drop(SNOOZE + id, task(AlarmReceiver.TASK_SNOOZED, id))
    }

    fun focusEnd(at: Long?) {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.FOCUS_END)
        if (at == null || at <= System.currentTimeMillis()) drop(AlarmReceiver.FOCUS_END, intent) else schedule(AlarmReceiver.FOCUS_END, at, intent)
    }

    fun briefs() {
        val s = settings.values.value
        daily(AlarmReceiver.BRIEF_MORNING, Briefs.morningAt(s.sleep).takeIf { s.morning || s.weekly })
        daily(AlarmReceiver.BRIEF_EVENING, Briefs.eveningAt(s.sleep).takeIf { s.evening })
    }

    /** 周期检查娱乐时长，使用不唤醒设备的闹钟。 */
    fun usage(fired: Boolean = false) {
        val check = Intent(context, AlarmReceiver::class.java).setAction(AlarmReceiver.USE_CHECK)
        if (!settings.values.value.funWarn) {
            drop(AlarmReceiver.USE_CHECK, check)
            return
        }
        val intent = broadcast(check)
        // 已排定且未到点时沿用原时刻，否则频繁打开应用会让检查一直推迟
        val now = System.currentTimeMillis()
        val planned = plan.getLong(USE_NEXT, 0)
        val at = when {
            fired -> now + USE_EVERY_MS
            planned > now && planned - now <= USE_EVERY_MS -> planned
            // 到点未执行，立即补上
            planned in 1..now -> now + USE_SOON_MS
            else -> now + USE_EVERY_MS
        }
        if (at != planned) plan.edit { putLong(USE_NEXT, at) }
        note(AlarmReceiver.USE_CHECK, at, device = false)
        // 不足十分钟的窗口会被系统延长，补查时用精确闹钟
        if (at - now <= USE_SOON_MS && alarms.canScheduleExactAlarms()) alarms.setExact(AlarmManager.RTC, at, intent)
        else alarms.setWindow(AlarmManager.RTC, at, USE_EVERY_MS / 4, intent)
    }

    private fun daily(action: String, time: LocalTime?) {
        val intent = Intent(context, AlarmReceiver::class.java).setAction(action)
        if (time == null) {
            drop(action, intent)
            return
        }
        // 已过的时刻顺延到明天
        val now = LocalDateTime.now()
        val at = now.toLocalDate().atTime(time).let { if (it <= now) it.plusDays(1) else it }
        schedule(action, millis(at), intent, loud = false)
    }

    /** [loud] 使用精确闹钟，其余允许一两分钟误差。 */
    private fun schedule(key: String, at: Long, what: Intent, loud: Boolean = true, extra: String = "") {
        note(key, at, extra = extra)
        // 附带时刻，供接收端去重
        val intent = broadcast(what.putExtra(AlarmReceiver.WHEN, at))
        // 精确闹钟权限可能被收回，退回普通闹钟
        if (!alarms.canScheduleExactAlarms()) {
            alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        } else if (loud) {
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), FLAGS)
            alarms.setAlarmClock(AlarmManager.AlarmClockInfo(at, open), intent)
        } else {
            alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, intent)
        }
    }

    private fun drop(key: String, intent: Intent) {
        alarms.cancel(broadcast(intent))
        note(key, null)
    }

    /** 更新闹钟时刻，有变化才写入并通知。 */
    private fun note(key: String, at: Long?, device: Boolean = true, extra: String = "") {
        val value = at?.let { "${if (device) it else -it}$extra" }
        if (value == wakes.all[key]) return
        wakes.edit { if (value == null) remove(key) else putString(key, value) }
        onWakes()
    }

    private fun time(value: Any?): Long? = (value as? String)?.substringBefore('|')?.toLongOrNull()

    /** 未到的时刻，从近到远，第二项表示是否唤醒设备。 */
    fun wakeTimes(limit: Int = WAKE_MAX): List<Pair<Long, Boolean>> {
        val now = System.currentTimeMillis()
        // 同一秒合并，有一个需要唤醒即唤醒
        return wakes.all.values.mapNotNull(::time).filter { abs(it) > now }.groupBy({ abs(it) / 1000 }) { it > 0 }
            .map { (second, device) -> second * 1000 to device.any { it } }.sortedBy { it.first }.take(limit)
    }

    /**
     * 返回与登记时相同的 intent，由 [AlarmReceiver.handle] 补发；过久的直接丢弃。
     */
    fun missed(): List<Intent> {
        val now = System.currentTimeMillis()
        val found = ArrayList<Pair<Long, Intent>>()
        val stale = ArrayList<String>()
        for ((key, value) in wakes.all) {
            val parts = (value as? String)?.split('|').orEmpty()
            val at = parts.firstOrNull()?.toLongOrNull()?.let(::abs)
            when {
                at == null || now - at > MISS_MAX_MS -> stale += key
                at > now -> Unit
                else -> intent(key, parts)?.let { found += at to it.putExtra(AlarmReceiver.WHEN, at) }
            }
        }
        if (stale.isNotEmpty()) wakes.edit { stale.forEach(::remove) }
        return found.sortedBy { it.first }.map { it.second }
    }

    private fun intent(key: String, parts: List<String>): Intent? = when {
        key.startsWith(ALERT) -> if (parts.size != 4) null else task(AlarmReceiver.TASK_ALERT, key.removePrefix(ALERT))
            .putExtra(AlarmReceiver.KIND, parts[1].toIntOrNull() ?: AlertKind.DUE.ordinal)
            .putExtra(AlarmReceiver.START, parts[2])
            .putExtra(AlarmReceiver.AT, parts[3])
        key.startsWith(SNOOZE) -> task(AlarmReceiver.TASK_SNOOZED, key.removePrefix(SNOOZE))
        key == AlarmReceiver.FOCUS_END || key == AlarmReceiver.BRIEF_MORNING || key == AlarmReceiver.BRIEF_EVENING -> Intent(context, AlarmReceiver::class.java).setAction(key)
        else -> null
    }

    /** 标记为已处理，避免再次补发。 */
    fun fired(key: String, due: Long) {
        if (time(wakes.all[key])?.let(::abs) == due) note(key, null)
    }

    fun useDue(): Boolean = settings.values.value.funWarn && plan.getLong(USE_NEXT, 0) in 1..System.currentTimeMillis()

    private fun millis(at: LocalDateTime) = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun task(action: String, id: String) = Intent(context, AlarmReceiver::class.java).setAction(action).setData(taskUri(id))

    private fun broadcast(intent: Intent) = PendingIntent.getBroadcast(context, 0, intent, FLAGS)

    companion object {
        private const val QUIET_MS = 10 * 60_000L
        private const val USE_EVERY_MS = 15 * 60_000L
        private const val USE_SOON_MS = 10_000L

        /** 提交给守护进程的时刻数上限，守护进程一次最多接收 64 个。 */
        private const val WAKE_MAX = 48

        /** 超过此时长不再补发。 */
        private const val MISS_MAX_MS = 3 * 3600_000L

        /** 闹钟在时刻表中的键，通知按钮类的没有键。 */
        fun key(action: String?, id: String?): String? = when (action) {
            AlarmReceiver.TASK_ALERT -> id?.let { ALERT + it }
            AlarmReceiver.TASK_SNOOZED -> id?.let { SNOOZE + it }
            AlarmReceiver.FOCUS_END, AlarmReceiver.BRIEF_MORNING, AlarmReceiver.BRIEF_EVENING -> action
            else -> null
        }
        private const val ALERT = "alert:"
        private const val SNOOZE = "snooze:"

        private const val USE_NEXT = "use.next"
        internal const val FLAGS = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        internal fun taskUri(id: String): Uri = Uri.fromParts("kantodo-task", id, null)
    }
}

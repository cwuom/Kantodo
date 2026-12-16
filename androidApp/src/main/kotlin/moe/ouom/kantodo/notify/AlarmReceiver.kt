package moe.ouom.kantodo.notify

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import moe.ouom.kantodo.KantodoApp
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.AlertKind
import moe.ouom.kantodo.core.Brief
import moe.ouom.kantodo.core.Briefs
import moe.ouom.kantodo.core.Forest
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.core.Outcome
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.core.SleepStats
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.Usage
import moe.ouom.kantodo.text.str

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as KantodoApp
        async(app) { handle(app, intent) }
    }

    companion object {
        /** 处理闹钟，系统触发和应用补发共用，同一闹钟只处理一次。 */
        suspend fun handle(app: KantodoApp, intent: Intent) {
            val id = intent.data?.schemeSpecificPart
            val due = intent.getLongExtra(WHEN, 0)
            val key = Reminders.key(intent.action, id)
            if (key != null && due != 0L) {
                if (!app.claim(key, due)) return
                app.reminders.fired(key, due)
            }
            when (intent.action) {
                TASK_ALERT -> if (id != null) alert(app, id, intent)
                TASK_SNOOZED -> id?.let { app.tasks.get(it) }?.takeIf { !it.done && !it.running }?.let { app.notifier.remind(it, AlertKind.DUE, null, null, !focusing(app, it.id) && strong(app)) }
                TASK_DONE -> id?.let {
                    app.tasks.check(it)
                    app.notifier.dismissTask(it)
                }
                TASK_SNOOZE -> id?.let {
                    app.tasks.get(it)?.let { t -> app.reminders.snooze(t, SNOOZE_MIN) }
                    app.notifier.dismissTask(it)
                }
                TASK_TOMORROW -> id?.let {
                    app.tasks.get(it)?.let { t -> if (t.repeat != null) app.tasks.skip(t) else app.tasks.save(t.copy(date = LocalDate.now().plusDays(1), must = false)) }
                    app.notifier.dismissTask(it)
                }
                FOCUS_END -> app.focusControl.finished()
                FOCUS_TOGGLE -> app.focusControl.toggle()
                FOCUS_STOP -> app.focusControl.end(null)
                BRIEF_MORNING -> {
                    app.tasks.settle()
                    app.tasks.rollForward()
                    val today = LocalDate.now()
                    val s = app.settings.values.value
                    val entries = app.tasks.entries(today)
                    val zone = ZoneId.systemDefault()
                    // 尚未起床时没有结果，跳过
                    val slept = if (app.sleep.on) runCatching { app.sleep.sync(); app.sleep.all() }.getOrDefault(emptyList()) else emptyList()
                    if (s.weekly && today.dayOfWeek == DayOfWeek.MONDAY) {
                        val from = today.minusDays(15).atStartOfDay(zone).toInstant().toEpochMilli()
                        val nights = SleepStats.weekly(SleepStats.report(slept, Period.last(7, today.minusDays(1)), s.sleepNeed, entries, zone, app.sleep.allNaps()))
                        Stats.weekly(entries, app.focus.treesSince(from), app.tasks.allNights(), today.minusDays(1), s.goal, zone)?.let { b -> app.notifier.weekly(b.copy(lines = b.lines + listOfNotNull(nights))) }
                    }
                    if (s.morning) {
                        val missed = entries.filter { it.day == today.minusDays(1) && it.outcome == Outcome.MISSED && !it.hourly }.map { it.title }.distinct()
                        val night = slept.find { it.day == today.minusDays(1) && !it.skipped }?.let { SleepStats.morning(it, s.sleepNeed, zone, app.sleep::label) }
                        app.notifier.brief(Briefs.morning(app.tasks.all(), today, missed).let { b -> b.copy(lines = listOfNotNull(night) + b.lines) }, morning = true)
                    }
                    app.reminders.briefs()
                }
                BRIEF_EVENING -> {
                    val today = LocalDate.now()
                    val zone = ZoneId.systemDefault()
                    val focus = Forest.minutesOn(app.focus.treesSince(today.atStartOfDay(zone).toInstant().toEpochMilli()), today, zone)
                    val all = app.tasks.all()
                    val entries = app.tasks.entries(today)
                    val risk = all.filter { !it.done && it.date == today }.mapNotNull { t -> Stats.pressure(entries, t)?.let { t.id to it } }.toMap()
                    val s = app.settings.values.value
                    val tonight = if (app.sleep.on) SleepStats.tonight(LocalDateTime.now(), s.sleep, s.sleepNeed, SleepStats.debt(app.sleep.all().filter { !it.skipped }, s.sleepNeed, app.sleep.allNaps()), app.sleep.nextAlarm()) else null
                    val brief = Briefs.evening(all, today, focus, risk) ?: tonight?.takeIf { it.extra > 0 }?.let { Brief(str(R.string.brief_sleep_debt), emptyList()) }
                    val play = runCatching { app.usage.sync(deep = false); Usage.evening(app.usage.today(), s.useLimit) }.getOrNull()
                    brief?.let { b -> app.notifier.brief(b.copy(lines = b.lines + listOfNotNull(play, tonight?.let(SleepStats::evening))), morning = false) }
                    app.reminders.briefs()
                }
                USE_CHECK -> app.useCheck()
                GUARD -> app.guard.local.beat()
                MOVE_TOMORROW -> {
                    // 进行中的不推进
                    val today = LocalDate.now()
                    app.tasks.saveAll(app.tasks.all().filter { !it.done && !it.running && it.repeat == null && it.date == today }.map { it.copy(date = today.plusDays(1), must = false) })
                    app.notifier.dismissBrief()
                }
            }
        }

        private suspend fun alert(app: KantodoApp, id: String, intent: Intent) {
            val kind = AlertKind.entries.getOrNull(intent.getIntExtra(KIND, 1)) ?: AlertKind.DUE
            val start = intent.getStringExtra(START)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
            val at = intent.getStringExtra(AT)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() } ?: LocalDateTime.now()
            // 签到时间到，结算并通知
            if (kind == AlertKind.FINISH) {
                val settled = app.tasks.settle()
                settled.forEach { app.notifier.task(it, AlertKind.FINISH, null) }
                if (settled.none { it.id == id }) app.tasks.get(id)?.let { app.reminders.sync(it) }
                return
            }
            // 昨天未完成的重复任务先推进到今天
            val task = app.tasks.rollForward(id)?.takeIf { !it.done } ?: return
            // 已在专注该任务，不催
            val busy = focusing(app, id)
            // 闹钟迟到，预备提醒已失效
            val late = kind == AlertKind.PREP && start != null && start < LocalDateTime.now()
            // 先登记下一次再发送，弹窗确认需要等待
            app.reminders.sync(task, after = at)
            if (!late && !(busy && kind != AlertKind.DUE)) {
                app.notifier.remind(task, kind, start, if (kind == AlertKind.PREP) null else Stats.pressure(app.tasks.entries(), task), !busy && strong(app))
            }
        }

        private fun focusing(app: KantodoApp, id: String) = app.focus.session.value?.let { it.taskId == id && it.timer.running } == true

        /** 强提醒已开启且不在强制锁定中。 */
        private suspend fun strong(app: KantodoApp): Boolean {
            if (!app.settings.values.value.strong) return false
            val known = app.guard.status.value
            // 锁定状态可能过期，现查一次。查询不可中断，另起协程并最多等待 1.5 秒
            if (!known.holding && known.link != GuardLink.CHECKING) return true
            val asked = app.scope.async { app.guard.refresh() }
            return withTimeoutOrNull(1500) { asked.await() }?.holding != true
        }

        const val TASK_ALERT = "moe.ouom.kantodo.TASK_ALERT"
        const val TASK_SNOOZED = "moe.ouom.kantodo.TASK_SNOOZED"
        const val TASK_DONE = "moe.ouom.kantodo.TASK_DONE"
        const val TASK_SNOOZE = "moe.ouom.kantodo.TASK_SNOOZE"
        const val TASK_TOMORROW = "moe.ouom.kantodo.TASK_TOMORROW"
        const val FOCUS_END = "moe.ouom.kantodo.FOCUS_END"
        const val FOCUS_TOGGLE = "moe.ouom.kantodo.FOCUS_TOGGLE"
        const val FOCUS_STOP = "moe.ouom.kantodo.FOCUS_STOP"
        const val BRIEF_MORNING = "moe.ouom.kantodo.BRIEF_MORNING"
        const val BRIEF_EVENING = "moe.ouom.kantodo.BRIEF_EVENING"
        const val MOVE_TOMORROW = "moe.ouom.kantodo.MOVE_TOMORROW"
        const val USE_CHECK = "moe.ouom.kantodo.USE_CHECK"
        /** 免 root 守护的下一个时刻。 */
        const val GUARD = "moe.ouom.kantodo.GUARD"
        const val KIND = "kind"
        const val START = "start"
        const val AT = "at"

        const val WHEN = "when"
        const val SNOOZE_MIN = 10
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as KantodoApp
        async(app) { app.restore() }
    }
}

private fun BroadcastReceiver.async(app: KantodoApp, block: suspend () -> Unit) {
    val pending = goAsync()
    app.scope.launch {
        try {
            block()
        } finally {
            pending.finish()
        }
    }
}

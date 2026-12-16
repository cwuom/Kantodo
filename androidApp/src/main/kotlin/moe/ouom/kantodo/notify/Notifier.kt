package moe.ouom.kantodo.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.Ringtone
import android.media.RingtoneManager
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import java.time.Duration
import java.time.LocalDateTime
import moe.ouom.kantodo.KantodoApp
import moe.ouom.kantodo.MainActivity
import moe.ouom.kantodo.R
import moe.ouom.kantodo.alert.AlertActivity
import moe.ouom.kantodo.core.AlertKind
import moe.ouom.kantodo.core.Brief
import moe.ouom.kantodo.core.GuardNote
import moe.ouom.kantodo.core.Occasion
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.core.sentences
import moe.ouom.kantodo.data.FocusSession
import moe.ouom.kantodo.text.dayName
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.spanText

class Notifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        channels()
    }

    fun channels() {
        fun channel(id: String, name: String, level: Int, about: String) =
            manager.createNotificationChannel(NotificationChannel(id, name, level).apply { description = about })
        channel(TASKS, str(R.string.channel_tasks), NotificationManager.IMPORTANCE_HIGH, str(R.string.channel_tasks_about))
        channel(BRIEF, str(R.string.channel_brief), NotificationManager.IMPORTANCE_DEFAULT, str(R.string.channel_brief_about))
        channel(FOCUS, str(R.string.channel_focus), NotificationManager.IMPORTANCE_HIGH, str(R.string.channel_focus_about))
        channel(RUNNING, str(R.string.channel_running), NotificationManager.IMPORTANCE_LOW, str(R.string.channel_running_about))
        channel(GUARD, str(R.string.channel_guard), NotificationManager.IMPORTANCE_HIGH, str(R.string.channel_guard_about))
        channel(USAGE, str(R.string.too_much_fun), NotificationManager.IMPORTANCE_HIGH, str(R.string.channel_usage_about))
    }

    val allowed: Boolean
        get() = Build.VERSION.SDK_INT < 33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** 能否在其他应用上层弹出，需要悬浮窗权限。 */
    val canPop: Boolean get() = Settings.canDrawOverlays(context)

    /** 熄屏、锁屏时系统是否允许全屏 intent。 */
    val canWake: Boolean get() = Build.VERSION.SDK_INT < 34 || manager.canUseFullScreenIntent()

    /** 到点和催促。[strong] 时直接弹窗，通知静默保留；弹窗失败则发带全屏 intent 的通知。 */
    suspend fun remind(task: Task, kind: AlertKind, start: LocalDateTime?, push: String?, strong: Boolean) {
        val pop = strong && allowed && (kind == AlertKind.DUE || kind == AlertKind.NUDGE)
        // 以窗口获得焦点为准。成功时通知静默，避免弹窗上再叠横幅
        if (pop && direct() && AlertActivity.show(context, task.id, kind, start)) {
            task(task, kind, start, push, Loud.QUIET)
            chime()
            return
        }
        task(task, kind, start, push, if (pop) Loud.FULL else Loud.PLAIN)
    }

    /** 当前能否直接弹窗。勿扰模式或通知渠道关闭时不弹。 */
    private fun direct(): Boolean {
        // 应用在前台时允许启动新界面
        val front = (context.applicationContext as KantodoApp).visible.value || AlertActivity.up
        if (!front && !canPop) return false
        if (manager.currentInterruptionFilter != NotificationManager.INTERRUPTION_FILTER_ALL) return false
        return (manager.getNotificationChannel(TASKS)?.importance ?: NotificationManager.IMPORTANCE_NONE) >= NotificationManager.IMPORTANCE_DEFAULT
    }

    private var ring: Ringtone? = null

    /** 弹窗时的声音和震动，声音取该通知渠道的设置，静音模式由系统处理。 */
    private fun chime() {
        runCatching {
            ring?.stop()
            ring = manager.getNotificationChannel(TASKS)?.sound?.let { RingtoneManager.getRingtone(context, it) }?.apply {
                audioAttributes = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()
                play()
            }
        }
        runCatching {
            val buzz = VibrationEffect.createWaveform(longArrayOf(0, 180, 160, 180), -1)
            val use = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build()
            @Suppress("DEPRECATION")
            context.getSystemService(Vibrator::class.java)?.vibrate(buzz, use)
        }
    }

    /** [push] 是根据最近表现附加的一句。 */
    fun task(task: Task, kind: AlertKind, start: LocalDateTime?, push: String? = null, loud: Loud = Loud.PLAIN) {
        val now = LocalDateTime.now()
        val tip = Occasion.of(task.title).tip
        val step = task.firstStep
        val b = builder(TASKS).setContentIntent(open(MainActivity.FOCUS, task.id))
        when (kind) {
            AlertKind.PREP -> {
                b.setContentTitle(str(R.string.alert_prep_title, whenText(start, task.time != null, now), task.title))
                    .setContentText(if (step.isNotEmpty()) str(R.string.alert_prep_step, step) else tip)
                    .setContentIntent(open(MainActivity.TODAY, task.id))
                    .addAction(action(str(R.string.start_now), open(MainActivity.FOCUS, task.id)))
            }
            AlertKind.DUE -> {
                b.setContentTitle(str(R.string.alert_due_title, task.title))
                    .setContentText(sentences(push, if (step.isEmpty()) str(R.string.two_minutes) else str(R.string.first_step_is, step)))
                    .addAction(action(str(R.string.start_focus), open(MainActivity.FOCUS, task.id)))
                    .addAction(action(if (task.lasting) str(R.string.check_in) else str(R.string.mark_done), broadcast(AlarmReceiver.TASK_DONE, task.id)))
                    .addAction(action(str(R.string.in_minutes, AlarmReceiver.SNOOZE_MIN), broadcast(AlarmReceiver.TASK_SNOOZE, task.id)))
            }
            AlertKind.FINISH -> {
                b.setContentTitle(str(R.string.alert_finish_title, task.title))
                    .setContentText(str(R.string.alert_finish_text, task.durationMin ?: 0))
                    .setContentIntent(open(MainActivity.TODAY, task.id))
            }
            AlertKind.NUDGE -> {
                val late = start?.let { Duration.between(it, now).toMinutes() }?.takeIf { it > 0 }
                b.setContentTitle(str(R.string.alert_nudge_title, task.title))
                    .setContentText(sentences(push, if (late != null && push == null) str(R.string.minutes_late_full, late) else null, if (step.isEmpty()) str(R.string.nudge_two_minutes) else str(R.string.nudge_step, step)))
                    .addAction(action(str(R.string.start_focus), open(MainActivity.FOCUS, task.id)))
                    .addAction(action(if (task.lasting) str(R.string.check_in) else str(R.string.mark_done), broadcast(AlarmReceiver.TASK_DONE, task.id)))
                    .addAction(action(if (task.repeat != null) str(R.string.skip_this_one) else str(R.string.move_to_tomorrow), broadcast(AlarmReceiver.TASK_TOMORROW, task.id)))
            }
        }
        when (loud) {
            Loud.PLAIN -> {}
            // 分组缺少汇总通知时，单条不会响铃也不会弹横幅
            Loud.QUIET -> b.setGroup(QUIET).setGroupAlertBehavior(Notification.GROUP_ALERT_SUMMARY)
            Loud.FULL -> {
                b.setFullScreenIntent(PendingIntent.getActivity(context, 0, AlertActivity.intent(context, task.id, kind, start), Reminders.FLAGS), true)
                // 全屏 intent 只在通知首次出现时生效，先取消旧的
                manager.cancel(task.id, ID)
            }
        }
        post(task.id, b.build())
    }

    enum class Loud {
        PLAIN,

        QUIET,

        FULL,
    }

    private fun whenText(start: LocalDateTime?, timed: Boolean, now: LocalDateTime): String {
        if (start == null) return str(R.string.coming_up)
        val clock = "%02d:%02d".format(start.hour, start.minute)
        val days = start.toLocalDate().toEpochDay() - now.toLocalDate().toEpochDay()
        val day = if (days in 0L..2L) dayName(start.toLocalDate(), now.toLocalDate()) else qty(R.plurals.in_days, days.toInt())
        if (!timed) return day
        // 闹钟会略晚触发，取最近的整分钟
        val minutes = (Duration.between(now, start).seconds + 30) / 60
        return if (minutes in 1..90) str(R.string.in_minutes, minutes) else "$day $clock"
    }

    fun brief(brief: Brief, morning: Boolean) {
        val style = Notification.InboxStyle()
        brief.lines.forEach(style::addLine)
        val b = builder(BRIEF)
            .setContentTitle(brief.title)
            .setContentText(brief.lines.joinToString(str(R.string.semicolon)))
            .setStyle(style)
            .setContentIntent(open(MainActivity.TODAY, null))
        if (!morning && brief.openIds.isNotEmpty()) b.addAction(action(str(R.string.move_rest_tomorrow), broadcast(AlarmReceiver.MOVE_TOMORROW, null)))
        post(BRIEF, b.build())
    }

    fun weekly(brief: Brief) {
        val style = Notification.InboxStyle()
        brief.lines.forEach(style::addLine)
        post(WEEK, builder(BRIEF).setContentTitle(brief.title).setContentText(brief.lines.joinToString(str(R.string.semicolon))).setStyle(style).setContentIntent(open(MainActivity.STATS, null)).build())
    }

    /** 免 root 守护的通知，文字与守护模块的 texts.sh 一致。 */
    fun guard(note: GuardNote) {
        val (title, text) = when (note) {
            is GuardNote.Soon -> str(R.string.guard_soon, note.minutes) to str(R.string.guard_soon_text, clockText(note.bed), clockText(note.wake))
            is GuardNote.Bed -> str(R.string.guard_bed) to str(R.string.guard_bed_text, clockText(note.wake))
            is GuardNote.Gray -> str(R.string.guard_gray) to str(R.string.guard_gray_text, note.minutes)
            is GuardNote.Locking -> str(R.string.guard_locking, note.seconds) to str(if (note.sleeping) R.string.guard_late_text else R.string.guard_rest_text)
            is GuardNote.Skipped -> str(R.string.guard_skipped) to str(R.string.guard_skipped_text, clockText(note.bed), note.left)
            is GuardNote.UsedUp -> str(R.string.guard_used_up) to str(R.string.guard_used_up_text, note.max)
            is GuardNote.Eased -> str(R.string.guard_eased) to str(R.string.guard_eased_text, clockText(note.bed), clockText(note.wake))
            GuardNote.Morning -> str(R.string.guard_morning) to str(R.string.guard_morning_text)
            GuardNote.Back -> str(R.string.guard_back) to str(R.string.guard_back_text)
        }
        post(GUARD, builder(GUARD).setContentTitle(title).setContentText(text).setStyle(Notification.BigTextStyle().bigText(text)).setContentIntent(open(MainActivity.SLEEP, null)).build())
    }

    /** 无障碍服务被关掉，点击去打开。 */
    fun guardOff() = post(
        GUARD_OFF,
        builder(GUARD).setContentTitle(str(R.string.guard_off)).setContentText(str(R.string.guard_service_off))
            .setContentIntent(PendingIntent.getActivity(context, 0, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), Reminders.FLAGS)).build(),
    )

    fun dismissGuard() = manager.cancel(GUARD, ID)
    fun dismissGuardOff() = manager.cancel(GUARD_OFF, ID)

    /** 娱乐超限提醒，点击进入应用统计。 */
    fun usage(brief: Brief) = post(
        USAGE,
        builder(USAGE).setContentTitle(brief.title).setContentText(brief.lines.joinToString("")).setContentIntent(open(MainActivity.USAGE, null)).build(),
    )

    fun focusEnd(session: FocusSession, tree: Tree?) = post(
        FOCUS,
        builder(FOCUS)
            .setContentTitle(if (tree != null) str(R.string.focus_grew, tree.species.label, spanText(tree.minutes)) else str(R.string.focus_over))
            .setContentText(if (session.taskId == null) str(R.string.stretch_full) else str(R.string.ask_finished, session.title))
            .setContentIntent(open(MainActivity.FOCUS, null))
            .build(),
    )

    fun focusAway() = post(
        FOCUS,
        builder(FOCUS)
            .setContentTitle(str(R.string.tree_stopped))
            .setContentText(str(R.string.tree_stopped_about))
            .setContentIntent(open(MainActivity.FOCUS, null))
            .build(),
    )

    /** 以前台服务唤醒时系统要求的通知，数秒后移除，通常不会显示。 */
    fun waking(): Notification = Notification.Builder(context, RUNNING)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(0xFF234448.toInt())
        .setContentTitle(str(R.string.checking_reminders))
        .setShowWhen(false)
        .setOnlyAlertOnce(true)
        .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
        .build()

    /** 专注期间的常驻通知。 */
    fun running(session: FocusSession, now: Long): Notification {
        val t = session.timer
        val b = Notification.Builder(context, RUNNING)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(0xFF234448.toInt())
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentTitle(session.title.ifEmpty { str(R.string.free_focus) })
            .setContentIntent(open(MainActivity.FOCUS, null))
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(action(if (t.running) str(R.string.pause) else str(R.string.resume), broadcast(AlarmReceiver.FOCUS_TOGGLE, null)))
            .addAction(action(str(R.string.end), broadcast(AlarmReceiver.FOCUS_STOP, null)))
        if (t.running) {
            b.setContentText(str(R.string.tree_growing)).setShowWhen(true).setUsesChronometer(true)
            if (session.open) b.setWhen(now - t.spent(now)) else b.setWhen(t.endsAt!!).setChronometerCountDown(true)
        } else {
            b.setContentText(if (session.awayAt != null) str(R.string.tree_paused_away) else str(R.string.paused)).setShowWhen(false)
        }
        return b.build()
    }

    fun updateRunning(session: FocusSession, now: Long) {
        if (allowed) manager.notify(RUNNING_ID, running(session, now))
    }

    fun dismissTask(id: String) = manager.cancel(id, ID)
    fun dismissFocus() = manager.cancel(FOCUS, ID)
    fun dismissBrief() = manager.cancel(BRIEF, ID)

    private fun post(tag: String, notification: Notification) {
        if (allowed) manager.notify(tag, ID, notification)
    }

    private fun builder(channel: String) = Notification.Builder(context, channel)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(0xFFC23F1C.toInt())
        .setCategory(Notification.CATEGORY_REMINDER)
        .setAutoCancel(true)

    private fun action(label: String, intent: PendingIntent) =
        Notification.Action.Builder(null as Icon?, label, intent).build()

    private fun open(screen: String, id: String?) = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).setAction(screen).setData(id?.let(Reminders::taskUri)),
        Reminders.FLAGS,
    )

    private fun broadcast(action: String, id: String?) = PendingIntent.getBroadcast(
        context,
        0,
        Intent(context, AlarmReceiver::class.java).setAction(action).setData(id?.let(Reminders::taskUri)),
        Reminders.FLAGS,
    )

    companion object {
        const val RUNNING_ID = 2
        const val WAKE_ID = 3
        private const val TASKS = "tasks"
        private const val BRIEF = "brief"
        private const val GUARD = "guard"
        private const val GUARD_OFF = "guard_off"
        private const val WEEK = "week"
        private const val FOCUS = "focus"
        private const val RUNNING = "running"
        private const val USAGE = "usage"
        private const val QUIET = "moe.ouom.kantodo.quiet"
        private const val ID = 1
    }
}

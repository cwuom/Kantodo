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
import moe.ouom.kantodo.core.Occasion
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.data.FocusSession

class Notifier(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    init {
        fun channel(id: String, name: String, level: Int, about: String) =
            manager.createNotificationChannel(NotificationChannel(id, name, level).apply { description = about })
        channel(TASKS, "任务提醒", NotificationManager.IMPORTANCE_HIGH, "任务开始前、到时间和没动静时提醒")
        channel(BRIEF, "汇总和周报", NotificationManager.IMPORTANCE_DEFAULT, "早上看今天要做什么，晚上看还剩什么，周一看上周表现")
        channel(FOCUS, "专注结束", NotificationManager.IMPORTANCE_HIGH, "一轮专注时间到，或中途离开")
        channel(RUNNING, "正在专注", NotificationManager.IMPORTANCE_LOW, "专注时在通知栏显示剩余时间")
        channel(USAGE, "娱乐过多", NotificationManager.IMPORTANCE_HIGH, "今天娱乐类应用占比过高时提醒")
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
                b.setContentTitle("${whenText(start, task.time != null, now)}：${task.title}")
                    .setContentText(if (step.isNotEmpty()) "先准备好第一步：$step" else tip)
                    .setContentIntent(open(MainActivity.TODAY, task.id))
                    .addAction(action("现在开始", open(MainActivity.FOCUS, task.id)))
            }
            AlertKind.DUE -> {
                b.setContentTitle("到时间了：${task.title}")
                    .setContentText(push.orEmpty() + if (step.isEmpty()) "先做两分钟就好。" else "第一步：$step")
                    .addAction(action("开始专注", open(MainActivity.FOCUS, task.id)))
                    .addAction(action(if (task.lasting) "签到" else "做完了", broadcast(AlarmReceiver.TASK_DONE, task.id)))
                    .addAction(action("${AlarmReceiver.SNOOZE_MIN} 分钟后", broadcast(AlarmReceiver.TASK_SNOOZE, task.id)))
            }
            AlertKind.FINISH -> {
                b.setContentTitle("做完了：${task.title}")
                    .setContentText("${task.durationMin ?: 0} 分钟到了，已记为完成。")
                    .setContentIntent(open(MainActivity.TODAY, task.id))
            }
            AlertKind.NUDGE -> {
                val late = start?.let { Duration.between(it, now).toMinutes() }?.takeIf { it > 0 }
                b.setContentTitle("还没开始：${task.title}")
                    .setContentText(push.orEmpty() + (if (late != null && push == null) "已经过了 $late 分钟。" else "") + if (step.isEmpty()) "只做两分钟，做不下去再停。" else "只做第一步：$step")
                    .addAction(action("开始专注", open(MainActivity.FOCUS, task.id)))
                    .addAction(action(if (task.lasting) "签到" else "做完了", broadcast(AlarmReceiver.TASK_DONE, task.id)))
                    .addAction(action(if (task.repeat != null) "跳过这次" else "改到明天", broadcast(AlarmReceiver.TASK_TOMORROW, task.id)))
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
        if (start == null) return "快到了"
        val clock = "%02d:%02d".format(start.hour, start.minute)
        val days = start.toLocalDate().toEpochDay() - now.toLocalDate().toEpochDay()
        val day = when (days) { 0L -> "今天"; 1L -> "明天"; 2L -> "后天"; else -> "$days 天后" }
        if (!timed) return day
        // 闹钟会略晚触发，取最近的整分钟
        val minutes = (Duration.between(now, start).seconds + 30) / 60
        return if (minutes in 1..90) "$minutes 分钟后" else "$day $clock"
    }

    fun brief(brief: Brief, morning: Boolean) {
        val style = Notification.InboxStyle()
        brief.lines.forEach(style::addLine)
        val b = builder(BRIEF)
            .setContentTitle(brief.title)
            .setContentText(brief.lines.joinToString("；"))
            .setStyle(style)
            .setContentIntent(open(MainActivity.TODAY, null))
        if (!morning && brief.openIds.isNotEmpty()) b.addAction(action("剩下的改到明天", broadcast(AlarmReceiver.MOVE_TOMORROW, null)))
        post(BRIEF, b.build())
    }

    fun weekly(brief: Brief) {
        val style = Notification.InboxStyle()
        brief.lines.forEach(style::addLine)
        post(WEEK, builder(BRIEF).setContentTitle(brief.title).setContentText(brief.lines.joinToString("；")).setStyle(style).setContentIntent(open(MainActivity.STATS, null)).build())
    }

    /** 娱乐超限提醒，点击进入应用统计。 */
    fun usage(brief: Brief) = post(
        USAGE,
        builder(USAGE).setContentTitle(brief.title).setContentText(brief.lines.joinToString("")).setContentIntent(open(MainActivity.USAGE, null)).build(),
    )

    fun focusEnd(session: FocusSession, tree: Tree?) = post(
        FOCUS,
        builder(FOCUS)
            .setContentTitle(if (tree != null) "长成了一棵${tree.species.label}，${tree.minutes} 分钟" else "这一轮结束了")
            .setContentText(if (session.taskId == null) "起来走走，喝口水。" else "「${session.title}」做完了吗？")
            .setContentIntent(open(MainActivity.FOCUS, null))
            .build(),
    )

    fun focusAway() = post(
        FOCUS,
        builder(FOCUS)
            .setContentTitle("树停下来了")
            .setContentText("回到 Kantodo，它才会接着长。")
            .setContentIntent(open(MainActivity.FOCUS, null))
            .build(),
    )

    /** 以前台服务唤醒时系统要求的通知，数秒后移除，通常不会显示。 */
    fun waking(): Notification = Notification.Builder(context, RUNNING)
        .setSmallIcon(R.drawable.ic_notification)
        .setColor(0xFF234448.toInt())
        .setContentTitle("正在核对提醒")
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
            .setContentTitle(session.title.ifEmpty { "自由专注" })
            .setContentIntent(open(MainActivity.FOCUS, null))
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(action(if (t.running) "暂停" else "继续", broadcast(AlarmReceiver.FOCUS_TOGGLE, null)))
            .addAction(action("结束", broadcast(AlarmReceiver.FOCUS_STOP, null)))
        if (t.running) {
            b.setContentText("树正在长").setShowWhen(true).setUsesChronometer(true)
            if (session.open) b.setWhen(now - t.spent(now)) else b.setWhen(t.endsAt!!).setChronometerCountDown(true)
        } else {
            b.setContentText(if (session.awayAt != null) "你离开了，树停着没长" else "已暂停").setShowWhen(false)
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
        private const val WEEK = "week"
        private const val FOCUS = "focus"
        private const val RUNNING = "running"
        private const val USAGE = "usage"
        private const val QUIET = "moe.ouom.kantodo.quiet"
        private const val ID = 1
    }
}

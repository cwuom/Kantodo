package moe.ouom.kantodo

import android.app.Activity
import android.app.Application
import android.app.LocaleManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.os.LocaleList
import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import moe.ouom.kantodo.alert.AlertActivity
import moe.ouom.kantodo.core.AlertKind
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.core.GuardStatus
import moe.ouom.kantodo.core.Words
import moe.ouom.kantodo.data.FocusStore
import moe.ouom.kantodo.data.KantodoDb
import moe.ouom.kantodo.data.SettingsStore
import moe.ouom.kantodo.data.TaskRepository
import moe.ouom.kantodo.focus.FocusControl
import moe.ouom.kantodo.guard.Guard
import moe.ouom.kantodo.notify.AlarmReceiver
import moe.ouom.kantodo.notify.Notifier
import moe.ouom.kantodo.notify.Reminders
import moe.ouom.kantodo.sleep.SleepTracker
import moe.ouom.kantodo.text.AppWords
import moe.ouom.kantodo.usage.UsageTracker

class KantodoApp : Application() {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val settings by lazy { SettingsStore(this) }
    val reminders by lazy { Reminders(this, settings) { wakePush.trySend(Unit) } }

    /** 闹钟变化去抖后再提交给守护进程，重新登记时会连续修改几十次。 */
    private val wakePush = Channel<Unit>(Channel.CONFLATED)
    private val useLock = Mutex()
    val notifier by lazy { Notifier(this) }
    val guard by lazy { Guard(this) }
    private val db by lazy {
        Room.databaseBuilder<KantodoDb>(this, "kantodo.db")
            .setDriver(BundledSQLiteDriver())
            .setQueryCoroutineContext(Dispatchers.IO)
            .build()
    }
    val tasks by lazy { TaskRepository(db.tasks(), db.marks(), reminders) }
    val focus by lazy { FocusStore(this, db.trees(), reminders) }
    val focusControl by lazy { FocusControl(this) }
    val sleep by lazy { SleepTracker(this, db.sleep(), db.naps(), settings, guard) { focus.treesSince(it) } }
    val usage by lazy { UsageTracker(this, db.uses(), settings) }

    private val visibleState = MutableStateFlow(false)

    /** 是否有界面在前台，不含强提醒弹窗。 */
    val visible: StateFlow<Boolean> = visibleState

    /** 切换语言后更新通知渠道的名称。 */
    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        pickLanguage()
        notifier.channels()
    }

    /** 更新应用后进程可能按系统语言启动，忽略应用单独设置的语言，这里补上。 */
    private fun pickLanguage() {
        val own = if (Build.VERSION.SDK_INT >= 33) getSystemService(LocaleManager::class.java).applicationLocales else LocaleList.getEmptyLocaleList()
        AppWords.context = if (own.isEmpty || own[0] == resources.configuration.locales[0]) this
        else createConfigurationContext(Configuration().apply { setLocales(own) })
    }

    override fun onCreate() {
        super.onCreate()
        pickLanguage()
        Words.current = AppWords
        moe.ouom.kantodo.ui.TextTrace.on = applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            private var started = 0
            override fun onActivityStarted(activity: Activity) {
                if (activity !is AlertActivity) visibleState.value = ++started > 0
            }

            override fun onActivityStopped(activity: Activity) {
                if (activity !is AlertActivity) visibleState.value = --started > 0
            }

            override fun onActivityCreated(activity: Activity, state: Bundle?) = pickLanguage()
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, state: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })
        scope.launch { runCatching { guard.local.resume() } }
        scope.launch {
            for (x in wakePush) {
                delay(WAKE_SETTLE_MS)
                runCatching { pushWakes() }
            }
        }
    }

    /** 把闹钟时刻提交给守护进程。无 root、未装模块或版本过旧时跳过。 */
    private suspend fun pushWakes() {
        // 进程刚启动时还不知道守护进程的状态
        val status = guard.status.value.takeIf { it.link != GuardLink.CHECKING } ?: guard.refresh()
        if (status.link == GuardLink.READY && status.wakes) guard.wake(reminders.wakeTimes())
    }

    /** 稍后重新提交时刻表，同时作为唤醒应答。 */
    fun wakeSoon() {
        wakePush.trySend(Unit)
    }

    /** 重新登记全部闹钟。开机、改时间、被守护进程唤醒时调用。 */
    suspend fun restore() = restoreLock.withLock {
        runCatching { guard.local.resume() }
        // 重新登记前先记下过期未响的闹钟
        val missed = reminders.missed()
        tasks.settle().forEach { notifier.task(it, AlertKind.FINISH, null) }
        tasks.rollForward()
        tasks.resyncReminders()
        reminders.briefs()
        useCheck()
        reminders.focusEnd(focus.session.value?.timer?.endsAt)
        // 补发未响的闹钟。系统延迟放行的同一闹钟由 claim 去重
        missed.forEach { runCatching { AlarmReceiver.handle(this, it) } }
        wakeSoon()
    }

    private val restoreLock = Mutex()
    private val claimed = HashMap<String, Long>()

    /** 认领一个闹钟，已被认领返回 false。系统触发与补发以先到者为准。 */
    fun claim(key: String, due: Long): Boolean = synchronized(claimed) { claimed.put(key, due) != due }

    /** 到点检查今天的娱乐时长并安排下一次。闹钟和守护进程唤醒可能同时触发，串行执行。 */
    suspend fun useCheck() = useLock.withLock {
        if (reminders.useDue()) {
            runCatching { usage.check() }.getOrNull()?.let(notifier::usage)
            reminders.usage(fired = true)
        } else reminders.usage()
    }

    fun noteSleep(status: GuardStatus) {
        if ((status.link != GuardLink.READY && status.link != GuardLink.SETUP) || status.rule == settings.values.value.sleep) return
        // 停用时保留时段，重新开启后沿用
        settings.update { it.copy(sleep = status.rule, lastSleep = status.rule ?: it.sleep ?: it.lastSleep) }
        resync()
    }

    fun resync() {
        scope.launch {
            tasks.resyncReminders()
            reminders.briefs()
            reminders.usage()
        }
    }

    private companion object {
        const val WAKE_SETTLE_MS = 400L
    }
}

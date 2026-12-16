package moe.ouom.kantodo.guard

import android.app.AlarmManager
import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.telecom.TelecomManager
import android.util.AtomicFile
import java.io.File
import java.io.IOException
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.TimeZone
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import moe.ouom.kantodo.KantodoApp
import moe.ouom.kantodo.core.Busy
import moe.ouom.kantodo.core.Front
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.core.GuardNote
import moe.ouom.kantodo.core.GuardStatus
import moe.ouom.kantodo.core.Keeper
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.lock.LockActivity
import moe.ouom.kantodo.notify.AlarmReceiver

/**
 * 没有 root 时由应用自己执行的守护。规则在 [Keeper]，这里负责调度和具体动作。
 * 锁屏和拉回需要 [NightService]；服务没开时仍按时变灰和恢复。
 */
class LocalGuard(private val app: KantodoApp) : Keeper.Hands {
    private val dir = File(app.noBackupFilesDir, "guard").apply { mkdirs() }
    private val file = AtomicFile(File(dir, "state"))
    private val logs = File(dir, "log")
    private val powers = File(dir, "power")

    private val power = app.getSystemService(PowerManager::class.java)
    private val keyguards = app.getSystemService(KeyguardManager::class.java)
    private val audio = app.getSystemService(AudioManager::class.java)
    private val alarms = app.getSystemService(AlarmManager::class.java)

    private val mutex = Mutex()
    private val pokes = Channel<Unit>(Channel.CONFLATED)
    private val gray = Gray(app) { on ->
        service?.run {
            // 锁定时应用自己的界面已经是灰色，不再盖
            val own = !trying && (LockActivity.up || front == app.packageName)
            app.mainExecutor.execute { cover(on && !own) }
        }
    }

    /** 正在试看变灰的效果。 */
    @Volatile private var trying = false

    @Volatile private var service: NightService? = null
    private var loop: Job? = null
    private var armed: Long? = null

    private val keeper by lazy { Keeper(runCatching { file.readFully().decodeToString() }.getOrDefault(""), this) }

    val running: Boolean get() = service != null
    val way: GrayWay get() = gray.way

    fun attach(s: NightService) {
        service = s
        app.notifier.dismissGuardOff()
        loop?.cancel()
        loop = app.scope.launch {
            while (isActive) {
                val wait = beat()
                if (wait == null) pokes.receive() else withTimeoutOrNull(wait) { pokes.receive() }
            }
        }
    }

    fun detach(s: NightService) {
        if (service !== s) return
        service = null
        loop?.cancel()
        app.scope.launch {
            mutex.withLock {
                if (keeper.idle) return@launch
                log("无障碍服务已关闭")
                // 灰罩随服务消失，其余办法继续
                arm()
            }
            checkOff()
        }
    }

    /** 服务没开时提醒一次。更新应用或进程刚启动时会断开片刻，等一下再看。 */
    private suspend fun checkOff() {
        delay(OFF_MS)
        if (!running) app.notifier.guardOff()
    }

    /** 亮灭屏、换应用时立即处理一次。 */
    fun poke() {
        pokes.trySend(Unit)
    }

    /** 推进一次，返回下一次的等待毫秒数，null 表示没有要做的事。闹钟、开机和服务循环共用。 */
    suspend fun beat(): Long? = mutex.withLock {
        keeper.tick(lit())
        arm()
        // 亮屏时每秒计时，熄屏后只等闹钟和亮屏广播
        if (keeper.status(GuardLink.READY).locked && awake) 1000L else keeper.nextIn()?.let { it * 1000L }
    }

    /** 有未完成的状态时才需要在进程启动后恢复。 */
    suspend fun resume() {
        if (file.baseFile.exists()) beat()
    }

    suspend fun status(reason: GuardLink): GuardStatus = change(reason) { tick(lit()) }
    suspend fun set(window: SleepWindow, reason: GuardLink) = change(reason) { set(window) }
    suspend fun disable(reason: GuardLink) = change(reason) { disable() }
    suspend fun skipTonight(reason: GuardLink) = change(reason) { skipTonight() }
    suspend fun hold(seconds: Int, reason: GuardLink) = change(reason) { hold(seconds) }

    private suspend fun change(reason: GuardLink, act: Keeper.() -> Unit): GuardStatus = mutex.withLock {
        keeper.act()
        arm()
        val s = keeper.status(if (running) GuardLink.READY else GuardLink.SETUP).copy(rootless = reason)
        // 没有服务就不会锁屏，不显示倒计时
        if (running) s else s.copy(everySec = 0)
    }.also { poke() }

    /** 这边设定的时段，没有则为 null。 */
    suspend fun rule(): SleepWindow? = if (file.baseFile.exists()) mutex.withLock { keeper.status(GuardLink.READY).rule } else null

    /** root 守护可用时撤掉这边的规则，避免两边同时执行。 */
    suspend fun standDown() {
        if (file.baseFile.exists()) mutex.withLock {
            keeper.standDown()
            arm()
        }
    }

    /** 试几秒变灰的效果，锁定中不动。 */
    suspend fun preview() {
        mutex.withLock {
            if (trying || keeper.status(GuardLink.READY).locked) return
            trying = true
            gray.set(true)
        }
        try {
            delay(PREVIEW_MS)
        } finally {
            withContext(NonCancellable) {
                mutex.withLock {
                    trying = false
                    if (!keeper.status(GuardLink.READY).locked) gray.set(false)
                }
            }
        }
    }

    fun nightLog(): String? = logs.takeIf { it.exists() }?.readText()
    fun powerLog(): String? = powers.takeIf { it.exists() }?.readText()

    /** 充电线插拔记录，格式与守护模块一致。 */
    fun power(on: Boolean) {
        app.scope.launch { runCatching { append(powers, "${System.currentTimeMillis() / 1000} ${if (on) 1 else 0}") } }
    }

    private fun lit(): Int = if (awake) service?.litAt?.let { (up - it).coerceAtLeast(0).toInt() } ?: 0 else 0

    /** 服务循环在休眠时不走，关键时刻另设闹钟。 */
    private fun arm() {
        val at = keeper.nextIn()?.let { up + it }
        if (at == armed) return
        armed = at
        val intent = PendingIntent.getBroadcast(app, 0, Intent(app, AlarmReceiver::class.java).setAction(AlarmReceiver.GUARD), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        when {
            at == null -> alarms.cancel(intent)
            alarms.canScheduleExactAlarms() -> alarms.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at * 1000 + 200, intent)
            else -> alarms.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at * 1000 + 200, intent)
        }
    }

    override val up: Long get() = SystemClock.elapsedRealtime() / 1000
    override val wall: Long get() = System.currentTimeMillis() / 1000
    override val auto: Boolean get() = Settings.Global.getInt(app.contentResolver, Settings.Global.AUTO_TIME, 1) == 1
    override val zone: Int get() = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000
    override val boot: Int get() = Settings.Global.getInt(app.contentResolver, Settings.Global.BOOT_COUNT, 0)
    override val awake: Boolean get() = power.isInteractive
    override val keyguard: Boolean get() = keyguards.isKeyguardLocked

    override val front: Front
        get() {
            if (LockActivity.up && !covered()) return Front.LOCK
            // 没有服务就不知道前台是谁，不拉回，免得打断拨号
            val s = service ?: return Front.PHONE
            val now = s.front
            if (now in PHONES || now == dialer()) return Front.PHONE
            // 新界面的事件比切换晚到，拨号应用冷启动时可能晚几秒
            if ((now == app.packageName || s.frontAt < LockActivity.dialedAt) && SystemClock.elapsedRealtime() - LockActivity.dialedAt < DIAL_MS) return Front.PHONE
            if (now == app.packageName && LockActivity.leftMs < LEAVE_MS) return Front.LOCK
            return Front.OTHER
        }

    /** 锁定界面失去焦点后又出现了别的界面，例如最近任务。通知栏不算。 */
    private fun covered(): Boolean {
        val blurred = LockActivity.blurredAt ?: return false
        return service?.run { front != app.packageName && frontAt > blurred - LEAVE_MS } == true
    }

    private fun dialer() = app.getSystemService(TelecomManager::class.java)?.let { it.defaultDialerPackage ?: it.systemDialerPackage }

    override fun busy(): Busy? = when {
        audio.mode != AudioManager.MODE_NORMAL -> Busy.CALL
        audio.activePlaybackConfigurations.any { it.audioAttributes.usage in RINGING } -> Busy.ALARM
        service?.front in MAPS -> Busy.MAP
        else -> null
    }

    override fun gray(on: Boolean) {
        gray.set(on)
        // 锁屏提醒不留到结束之后
        if (!on) app.notifier.dismissGuard()
    }

    override fun lockScreen(): Boolean = service?.lock() == true

    override fun pullBack() {
        val s = service ?: return
        s.closeShade()
        runCatching { s.startActivity(Intent(s, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or Intent.FLAG_ACTIVITY_NO_ANIMATION)) }
    }

    override fun tell(note: GuardNote) {
        app.notifier.guard(note)
        if (note is GuardNote.Soon && !running) app.scope.launch { checkOff() }
    }

    override fun log(line: String) {
        runCatching { append(logs, "${LocalDateTime.now().format(STAMP)} $line") }
    }

    private fun append(to: File, line: String) {
        if (to.length() > LOG_MAX) to.writeText(to.readLines().let { it.drop(it.size / 2) }.joinToString("\n", postfix = "\n"))
        to.appendText("$line\n")
    }

    override fun save(text: String): Boolean {
        val out = try {
            file.startWrite()
        } catch (_: IOException) {
            return false
        }
        return try {
            out.write(text.encodeToByteArray())
            file.finishWrite(out)
            true
        } catch (_: IOException) {
            file.failWrite(out)
            false
        }
    }

    private companion object {
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss", java.util.Locale.ROOT)
        val RINGING = setOf(AudioAttributes.USAGE_ALARM, AudioAttributes.USAGE_NOTIFICATION_RINGTONE)

        /** 强制锁定期间允许停留的通话相关应用，另加默认拨号应用。 */
        val PHONES = setOf("com.android.phone", "com.android.server.telecom", "com.android.incallui", "com.samsung.android.incallui", "com.android.emergency")

        /** 前台为这些应用时不锁屏（导航），与守护脚本一致。 */
        val MAPS = setOf("com.autonavi.minimap", "com.google.android.apps.maps", "com.baidu.BaiduMap", "com.tencent.map")
        const val LOG_MAX = 65536L
        const val LEAVE_MS = 1500L
        const val DIAL_MS = 10_000L
        const val PREVIEW_MS = 5000L
        const val OFF_MS = 10_000L
    }
}

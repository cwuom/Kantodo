package moe.ouom.kantodo.sleep

import android.app.AlarmManager
import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.os.Process
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.ouom.kantodo.core.Nap
import moe.ouom.kantodo.core.Naps
import moe.ouom.kantodo.core.Sense
import moe.ouom.kantodo.core.Signal
import moe.ouom.kantodo.core.Sleep
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.data.NapDao
import moe.ouom.kantodo.data.SettingsStore
import moe.ouom.kantodo.data.SleepDao
import moe.ouom.kantodo.data.toNap
import moe.ouom.kantodo.data.toNight
import moe.ouom.kantodo.data.toRow
import moe.ouom.kantodo.guard.GuardClient
import moe.ouom.kantodo.lock.LockActivity

/** 睡眠检测。原始数据来自系统的使用情况记录，在本机计算和保存，不联网。 */
class SleepTracker(
    private val context: Context,
    private val dao: SleepDao,
    private val napDao: NapDao,
    private val settings: SettingsStore,
    private val guard: GuardClient,
    private val trees: suspend (Long) -> List<Tree>,
) {
    val nights: Flow<List<SleepNight>> = dao.observe().map { rows -> rows.map { it.toNight() } }
    val naps: Flow<List<Nap>> = napDao.observe().map { rows -> rows.map { it.toNap() } }
    private val syncing = Mutex()
    private val labels = ConcurrentHashMap<String, String>()
    private val zone get() = ZoneId.systemDefault()

    fun allowed(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    val on: Boolean get() = settings.values.value.track && allowed()

    /** 有 root 时直接授权，失败返回 false。 */
    suspend fun grant(): Boolean = allowed() || (guard.allowUsage(context.packageName, true) && allowed())

    /** 感知进程随记录睡眠的开关启停。 */
    suspend fun sense() = guard.sense(on)

    suspend fun all(): List<SleepNight> = dao.all().map { it.toNight() }
    suspend fun allNaps(): List<Nap> = napDao.all().map { it.toNap() }

    /** 确认小睡，null 为撤销确认。 */
    suspend fun mark(nap: Nap, real: Boolean?) = syncing.withLock { napDao.mark(nap.day.toEpochDay(), nap.asleep, real) }

    /** 重新识别尚未确定的夜晚，返回是否有新结果。 */
    suspend fun sync(now: LocalDateTime = LocalDateTime.now()): Boolean = syncing.withLock {
        if (!on) return@withLock false
        withContext(Dispatchers.Default) {
            val s = settings.values.value
            val today = now.toLocalDate()
            val known = all()
            val have = known.associateBy { it.day }
            // 前天以前的已确定；未保存过的向前补，系统最多保留一周多
            val days = (1L..KEEP_DAYS).map { today.minusDays(it) }.filter { d -> d >= today.minusDays(2) || d !in have }
            val from = days.min().atTime(4, 0).atZone(zone).toEpochSecond()
            val until = now.atZone(zone).toEpochSecond()
            val used = read(from, until)
            if (used.isEmpty()) return@withContext false
            // 以第一条使用记录为起点，仅有充电记录不足以识别
            val start = maxOf(from, used.minOf { it.at })
            val signals = used + power(start)
            val focus = trees(from * 1000).map { it.startedAt / 1000..(it.startedAt + it.spentMs) / 1000 }
            val sense = guard.senseLog()?.let { Sense.parse(it.lines(), start, until) }
            val line = Sleep.timeline(signals, focus, start, until, sense)
            val found = Sleep.scan(days, line, known, s.sleep, s.sleepNeed, zone).map { n -> n.copy(apps = n.apps.filter { shown(it.app) }.take(3)) }
            val fresh = found.filter { have[it.day] != it }
            if (fresh.isNotEmpty()) dao.put(fresh.map { it.toRow() })
            // 再处理小睡。原始记录不完整的日子跳过，避免覆盖已保存的
            val nights = known.filter { k -> found.none { it.day == k.day } } + found
            val old = allNaps()
            var changed = fresh.isNotEmpty()
            for (back in 0L..2L) {
                val d = today.minusDays(back)
                if (start > d.atTime(4, 0).atZone(zone).toEpochSecond()) continue
                val mine = old.filter { it.day == d }
                val next = Naps.merge(mine, Naps.find(d, line, nights, old, s.sleep, s.sleepNeed, zone))
                if (next == mine) continue
                napDao.clear(d.toEpochDay())
                napDao.put(next.filter { it.real == null }.map { it.toRow() })
                changed = true
            }
            changed
        }
    }

    private fun read(from: Long, until: Long): List<Signal> {
        val out = ArrayList<Signal>()
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(from * 1000, until * 1000) ?: return out
        val e = UsageEvents.Event()
        val lock = LockActivity::class.java.name
        // 应用内切换时旧界面的停止晚于新界面的启动
        val open = HashMap<String, HashSet<String>>()
        while (events.getNextEvent(e)) {
            val at = e.timeStamp / 1000
            when (e.eventType) {
                UsageEvents.Event.SCREEN_INTERACTIVE -> out += Signal(at, Signal.Kind.SCREEN_ON)
                UsageEvents.Event.KEYGUARD_HIDDEN -> out += Signal(at, Signal.Kind.UNLOCK)
                UsageEvents.Event.KEYGUARD_SHOWN -> out += Signal(at, Signal.Kind.LOCK)
                // 强制锁定界面由守护进程启动，不算用户操作
                UsageEvents.Event.ACTIVITY_RESUMED -> if (e.className != lock) {
                    open.getOrPut(e.packageName) { HashSet() } += e.className.orEmpty()
                    out += Signal(at, Signal.Kind.APP, e.packageName)
                }
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> {
                    val pages = open[e.packageName]
                    pages?.remove(e.className.orEmpty())
                    if (pages.isNullOrEmpty()) out += Signal(at, Signal.Kind.APP_END, e.packageName)
                }
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> {
                    open.clear()
                    out += Signal(at, Signal.Kind.SCREEN_OFF)
                }
                UsageEvents.Event.DEVICE_SHUTDOWN -> out += Signal(at, Signal.Kind.SHUTDOWN)
                UsageEvents.Event.DEVICE_STARTUP -> out += Signal(at, Signal.Kind.BOOT)
            }
        }
        return out
    }

    /** 充电线插拔记录，需要 root，可缺省。 */
    private suspend fun power(from: Long): List<Signal> = guard.powerLog().orEmpty().lineSequence().mapNotNull { l ->
        val p = l.trim().split(' ')
        val at = p.getOrNull(0)?.toLongOrNull()?.takeIf { it >= from } ?: return@mapNotNull null
        Signal(at, if (p.getOrNull(1) == "1") Signal.Kind.PLUG else Signal.Kind.UNPLUG)
    }.toList()

    suspend fun edit(day: LocalDate, asleep: Long, woke: Long) = syncing.withLock {
        val old = dao.get(day.toEpochDay())?.toNight()
        val s = settings.values.value
        val base = old ?: SleepNight(day, asleep, asleep, woke, planBed = s.sleep?.bed, planWake = s.sleep?.wake)
        // 丢弃修改后时段之外的醒来记录
        val wakes = base.wakes.filter { it.at > asleep && it.at < woke }
        val night = base.copy(
            down = minOf(base.down, asleep), asleep = asleep, woke = woke, wakes = wakes,
            awakeMin = if (wakes.size == base.wakes.size) base.awakeMin else wakes.sumOf { it.minutes },
            confidence = 100, flags = base.flags and (SleepNight.ALARM or SleepNight.SNOOZE), edited = true, skipped = false,
        )
        dao.put(listOf(night.toRow()))
    }

    suspend fun skip(day: LocalDate, skipped: Boolean) = syncing.withLock {
        val old = dao.get(day.toEpochDay()) ?: return@withLock
        dao.put(listOf(old.copy(skipped = skipped)))
    }

    /** 放弃手动修改并重新识别，原始记录已过期时为空。 */
    suspend fun reset(day: LocalDate) {
        dao.drop(day.toEpochDay())
        sync()
    }

    fun label(pkg: String): String = labels.getOrPut(pkg) {
        runCatching { context.packageManager.let { pm -> pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString() } }.getOrDefault(pkg.substringAfterLast('.'))
    }

    private val home: String? by lazy {
        context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
    }

    /** 桌面、系统界面和本应用不计入睡前应用。 */
    private fun shown(pkg: String) = pkg != home && pkg != context.packageName && pkg != "android" && pkg != "com.android.systemui" && !pkg.contains("launcher", ignoreCase = true)

    /** 其他应用设置的下一个闹钟。 */
    fun nextAlarm(): LocalDateTime? {
        val info = context.getSystemService(AlarmManager::class.java).nextAlarmClock ?: return null
        if (info.showIntent?.creatorPackage == context.packageName) return null
        return LocalDateTime.ofInstant(Instant.ofEpochMilli(info.triggerTime), zone)
    }

    private companion object {
        const val KEEP_DAYS = 9L
    }
}

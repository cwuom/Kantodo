package moe.ouom.kantodo.usage

import android.app.AppOpsManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Process
import androidx.core.content.edit
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import moe.ouom.kantodo.core.AppClass
import moe.ouom.kantodo.core.AppKinds
import moe.ouom.kantodo.core.AppTime
import moe.ouom.kantodo.core.Brief
import moe.ouom.kantodo.core.Usage
import moe.ouom.kantodo.core.UseDay
import moe.ouom.kantodo.core.UseEvent
import moe.ouom.kantodo.core.UseShare
import moe.ouom.kantodo.data.SettingsStore
import moe.ouom.kantodo.data.UseDao
import moe.ouom.kantodo.data.UseRow

/** 统计每天各应用的前台时长。系统原始记录只保留一周多，结果存本机数据库。 */
class UsageTracker(private val context: Context, private val dao: UseDao, private val settings: SettingsStore) {
    val days: Flow<List<UseDay>> = dao.observe().map { rows ->
        rows.groupBy { it.epochDay }.map { (d, r) -> UseDay(LocalDate.ofEpochDay(d), r.map { AppTime(it.app, it.seconds) }) }
    }
    private val syncing = Mutex()
    private val zone get() = ZoneId.systemDefault()
    private val labels = ConcurrentHashMap<String, String>()
    private val hints = ConcurrentHashMap<String, Int>()
    private val icons = object : LinkedHashMap<String, Bitmap>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Bitmap>?) = size > 48
    }

    private val told = context.getSharedPreferences("usage", Context.MODE_PRIVATE)

    fun allowed(): Boolean {
        val ops = context.getSystemService(AppOpsManager::class.java)
        return ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), context.packageName) == AppOpsManager.MODE_ALLOWED
    }

    /** 应用分类，用户修改优先，其次内置表和系统分类。 */
    fun kind(app: String, own: Map<String, AppClass> = settings.values.value.kinds): AppClass = own[app] ?: AppKinds.of(app, hint(app))

    private fun hint(app: String): AppClass? = hints.getOrPut(app) {
        val info = runCatching { context.packageManager.getApplicationInfo(app, 0) }.getOrNull() ?: return@getOrPut -1
        @Suppress("DEPRECATION")
        val game = info.flags and ApplicationInfo.FLAG_IS_GAME != 0
        when {
            game || info.category == ApplicationInfo.CATEGORY_GAME || info.category == ApplicationInfo.CATEGORY_VIDEO -> AppClass.FUN.ordinal
            info.category == ApplicationInfo.CATEGORY_SOCIAL || info.category == ApplicationInfo.CATEGORY_NEWS -> AppClass.FUN.ordinal
            else -> -1
        }
    }.let { AppClass.entries.getOrNull(it) }

    fun label(app: String): String = labels.getOrPut(app) {
        runCatching { context.packageManager.let { pm -> pm.getApplicationLabel(pm.getApplicationInfo(app, 0)).toString() } }.getOrDefault(app.substringAfterLast('.'))
    }

    /** 应用图标，边长 [px]，已卸载返回 null。 */
    fun icon(app: String, px: Int): Bitmap? {
        synchronized(icons) { icons[app] }?.let { return it }
        val drawable = runCatching { context.packageManager.getApplicationIcon(app) }.getOrNull() ?: return null
        val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
        drawable.setBounds(0, 0, px, px)
        drawable.draw(Canvas(bitmap))
        synchronized(icons) { icons[app] = bitmap }
        return bitmap
    }

    /** 更新每天的用时。今天和昨天总是重算，更早的只补缺失的；[deep] 为 false 只算今天。返回是否有变化。 */
    suspend fun sync(now: Long = System.currentTimeMillis(), deep: Boolean = true): Boolean = syncing.withLock {
        if (!allowed()) return@withLock false
        withContext(Dispatchers.Default) {
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val have = if (deep) dao.daysSince(today.minusDays(KEEP_DAYS).toEpochDay()).toSet() else emptySet()
            val want = (0L..(if (deep) KEEP_DAYS else 0L)).map { today.minusDays(it) }.filter { d -> d >= today.minusDays(1) || d.toEpochDay() !in have }
            // 向前多读一段，以衔接零点前已打开的应用
            val from = want.min().atStartOfDay(zone).toInstant().toEpochMilli() - LEAD
            val found = Usage.days(read(from, now), now, zone)
            var changed = false
            for (d in want) {
                val rows = found[d].orEmpty().filterKeys(::shown).map { UseRow(d.toEpochDay(), it.key, it.value) }
                // 系统已无当天原始记录时不覆盖已保存的
                if (rows.isEmpty()) continue
                if (dao.on(d.toEpochDay()).toSet() == rows.toSet()) continue
                dao.put(rows)
                dao.trim(d.toEpochDay(), rows.map { it.app })
                changed = true
            }
            changed
        }
    }

    private fun read(from: Long, until: Long): List<UseEvent> {
        val out = ArrayList<UseEvent>()
        val events = context.getSystemService(UsageStatsManager::class.java).queryEvents(from, until) ?: return out
        val e = UsageEvents.Event()
        while (events.getNextEvent(e)) {
            val kind = when (e.eventType) {
                UsageEvents.Event.ACTIVITY_RESUMED -> UseEvent.Kind.OPEN
                UsageEvents.Event.ACTIVITY_PAUSED, UsageEvents.Event.ACTIVITY_STOPPED -> UseEvent.Kind.CLOSE
                UsageEvents.Event.SCREEN_NON_INTERACTIVE -> UseEvent.Kind.SCREEN_OFF
                UsageEvents.Event.DEVICE_SHUTDOWN -> UseEvent.Kind.SHUTDOWN
                UsageEvents.Event.DEVICE_STARTUP -> UseEvent.Kind.BOOT
                else -> continue
            }
            out += UseEvent(e.timeStamp, kind, e.packageName.orEmpty(), e.className.orEmpty())
        }
        return out
    }

    suspend fun on(day: LocalDate): List<AppTime> = dao.on(day.toEpochDay()).map { AppTime(it.app, it.seconds) }

    suspend fun today(now: Long = System.currentTimeMillis()): UseShare = Usage.share(on(Instant.ofEpochMilli(now).atZone(zone).toLocalDate()), ::kind)

    /** 重算今天，超限时返回提醒文案；之后娱乐每增加半小时再提醒一次。 */
    suspend fun check(now: Long = System.currentTimeMillis()): Brief? {
        val s = settings.values.value
        if (!s.funWarn || !allowed()) return null
        sync(now, deep = false)
        val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
        val apps = on(today)
        val share = Usage.share(apps, ::kind)
        val before = told.getInt("play", -1).takeIf { it >= 0 && told.getLong("day", -1) == today.toEpochDay() }
        if (!Usage.warn(share, s.useLimit, before)) return null
        told.edit { putLong("day", today.toEpochDay()).putInt("play", share.play) }
        return Usage.warning(share, apps.filter { kind(it.app) == AppClass.FUN }.sortedByDescending { it.seconds }.map { label(it.app) to it.seconds })
    }

    private val home: String? by lazy {
        context.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)?.activityInfo?.packageName
    }

    /** 不统计桌面、系统界面、权限和安装器窗口以及本应用。 */
    private fun shown(app: String) = app.isNotEmpty() && app != home && app != context.packageName && app != "android" && app != "com.android.systemui" &&
        SYSTEM.none { app.contains(it, ignoreCase = true) }

    private companion object {
        val SYSTEM = listOf("launcher", "permissioncontroller", "packageinstaller")
        const val KEEP_DAYS = 9L
        const val LEAD = 3 * 3600_000L
    }
}

package moe.ouom.kantodo.data

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import moe.ouom.kantodo.core.AppClass
import moe.ouom.kantodo.core.Figure
import moe.ouom.kantodo.core.Sleep
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Species
import moe.ouom.kantodo.core.UseLimit
import moe.ouom.kantodo.core.WorkCalendar
import java.util.TimeZone

data class Settings(
    val morning: Boolean = true,
    val evening: Boolean = true,
    val nudge: Boolean = true,
    /** 专注时离开应用则暂停。 */
    val strict: Boolean = true,
    val species: Species = Species.CAMPHOR,
    val weekly: Boolean = true,
    /** 缺勤率目标，百分比。 */
    val goal: Int = 10,
    /** 统计页展示的指标及顺序。 */
    val figures: List<Figure> = Figure.entries,
    /** 最近从守护进程读到的睡眠时段，无 root 时也用于安排提醒。 */
    val sleep: SleepWindow? = null,
    /** 停用前的睡眠时段，重新开启时沿用。 */
    val lastSleep: SleepWindow? = null,
    val track: Boolean = true,
    /** 睡眠目标分钟数，未设则取时段长度。 */
    val need: Int? = null,
    val kinds: Map<String, AppClass> = emptyMap(),
    /** 娱乐占比上限，百分比。 */
    val funLimit: Int = 40,
    /** 娱乐时长下限，未达到时不判定超限。 */
    val funFloor: Int = 60,
    val funWarn: Boolean = true,
    /** 强提醒，关闭后只发通知。 */
    val strong: Boolean = true,
    /** 休息日和调休是否按中国大陆的安排。 */
    val holidays: Boolean = true,
) {
    val sleepNeed: Int get() = need ?: Sleep.need(sleep)

    val useLimit: UseLimit get() = UseLimit(funLimit, funFloor)
}

class SettingsStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(read())
    val values: StateFlow<Settings> = state

    init {
        WorkCalendar.observed = state.value.holidays
    }

    fun update(change: (Settings) -> Settings) {
        val new = change(state.value)
        if (new == state.value) return
        state.value = new
        prefs.edit {
            putBoolean("morning", new.morning)
            putBoolean("evening", new.evening)
            putBoolean("nudge", new.nudge)
            putBoolean("strict", new.strict)
            putInt("species", new.species.ordinal)
            putBoolean("weekly", new.weekly)
            putInt("goal", new.goal)
            putString("figures", new.figures.joinToString(",") { it.name })
            putInt("bed", new.sleep?.bed ?: -1)
            putInt("wake", new.sleep?.wake ?: -1)
            putInt("lastBed", new.lastSleep?.bed ?: -1)
            putInt("lastWake", new.lastSleep?.wake ?: -1)
            putBoolean("track", new.track)
            putInt("need", new.need ?: -1)
            putString("kinds", new.kinds.entries.joinToString("\n") { "${it.key}=${it.value.ordinal}" })
            putInt("funLimit", new.funLimit)
            putInt("funFloor", new.funFloor)
            putBoolean("funWarn", new.funWarn)
            putBoolean("strong", new.strong)
            putBoolean("holidays", new.holidays)
        }
        WorkCalendar.observed = new.holidays
    }

    private fun read() = Settings(
        morning = prefs.getBoolean("morning", true),
        evening = prefs.getBoolean("evening", true),
        nudge = prefs.getBoolean("nudge", true),
        strict = prefs.getBoolean("strict", true),
        species = Species.entries.getOrElse(prefs.getInt("species", 0)) { Species.CAMPHOR },
        weekly = prefs.getBoolean("weekly", true),
        goal = prefs.getInt("goal", 10),
        figures = prefs.getString("figures", null)?.split(",")?.mapNotNull { n -> Figure.entries.find { it.name == n } } ?: Figure.entries,
        sleep = prefs.getInt("bed", -1).takeIf { it >= 0 }?.let { SleepWindow(it, prefs.getInt("wake", 0)) },
        lastSleep = prefs.getInt("lastBed", -1).takeIf { it >= 0 }?.let { SleepWindow(it, prefs.getInt("lastWake", 0)) },
        track = prefs.getBoolean("track", true),
        need = prefs.getInt("need", -1).takeIf { it > 0 },
        kinds = prefs.getString("kinds", null).orEmpty().lines().mapNotNull { l ->
            val (app, n) = l.split('=', limit = 2).takeIf { it.size == 2 } ?: return@mapNotNull null
            AppClass.entries.getOrNull(n.toIntOrNull() ?: -1)?.let { app to it }
        }.toMap(),
        funLimit = prefs.getInt("funLimit", 40),
        funFloor = prefs.getInt("funFloor", 60).coerceAtLeast(1),
        funWarn = prefs.getBoolean("funWarn", true),
        strong = prefs.getBoolean("strong", true),
        // 旧版本一直按大陆安排，升级后保持不变
        holidays = prefs.getBoolean("holidays", prefs.all.isNotEmpty() || inMainland(context)),
    )
}

/** 按系统的地区和时区判断，不受应用内语言影响。 */
private fun inMainland(context: Context): Boolean {
    val system = if (Build.VERSION.SDK_INT >= 33) context.getSystemService(LocaleManager::class.java).systemLocales else LocaleList.getDefault()
    return (0 until system.size()).any { system[it].country == "CN" } || TimeZone.getDefault().id in setOf("Asia/Shanghai", "Asia/Urumqi", "PRC")
}

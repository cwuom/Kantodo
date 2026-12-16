package moe.ouom.kantodo.ui.stats

import androidx.annotation.StringRes
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Attendance
import moe.ouom.kantodo.core.DayPart
import moe.ouom.kantodo.core.Entry
import moe.ouom.kantodo.core.Fix
import moe.ouom.kantodo.core.Outcome
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.text.str

/** 顶部图表的内容。 */
enum class Metric(@param:StringRes private val name_: Int) {
    ATTEND(R.string.metric_attend), FOCUS(R.string.tab_focus), NIGHT(R.string.tab_sleep), USE(R.string.apps);

    val label: String get() = str(name_)
}

enum class Section(@param:StringRes private val name_: Int) {
    VIEW(R.string.overview), ITEMS(R.string.section_items), RECORDS(R.string.section_records);

    val label: String get() = str(name_)
}

/** 任务范围。 */
sealed interface Scope {
    val label: String

    data object All : Scope {
        override val label get() = str(R.string.scope_all)
    }

    data object Must : Scope {
        override val label get() = str(R.string.scope_must)
    }

    data class Tag(val name: String) : Scope {
        override val label = "#$name"
    }

    data class Item(val series: String, override val label: String) : Scope
}

enum class Kind(@param:StringRes private val name_: Int) {
    ALL(R.string.kind_all), MISSED(R.string.missed), LATE(R.string.made_up), TARDY(R.string.kind_tardy), LEAVE(R.string.excused), MOVED(R.string.moved), ON_TIME(R.string.on_time);

    val label: String get() = str(name_)

    fun test(e: Entry): Boolean = when (this) {
        ALL -> true
        MISSED -> e.outcome == Outcome.MISSED
        LATE -> e.outcome == Outcome.LATE
        TARDY -> e.outcome.due && e.outcome != Outcome.MISSED && e.delayMin != null && !Attendance.punctual(e)
        LEAVE -> e.outcome == Outcome.LEAVE
        MOVED -> e.outcome == Outcome.MOVED
        ON_TIME -> e.outcome == Outcome.ON_TIME
    }
}

enum class Sort(@param:StringRes private val name_: Int) {
    NAME(R.string.sort_name), DUE(R.string.sort_due), MISSED(R.string.missed), RATE(R.string.sort_rate), STREAK(R.string.sort_streak);

    val label: String get() = str(name_)
}

enum class StatsSheet { PERIOD, SCOPE, GOAL, FIGURES, MORE, NIGHT, NEED, LIMIT, APP, ARCHIVE }

/** 统计页的状态，离开后保留。 */
@Stable
class StatsState {
    var metric by mutableStateOf(Metric.ATTEND)
        private set
    var section by mutableStateOf(Section.VIEW)
    var scope by mutableStateOf<Scope>(Scope.All)
    var sheet by mutableStateOf<StatsSheet?>(null)

    private var length by mutableIntStateOf(7)

    /** 自选或翻到的区间，null 为最近 [length] 天。 */
    private var fixed by mutableStateOf<Period?>(null)

    /** 图表上选中的数据点。 */
    var picked by mutableStateOf<Period?>(null)

    var kind by mutableStateOf(Kind.ALL)
    var slot by mutableStateOf<Pair<DayOfWeek, DayPart>?>(null)

    /** 每次跳转加一，页面据此滚动到明细。 */
    var jumps by mutableIntStateOf(0)
        private set

    var night by mutableStateOf<LocalDate?>(null)
        private set

    fun edit(day: LocalDate) {
        night = day
        sheet = StatsSheet.NIGHT
    }

    var app by mutableStateOf<String?>(null)
        private set

    fun retag(pkg: String) {
        app = pkg
        sheet = StatsSheet.APP
    }

    /** 从娱乐提醒进入时显示今天的应用。 */
    fun useToday(today: LocalDate) {
        switch(Metric.USE)
        show(Period.last(7, today), today)
        picked = Period(today, today)
    }

    var sort by mutableStateOf(Sort.MISSED)
        private set
    var rising by mutableStateOf(false)
        private set

    /** 图表区是否可见，影响状态栏文字颜色。 */
    var uncovered by mutableStateOf(true)
    val dark: Boolean get() = metric == Metric.NIGHT && uncovered

    /** 当前区间是否按月翻页，无法从日期推断。 */
    var monthly by mutableStateOf(false)
        private set

    fun period(today: LocalDate): Period = fixed?.let { if (monthly) Period.month(YearMonth.from(it.from), today) else it } ?: Period.last(length, today)

    fun show(p: Period, today: LocalDate, monthly: Boolean = false) {
        // 月初时“本月”可能与“近几天”是同一区间
        fixed = p.takeUnless { !monthly && it == Period.last(it.days, today) }
        length = p.days
        this.monthly = monthly
        picked = null
    }

    fun switch(m: Metric) {
        metric = m
        picked = null
    }

    fun order(by: Sort) {
        rising = if (by == sort) !rising else by == Sort.NAME
        sort = by
    }

    /** 跳到记录并应用筛选。 */
    fun look(k: Kind, at: Pair<DayOfWeek, DayPart>? = null) {
        if (metric != Metric.ATTEND) switch(Metric.ATTEND)
        kind = k
        slot = at
        section = Section.RECORDS
        jumps++
    }

    /** 执行建议对应的跳转，修改任务的除外。 */
    fun follow(fix: Fix) = when (fix) {
        is Fix.At -> look(Kind.MISSED, fix.day to fix.part)
        Fix.Tardy -> look(Kind.TARDY)
        Fix.Moved -> look(Kind.MOVED)
        Fix.Nights -> switch(Metric.NIGHT)
        is Fix.Edit, Fix.Bed -> Unit
    }
}

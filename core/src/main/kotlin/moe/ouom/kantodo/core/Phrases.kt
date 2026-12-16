package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.LocalDate

/** 导出文字里的说法，[QuickAdd] 能读回来。中文界面写中文，其余语言写英文。 */
internal sealed interface Phrases {
    val header: List<String>
    val yes: String
    val must: String
    fun date(d: LocalDate, today: LocalDate): String
    fun starting(date: String): String

    /** 带起止时段和截止日期。 */
    fun repeat(r: Repeat, today: LocalDate): String
    fun minutes(n: Int): String
    fun alerts(leads: List<Int>): String
    fun priority(p: Priority): String
    fun step(x: String): String
    fun note(x: String): String

    /** 标题里有会被误认的词时加引号，原样读回。 */
    fun quote(x: String): String

    companion object {
        val current: Phrases get() = if (!Words.chinese) EnglishPhrases else if (Words.traditional) traditional else simplified
    }
}

/** 一年以内的日期不写年份。 */
private fun near(d: LocalDate, today: LocalDate) = d >= today && d < today.plusYears(1)

private val simplified = ChinesePhrases("分钟", "小时", "备注", listOf("标题", "日期", "时间", "时长(分钟)", "重复", "标签", "必做", "优先级", "第一步", "备注", "提醒"))
private val traditional = ChinesePhrases("分鐘", "小時", "備註", listOf("標題", "日期", "時間", "時長(分鐘)", "重複", "標籤", "必做", "優先級", "第一步", "備註", "提醒"))

private class ChinesePhrases(private val minute: String, private val hour: String, private val remark: String, override val header: List<String>) : Phrases {
    override val yes = "是"
    override val must = "必做"
    override fun date(d: LocalDate, today: LocalDate) = "${d.monthValue}月${d.dayOfMonth}日".let { if (near(d, today)) it else "${d.year}年$it" }
    override fun starting(date: String) = "${date}起"

    override fun repeat(r: Repeat, today: LocalDate) = listOfNotNull(
        r.text,
        if (r.intraday) "%02d:%02d到%02d:%02d".format(r.from.hour, r.from.minute, r.to.hour, r.to.minute) else null,
        r.until?.let { "到" + date(it, today) },
    ).joinToString(" ")

    override fun minutes(n: Int) = "$n$minute"

    override fun alerts(leads: List<Int>) = if (leads.isEmpty()) "不用提醒" else leads.joinToString("和", postfix = "提醒") {
        if (it == Lead.EVENING) "前一天" else if (it >= 1440 && it % 1440 == 0) "提前${it / 1440}天" else if (it < 60) "提前$it$minute" else if (it % 60 == 0) "提前${it / 60}$hour" else "提前${it / 60}$hour${it % 60}$minute"
    }

    override fun priority(p: Priority) = when (p) { Priority.HIGH -> "高"; Priority.MEDIUM -> "中"; Priority.LOW -> "低"; Priority.NONE -> "" }
    override fun step(x: String) = "第一步：$x"
    override fun note(x: String) = "$remark：$x"
    override fun quote(x: String) = "「$x」"
}

private object EnglishPhrases : Phrases {
    private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val DAYS = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private val NTH = mapOf(1 to "first", 2 to "second", 3 to "third", 4 to "fourth", 5 to "fifth", -1 to "last")

    override val header = listOf("Title", "Date", "Time", "Duration (min)", "Repeat", "Tags", "Must", "Priority", "First step", "Note", "Reminder")
    override val yes = "yes"
    override val must = "must-do"
    override fun date(d: LocalDate, today: LocalDate) = "${MONTHS[d.monthValue - 1]} ${d.dayOfMonth}".let { if (near(d, today)) it else "$it, ${d.year}" }
    override fun starting(date: String) = "starting $date"

    private fun every(n: Int, unit: String) = if (n == 1) "every $unit" else "every $n ${unit}s"
    private fun days(set: Set<DayOfWeek>) = set.sorted().joinToString(", ") { DAYS[it.ordinal] }
    private fun off(e: Except) = when (e) { Except.WORKDAY -> "workdays"; Except.REST -> "days off"; else -> "holidays" }

    override fun repeat(r: Repeat, today: LocalDate): String = listOfNotNull(
        when (r.unit) {
            RepeatUnit.MINUTE -> every(r.every, "minute")
            RepeatUnit.HOUR -> every(r.every, "hour")
            RepeatUnit.DAY -> if (r.every == 1 && r.weekdays.isEmpty() && r.except == Except.REST) "every workday" else if (r.every == 1 && r.weekdays.isEmpty() && r.except == Except.WORKDAY) "every day off" else every(r.every, "day")
            RepeatUnit.WEEK -> if (r.weekdays.isEmpty()) every(r.every, "week") else if (r.every == 1) "every ${days(r.weekdays)}" else "${every(r.every, "week")} on ${days(r.weekdays)}"
            RepeatUnit.MONTH -> every(r.every, "month") + when {
                r.nth != null -> " on the ${NTH.getValue(r.nth.nth)} ${DAYS[r.nth.day.ordinal]}"
                r.monthDays.isEmpty() -> ""
                else -> " on the " + (r.monthDays.filter { it > 0 }.sorted().map(::ordinal) + r.monthDays.filter { it < 0 }.map { "last day" }).joinToString(", ")
            }
            RepeatUnit.YEAR -> every(r.every, "year")
        },
        if (r.unit != RepeatUnit.WEEK && r.weekdays.isNotEmpty()) "only on ${days(r.weekdays)}" else null,
        when {
            r.except == Except.NONE || r.unit == RepeatUnit.DAY && r.every == 1 && r.weekdays.isEmpty() && r.except != Except.HOLIDAY -> null
            !r.shifts -> "except ${off(r.except)}"
            r.shift == Shift.LATER -> "later if on ${off(r.except)}"
            else -> "earlier if on ${off(r.except)}"
        },
        if (r.intraday) "from %02d:%02d to %02d:%02d".format(r.from.hour, r.from.minute, r.to.hour, r.to.minute) else null,
        r.until?.let { "until ${date(it, today)}" },
    ).joinToString(" ")

    private fun ordinal(n: Int) = "$n" + if (n in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }

    override fun minutes(n: Int) = "for $n min"

    override fun alerts(leads: List<Int>) = if (leads.isEmpty()) "no reminder" else "remind " + leads.joinToString(" and ") {
        if (it == Lead.EVENING) "the evening before" else if (it >= 1440 && it % 1440 == 0) "${it / 1440} d before" else if (it < 60) "$it min before" else if (it % 60 == 0) "${it / 60} h before" else "${it / 60} h ${it % 60} min before"
    }

    override fun priority(p: Priority) = when (p) { Priority.HIGH -> "high"; Priority.MEDIUM -> "medium"; Priority.LOW -> "low"; Priority.NONE -> "" }
    override fun step(x: String) = "first step: $x"
    override fun note(x: String) = "note: $x"
    override fun quote(x: String) = "“$x”"
}

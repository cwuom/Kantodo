package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

// 西文的词前后不能再接字母或数字。不用 \b：它对带变音符号的字母和西里尔字母的处理因平台而异
private const val A = "(?<![\\p{L}\\d])"
private const val Z = "(?![\\p{L}\\d])"

/** 后面跟着这些词，数字就是数量而不是几分。 */
private const val COUNTED = "sec(?:ond)?s?|reps?|people|guests|pages?|push-?ups|squats|seg(?:undos)?|personas?|paginas?|flexiones|secondes|personnes|pompes|sekunden|personen|seiten|liegestutze|pessoas|flexoes|секунд|человек|страниц|отжиманий|приседаний|km|kg|м|км|x"

/**
 * 用空格分词的语言。各项都是去掉变音符号后的小写正则片段，不含捕获组。
 */
internal class Western(
    tag: String,
    private val fullDays: List<String>,
    private val shortDays: List<String>,
    /** 习惯性的说法，如 mondays、los lunes、montags。 */
    habitBefore: String,
    habitDays: List<String>,
    private val months: List<String>,
    private val numbers: Map<String, Int>,
    private val ordinals: List<Pair<String, Int>>,
    /** 分钟、小时、天、周、月、年。 */
    private val units: List<String>,
    private val halfHour: String,
    private val quarterHour: String,
    private val andHalf: String,
    private val oneAndHalf: String = "(?!)",
    private val andQuarter: String = "(?!)",
    every: String,
    other: String,
    and: String,
    to: String,
    from: String,
    /** 星期和日期前的介词与冠词。 */
    on: String,
    ofMonth: String,
    monthlyPrefix: String = "(?!)",
    of: String,
    /** “几号”前面的词；[plainDom] 表示后面不必带序数后缀。 */
    domBefore: String,
    plainDom: Boolean = true,
    private val lastDay: String,
    ordinalSuffix: String,
    next: String,
    nextAfter: String,
    `this`: String,
    by: String,
    until: String,
    untilAfter: String = "(?!)",
    inFuture: String,
    later: String,
    /** “через час”省略了数词。 */
    oneImplied: Boolean = false,
    at: String,
    oclock: String,
    /** 时和分之间的符号。 */
    hourSep: String,
    bareAt: Boolean = true,
    halfTo: String = "(?!)",
    noon: String,
    midnight: String,
    amPm: Boolean = false,
    exactHours: Boolean = true,
    /** “8h”既可以是八点也可以是八小时，大于等于 7 时按钟点。 */
    hourMark: Boolean = false,
    monthFirst: Boolean = false,
    dottedDates: Boolean = false,
    adverbs: List<Pair<String, String>>,
    nouns: List<Pair<String, String>>,
    near: List<Near>,
    fixed: List<Fixed>,
    streak: String,
    times: List<String>,
    forTime: String,
    remind: String,
    remindBefore: String,
    remindAhead: String = "(?!)",
    eve: String,
    noAlert: String,
    except: String,
    only: String,
    later1: String,
    earlier: String,
    private val weekends: String,
    private val holidays: String,
    private val daysOff: String,
    private val workdays: String,
    levels: Triple<String, String, String>,
    urgent: String,
    must: String,
    note: String,
    step: String,
    filler: String,
    please: String,
) : Tongue(tag) {
    override fun fold(x: String) = String(CharArray(x.length) { Tongue.fold(x[it]) })

    private val number = "(?:\\d{1,3}(?:[.,]\\d{1,2})?|(?:${numbers.keys.sortedByDescending { it.length }.joinToString("|")})(?=\\s))"
    private val minute = units[0]
    private val hour = units[1]
    private val unitWord = units.joinToString("|")
    private val full = fullDays.joinToString("|")
    private val short = shortDays.joinToString("|")
    private val habitual = habitDays.joinToString("|")
    private val dayWord = "(?:$full|$short)$Z\\.?"
    private val join = "\\s*(?:[,/&+]\\s*(?:(?:$and)\\s+)?|(?<=\\s)(?:$and)\\s+)(?:(?:$on)\\s+)?"
    private val dayList = "$dayWord(?:$join$dayWord)*"
    private val monthWord = months.joinToString("|")
    private val ordinal = ordinals.joinToString("|") { it.first }
    private val dom = "(?:$lastDay|\\d{1,2}(?:$ordinalSuffix)?(?![\\d:]|\\s*(?:$unitWord|am|pm)$Z))"
    private val domList = "$dom(?:$join$dom)*"
    private val hourMinute = "(?:$number|$oneAndHalf)\\s*(?:$hour)$Z(?:\\s*(?:$andHalf)$Z|\\s*(?:(?:$and)\\s+)?\\d{1,2}\\s*(?:$minute)$Z)?"
    private val length = "(?:(?:$halfHour|$quarterHour)$Z|\\d{1,2}\\s?h\\s?[0-5]\\d$Z(?:\\s*(?:$minute)$Z)?|$hourMinute|$number\\s*(?:$minute)$Z)"
    private val longer = "(?:$length|$number\\s*(?:${units[2]}|${units[3]})$Z)"
    private val ahead = "(?:(?:$remindAhead)\\s+)?$longer(?:\\s*(?:$remindBefore)$Z)?"
    private val lead = "(?:(?:$eve)$Z|$ahead)"
    private val leads = "$lead(?:\\s*(?:,|(?:$and)\\s)\\s*$lead)*"
    private val part = adverbs.joinToString("|") { it.first }

    override val priority = Rule("!(?:(${levels.first})|(${levels.second})|(${levels.third}))$Z|!{2,3}(?=\\s|$)", "high", "medium", "low")
    override val urgent = Regex("(?<![^\\s])[\\[(]?(?:$urgent)(?:[\\])]|:|$)|[\\[(](?:$urgent)[\\])]")
    override val must = Regex("!?$A(?:$must)$Z")
    override val note = Regex("(?:^|[\\s,;.\uE000])(?:$note)\\s*:\\s*(.+)$")
    override val step = Regex("(?:^|[\\s,;.\uE000])(?:$step)\\s*:\\s*(.+)$")

    override val noAlert = Regex("$A(?:$noAlert)$Z")
    override val alerts = listOf(
        Regex("$A(?:$remind)\\s+$leads"),
        Regex("$A$leads\\s+(?:$remind)$Z"),
        Regex("$A(?:(?:$remindAhead)\\s+)?$longer\\s*(?:$remindBefore)$Z(?=\\s*(?:[,;.\uE000]|$))"),
    )
    override val eve = Regex("$A(?:$eve)$Z")
    override val span = Regex("$A$longer")

    private val everyWord = "$A(?:$every)\\s+(?:(?:$on)\\s+)?"
    override val fixed = fixed
    override val repeating = Regex("$A(?:$every)$Z|$A(?:${habitBefore})(?:$habitual)$Z|" + fixed.joinToString("|") { it.rule.regex.pattern.replace(GROUP, "(?:") })
    private val rangeMark = Regex("(?:-|$A(?:$to)$Z)")
    private val dayKind = "(?:$weekends|$holidays|$daysOff|$workdays)$Z"
    private val what = "((?:(?:$on)\\s+)?(?:$dayKind(?:$join$dayKind)*|$dayWord\\s*(?:-|(?:$to)$Z)\\s*$dayWord|(?:$habitual)$Z(?:$join(?:$habitual)$Z)*|$dayList))"
    override val limits = listOf(
        Pair(Rule("$A(?:$later1)\\s+$what", "what"), "later"),
        Pair(Rule("$A(?:$earlier)\\s+$what", "what"), "earlier"),
        Pair(Rule("$A(?:$only)\\s+$what", "what"), "only"),
        Pair(Rule("$A(?:$except)\\s+$what", "what"), "out"),
    )

    override fun daysMeant(what: String): String = buildString {
        if (Regex("$A(?:$daysOff)$Z").containsMatchIn(what)) append("休息日")
        else if (Regex("$A(?:$workdays)$Z").containsMatchIn(what)) append("工作日")
        else if (Regex("$A(?:$holidays)$Z").containsMatchIn(what)) append("节假日")
        if (Regex("$A(?:$weekends)$Z").containsMatchIn(what)) append("周末")
        if (isEmpty()) {
            val list = this@Western.days(what)
            val range = rangeMark.containsMatchIn(what) && list.size == 2
            val all = if (range) generateSequence(list[0]) { it.plus(1) }.take(7).takeWhile { it != list[1] }.toList().plus(list[1]) else list
            append("周").append(all.map { "一二三四五六日"[it.ordinal] }.joinToString(""))
        }
    }

    override val dayRange = Rule("(?:$A($every)\\s+|$A(?:$from|$on)\\s+)?$A($dayWord)\\s*(?:-|(?:$to)$Z)\\s*(?:(?:$on)\\s+)?($dayWord)", "every", "from", "to")
    override val nthDay = Rule("(?:$everyWord|$A(?:(?:$on)\\s+)*)(?:(?:$on)\\s+)?($ordinal)\\s+($dayWord)\\s+(?:$ofMonth)$Z", "nth", "day")
    override val monthlyOn = Rule("$A(?<!(?:$monthWord)\\.?\\s)(?:(?:$on)\\s+)*($domList)\\s+(?:$ofMonth)$Z|$A(?:$monthlyPrefix)\\s+($domList)", "dates", "dates2")
    override val everyDays = Rule("$A(?:($other)|$every)\\s+(?:(?:$on)\\s+)?($dayList)", "other", "days")
    override val habit = Rule("$A(?:$habitBefore)((?:$habitual)$Z(?:$join(?:$habitual)$Z)*)", "days")
    override val other = Rule("$A(?:$other)\\s+($unitWord)$Z", "unit")
    override val every = Rule("$A(?:$every)\\s+(?:(${halfHour})|(?:($number)\\s*)?($unitWord))$Z", "span", "n", "unit")
    override val someDays = Rule("$A(?:(?:$on)\\s+)*($dayWord(?:$join$dayWord)+)", "days")
    override val streak = Rule("$A$streak$Z", "n")
    override val onDays = Rule("\\s*,?\\s*(?:(?:$on)\\s+)?($dayList|(?:$habitual)$Z(?:$join(?:$habitual)$Z)*)", "days")
    override val onNth = Rule("\\s*,?\\s*(?:(?:$on)\\s+)*($ordinal)\\s+($dayWord)", "nth", "day")
    override val onDates = Rule("\\s*,?\\s*(?:(?:$on)\\s+)*($domList)", "dates")
    override val times = times.map { Rule("$A$it$Z", "n") }
    override val until = Regex("$A(?:$until)\\s+(?:(?:$on)\\s+)?")
    override val untilAfter = Regex("\\s*(?:$untilAfter)$Z")

    override val after = listOf(
        Rule("$A(?:$inFuture)\\s+(?:($length)|(?:($number)\\s*)${if (oneImplied) "?" else ""}(${units.drop(if (oneImplied) 1 else 2).joinToString("|")})$Z)", "span", "n", "unit"),
        Rule("$A(?:($length)|($number)\\s*(${units.drop(2).joinToString("|")})$Z)\\s*(?:$later)$Z", "span", "n", "unit"),
    )
    override val near = near
    private val year = "(?:,?\\s+(?:(?:$of)\\s+)?(20\\d{2})(?![\\d:]))?"
    override val dates = listOfNotNull(
        Rule("(?<!\\d)(\\d{4})-(\\d{1,2})-(\\d{1,2})(?!\\d)", "y", "m", "d"),
        Rule("$A(\\d{1,2})(?:$ordinalSuffix)?\\s+(?:(?:$of)\\s+)?($monthWord)$Z\\.?$year", "d", "m", "y"),
        Rule("$A($monthWord)$Z\\.?\\s+(\\d{1,2})(?:$ordinalSuffix)?$Z(?!:)$year", "m", "d", "y").takeIf { monthFirst },
        Rule("(?<![\\d/.\\-])(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}|\\d{2}))?(?![\\d/%])", if (monthFirst) "m" else "d", if (monthFirst) "d" else "m", "y"),
        Rule("(?<![\\d/.\\-])(\\d{1,2})\\.\\s?(0?[1-9]|1[0-2])\\.(\\d{4}|\\d{2})?(?![\\d.])", "d", "m", "y").takeIf { dottedDates },
        Rule("(?<![\\d/.\\-])(\\d{1,2})\\.(0[1-9]|1[0-2])(?:\\.(\\d{4}|\\d{2}))?(?![\\d.]|\\s*(?:$unitWord|$oclock)$Z)", "d", "m", "y").takeIf { dottedDates },
    )
    override val weekDays = listOf(
        Rule("$A(?:(?:$on)\\s+)*(?:($next)\\s+|(?:$`this`)\\s+)?((?:$full)$Z)(?:\\s+($nextAfter)$Z)?", "next", "day", "next2"),
        Rule("$A(?:(?:$on)\\s+(?:($next)\\s+)?|($next)\\s+|(?:$`this`)\\s+)((?:$short)$Z\\.?)", "next", "next2", "day"),
        Rule("$A((?:$short)$Z\\.?)(?=\\s*(?:[,\uE000]|$)|\\s+(?:(?:$at)\\s*)?\\d)", "day"),
    )
    override val dayOfMonth = Rule("$A(?:$domBefore)\\s*(\\d{1,2})(?:$ordinalSuffix)${if (plainDom) "?" else ""}(?![\\p{L}\\d:/%]|[.,]\\d|\\s*(?:$unitWord|$oclock|$monthWord|$part)$Z)", "d")
    override val before = Regex("$A(?:(?:$on|$from)\\s+)+$")
    override val by = Regex("$A(?:$by)\\s+(?:(?:$on)\\s+)*$")

    override val noon = Rule("$A(?:(?:$at)\\s+)?(?:$noon)$Z")
    override val midnight = Rule("$A(?:(?:$at)\\s+)?(?:$midnight)$Z")
    private val mark = (if (amPm) "am|pm|a\\.\\s?m\\.?|p\\.\\s?m\\.?|" else "") + oclock
    override val hours = Rule(
        "(?<![\\d.:/,-])$A(?:($from)\\s+)?(\\d{1,2})(?:(?:$hourSep|\\.)(\\d{2}))?\\s*(?:(?:$oclock)$Z\\s*)?(?:-|$A(?:$to)$Z)\\s*(\\d{1,2})(?:(?:$hourSep|\\.)(\\d{2}))?(?![\\d:/]|-\\d)(?:\\s*($mark)$Z)?",
        "from", "h1", "m1", "h2", "m2", "mark",
    )
    private val tail = "(?:\\s*(?:(${andHalf})|($andQuarter))$Z)?(?:\\s*($part)$Z)?"

    /** “17 30”“17 Uhr 30”：不是 5 的倍数时，后面只能是结尾、时段或套话，否则更像数量。 */
    private val spaced = "(?!\\s*(?:$unitWord|$COUNTED|%)$Z)(?:(?<=[05])|(?=\\s*(?:$|[,;:.\uE000]|(?:$mark|$part|$filler|$remind|$please)$Z)))"
    override val clocks = listOfNotNull(
        ClockRule(Rule("$A($at)\\s*(\\d{1,2})\\s([0-5]\\d)(?![\\d:/%]|[.,]\\d)$spaced" + (if (amPm) "(?:\\s*(am|pm|a\\.\\s?m\\.?|p\\.\\s?m\\.?)$Z)?" else "()") + "(?:\\s*($part)$Z)?", "at", "h", "min", "ap", "q")),
        ClockRule(Rule("$A(?:($at)\\s*)?(\\d{1,2})\\s*(?:$oclock)\\s?([0-5]\\d)(?![\\d:/%]|[.,]\\d)$spaced(?:\\s*($part)$Z)?", "at", "h", "min", "q")),
        ClockRule(Rule("$A(?:(?:$at)\\s*)?(?:$halfTo)\\s+(\\d{1,2}|${numbers.keys.joinToString("|")})$Z(?:\\s*(?:$oclock)$Z)?(?:\\s*($part)$Z)?", "h", "q"), exact = false, shift = -30),
        ClockRule(Rule("$A(?:(?:$at)\\s*)?(\\d{1,2})(?:[.:](\\d{2}))?\\s*(am|pm|a\\.\\s?m\\.?|p\\.\\s?m\\.?)$Z", "h", "min", "ap"), exact = false).takeIf { amPm },
        ClockRule(Rule("$A(?:($at)\\s*)?(\\d{1,2})(?:$hourSep)(\\d{2})(?![\\d:]|\\s*(?:$minute)$Z)(?:\\s*(?:$oclock)$Z)?(?:\\s*($part)$Z)?", "at", "h", "min", "q"), exact = false),
        ClockRule(Rule("$A(?:($at)\\s*)?(\\d{1,2})\\.(\\d{2})\\s*(?:$oclock)$Z(?:\\s*($part)$Z)?", "at", "h", "min", "q"), exact = false).takeIf { dottedDates },
        ClockRule(Rule("$A(?:($at)\\s*)?(\\d{1,2})\\s*(?:$oclock)(?![\\p{L}\\d])$tail", "at", "h", "half", "quarter", "q"), exact = exactHours, vague = hourMark),
        ClockRule(Rule("$A($at)\\s*(\\d{1,2})(?![\\d:/%]|[.,]\\d|\\s*(?:$unitWord|$monthWord)$Z)$tail", "at", "h", "half", "quarter", "q"), exact = false).takeIf { bareAt },
        ClockRule(Rule("$A(\\d{1,2})\\s*($part)$Z", "h", "q"), exact = false),
    )
    override val hours24 = exactHours
    override val also = Regex("\\s*(?:[,;/&+]\\s*(?:(?:$and)\\s+)?|(?<=\\s)(?:$and)\\s+)(?:(?:$at)\\s+)?|\\s+")
    override val rangeSep = Regex("\\s*(?:-|$A(?:$to)$Z)\\s*")
    override val adverbs = adverbs.map { Pair(Regex("$A(?:${it.first})$Z"), it.second) }
    override val nouns = nouns.map { Pair(Regex("$A(?:${it.first})$Z"), it.second) }
    override val duration = Rule("$A(?:($forTime)\\s+)?($length)(?!(?!\\s*(?:$part)$Z)\\s*(?:$remindBefore|$later)$Z)", "for", "span")
    override val clockBefore = Regex("$A(?:$at|$from|$to)\\s*$|\\d\\s*-\\s*$")
    override val clockLike = if (hourMark) Regex("(?:[7-9]|1\\d|2[0-4])\\s*(?:(?:$hour)|h\\s?[0-5]\\d)") else NEVER
    override val clockAfter = Regex("\\s*(?:$part)$Z")
    override val filler = Regex("(?:(?:$please)\\s*,?\\s+)*(?:(?:$filler)\\s*:?(?:\\s+|$))+|(?:$please)\\s*,?\\s+")
    override val edgeEnd = Regex("[\\s,;:.\\-]+$|(?<=\\S),?\\s+(?:$remind|$please)$")

    private val dayFinder = Regex("$A(?:$full|$habitual|$short)$Z")
    private val dayMatchers = List(7) { Regex("${fullDays[it]}|${habitDays[it]}|${shortDays[it]}") }
    private val unitMatchers = units.map { Regex(it) }
    private val monthMatchers = months.map { Regex(it) }
    private val ordinalMatchers = ordinals.map { Pair(Regex(it.first), it.second) }

    override fun number(x: String): Int? = x.toIntOrNull() ?: numbers[x]
    override fun unit(x: String): RepeatUnit? = unitMatchers.indexOfFirst { it.matches(x) }.takeIf { it >= 0 }?.let { UNITS[it] }
    override fun days(x: String): List<DayOfWeek> = dayFinder.findAll(x).mapNotNull { m -> dayMatchers.indexOfFirst { it.matches(m.value) }.takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) } }.toList()
    private val lone = Regex(dayWord)
    override fun weekday(x: String): DayOfWeek? = if (lone.matches(x)) days(x).singleOrNull() else null
    override fun nth(x: String): Int? = ordinalMatchers.firstOrNull { it.first.matches(x) }?.second
    override fun month(x: String): Int? = x.toIntOrNull()?.takeIf { it in 1..12 } ?: monthMatchers.indexOfFirst { it.matches(x) }.takeIf { it >= 0 }?.plus(1)

    private val domFinder = Regex("$lastDay|\\d{1,2}")
    override fun monthDays(x: String): Set<Int> = domFinder.findAll(x).map { it.value.toIntOrNull() ?: -1 }.toSet().takeIf { set -> set.all { it == -1 || it in 1..31 } }.orEmpty()

    private val spanParts = Regex("(?:($number|$oneAndHalf)\\s*)?(?:(${units[1]})|(${units[2]})|(${units[3]})|(${units[0]}))$Z|(\\d{1,2})\\s?h\\s?([0-5]\\d)|((?:$andHalf)$Z)")
    private val halfHours = Regex("(?:$halfHour)$Z")
    private val quarters = Regex("(?:$quarterHour)$Z")
    private val oneHalf = Regex(oneAndHalf)

    override fun minutes(x: String): Int? {
        if (halfHours.matches(x.trim())) return 30
        if (quarters.matches(x.trim())) return 15
        var total = 0.0
        for (m in spanParts.findAll(x)) {
            fun g(i: Int) = m.groups[i]?.value.orEmpty()
            if (g(6).isNotEmpty()) {
                total += g(6).toInt() * 60 + g(7).toInt()
                continue
            }
            if (g(8).isNotEmpty()) {
                total += 30
                continue
            }
            val n = if (g(1).isEmpty()) 1.0 else if (oneHalf.matches(g(1))) 1.5 else g(1).replace(',', '.').toDoubleOrNull() ?: numbers[g(1)]?.toDouble() ?: return null
            total += n * when { g(2).isNotEmpty() -> 60; g(3).isNotEmpty() -> 1440; g(4).isNotEmpty() -> 7 * 1440; else -> 1 }
        }
        return total.toInt().takeIf { it > 0 }
    }

    private companion object {
        val UNITS = listOf(RepeatUnit.MINUTE, RepeatUnit.HOUR, RepeatUnit.DAY, RepeatUnit.WEEK, RepeatUnit.MONTH, RepeatUnit.YEAR)
        val GROUP = Regex("(?<!\\\\)\\((?!\\?)")
    }
}

private fun near(pattern: String, period: String = "", on: (LocalDate) -> LocalDate) = Near(Rule("$A(?:$pattern)$Z"), period, on)
private fun inDays(pattern: String, days: Long, period: String = "") = near(pattern, period) { it.plusDays(days) }
private fun weekStart(d: LocalDate) = d.minusDays(d.dayOfWeek.ordinal.toLong())
private fun nextWeek(p: String) = near(p) { weekStart(it).plusWeeks(1) }
private fun weekend(p: String) = near(p) { if (it.dayOfWeek == DayOfWeek.SUNDAY) it else weekStart(it).plusDays(5) }
private fun nextWeekend(p: String) = near(p) { weekStart(it).plusDays(12) }
private fun nextMonth(p: String) = near(p) { YearMonth.from(it).plusMonths(1).atDay(1) }
private fun monthEnd(p: String) = near(p) { YearMonth.from(it).atEndOfMonth() }
private fun yearEnd(p: String) = near(p) { LocalDate.of(it.year, 12, 31) }
private fun fixed(pattern: String, r: Repeat, period: String = "") = Fixed(Rule("$A(?:$pattern)$Z"), r, period)
private val DAILY = Repeat(RepeatUnit.DAY)
private val WEEKENDS = Repeat(RepeatUnit.WEEK, weekdays = Repeat.WEEKEND)

internal val WESTERN: List<Tongue> by lazy { listOf(english, spanish, french, german, portuguese, russian) }

private val english by lazy {
    Western(
        tag = "en",
        fullDays = listOf("monday|mon", "tuesday|tues?", "wednesday|wed", "thursday|thu(?:rs?)?", "friday|fri", "saturday", "sunday"),
        shortDays = listOf("mo", "tu", "we", "th", "fr", "sat?", "sun?"),
        habitBefore = "(?:on\\s+)?",
        habitDays = listOf("mondays", "tuesdays", "wednesdays", "thursdays", "fridays", "saturdays", "sundays"),
        months = listOf("jan(?:uary)?", "feb(?:ruary)?", "mar(?:ch)?", "apr(?:il)?", "may", "june?", "july?", "aug(?:ust)?", "sept?(?:ember)?", "oct(?:ober)?", "nov(?:ember)?", "dec(?:ember)?"),
        numbers = mapOf("a" to 1, "an" to 1, "one" to 1, "two" to 2, "three" to 3, "four" to 4, "five" to 5, "six" to 6, "seven" to 7, "eight" to 8, "nine" to 9, "ten" to 10, "eleven" to 11, "twelve" to 12),
        ordinals = listOf("first|1st" to 1, "second|2nd" to 2, "third|3rd" to 3, "fourth|4th" to 4, "fifth|5th" to 5, "last" to -1),
        units = listOf("minutes?|mins?|m", "hours?|hrs?|h", "days?|d", "weeks?|wks?", "months?|mos?", "years?|yrs?"),
        halfHour = "(?:a\\s+)?half(?:\\s+an)?\\s+hour", quarterHour = "(?:a\\s+)?quarter(?:\\s+of\\s+an)?\\s+hour", andHalf = "and\\s+a\\s+half",
        every = "every|each", other = "every\\s+(?:other|second)", and = "and", to = "to|till?|until|through|thru", from = "from|starting(?:\\s+(?:on|from))?|beginning",
        on = "on|the", ofMonth = "(?:of\\s+)?(?:the|every|each)\\s+month|monthly", of = "of", domBefore = "(?:on\\s+)?(?:the\\s+)?", plainDom = false, lastDay = "last\\s+day", ordinalSuffix = "st|nd|rd|th",
        next = "next", nextAfter = "next\\s+week", `this` = "this|coming", by = "by|before|due(?:\\s+(?:by|on))?|until|till?", until = "until|till?|through|ending", inFuture = "in|after", later = "later|from\\s+now",
        at = "at|@", oclock = "o'?\\s?clock", hourSep = ":", noon = "noon|midday", midnight = "midnight", amPm = true, exactHours = false, monthFirst = true,
        adverbs = listOf(
            "(?:early\\s+)?in\\s+the\\s+morning|(?:early\\s+)?this\\s+morning" to "早上", "in\\s+the\\s+afternoon|this\\s+afternoon" to "下午", "in\\s+the\\s+evening|this\\s+evening|at\\s+night" to "晚上",
            "before\\s+(?:bed(?:time)?|sleep(?:ing)?)" to "睡前", "after\\s+(?:waking\\s+up|getting\\s+up)|when\\s+i\\s+wake\\s+up" to "起床后", "after\\s+lunch" to "午饭后", "after\\s+dinner" to "晚饭后",
        ),
        nouns = listOf("morning" to "早上", "afternoon" to "下午", "evening|night" to "晚上"),
        near = listOf(
            inDays("today", 0), inDays("tonight|this\\s+evening", 0, "晚上"), inDays("this\\s+morning", 0, "早上"), inDays("this\\s+afternoon", 0, "下午"),
            inDays("tomorrow|tmrw?|tmw", 1), inDays("(?:the\\s+)?day\\s+after\\s+tomorrow", 2), nextWeek("next\\s+week"), weekend("(?:(?:on|over)\\s+)?(?:this|the)\\s+weekend"), nextWeekend("next\\s+weekend"),
            nextMonth("next\\s+month"), monthEnd("(?:(?:at|by)\\s+)?(?:the\\s+)?end\\s+of\\s+(?:the|this)\\s+month"), yearEnd("(?:(?:at|by)\\s+)?(?:the\\s+)?end\\s+of\\s+(?:the|this)\\s+year"),
        ),
        fixed = listOf(
            fixed("every\\s+day\\s+off|(?:on\\s+)?(?:all\\s+)?days\\s+off", Repeat.RESTING),
            fixed("every\\s+(?:week\\s?day|work\\s?day|business\\s+day)|(?:on\\s+)?(?:weekdays|workdays|business\\s+days)", Repeat.WORKING),
            fixed("every\\s+weekend|(?:on\\s+)?weekends", WEEKENDS),
            fixed("(?:every|each)\\s+morning", DAILY, "早上"), fixed("(?:every|each)\\s+afternoon", DAILY, "下午"), fixed("(?:every|each)\\s+(?:evening|night)|nightly", DAILY, "晚上"),
            fixed("daily|everyday", DAILY), fixed("biweekly|fortnightly|every\\s+fortnight", Repeat(RepeatUnit.WEEK, 2)), fixed("weekly", Repeat(RepeatUnit.WEEK)), fixed("monthly", Repeat(RepeatUnit.MONTH)),
            fixed("quarterly|every\\s+quarter", Repeat(RepeatUnit.MONTH, 3)), fixed("yearly|annually", Repeat(RepeatUnit.YEAR)), fixed("hourly", Repeat(RepeatUnit.HOUR)),
        ),
        streak = "(?:for\\s+)?(\\d{1,3})\\s+days\\s+(?:in\\s+a\\s+row|straight)", times = listOf("for\\s+(?:the\\s+next\\s+)?(\\d{1,3})\\s+(?:days|times)", "(\\d{1,3})\\s+times(?:\\s+in\\s+total)?"),
        forTime = "for|about|takes", remind = "remind(?:er)?(?:\\s+me)?|alert(?:\\s+me)?|notify(?:\\s+me)?", remindBefore = "before(?:hand)?|early|earlier|ahead|prior|in\\s+advance", eve = "the\\s+(?:evening|night|day)\\s+before",
        noAlert = "(?:no|without(?:\\s+an?)?)\\s+(?:reminders?|alerts?|notifications?)|(?:don't|do\\s+not)\\s+(?:remind|notify)(?:\\s+me)?",
        except = "except(?:\\s+for)?|skip(?:ping)?|excluding|but\\s+not|not", only = "only", later1 = "later\\s+if", earlier = "earlier\\s+if",
        weekends = "weekends?", holidays = "(?:public\\s+)?holidays?", daysOff = "days?\\s+off", workdays = "week\\s?days?|work\\s?days?|business\\s+days?",
        levels = Triple("high", "medium|mid", "low"), urgent = "urgent|important|asap", must = "must[\\s-]do", note = "notes?", step = "first\\s+step",
        filler = "(?:(?:can|could)\\s+you\\s+)?(?:(?:(?:set|add|create|make|give\\s+me)\\s+(?:me\\s+)?)?(?:an?\\s+)(?:reminder|alarm|alert|task|to-?do)|(?:set|add|create)\\s+(?:reminder|alarm|alert)|(?:remind|notify|alert|ping|tell)\\s+me|remember|don't\\s+(?:let\\s+me\\s+)?forget)(?:\\s+(?:to|about|that|for))?|i\\s+(?:need|have|want|would\\s+like)\\s+to|i\\s+(?:must|should)", please = "please|pls",
    )
}

private val spanish by lazy {
    Western(
        tag = "es",
        fullDays = listOf("lunes", "martes", "miercoles", "jueves", "viernes", "sabado", "domingo"),
        shortDays = listOf("lun", "mar", "mie", "jue", "vie", "sab", "dom"),
        habitBefore = "(?:todos\\s+)?los\\s+",
        habitDays = listOf("lunes", "martes", "miercoles", "jueves", "viernes", "sabados", "domingos"),
        months = listOf("ene(?:ro)?", "feb(?:rero)?", "mar(?:zo)?", "abr(?:il)?", "may(?:o)?", "jun(?:io)?", "jul(?:io)?", "ago(?:sto)?", "sept?(?:iembre)?|setiembre", "oct(?:ubre)?", "nov(?:iembre)?", "dic(?:iembre)?"),
        numbers = mapOf("un" to 1, "una" to 1, "uno" to 1, "dos" to 2, "tres" to 3, "cuatro" to 4, "cinco" to 5, "seis" to 6, "siete" to 7, "ocho" to 8, "nueve" to 9, "diez" to 10, "once" to 11, "doce" to 12),
        ordinals = listOf("primer" to 1, "segundo" to 2, "tercer" to 3, "cuarto" to 4, "quinto" to 5, "ultimo" to -1),
        units = listOf("minutos?|mins?", "horas?|hrs?|hs?", "dias?", "semanas?", "mes(?:es)?", "anos?"),
        halfHour = "media\\s+hora", quarterHour = "(?:un\\s+)?cuarto\\s+de\\s+hora", andHalf = "y\\s+media", andQuarter = "y\\s+cuarto",
        every = "cada|todos\\s+los|todas\\s+las", other = "cada\\s+dos", and = "y|e", to = "a|al|hasta|hasta\\s+las?|a\\s+las?", from = "de|del|desde|entre",
        on = "el|los|la|en|dia", ofMonth = "(?:de|del)\\s+(?:cada\\s+)?mes|de\\s+todos\\s+los\\s+meses|cada\\s+mes", of = "de|del", domBefore = "el(?:\\s+dia)?|dia", lastDay = "ultimo\\s+dia", ordinalSuffix = "º|°|ro",
        next = "proximo|siguiente", nextAfter = "proximo|siguiente|que\\s+viene|de\\s+la\\s+semana\\s+que\\s+viene", `this` = "este", by = "para|antes\\s+del?|hasta|a\\s+mas\\s+tardar", until = "hasta", inFuture = "en|dentro\\s+de", later = "despues|mas\\s+tarde",
        at = "a\\s+las?|sobre\\s+las?|@", oclock = "h|hs|hrs|horas?|en\\s+punto", hourSep = "[h:]", noon = "(?:al?\\s+)?mediodia", midnight = "(?:a\\s+(?:la\\s+)?)?medianoche", amPm = true, exactHours = true, hourMark = true,
        adverbs = listOf(
            "(?:por|de|en)\\s+la\\s+manana|esta\\s+manana|temprano" to "早上", "(?:por|de|en)\\s+la\\s+tarde|esta\\s+tarde" to "下午", "(?:por|de|en)\\s+la\\s+noche|esta\\s+noche" to "晚上", "de\\s+la\\s+madrugada|de\\s+madrugada" to "凌晨",
            "antes\\s+de\\s+(?:dormir|acostarme)" to "睡前", "al\\s+(?:despertar|levantarme)" to "起床后", "despues\\s+de\\s+comer" to "午饭后", "despues\\s+de\\s+cenar" to "晚饭后",
        ),
        nouns = listOf("tarde" to "下午", "noche" to "晚上"),
        near = listOf(
            inDays("hoy", 0), inDays("esta\\s+noche", 0, "晚上"), inDays("esta\\s+tarde", 0, "下午"), inDays("esta\\s+manana", 0, "早上"), near("(?<!(?:\\bla|\\blas|\\besta|\\bcada)\\s)manana") { it.plusDays(1) }, inDays("pasado\\s+manana", 2),
            nextWeek("(?:la\\s+)?(?:proxima\\s+semana|semana\\s+que\\s+viene|semana\\s+proxima)"), weekend("(?:este|el)\\s+(?:fin\\s+de\\s+semana|finde)"), nextWeekend("(?:el\\s+)?proximo\\s+fin\\s+de\\s+semana"),
            nextMonth("(?:el\\s+)?(?:proximo\\s+mes|mes\\s+que\\s+viene)"), monthEnd("(?:a\\s+)?(?:fin(?:es|al)?\\s+de(?:l)?\\s+mes)"), yearEnd("(?:a\\s+)?(?:fin(?:es|al)?\\s+de(?:l)?\\s+ano)"),
        ),
        fixed = listOf(
            fixed("(?:cada\\s+dia|(?:todos\\s+)?los\\s+dias|dias|en\\s+dias)\\s+(?:laborables?|habil(?:es)?)|entre\\s+semana", Repeat.WORKING), fixed("(?:cada\\s+dia|(?:todos\\s+)?los\\s+dias)\\s+(?:libres?|festivos?)", Repeat.RESTING),
            fixed("(?:cada|todos\\s+los|los)\\s+(?:fin(?:es)?\\s+de\\s+semana|findes?)", WEEKENDS),
            fixed("(?:cada\\s+manana|todas\\s+las\\s+mananas|por\\s+las\\s+mananas)", DAILY, "早上"), fixed("(?:cada\\s+tarde|todas\\s+las\\s+tardes|por\\s+las\\s+tardes)", DAILY, "下午"), fixed("(?:cada\\s+noche|todas\\s+las\\s+noches|por\\s+las\\s+noches)", DAILY, "晚上"),
            fixed("a\\s+diario|diariamente", DAILY), fixed("quincenal(?:mente)?", Repeat(RepeatUnit.WEEK, 2)), fixed("semanal(?:mente)?", Repeat(RepeatUnit.WEEK)), fixed("mensual(?:mente)?", Repeat(RepeatUnit.MONTH)),
            fixed("trimestral(?:mente)?|cada\\s+trimestre", Repeat(RepeatUnit.MONTH, 3)), fixed("anual(?:mente)?", Repeat(RepeatUnit.YEAR)),
        ),
        streak = "(?:durante\\s+)?(\\d{1,3})\\s+dias\\s+(?:seguidos|consecutivos)", times = listOf("(?:durante|por)\\s+(\\d{1,3})\\s+(?:dias|veces)", "(\\d{1,3})\\s+veces"),
        forTime = "durante|por|unos|unas", remind = "recordar(?:me)?|recuerdame|recordatorio|avisar(?:me)?|avisame|aviso", remindBefore = "antes", eve = "la\\s+(?:noche|vispera|tarde)\\s+antes|la\\s+noche\\s+anterior|el\\s+dia\\s+antes|el\\s+dia\\s+anterior",
        noAlert = "sin\\s+(?:recordatorios?|avisos?|notificacion(?:es)?)|no\\s+(?:recordar|avisar)", except = "excepto|salvo|menos", only = "solo", later1 = "despues\\s+si(?:\\s+cae)?", earlier = "antes\\s+si(?:\\s+cae)?",
        weekends = "fin(?:es)?\\s+de\\s+semana|findes?", holidays = "(?:dias\\s+)?festivos?|feriados?", daysOff = "dias?\\s+libres?", workdays = "dias?\\s+(?:laborables?|habil(?:es)?)",
        levels = Triple("alta", "media", "baja"), urgent = "urgente|importante", must = "!imprescindible", note = "notas?", step = "primer\\s+paso",
        filler = "(?:recuerd[ae]me|acuerdame|avis[ae]me|recordarme|recordar|no\\s+olvidar|no\\s+olvides|acordarme|(?:pon(?:me|er)?|crea(?:r|me)?|anade|agrega)\\s+(?:un\\s+|una\\s+)?(?:recordatorio|alarma|aviso))(?:\\s+(?:que|de|para))?|(?:tengo\\s+que|hay\\s+que|necesito|quiero)", please = "por\\s+favor",
    )
}

private val french by lazy {
    Western(
        tag = "fr",
        fullDays = listOf("lundi", "mardi", "mercredi", "jeudi", "vendredi", "samedi", "dimanche"),
        shortDays = listOf("lun", "mar", "mer", "jeu", "ven", "sam", "dim"),
        habitBefore = "(?:tous\\s+)?les\\s+",
        habitDays = listOf("lundis", "mardis", "mercredis", "jeudis", "vendredis", "samedis", "dimanches"),
        months = listOf("janv(?:ier)?", "fevr?(?:ier)?", "mars", "avr(?:il)?", "mai", "juin", "juil(?:let)?", "aout", "sept(?:embre)?", "oct(?:obre)?", "nov(?:embre)?", "dec(?:embre)?"),
        numbers = mapOf("un" to 1, "une" to 1, "deux" to 2, "trois" to 3, "quatre" to 4, "cinq" to 5, "six" to 6, "sept" to 7, "huit" to 8, "neuf" to 9, "dix" to 10, "onze" to 11, "douze" to 12),
        ordinals = listOf("premier|1er" to 1, "deuxieme|second|2e" to 2, "troisieme|3e" to 3, "quatrieme|4e" to 4, "cinquieme|5e" to 5, "dernier" to -1),
        units = listOf("minutes?|mins?|mn", "heures?|h", "jours?|j", "semaines?|sem", "mois", "ans?|annees?"),
        halfHour = "(?:une\\s+)?demi[\\s-]heure", quarterHour = "(?:un\\s+)?quart\\s+d'heure", andHalf = "et\\s+demie?", andQuarter = "et\\s+quart",
        every = "chaque|tous\\s+les|toutes\\s+les", other = "tous\\s+les\\s+deux|toutes\\s+les\\s+deux", and = "et", to = "a|au|jusqu'a|jusqu'au", from = "de|du|des|entre|a\\s+partir\\s+du?",
        on = "le|les|la|en|au", ofMonth = "(?:de\\s+|du\\s+)?(?:chaque\\s+)?mois|de\\s+tous\\s+les\\s+mois", of = "de", domBefore = "le", lastDay = "dernier\\s+jour", ordinalSuffix = "er",
        next = "(?!)", nextAfter = "prochaine?|de\\s+la\\s+semaine\\s+prochaine", `this` = "ce", by = "avant|pour|d'ici|jusqu'au?", until = "jusqu'au?", inFuture = "dans|d'ici", later = "plus\\s+tard|apres(?!-)",
        at = "a|vers|@", oclock = "h|heures?", hourSep = "\\s?h\\s?|:", bareAt = false, noon = "(?:a\\s+)?midi", midnight = "(?:a\\s+)?minuit", exactHours = true, hourMark = true,
        adverbs = listOf(
            "(?:du|le|au)\\s+matin|ce\\s+matin" to "早上", "(?:de\\s+l'|l'|cet\\s+)apres[\\s-]midi" to "下午", "(?:du|le|au)\\s+soir|ce\\s+soir" to "晚上",
            "avant\\s+de\\s+(?:dormir|me\\s+coucher)" to "睡前", "au\\s+reveil" to "起床后", "apres\\s+(?:le\\s+)?dejeuner" to "午饭后", "apres\\s+(?:le\\s+)?diner" to "晚饭后",
        ),
        nouns = listOf("matin" to "早上", "apres[\\s-]midi" to "下午", "soir" to "晚上"),
        near = listOf(
            inDays("aujourd'hui", 0), inDays("ce\\s+soir", 0, "晚上"), inDays("cet\\s+apres[\\s-]midi", 0, "下午"), inDays("ce\\s+matin", 0, "早上"), inDays("demain", 1), inDays("apres[\\s-]demain", 2),
            nextWeek("(?:la\\s+)?semaine\\s+prochaine"), weekend("(?:ce|le)\\s+week[\\s-]?end"), nextWeekend("(?:le\\s+)?week[\\s-]?end\\s+prochain"), nextMonth("(?:le\\s+)?mois\\s+prochain"),
            monthEnd("(?:a\\s+la\\s+|d'ici\\s+la\\s+)?fin\\s+du\\s+mois"), yearEnd("(?:a\\s+la\\s+|d'ici\\s+la\\s+)?fin\\s+de\\s+l'annee"),
        ),
        fixed = listOf(
            fixed("(?:chaque\\s+jour|tous\\s+les\\s+jours|les\\s+jours|jours)\\s+(?:ouvres?|ouvrables?)|en\\s+semaine", Repeat.WORKING), fixed("(?:tous\\s+les|les|chaque)\\s+jours?\\s+(?:de\\s+repos|de\\s+conge)", Repeat.RESTING),
            fixed("(?:chaque|tous\\s+les|les)\\s+week[\\s-]?ends?", WEEKENDS),
            fixed("(?:chaque\\s+matin|tous\\s+les\\s+matins)", DAILY, "早上"), fixed("(?:chaque\\s+soir|tous\\s+les\\s+soirs)", DAILY, "晚上"), fixed("un\\s+jour\\s+sur\\s+deux", Repeat(RepeatUnit.DAY, 2)), fixed("une\\s+semaine\\s+sur\\s+deux", Repeat(RepeatUnit.WEEK, 2)),
            fixed("quotidien(?:nement|ne)?", DAILY), fixed("hebdomadaire(?:ment)?|hebdo", Repeat(RepeatUnit.WEEK)), fixed("mensuel(?:lement|le)?", Repeat(RepeatUnit.MONTH)), fixed("trimestriel(?:lement|le)?|chaque\\s+trimestre", Repeat(RepeatUnit.MONTH, 3)), fixed("annuel(?:lement|le)?", Repeat(RepeatUnit.YEAR)),
        ),
        streak = "(?:pendant\\s+)?(\\d{1,3})\\s+jours\\s+(?:de\\s+suite|d'affilee|consecutifs)", times = listOf("pendant\\s+(\\d{1,3})\\s+jours", "(\\d{1,3})\\s+fois"),
        forTime = "pendant|durant|environ|pour", remind = "rappel(?:er|le)?(?:[\\s-]moi)?|me\\s+rappeler|prevenir|me\\s+prevenir|notifier", remindBefore = "avant|a\\s+l'avance", eve = "la\\s+veille(?:\\s+au\\s+soir)?|le\\s+soir\\s+d'avant",
        noAlert = "(?:sans|aucun|pas\\s+de)\\s+(?:rappels?|notifications?)|ne\\s+pas\\s+rappeler", except = "sauf|excepte|hors", only = "(?:seulement|uniquement)", later1 = "apres\\s+si", earlier = "avant\\s+si",
        weekends = "week[\\s-]?ends?", holidays = "(?:jours?\\s+)?feries?", daysOff = "jours?\\s+(?:de\\s+repos|de\\s+conge)", workdays = "jours?\\s+(?:ouvres?|ouvrables?|de\\s+semaine)",
        levels = Triple("haute|elevee?", "moyenne|moyen", "basse|bas|faible"), urgent = "urgent|important", must = "!incontournable", note = "notes?|remarque", step = "premiere?\\s+(?:etape|pas)",
        filler = "(?:rappel(?:le|ez)[\\s-]moi|previen[st][\\s-]moi|fais[\\s-]moi\\s+penser|me\\s+rappeler|rappeler|penser|ne\\s+pas\\s+oublier|n'oublie\\s+pas|(?:mets|cree|ajoute)(?:[\\s-]moi)?\\s+(?:un\\s+|une\\s+)?(?:rappel|alarme|alerte))(?:\\s+(?:de|a|pour))?|(?:il\\s+faut|je\\s+dois|je\\s+veux)", please = "s'il\\s+(?:te|vous)\\s+plait|stp|svp",
    )
}

private val german by lazy {
    Western(
        tag = "de",
        fullDays = listOf("montag", "dienstag", "mittwoch", "donnerstag", "freitag", "samstag|sonnabend", "sonntag"),
        shortDays = listOf("mo", "di", "mi", "do", "fr", "sa", "so"),
        habitBefore = "(?:immer\\s+)?",
        habitDays = listOf("montags", "dienstags", "mittwochs", "donnerstags", "freitags", "samstags|sonnabends", "sonntags"),
        months = listOf("jan(?:uar)?", "feb(?:ruar)?", "marz|mrz", "apr(?:il)?", "mai", "juni?", "juli?", "aug(?:ust)?", "sept?(?:ember)?", "okt(?:ober)?", "nov(?:ember)?", "dez(?:ember)?"),
        numbers = mapOf("ein" to 1, "eine" to 1, "einer" to 1, "einem" to 1, "einen" to 1, "eins" to 1, "zwei" to 2, "drei" to 3, "vier" to 4, "funf" to 5, "sechs" to 6, "sieben" to 7, "acht" to 8, "neun" to 9, "zehn" to 10, "elf" to 11, "zwolf" to 12),
        ordinals = listOf("erste[nrsm]?|1\\." to 1, "zweite[nrsm]?|2\\." to 2, "dritte[nrsm]?|3\\." to 3, "vierte[nrsm]?|4\\." to 4, "funfte[nrsm]?|5\\." to 5, "letzte[nrsm]?" to -1),
        units = listOf("minuten?|min", "stunden?|std|h", "tage?n?", "wochen?", "monate?n?s?", "jahre?n?s?"),
        halfHour = "(?:(?:eine[rn]?\\s+)?halben?|jede\\s+halbe)\\s+stunde", quarterHour = "(?:eine[rn]?\\s+)?viertelstunde", andHalf = "(?!)", oneAndHalf = "anderthalb|eineinhalb",
        every = "jede[nrsm]?|alle", other = "jede[nrsm]?\\s+zweite[nrsm]?|alle\\s+zwei", and = "und", to = "bis(?:\\s+zum)?", from = "von|vom|ab|zwischen",
        on = "am|an|den|der|dem|im", ofMonth = "(?:im|des|jeden|jedes|eines\\s+jeden)\\s+monats?", of = "(?!)", domBefore = "am|der|den|zum", plainDom = false, lastDay = "letzte[nrsm]?\\s+tag", ordinalSuffix = "\\.",
        next = "nachste[nrsm]?", nextAfter = "nachste[nr]?\\s+woche", `this` = "diese[nrsm]?|kommende[nrsm]?", by = "bis(?:\\s+(?:zum|spatestens))?|vor(?:\\s+dem)?|spatestens", until = "bis(?:\\s+zum)?", inFuture = "in", later = "spater",
        at = "um|gegen|@", oclock = "uhr", hourSep = ":", halfTo = "halb", noon = "(?:am\\s+|zu\\s+)?mittags?", midnight = "(?:um\\s+)?mitternachts?", exactHours = true, dottedDates = true,
        adverbs = listOf(
            "am\\s+(?:fruhen\\s+)?morgen|morgens|fruhmorgens|heute\\s+(?:morgen|fruh)" to "早上", "am\\s+vormittag|vormittags" to "上午", "am\\s+nachmittag|nachmittags" to "下午", "am\\s+abend|abends|heute\\s+abend|nachts|in\\s+der\\s+nacht" to "晚上",
            "vor\\s+dem\\s+(?:schlafen(?:gehen)?|zubettgehen)" to "睡前", "nach\\s+dem\\s+aufstehen" to "起床后", "nach\\s+dem\\s+mittagessen" to "午饭后", "nach\\s+dem\\s+abendessen" to "晚饭后",
        ),
        nouns = listOf("fruh|morgen" to "早上", "vormittag" to "上午", "nachmittag" to "下午", "abend|nacht" to "晚上"),
        near = listOf(
            inDays("heute", 0), inDays("heute\\s+(?:abend|nacht)", 0, "晚上"), inDays("heute\\s+(?:morgen|fruh)", 0, "早上"), inDays("heute\\s+nachmittag", 0, "下午"), near("(?<!(?:\\bam|\\bjeden|\\bheute|\\bguten)\\s)morgen") { it.plusDays(1) }, inDays("ubermorgen", 2),
            nextWeek("(?:in\\s+der\\s+)?nachste[nr]?\\s+woche|kommende\\s+woche"), weekend("(?:am|dieses|das)\\s+wochenende"), nextWeekend("(?:am\\s+)?nachste[sn]?\\s+wochenende"), nextMonth("(?:im\\s+)?nachste[nr]?\\s+monat"),
            monthEnd("(?:bis\\s+|am\\s+|zum\\s+)?(?:monatsende|ende\\s+des\\s+monats)|ende\\s+(?:dieses\\s+)?monats?"), yearEnd("(?:bis\\s+|am\\s+|zum\\s+)?(?:jahresende|ende\\s+des\\s+jahres)"),
        ),
        fixed = listOf(
            fixed("jeden\\s+(?:werktag|arbeitstag|wochentag)|an\\s+(?:werktagen|arbeitstagen|wochentagen)|werktags|wochentags|unter\\s+der\\s+woche", Repeat.WORKING), fixed("jeden\\s+freien\\s+tag|an\\s+freien\\s+tagen", Repeat.RESTING),
            fixed("jedes\\s+wochenende|an\\s+wochenenden|wochenends", WEEKENDS),
            fixed("jeden\\s+morgen", DAILY, "早上"), fixed("jeden\\s+nachmittag", DAILY, "下午"), fixed("jeden\\s+abend|jede\\s+nacht", DAILY, "晚上"),
            fixed("taglich", DAILY), fixed("wochentlich", Repeat(RepeatUnit.WEEK)), fixed("monatlich", Repeat(RepeatUnit.MONTH)), fixed("vierteljahrlich|jedes\\s+quartal", Repeat(RepeatUnit.MONTH, 3)), fixed("jahrlich", Repeat(RepeatUnit.YEAR)), fixed("stundlich", Repeat(RepeatUnit.HOUR)),
        ),
        streak = "(\\d{1,3})\\s+tage\\s+(?:hintereinander|am\\s+stuck|in\\s+folge)", times = listOf("(\\d{1,3})\\s+tage\\s+lang", "(\\d{1,3})\\s?(?:mal|x)"),
        forTime = "fur|etwa|ca\\.?|ungefahr", remind = "erinnern|erinner(?:e)?\\s+mich|erinnerung|benachrichtigen", remindBefore = "vorher|fruher|im\\s+voraus|davor", eve = "am\\s+(?:vorabend|abend\\s+(?:davor|vorher)|tag\\s+(?:davor|vorher))|abends\\s+vorher",
        noAlert = "(?:ohne|keine)\\s+(?:erinnerung(?:en)?|benachrichtigung(?:en)?)|nicht\\s+erinnern", except = "(?:auss|aus)er(?:\\s+an)?|außer(?:\\s+an)?|ohne", only = "nur(?:\\s+an)?", later1 = "spater,?\\s+wenn", earlier = "fruher,?\\s+wenn",
        weekends = "wochenenden?", holidays = "feiertage?n?", daysOff = "freien?\\s+tage?n?", workdays = "werktage?n?|arbeitstage?n?|wochentage?n?",
        levels = Triple("hoch", "mittel", "niedrig"), urgent = "dringend|wichtig", must = "!(?:muss|pflicht)", note = "notiz|anmerkung", step = "erster\\s+schritt",
        filler = "(?:erinner(?:e)?\\s+mich(?:\\s+bitte)?(?:\\s+(?:daran|ans|am|an(?:\\s+(?:das|die|den|dem))?))?(?:\\s*,?\\s+zu(?=\\s))?|(?:stell(?:e)?|erstell(?:e)?)\\s+(?:mir\\s+)?(?:eine?n?\\s+)?(?:erinnerung|wecker|alarm)(?:\\s+(?:fur|an|zum))?|nicht\\s+vergessen:?|denk\\s+an)|ich\\s+(?:muss|will|mochte)", please = "bitte",
    )
}

private val portuguese by lazy {
    Western(
        tag = "pt",
        fullDays = listOf("segunda(?:-feira)?", "terca(?:-feira)?", "quarta(?:-feira)?", "quinta(?:-feira)?", "sexta(?:-feira)?", "sabado", "domingo"),
        shortDays = listOf("seg", "ter", "qua", "qui", "sex", "sab", "dom"),
        habitBefore = "(?:todas\\s+as|todos\\s+os|as|aos|nas|nos)\\s+",
        habitDays = listOf("segundas(?:-feiras)?", "tercas(?:-feiras)?", "quartas(?:-feiras)?", "quintas(?:-feiras)?", "sextas(?:-feiras)?", "sabados", "domingos"),
        months = listOf("jan(?:eiro)?", "fev(?:ereiro)?", "mar(?:co)?", "abr(?:il)?", "mai(?:o)?", "jun(?:ho)?", "jul(?:ho)?", "ago(?:sto)?", "set(?:embro)?", "out(?:ubro)?", "nov(?:embro)?", "dez(?:embro)?"),
        numbers = mapOf("um" to 1, "uma" to 1, "dois" to 2, "duas" to 2, "tres" to 3, "quatro" to 4, "cinco" to 5, "seis" to 6, "sete" to 7, "oito" to 8, "nove" to 9, "dez" to 10, "onze" to 11, "doze" to 12),
        ordinals = listOf("primeir[oa]" to 1, "segund[oa]" to 2, "terceir[oa]" to 3, "quart[oa]" to 4, "quint[oa]" to 5, "ultim[oa]" to -1),
        units = listOf("minutos?|mins?", "horas?|hrs?|hs?", "dias?", "semanas?", "mes(?:es)?", "anos?"),
        halfHour = "meia\\s+hora", quarterHour = "(?:um\\s+)?quarto\\s+de\\s+hora", andHalf = "e\\s+meia", andQuarter = "e\\s+quinze",
        every = "cada|a\\s+cada|tod[oa]s?(?:\\s+[oa]s)?", other = "(?:a\\s+)?cada\\s+(?:dois|duas)", and = "e", to = "a|as|ate|ate\\s+as", from = "de|das|da|do|desde|entre|a\\s+partir\\s+de",
        on = "na|no|nas|nos|em|o|a|dia", ofMonth = "(?:de\\s+)?(?:cada|todo)\\s+(?:o\\s+)?mes|do\\s+mes|de\\s+todos\\s+os\\s+meses", monthlyPrefix = "todo\\s+(?:o\\s+)?dia", of = "de", domBefore = "(?:no\\s+)?dia", lastDay = "ultimo\\s+dia", ordinalSuffix = "º|°",
        next = "proxim[oa]", nextAfter = "que\\s+vem|da\\s+semana\\s+que\\s+vem|da\\s+proxima\\s+semana", `this` = "est[ea]|nest[ea]|ess[ea]|ness[ea]", by = "ate|antes\\s+d[eoa]|para", until = "ate", inFuture = "em|daqui\\s+a|dentro\\s+de", later = "depois|mais\\s+tarde",
        at = "as|a|por\\s+volta\\s+das|@", oclock = "h|hs|horas?|em\\s+ponto", hourSep = "h|:", noon = "(?:ao\\s+)?meio[\\s-]dia", midnight = "(?:a\\s+)?meia[\\s-]noite", exactHours = true, hourMark = true,
        adverbs = listOf(
            "(?:de|da|pela)\\s+manha|esta\\s+manha|cedo" to "早上", "(?:a|da|de|pela)\\s+tarde|esta\\s+tarde" to "下午", "(?:a|da|de|pela)\\s+noite|esta\\s+noite" to "晚上", "da\\s+madrugada|de\\s+madrugada" to "凌晨",
            "antes\\s+de\\s+(?:dormir|deitar)" to "睡前", "ao\\s+acordar" to "起床后", "depois\\s+do\\s+almoco" to "午饭后", "depois\\s+do\\s+jantar" to "晚饭后",
        ),
        nouns = listOf("manha" to "早上", "tarde" to "下午", "noite" to "晚上"),
        near = listOf(
            inDays("hoje", 0), inDays("hoje\\s+a\\s+noite|esta\\s+noite", 0, "晚上"), inDays("hoje\\s+a\\s+tarde|esta\\s+tarde", 0, "下午"), inDays("esta\\s+manha", 0, "早上"), inDays("amanha", 1), inDays("depois\\s+de\\s+amanha", 2),
            nextWeek("(?:na\\s+)?(?:proxima\\s+semana|semana\\s+que\\s+vem)"), weekend("(?:neste|nesse|no|este)\\s+(?:fim\\s+de\\s+semana|fds)"), nextWeekend("(?:no\\s+)?proximo\\s+fim\\s+de\\s+semana"), nextMonth("(?:no\\s+)?(?:proximo\\s+mes|mes\\s+que\\s+vem)"),
            monthEnd("(?:no\\s+|ate\\s+o\\s+)?(?:fim|final)\\s+do\\s+mes"), yearEnd("(?:no\\s+|ate\\s+o\\s+)?(?:fim|final)\\s+do\\s+ano"),
        ),
        fixed = listOf(
            fixed("(?:todo\\s+dia|(?:todos\\s+)?(?:os|em|nos)\\s+dias|dias)\\s+ut(?:il|eis)|durante\\s+a\\s+semana", Repeat.WORKING), fixed("(?:todo\\s+dia|(?:todos\\s+os|nos)\\s+dias)\\s+de\\s+folga", Repeat.RESTING),
            fixed("(?:todo\\s+fim|todos\\s+os\\s+fins|aos\\s+fins|nos\\s+fins)\\s+de\\s+semana", WEEKENDS),
            fixed("toda(?:s\\s+as)?\\s+manhas?", DAILY, "早上"), fixed("toda(?:s\\s+as)?\\s+tardes?", DAILY, "下午"), fixed("toda(?:s\\s+as)?\\s+noites?", DAILY, "晚上"), fixed("dia\\s+sim,?\\s+dia\\s+nao", Repeat(RepeatUnit.DAY, 2)),
            fixed("diariamente|diario", DAILY), fixed("quinzenal(?:mente)?", Repeat(RepeatUnit.WEEK, 2)), fixed("semanal(?:mente)?", Repeat(RepeatUnit.WEEK)), fixed("mensal(?:mente)?", Repeat(RepeatUnit.MONTH)), fixed("trimestral(?:mente)?", Repeat(RepeatUnit.MONTH, 3)), fixed("anual(?:mente)?", Repeat(RepeatUnit.YEAR)),
        ),
        streak = "(?:por\\s+|durante\\s+)?(\\d{1,3})\\s+dias\\s+(?:seguidos|consecutivos)", times = listOf("(?:por|durante)\\s+(\\d{1,3})\\s+(?:dias|vezes)", "(\\d{1,3})\\s+vezes"),
        forTime = "por|durante|cerca\\s+de|uns|umas", remind = "lembrar|me\\s+lembrar|lembrete|me\\s+lembr[ea]|avisar|me\\s+avise", remindBefore = "antes", eve = "(?:na\\s+)?(?:vespera|noite\\s+anterior)|(?:no|um)\\s+dia\\s+antes",
        noAlert = "sem\\s+(?:lembretes?|avisos?|notificac(?:ao|oes))|nao\\s+(?:lembrar|avisar)", except = "exceto|menos|salvo", only = "so|somente|apenas", later1 = "depois\\s+se(?:\\s+cair)?", earlier = "antes\\s+se(?:\\s+cair)?",
        weekends = "fi(?:m|ns)\\s+de\\s+semana|fds", holidays = "feriados?", daysOff = "dias?\\s+de\\s+folga|folgas?", workdays = "dias?\\s+ut(?:il|eis)",
        levels = Triple("alta", "media", "baixa"), urgent = "urgente|importante", must = "!essencial", note = "notas?|obs(?:ervacao)?", step = "primeiro\\s+passo",
        filler = "(?:me\\s+(?:lembr(?:e|a|ar)|avis[ea])|(?:lembre|lembra|avise|avisa)-me|lembrar|nao\\s+esquecer|(?:crie|cria|coloque|coloca|adicione)\\s+(?:um\\s+)?(?:lembrete|alarme|aviso))(?:\\s+(?:de|que|para))?|(?:tenho\\s+que|preciso|quero)", please = "por\\s+favor",
    )
}

private val russian by lazy {
    Western(
        tag = "ru",
        fullDays = listOf("понедельника?", "вторника?", "сред[аыу]", "четверга?", "пятниц[аыу]", "суббот[аыу]", "воскресень[ея]"),
        shortDays = listOf("пн", "вт", "ср", "чт", "пт", "сб", "вс"),
        habitBefore = "по\\s+",
        habitDays = listOf("понедельникам|пн", "вторникам|вт", "средам|ср", "четвергам|чт", "пятницам|пт", "субботам|сб", "воскресеньям|вс"),
        months = listOf("янв(?:аря|арь)?", "фев(?:р(?:аля|аль)?)?", "мар(?:та?)?", "апр(?:еля|ель)?", "ма[яй]", "июн[ья]?", "июл[ья]?", "авг(?:уста?)?", "сен(?:т(?:ября|ябрь)?)?", "окт(?:ября|ябрь)?", "ноя(?:б(?:ря|рь)?)?", "дек(?:абря|абрь)?"),
        numbers = mapOf("один" to 1, "одну" to 1, "одна" to 1, "два" to 2, "две" to 2, "три" to 3, "четыре" to 4, "пять" to 5, "шесть" to 6, "семь" to 7, "восемь" to 8, "девять" to 9, "десять" to 10, "одиннадцать" to 11, "двенадцать" to 12),
        ordinals = listOf("перв(?:ый|ая|ое|ую|ого)" to 1, "втор(?:ой|ая|ое|ую|ого)" to 2, "трет(?:ий|ья|ье|ью|ьего)" to 3, "четверт(?:ый|ая|ое|ую|ого)" to 4, "пят(?:ый|ая|ое|ую|ого)" to 5, "последн(?:ий|яя|ее|юю|его)" to -1),
        units = listOf("минут[ауы]?|мин", "час(?:а|ов)?|ч", "день|дня|дней|дн", "недел[юяиь]|нед", "месяц(?:а|ев)?|мес", "год|года|лет"),
        halfHour = "полчаса|пол\\s+часа|получаса", quarterHour = "четверть\\s+часа", andHalf = "с\\s+половиной", oneAndHalf = "полтора",
        every = "кажд(?:ый|ая|ое|ую|ые)|раз\\s+в", other = "раз\\s+в\\s+(?:два|две)", and = "и", to = "до|по", from = "с|со|от",
        on = "в|во|на|по", ofMonth = "(?:кажд(?:ый|ого)\\s+)?месяц(?:а|е)?", of = "(?!)", domBefore = "", plainDom = false, lastDay = "последн(?:ий|его)\\s+(?:день|число)|последнего\\s+числа", ordinalSuffix = "-?(?:го|е|ого)|\\s+числа|-го\\s+числа",
        next = "следующ(?:ий|ая|ее|ую)", nextAfter = "на\\s+следующей\\s+неделе", `this` = "эт(?:от|а|о|у)|ближайш(?:ий|ая|ее|ую)", by = "до|к|ко|не\\s+позднее", until = "до|по", inFuture = "через", later = "спустя", oneImplied = true,
        at = "в|к|около|@", oclock = "ч|час(?:а|ов)?", hourSep = ":", noon = "(?:в\\s+)?полдень", midnight = "(?:в\\s+)?полночь", exactHours = false, hourMark = true, dottedDates = true,
        adverbs = listOf(
            "утром|утра|с\\s+утра|по\\s+утрам" to "早上", "днем|дня" to "下午", "вечером|вечера|по\\s+вечерам" to "晚上", "ночи|ночью" to "凌晨",
            "перед\\s+сном" to "睡前", "после\\s+(?:подъема|пробуждения)" to "起床后", "после\\s+обеда" to "午饭后", "после\\s+ужина" to "晚饭后",
        ),
        nouns = listOf("утро" to "早上", "вечер" to "晚上"),
        near = listOf(
            inDays("сегодня", 0), inDays("сегодня\\s+(?:вечером|ночью)", 0, "晚上"), inDays("сегодня\\s+утром", 0, "早上"), inDays("сегодня\\s+днем", 0, "下午"), inDays("завтра", 1), inDays("послезавтра", 2),
            nextWeek("на\\s+следующей\\s+неделе"), weekend("(?:на|в)\\s+(?:этих\\s+|эти\\s+)?выходн(?:ых|ые)"), nextWeekend("на\\s+следующих\\s+выходных"), nextMonth("в\\s+следующем\\s+месяце"), monthEnd("(?:в|до|к)\\s+конц[еау]\\s+месяца"), yearEnd("(?:в|до|к)\\s+конц[еау]\\s+года"),
        ),
        fixed = listOf(
            fixed("(?:по|в)\\s+(?:будням|будни|рабочим\\s+дням|рабочие\\s+дни)|кажд(?:ый|ые)\\s+(?:будний|рабочий|будние|рабочие)\\s+(?:день|дни)", Repeat.WORKING), fixed("кажд(?:ый|ые)\\s+выходной(?:\\s+день)?|по\\s+нерабочим\\s+дням", Repeat.RESTING),
            fixed("по\\s+выходным|каждые\\s+выходные", WEEKENDS), fixed("каждое\\s+утро|по\\s+утрам", DAILY, "早上"), fixed("каждый\\s+вечер|по\\s+вечерам", DAILY, "晚上"),
            fixed("день\\s+через\\s+день", Repeat(RepeatUnit.DAY, 2)), fixed("ежедневно", DAILY), fixed("еженедельно", Repeat(RepeatUnit.WEEK)), fixed("ежемесячно", Repeat(RepeatUnit.MONTH)),
            fixed("ежеквартально|каждый\\s+квартал", Repeat(RepeatUnit.MONTH, 3)), fixed("ежегодно", Repeat(RepeatUnit.YEAR)), fixed("ежечасно", Repeat(RepeatUnit.HOUR)),
        ),
        streak = "(\\d{1,3})\\s+(?:дней|дня)\\s+подряд", times = listOf("в\\s+течение\\s+(\\d{1,3})\\s+дней", "(\\d{1,3})\\s+раза?"),
        forTime = "на|около|примерно|в\\s+течение", remind = "напомн(?:ить|и)(?:\\s+мне)?|напоминание|уведомить", remindBefore = "заранее|до\\s+(?:начала|этого)", remindAhead = "за", eve = "накануне(?:\\s+вечером)?|вечером\\s+накануне|за\\s+день\\s+до",
        noAlert = "без\\s+(?:напоминани[йя]|уведомлени[йя])|не\\s+напоминать", except = "кроме|без", only = "только", later1 = "позже,?\\s+если", earlier = "раньше,?\\s+если",
        weekends = "выходн(?:ых|ые|ым)", holidays = "праздник(?:ов|и|ам|ах)", daysOff = "нерабоч(?:их|ие|им)\\s+дн(?:ей|и|ям)", workdays = "(?:рабоч|будн)(?:их|ие|им)\\s+дн(?:ей|и|ям)|буд(?:ней|ни|ням)",
        levels = Triple("высок(?:ий|ая)", "средн(?:ий|яя)", "низк(?:ий|ая)"), urgent = "срочно|важно", must = "!обязательно", note = "заметка|примечание", step = "первый\\s+шаг",
        filler = "(?:напомни(?:ть|те)?(?:\\s+мне)?|(?:поставь|создай|добавь)(?:\\s+мне)?\\s+(?:напоминание|будильник)|не\\s+забыть|не\\s+забудь)(?:\\s+(?:об?|про|что|чтобы))?|(?:мне\\s+)?(?:нужно|надо)", please = "пожалуйста",
    )
}

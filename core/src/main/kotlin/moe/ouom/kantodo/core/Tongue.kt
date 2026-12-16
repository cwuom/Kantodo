package moe.ouom.kantodo.core

import java.text.Normalizer
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth

/** 一条识别规则，[names] 依次对应各个捕获组。 */
internal class Rule(pattern: String, private vararg val names: String) {
    val regex = Regex(pattern)

    inner class Found(match: MatchResult) {
        private val groups = match.groups
        val range: IntRange = match.range
        val text: String = match.value
        operator fun get(name: String): String = names.indexOf(name).let { if (it < 0) "" else groups[it + 1]?.value.orEmpty() }
    }

    fun find(x: String): Found? = regex.find(x)?.let { Found(it) }
    fun at(x: String, index: Int): Found? = if (index > x.length) null else regex.matchAt(x, index)?.let { Found(it) }
    fun all(x: String): Sequence<Found> = regex.findAll(x).map { Found(it) }
}

/** “明天”“下周”这类说法，[on] 由今天算出日期。 */
internal class Near(val rule: Rule, val period: String = "", val on: (LocalDate) -> LocalDate)

internal class Fixed(val rule: Rule, val repeat: Repeat, val period: String = "")

/** [exact] 表示按 24 小时制理解，不再猜上下午。[vague] 表示没有介词时也可能是时长，7 以下不算钟点。 */
internal class ClockRule(val rule: Rule, val exact: Boolean = false, val shift: Int = 0, val vague: Boolean = false)

/**
 * 一种语言的识别规则。时段一律写成 [Parser] 用的中文说法。
 */
internal abstract class Tongue(val tag: String) {
    /** 归一化，长度不变。 */
    abstract fun fold(x: String): String

    open val guards: List<Regex> = listOf(Parser.link, QUOTED, Regex("(?<![\\w.])v\\d+(?:\\.\\d+)+"))

    /** 可以忽略的空格。 */
    open val loose: List<Regex> = emptyList()
    abstract val priority: Rule
    abstract val urgent: Regex
    abstract val must: Regex
    abstract val note: Regex
    abstract val step: Regex

    abstract val noAlert: Regex
    abstract val alerts: List<Regex>
    abstract val eve: Regex

    /** 时长，含天和周。 */
    abstract val span: Regex

    /** 有重复的迹象时才处理“除了”“只在”。 */
    abstract val repeating: Regex
    abstract val limits: List<Pair<Rule, String>>
    abstract fun daysMeant(what: String): String

    abstract val dayRange: Rule
    abstract val nthDay: Rule
    abstract val monthlyOn: Rule
    abstract val everyDays: Rule
    abstract val habit: Rule
    abstract val fixed: List<Fixed>
    abstract val other: Rule
    abstract val every: Rule
    abstract val someDays: Rule
    abstract val streak: Rule
    abstract val onDays: Rule
    abstract val onNth: Rule
    abstract val onDates: Rule
    abstract val times: List<Rule>
    abstract val until: Regex

    /** 跟在日期后面的“为止”“之前”。 */
    open val untilAfter: Regex = NEVER

    abstract val after: List<Rule>
    abstract val near: List<Near>
    abstract val dates: List<Rule>
    abstract val weekDays: List<Rule>
    abstract val dayOfMonth: Rule
    abstract val before: Regex
    abstract val by: Regex

    abstract val noon: Rule
    abstract val midnight: Rule
    abstract val hours: Rule
    abstract val clocks: List<ClockRule>
    abstract val rangeSep: Regex

    /** 连接几个并列的时间。 */
    abstract val also: Regex

    /** 带单位的整点是 24 小时制。 */
    abstract val hours24: Boolean

    /** 单独出现就算时段，如“in the evening”。 */
    abstract val adverbs: List<Pair<Regex, String>>

    /** 紧跟在日期后面才算时段，如“tomorrow evening”。 */
    abstract val nouns: List<Pair<Regex, String>>
    abstract val duration: Rule

    /** 前面是这些词时，后面的数字是钟点而不是时长。 */
    abstract val clockBefore: Regex
    abstract val clockAfter: Regex

    /** 看着像时长，其实是钟点。 */
    open val clockLike: Regex = NEVER

    abstract val filler: Regex

    /** 去掉套话后再整理一下标题。 */
    open fun tidy(title: String): String = title
    abstract val edgeEnd: Regex

    abstract fun number(x: String): Int?
    abstract fun unit(x: String): RepeatUnit?

    /** 分钟数，含天和周。 */
    abstract fun minutes(x: String): Int?
    abstract fun days(x: String): List<DayOfWeek>
    abstract fun nth(x: String): Int?
    abstract fun month(x: String): Int?

    /** 整个词就是一个星期几。 */
    abstract fun weekday(x: String): DayOfWeek?
    abstract fun monthDays(x: String): Set<Int>

    companion object {
        val NEVER = Regex("(?!)")
        val QUOTED = Regex("「[^」]*」|『[^』]*』|《[^》]*》|“[^”]*”|„[^“”]*[“”]|«[^»]*»|\"[^\"]*\"")

        private val all: Map<String, Tongue> by lazy { (WESTERN + Japanese + Korean).associateBy { it.tag } }
        private val latinWord = Regex("[a-z]{2}", RegexOption.IGNORE_CASE)

        /** null 表示中文。排在前面的优先。引号里的是标题，不参与判断。 */
        fun candidates(input: String): List<Tongue?> {
            val text = input.replace(QUOTED, " ")
            val ui = Words.current.locale.language.let { if (it == "zh") null else all[it] ?: all.getValue("en") }
            val script = when {
                text.any { it in '぀'..'ヿ' } -> all["ja"]
                text.any { it in '가'..'힣' } -> all["ko"]
                text.any { it in '一'..'鿿' } -> null
                text.any { it in 'Ѐ'..'ӿ' } -> all["ru"]
                else -> ui
            }
            return buildList {
                val latin = latinWord.containsMatchIn(text)
                // 中文界面里写的英文句子
                if (script == null && latin && text.none { it in '一'..'鿿' }) add(all.getValue("en"))
                // 日文可以只写汉字
                if (script == null && ui?.tag == "ja") add(ui)
                add(script)
                if (latin || script != null) add(all.getValue("en"))
            }.distinct()
        }

        /** 课程表表头里的星期，取认出最多的那种语言。 */
        fun weekdays(head: List<String>): List<Pair<Int, DayOfWeek>> = all.values.map { t ->
            head.mapIndexedNotNull { i, h -> t.weekday(t.fold(h.trim()))?.let { i to it } }
        }.maxBy { found -> found.distinctBy { it.second }.size }

        /** 去掉拉丁字母上的变音符号，全角转半角，统一成小写。 */
        fun fold(c: Char): Char = when (c) {
            in 'a'..'z', in '0'..'9' -> c
            in '！'..'～' -> (c - 0xfee0).lowercaseChar()
            '　', ' ', ' ', ' ', '\n', '\t' -> ' '
            '’', '‘', 'ʼ' -> '\''
            '–', '—', '−', '〜', '~' -> '-'
            '、' -> ','
            'ё', 'Ё' -> 'е'
            in 'À'..'ɏ' -> Normalizer.normalize(c.toString(), Normalizer.Form.NFD)[0].lowercaseChar()
            else -> c.lowercaseChar()
        }
    }
}

/** 中文以外的识别，流程与 [Parser] 相同，说法取自 [Tongue]。 */
internal class WorldParser(private val t: Tongue, raw: String, now: LocalDateTime, sleep: SleepWindow?, ignored: Set<String>) :
    Parser(raw, now, sleep, ignored, t::fold, t.guards, t.loose) {

    override val mustWords get() = t.must
    override val noteWords get() = t.note
    override val stepWords get() = t.step

    private fun taken(i: Int) = i in s.indices && s[i] == ''
    private fun mark(f: Rule.Found, kind: HitKind) = mark(f.range, kind)

    /** 去掉前面的介词，返回新的起点。 */
    private fun lead(start: Int, re: Regex): Int? = re.find(view.substring(0, start))?.range?.first

    override fun takePriority(): Priority {
        val m = t.priority.find(view) ?: return if (take(t.urgent, HitKind.PRIORITY) != null) Priority.HIGH else Priority.NONE
        mark(m, HitKind.PRIORITY)
        return if (m["medium"].isNotEmpty() || m.text.trim() == "!!") Priority.MEDIUM else if (m["low"].isNotEmpty()) Priority.LOW else Priority.HIGH
    }

    override fun read() {
        val rules = if (t.repeating.containsMatchIn(view)) holdLimits() else emptyList()
        readAlerts()
        readAfter()
        readRepeat()
        if (repeat != null) readWithin()
        applyDayRules(rules)
        if (repeat != null) readLimit()
        if (date == null) readDate()
        readDuration()
        readTime()
    }

    private fun holdLimits(): List<DayRule> = buildList {
        for ((rule, kind) in t.limits) while (true) {
            val m = rule.find(view) ?: break
            val mode = when (kind) { "only" -> Mode.ONLY; "later" -> Mode.LATER; "earlier" -> Mode.EARLIER; else -> Mode.OUT }
            add(DayRule(mode, t.daysMeant(m["what"]), m.range))
            keep(m.range)
        }
    }

    private fun readAlerts() {
        if (take(t.noAlert, HitKind.ALERT) != null) {
            alerts = emptyList()
            return
        }
        val found = mutableListOf<Int>()
        // “à 17 h 30 rappelle-moi”里的是钟点，不是提前量
        for (re in t.alerts) while (true) {
            val m = re.findAll(view).firstOrNull { lead(it.range.first, t.clockBefore) == null } ?: break
            mark(m.range, HitKind.ALERT)
            if (t.eve.containsMatchIn(m.value)) found += Lead.EVENING
            for (span in t.span.findAll(m.value.replace(t.eve, " "))) found += t.minutes(span.value) ?: continue
        }
        if (found.isNotEmpty()) alerts = found.distinct().sortedByDescending { Lead.weight(it) }
    }

    /** “in 2 hours”“in 3 days”“30分後”。 */
    private fun readAfter() {
        for (rule in t.after) {
            val m = rule.find(view) ?: continue
            if (m["span"].isNotEmpty()) {
                val at = now.withSecond(0).withNano(0).plusMinutes((t.minutes(m["span"]) ?: continue).toLong())
                date = at.toLocalDate()
                time = at.toLocalTime()
                mark(m, HitKind.TIME)
            } else {
                val n = (if (m["n"].isEmpty()) 1 else t.number(m["n"]) ?: continue).toLong()
                val unit = t.unit(m["unit"]) ?: continue
                if (unit == RepeatUnit.HOUR) {
                    val at = now.withSecond(0).withNano(0).plusHours(n)
                    date = at.toLocalDate()
                    time = at.toLocalTime()
                    mark(m, HitKind.TIME)
                    return
                }
                date = when (unit) {
                    RepeatUnit.WEEK -> today.plusWeeks(n)
                    RepeatUnit.MONTH -> today.plusMonths(n)
                    RepeatUnit.YEAR -> today.plusYears(n)
                    else -> today.plusDays(n)
                }
                mark(m, HitKind.DATE)
            }
            return
        }
    }

    private fun every(x: String) = (if (x.isEmpty()) 1 else t.number(x))?.takeIf { it in 1..Repeat.MAX_EVERY }
    private fun monday(weeks: Long) = today.minusDays(today.dayOfWeek.ordinal.toLong()).plusWeeks(weeks)
    private fun between(a: DayOfWeek, b: DayOfWeek) = generateSequence(a) { it.plus(1) }.take(7).takeWhile { it != b }.toSet() + b

    private fun readRepeat() {
        fun use(range: IntRange, r: Repeat): Boolean {
            mark(range, HitKind.REPEAT)
            repeat = r
            return true
        }

        /** 每周、每月后面跟着的星期或几号。 */
        fun extend(range: IntRange, r: Repeat): Boolean {
            val next = range.last + 1
            if (r.unit == RepeatUnit.WEEK && r.weekdays.isEmpty()) {
                t.dayRange.at(view, view.indexOfFirstFrom(next) { it != ' ' })?.let { m -> return use(range.first..m.range.last, r.copy(weekdays = between(t.days(m["from"])[0], t.days(m["to"])[0]))) }
                t.onDays.at(view, next)?.let { m -> return use(range.first..m.range.last, r.copy(weekdays = t.days(m["days"]).toSet())) }
            }
            if (r.unit == RepeatUnit.MONTH) {
                t.onNth.at(view, next)?.let { m -> return use(range.first..m.range.last, r.copy(nth = NthWeekday(t.nth(m["nth"]) ?: return@let, t.days(m["day"])[0]))) }
                t.onDates.at(view, next)?.let { m ->
                    val set = t.monthDays(m["dates"])
                    if (set.isNotEmpty()) return use(range.first..m.range.last, r.copy(monthDays = set))
                }
            }
            return use(range, r)
        }

        t.dayRange.find(view)?.let { m ->
            val a = t.days(m["from"])[0]
            val b = t.days(m["to"])[0]
            if (m["every"].isNotEmpty()) use(m.range, Repeat(RepeatUnit.WEEK, weekdays = between(a, b)))
            else {
                val start = next(a)
                date = start
                use(m.range, Repeat(RepeatUnit.DAY, until = start.plusDays(Math.floorMod(b.ordinal - a.ordinal, 7).toLong())))
            }
            return
        }
        t.nthDay.find(view)?.let { m ->
            use(m.range, Repeat(RepeatUnit.MONTH, every(m["n"]) ?: return@let, nth = NthWeekday(t.nth(m["nth"]) ?: return@let, t.days(m["day"])[0])))
            return
        }
        t.monthlyOn.find(view)?.let { m ->
            val set = t.monthDays(m["dates"].ifEmpty { m["dates2"] })
            if (set.isNotEmpty() && use(m.range, Repeat(RepeatUnit.MONTH, monthDays = set))) return
        }
        t.everyDays.find(view)?.let { m ->
            use(m.range, Repeat(RepeatUnit.WEEK, if (m["other"].isEmpty()) 1 else 2, t.days(m["days"]).toSet()))
            return
        }
        t.habit.find(view)?.let { m ->
            use(m.range, Repeat(RepeatUnit.WEEK, weekdays = t.days(m["days"]).toSet()))
            return
        }
        for (f in t.fixed) f.rule.find(view)?.let { m ->
            if (f.period.isNotEmpty()) period = f.period
            extend(m.range, f.repeat)
            return
        }
        t.other.find(view)?.let { m ->
            extend(m.range, Repeat(t.unit(m["unit"]) ?: return@let, 2))
            return
        }
        t.every.find(view)?.let { m ->
            extend(m.range, interval(m) ?: return@let)
            return
        }
        t.someDays.find(view)?.let { m ->
            // 三天以上按每周，两天只取最近一轮
            val set = t.days(m["days"]).toSet()
            if (set.size < 2) return@let
            val dates = set.map(::next)
            date = dates.min()
            use(m.range, Repeat(RepeatUnit.WEEK, weekdays = set, until = dates.max().takeIf { set.size == 2 }))
            return
        }
        t.streak.find(view)?.let { m ->
            val n = t.number(m["n"]) ?: return
            if (n >= 2 && use(m.range, Repeat(RepeatUnit.DAY))) timesLimit = n
        }
    }

    private inline fun String.indexOfFirstFrom(start: Int, test: (Char) -> Boolean): Int {
        var i = start
        while (i < length && !test(this[i])) i++
        return i
    }

    private fun interval(m: Rule.Found): Repeat? {
        if (m["span"].isNotEmpty()) return t.minutes(m["span"])?.takeIf { it in 5..720 }?.let(::within)
        val n = every(m["n"]) ?: return null
        return when (val unit = t.unit(m["unit"]) ?: return null) {
            RepeatUnit.MINUTE -> n.takeIf { it in 5..720 }?.let(::within)
            RepeatUnit.HOUR -> n.takeIf { it <= 12 }?.let { within(it * 60) }
            else -> Repeat(unit, n)
        }
    }

    private fun within(minutes: Int) = if (minutes % 60 == 0) Repeat(RepeatUnit.HOUR, minutes / 60) else Repeat(RepeatUnit.MINUTE, minutes)

    /** “weekdays every 2 hours”。 */
    private fun readWithin() {
        val days = repeat!!
        if (days.every != 1 || days.unit != RepeatUnit.DAY && days.unit != RepeatUnit.WEEK) return
        val m = t.every.find(view) ?: return
        val r = interval(m)?.takeIf { it.intraday } ?: return
        mark(m, HitKind.REPEAT)
        repeat = days.copy(unit = r.unit, every = r.every)
    }

    private fun readLimit() {
        for (m in t.until.findAll(view)) {
            val from = view.indexOfFirstFrom(m.range.last + 1) { it != ' ' }
            val d = dateHits().filter { it.range.first == from }.maxByOrNull { it.range.last } ?: continue
            mark(m.range.first..d.range.last, HitKind.REPEAT)
            repeat = repeat?.copy(until = d.date)
            break
        }
        for (d in dateHits()) {
            val tail = t.untilAfter.matchAt(view, d.range.last + 1) ?: continue
            mark(d.range.first..tail.range.last, HitKind.REPEAT)
            repeat = repeat?.copy(until = d.date)
            break
        }
        if (timesLimit == null) for (rule in t.times + t.streak) {
            val m = rule.find(view) ?: continue
            timesLimit = t.number(m["n"]) ?: continue
            mark(m, HitKind.REPEAT)
            break
        }
    }

    private class DateHit(val date: LocalDate, val range: IntRange, val period: String = "")

    private fun dateHits(): List<DateHit> = buildList {
        val text = view
        for (n in t.near) n.rule.all(text).forEach { add(DateHit(n.on(today), it.range, n.period)) }
        for (rule in t.dates) rule.all(text).forEach { m ->
            val month = t.month(m["m"]) ?: return@forEach
            val dom = m["d"].toIntOrNull() ?: return@forEach
            val y = m["y"].toIntOrNull()
            (if (y == null) upcoming(month, dom) else day(if (y < 100) 2000 + y else y, month, dom))?.let { add(DateHit(it, m.range)) }
        }
        for (rule in t.weekDays) rule.all(text).forEach { m ->
            val dow = t.days(m["day"]).firstOrNull() ?: return@forEach
            val weeks = if (m["after"].isNotEmpty()) 2L else if (m["next"].isNotEmpty() || m["next2"].isNotEmpty()) 1L else 0L
            add(DateHit(if (weeks > 0) monday(weeks).plusDays(dow.ordinal.toLong()) else next(dow), m.range))
        }
        t.dayOfMonth.all(text).forEach { m ->
            val d = t.number(m["d"].ifEmpty { m["d2"] })?.takeIf { it in 1..31 } ?: return@forEach
            (0L..12L).firstNotNullOfOrNull { k -> YearMonth.from(today).plusMonths(k).let { day(it.year, it.monthValue, d) }?.takeIf { it >= today } }?.let { add(DateHit(it, m.range)) }
        }
    }

    private fun readDate() {
        val d = dateHits().minWithOrNull(compareBy<DateHit> { it.range.first }.thenByDescending { it.range.last }) ?: return
        date = d.date
        if (d.period.isNotEmpty()) period = d.period
        var a = d.range.first
        var b = d.range.last
        lead(a, t.by)?.let {
            a = it
            deadline = true
        }
        lead(a, t.before)?.let { a = it }
        t.untilAfter.matchAt(view, b + 1)?.let {
            b = it.range.last
            deadline = true
        }
        mark(a..b, HitKind.DATE)
    }

    private fun readDuration() {
        for (m in t.duration.all(view)) {
            val n = t.minutes(m["span"])?.takeIf { it in 1..12 * 60 } ?: continue
            if (m["for"].isEmpty()) {
                if (lead(m.range.first, t.clockBefore) != null || n % 60 == 0 && t.clockAfter.matchAt(view, m.range.last + 1) != null) continue
                if (t.clockLike.matches(m["span"])) continue
            }
            minutes = n
            mark(m, HitKind.DURATION)
            return
        }
    }

    private class Clock(val spec: Spec, val range: IntRange)

    private fun readTime() {
        if (time != null) return
        if (!readHours() && !readClock()) {
            // 没有写钟点
            readPeriod()
            timeFromPeriod()
            return
        }
        val p = pending
        if (p != null && p.period.isEmpty() && period.isEmpty()) readPeriod()
    }

    /** “9-11am”“from 9 to 11”：只有一边带标记也能认出。 */
    private fun readHours(): Boolean {
        for (m in t.hours.all(view)) {
            val a = m["h1"].toIntOrNull()?.takeIf { it <= 24 } ?: continue
            val b = m["h2"].toIntOrNull()?.takeIf { it <= 24 } ?: continue
            val m1 = if (m["half"].isNotEmpty()) 30 else m["m1"].ifEmpty { m["n1"] }.ifEmpty { "0" }.toInt()
            val m2 = if (m["half2"].isNotEmpty()) 30 else m["m2"].ifEmpty { m["n2"] }.ifEmpty { "0" }.toInt()
            val mark = m["mark"]
            if (m["from"].isEmpty() && mark.isEmpty() && (m["m1"].isEmpty() || m["m2"].isEmpty()) || m1 > 59 || m2 > 59) continue
            val noon = mark.startsWith("p")
            if (noon || mark.startsWith("a") && mark.length <= 4) {
                val end = b % 12 + if (noon) 12 else 0
                val start = if (noon && a % 12 + 12 < end) a % 12 + 12 else a % 12 + if (a == 12) 12 else 0
                if (setRange(Spec("", start, m1, true), Spec("", end, m2, true), m.range)) return true
            } else if (setRange(Spec(m["p"].let(::periodOf), a, m1, t.hours24 && mark.isNotEmpty(), colon = m["m1"].isNotEmpty()), Spec(m["p2"].let(::periodOf), b, m2, false), m.range)) return true
        }
        return false
    }

    private fun periodOf(x: String): String = if (x.isEmpty()) "" else (t.adverbs + t.nouns).firstOrNull { it.first.containsMatchIn(x) }?.second.orEmpty()

    private fun clocks(): List<Clock> = buildList {
        for (c in t.clocks) c.rule.all(view).forEach { m ->
            var h = m["h"].toIntOrNull() ?: t.number(m["h"]) ?: return@forEach
            var min = m["min"].ifEmpty { "0" }.toInt()
            if (h > 24 || min > 59 || h == 24 && min > 0) return@forEach
            if (m["half"].isNotEmpty()) min = 30
            if (m["quarter"].isNotEmpty()) min = 15
            if (c.shift != 0) {
                h = (h + 23) % 24
                min = 60 + c.shift
            }
            val part = periodOf(m["p"] + m["q"])
            val ap = m["ap"]
            if (c.vague && m["at"].isEmpty() && part.isEmpty() && h < 7) return@forEach
            val spec = when {
                ap.startsWith("p") -> Spec("", h % 12 + 12, min, true)
                ap.startsWith("a") -> Spec("", h % 12, min, true)
                part.isNotEmpty() -> Spec(part, h, min, false)
                else -> Spec("", h, min, c.exact || m["min"].isNotEmpty() && m["h"].length == 2, colon = m["min"].isNotEmpty())
            }
            add(Clock(spec, m.range))
        }
        t.noon.all(view).forEach { add(Clock(Spec("中午", 12, 0, false), it.range)) }
        t.midnight.all(view).forEach { add(Clock(Spec("晚上", 12, 0, false), it.range)) }
    }.sortedWith(compareBy<Clock> { it.range.first }.thenByDescending { it.range.last })

    private fun readClock(): Boolean {
        val all = clocks()
        val first = all.firstOrNull() ?: return false
        val start = lead(first.range.first, t.by)?.also { deadline = true } ?: first.range.first
        val sep = t.rangeSep.matchAt(view, first.range.last + 1)
        if (sep != null) {
            val second = all.filter { it.range.first == sep.range.last + 1 }.maxByOrNull { it.range.last }
            if (second != null && setRange(first.spec, second.spec, start..second.range.last)) return true
        }
        pending = first.spec
        val tail = t.untilAfter.matchAt(view, first.range.last + 1)
        if (tail != null) deadline = true
        mark(start..(tail?.range?.last ?: first.range.last), HitKind.TIME)
        if (tail == null) moreTimes(first.range.last, t.also) { clocks().map { it.spec to it.range } }
        return true
    }

    private fun readPeriod() {
        if (period.isNotEmpty()) return
        val found = t.adverbs.firstNotNullOfOrNull { (re, p) -> re.find(view)?.let { it.range to p } }
            ?: t.nouns.firstNotNullOfOrNull { (re, p) ->
                re.findAll(view).firstOrNull { m ->
                    var i = m.range.first - 1
                    while (i >= 0 && s[i] == ' ') i--
                    taken(i) && hits.any { i in it.range && (it.kind == HitKind.DATE || it.kind == HitKind.REPEAT) }
                }?.let { it.range to p }
            } ?: return
        period = found.second
        mark(found.first, HitKind.TIME)
    }

    override fun clean(plain: String): String {
        var x = plain
        while (x.isNotEmpty()) {
            val y = t.fold(x)
            val a = EDGE.matchAt(y, 0)?.range?.last?.plus(1) ?: if (hits.isEmpty()) 0 else t.filler.matchAt(y, 0)?.range?.last?.plus(1) ?: 0
            val b = t.edgeEnd.find(y)?.range?.first ?: y.length
            if (a == 0 && b == y.length) break
            if (a >= b && hits.isEmpty()) return plain
            x = if (a >= b) "" else x.substring(a, b)
        }
        if (hits.isNotEmpty()) x = t.tidy(x)
        if (hits.isNotEmpty() && (x.isEmpty() || x.length <= 2 && x.none { it.isLetterOrDigit() })) return if (plain.any { it.isLetterOrDigit() }) Txt.FIELD_ALERTS() else ""
        return if (x.length > 2 && x.first() in "「“«" && x.indexOf(CLOSE.getValue(x.first())) == x.lastIndex) x.substring(1, x.lastIndex) else x
    }

    private companion object {
        val EDGE = Regex("[\\s,;:.。\\-]+")
        val CLOSE = mapOf('「' to '」', '“' to '”', '«' to '»')
    }
}

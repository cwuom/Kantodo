package moe.ouom.kantodo.core

import java.time.DateTimeException
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth

enum class HitKind { DATE, TIME, DURATION, REPEAT, ALERT, TAG, PRIORITY, MUST, STEP, NOTE }

/** 识别出的一段原文。点掉后 [text] 进入忽略列表，退回标题。 */
data class Hit(val kind: HitKind, val range: IntRange, val text: String)

data class ParsedTask(
    val title: String,
    val date: LocalDate? = null,
    val time: LocalTime? = null,
    val durationMin: Int? = null,
    val tags: List<String> = emptyList(),
    val priority: Priority = Priority.NONE,
    val repeat: Repeat? = null,
    val alerts: List<Int>? = null,
    val must: Boolean = false,
    val firstStep: String = "",
    val note: String = "",
    /** 期限，如“周五前”。 */
    val deadline: Boolean = false,
    val hits: List<Hit> = emptyList(),
    /** 一句话里写了好几个时间，如“早上七点和晚上七点”，这里是后面几个。 */
    val also: List<LocalDateTime> = emptyList(),
)

/**
 * 规则匹配，不确定的内容留在标题里。
 */
object QuickAdd {
    /** 按文字和界面语言挑几种语言各试一遍，取认出最多的。 */
    fun parse(input: String, now: LocalDateTime, sleep: SleepWindow? = null, ignored: Set<String> = emptySet()): ParsedTask {
        val tongues = Tongue.candidates(input)
        fun read(t: Tongue?, skip: Set<String>) = (if (t == null) Parser(input, now, sleep, skip) else WorldParser(t, input, now, sleep, skip)).run()
        if (tongues.size == 1) return read(tongues[0], ignored)
        val (tongue, best) = tongues.map { it to read(it, emptySet()) }.maxBy { (_, p) -> p.hits.sumOf { h -> h.text.sumOf(::weight) } }
        return if (ignored.isEmpty()) best else read(tongue, ignored)
    }

    /** 汉字、假名和谚文一个字抵三个字母。 */
    private fun weight(c: Char): Int = if (!c.isLetterOrDigit()) 0 else if (c >= '\u3040') 3 else 1

    private val bullet = Regex("^\\s*(?:[-*•·●○□☐▢◦]|\\[ ?]|\\d{1,2}[.、)）](?!\\d))\\s*")
    private val finished = Regex("^\\s*(?:[-*]\\s*)?(?:\\[[xX]]|[☑✓✔✅])")

    /** 每行一条。单独一行的日期作为后续各行的默认日期，已勾选的行跳过。 */
    fun parseLines(text: String, now: LocalDateTime, sleep: SleepWindow? = null): List<ParsedTask> {
        var day: LocalDate? = null
        return text.lines().mapNotNull { raw ->
            if (raw.isBlank() || finished.containsMatchIn(raw)) return@mapNotNull null
            val line = raw.replace(bullet, "").trim()
            val p = parse(line, now, sleep)
            val head = p.date != null && p.time == null && p.repeat == null && p.title.trim(':', '：', ' ', '（', '）', '(', ')', '、').isEmpty()
            if (head) {
                day = p.date
                return@mapNotNull null
            }
            if (p.title.isEmpty()) return@mapNotNull null
            val heading = day
            if (heading != null && p.repeat == null && p.hits.none { it.kind == HitKind.DATE }) p.copy(date = heading, time = p.time?.let { forDay(line, heading, now, sleep) ?: it }) else p
        }
    }

    /** 只写了钟点时，上下午按标题行的日期重新判断。 */
    private fun forDay(line: String, day: LocalDate, now: LocalDateTime, sleep: SleepWindow?): LocalTime? =
        parse("$day $line", now, sleep).time

    /** 导出成一行文字，保证能被 [parse] 还原。 */
    fun format(task: Task, today: LocalDate): String = buildList {
        val say = Phrases.current
        val date = task.date
        val rule = task.repeat
        if (rule != null) {
            if (date != null) add(say.starting(say.date(date, today)))
            add(say.repeat(rule, today))
        } else if (date != null) {
            add(say.date(date, today))
        }
        if (rule?.intraday != true) task.time?.let { add("%02d:%02d".format(it.hour, it.minute)) }
        val plain = parse(task.title, LocalDateTime.of(today, LocalTime.NOON))
        add(if (plain.title == task.title && plain.hits.isEmpty()) task.title else say.quote(task.title))
        task.durationMin?.let { add(say.minutes(it)) }
        task.alerts?.let { add(say.alerts(it)) }
        task.tags.forEach { add("#$it") }
        if (task.priority != Priority.NONE) add("!" + say.priority(task.priority))
        if (task.must) add(say.must)
        if (task.firstStep.isNotEmpty()) add(say.step(task.firstStep))
        if (task.note.isNotEmpty()) add(say.note(task.note.replace('\n', ' ')))
    }.joinToString(" ")

    /** 1 到 999，阿拉伯数字或中文。 */
    internal fun number(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        val digits = "零一二三四五六七八九"
        var rest = s.replace('两', '二').replace('俩', '二').replace('〇', '零')
        if (rest.isEmpty()) return null
        var total = 0
        val hundred = rest.indexOf('百')
        if (hundred >= 0) {
            total += 100 * (digits.indexOf(rest.take(hundred).ifEmpty { "一" }).takeIf { it > 0 && hundred <= 1 } ?: return null)
            rest = rest.substring(hundred + 1)
        }
        val ten = rest.indexOf('十')
        if (ten >= 0) {
            val head = rest.take(ten).removePrefix("零")
            total += 10 * (if (head.isEmpty()) 1 else digits.indexOf(head).takeIf { it > 0 && head.length == 1 } ?: return null)
            rest = rest.substring(ten + 1)
        }
        rest = rest.removePrefix("零")
        if (rest.isNotEmpty()) total += digits.indexOf(rest).takeIf { it > 0 && rest.length == 1 } ?: return null
        return total.takeIf { it > 0 || s == "零" }
    }
}

private const val TAKEN = '\uE000'  // 已识别
private const val KEEP = '\uE001'  // 受保护，留在标题里

private const val N = "(?:\\d{1,3}|[零一二两三四五六七八九十百]{1,5})"
private const val WK = "(?:周|星期|礼拜)"
private const val WD = "[一二三四五六日天]"
private const val WDS = "$WD(?:[、,和及跟与]?$WK?$WD)*"
private const val AFTER = "(?:以|之)?后"
private const val PERIOD = "凌晨|清晨|大清早|大早上|一大早|早上|早晨|上午|中午|正午|下午|午后|傍晚|晚上|夜里|夜晚|半夜|深夜|午夜|早|晚"
private const val HALF_UNIT = "(?:个?半(?:个)?(?:小时|钟头)|个?(?:小时|钟头))"
private const val COUNTERS = "[次回遍个篇本顿节场份张道只条杯件]"

private data class Clock(val time: LocalTime, val dayShift: Int = 0)

/**
 * 中文的识别，其他语言见 [WorldParser]。
 *
 * [normal] 把原文归一化，长度不变；[loose] 里的空格只是打字习惯，识别前先收掉；[guards] 匹配到的内容不参与识别。
 */
internal open class Parser(
    private val source: String,
    protected val now: LocalDateTime,
    private val sleep: SleepWindow?,
    ignored: Set<String>,
    private val normal: (String) -> String = ::normalize,
    guards: List<Regex> = listOf(link, quoted, version),
    loose: List<Regex> = looseSpaces,
) {
    /** 收掉空格后每个字在 [source] 里的位置。 */
    private val places: IntArray = loose.fold(source.indices.toList()) { kept, re ->
        val x = normal(String(CharArray(kept.size) { source[kept[it]] }))
        val drop = re.findAll(x).flatMap { it.range }.filter { x[it] == ' ' }.toSet()
        if (drop.isEmpty()) kept else kept.filterIndexed { i, _ -> i !in drop }
    }.toIntArray()
    protected val raw = String(CharArray(places.size) { source[places[it]] })
    private val plain = normal(raw).let { if (loose === looseSpaces) numerals(it) else it }
    protected val today: LocalDate = now.toLocalDate()
    protected val s = StringBuilder(plain)
    protected val hits = mutableListOf<Hit>()

    // 匹配结果是惰性读取的，先取快照
    protected val view: String get() = s.toString()

    protected var date: LocalDate? = null
    protected var period = ""
    protected var time: LocalTime? = null
    protected var minutes: Int? = null
    protected var repeat: Repeat? = null
    protected var timesLimit: Int? = null
    protected var alerts: List<Int>? = null
    protected var deadline = false

    init {
        // 链接、引号和版本号里的数字不是时间
        for (re in guards) for (m in re.findAll(s.toString()).toList()) keep(m.range)
        for (phrase in ignored) {
            if (phrase.isBlank()) continue
            var i = source.indexOf(phrase)
            while (i >= 0) {
                val end = i + phrase.length
                for (k in places.indices) if (places[k] in i until end) keep(k..k)
                i = source.indexOf(phrase, end)
            }
        }
    }

    fun run(): ParsedTask {
        val tags = all(tag, HitKind.TAG).map { raw.substring(it.groups[1]!!.range) }.distinct()
        val priority = takePriority()
        val must = take(mustWords, HitKind.MUST) != null
        read()
        val note = tail(noteWords, HitKind.NOTE)
        val step = tail(stepWords, HitKind.STEP)
        val title = title()
        settle(title)
        return ParsedTask(
            title, date, time, minutes, tags, priority, repeat, alerts, must, step, note, deadline,
            hits.sortedBy { it.range.first }.map { h -> (places[h.range.first]..places[h.range.last]).let { Hit(h.kind, it, source.substring(it)) } },
            also,
        )
    }

    /** 标题和备注里保留原来的空格。 */
    private fun StringBuilder.add(i: Int, after: Int) {
        if (after >= 0 && i == after + 1 && places[i] > places[after] + 1) append(' ')
        append(raw[i])
    }

    protected open val mustWords: Regex get() = must
    protected open val noteWords: Regex get() = note
    protected open val stepWords: Regex get() = step

    /** 识别日期、时间、重复和提醒，顺序有讲究：先认出的不再参与后面的匹配。 */
    protected open fun read() {
        val dayRules = holdDayRules()
        takeAlerts()
        takeRelativeTime()
        takeRepeat()
        if (repeat != null) takeHourlyWithin()
        applyDayRules(dayRules)
        if (repeat != null) takeLimit()
        if (date == null) takeDate()
        takeDuration()
        takeTime()
    }

    protected fun keep(r: IntRange) = fill(r, KEEP)
    private fun fill(r: IntRange, c: Char) = r.forEach { if (s[it] != TAKEN) s.setCharAt(it, c) }

    protected fun mark(r: IntRange, kind: HitKind) {
        var a = r.first
        var b = r.last
        while (a < b && (raw[a].isWhitespace() || raw[a] in "，,、")) a++
        while (b > a && (raw[b].isWhitespace() || raw[b] in "，,、")) b--
        hits += Hit(kind, a..b, raw.substring(a, b + 1))
        fill(a..b, TAKEN)
    }

    protected fun take(re: Regex, kind: HitKind): MatchResult? = re.find(view)?.also { mark(it.range, kind) }
    protected fun all(re: Regex, kind: HitKind): List<MatchResult> = generateSequence { take(re, kind) }.toList()
    private fun MatchResult.g(i: Int) = groups[i]?.value.orEmpty()
    private fun num(x: String): Int? = QuickAdd.number(x)

    protected open fun takePriority(): Priority {
        val m = take(priority, HitKind.PRIORITY) ?: return if (take(urgent, HitKind.PRIORITY) != null) Priority.HIGH else Priority.NONE
        return when {
            m.g(1) == "高" || m.value.trim() == "!!!" -> Priority.HIGH
            m.g(1) == "低" -> Priority.LOW
            else -> Priority.MEDIUM
        }
    }

    private fun takeAlerts() {
        if (take(noAlert, HitKind.ALERT) != null) {
            alerts = emptyList()
            return
        }
        val found = mutableListOf<Int>()
        for (re in listOf(ahead, before)) for (m in all(re, HitKind.ALERT)) {
            if (eve.containsMatchIn(m.value)) found += Lead.EVENING
            for (span in spanRe.findAll(m.value.replace(eve, " "))) found += spanMinutes(span.value) ?: continue
        }
        if (found.isNotEmpty()) alerts = found.distinct().sortedWith(compareByDescending { Lead.weight(it) })
    }

    /** “2小时后”“半小时后”。 */
    private fun takeRelativeTime() {
        soon.find(view)?.let { m ->
            mark(m.range, HitKind.TIME)
            val at = now.withSecond(0).withNano(0).plusMinutes(SOON)
            date = at.toLocalDate()
            time = at.toLocalTime()
            return
        }
        val m = relative.find(view) ?: return
        val span = spanMinutes(m.g(1).ifEmpty { m.g(2) }) ?: return
        if (m.value.endsWith("内")) deadline = true
        mark(m.range, HitKind.TIME)
        val at = now.withSecond(0).withNano(0).plusMinutes(span.toLong())
        date = at.toLocalDate()
        time = at.toLocalTime()
    }

    private fun takeRepeat() {
        fun days(x: String) = x.filter { it in "一二三四五六日天" }.map(::weekday).toSet()
        fun use(m: MatchResult, r: Repeat?): Boolean {
            if (r == null) return false
            val lead = m.range.first - 1
            val start = if (lead >= 0 && s[lead] in "从在" && (lead == 0 || s[lead - 1] in " ,请")) lead else m.range.first
            mark(start..(once.matchAt(view, m.range.last + 1)?.range?.last ?: m.range.last), HitKind.REPEAT)
            repeat = r
            return true
        }
        fun every(x: String) = (if (x.isEmpty()) 1 else num(x))?.takeIf { it in 1..Repeat.MAX_EVERY }
        fun monday(prefix: String) = today.minusDays(today.dayOfWeek.ordinal.toLong()).plusWeeks(when (prefix) { "下下" -> 2L; "下" -> 1L; else -> 0L })

        // “每周一到周五”是每周重复，没有“每”则是这几天每天
        dayRange.find(view)?.let { m ->
            val a = weekday(m.g(2)[0])
            val b = weekday(m.g(3)[0])
            val prefix = m.g(1)
            val weekly = prefix.startsWith("每") || prefix.isEmpty() && m.g(4).isNotEmpty()
            val set = generateSequence(a) { it.plus(1) }.take(7).let { seq -> seq.takeWhile { it != b }.toSet() + b }
            if (weekly) return@let use(m, Repeat(RepeatUnit.WEEK, weekdays = set))
            val start = if (prefix.startsWith("下")) monday(prefix).plusDays(a.ordinal.toLong()) else next(a)
            date = start
            use(m, Repeat(RepeatUnit.DAY, until = start.plusDays(Math.floorMod(b.ordinal - a.ordinal, 7).toLong())))
        }
        if (repeat != null) return
        // “周一三五”是每周，“周一和周三”只取最近一轮
        compactDays.find(view)?.let { m -> if (use(m, Repeat(RepeatUnit.WEEK, weekdays = days(m.value)))) return }
        someDays.find(view)?.let { m ->
            val set = days(m.value.drop(1))
            val dates = set.map { if (m.g(1).startsWith("下")) monday(m.g(1)).plusDays(it.ordinal.toLong()) else next(it) }
            date = dates.min()
            if (set.size > 1 && use(m, Repeat(RepeatUnit.WEEK, weekdays = set, until = dates.max()))) return
            date = null
        }
        restDay.find(view)?.let { if (use(it, Repeat.RESTING)) return }
        workday.find(view)?.let { if (use(it, Repeat.WORKING)) return }
        weekend.find(view)?.let { if (use(it, Repeat(RepeatUnit.WEEK, weekdays = Repeat.WEEKEND))) return }
        timesAWeek.find(view)?.let { m ->
            val n = num(m.g(1)) ?: return@let
            val set = when (n) { 1 -> emptySet(); 2 -> setOf(1, 4); 3 -> setOf(1, 3, 5); 4 -> setOf(1, 2, 4, 5); 5 -> (1..5).toSet(); 6 -> (1..6).toSet(); else -> null }
            if (n <= 7 && use(m, if (set == null) Repeat(RepeatUnit.DAY) else Repeat(RepeatUnit.WEEK, weekdays = set.map(DayOfWeek::of).toSet()))) return
        }
        weekly.find(view)?.let { m ->
            val n = if (m.value.startsWith("隔") || m.value.contains("隔一")) 2 else every(m.g(1)) ?: return@let
            if (use(m, Repeat(RepeatUnit.WEEK, n, days(m.g(2))))) return
        }
        monthlyNth.find(view)?.let { m ->
            val nth = if (m.g(2).isEmpty()) -1 else num(m.g(2))?.takeIf { it in 1..5 } ?: return@let
            if (use(m, Repeat(RepeatUnit.MONTH, every(m.g(1)) ?: return@let, nth = NthWeekday(nth, weekday(m.g(3)[0]))))) return
        }
        monthly.find(view)?.let { m ->
            val d = m.g(2)
            val set = when {
                d.isEmpty() -> emptySet()
                d.startsWith("最后") || d.startsWith("底") || d.startsWith("月底") || d.startsWith("末") -> setOf(-1)
                d.startsWith("初") -> setOf(1)
                else -> Regex("最后一天|$N").findAll(d).mapNotNull { if (it.value.startsWith("最后")) -1 else num(it.value) }.toSet()
            }
            if (set.any { it != -1 && it !in 1..31 }) return@let
            if (use(m, Repeat(RepeatUnit.MONTH, every(m.g(1)) ?: return@let, monthDays = set))) return
        }
        timesAMonth.find(view)?.let { m ->
            if (use(m, Repeat(RepeatUnit.MONTH, monthDays = when (num(m.g(1))) { 1 -> emptySet(); 2 -> setOf(1, 15); 3 -> setOf(1, 11, 21); else -> return@let }))) return
        }
        quarterly.find(view)?.let { if (use(it, Repeat(RepeatUnit.MONTH, if ("半年" in it.value) 6 else 3))) return }
        yearly.find(view)?.let { m -> if (use(m, every(m.g(1))?.let { Repeat(RepeatUnit.YEAR, it) })) return }
        hourly.find(view)?.let { m ->
            val r = hourlyMinutes(m)?.takeIf { it in 5..720 }?.let { if (it % 60 == 0 && m.g(3).isEmpty()) Repeat(RepeatUnit.HOUR, it / 60) else Repeat(RepeatUnit.MINUTE, it) }
            if (use(m, r)) return
        }
        everySo.find(view)?.let { m ->
            val u = m.g(2)
            val unit = when { u == "天" || u == "日" -> RepeatUnit.DAY; u.endsWith("月") -> RepeatUnit.MONTH; u == "年" -> RepeatUnit.YEAR; else -> RepeatUnit.WEEK }
            if (use(m, every(m.g(1))?.let { Repeat(unit, it) })) return
        }
        everyOtherDay.find(view)?.let { if (use(it, Repeat(RepeatUnit.DAY, 2))) return }
        everyNDays.find(view)?.let { m ->
            // “每隔一天”是隔天，“每隔三天”按口语是每 3 天
            val n = every(m.g(2)) ?: return@let
            if (use(m, Repeat(RepeatUnit.DAY, if (m.g(1).isNotEmpty() && n == 1) 2 else n))) return
        }
        daily.find(view)?.let { m ->
            if (use(m, Repeat(RepeatUnit.DAY))) {
                if (m.value.endsWith("晚") || m.value == "nightly") period = "晚上"
                if (m.value.endsWith("早")) period = "早上"
                return
            }
        }
        english.find(view)?.let { m ->
            val n = m.g(1).toIntOrNull()?.coerceAtLeast(1) ?: if (m.value.contains("other")) 2 else 1
            val u = m.g(2)
            val r = when {
                u.startsWith("weekday") -> Repeat.WORKING
                u.startsWith("weekend") -> Repeat(RepeatUnit.WEEK, weekdays = Repeat.WEEKEND)
                u.startsWith("day") || m.value == "daily" -> Repeat(RepeatUnit.DAY, n)
                u.startsWith("week") || m.value == "weekly" -> Repeat(RepeatUnit.WEEK, n)
                u.startsWith("month") || m.value == "monthly" -> Repeat(RepeatUnit.MONTH, n)
                u.startsWith("year") || m.value == "yearly" -> Repeat(RepeatUnit.YEAR, n)
                u.startsWith("hour") -> Repeat(RepeatUnit.HOUR, n.coerceAtMost(12))
                else -> Repeat(RepeatUnit.WEEK, n, setOf(englishDay(u)))
            }
            if (use(m, r)) return
        }
        // 连续 7 天、坚持 21 天
        forDays.find(view)?.let { m ->
            val n = num(m.g(1)) ?: return@let
            if (n >= 2 && use(m, Repeat(RepeatUnit.DAY))) timesLimit = n
        }
    }

    /** “工作日每两小时喝水”：前半句已识别为重复，后半句才是间隔。 */
    private fun takeHourlyWithin() {
        val days = repeat!!
        if (days.intraday) take(daily, HitKind.REPEAT)
        if (days.every != 1 || days.unit != RepeatUnit.DAY && days.unit != RepeatUnit.WEEK) return
        val m = hourly.find(view) ?: return
        val minutes = hourlyMinutes(m)?.takeIf { it in 5..720 } ?: return
        mark(m.range.first..(once.matchAt(view, m.range.last + 1)?.range?.last ?: m.range.last), HitKind.REPEAT)
        repeat = days.copy(unit = if (minutes % 60 == 0) RepeatUnit.HOUR else RepeatUnit.MINUTE, every = if (minutes % 60 == 0) minutes / 60 else minutes)
    }

    private fun hourlyMinutes(m: MatchResult): Int? = if (m.g(3).isNotEmpty()) num(m.g(3)) else spanMinutes(m.g(1).ifEmpty { "1" } + m.g(2))

    protected enum class Mode { OUT, ONLY, LATER, EARLIER }
    protected class DayRule(val mode: Mode, val what: String, val range: IntRange)

    /**
     * 先标记，等重复识别完再处理。
     */
    private fun holdDayRules(): List<DayRule> {
        if (!repeating.containsMatchIn(view)) return emptyList()
        val found = mutableListOf<DayRule>()
        fun hold(re: Regex, mode: (MatchResult) -> Mode) {
            while (true) {
                val m = re.find(view) ?: return
                found += DayRule(mode(m), m.g(1), m.range)
                keep(m.range)
            }
        }
        hold(shifted) { if (it.g(2) == "提前") Mode.EARLIER else Mode.LATER }
        hold(onlyOn) { Mode.ONLY }
        hold(leaveOut) { Mode.OUT }
        hold(leftOut) { Mode.OUT }
        hold(englishOnly) { Mode.ONLY }
        hold(englishOut) { Mode.OUT }
        return found
    }

    protected fun applyDayRules(rules: List<DayRule>) {
        for (d in rules) {
            val alone = repeat == null && date == null
            // 只写“只在工作日”时视为每天
            val base = repeat ?: Repeat(RepeatUnit.DAY).takeIf { alone && (d.mode == Mode.ONLY || d.mode == Mode.OUT && s.getOrElse(d.range.last + 1) { ' ' } in " ,$TAKEN") }
            val next = base?.let { limit(it, d) }?.takeIf { repeat != null || it.except == Except.REST || it.except == Except.WORKDAY }
            if (next == null) {
                d.range.forEach { if (s[it] == KEEP) s.setCharAt(it, plain[it]) }
                continue
            }
            repeat = next
            var a = d.range.first
            while (a > 0 && s[a - 1] in " ,") a--
            if (a > 0 && s[a - 1] == TAKEN) fill(a until d.range.first, TAKEN)
            d.range.forEach { if (s[it] == KEEP) s.setCharAt(it, ' ') }
            mark(d.range, HitKind.REPEAT)
        }
    }

    private fun limit(r: Repeat, d: DayRule): Repeat? {
        if (r.unit == RepeatUnit.YEAR) return null
        val w = d.what
        val weekend = "周末" in w || "双休" in w || "weekend" in w
        val off = when {
            "非工作" in w || "休息" in w || weekend && ('节' in w || '假' in w) -> Except.REST
            "工作日" in w || "上班日" in w || "weekday" in w || "workday" in w -> Except.WORKDAY
            '节' in w || '假' in w || "holiday" in w -> Except.HOLIDAY
            else -> Except.NONE
        }
        val moves = d.mode == Mode.LATER || d.mode == Mode.EARLIER
        if (off != Except.NONE || moves && weekend || d.mode == Mode.OUT && weekend && r.unit == RepeatUnit.MONTH) {
            val except = when {
                off == Except.NONE -> Except.REST
                d.mode != Mode.ONLY -> off
                off == Except.WORKDAY -> Except.REST
                off == Except.REST || "放假" in w -> Except.WORKDAY
                else -> return null
            }
            // 工作日本来就不含节假日
            if (except == Except.HOLIDAY && r.except == Except.REST) return r
            val shift = if (!moves || !r.shiftable) Shift.SKIP else if (d.mode == Mode.LATER) Shift.LATER else Shift.EARLIER
            return r.copy(except = except, shift = shift)
        }
        if (moves || r.unit == RepeatUnit.MONTH) return null
        val named = if (weekend) Repeat.WEEKEND else {
            val span = Regex("$WK($WD)\\s*(?:到|-|~)\\s*$WK?($WD)").find(w)
            if (span == null) w.filter { it in "一二三四五六日天" }.map(::weekday).toSet()
            else weekday(span.groupValues[1][0]).let { a -> generateSequence(a) { it.plus(1) }.take(7).takeWhile { it != weekday(span.groupValues[2][0]) }.toSet() + weekday(span.groupValues[2][0]) }
        }
        if (r.unit == RepeatUnit.WEEK && r.weekdays.isEmpty()) return null
        val from = r.weekdays.ifEmpty { DayOfWeek.entries.toSet() }
        val left = if (d.mode == Mode.ONLY) from intersect named else from - named
        if (left.isEmpty() || left.size == 7) return null
        return if (r.unit == RepeatUnit.DAY && r.every == 1) r.copy(unit = RepeatUnit.WEEK, weekdays = left) else r.copy(weekdays = left)
    }

    private fun takeLimit() {
        for (m in untilWord.findAll(view)) {
            val d = dateAt(m.range.last + 1) ?: continue
            var end = d.range.last
            Regex("\\s*(?:为止|结束|截止)").matchAt(view, end + 1)?.let { end = it.range.last }
            mark(m.range.first..end, HitKind.REPEAT)
            repeat = repeat?.copy(until = d.date)
            break
        }
        if (timesLimit == null) timesLimit = (take(forDays, HitKind.REPEAT) ?: take(inTotal, HitKind.REPEAT))?.let { num(it.g(1)) }
    }

    private class DateHit(val date: LocalDate, val range: IntRange, val period: String = "")

    private fun takeDate() {
        // 取最靠左的，同位置取最长的
        val d = dateHits(view).minWithOrNull(compareBy<DateHit> { it.range.first }.thenByDescending { it.range.last }) ?: return
        date = d.date
        if (d.period.isNotEmpty()) period = d.period
        var a = d.range.first
        var b = d.range.last
        if (a > 0 && s[a - 1] in "从在于自") a--
        preposition.find(view.substring(0, a))?.let { a = it.range.first }
        val tail = dateTail.matchAt(view, b + 1)
        if (tail != null) {
            b = tail.range.last
            if (tail.g(1).isNotEmpty()) deadline = true
        }
        if (s[b] == '内' || s[a] == 'b') deadline = true
        mark(a..b, HitKind.DATE)
    }

    private fun dateAt(start: Int): DateHit? {
        val from = (start until s.length).firstOrNull { s[it] != ' ' } ?: return null
        return dateHits(view).filter { it.range.first == from }.maxByOrNull { it.range.last }
    }

    private fun dateHits(text: CharSequence): List<DateHit> = buildList {
        fun add(m: MatchResult, d: LocalDate?, p: String = "") {
            if (d != null) add(DateHit(d, m.range, p))
        }
        fullDate.findAll(text).forEach { m -> add(m, day(m.g(1).toInt(), m.g(2).toInt(), m.g(3).toInt())) }
        monthDay.findAll(text).forEach { m ->
            val month = num(m.g(2)) ?: return@forEach
            val dom = num(m.g(3)) ?: return@forEach
            add(m, when (m.g(1)) { "今年" -> day(today.year, month, dom); "明年" -> day(today.year + 1, month, dom); else -> upcoming(month, dom) })
        }
        slashDate.findAll(text).forEach { m -> add(m, upcoming(m.g(1).toInt(), m.g(2).toInt())) }
        relativeDay.findAll(text).forEach { m ->
            val v = m.value
            val days = when {
                v.startsWith("大后") -> 3L
                v.startsWith("后") -> 2L
                v.startsWith("明") || v.startsWith("tom") -> 1L
                else -> 0L
            }
            val p = when {
                v.endsWith("晚") || v.endsWith("夜") || v == "tonight" -> "晚上"
                v.endsWith("早") -> "早上"
                else -> ""
            }
            add(m, today.plusDays(days), p)
        }
        daysLater.findAll(text).forEach { m ->
            val u = m.g(3)
            val half = m.g(1).isNotEmpty()
            val n = if (half) 0 else num(m.g(2)) ?: return@forEach
            add(m, when {
                half && u == "年" -> today.plusMonths(6)
                half -> today.plusDays(15).takeIf { u.endsWith("月") }
                u == "天" || u == "日" -> today.plusDays(n.toLong())
                u.endsWith("月") -> today.plusMonths(n.toLong())
                u == "年" -> today.plusYears(n.toLong())
                else -> today.plusWeeks(n.toLong())
            })
        }
        within.findAll(text).forEach { m ->
            val n = num(m.g(1)) ?: return@forEach
            add(m, when (m.g(2).last()) { '天', '日' -> today.plusDays(n.toLong()); '月' -> today.plusMonths(n.toLong()); else -> today.plusWeeks(n.toLong()) })
        }
        thisWithin.findAll(text).forEach { m -> add(m, if (m.g(1) == "月") YearMonth.from(today).atEndOfMonth() else next(DayOfWeek.SUNDAY)) }
        dotDate.findAll(text).forEach { m -> add(m, upcoming(m.g(1).toInt(), m.g(2).toInt())) }
        weekDay.findAll(text).forEach { m ->
            val c = m.g(2)[0]
            val dow = if (c == '末') DayOfWeek.SATURDAY else weekday(c)
            val monday = today.minusDays(today.dayOfWeek.ordinal.toLong())
            add(m, when (m.g(1)) {
                "下下" -> monday.plusWeeks(2).plusDays(dow.ordinal.toLong())
                "下" -> monday.plusWeeks(1).plusDays(dow.ordinal.toLong())
                else -> if (c == '末' && today.dayOfWeek == DayOfWeek.SUNDAY) today else next(dow)
            })
        }
        nextWeek.findAll(text).forEach { m -> add(m, today.minusDays(today.dayOfWeek.ordinal.toLong()).plusWeeks(if (m.value.startsWith("下下")) 2 else 1)) }
        monthPart.findAll(text).forEach { m ->
            val shift = if (m.g(1) == "下") 1L else 0L
            val month = YearMonth.from(today).plusMonths(shift)
            add(m, when (m.g(2)) {
                "底", "末" -> month.atEndOfMonth()
                "初" -> month.atDay(1).let { if (it < today) it.plusMonths(1) else it }
                else -> month.atDay(15).let { if (it < today) it.plusMonths(1) else it }
            })
        }
        monthOffsetDay.findAll(text).forEach { m ->
            val month = YearMonth.from(today).plusMonths(if (m.g(1) == "下") 1 else 0)
            add(m, num(m.g(2))?.let { day(month.year, month.monthValue, it) })
        }
        nextMonth.findAll(text).forEach { m -> add(m, YearMonth.from(today).plusMonths(1).atDay(1)) }
        yearEnd.findAll(text).forEach { m -> add(m, upcoming(12, 31)) }
        dayOfMonth.findAll(text).forEach { m ->
            val d = num(m.g(1))?.takeIf { it in 1..31 } ?: return@forEach
            add(m, (0L..12L).firstNotNullOfOrNull { k ->
                val month = YearMonth.from(today).plusMonths(k)
                day(month.year, month.monthValue, d)?.takeIf { it >= today }
            })
        }
        holiday.findAll(text).forEach { m -> add(m, Holidays.next(m.g(1), today)) }
        englishDate.findAll(text).forEach { m ->
            val dow = englishDay(m.g(2))
            add(m, if (m.g(1).isEmpty()) next(dow) else today.minusDays(today.dayOfWeek.ordinal.toLong()).plusWeeks(1).plusDays(dow.ordinal.toLong()))
        }
    }

    private fun takeDuration() {
        val m = tomatoes.find(view)?.also { minutes = num(it.g(1))?.times(25) }
            ?: duration.find(view)?.also { minutes = spanMinutes(it.g(1)) } ?: return
        val n = minutes
        if (n == null || n !in 1..12 * 60) minutes = null else mark(m.range, HitKind.DURATION)
    }

    private fun takeTime() {
        if (time != null) return
        shortRange.find(view)?.let { m ->
            val a = num(m.g(2)) ?: return@let
            val b = num(m.g(3)) ?: return@let
            val half = if (m.g(4) == "半") 30 else num(m.g(4).removeSuffix("分")) ?: 0
            if (setRange(Spec(m.g(1), a, 0, false), Spec("", b, half, false), m.range)) return
        }
        val first = specs().firstOrNull()
        if (first == null) {
            bareTime()
            return
        }
        val (spec, range) = first
        val sep = rangeSep.matchAt(view, range.last + 1)
        if (sep != null) {
            val second = specs(strict = false).firstOrNull { it.second.first == sep.range.last + 1 }
            if (second != null && setRange(spec, second.first, range.first..second.second.last)) return
        }
        pending = spec
        if (spec.period.isEmpty() && !spec.literal && period.isEmpty()) laterPeriod()
        val tail = timeTail.matchAt(view, range.last + 1)
        if (tail != null) deadline = true
        val about = tail ?: aboutThen.matchAt(view, range.last + 1)
        mark(withPrefix(range.first..(about?.range?.last ?: range.last)), HitKind.TIME)
        if (tail == null) moreTimes(about?.range?.last ?: range.last, listedBy) { specs(strict = false) }
    }

    /** 紧跟在后面的其他时间。 */
    protected fun moreTimes(from: Int, separator: Regex, specs: () -> List<Pair<Spec, IntRange>>) {
        var end = from
        while (more.size < MAX_TIMES - 1) {
            val sep = separator.matchAt(view, end + 1) ?: return
            val next = specs().filter { it.second.first == sep.range.last + 1 }.maxByOrNull { it.second.last } ?: return
            // 只隔一个空格时，两个都得是 8:00 这样的写法
            if (sep.value.isBlank() && !(next.first.colon && pending?.colon == true)) return
            val first = more.lastOrNull() ?: pending
            more += next.first.let { if (it.period.isEmpty() && !it.literal && it.hour != 12 && first != null) Spec(first.period, it.hour, it.minute, false, it.colon) else it }
            mark(end + 1..next.second.last, HitKind.TIME)
            end = next.second.last
        }
    }

    /** “8 点出门，明天早上”：时段写在日期后面。 */
    private fun laterPeriod() {
        val m = bare.findAll(view).firstOrNull { x -> hits.any { it.range.last == x.range.first - 1 && it.kind == HitKind.DATE } } ?: return
        period = m.g(1)
        mark(m.range, HitKind.TIME)
    }

    /** 原文里的时刻，上下午待标题确定后再判断。 */
    protected class Spec(val period: String, val hour: Int, val minute: Int, val literal: Boolean, val colon: Boolean = false)

    protected var pending: Spec? = null
    protected var pendingEnd: Spec? = null
    private val more = mutableListOf<Spec>()
    private var also: List<LocalDateTime> = emptyList()

    private fun withPrefix(r: IntRange) = if (r.first > 0 && s[r.first - 1] in "从在于") r.first - 1..r.last else r

    protected fun setRange(a: Spec, b: Spec, r: IntRange): Boolean {
        if (a.hour > 24 || b.hour > 24) return false
        // 课程表里的 8:00-9:40 固定为早上
        pending = if (a.colon && a.hour >= 6) Spec(a.period, a.hour, a.minute, true) else a
        pendingEnd = b
        mark(withPrefix(r), HitKind.TIME)
        return true
    }

    private fun specs(strict: Boolean = true): List<Pair<Spec, IntRange>> = buildList {
        for (m in clock.findAll(view)) {
            val h = m.g(2).toInt()
            val min = m.g(3).toInt()
            if (h > 24 || min > 59 || h == 24 && min > 0) continue
            val p = m.g(1).ifEmpty { when (m.g(4)) { "pm" -> "下午"; "am" -> "上午"; else -> "" } }
            add(Spec(p, h, min, m.g(2).length == 2, colon = true) to m.range)
        }
        for (m in spacedClock.findAll(view)) {
            val h = m.g(2).toInt().takeIf { it in 1..23 } ?: continue
            if (m.g(1).isEmpty() && m.g(4).isEmpty()) continue
            add(Spec(m.g(1), h, m.g(3).toInt(), m.g(2).length == 2, colon = true) to (m.range.first..m.groups[3]!!.range.last))
        }
        for (m in amPm.findAll(view)) {
            val h = m.g(1).toInt().takeIf { it in 1..12 } ?: continue
            val pm = m.g(2) == "pm"
            add(Spec("", if (pm) h % 12 + 12 else h % 12, 0, true) to m.range)
        }
        for (m in shortOf.findAll(view)) {
            val h = num(m.g(3).ifEmpty { m.g(4) })?.takeIf { it in 1..24 } ?: continue
            val less = m.g(2).ifEmpty { m.g(5) }.let { if (it == "一刻") 15 else num(it) }?.takeIf { it in 1..59 } ?: continue
            add(Spec(m.g(1), if (h == 1) 12 else h - 1, 60 - less, h > 13) to m.range)
        }
        for (m in pastHour.findAll(view)) {
            val h = num(m.g(2))?.takeIf { it <= 24 } ?: continue
            add(Spec(m.g(1), h, num(m.g(3))?.takeIf { it in 1..59 } ?: continue, h > 12) to m.range)
        }
        for (m in atNine.findAll(view)) add(Spec("", m.g(1).toInt().takeIf { it in 1..23 } ?: continue, 0, false) to m.range)
        for (m in earlyEight.findAll(view)) add(Spec(if (m.g(1) == "早") "早上" else "晚上", num(m.g(2)) ?: continue, 0, false) to m.range)
        for (m in oclock.findAll(view)) {
            val h = num(m.g(2))?.takeIf { it <= 24 } ?: if (m.g(2) == "零") 0 else continue
            val x = m.g(3)
            val min = when {
                x.isEmpty() || x == "整" || x == "钟" -> 0
                x == "半" -> 30
                x == "一刻" -> 15
                x == "三刻" -> 45
                else -> num(x.removeSuffix("分"))?.takeIf { it < 60 } ?: continue
            }
            if (!strict || isClock(m)) add(Spec(m.g(1), h, min, h == 0 || h > 12 || m.g(2).startsWith("0")) to m.range)
        }
    }.sortedWith(compareBy<Pair<Spec, IntRange>> { it.second.first }.thenByDescending { it.second.last })

    /** “学一点”“讲两点意见”不是时间：只有中文数字且无上下午和分钟时，前面必须紧跟日期或重复。 */
    private fun isClock(m: MatchResult): Boolean {
        if (m.g(1).isNotEmpty() || m.g(3).isNotEmpty()) return true
        if (askNext.matchAt(view, m.range.last + 1) != null || m.value == "零点") return true
        // “买 3 点水果”“写 2 点建议”
        if (m.g(2)[0].isDigit()) return amount.find(view.substring(0, m.range.first)) == null || view.getOrElse(m.range.last + 1) { ' ' } !in '\u4e00'..'\u9fff'
        if (m.value.endsWith("时")) return false
        var i = m.range.first - 1
        while (i >= 0 && s[i] in " ,") i--
        // “十点睡觉”在开头，且不是“五点建议”
        if ((i < 0 || i < m.range.first - 1) && (num(m.g(2)) ?: 0) >= 4 && listed.matchAt(view, m.range.last + 1) == null) return true
        return i >= 0 && s[i] == TAKEN && hits.any { i in it.range && (it.kind == HitKind.DATE || it.kind == HitKind.REPEAT) }
    }

    /** 只有“晚上”“睡前”这类时段。 */
    private fun bareTime() {
        val m = bare.findAll(view).firstOrNull { x ->
            val before = x.range.first - 1
            before < 0 || s[before] == TAKEN || s[before] in " ,"
        }
        if (m != null) {
            period = m.g(1)
            mark(m.range, HitKind.TIME)
        }
        timeFromPeriod()
    }

    /** 只知道时段时取一个常用的钟点。 */
    protected fun timeFromPeriod() {
        if (period.isEmpty()) return
        val bed = sleep?.bed
        val at = when (period) {
            "睡前", "临睡前" -> bed?.let { minuteTime(it - 30) } ?: LocalTime.of(22, 30)
            "起床后", "起床" -> sleep?.wake?.let { minuteTime(it + 10) } ?: LocalTime.of(7, 30)
            "凌晨" -> LocalTime.of(1, 0)
            "清晨", "大清早" -> LocalTime.of(7, 0)
            "早上", "早晨", "早", "大早上", "一大早" -> LocalTime.of(8, 0)
            "上午" -> LocalTime.of(9, 0)
            "中午", "正午" -> LocalTime.of(12, 0)
            "午饭后" -> LocalTime.of(13, 0)
            "下午", "午后" -> LocalTime.of(15, 0)
            "傍晚" -> LocalTime.of(18, 0)
            "晚饭后" -> LocalTime.of(19, 0)
            "深夜" -> LocalTime.of(23, 0)
            else -> LocalTime.of(20, 0)
        }
        // 今晚八点已过时取下一个整半点
        val soon = now.plusMinutes(45)
        time = if (date == today && at <= now.toLocalTime() && repeat == null && soon.toLocalDate() == today) LocalTime.of(soon.hour, if (soon.minute < 30) 0 else 30) else at
    }

    private fun minuteTime(m: Int): LocalTime = Math.floorMod(m, 1440).let { LocalTime.of(it / 60, it % 60) }

    /** 标题确定后按“睡觉”“早饭”等词判断上下午，再补日期。 */
    private fun settle(title: String) {
        pending?.let { p ->
            val start = resolve(p, title)
            time = start.time
            pendingEnd?.let { e ->
                val inherited = if (e.period.isEmpty() && p.period.isNotEmpty() && !e.literal) Spec(p.period, e.hour, e.minute, false) else e
                var end = if (inherited.period.isEmpty()) LocalTime.of(e.hour % 24, e.minute).minuteOfDay else resolve(inherited, title).time.minuteOfDay
                val from = start.time.minuteOfDay
                if (end <= from && end + 720 > from && e.hour <= 12 && !e.literal) end += 720
                if (end <= from) end += 1440
                val rule = repeat
                if (rule != null && rule.intraday) repeat = rule.copy(from = start.time, to = minuteTime(end))
                else if (minutes == null) minutes = (end - from).takeIf { it in 1..720 }
            }
            if (start.dayShift > 0 && repeat == null) date = (date ?: today).plusDays(start.dayShift.toLong())
        }
        val t = time
        val rule = repeat
        if (t != null && rule?.intraday != true) also = more.map { resolve(it, title) }.mapNotNull { c ->
            val passed = date == null && c.time <= now.toLocalTime()
            val from = (date ?: today).plusDays(if (passed) 1 else 0)
            val on = if (rule == null) from.plusDays(c.dayShift.toLong()) else rule.anchoredTo(from).firstOnOrAfter(from)
            on.atTime(c.time).takeIf { c.time != t }
        }.distinct()
        if (rule != null) {
            val limit = rule.until
            var from = date ?: today
            if (date == null && t != null && !rule.intraday && t <= now.toLocalTime()) from = from.plusDays(1)
            var first = rule.anchoredTo(from).firstOnOrAfter(from)
            if (rule.intraday) {
                val startAt = if (pending != null && pendingEnd == null && t != null) t else rule.from
                val r = if (startAt == rule.from) rule else rule.copy(from = startAt)
                var at = first.atTime(startAt)
                while (at <= now) at = r.next(at) ?: break
                first = at.toLocalDate()
                time = at.toLocalTime()
                repeat = r
            }
            date = first
            var r = repeat!!.anchoredTo(if (rule.intraday) first else from)
            timesLimit?.let { n -> r = r.limitedTo(n, first) }
            if (limit != null && limit < first) r = r.copy(until = null)
            repeat = r
        } else if (date == null && t != null) {
            // 只有时间：未到为今天，已过为明天
            date = if (t > now.toLocalTime()) today else today.plusDays(1)
        }
    }

    private fun resolve(p: Spec, title: String): Clock {
        val per = p.period.ifEmpty { period }
        val h = p.hour
        fun at(hour: Int, shift: Int = 0) = Clock(LocalTime.of(hour % 24, p.minute), shift + hour / 24)
        if (p.literal && (p.period.isEmpty() || h > 12)) {
            // 22:30、07:05 按 24 小时制，“今晚 9:00”仍是晚上
            return if (h in 1..11 && per == "晚上" && period.isNotEmpty()) at(h + 12) else at(h)
        }
        return when (per) {
            "下午", "午后", "傍晚" -> at(if (h < 12) h + 12 else h)
            "晚上", "夜里", "夜晚", "半夜", "深夜", "午夜", "晚" -> when (h) {
                in 5..11 -> at(h + 12)
                12 -> at(24)
                in 0..4 -> at(h, 1)
                else -> at(h)
            }
            "中午", "正午" -> at(if (h in 1..3) h + 12 else h)
            "凌晨" -> at(if (h == 12) 0 else h)
            "" -> when {
                h == 0 || h > 12 -> at(h)
                h in 4..11 && nightWords.containsMatchIn(title) -> at(h + 12)
                h == 12 && sleepWords.containsMatchIn(title) -> at(24)
                morningWords.containsMatchIn(title) -> at(h)
                repeat == null && (date == null || date == today) -> {
                    val same = LocalTime.of(h, p.minute)
                    val later = LocalTime.of((h + 12) % 24, p.minute)
                    when {
                        same > now.toLocalTime() && !(h < 6 && date == null) -> Clock(same)
                        h < 12 && later > now.toLocalTime() -> Clock(later)
                        else -> Clock(if (h < 6) later else same)
                    }
                }
                h < 6 -> at(h + 12)
                else -> at(h)
            }
            else -> at(h)
        }
    }

    /** 从标记到句尾的内容，跳过已识别的部分。 */
    private fun tail(re: Regex, kind: HitKind): String {
        val m = re.find(view) ?: return ""
        val body = m.groups[1]!!.range
        val text = buildString { var last = -1; for (i in body) if (s[i] != TAKEN) { add(i, last); last = i } }.replace(spaces, " ").trim(' ', ',', '，', '。', ';', '；')
        if (text.isEmpty()) return ""
        // 中间可能夹着时间，分段标记避免覆盖
        var a = -1
        for (i in m.range.first..m.range.last + 1) {
            val free = i <= m.range.last && s[i] != TAKEN
            if (free && a < 0) a = i
            if (!free && a >= 0) {
                if ((a until i).any { !raw[it].isWhitespace() }) mark(a until i, kind)
                a = -1
            }
        }
        return text
    }

    private fun title(): String {
        val out = StringBuilder()
        var i = 0
        while (i < s.length) {
            if (s[i] != TAKEN) {
                out.add(i, i - 1)
                i++
                continue
            }
            while (i < s.length && s[i] == TAKEN) i++
            // 中文之间不留空格
            val left = out.lastOrNull()
            val right = raw.getOrNull(i)
            out.append(if (left != null && right != null && cjk(left) && cjk(right)) "" else " ")
        }
        return clean(out.toString().replace(spaces, " ").trim())
    }

    /** 去掉首尾的标点和“记得”“提醒我”。 */
    protected open fun clean(plain: String): String {
        var t = plain
        var asked = false
        fun cut(re: Regex) = re.find(normal(t))?.also { t = t.removeRange(it.range) }
        if (hits.isEmpty()) {
            cut(edgeEnd)
            cut(edgeStart)
            return unwrap(t.ifEmpty { plain })
        }
        // “帮我设一个……的提醒”只留中间
        wrapped.matchEntire(normal(t))?.let { m -> t = t.substring((m.groups[1]!!.takeIf { it.value.isNotBlank() } ?: m.groups[2]!!).range) }
        while (t.isNotEmpty()) {
            val before = t
            cut(edgeEnd)
            cut(edgeStart)
            if (cut(asking) != null) asked = true
            cut(filler)
            if (repeat != null) cut(always)
            if (duty.containsMatchIn(normal(t))) {
                t = t.drop(1).removeSuffix("了")
                asked = true
            }
            if (asked) cut(particle)
            if (t == before) break
        }
        if (t.isNotEmpty() && t.any { it.isLetterOrDigit() } || t.length > 2) return unwrap(t)
        // 只说了“提醒我”，没说什么事
        return if (plain.any { it.isLetterOrDigit() }) Txt.FIELD_ALERTS() else ""
    }

    private fun unwrap(t: String): String {
        return if (t.length > 2 && t.first() == '「' && t.indexOf('」') == t.lastIndex || hits.isNotEmpty() && t.length > 2 && t.first() in "“\"" && t.indexOfAny(charArrayOf('”', '"'), 1) == t.lastIndex) t.substring(1, t.lastIndex) else t
    }

    private fun cjk(c: Char) = c in '\u4e00'..'\u9fff' || c in '\u3040'..'\u30ff'

    protected fun next(dow: DayOfWeek) = today.plusDays(Math.floorMod(dow.ordinal - today.dayOfWeek.ordinal, 7).toLong())

    protected fun day(y: Int, m: Int, d: Int): LocalDate? = try {
        LocalDate.of(y, m, d)
    } catch (_: DateTimeException) {
        null
    }

    /** 未写年份时，已过的日期算明年。 */
    protected fun upcoming(m: Int, d: Int): LocalDate? = (0..4).firstNotNullOfOrNull { y -> day(today.year + y, m, d)?.takeIf { it >= today } }

    companion object {
        private val spaces = Regex("\\s+")

        /** “提醒我”“叫我一声”。后面是别人时不算，如“提醒我妈”。 */
        private const val ASK = "(?:(?:给|跟)我)?(?:提醒|通知|告诉|提示|叫醒|叫|喊|催)(?:一下|一声|下)?\\s*我(?!妈|爸|哥|姐|弟|妹|爷|奶|姥|外公|外婆|儿子|女儿|闺女|孩子|娃|老婆|老公|媳妇|对象|男朋友|女朋友|朋友|老板|老师|同事|同学|室友|家|们|的(?!时候))(?:\\s*(?:一下|一声))?"
        /** “提醒我”前面常见的话。 */
        private const val LEAD = "[你您就都要再请得]|的?时候|记得|麻烦|帮忙|以后|之后|一到|到点了?|到时候?|到时间了?|准时|按时|及时|务必|一定|响铃|弹窗|(?:给我)?(?:设置?|定|建|发|来|弹|加)(?:一?个|一[条项])?(?:提醒|通知|消息|闹钟|闹铃)"
        private const val NUM = "零一二两三四五六七八九十"
        private const val DIGIT = "[\\d零一二两三四五六七八九十百]"
        private const val UNIT = "(?:点|时(?![间候代])|分(?![享别析组类])|刻(?!意)|号|日|月|年|周|星期|礼拜|天|个?半?个?(?:小时|钟头)|个(?:月|星期|礼拜)|h(?![a-z])|min)"

        /** 这些位置的空格不影响意思：“5 点 30”“提醒 我”“每 周 一”。 */
        private val looseSpaces = listOf(
            Regex("(?<=$DIGIT) +(?=$UNIT)|(?<=\\d) +(?=: *[0-5]\\d(?!\\d))|(?<=\\d:|\\d :) +(?=[0-5]\\d(?!\\d))|(?<=半|个) +(?=个?(?:小时|钟头))"),
            Regex("(?<=$DIGIT[点时]) +(?=(?:半(?!个|小时|天|年)|整|[一三]刻|(?:[0-5]\\d|零[一二三四五六七八九]|[二三四五]?十[一二三四五六七八九]?)(?:分(?!钟)|(?!\\d| *(?:$COUNTED|分|小时|h|min)))))"),
            Regex("(?<=提醒|通知|告诉|叫|喊|催) +(?=我)|(?<=每) +(?=[\\d天日周星礼个月年隔一二两三四五六七八九十])|(?<=周|星期|礼拜) +(?=[一二三四五六日天末1-7](?![起直定下些个共般边]))|(?<=[下这本]) +(?=个?(?:周|星期|礼拜|月))|(?<=月) +(?=$DIGIT{1,3} *[号日])|(?<=年) +(?=$DIGIT{1,2} *月)|(?<=\\d[号日]) +(?=[、,和及] *\\d)|(?<=\\d[号日] ?[、,和及]) +(?=\\d)|(?<=月的) +(?=\\d)|(?<=[早晚]) +(?=上 ?[$NUM\\d])|(?<=[上中下]) +(?=午 ?[$NUM\\d])|(?<=小时|钟头) +(?=$DIGIT{1,3} *分)"),
            Regex("(?<=分钟|小时|钟头|天|周|月|星期) +(?=(?:以|之)?[后前](?![\\u4e00-\\u9fff]*端))"),
            Regex("$WK[一二三四五六日天1-7](?: +[一二三四五六日天1-7](?=$| |[早上中下晚凌每]))+"),
        )
        private val weekdayDigits = Regex("(?<=周|星期|礼拜)[1-7](?:(?:[、,和到-]|到周|-周)?[1-7])*(?![\\d:./点时个天次回遍分号月日年%小节场h])")
        private val dottedClock = Regex("(?:$PERIOD)\\d{1,2}\\.(?=[0-5]\\d(?!\\d))")

        /** “周3”写成“周三”，“下午5.30”写成“下午5:30”，长度不变。 */
        private fun numerals(x: String): String = x
            .replace(weekdayDigits) { m -> m.value.map { c -> if (c in '1'..'7') "一二三四五六日"[c - '1'] else c }.joinToString("") }
            .replace(dottedClock) { m -> m.value.dropLast(1) + ":" }

        val link = Regex("(?:https?://|www\\.)\\S+|\\S+@\\S+\\.\\w+")
        val quoted = Regex("「[^」]*」|『[^』]*』|《[^》]*》|“[^”]*”|\"[^\"]*\"")
        private val version = Regex("(?i)(?<![\\w.])(?!\\d{4}\\.\\d{1,2}\\.\\d{1,2}(?!\\d))(?!(?<![^\\s])(?:1[0-2]|[1-9])\\.(?:[12]\\d|3[01])(?![\\d.]))v?\\d+\\.\\d+(?:\\.\\d+)*(?![\\d.]|\\s*个?(?:小时|h\\b|钟头))|(?<=第)$N(?=[章节课页讲集部期题回])")

        private val tag = Regex("#([^\\s#!,，。;；\uE000\uE001]+)")
        private val priority = Regex("!(高|中|低)(?:优先级?)?|!{2,3}(?=\\s|$)")
        private val urgent = Regex("(?<![^\\s\\[(【（])(?:紧急|重要|加急)(?=[\\s\\])】）:,]|$)")
        private val must = Regex("!?(?<![\\u4e00-\\u9fff])(?:今[天日]|当天)?必做(?![\\u4e00-\\u9fff])")
        private val note = Regex("(?:^|[\\s,;；。\uE000])(?:备注|附注)[ :]\\s*(.+)$")
        private val step = Regex("(?:^|[\\s,;；。\uE000])(?:第一步(?:是|先)?[ :]?|(?<=[,;；。])\\s*先(?=[\\u4e00-\\u9fff]))\\s*(.+)$")

        private const val SPAN = "(?:半个?(?:小时|钟头)|半天|一刻钟|三刻钟|(?:$N|\\d+\\.\\d+)\\s*(?:$HALF_UNIT(?:$N\\s*分钟?)?|分钟|分|天|周|个?星期|h|min))"
        private const val LENGTH = "(?:半个?(?:小时|钟头)|一刻钟|三刻钟|(?:$N|\\d+\\.\\d+)\\s*(?:$HALF_UNIT(?:$N\\s*分钟?)?|分钟|h|min))"
        private val spanRe = Regex(SPAN)
        private val ahead = Regex("提前\\s*(?:$SPAN|一晚)(?:\\s*[和、,及跟与]\\s*(?:提前)?\\s*$SPAN)*\\s*(?:提醒|通知|叫|告诉|喊)(?:一下|一声)?我?|提前\\s*$SPAN(?=$|[\\s,;；。\uE000])")
        private val before = Regex("(?:$SPAN[和、,及跟与]?)*(?:$SPAN\\s*(?:以|之)?前|(?:前一天|前一晚|头天)(?:晚上?)?)(?:[和、,及跟与]\\s*(?:提前)?$SPAN(?:(?:以|之)?前)?)*\\s*(?:提醒|通知|叫)(?:一下|一声)?我?")
        private val eve = Regex("(?<!提)前一天|前一晚|提前一晚|头天")
        private val noAlert = Regex("(?:不用|不要|无需|不必|不需要|别)\\s*(?:提前)?\\s*(?:提醒|通知)我?|(?:不用|不要|无需|不必|不需要|别|不)\\s*提前(?=$|[\\s,，;；。\uE000])")
        /** “等会儿提醒我”：没有说多久，按半小时算。 */
        private const val SOON = 30L
        private val soon = Regex("(?:(?:等|待|过)(?:一?会儿?|一下)|一会儿?)(?:$AFTER)?\\s*(?=$ASK)|(?<=提醒我|通知我|叫我|喊我)\\s*(?:(?:等|待|过)一?会儿?|一会儿?)(?:$AFTER)?")
        private val relative = Regex("(?:再?过\\s*)?($LENGTH)\\s*(?:$AFTER|(?:以|之)?内)|再?过\\s*($LENGTH)")

        private val workday = Regex("(?:每个?|每逢)(?:法定)?(?:工作日|上班日)(?![志程常报]|记(?![得着住]))|(?<![个天\\d$N])(?:法定)?工作日(?![内后前志程常报]|记(?![得着住]))(?:每天)?")
        private val restDay = Regex("(?:每个?|每逢)(?:法定)?(?:休息日|非工作日)|(?<![\\u4e00-\\u9fff])(?:法定)?(?:休息日|非工作日)(?![内后前的安表程])(?:每天)?")

        private val repeating = Regex("每|天天|隔[一两天日周]|工作日|休息日|连续|坚持|(?:周|星期)$WD(?:$WD|、|到)|\\b(?:every|daily|weekly|monthly)\\b")
        private const val KIND = "(?:法定)?(?:周末|双休日?|节假日|假日|假期|节日|放假|(?:休息日|非工作日|工作日|上班日)(?![志程常报]|记(?![得着住])))"
        private const val WHAT = "($KIND(?:[、和及或跟与]+$KIND)*|$WK$WD(?:\\s*(?:到|-|~)\\s*$WK?$WD|(?:[、和及或跟与]$WK?$WD)*))"
        private const val STOP = "(?=$|[\\s,;。每都\uE000])"
        private val shifted = Regex("(?<![每个到下这本逢])(?:(?:如果|要是)?(?:遇到?|碰到?|碰上|赶上|逢|是))?\\s*$WHAT(?:的话|时)?\\s*,?\\s*(?:就|则|自动|往后|向后|往前|向前|要)*(顺延|延后|推迟|后延|提前(?!\\s*(?:$N\\s*(?:个|小时|钟|分|天|周|星期|晚|刻|h|min)|半|提醒|通知|叫)))(?:(?:到|至)?(?:(?:下|上|前|后)一?个?|最近的?)?(?:工作日|休息日|$WK$WD))?")
        private val onlyOn = Regex("(?:只在|仅在|仅限于?|只限|只有)\\s*$WHAT(?:的时候|时|才)?")
        private val leaveOut = Regex("(?:(?<![扫清删解])除[了开]?|不含|不包括|不包含|排除|跳过|避开|去掉)\\s*$WHAT\\s*(?:以外|之外|外)?(?:的?(?:日子|时候))?都?")
        private val englishOut = Regex("\\b(?:except|skip(?:ping)?|excluding|but\\s+not)\\s+(?:on\\s+)?(weekends?|holidays?|weekdays?|workdays?)\\b")
        private val englishOnly = Regex("\\bonly\\s+(?:on\\s+)?(weekends?|weekdays?|workdays?)\\b")
        private val leftOut = Regex("(?<![每个到下这本])(?:遇到?|碰到?|碰上|赶上)?$WHAT(?:的话|就|都)*(?:除外|(?:以外|之外)|(?:不算|不用做?|不做|不去|不上|不用提醒|不提醒|跳过|休息|暂停)$STOP)")
        private val weekend = Regex("每个?(?:周末|双休日)|(?:每个?)?$WK[六](?:和|、)?$WK?[日天](?=每|都)|每个?$WK[六][、和]?$WK?[日天]")
        private val dayRange = Regex("(每个?|下下个?|下个?|这个?|本)?$WK($WD)\\s*(?:到|-|~)\\s*$WK?($WD)(?!$COUNTERS)\\s*(每天|天天|都)?")
        private val compactDays = Regex("(?<![每隔的下这本])(?:周|星期)(?:$WD{2,7}|[一二三四五六](?:、$WD)+)(?!$COUNTERS)")
        private val someDays = Regex("(?<!每|每个)(下下|下|这|本)?个?$WK$WD(?:[、,和及跟与]$WK$WD)+")
        private val timesAWeek = Regex("(?:每|一)个?$WK\\s*($N)\\s*[次回遍]")
        private val weekly = Regex("(?:每隔?\\s*(?:($N)\\s*)?个?$WK|隔一?个?$WK)(?:的?$WK?($WDS)(?!$COUNTERS))?")
        private val monthlyNth = Regex("每隔?\\s*(?:($N)\\s*个)?个?月的?(?:第($N)个?|最后一?个?)$WK($WD)")
        private const val DOM = "(?:最后一天|$N\\s*[日号]?)"
        private val monthly = Regex("每隔?\\s*(?:($N)\\s*个)?个?月(?:的?(月?[底末初]|$DOM(?:[、,和及]$DOM)*(?<=[日号天])))?(?!\\s*$N?\\s*[次回遍])")
        private val timesAMonth = Regex("(?:每|一)个?月\\s*($N)\\s*[次回遍]")
        private val quarterly = Regex("每个?(?:季度|季|半年)")
        private val yearly = Regex("每隔?\\s*($N)?\\s*年|每逢(?=生日|春节|中秋|端午|国庆)")
        private val hourly = Regex("每隔?\\s*(?:(半|$N|\\d+\\.\\d+)?\\s*($HALF_UNIT)|($N)\\s*分钟?)")
        private val everySo = Regex("每?隔?\\s*($N)\\s*(天|日|个?月|年|个?$WK)\\s*[一1]\\s*[次回遍]")
        private val everyOtherDay = Regex("每?隔[天日]|每?隔一[天日]")
        private val everyNDays = Regex("(?:每(隔)?|隔)\\s*($N)\\s*[天日]")
        private val daily = Regex("每[天日]|天天|每一天|每[早晚](?![上晨])|每(?=晚上|早上|早晨)|nightly")
        private val english = Regex("\\b(?:every\\s+(?:(\\d{1,2}|other)\\s+)?(weekdays?|weekends?|days?|weeks?|months?|years?|hours?|mon|tue|wed|thu|fri|sat|sun)(?:day|sday|nesday|rsday|urday)?|daily|weekly|monthly|yearly)\\b")
        private val once = Regex("\\s*[一1]\\s*[次回遍]")
        private val forDays = Regex("(?:连续|坚持|持续|接下来|未来|今后)\\s*($N)\\s*天(?:每天)?")
        private val inTotal = Regex("(?:一?共|总共|重复)\\s*($N)\\s*[次回遍天]")
        private val untilWord = Regex("(?:一?直到|截止到?|截至|到)\\s*")

        private val fullDate = Regex("(\\d{4})(?:年|[-/.])(\\d{1,2})(?:月|[-/.])(\\d{1,2})(?!\\d)[日号]?")
        private val monthDay = Regex("(今年|明年)?(?<![\\d年])($N)月($N)(?!\\d)(?:[日号]|(?![天周个月份人]))")
        private val slashDate = Regex("(?<![\\d./-])(\\d{1,2})/(\\d{1,2})(?![\\d./%])(?![杯个份碗勺])")
        private val relativeDay = Regex("大后[天日]|后[天日晚]|[明今](?:[天日](?!天)|晚(?!上)|早(?![上晨])|夜)|[明今](?=晚上|早上|早晨)|\\b(?:today|tonight|tomorrow)\\b")
        private val daysLater = Regex("(?:再?过)?(?:(半)个?|($N)\\s*)(天|日|$WK|个$WK|个?月|年)\\s*$AFTER")
        private val within = Regex("($N)\\s*(天|日|个?$WK|个?月)(?:以|之)?内")
        private val thisWithin = Regex("(?:这|本)个?(周|月)(?:以|之)?内")
        private val dotDate = Regex("^\\s*(1[0-2]|[1-9])\\.([12]\\d|3[01])(?![\\d.]|\\s*(?:个|小时|[倍米元寸版分折万亿公斤升度%kmg]))")
        private val weekDay = Regex("(下下|下|这|本)?个?$WK([一二三四五六日天末])(?!$COUNTERS)")
        private val nextWeek = Regex("(?:下下|下)个?$WK(?![一二三四五六日天末])")
        private val monthPart = Regex("(?<![\\d$N])(这|本|下)?个?月([底末初中])(?![考测旬])")
        private val monthOffsetDay = Regex("(这|本|下)个?月($N)(?!\\d)[日号]?")
        private val nextMonth = Regex("下个?月(?![\\d底末初中]|$N[日号])")
        private val yearEnd = Regex("年[底末](?![考奖总])")
        private val dayOfMonth = Regex("(?<![\\d月第$N])($N)(?:号(?![楼线门机桌店院馆厅位码铺床柜库仓台球选手字房车坑])|日(?![游内间志记常报程语本元]))")
        private val holiday = Regex("(${Holidays.names.joinToString("|")})(?:节|当?天)?")
        private val englishDate = Regex("\\b(next\\s+)?(mon|tue|wed|thu|fri|sat|sun)(?:day|sday|nesday|rsday|urday)?\\b")
        private val preposition = Regex("\\b(?:by|on|at|due)\\s+$")
        private val dateTail = Regex("\\s*(?:((?:之|以)?内(?![容部存心衣科饰陆政测网外])|之前|以前|前(?![端台往面辈女男任期后天进卫排夜])|截止|到期)|开始|起(?![床来飞跑草名点])|那天|当天|的(?=[\\u4e00-\\u9fff\\w]))")

        private val tomatoes = Regex("($N)个番茄钟?")
        private val duration = Regex("(?<!提前|提前\\s|早|差)(?:用时|花|时长|大概|大约|约|每次)?\\s*($LENGTH)(?!\\s*(?:$AFTER|前|内|[个人]))")
        private val clock = Regex("(?:($PERIOD)\\s*)?(?<![\\d:])(\\d{1,2}):(\\d{2})(?![\\d:])(?:\\s*(am|pm))?")

        /** “17 30 提醒我”：没有“点”，要有时段或者“提醒我”才算。 */
        private val spacedClock = Regex("(?:($PERIOD)\\s*|(?<![\\d:./-]))(\\d{1,2}) ([0-5]\\d)(?![\\d:.%/-]|\\s*(?:$COUNTED|分钟|小时|号|日|点|时|h|min))(\\s*$ASK)?")
        private val amPm = Regex("(?:(?:$PERIOD)\\s*)?(?<![\\w:])(\\d{1,2})\\s*(am|pm)\\b")
        /** 后面跟着这些字，数字就是数量而不是几分。 */
        private const val COUNTED = "(?:[钟个人件次页道篇张本章节题份组月年岁块元%只条遍杯碗瓶米千斤圈趟词单句步层名位场集度克升毫秒]|天(?!天)|周(?![一二三四五六日天末])|下(?![周个星礼月午])|公[里斤])"
        private const val MINUTE = "半|一刻|三刻|整|钟(?!头)|(?:[0-5]\\d|[零一二三四五]?十[一二三四五六七八九]?|零[一二三四五六七八九])分?(?!\\d|$COUNTED)|$N\\s*分(?!钟)"
        private val oclock = Regex("(?:($PERIOD)\\s*)?(?<!\\d)($N)(?:点(?![心赞击滴]|\\d+\\s*(?:倍|万|亿))|时(?![间代候刻尚长常段区装光]))($MINUTE)?")
        private val atNine = Regex("\\bat\\s+(\\d{1,2})(?![\\d:]|\\s*(?:am|pm))\\b")
        private val earlyEight = Regex("(早|晚)([六七八九]|十一?|[6-9]|1[01])(?=$|[\\s,的有上课开去起])")
        private val listed = Regex("[、,]|建议|意见|想法|原因|要求|理由|说明|体会|注意|心得|不足|启示|总结|问题|感想")
        private val shortRange = Regex("(?:($PERIOD)\\s*)?(?<![\\d:/月-])($N)\\s*(?:-|~|到)\\s*($N)点(?![心赞])(半|\\d{1,2}分?)?")
        private val timeTail = Regex("\\s*(?:之前|以前|前(?![端台往面辈女男任期后天进卫排夜]))")
        private val shortOf = Regex("(?:($PERIOD)\\s*)?(?:差(一刻|$N)分?钟?(?:不?到)?\\s*($N)点(?!\\d)|(?<!\\d)($N)点差(一刻|$N)分?钟?)")
        private val pastHour = Regex("(?:($PERIOD)\\s*)?(?<!\\d)($N)点过\\s*($N)分(?!钟)")
        private const val MAX_TIMES = 6
        private val listedBy = Regex("\\s*(?:、|,|和|及|与|跟|以及|还有|再)\\s*(?:在|到)?|\\s+")
        private val aboutThen = Regex("(?:\\s*(?:整(?![理个天夜套])|钟(?![表点头])))?(?:\\s*(?:左右|前后|上下|多(?![喝吃睡看])))?(?:\\s*(?:的?时候|那会儿?|那阵|时分))?")
        private val rangeSep = Regex("\\s*(?:到|-|~)\\s*")
        private val bare = Regex("(临?睡前|起床后|午饭后|晚饭后|凌晨|清晨|大清早|大早上|一大早|早上|早晨|上午|中午|正午|下午|午后|傍晚|晚上|夜里|夜晚|半夜|深夜)(?![好茶饭班])的?")
        private val nightWords = Regex("睡觉|睡|夜宵|宵夜|晚饭|晚餐|晚自习|晚课|洗澡|下班|放学|晚会|夜跑|夕食|夕飯|晩ご飯|就寝|寝る|저녁|취침|(?i)\\b(?:dinner|supper|bedtime|go to bed|sleep|cena|cenar|dormir|diner|dîner|abendessen|jantar)\\b|ужин|спать")
        private val sleepWords = Regex("睡|就寝|寝る|취침|(?i)\\b(?:bed|bedtime|sleep|dormir|schlafen)\\b|спать")
        private val morningWords = Regex("起床|早饭|早餐|早操|晨|早读|早自习|早课|上班|早会|起きる|朝食|기상|아침|(?i)\\b(?:wake|get up|breakfast|desayun\\w*|petit[- ]déjeuner|frühstück\\w*|aufstehen|café da manhã|acordar)\\b|завтрак|подъем|подъём")

        private val edgeStart = Regex("^[\\s,，、。;；:：]+")
        private val edgeEnd = Regex("[\\s,，、。;；:：]+$|(?<=\\S)\\s*(?:记得)?(?:的?时候)?(?:(?:(?:$LEAD)\\s*){0,4}$ASK|提醒(?:一下)?|叫醒)$")
        private val askNext = Regex("\\s*(?:(?:$LEAD)\\s*){0,4}$ASK\\s*")
        private val asking = Regex("^${askNext.pattern}")
        private val amount = Regex("(?:[买写列提讲说加补学]|准备|总结)\\s*$")
        private val always = Regex("^(?:(?:以后|往后|今后)(?![的再])|都(?![市江是柏灵督]))(?=[\\u4e00-\\u9fff])")
        private val particle = Regex("(?<=[\\u4e00-\\u9fff])(?:(?<![酒网贴水书茶氧冰影])吧|[哦噢喔啊呀啦呗嘛哟]|[~!])+$")
        private val filler = Regex(
            "^(?:(?:记得|记一下|记个|别忘了?|不要忘[记了]|麻烦你?|拜托你?|劳驾|帮忙|帮我|请(?=\\s|在|于|你帮)|到时候?|到点了?|到时间了?)\\s*|" +
                "提醒(?=吃饭|吃药|喝水|睡觉|起床|休息|运动|锻炼|跑步|复习|打卡|开会|下班|上课|缴费|还款|充电|站起来|[去交买带拿取关做背写看洗浇喂遛])|给我(?:发|来|弹|设|定)个?(?:提醒|通知|消息|闹钟)|" +
                "(?:设置?|定|建|新建|添加|加|创建|安排)(?:一?个|一[条项])?新?的?(?:提醒|闹钟|闹铃|任务|日程|待办|事项)(?=[\\s:,])|(?:提醒|闹钟|闹铃|任务|日程|待办)[:,]|" +
                "我(?:要|得|需要|想要?|打算|计划)|需要|得(?=[去把给交写做])|是(?=[\\u4e00-\\u9fff])(?!是?否|时候|不是)|的(?=\\s*\\S)|我(?=[有去])|有一?[个场次节](?=[\\u4e00-\\u9fff]{2})|(?:一下|一声)(?=[\\s\\u4e00-\\u9fff]))\\s*",
        )

        /** “该吃饭了”“要交作业”。 */
        private val duty = Regex("^(?:该(?![死项公]|.*的)|要(?![求点闻事领素害塞道价么不是债账钱饭强挟命]))(?=\\s*[\\u4e00-\\u9fff])")
        private val wrapped = Regex("^\\s*(?:请|麻烦)?(?:帮我|给我|我要|我想)?(?:设置?|定|建|新建|添加|加|创建|安排)(?:一?个|一[条项])(.*?)的?(提醒|闹钟|闹铃|日程|任务|待办)[。.]?\\s*$")

        private fun weekday(c: Char): DayOfWeek = DayOfWeek.of("一二三四五六日".indexOf(if (c == '天') '日' else c) + 1)
        private fun englishDay(x: String): DayOfWeek = DayOfWeek.of(listOf("mon", "tue", "wed", "thu", "fri", "sat", "sun").indexOf(x.take(3)) + 1)

        /** 时长换算成分钟，支持“一个半小时”“1小时40分钟”“1.5小时”“三天”。 */
        private fun spanMinutes(text: String): Int? {
            val x = text.replace(" ", "").replace("钟头", "小时")
            when (x) {
                "半小时", "半个小时" -> return 30
                "半天" -> return 12 * 60
                "一刻钟" -> return 15
                "三刻钟" -> return 45
            }
            val m = Regex("(\\d+\\.\\d+|$N)(.*)").matchEntire(x) ?: return null
            val unit = m.groupValues[2]
            m.groupValues[1].toDoubleOrNull()?.takeIf { '.' in m.groupValues[1] }?.let { d ->
                return if ("小时" in unit || unit == "h") (d * 60).toInt() else null
            }
            val n = QuickAdd.number(m.groupValues[1]) ?: return null
            return when {
                unit.startsWith("分") || unit == "min" -> n
                unit == "h" -> n * 60
                "小时" in unit -> n * 60 + (if ("半" in unit.substringBefore("小时")) 30 else 0) +
                    (unit.substringAfter("小时").removeSuffix("分钟").removeSuffix("分").ifEmpty { null }?.let { QuickAdd.number(it) ?: return null } ?: 0)
                unit == "天" -> n * 1440
                unit == "周" || unit.endsWith("星期") -> n * 7 * 1440
                else -> null
            }
        }

        private const val FROM = "０１２３４５６７８９：＃！，～—–－至點後週兩鐘鍾號個時開間禮從雙節國慶為續連堅順過內幾歲勞動陽聖誕親裡裏飯覺還遞這頭與來結備註優級緊總該無須應課長約給記幫請隻僅掃業補鬧設創會聲訴煩託駕準務辦項發彈條媽爺兒師闆們電學買帶關寫鍛煉運複習澆餵繳費當體醫藥錢車書標題籤飛機場議診掛鐵遊試筆論賽檢講匯訓網見貸險鬆讀單詞訂購麼嗎圖館練員組織資實驗園燈歷歸債賬剛纔曆臺灣處\u3000"
        private const val TO = "0123456789:#!,~---到点后周两钟钟号个时开间礼从双节国庆为续连坚顺过内几岁劳动阳圣诞亲里里饭觉还递这头与来结备注优级紧总该无须应课长约给记帮请只仅扫业补闹设创会声诉烦托驾准务办项发弹条妈爷儿师板们电学买带关写锻炼运复习浇喂缴费当体医药钱车书标题签飞机场议诊挂铁游试笔论赛检讲汇训网见贷险松读单词订购么吗图馆练员组织资实验园灯历归债账刚才历台湾处 "

        /** 全角、繁体逐字归一化，长度不变以保持位置对应。 */
        fun normalize(x: String): String = buildString(x.length) {
            for (c in x) {
                val i = FROM.indexOf(c)
                append(if (i >= 0) TO[i] else if (c in 'A'..'Z') c.lowercaseChar() else if (c == '\n' || c == '\t') ' ' else c)
            }
        }
    }
}

/** 节日。农历查表，覆盖到 2036 年。 */
internal object Holidays {
    private val fixed = mapOf(
        "元旦" to (1 to 1), "情人节" to (2 to 14), "三八妇女节" to (3 to 8), "妇女节" to (3 to 8), "三八节" to (3 to 8), "愚人节" to (4 to 1), "劳动节" to (5 to 1), "五一" to (5 to 1),
        "青年节" to (5 to 4), "儿童节" to (6 to 1), "六一" to (6 to 1), "教师节" to (9 to 10), "国庆" to (10 to 1), "十一" to (10 to 1),
        "万圣" to (10 to 31), "双十一" to (11 to 11), "平安夜" to (12 to 24), "圣诞" to (12 to 25), "跨年夜" to (12 to 31),
    )
    private val lunar = mapOf(
        "春节" to "20270206 20280126 20290213 20300203 20310123 20320211 20330131 20340219 20350208 20360128",
        "元宵" to "20270220 20280209 20290227 20300217 20310206 20320225 20330214 20340305 20350222 20360211",
        "端午" to "20270609 20280528 20290616 20300605 20310624 20320612 20330601 20340620 20350610 20360530",
        "七夕" to "20270808 20280826 20290816 20300805 20310824 20320812 20330801 20340820 20350810 20360828",
        "中秋" to "20270915 20281003 20290922 20300912 20311001 20320919 20330908 20340927 20350916 20361004",
        "重阳" to "20271008 20281026 20291016 20301005 20311024 20321012 20331001 20341020 20351009 20361027",
    ).mapValues { (_, v) -> v.split(' ').map { LocalDate.of(it.take(4).toInt(), it.substring(4, 6).toInt(), it.substring(6).toInt()) } }

    /** “十一”容易和数字混淆，只在后接“假期”“长假”时识别，不列在这里。 */
    val names: List<String> = (fixed.keys - "十一" + lunar.keys + "除夕").sortedByDescending { it.length }

    fun next(name: String, today: LocalDate): LocalDate? {
        fixed[name]?.let { (m, d) -> return LocalDate.of(today.year, m, d).let { if (it < today) it.plusYears(1) else it } }
        if (name == "除夕") return lunar.getValue("春节").map { it.minusDays(1) }.firstOrNull { it >= today }
        return lunar[name]?.firstOrNull { it >= today }
    }
}

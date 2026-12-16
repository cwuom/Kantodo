package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

/** 日语和韩语：助词跟在后面，数词和单位连写。 */
internal abstract class Eastern(
    tag: String,
    private val digits: Map<String, Int>,
    /** 周一到周日的单字。 */
    protected val dayLetters: String,
    private val units: List<Pair<String, RepeatUnit>>,
    private val hour: String,
    private val minute: String,
    private val half: String,
) : Tongue(tag) {
    override fun fold(x: String) = String(CharArray(x.length) { Tongue.fold(x[it]) })

    protected val n = "(?:\\d{1,3}|${digits.keys.sortedByDescending { it.length }.joinToString("|")})"
    protected val length = "(?:$half\\s*(?:$hour)|(?:\\d+\\.\\d+|$n)\\s*(?:$hour)(?:\\s*$half|\\s*$n\\s*(?:$minute))?|$n\\s*(?:$minute))"
    private val spanDay = units.first { it.second == RepeatUnit.DAY }.first
    private val spanWeek = units.first { it.second == RepeatUnit.WEEK }.first
    protected val longer = "(?:$length|$n\\s*(?:$spanDay|$spanWeek))"
    override val span = Regex(longer)

    override val urgent: Regex get() = Regex("(?<![^\\s\\[(【])(?:$urgentWords)(?=[\\s\\])】:,]|$)")
    protected abstract val urgentWords: String

    override val other = Rule("(?!)")
    override val noon = Rule("(?!)")
    override val hours24 = false
    override val also = Regex("\\s*(?:[,・]|と|および|와|과|하고|이랑|그리고)\\s*|\\s+")
    override val clockAfter = NEVER
    override val until = NEVER
    override val by = NEVER

    override fun number(x: String): Int? = x.toIntOrNull() ?: digits[x]
    override fun unit(x: String): RepeatUnit? = units.firstOrNull { Regex(it.first).matches(x) }?.second
    override fun days(x: String): List<DayOfWeek> = x.mapNotNull { c -> dayLetters.indexOf(c).takeIf { it >= 0 }?.let { DayOfWeek.of(it + 1) } }
    override fun weekday(x: String): DayOfWeek? = x.takeIf { it.length == 1 || it.endsWith("曜日") || it.endsWith("曜") || it.endsWith("요일") }?.let(::days)?.singleOrNull()
    override fun month(x: String): Int? = x.toIntOrNull()?.takeIf { it in 1..12 }

    override fun minutes(x: String): Int? {
        val y = x.replace(" ", "")
        if (Regex("$half(?:$hour)").matches(y)) return 30
        val m = Regex("(?:(\\d+\\.\\d+|$n)(?:$hour)($half)?)?(?:($n)(?:$minute))?").matchEntire(y)
        if (m != null && y.isNotEmpty()) {
            fun g(i: Int) = m.groups[i]?.value.orEmpty()
            val h = g(1).toDoubleOrNull() ?: (number(g(1)) ?: 0).toDouble()
            return (h * 60).toInt() + (if (g(2).isNotEmpty()) 30 else 0) + (number(g(3)) ?: 0)
        }
        val d = Regex("($n)(.+)").matchEntire(y) ?: return null
        return (number(d.groupValues[1]) ?: return null) * when (unit(d.groupValues[2])) { RepeatUnit.DAY -> 1440; RepeatUnit.WEEK -> 7 * 1440; else -> return null }
    }
}

private fun near(pattern: String, period: String = "", on: (LocalDate) -> LocalDate) = Near(Rule(pattern), period, on)
private fun inDays(pattern: String, days: Long, period: String = "") = near(pattern, period) { it.plusDays(days) }
private fun weekStart(d: LocalDate) = d.minusDays(d.dayOfWeek.ordinal.toLong())
private fun fixed(pattern: String, r: Repeat, period: String = "") = Fixed(Rule(pattern), r, period)
private val DAILY = Repeat(RepeatUnit.DAY)
private val WEEKLY = Repeat(RepeatUnit.WEEK)
private val MONTHLY = Repeat(RepeatUnit.MONTH)
private val YEARLY = Repeat(RepeatUnit.YEAR)
private val WEEKENDS = Repeat(RepeatUnit.WEEK, weekdays = Repeat.WEEKEND)

internal object Japanese : Eastern(
    tag = "ja",
    digits = mapOf("一" to 1, "二" to 2, "三" to 3, "四" to 4, "五" to 5, "六" to 6, "七" to 7, "八" to 8, "九" to 9, "十" to 10, "十一" to 11, "十二" to 12, "二十" to 20, "三十" to 30),
    dayLetters = "月火水木金土日",
    units = listOf("分" to RepeatUnit.MINUTE, "時間" to RepeatUnit.HOUR, "日" to RepeatUnit.DAY, "週間?" to RepeatUnit.WEEK, "(?:[かヶカケヵ]|箇|ケ)?月" to RepeatUnit.MONTH, "年" to RepeatUnit.YEAR),
    hour = "時間", minute = "分", half = "半",
) {
    private const val D = "[月火水木金土日]"
    private const val DAY = "(?:${D}曜日?)"
    private const val LIST = "(?:${D}曜?日?(?:\\s*[・,と/]\\s*${D}曜?日?)+|$D{2,7}曜?日?(?![\\u4e00-\\u9fff])|$DAY)"
    private const val DOM = "(?:末日|月末|\\d{1,2}日)"
    private const val KIND = "(?:土日祝?日?|週末|祝日|祝祭日|休日|休み|平日)"
    private const val PERIOD = "午前中?|午後|早朝|朝|昼|お昼|夕方|夜中|深夜|夜|晩"
    private const val SIGN = "(?:リマインド|リマインダー|通知|お知らせ|知らせて|教えて|アラーム)"

    override val urgentWords = "緊急|至急|重要"
    override val clockBefore = Regex("[時:]\\s*$")
    override val loose = listOf(Regex("(?<=\\d) +(?=時|分|日|月|年|週|[かヶカケヵ箇]月|:\\d)|(?<=\\d:) +(?=\\d)|(?<=午前|午後|[朝夜晩]) +(?=\\d)"), Regex("(?<=\\d時) +(?=\\d{1,2}分|半)"), Regex("(?<=[時分半日]) +(?=[にの](?: |$))"))
    override val priority = Rule("!(?:(高)|(中)|(低))|!{2,3}(?=\\s|$)", "high", "medium", "low")
    override val must = Regex("!?(?<![\\u3040-\\u30ff\\u4e00-\\u9fff])必須(?![\\u3040-\\u30ff\\u4e00-\\u9fff])")
    override val note = Regex("(?:^|[\\s,;。\uE000])(?:メモ|備考)[ :]\\s*(.+)$")
    override val step = Regex("(?:^|[\\s,;。\uE000])(?:最初の一歩|はじめの一歩|第一歩)[ :]\\s*(.+)$")

    override val noAlert = Regex("$SIGN(?:は|を)?\\s*(?:なし|無し|不要|いらない|しない)")
    override val eve = Regex("前日(?:の(?:夜|晩))?|前の(?:日|晩)")
    private val lead = "(?:$longer\\s*前|前日(?:の(?:夜|晩))?|前の(?:日|晩))"
    override val alerts = listOf(
        Regex("$lead(?:\\s*(?:と|,|・)\\s*$lead)*\\s*(?:に|で)?\\s*$SIGN(?:して)?"),
        Regex("$SIGN\\s*:?\\s*$lead(?:\\s*(?:と|,|・)\\s*$lead)*"),
        Regex("$longer\\s*前(?:に)?(?=\\s*(?:[,;。\uE000]|$))"),
    )

    override val repeating = Regex("毎|ごと|おき|隔[日週月]|平日|週末")
    private const val WHAT = "($KIND(?:\\s*[・,と]\\s*$KIND)*|$LIST)"
    override val limits = listOf(
        Rule("$WHAT(?:のみ|だけ|限定)(?:に|で)?", "what") to "only",
        Rule("$WHAT(?:なら|は|の場合は?)\\s*(?:翌日|翌営業日|後ろ)(?:に|へ)?(?:ずらす|変更|延期)?", "what") to "later",
        Rule("$WHAT(?:なら|は|の場合は?)\\s*(?:前日|前営業日|前倒し)(?:に|へ)?(?:ずらす|変更)?", "what") to "earlier",
        Rule("$WHAT(?:は|を)?\\s*(?:除く|除いて|除外|以外|スキップ|お?休み|なし)", "what") to "out",
    )

    override fun daysMeant(what: String): String = when {
        "土日祝" in what -> "周末节假日"
        "平日" in what -> "工作日"
        "週末" in what || "土日" in what -> "周末" + if ("祝" in what) "节假日" else ""
        "祝" in what -> "节假日"
        "休" in what -> "休息日"
        else -> "周" + days(what).joinToString("") { "一二三四五六日"[it.ordinal].toString() }
    }

    override fun days(x: String): List<DayOfWeek> = super.days(x.replace("曜日", "").replace("曜", ""))

    override val dayRange = Rule("(毎週\\s*)?($D)曜?日?\\s*(?:から|-)\\s*($D)曜?日?(?:まで)?(?:の?毎日)?", "every", "from", "to")
    override val nthDay = Rule("毎月\\s*(?:の)?\\s*第?\\s*(最終|[1-5一二三四五])\\s*(?:週の?)?\\s*($DAY)(?:に|の)?", "nth", "day")
    override val monthlyOn = Rule("毎月\\s*(?:の)?\\s*($DOM(?:\\s*[・,と]\\s*$DOM)*)(?:に|の)?", "dates")
    override val everyDays = Rule("(?:毎週|(隔週))\\s*(?:の)?\\s*($LIST)(?:に|の)?", "other", "days")
    override val habit = Rule("($LIST)ごと(?:に)?", "days")
    override val fixed = listOf(
        fixed("平日(?:の?毎日)?(?:に|は|の)?(?!料金|限定)", Repeat.WORKING),
        fixed("毎週末(?:に|は|の)?|毎週\\s*土日(?:に|は|の)?", WEEKENDS),
        fixed("毎朝", DAILY, "早上"), fixed("毎[晩夜]", DAILY, "晚上"), fixed("毎日(?:の|に)?", DAILY), fixed("隔日(?:に|で)?|1日おき(?:に)?", Repeat(RepeatUnit.DAY, 2)),
        fixed("隔週(?:で|に)?", Repeat(RepeatUnit.WEEK, 2)), fixed("隔月(?:で|に)?", Repeat(RepeatUnit.MONTH, 2)), fixed("毎週(?:の|に)?", WEEKLY), fixed("毎月(?:の|に)?", MONTHLY), fixed("毎年(?:の|に)?", YEARLY), fixed("毎時間?", Repeat(RepeatUnit.HOUR)),
    )
    override val every = Rule("()($n)\\s*(分|時間|日|週間?|[かヶカケヵ箇]?月|年)\\s*(?:ごと|毎|おき)(?:に)?", "span", "n", "unit")
    override val someDays = Rule("(?<![\\u4e00-\\u9fff\\d])(${D}曜?日?(?:\\s*[・,と/]\\s*${D}曜?日?)+|$D{2,6}(?:曜日?)?)(?=[\\s\\d]|に|の|$)(?:に|の)?", "days")
    override val streak = Rule("($n)\\s*日(?:間)?連続(?:で|の)?", "n")
    override val onDays = Rule("\\s*($LIST)(?:に|の)?", "days")
    override val onNth = Rule("\\s*第?\\s*(最終|[1-5一二三四五])\\s*($DAY)(?:に|の)?", "nth", "day")
    override val onDates = Rule("\\s*($DOM(?:\\s*[・,と]\\s*$DOM)*)(?:に|の)?", "dates")
    override val times = listOf(Rule("($n)\\s*日間", "n"), Rule("(?:全|計)?\\s*($n)\\s*回", "n"))
    override val untilAfter = Regex("\\s*(?:まで(?:に)?|締め?切り?|〆切)(?:の)?")

    override val after = listOf(
        Rule("($length)\\s*(?:後|あと)(?:に)?", "span"), Rule("($n)\\s*(日|週間|[かヶカケヵ箇]月|年)\\s*(?:後|あと)(?:に|の)?", "n", "unit"),
    )
    override val near = listOf(
        inDays("(?:今日|本日|きょう)(?:中に?)?(?:の|は|に)?", 0), inDays("今[夜晩](?:の|は|に)?", 0, "晚上"), inDays("今朝(?:の)?", 0, "早上"), inDays("(?<!毎)(?:明日|あした|あす)(?:の|は|に)?", 1), inDays("明晩(?:の)?", 1, "晚上"), inDays("明朝(?:の)?", 1, "早上"),
        inDays("(?:明後日|あさって)(?:の|は|に)?", 2), near("来週(?!\\s*の?\\s*${D}曜?)(?:の|に|中に?)?") { weekStart(it).plusWeeks(1) }, near("(?:今週末|(?<!毎)週末)(?:の|に|は)?") { if (it.dayOfWeek == DayOfWeek.SUNDAY) it else weekStart(it).plusDays(5) },
        near("来月(?!\\s*の?\\s*\\d)(?:の|に|中に?)?") { YearMonth.from(it).plusMonths(1).atDay(1) }, near("(?:今月末|(?<![毎来])月末)(?:の|に)?") { YearMonth.from(it).atEndOfMonth() }, near("年末(?:の|に)?(?!調整|年始)") { LocalDate.of(it.year, 12, 31) },
    )
    override val dates = listOf(
        Rule("(?<!\\d)(\\d{4})(?:年\\s*|[-/.])(\\d{1,2})(?:月\\s*|[-/.])(\\d{1,2})(?!\\d)日?(?:に|の)?", "y", "m", "d"),
        Rule("(?<!\\d)(\\d{1,2})月\\s*(\\d{1,2})日(?:に|の)?", "m", "d"), Rule("(?<![\\d./-])(\\d{1,2})/(\\d{1,2})(?![\\d./%])(?:に|の)?", "m", "d"),
    )
    override val weekDays = listOf(Rule("(?:(再来週)|(来週)|今週|次)?\\s*の?\\s*($DAY)(?:に|の)?", "after", "next", "day"), Rule("(?:(再来週)|(来週)|今週)\\s*の?\\s*($D)(?:に|の)", "after", "next", "day"))
    override val dayOfMonth = Rule("(?<![\\d月第])(\\d{1,2})日(?!間|後|前|目|ごと|おき|連続|\\d)(?:に|の)?", "d")
    override val before = NEVER

    override val midnight = Rule("(?:午前0時|真夜中)(?:に)?")
    override val hours = Rule(
        "(?:($PERIOD)の?\\s*)?(?<![\\d:/-])(\\d{1,2})(?::(\\d{2})|時(?!間)(?:(\\d{1,2})分|(半))?)?\\s*(?:-|から)\\s*(?:($PERIOD)の?\\s*)?(\\d{1,2})(?::(\\d{2})|(時)(?!間)(?:(\\d{1,2})分|(半))?)(?:まで)?(?:に|の)?",
        "p", "h1", "m1", "n1", "half", "p2", "h2", "m2", "mark", "n2", "half2",
    )
    override val clocks = listOf(
        ClockRule(Rule("(?:($PERIOD)の?\\s*)?(?<![\\d:])(\\d{1,2}|[一二三四五六七八九十]{1,2})時(?!間)(?:(\\d{1,2})分|(半))?(?:に|の|から|ごろ|頃)?", "p", "h", "min", "half")),
        ClockRule(Rule("(?:($PERIOD)の?\\s*)?(?<![\\d:])(\\d{1,2}):(\\d{2})(?![\\d:])(?:に|の|から|ごろ|頃)?", "p", "h", "min")),
    )
    override val rangeSep = NEVER
    override val adverbs = listOf(
        Regex("(?:寝る前|就寝前)(?:に|の)?") to "睡前", Regex("起きたら|起床後(?:に|の)?") to "起床后", Regex("昼食後(?:に|の)?") to "午饭后", Regex("夕食後(?:に|の)?") to "晚饭后",
        Regex("(?:早朝|午前中?)(?=$|[\\s,]|に|の)(?:に|の)?") to "上午", Regex("午後(?=$|[\\s,]|に|の)(?:に|の)?") to "下午", Regex("夕方(?=$|[\\s,]|に|の)(?:に|の)?") to "傍晚", Regex("(?:正午|お昼)(?=$|[\\s,]|に|の)(?:に|の)?") to "中午",
        Regex("(?<![\\u4e00-\\u9fff])朝(?=$|[\\s,]|に|の)(?:に|の)?") to "早上", Regex("(?:深夜|夜中)(?=$|[\\s,]|に|の)(?:に|の)?") to "深夜", Regex("(?<![\\u4e00-\\u9fff])(?:夜|晩)(?=$|[\\s,]|に|の)(?:に|の)?") to "晚上",
    )
    override val nouns = listOf(
        Regex("早朝|午前中?(?:に|の)?") to "上午", Regex("午後(?:に|の)?") to "下午", Regex("夕方(?:に|の)?") to "傍晚", Regex("深夜|夜中") to "深夜", Regex("朝(?!食|ご飯|ごはん|活|練|会)(?:に|の)?") to "早上", Regex("お?昼(?!食|ご飯|ごはん|寝|休)(?:に|の)?") to "中午", Regex("[夜晩](?!食|ご飯|ごはん|更)(?:に|の)?") to "晚上",
    )
    override val duration = Rule("(約|およそ)?\\s*($length)(?:間)?(?!\\s*(?:後|前|あと|ごと|毎|おき))", "for", "span")
    override val filler = Regex("(?:の|に|は|で|を|から)(?=\\S{2})|(?:忘れずに|必ず)\\s*")
    override val edgeEnd = Regex("[\\s,;:。\\-]+$|(?<=\\S)\\s*(?:(?:こと|の)(?:を|って)?|よう(?:に)?|を|と|って)?\\s*(?:リマインド|通知|教えて|知らせて|思い出させて|起こして|アラーム)(?:して)?(?:ね|ください|下さい)?$")

    override fun nth(x: String): Int? = if (x == "最終") -1 else number(x)
    override fun monthDays(x: String): Set<Int> = Regex("末|\\d{1,2}").findAll(x).map { it.value.toIntOrNull() ?: -1 }.toSet().takeIf { s -> s.all { it == -1 || it in 1..31 } }.orEmpty()
}

internal object Korean : Eastern(
    tag = "ko",
    digits = mapOf("한" to 1, "두" to 2, "세" to 3, "네" to 4, "다섯" to 5, "여섯" to 6, "일곱" to 7, "여덟" to 8, "아홉" to 9, "열" to 10, "열한" to 11, "열두" to 12, "삼십" to 30),
    dayLetters = "월화수목금토일",
    units = listOf("분" to RepeatUnit.MINUTE, "시간" to RepeatUnit.HOUR, "일" to RepeatUnit.DAY, "주일?|주간" to RepeatUnit.WEEK, "개월|달" to RepeatUnit.MONTH, "년" to RepeatUnit.YEAR),
    hour = "시간", minute = "분", half = "반",
) {
    private const val D = "[월화수목금토일]"
    private const val DAY = "(?:${D}요일)"
    private const val SEP = "\\s*(?:[,·/]|과|와|하고|이랑)\\s*"
    private const val LIST = "(?:$DAY(?:$SEP$DAY)+|$D(?:\\s*[,·/]\\s*$D)+|$D{2,7}(?:요일)?(?![가-힣])|$DAY)"
    private const val DOM = "(?:마지막\\s*날|말일|\\d{1,2}일)"
    private const val KIND = "(?:주말|공휴일|휴일|쉬는\\s*날|평일)"
    private const val PERIOD = "오전|오후|새벽|아침|점심|낮|저녁|밤"
    private const val SIGN = "(?:미리\\s*알림|알림|알려\\s*줘|알려줘|리마인드|알람)"
    private const val AT = "(?:에|까지는|엔)?"

    override val urgentWords = "긴급|중요"
    override val clockBefore = Regex("[시:]\\s*$")
    override val loose = listOf(Regex("(?<=\\d) +(?=시|분|일|월|년|주|개월|:\\d)|(?<=\\d:) +(?=\\d)"))
    override val priority = Rule("!(?:(높음|상)|(보통|중간|중)|(낮음|하))|!{2,3}(?=\\s|$)", "high", "medium", "low")
    override val must = Regex("!?(?<![가-힣])필수(?![가-힣])")
    override val note = Regex("(?:^|[\\s,;.\uE000])(?:메모|비고)\\s*:\\s*(.+)$")
    override val step = Regex("(?:^|[\\s,;.\uE000])(?:첫\\s*단계|첫걸음)\\s*:\\s*(.+)$")

    override val noAlert = Regex("$SIGN\\s*(?:없음|없이|끄기|안\\s*함|필요\\s*없음)")
    override val eve = Regex("전날(?:\\s*(?:밤|저녁))?")
    private val lead = "(?:$longer\\s*전|전날(?:\\s*(?:밤|저녁))?)"
    override val alerts = listOf(
        Regex("$lead(?:$SEP$lead)*\\s*(?:에)?\\s*$SIGN"), Regex("$SIGN\\s*:?\\s*$lead(?:$SEP$lead)*"), Regex("$longer\\s*전(?:에)?(?=\\s*(?:[,;.\uE000]|$))"),
    )

    override val repeating = Regex("매|마다|격[일주월]|평일")
    private const val WHAT = "($KIND(?:$SEP$KIND)*|$LIST)"
    override val limits = listOf(
        Rule("$WHAT(?:에)?만", "what") to "only",
        Rule("$WHAT(?:이면|은|는)\\s*(?:다음\\s*날|다음\\s*평일|뒤)(?:로|에)?(?:\\s*(?:미룸|미루기|연기))?", "what") to "later",
        Rule("$WHAT(?:이면|은|는)\\s*(?:전날|이전\\s*평일|앞)(?:로|에)?(?:\\s*(?:당김|당기기))?", "what") to "earlier",
        Rule("$WHAT(?:은|는|을|를)?\\s*(?:제외(?:하고)?|빼고|건너뛰기|건너뜀|쉼)", "what") to "out",
    )

    override fun daysMeant(what: String): String = when {
        "평일" in what -> "工作日"
        "주말" in what -> "周末" + if ("휴일" in what) "节假日" else ""
        "공휴일" in what -> "节假日"
        "휴일" in what || "쉬는" in what -> "休息日"
        else -> "周" + days(what).joinToString("") { "一二三四五六日"[it.ordinal].toString() }
    }

    override fun days(x: String): List<DayOfWeek> = super.days(x.replace("요일", ""))

    override val dayRange = Rule("(매주\\s*)?($D)(?:요일)?\\s*(?:부터|에서|-)\\s*($D)(?:요일)?(?![가-힣])(?:까지)?(?:\\s*매일)?", "every", "from", "to")
    override val nthDay = Rule("(?:매월|매달)\\s*(첫\\s*번?째|두\\s*번째|둘째|세\\s*번째|셋째|네\\s*번째|넷째|다섯\\s*번?째|마지막)\\s*(?:주\\s*)?($DAY)$AT", "nth", "day")
    override val monthlyOn = Rule("(?:매월|매달)\\s*($DOM(?:$SEP$DOM)*)$AT", "dates")
    override val everyDays = Rule("(?:매주|(격주(?:로)?))\\s*($LIST)(?:마다)?$AT", "other", "days")
    override val habit = Rule("($LIST)\\s*마다", "days")
    override val fixed = listOf(
        fixed("평일(?:마다|\\s*매일)?$AT(?![가-힣])", Repeat.WORKING), fixed("쉬는\\s*날마다", Repeat.RESTING), fixed("(?:매주\\s*주말|주말마다)$AT", WEEKENDS),
        fixed("매일\\s*아침|아침마다", DAILY, "早上"), fixed("매일\\s*(?:저녁|밤)|(?:저녁|밤)마다", DAILY, "晚上"), fixed("매일|날마다", DAILY), fixed("격일(?:로)?|하루\\s*걸러", Repeat(RepeatUnit.DAY, 2)), fixed("이틀마다", Repeat(RepeatUnit.DAY, 2)),
        fixed("격주(?:로)?", Repeat(RepeatUnit.WEEK, 2)), fixed("격월(?:로)?", Repeat(RepeatUnit.MONTH, 2)), fixed("매주", WEEKLY), fixed("매월|매달", MONTHLY), fixed("매년|해마다", YEARLY), fixed("매시간", Repeat(RepeatUnit.HOUR)),
    )
    override val every = Rule("()($n)\\s*(분|시간|일|주일?|개월|달|년)\\s*(?:마다|간격(?:으로)?)", "span", "n", "unit")
    override val someDays = Rule("(?<![가-힣\\d])($DAY(?:$SEP$DAY)+|$D(?:\\s*[,·/]\\s*$D)+|$D{3,6})(?=[\\s\\d]|에|$)(?:에)?", "days")
    override val streak = Rule("($n)\\s*일\\s*(?:연속|동안\\s*매일)(?:으로)?", "n")
    override val onDays = Rule("\\s*($LIST)$AT", "days")
    override val onNth = Rule("\\s*(첫\\s*번?째|둘째|셋째|넷째|마지막)\\s*($DAY)$AT", "nth", "day")
    override val onDates = Rule("\\s*($DOM(?:$SEP$DOM)*)$AT", "dates")
    override val times = listOf(Rule("($n)\\s*일\\s*(?:동안|간)", "n"), Rule("(?:총\\s*)?($n)\\s*[번회]", "n"))
    override val untilAfter = Regex("\\s*까지")

    override val after = listOf(Rule("($length)\\s*(?:후|뒤)$AT", "span"), Rule("($n)\\s*(일|주일?|개월|달|년)\\s*(?:후|뒤)$AT", "n", "unit"))
    override val near = listOf(
        inDays("오늘$AT", 0), inDays("오늘\\s*(?:밤|저녁)$AT", 0, "晚上"), inDays("오늘\\s*아침$AT", 0, "早上"), inDays("내일$AT", 1), inDays("(?:내일\\s*)?모레$AT", 2), inDays("글피$AT", 3),
        near("다음\\s*주(?!\\s*${D}요일|\\s*말|[가-힣])$AT") { weekStart(it).plusWeeks(1) }, near("(?:이번\\s*)?주말(?!마다|만)$AT") { if (it.dayOfWeek == DayOfWeek.SUNDAY) it else weekStart(it).plusDays(5) }, near("다음\\s*주말$AT") { weekStart(it).plusDays(12) },
        near("다음\\s*달(?!\\s*\\d)$AT") { YearMonth.from(it).plusMonths(1).atDay(1) }, near("(?:이번\\s*달\\s*말|월말)$AT") { YearMonth.from(it).atEndOfMonth() }, near("연말$AT") { LocalDate.of(it.year, 12, 31) },
    )
    override val dates = listOf(
        Rule("(?<!\\d)(\\d{4})(?:년\\s*|[-/.]\\s?)(\\d{1,2})(?:월\\s*|[-/.]\\s?)(\\d{1,2})(?!\\d)일?$AT", "y", "m", "d"), Rule("(?<!\\d)(\\d{1,2})월\\s*(\\d{1,2})일$AT", "m", "d"), Rule("(?<![\\d./-])(\\d{1,2})/(\\d{1,2})(?![\\d./%])$AT", "m", "d"),
    )
    override val weekDays = listOf(Rule("(?:(다다음\\s*주)|(다음\\s*주)|이번\\s*주|돌아오는)?\\s*($DAY)$AT", "after", "next", "day"))
    override val dayOfMonth = Rule("(?<![\\d월제])(\\d{1,2})일(?!\\s*(?:간|후|뒤|전|째|마다|동안|연속)|\\d|(?!에)[가-힣])$AT", "d")
    override val before = NEVER

    override val midnight = Rule("자정$AT")
    override val noon = Rule("정오$AT")
    override val hours = Rule(
        "(?:($PERIOD)\\s*)?(?<![\\d:/-])(\\d{1,2})(?::(\\d{2})|시(?!간)(?:\\s*(\\d{1,2})분|\\s*(반))?)?\\s*(?:-|부터|에서)\\s*(?:($PERIOD)\\s*)?(\\d{1,2})(?::(\\d{2})|(시)(?!간)(?:\\s*(\\d{1,2})분|\\s*(반))?)(?:까지)?(?:에)?",
        "p", "h1", "m1", "n1", "half", "p2", "h2", "m2", "mark", "n2", "half2",
    )
    override val clocks = listOf(
        ClockRule(Rule("(?:($PERIOD)\\s*)?(?<![\\d:])(\\d{1,2}|열한|열두|다섯|여섯|일곱|여덟|아홉|한|두|세|네|열)\\s*시(?!간|(?![에부까반쯤])[가-힣])(?:\\s*(\\d{1,2})분|\\s*(반))?(?:에|부터|쯤)?", "p", "h", "min", "half")),
        ClockRule(Rule("(?:($PERIOD)\\s*)?(?<![\\d:])(\\d{1,2}):(\\d{2})(?![\\d:])(?:에|부터|쯤)?", "p", "h", "min")),
    )
    override val rangeSep = NEVER
    override val adverbs = listOf(
        Regex("(?:자기\\s*전|취침\\s*전)(?:에)?") to "睡前", Regex("(?:일어나서|기상\\s*후)(?:에)?") to "起床后", Regex("점심\\s*(?:먹고|식사\\s*후|후)(?:에)?") to "午饭后", Regex("저녁\\s*(?:먹고|식사\\s*후|후)(?:에)?") to "晚饭后",
        Regex("오전(?:에|$)") to "上午", Regex("오후(?:에|$)") to "下午", Regex("(?<![가-힣])아침에") to "早上", Regex("(?<![가-힣])점심에") to "中午", Regex("새벽에") to "凌晨", Regex("(?<![가-힣])(?:저녁|밤)에") to "晚上",
    )
    override val nouns = listOf(
        Regex("오전(?:에)?") to "上午", Regex("오후(?:에)?") to "下午", Regex("새벽(?:에)?") to "凌晨", Regex("아침(?!\\s*(?:식사|밥))(?:에)?") to "早上", Regex("(?:점심|낮)(?!\\s*(?:식사|약속|잠))(?:에)?") to "中午", Regex("(?:저녁|밤)(?!\\s*(?:식사|약속))(?:에)?") to "晚上",
    )
    override val duration = Rule("(약\\s|대략\\s)?\\s*($length)(?:\\s*동안|\\s*간)?(?!\\s*(?:후|뒤|전|마다|간격))", "for", "span")
    override val filler = Regex("(?:잊지\\s*말고|꼭)\\s+|(?:에|은|는)\\s+")
    override val edgeEnd = Regex("[\\s,;:.\\-]+$|(?<=\\S)\\s*(?:(?:알려|깨워|말해)\\s*(?:줘|주세요)요?|알림|알람)$")

    /** “먹으라고 알려줘”改成“먹기”。 */
    override fun tidy(title: String) = title.replace(Regex("(?<=[가-힣])으?라고$"), "기")

    override fun nth(x: String): Int? = when { "마지막" in x -> -1; "첫" in x -> 1; "두" in x || "둘" in x -> 2; "세" in x || "셋" in x -> 3; "네" in x || "넷" in x -> 4; else -> 5 }
    override fun monthDays(x: String): Set<Int> = Regex("마지막|말일|\\d{1,2}").findAll(x).map { it.value.toIntOrNull() ?: -1 }.toSet().takeIf { s -> s.all { it == -1 || it in 1..31 } }.orEmpty()
}

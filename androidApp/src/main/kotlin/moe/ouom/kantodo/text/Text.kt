package moe.ouom.kantodo.text

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Resources
import android.text.format.DateFormat
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Qty
import moe.ouom.kantodo.core.Txt
import moe.ouom.kantodo.core.Words
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 读应用级的资源，界面、通知和后台任务用同一种语言。 */
object AppWords : Words {
    /** 应用级的 Context，随进程存在。 */
    @SuppressLint("StaticFieldLeak")
    lateinit var context: Context
    val resources: Resources get() = context.resources

    /** 系统语言没有译文时，日期格式也跟着文字走。 */
    override val locale: Locale
        get() {
            val shown = Locale.forLanguageTag(resources.getString(R.string.lang))
            return resources.configuration.locales[0].takeIf { it.language == shown.language } ?: shown
        }

    override fun text(key: Txt, args: Array<out Any?>): String = str(key.id, *args)
    override fun count(key: Qty, n: Int, args: Array<out Any?>): String = resources.getQuantityString(key.id, n, *args)
}

fun str(@StringRes id: Int, vararg args: Any?): String = AppWords.resources.run { if (args.isEmpty()) getString(id) else getString(id, *args) }

/** [n] 决定单复数，同时是第一个参数。 */
fun qty(@PluralsRes id: Int, n: Int, vararg args: Any?): String = AppWords.resources.getQuantityString(id, n, n, *args)

private val formats = ConcurrentHashMap<Pair<Locale, String>, DateTimeFormatter>()

private fun format(skeleton: String): DateTimeFormatter = AppWords.locale.let { l ->
    formats.getOrPut(l to skeleton) { DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(l, skeleton), l) }
}

internal val chinese: Boolean get() = AppWords.locale.language == "zh"

/** 12月16日、Dec 16 */
fun monthDay(d: LocalDate): String = format("MMMd").format(d)

fun fullDate(d: LocalDate): String = format("yMMMd").format(d)

/** 12/16 */
fun shortDate(d: LocalDate): String = format("Md").format(d)

/** 12月16日星期三、Wed, December 16。拼音文字的星期写全称太长，会压到今天页的太阳。 */
fun longDate(d: LocalDate): String = format(if (AppWords.locale.language in setOf("zh", "ja", "ko")) "MMMdEEEE" else "MMMMdEEE").format(d)

fun monthYear(m: YearMonth): String = format("yMMMM").format(m.atDay(1)).cap()

fun monthName(d: LocalDate): String = DateTimeFormatter.ofPattern(if (chinese) "LLL" else "LLLL", AppWords.locale).format(d).cap()

fun monthShort(d: LocalDate): String = DateTimeFormatter.ofPattern("LLL", AppWords.locale).format(d).cap()

/** 三、W */
fun dayLetter(d: DayOfWeek): String = d.getDisplayName(TextStyle.NARROW_STANDALONE, AppWords.locale).uppercase(AppWords.locale)

/** 周三、Wed */
fun dayShort(d: DayOfWeek): String = d.getDisplayName(TextStyle.SHORT_STANDALONE, AppWords.locale)

/** 星期三、Wednesday */
fun dayLong(d: DayOfWeek): String = d.getDisplayName(TextStyle.FULL_STANDALONE, AppWords.locale)

/** 句首大写，没有大小写的语言不变。 */
fun String.cap(): String = replaceFirstChar { it.titlecase(AppWords.locale) }

/** [dayName] 用在句子中间时的写法。 */
fun dayInside(date: LocalDate, today: LocalDate): String = when (date.toEpochDay() - today.toEpochDay()) {
    in -1L..2L -> dayName(date, today).replaceFirstChar { it.lowercase(AppWords.locale) }.let { if (date == today.plusDays(2) && str(R.string.day_after).isEmpty()) dayLong(date.dayOfWeek) else it }
    in 3L..6L -> dayLong(date.dayOfWeek)
    else -> monthDay(date)
}

/** 今天、明天、星期几，更远的写日期。 */
fun dayName(date: LocalDate, today: LocalDate): String = when (date.toEpochDay() - today.toEpochDay()) {
    -1L -> str(R.string.yesterday)
    0L -> str(R.string.today)
    1L -> str(R.string.tomorrow)
    // 有的语言没有“后天”的说法
    2L -> str(R.string.day_after).ifEmpty { dayLong(date.dayOfWeek).cap() }
    in 3L..6L -> dayLong(date.dayOfWeek).cap()
    else -> monthDay(date)
}

fun dateText(date: LocalDate, today: LocalDate): String = if (date.year == today.year) monthDay(date) else fullDate(date)

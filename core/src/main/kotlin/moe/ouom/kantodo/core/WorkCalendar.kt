package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.LocalDate

/** 一段法定假期，含相连的周末。 */
data class Holiday(private val key: Txt, val from: LocalDate, val to: LocalDate) {
    val name: String get() = key()

    operator fun contains(d: LocalDate) = d in from..to
}

/**
 * 未公布的年份只算法定节日当天，没有调休。
 */
object WorkCalendar {
    /** 关闭后没有假期和调休，工作日就是周一到周五。 */
    @Volatile
    var observed = true

    private val names = mapOf(
        "元旦" to Txt.HOLIDAY_NEW_YEAR,
        "春节" to Txt.HOLIDAY_SPRING,
        "清明" to Txt.HOLIDAY_QINGMING,
        "劳动节" to Txt.HOLIDAY_LABOUR,
        "端午" to Txt.HOLIDAY_DRAGON_BOAT,
        "中秋" to Txt.HOLIDAY_MID_AUTUMN,
        "国庆" to Txt.HOLIDAY_NATIONAL,
    )

    private class Year(val off: List<Holiday>, val work: Set<LocalDate>)

    private fun year(y: Int, off: String, work: String): Pair<Int, Year> {
        fun day(x: String) = LocalDate.of(y, x.substringBefore('.').toInt(), x.substringAfter('.').toInt())
        return y to Year(
            off.split(' ').map { x ->
                val (name, span) = x.split(':')
                Holiday(names.getValue(name), day(span.substringBefore('-')), day(span.substringAfter('-')))
            },
            work.split(' ').map(::day).toSet(),
        )
    }

    /** 每年 11 月公布次年安排后在此追加。 */
    private val published = mapOf(
        year(2026, "元旦:1.1-1.3 春节:2.15-2.23 清明:4.4-4.6 劳动节:5.1-5.5 端午:6.19-6.21 中秋:9.25-9.27 国庆:10.1-10.7", "1.4 2.14 2.28 5.9 9.20 10.10"),
        // 国办发明电〔2026〕10号
        year(2027, "元旦:1.1-1.3 春节:2.5-2.13 清明:4.3-4.5 劳动节:5.1-5.5 端午:6.9-6.9 中秋:9.15-9.15 国庆:10.1-10.7", "1.31 2.14 5.8 9.26 10.9"),
    )

    val firstYear: Int = published.keys.min()
    val lastYear: Int = published.keys.max()

    private val guessed = java.util.concurrent.ConcurrentHashMap<Int, List<Holiday>>()

    private fun holidays(y: Int): List<Holiday> = if (!observed) emptyList() else published[y]?.off ?: guessed.getOrPut(y) { statutory(y) }

    /** 《全国年节及纪念日放假办法》规定的日期。 */
    private fun statutory(y: Int): List<Holiday> {
        fun at(m: Int, d: Int) = LocalDate.of(y, m, d)
        fun lunar(name: String) = Holidays.next(name, at(1, 1))?.takeIf { it.year == y }
        val n = y % 100
        val qingming = (n * .2422 + 4.81).toInt() - n / 4
        return listOfNotNull(
            Holiday(Txt.HOLIDAY_NEW_YEAR, at(1, 1), at(1, 1)),
            lunar("春节")?.let { Holiday(Txt.HOLIDAY_SPRING, it.minusDays(1), it.plusDays(2)) },
            Holiday(Txt.HOLIDAY_QINGMING, at(4, qingming), at(4, qingming)),
            Holiday(Txt.HOLIDAY_LABOUR, at(5, 1), at(5, 2)),
            lunar("端午")?.let { Holiday(Txt.HOLIDAY_DRAGON_BOAT, it, it) },
            lunar("中秋")?.let { Holiday(Txt.HOLIDAY_MID_AUTUMN, it, it) },
            Holiday(Txt.HOLIDAY_NATIONAL, at(10, 1), at(10, 3)),
        ).sortedBy { it.from }
    }

    fun holiday(d: LocalDate): Holiday? = holidays(d.year).find { d in it }

    /** 调休上班的周末。 */
    fun makeup(d: LocalDate): Boolean = observed && published[d.year]?.work?.contains(d) == true

    fun workday(d: LocalDate): Boolean = makeup(d) || d.dayOfWeek < DayOfWeek.SATURDAY && holiday(d) == null

    fun upcoming(from: LocalDate, days: Int): List<Holiday> {
        val last = from.plusDays(days.toLong())
        return (from.year..last.year).flatMap(::holidays).filter { it.to >= from && it.from <= last }
    }
}

package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import moe.ouom.kantodo.core.Signal.Kind.APP
import moe.ouom.kantodo.core.Signal.Kind.APP_END
import moe.ouom.kantodo.core.Signal.Kind.LOCK
import moe.ouom.kantodo.core.Signal.Kind.SCREEN_OFF
import moe.ouom.kantodo.core.Signal.Kind.SCREEN_ON
import moe.ouom.kantodo.core.Signal.Kind.UNLOCK

class NapTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 12, 14)
    private val plan = SleepWindow(23 * 60, 7 * 60)
    private val need = 480
    private val from = "14 06:00"
    private val until = "15 02:00"

    private fun at(s: String) = LocalDateTime.parse("2026-12-${s.take(2)}T${s.drop(3)}").atZone(zone).toEpochSecond()
    private fun hm(t: Long) = SleepStats.hm(t, zone)

    /** 使用手机的一段时间，包含系统记录和感知记录。 */
    private class Use(val signals: List<Signal>, val sensed: List<String>)

    private fun use(a: String, b: String) = Use(
        listOf(Signal(at(a), SCREEN_ON), Signal(at(a) + 2, UNLOCK), Signal(at(a) + 3, APP, "bili"), Signal(at(b), APP_END, "bili"), Signal(at(b), SCREEN_OFF), Signal(at(b) + 1, LOCK)),
        listOf("A ${at(a)} ${(at(b) - at(a)) / 60} 3", "T ${at(a)} ${(at(b) - at(a)) / 60 + 1}"),
    )

    private fun ring(a: String) = Use(
        listOf(Signal(at(a), APP, "com.android.deskclock"), Signal(at(a) + 1, SCREEN_ON), Signal(at(a) + 40, APP_END, "com.android.deskclock"), Signal(at(a) + 40, SCREEN_OFF)),
        listOf("T ${at(a)} 1"),
    )

    /** 屏幕自动亮起半分多钟，无人触摸。 */
    private fun lit(a: String) = Use(listOf(Signal(at(a), SCREEN_ON), Signal(at(a) + 40, SCREEN_OFF)), emptyList())

    /** 熄屏时被带着走动。 */
    private fun carried(a: String, minutes: Int) = Use(emptyList(), listOf("A ${at(a)} $minutes 3"))

    private fun line(vararg parts: Use, sensed: Boolean = true, until: String = this.until): Timeline {
        val sense = if (sensed) Sense.parse(listOf("S ${at(from)} 1 atsp", "A ${at(from)} ${(at(until) - at(from)) / 60} 0") + parts.flatMap { it.sensed }, at(from), at(until)) else null
        return Sleep.timeline(parts.flatMap { it.signals }, emptyList(), at(from), at(until), sense)
    }

    /** 13 号夜间的入睡和起床时间。 */
    private fun night(asleep: String, woke: String, d: LocalDate = day.minusDays(1)) = SleepNight(d, at(asleep) - 600, at(asleep), at(woke), confidence = 80, planBed = plan.bed, planWake = plan.wake)

    private val short = night("14 03:00", "14 08:30") // 睡了五个半小时
    private val full = night("13 23:30", "14 07:30")

    private fun find(line: Timeline, nights: List<SleepNight>, history: List<Nap> = emptyList()) = Naps.find(day, line, nights, history, plan, need, zone)

    @Test fun `欠了觉，下午手机一动没动一个半小时，是午睡`() {
        val n = find(line(use("14 08:30", "14 13:30"), use("14 15:00", "14 23:40")), listOf(short)).single()
        assertEquals("13:40", hm(n.asleep))
        assertEquals("15:00", hm(n.woke))
        assertEquals(80, n.minutes)
        assertEquals(85, n.confidence)
        assertTrue(n.counted)
        assertFalse(n.asking)
        assertTrue(n.has(Nap.SENSED) && n.has(Nap.SHORT) && !n.has(Nap.ALARM))
        assertEquals(day, n.day)
    }

    @Test fun `睡够了，上午手机放了一个半小时，只问不记`() {
        val n = find(line(use("14 07:30", "14 10:00"), use("14 11:30", "14 23:30")), listOf(full)).single()
        assertEquals(47, n.confidence)
        assertTrue(n.asking)
        assertFalse(n.counted)
    }

    @Test fun `说过两次不是，同一个钟点就不再提`() {
        val l = line(use("14 07:30", "14 10:00"), use("14 11:30", "14 23:30"))
        fun no(d: Long) = Nap(day.minusDays(d), at("14 10:10") - d * 86400, at("14 11:30") - d * 86400, 47, real = false)
        assertEquals(37, 47 - 10)
        assertTrue(find(l, listOf(full), listOf(no(1))).isEmpty())
        assertTrue(find(l, listOf(full), listOf(no(1), no(2))).isEmpty())
        // 其他时段的否认不影响这里
        val other = Nap(day.minusDays(1), at("13 15:00"), at("13 16:00"), 50, real = false)
        assertEquals(47, find(l, listOf(full), listOf(other)).single().confidence)
    }

    @Test fun `说过是的，下次同一个钟点直接记`() {
        val l = line(use("14 07:30", "14 12:10"), use("14 13:00", "14 23:30"))
        val first = find(l, listOf(full)).single()
        assertEquals(57, first.confidence)
        assertTrue(first.asking)
        val yes = Nap(day.minusDays(3), at("11 12:20"), at("11 13:05"), 57, real = true)
        val again = find(l, listOf(full), listOf(yes)).single()
        assertEquals(65, again.confidence)
        assertTrue(again.counted)
    }

    @Test fun `没有手机动没动的记录，最多问一句`() {
        val n = find(line(use("14 08:30", "14 13:30"), use("14 15:00", "14 23:40"), sensed = false), listOf(short)).single()
        assertEquals(60, n.confidence)
        assertTrue(n.asking)
        assertFalse(n.has(Nap.SENSED))
    }

    @Test fun `闹钟叫醒的，没有感知也认`() {
        val n = find(line(use("14 08:30", "14 13:20"), ring("14 14:00"), use("14 14:01", "14 23:40"), sensed = false), listOf(short)).single()
        assertEquals("13:30", hm(n.asleep))
        assertEquals("14:00", hm(n.woke))
        assertTrue(n.has(Nap.ALARM))
        assertTrue(n.counted)
    }

    @Test fun `熄着屏被拿着走了一阵，不是睡觉`() {
        assertTrue(find(line(use("14 08:30", "14 13:30"), carried("14 13:50", 15), use("14 14:30", "14 23:40")), listOf(short)).isEmpty())
    }

    @Test fun `来了消息屏幕亮一下，不打断这一觉`() {
        val parts = arrayOf(use("14 08:30", "14 13:30"), lit("14 14:10"), use("14 15:00", "14 23:40"))
        val n = find(line(*parts), listOf(short)).single()
        assertEquals("15:00", hm(n.woke))
        assertEquals(80, n.minutes)
        // 没有感知记录时按清醒处理
        assertTrue(find(line(*parts, sensed = false), listOf(short)).all { it.minutes < 50 })
    }

    @Test fun `刚醒来的和快睡觉的都不算`() {
        // 8:30 起床，8:50 到 9:50 的空档归入夜间
        assertTrue(find(line(use("14 08:30", "14 08:50"), use("14 09:50", "14 23:40")), listOf(short)).isEmpty())
        // 21:00 到 22:00 离睡觉太近
        assertTrue(find(line(use("14 08:30", "14 21:00"), use("14 22:00", "14 23:40")), listOf(short)).isEmpty())
    }

    @Test fun `夜里那一觉不会又记成午睡`() {
        val early = SleepNight(day, at("14 19:30"), at("14 19:45"), at("15 01:30"), confidence = 80)
        assertTrue(find(line(use("14 08:30", "14 19:30"), use("15 01:30", "15 01:50")), listOf(short, early)).isEmpty())
        // 中午才起床的，12:30 以前不算
        val late = night("14 04:00", "14 11:00")
        assertTrue(find(line(use("14 11:00", "14 11:20"), use("14 12:20", "14 23:40")), listOf(late)).isEmpty())
    }

    @Test fun `还没过完的那一段不下结论`() {
        assertTrue(find(line(use("14 08:30", "14 13:30"), until = "14 15:00"), listOf(short)).isEmpty())
    }

    @Test fun `睡够了的人白天四个多钟头没碰手机，是没带在身上`() {
        assertTrue(find(line(use("14 07:30", "14 12:00"), use("14 16:30", "14 23:30")), listOf(full)).isEmpty())
        assertTrue(find(line(use("14 07:30", "14 12:00"), use("14 15:30", "14 23:30")), listOf(full)).isEmpty())
        val n = find(line(use("14 07:30", "14 12:00"), use("14 14:30", "14 23:30")), listOf(full)).single()
        assertEquals(30 + 20 - 8 + 10, n.confidence)
        assertTrue(n.asking)
    }

    @Test fun `通宵以后白天补了六个钟头`() {
        val none = SleepNight(day.minusDays(1), at("14 07:00"), at("14 07:00"), at("14 07:00"), confidence = 70, flags = SleepNight.NONE)
        val n = find(line(use("14 06:00", "14 09:00"), use("14 15:00", "14 23:40")), listOf(none)).single()
        assertEquals("09:10", hm(n.asleep))
        assertEquals("15:00", hm(n.woke))
        assertEquals(80, n.confidence)
        assertTrue(n.counted)
    }

    @Test fun `关过机的那段不猜`() {
        val off = Use(listOf(Signal(at("14 13:40"), Signal.Kind.SHUTDOWN), Signal(at("14 14:50"), Signal.Kind.BOOT)), emptyList())
        assertTrue(find(line(use("14 08:30", "14 13:30"), off, use("14 15:00", "14 23:40")), listOf(short)).isEmpty())
    }

    @Test fun `自己说过的留着，没说过的换成新认的`() {
        fun nap(a: String, b: String, real: Boolean? = null, c: Int = 70) = Nap(day, at(a), at(b), c, real = real)
        val yes = nap("14 13:00", "14 14:00", true)
        val no = nap("14 16:00", "14 16:40", false)
        val stale = nap("14 10:00", "14 10:40")
        val found = listOf(nap("14 13:10", "14 14:05"), nap("14 16:05", "14 16:45"), nap("14 18:00", "14 18:30"))
        assertEquals(listOf(yes, no, found[2]), Naps.merge(listOf(stale, yes, no), found))
        assertEquals(mapOf(day to 60 + 30), Naps.minutes(listOf(yes, no, found[2])))
    }

    @Test fun `白天补的觉抵一部分欠的，最多一个半小时`() {
        val nights = (1L..3L).map { d -> SleepNight(day.minusDays(d), 0, at("14 01:00") - d * 86400, at("14 07:00") - d * 86400) } // 每晚六小时
        assertEquals(360, SleepStats.debt(nights.sortedBy { it.day }, need))
        val nap = Nap(day, at("14 13:00"), at("14 15:00"), 80) // 13 号那晚之后的白天睡了两小时
        assertEquals(360 - 90, SleepStats.debt(nights.sortedBy { it.day }, need, listOf(nap)))
        // 待确认的不抵扣
        assertEquals(360, SleepStats.debt(nights.sortedBy { it.day }, need, listOf(nap.copy(confidence = 50))))
        // 已否认的不抵扣
        assertEquals(360, SleepStats.debt(nights.sortedBy { it.day }, need, listOf(nap.copy(real = false))))
    }
}

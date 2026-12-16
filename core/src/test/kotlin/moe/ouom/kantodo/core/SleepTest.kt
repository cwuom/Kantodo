package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import moe.ouom.kantodo.core.Signal.Kind.APP
import moe.ouom.kantodo.core.Signal.Kind.APP_END
import moe.ouom.kantodo.core.Signal.Kind.BOOT
import moe.ouom.kantodo.core.Signal.Kind.LOCK
import moe.ouom.kantodo.core.Signal.Kind.PLUG
import moe.ouom.kantodo.core.Signal.Kind.SCREEN_OFF
import moe.ouom.kantodo.core.Signal.Kind.SCREEN_ON
import moe.ouom.kantodo.core.Signal.Kind.SHUTDOWN
import moe.ouom.kantodo.core.Signal.Kind.UNLOCK

class SleepTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 12, 14) // 周一晚上，第二天上班
    private val plan = SleepWindow(23 * 60, 7 * 60)
    private val habit = Habit.of(plan)

    private fun at(s: String) = LocalDateTime.parse(if (s.length <= 8) "2026-12-${s.take(2)}T${s.drop(3)}" else s).atZone(zone).toEpochSecond()
    private fun hm(t: Long) = SleepStats.hm(t, zone)

    /** 时间写成 "14 23:40"：14 号 23:40。 */
    private fun use(from: String, to: String, app: String = "bili") = listOf(
        Signal(at(from), SCREEN_ON), Signal(at(from) + 2, UNLOCK), Signal(at(from) + 3, APP, app),
        Signal(at(to), APP_END, app), Signal(at(to), SCREEN_OFF), Signal(at(to) + 1, LOCK),
    )

    private fun peek(from: String, seconds: Long) = listOf(Signal(at(from), SCREEN_ON), Signal(at(from) + seconds, SCREEN_OFF))

    private fun ring(from: String, seconds: Long = 40) = listOf(
        Signal(at(from), APP, "com.android.deskclock"), Signal(at(from) + 1, SCREEN_ON),
        Signal(at(from) + seconds, APP_END, "com.android.deskclock"), Signal(at(from) + seconds, SCREEN_OFF),
    )

    private fun line(vararg parts: List<Signal>, from: String = "14 08:00", until: String = "15 20:00", focus: List<LongRange> = emptyList()) =
        Sleep.timeline(parts.flatMap { it }, focus, at(from), at(until))

    private fun find(line: Timeline, d: LocalDate = day, h: Habit = habit, p: SleepWindow? = plan) = Sleep.detect(d, line, h, p, Sleep.need(p), zone)

    private val evening = use("14 19:00", "14 23:40")
    private val morning = use("15 07:00", "15 07:30")
    private val daytime = use("15 12:00", "15 19:00")

    @Test fun `普通的一晚`() {
        val n = find(line(evening, ring("15 07:00"), use("15 07:01", "15 07:30"), daytime)).night!!
        assertEquals("23:40", hm(n.down))
        assertEquals("23:52", hm(n.asleep))
        assertEquals("07:00", hm(n.woke))
        assertEquals(428, n.minutes)
        assertTrue(n.has(SleepNight.ALARM))
        assertEquals(40, n.lateMin)
        assertEquals(listOf(AppUse("bili", 90)), n.apps)
        assertEquals(100, n.confidence)
        assertEquals(52, n.lateBy(zone))
    }

    @Test fun `白天手机落在家里不算睡觉`() {
        // 夜间 4 小时，下午有 5 小时空档
        val n = find(line(use("14 19:00", "15 02:00"), use("15 06:00", "15 12:30"), use("15 17:30", "15 19:00"))).night!!
        assertEquals("02:12", hm(n.asleep))
        assertEquals("06:00", hm(n.woke))
    }

    @Test fun `夜里睡得短，白天手机一整天没碰，不能连成一觉`() {
        // 3:00 睡，7:00 起，之后手机放到 17:30
        val n = find(line(use("14 19:00", "15 03:00"), use("15 07:00", "15 07:30"), use("15 17:30", "15 19:00"))).night!!
        assertEquals("03:12", hm(n.asleep))
        assertEquals("07:00", hm(n.woke))
        assertFalse(n.has(SleepNight.EST_WAKE))
        assertEquals(228, n.minutes)
    }

    @Test fun `半夜醒来看手机还是同一觉`() {
        val n = find(line(evening, use("15 03:10", "15 03:16", "wechat"), morning, daytime)).night!!
        assertEquals("23:52", hm(n.asleep))
        assertEquals("07:00", hm(n.woke))
        assertEquals(listOf(Wake(at("15 03:10"), 6, Awake.USE, "wechat")), n.wakes)
        assertEquals(11, n.awakeMin)
        assertEquals(428 - 11, n.minutes)
    }

    @Test fun `躺下又拿起手机是还没睡`() {
        // 22:30 放下，23:15 又使用 25 分钟
        val n = find(line(use("14 19:00", "14 22:30"), use("14 23:15", "14 23:40"), morning, daytime)).night!!
        assertEquals("23:52", hm(n.asleep))
        assertTrue(n.wakes.isEmpty())
    }

    @Test fun `通知点亮屏幕不算醒`() {
        val n = find(line(evening, peek("15 01:00", 8), peek("15 02:30", 9), peek("15 04:00", 6), morning, daytime)).night!!
        assertTrue(n.wakes.isEmpty())
        assertEquals(428, n.minutes)
    }

    @Test fun `锁着屏看了一眼算醒过一下`() {
        val n = find(line(evening, peek("15 04:00", 35), morning, daytime)).night!!
        assertEquals(listOf(Wake(at("15 04:00"), 1, Awake.GLANCE)), n.wakes)
        assertEquals(427, n.minutes)
    }

    @Test fun `一整晚都在用就是没睡`() {
        val all = (0 until 34).map { k -> at("14 19:00") + k * 2400L }.map { t -> listOf(Signal(t, SCREEN_ON), Signal(t + 2, UNLOCK), Signal(t + 1500, SCREEN_OFF), Signal(t + 1501, LOCK)) }
        val d = find(line(*all.toTypedArray(), until = "15 20:00"))
        assertTrue(d.night!!.none)
        assertEquals(0, d.night!!.minutes)
        // 天亮前不下结论
        assertEquals(Detection(null, true), find(line(*all.toTypedArray(), until = "15 05:00")))
    }

    @Test fun `很早就放下手机按计划时间估`() {
        val n = find(line(use("14 18:00", "14 20:00"), morning, daytime)).night!!
        assertEquals("23:00", hm(n.asleep))
        assertEquals("07:00", hm(n.woke))
        assertTrue(n.has(SleepNight.EST_ONSET))
        assertTrue(n.confidence <= 75)
        // 早一小时放下算早睡
        val early = find(line(use("14 18:00", "14 22:00"), morning, daytime)).night!!
        assertEquals("22:12", hm(early.asleep))
        assertFalse(early.has(SleepNight.EST_ONSET))
    }

    @Test fun `起来很久才碰手机的估一个醒来时间`() {
        val n = find(line(use("14 19:00", "15 00:30"), use("15 13:00", "15 19:00"))).night!!
        assertEquals("00:42", hm(n.asleep))
        assertEquals("08:42", hm(n.woke))
        assertTrue(n.has(SleepNight.EST_WAKE))
    }

    @Test fun `还没醒就先等着`() {
        assertEquals(Detection(null, true), find(line(evening, until = "15 06:30")))
        // 半夜休息一个多小时后继续使用
        assertEquals(Detection(null, true), find(line(use("14 19:00", "14 22:00"), use("14 23:30", "15 02:00"), until = "15 02:00")))
        assertNotNull(find(line(evening, use("15 07:00", "15 07:05"), until = "15 07:05")).night)
    }

    @Test fun `闹钟响了又睡回去`() {
        val n = find(line(evening, ring("15 07:00"), use("15 07:35", "15 07:50"), daytime)).night!!
        assertEquals("07:35", hm(n.woke))
        assertTrue(n.has(SleepNight.SNOOZE))
        assertFalse(n.has(SleepNight.ALARM))
        assertEquals(listOf(Awake.ALARM), n.wakes.map { it.kind })
    }

    @Test fun `睡前插充电线说明那时候还醒着`() {
        val n = find(line(use("14 19:00", "14 22:00"), listOf(Signal(at("14 23:30"), PLUG)), morning, daytime)).night!!
        assertEquals("23:42", hm(n.asleep))
        assertTrue(n.wakes.isEmpty())
    }

    @Test fun `专注的时候没碰手机也不算睡`() {
        val focus = listOf(at("14 21:00")..at("14 23:30"))
        val n = find(line(use("14 19:00", "14 21:00"), morning, daytime, focus = focus)).night!!
        assertEquals("23:42", hm(n.asleep))
    }

    @Test fun `夜里关机也认得出来`() {
        val n = find(line(use("14 19:00", "14 23:30"), listOf(Signal(at("14 23:31"), SHUTDOWN), Signal(at("15 07:10"), BOOT)), use("15 07:11", "15 07:30"), daytime)).night!!
        assertTrue(n.has(SleepNight.BLIND))
        assertEquals("07:11", hm(n.woke))
        assertTrue(n.confidence <= 80)
    }

    @Test fun `白天关机不算睡觉`() {
        // 夜间正常，次日 9:30 到傍晚关机，不算补觉
        val day2 = listOf(Signal(at("15 09:30"), SHUTDOWN), Signal(at("15 17:40"), BOOT)) + use("15 17:41", "15 19:00")
        val n = find(line(evening, morning, use("15 08:00", "15 09:29"), day2)).night!!
        assertEquals("23:52", hm(n.asleep))
        assertEquals("07:00", hm(n.woke))
        // 没有前一晚记录时不用关机时段代替
        assertNull(find(line(use("15 08:00", "15 09:29"), day2, from = "15 08:00")).night)
    }

    @Test fun `中间醒了一个多钟头算一觉分两段`() {
        val n = find(line(use("14 19:00", "15 00:30"), use("15 03:30", "15 05:00"), use("15 09:00", "15 09:30"), daytime)).night!!
        assertEquals("00:42", hm(n.asleep))
        assertEquals("09:00", hm(n.woke))
        assertEquals(90, n.wakes.single().minutes)
        assertEquals(498 - 95, n.minutes)
    }

    @Test fun `天亮才睡也记在前一天`() {
        val n = find(line(use("14 19:00", "15 05:00"), use("15 13:00", "15 19:00"))).night!!
        assertEquals("05:12", hm(n.asleep))
        assertEquals("13:00", hm(n.woke))
        assertEquals(day, n.day)
        // 同一觉不会归到第二天
        val next = find(line(use("14 19:00", "15 05:00"), use("15 13:00", "15 23:50"), use("16 07:00", "16 07:30"), use("16 12:00", "16 19:00"), until = "16 20:00"), day.plusDays(1)).night!!
        assertEquals("00:02", hm(next.asleep))
    }

    @Test fun `灰屏时被一分钟一分钟锁掉的那种用法`() {
        // 23:00 后每两分钟解锁一次并被锁屏，持续到 0:20
        val bursts = (0 until 40).map { k -> at("14 23:00") + k * 120L }.map { t -> listOf(Signal(t, SCREEN_ON), Signal(t + 2, UNLOCK), Signal(t + 3, APP, "douyin"), Signal(t + 62, SCREEN_OFF), Signal(t + 63, LOCK)) }
        val n = find(line(use("14 19:00", "14 22:58"), *bursts.toTypedArray(), morning, daytime)).night!!
        assertEquals("00:31", hm(n.asleep))
        assertEquals(41, n.lateMin)
        assertEquals("douyin", n.apps.first().app)
    }

    @Test fun `没设锁屏的手机`() {
        fun on(from: String, to: String) = listOf(Signal(at(from), SCREEN_ON), Signal(at(from) + 1, APP, "bili"), Signal(at(to), SCREEN_OFF))
        val l = line(on("14 19:00", "14 23:40"), peek("15 03:00", 8), on("15 07:00", "15 07:30"), on("15 12:00", "15 19:00"))
        assertFalse(l.keyguard)
        val n = find(l).night!!
        assertEquals("23:52", hm(n.asleep))
        assertTrue(n.wakes.isEmpty())
        assertEquals(90, n.confidence)
    }

    @Test fun `整天没碰手机就不猜`() {
        assertNull(find(line(use("14 09:00", "14 10:00"), use("15 19:00", "15 19:30"))).night)
        // 记录从半夜开始时不推测
        assertNull(find(line(morning, daytime, from = "15 02:00")).night)
    }

    @Test fun `作息是学出来的`() {
        // 习惯 2:00 睡 9:00 起
        val past = (1L..10L).map { k ->
            val d = day.minusDays(k)
            SleepNight(d, Sleep.clock(d, 110, zone), Sleep.clock(d, 120 + (k % 3).toInt() * 10, zone), Sleep.clock(d, 9 * 60, zone))
        }
        val h = Habit.learn(past, plan, zone)
        assertTrue(Sleep.turn(h.onset - 120) in 0..40, "onset ${h.onset}")
        assertTrue(Sleep.turn(h.wake - 9 * 60) in -40..0, "wake ${h.wake}")
        assertTrue(h.asleep(5 * 60) > 0.9)
        assertTrue(h.asleep(15 * 60) < 0.25)
        // 22:00 到 1:00 的空档不算睡眠
        val l = line(use("14 19:00", "14 22:00"), use("15 01:00", "15 02:10"), use("15 09:10", "15 09:30"), daytime)
        assertEquals("02:22", hm(find(l, h = h).night!!.asleep))
        // 样本少时不采用
        assertEquals(habit.onset, Habit.learn(past.take(2), plan, zone).onset)
    }

    @Test fun `改过的和标了不算的不会被覆盖`() {
        val l = line(evening, morning, daytime)
        val edited = SleepNight(day, 0, at("14 22:00"), at("15 06:00"), edited = true)
        assertTrue(Sleep.scan(listOf(day), l, listOf(edited), plan, 480, zone).isEmpty())
        assertEquals(listOf(day), Sleep.scan(listOf(day.minusDays(3), day), l, emptyList(), plan, 480, zone).map { it.day })
    }

    @Test fun `打分和欠的觉`() {
        val good = SleepNight(day, at("14 22:50"), at("14 23:02"), at("15 07:00"), planBed = plan.bed, planWake = plan.wake)
        assertEquals(NightScore.FULL, SleepStats.score(good, 480, null, zone))
        // 2:00 睡 5 小时，睡前使用 1 小时，夜间醒两次
        val bad = SleepNight(day, at("15 01:50"), at("15 02:00"), at("15 07:10"), listOf(Wake(at("15 04:00"), 5, Awake.USE), Wake(at("15 05:00"), 3, Awake.USE)), 14, 70, planBed = plan.bed, planWake = plan.wake)
        val s = SleepStats.score(bad, 480, null, zone)
        assertEquals(NightScore(10, 0, 10, 0), s)
        assertEquals(0, SleepStats.score(SleepNight(day, 0, 0, 0, flags = SleepNight.NONE), 480, null, zone).total)
        assertEquals(184 + 120 - 30, SleepStats.debt(listOf(bad, bad.copy(day = day.plusDays(1), asleep = at("15 02:00"), woke = at("15 08:14"), awakeMin = 14), good.copy(asleep = at("14 22:00"))), 480))
    }

    private fun night(d: LocalDate, asleep: Int, woke: Int, late: Int = 0, apps: List<AppUse> = emptyList(), wakes: List<Wake> = emptyList()) =
        SleepNight(d, Sleep.clock(d, asleep, zone), Sleep.clock(d, asleep, zone), Sleep.clock(d, woke, zone), wakes, lateMin = late, apps = apps, planBed = plan.bed, planWake = plan.wake)

    @Test fun `一段时间的报告和建议`() {
        // 12 月 1 日是周二，工作日 1 点多睡 7 点起，周末 3 点睡 11 点起
        val first = LocalDate.of(2026, 12, 1)
        val nights = (0L until 14L).map { k ->
            val d = first.plusDays(k)
            if (Sleep.free(d)) night(d, 3 * 60, 11 * 60, 90, listOf(AppUse("bili", 60)))
            else night(d, 60 + (k % 3).toInt() * 20, 7 * 60, 60, if (k % 2 == 0L) listOf(AppUse("bili", 45)) else emptyList())
        }
        val r = SleepStats.report(nights, Period(first, first.plusDays(13)), 480, emptyList(), zone)
        assertEquals(14, r.nights.size)
        assertEquals(0, r.onTime)
        assertEquals(14, r.planned)
        assertTrue(r.average!! in 360..400, "avg ${r.average}")
        assertTrue(r.jetlag!! in 150..200, "jetlag ${r.jetlag}")
        assertTrue(r.regularity!! in 40..90, "sri ${r.regularity}")
        assertTrue(r.debt > 300)
        assertEquals("bili", r.apps.first().app)
        assertTrue(r.late!! >= 60)
        assertNotNull(r.chronotype)
        assertEquals("晚睡晚起型", SleepStats.type(r.chronotype!!))
        val tips = SleepStats.advice(r) { if (it == "bili") "哔哩哔哩" else it }
        assertEquals(3, tips.size)
        assertTrue(tips.any { "少睡了" in it.text }, tips.toString())
        assertTrue(tips.any { "哔哩哔哩" in it.text }, tips.toString())
        // 作息完全一致时规律指数为满分
        val steady = (0L until 10L).map { night(first.plusDays(it), 23 * 60, 7 * 60) }
        val g = SleepStats.report(steady, Period(first, first.plusDays(9)), 480, emptyList(), zone)
        assertEquals(100, g.regularity)
        assertEquals(10, g.onTime)
        assertEquals(10, g.streak)
        assertEquals(0, g.debt)
        assertEquals(listOf("已经连着 10 晚按时睡了，今晚别断。"), SleepStats.advice(g).map { it.text })
    }

    @Test fun `睡得少第二天缺得多`() {
        val first = LocalDate.of(2026, 12, 1)
        val nights = (0L until 10L).map { k -> if (k % 2 == 0L) night(first.plusDays(k), 3 * 60, 7 * 60) else night(first.plusDays(k), 23 * 60, 7 * 60) }
        fun entry(d: LocalDate, i: Int, o: Outcome) = Entry("$d$i", "t$i", "t$i", "事 $i", d, null, o, false, false)
        val entries = (0L until 10L).flatMap { k -> (0..2).map { i -> entry(first.plusDays(k + 1), i, if (k % 2 == 0L && i < 2) Outcome.MISSED else Outcome.ON_TIME) } }
        val r = SleepStats.report(nights, Period(first, first.plusDays(9)), 480, entries, zone)
        assertEquals(NextDay(67, 0, 5), r.nextDay)
        assertTrue(SleepStats.advice(r).any { "缺勤率 67%" in it.text })
    }

    @Test fun `今晚几点睡`() {
        val now = LocalDateTime.parse("2026-12-15T20:00")
        // 没有欠账时按设定时间
        assertEquals(LocalDateTime.parse("2026-12-15T22:45"), SleepStats.tonight(now, plan, 480, 0, null)!!.bed)
        // 次日 6:00 闹钟
        val t = SleepStats.tonight(now, plan, 450, 200, LocalDateTime.parse("2026-12-16T06:00"))!!
        assertEquals(LocalDateTime.parse("2026-12-15T21:45"), t.bed)
        assertTrue(t.byAlarm)
        assertEquals(30, t.extra)
        // 15:00 的闹钟不是起床闹钟
        assertFalse(SleepStats.tonight(now, plan, 480, 0, LocalDateTime.parse("2026-12-16T15:00"))!!.byAlarm)
        assertNull(SleepStats.tonight(now, null, 480, 0, null))
        // 22:00 计算、次日 5:30 闹钟，已过上床时间则从现在算
        val ten = LocalDateTime.parse("2026-12-15T22:00")
        val late = SleepStats.tonight(ten, plan, 480, 0, LocalDateTime.parse("2026-12-16T05:30"))!!
        assertEquals(ten, late.bed)
        assertTrue(late.late)
        assertEquals("现在躺下，能睡 7 小时 15 分，明早 05:30 有闹钟", SleepStats.evening(late))
    }

    @Test fun `早上那一句`() {
        val n = SleepNight(day, at("15 00:30"), at("15 00:42"), at("15 07:05"), lateMin = 48, apps = listOf(AppUse("bili", 40)), planBed = plan.bed, planWake = plan.wake)
        assertEquals("昨晚 00:42 睡着，07:05 醒，睡了 6 小时 23 分，比该睡的少 1 小时 37 分，比计划晚 1 小时 42 分，过了点还用了 48 分钟手机，主要是哔哩哔哩。", SleepStats.morning(n, 480, zone) { "哔哩哔哩" })
    }

    @Test fun `不算的晚上进归档，放回来又算上`() {
        val first = LocalDate.of(2026, 12, 7)
        val nights = (0L until 5L).map { night(first.plusDays(it), 23 * 60 + 30, 7 * 60) }
        val period = Period(first, first.plusDays(4))
        val all = SleepStats.report(nights, period, 480, emptyList(), zone)
        assertEquals(0, all.archived)
        assertEquals(5, all.nights.size)
        // 归档两晚
        val some = nights.mapIndexed { i, n -> if (i == 1 || i == 3) n.copy(skipped = true) else n }
        val less = SleepStats.report(some, period, 480, emptyList(), zone)
        assertEquals(2, less.archived)
        assertEquals(3, less.nights.size)
        assertTrue(less.nights.none { it.day == first.plusDays(1) || it.day == first.plusDays(3) })
        // 恢复一晚
        val back = SleepStats.report(some.map { if (it.day == first.plusDays(1)) it.copy(skipped = false) else it }, period, 480, emptyList(), zone)
        assertEquals(1, back.archived)
        assertEquals(4, back.nights.size)
    }
}

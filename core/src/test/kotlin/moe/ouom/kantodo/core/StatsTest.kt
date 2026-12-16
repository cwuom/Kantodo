package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class StatsTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 15) // 星期二
    private fun ms(s: String) = LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
    private val old = ms("2026-11-01T09:00")
    private val daily = Task("a", "背单词", date = today.minusDays(3), time = LocalTime.of(20, 0), repeat = Repeat(RepeatUnit.DAY), createdAt = old)

    @Test fun `漏掉的每一次都记下来`() {
        val now = today.atTime(9, 0)
        val rolled = Series.roll(daily, now)
        assertEquals(today, rolled.date)
        val marks = Attendance.passed(daily, rolled.date!!.atTime(20, 0), zone)
        assertEquals(listOf(today.minusDays(3), today.minusDays(2), today.minusDays(1)), marks.map { it.day })
        assertTrue(marks.all { it.outcome == Outcome.MISSED && it.series == "a" })
        assertEquals(3, marks.map { it.id }.distinct().size)
        val work = daily.copy(date = LocalDate.of(2026, 12, 11), repeat = Repeat.WORKING)
        assertEquals(listOf("2026-12-11", "2026-12-14"), Attendance.passed(work, today.atTime(20, 0), zone).map { it.day.toString() })
        assertEquals(emptyList(), Attendance.passed(daily.copy(createdAt = ms("2026-12-15T08:00")), today.atTime(20, 0), zone))
    }

    @Test fun `按时、补做、缺勤分得清`() {
        fun one(id: String, day: Int, done: String?) = Task(id, id, date = today.minusDays(day.toLong()), time = LocalTime.of(10, 0), createdAt = old, doneAt = done?.let(::ms))
        val list = listOf(one("按时", 1, "2026-12-14T10:20"), one("提前", 1, "2026-12-13T10:20"), one("拖到晚上", 1, "2026-12-14T22:30"), one("隔天补", 2, "2026-12-14T10:00"), one("没做", 3, null), one("今天的", 0, null))
        val e = Attendance.entries(list, emptyList(), today, zone).associateBy { it.title }
        assertEquals(Outcome.ON_TIME, e.getValue("按时").outcome)
        assertEquals(Outcome.ON_TIME, e.getValue("提前").outcome)
        assertEquals(Outcome.LATE, e.getValue("隔天补").outcome)
        assertEquals(Outcome.MISSED, e.getValue("没做").outcome)
        assertTrue(e.getValue("没做").open)
        assertFalse("今天的" in e)
        assertTrue(Attendance.punctual(e.getValue("按时")))
        assertFalse(Attendance.punctual(e.getValue("拖到晚上")))
        assertEquals(720, e.getValue("拖到晚上").delayMin)
        assertEquals(emptyList(), Attendance.entries(listOf(one("旧日程", 5, null).copy(createdAt = ms("2026-12-15T08:00"))), emptyList(), today, zone))
        val r = Stats.report(e.values.toList(), emptyList(), emptyList(), Period.last(7, today), zone)
        assertEquals(Count(3, 1, 1), r.count)
        assertEquals(20, r.count.absence)
        assertEquals(2 to 4, r.punctual to r.timed)
    }

    private fun mark(title: String, day: Long, o: Outcome, hour: Int = 20, hourly: Boolean = false) =
        Mark("$title@$day", title, title, title, today.minusDays(day), LocalTime.of(hour, 0), o, hourly = hourly)

    private fun report(vararg m: Mark, days: Int = 30) = Stats.report(Attendance.entries(emptyList(), m.toList(), today, zone), emptyList(), emptyList(), Period.last(days, today), zone)

    @Test fun `请假和改期不算缺勤，按小时的单独算`() {
        val r = report(
            mark("跑步", 1, Outcome.MISSED), mark("跑步", 2, Outcome.LEAVE), mark("跑步", 3, Outcome.MISSED), mark("跑步", 4, Outcome.LATE), mark("跑步", 5, Outcome.MOVED),
            mark("喝水", 1, Outcome.MISSED, 9, true), mark("喝水", 2, Outcome.MISSED, 11, true),
        )
        assertEquals(Count(0, 1, 2, 1, 1), r.count)
        assertEquals(67, r.count.absence)
        val run = r.items.single { it.title == "跑步" }
        assertEquals(2, run.missing)  // // 中间请假不中断连续缺勤
        assertEquals(0, run.streak)
        assertEquals(listOf(Outcome.LATE, Outcome.MISSED, Outcome.LEAVE, Outcome.MISSED), run.recent)
        assertTrue(r.items.single { it.title == "喝水" }.hourly)
        assertNull(report().count.absence)
    }

    @Test fun `和上一段比`() {
        val r = report(
            mark("a", 1, Outcome.MISSED), mark("b", 2, Outcome.ON_TIME), mark("c", 3, Outcome.ON_TIME), mark("d", 4, Outcome.ON_TIME),
            mark("a", 8, Outcome.MISSED), mark("b", 9, Outcome.MISSED), mark("c", 10, Outcome.ON_TIME), mark("d", 13, Outcome.ON_TIME), mark("e", 14, Outcome.MISSED), days = 7,
        )
        assertEquals(25 to 50, r.count.absence to r.before.absence)
        assertEquals(-25, r.change)
        assertEquals(7, r.days.size)
    }

    @Test fun `一段一段往前翻，再翻回来`() {
        val week = Period.last(7, today)
        assertEquals(Period(LocalDate.of(2026, 12, 9), today), week)
        assertNull(week.next(today))
        assertEquals(Period(LocalDate.of(2026, 12, 2), LocalDate.of(2026, 12, 8)), week.back(today))
        assertEquals(week, week.back(today).back(today).next(today)!!.next(today))
        // 不会翻到未来
        assertEquals(week, Period(LocalDate.of(2026, 12, 4), LocalDate.of(2026, 12, 10)).next(today))
        // 按月翻页时长度可变
        val month = Period.month(YearMonth.of(2026, 12), today)
        assertEquals(Period(LocalDate.of(2026, 12, 1), today), month)
        val nov = month.back(today, monthly = true)
        assertEquals(Period(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)), nov)
        assertEquals(LocalDate.of(2026, 10, 31), nov.back(today, monthly = true).to)
        assertEquals(month, nov.back(today, monthly = true).next(today, monthly = true)!!.next(today, monthly = true))
    }

    @Test fun `月初的近七天按天翻，不当成本月`() {
        val seventh = LocalDate.of(2026, 12, 7)
        val week = Period.last(7, seventh)
        assertEquals(Period(LocalDate.of(2026, 12, 1), seventh), week)
        val before = week.back(seventh)
        assertEquals(Period(LocalDate.of(2026, 11, 24), LocalDate.of(2026, 11, 30)), before)
        assertEquals(Period(LocalDate.of(2026, 11, 17), LocalDate.of(2026, 11, 23)), before.back(seventh))
        assertEquals(week, before.next(seventh))
        // 同一区间，选择“本月”时才按月翻
        val month = Period.month(YearMonth.of(2026, 12), seventh)
        assertEquals(week, month)
        val nov = month.back(seventh, monthly = true)
        assertEquals(Period(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 30)), nov)
        assertEquals(month, nov.next(seventh, monthly = true))
        // 恰好等于整月的 30 天仍按天翻
        assertEquals(Period(LocalDate.of(2026, 10, 2), LocalDate.of(2026, 10, 31)), nov.back(seventh))
    }

    @Test fun `看以前的一段，不掺后来的事`() {
        val all = Attendance.entries(emptyList(), listOf(mark("跑步", 1, Outcome.MISSED), mark("跑步", 2, Outcome.MISSED), mark("跑步", 9, Outcome.ON_TIME), mark("跑步", 10, Outcome.ON_TIME), mark("跑步", 11, Outcome.MISSED)), today, zone)
        val r = Stats.report(all, emptyList(), emptyList(), Period.last(7, today).back(today), zone)
        assertEquals(Count(2, 0, 1), r.count)
        assertEquals(2, r.items.single().streak)
        assertEquals(2, r.fullDays)
        assertEquals(3, r.entries.size)
    }

    @Test fun `全勤天数跳过没安排的日子`() {
        val r = report(mark("a", 0, Outcome.ON_TIME), mark("a", 1, Outcome.ON_TIME), mark("a", 4, Outcome.ON_TIME), mark("a", 5, Outcome.MISSED), mark("b", 5, Outcome.ON_TIME), mark("a", 6, Outcome.ON_TIME))
        assertEquals(3, r.fullDays)
        assertEquals(3, r.bestFullDays)
    }

    @Test fun `找得出最容易缺的时段`() {
        // 12 月 11、4 日，11 月 27、20 日都是周五
        val r = report(mark("跑步", 4, Outcome.MISSED), mark("跑步", 11, Outcome.MISSED), mark("跑步", 18, Outcome.MISSED), mark("跑步", 25, Outcome.ON_TIME), mark("读书", 1, Outcome.MISSED))
        assertEquals(DayOfWeek.FRIDAY to DayPart.EVENING, r.worst!!.day to r.worst!!.part)
        val tips = Stats.advice(r)
        val text = tips.map { it.text }
        assertEquals(listOf(Fix.Edit("跑步"), Fix.At(DayOfWeek.FRIDAY, DayPart.EVENING)), tips.map { it.fix })
        assertTrue(text.any { "连着 3 次" in it } && text.any { "周五晚上最容易缺，4 次里缺了 3 次" in it }, text.toString())
        assertEquals(DayPart.EVENING, DayPart.of(LocalTime.of(1, 0)))
        // 样本不足不下结论
        assertNull(report(mark("a", 4, Outcome.MISSED)).worst)
    }

    @Test fun `提醒里的那句话`() {
        val task = Task("跑步", "跑步", date = today, repeat = Repeat(RepeatUnit.DAY))
        fun say(vararg o: Outcome) = Stats.pressure(Attendance.entries(emptyList(), o.mapIndexed { i, x -> mark("跑步", i + 1L, x) }, today, zone), task)
        assertEquals("已经连着 2 次没做了。", say(Outcome.MISSED, Outcome.MISSED, Outcome.ON_TIME))
        assertEquals("上次没做，这次别再缺。", say(Outcome.MISSED, Outcome.ON_TIME))
        assertEquals("已经连续 3 次，别断在今天。", say(Outcome.ON_TIME, Outcome.LEAVE, Outcome.LATE, Outcome.ON_TIME))
        assertNull(say(Outcome.ON_TIME))
        assertNull(say())
    }

    @Test fun `周报`() {
        val e = Attendance.entries(emptyList(), listOf(mark("跑步", 1, Outcome.MISSED), mark("跑步", 2, Outcome.MISSED), mark("背单词", 1, Outcome.ON_TIME), mark("背单词", 2, Outcome.ON_TIME), mark("背单词", 3, Outcome.ON_TIME)), today, zone)
        val b = assertNotNull(Stats.weekly(e, emptyList(), emptyList(), today, 10, zone))
        assertEquals("上周缺勤率 40%，目标是 10%", b.title)
        assertTrue("缺得最多：跑步，2 次缺 2 次" in b.lines && "最稳：背单词，连续 3 次" in b.lines, b.lines.toString())
        assertNull(Stats.weekly(emptyList(), emptyList(), emptyList(), today, 10, zone))
    }

    @Test fun `补签有期限`() {
        fun e(day: Long) = Attendance.entries(emptyList(), listOf(mark("a", day, Outcome.MISSED)), today, zone).single()
        assertTrue(Attendance.canMakeUp(e(2), today))
        assertFalse(Attendance.canMakeUp(e(3), today))
        assertTrue(Attendance.canLeave(e(7), today))
        assertFalse(Attendance.canLeave(e(8), today))
    }

    @Test fun `从守护日志读出每晚`() {
        val log = """
            12-13 22:10:00 强制锁屏（已亮屏 60s）
            12-13 23:00:01 锁定（sleep），剩余 28800s，原设置 on=null mode=null
            12-13 23:04:10 强制锁屏（已亮屏 60s）
            12-14 00:31:10 强制锁屏（已亮屏 61s）
            12-14 00:40:00 守护进程启动 pid=1
            12-14 00:40:01 恢复锁定，剩余 20000s
            12-14 00:52:30 强制锁屏（已亮屏 60s）
            12-14 07:00:00 到点恢复
            12-14 15:00:00 锁定（manual），剩余 1800s，原设置 on=null mode=null
            12-14 15:10:00 强制锁屏（已亮屏 60s）
            12-14 23:00:01 锁定（sleep），剩余 28800s，原设置 on=null mode=null
            12-15 07:00:00 到点恢复
            乱七八糟的一行
        """.trimIndent()
        assertEquals(listOf(Night(LocalDate.of(2026, 12, 13), 3, 181, LocalTime.of(0, 52)), Night(LocalDate.of(2026, 12, 14), 0, 0, null)), NightLog.parse(log, today))
        // 跨年
        assertEquals(2026, NightLog.parse("12-31 23:00:01 锁定（sleep），剩余 1s", LocalDate.of(2027, 1, 1)).single().day.year)
    }

    @Test fun `明细表防公式`() {
        val text = Stats.csv(Attendance.entries(emptyList(), listOf(mark("=1+1", 1, Outcome.MISSED)), today, zone))
        assertTrue(text.startsWith("﻿日期,") && "'=1+1,缺勤" in text, text)
    }
}

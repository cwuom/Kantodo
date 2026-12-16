package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class WorkdayTest {
    private fun d(s: String) = LocalDate.parse(s)
    private fun days(y: Int) = generateSequence(LocalDate.of(y, 1, 1)) { it.plusDays(1) }.takeWhile { it.year == y }
    private fun Repeat.run(from: String, n: Int) = generateSequence(firstOnOrAfter(d(from))) { nextDate(it) }.take(n).map { it.toString() }.toList()

    @Test fun `放假表没有抄错`() {
        for ((year, off) in listOf(2026 to 33, 2027 to 29)) {
            // 365 天减去 104 天周末和 13 天法定节日，调休不改变总数
            assertEquals(248, days(year).count(WorkCalendar::workday), "$year 年的工作日")
            assertEquals(off, days(year).count { WorkCalendar.holiday(it) != null }, "$year 年的假期")
            for (x in days(year).filter(WorkCalendar::makeup)) {
                assertTrue(x.dayOfWeek >= DayOfWeek.SATURDAY, "$x 调休应该在周末")
                assertNull(WorkCalendar.holiday(x), "$x")
            }
        }
        assertEquals("春节", WorkCalendar.holiday(d("2027-02-06"))?.name)
    }

    @Test fun `没公布的年份按法定节日当天算`() {
        assertEquals("春节", WorkCalendar.holiday(d("2028-01-25"))?.name) // 除夕
        assertEquals("清明", WorkCalendar.holiday(d("2028-04-04"))?.name)
        assertFalse(WorkCalendar.workday(d("2028-10-03")))
        assertTrue(WorkCalendar.workday(d("2028-10-04")))
        assertTrue(days(2060).any { WorkCalendar.holiday(it)?.name == "国庆" })
    }

    @Test fun `工作日跟着调休走`() {
        assertEquals(listOf("2026-12-31", "2027-01-04", "2027-01-05"), Repeat.WORKING.run("2026-12-31", 3))
        assertEquals(listOf("2027-01-29", "2027-01-31", "2027-02-01"), Repeat.WORKING.run("2027-01-29", 3))
        assertEquals(listOf("2027-02-04", "2027-02-14", "2027-02-15"), Repeat.WORKING.run("2027-02-04", 3))
        assertEquals(listOf("2026-12-26", "2026-12-27", "2027-01-01", "2027-01-02", "2027-01-03", "2027-01-09"), Repeat.RESTING.run("2026-12-21", 6))
        // 每三天一次，遇假期顺延后从顺延的日期继续
        assertEquals(listOf("2026-12-25", "2026-12-28", "2026-12-31", "2027-01-04", "2027-01-07"), Repeat(RepeatUnit.DAY, 3, except = Except.REST).run("2026-12-25", 5))
    }

    @Test fun `每周的事碰上放假`() {
        val friday = Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.FRIDAY), except = Except.REST)
        assertEquals(listOf("2026-12-25", "2027-01-08"), friday.run("2026-12-25", 2))
        assertEquals(listOf("2026-12-25", "2027-01-04", "2027-01-08"), friday.copy(shift = Shift.LATER).run("2026-12-25", 3))
        assertEquals(listOf("2026-12-25", "2026-12-31", "2027-01-08"), friday.copy(shift = Shift.EARLIER).run("2026-12-25", 3))
        // 隔周规则顺延后不影响单双周
        assertEquals(listOf("2026-12-18", "2027-01-04", "2027-01-15", "2027-01-29"), friday.copy(every = 2, shift = Shift.LATER).run("2026-12-18", 4))
        // 春节期间积压的只补一次
        val three = Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), except = Except.REST, shift = Shift.LATER)
        assertEquals(listOf("2027-02-03", "2027-02-14", "2027-02-15", "2027-02-17"), three.run("2027-02-03", 4))
    }

    @Test fun `每月的事碰上放假`() {
        val m = Repeat(RepeatUnit.MONTH, monthDays = setOf(15), except = Except.REST)
        assertEquals(listOf("2027-04-15", "2027-05-17", "2027-06-15"), m.copy(shift = Shift.LATER).run("2027-04-01", 3))
        assertEquals(listOf("2027-04-15", "2027-05-14", "2027-06-15"), m.copy(shift = Shift.EARLIER).run("2027-04-01", 3))
        assertEquals(listOf("2027-04-15", "2027-06-15"), m.run("2027-04-01", 2))
        val first = Repeat(RepeatUnit.MONTH, monthDays = setOf(1), except = Except.REST, shift = Shift.EARLIER)
        assertEquals(listOf("2026-12-31", "2027-02-01", "2027-03-01", "2027-04-01", "2027-04-30", "2027-06-01"), first.run("2026-12-20", 6))
        assertEquals(listOf("2026-12-31", "2027-03-01", "2027-04-30", "2027-07-01"), first.copy(every = 2).run("2026-12-20", 4))
    }

    @Test fun `按小时重复也会跳过假期`() {
        val r = Repeat(RepeatUnit.HOUR, 6, except = Except.REST)
        assertEquals(LocalDateTime.parse("2027-01-04T09:00"), r.next(LocalDateTime.parse("2026-12-31T21:00")))
    }

    @Test fun `截止日期和次数照样有效`() {
        val r = Repeat.WORKING.limitedTo(3, d("2026-12-31"))
        assertEquals(d("2027-01-05"), r.until)
        assertNull(r.nextDate(d("2027-01-05")))
        val m = Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.FRIDAY), except = Except.REST, shift = Shift.LATER, until = d("2027-01-04"))
        assertEquals(listOf("2026-12-25", "2027-01-04"), m.run("2026-12-25", 9))
    }

    @Test fun `存进去再读出来`() {
        for (u in listOf(RepeatUnit.DAY, RepeatUnit.WEEK, RepeatUnit.MONTH, RepeatUnit.HOUR)) for (e in Except.entries) for (s in if (e == Except.NONE) listOf(Shift.SKIP) else Shift.entries) {
            val r = Repeat(u, 2, except = e, shift = s)
            assertEquals(r, Repeat.parseRule(r.toRule()))
        }
    }

    @Test fun `看得出快放假了，也看得出排得太空`() {
        assertEquals("元旦", Repeat.WORKING.holidayAhead(d("2026-12-15"))?.name)
        assertNull(Repeat.RESTING.holidayAhead(d("2026-12-15")))
        assertNull(Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.TUESDAY), except = Except.HOLIDAY).holidayAhead(d("2026-12-01")))
        val saturday = Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.SATURDAY))
        assertTrue(saturday.copy(except = Except.REST).rare(d("2026-12-15")))
        assertFalse(saturday.copy(except = Except.HOLIDAY).rare(d("2026-12-15")))
        for (r in listOf(Repeat.WORKING, Repeat.RESTING, saturday.copy(except = Except.REST, shift = Shift.LATER), Repeat(RepeatUnit.MONTH, monthDays = setOf(1), except = Except.REST))) assertFalse(r.rare(d("2026-12-15")), r.text)
    }

    @Test fun `按标题给建议`() {
        val day = Repeat(RepeatUnit.DAY)
        assertEquals(Repeat.WORKING, DayHint.of("上班打卡", day)?.repeat)
        assertNull(DayHint.of("上班打卡", Repeat.WORKING))
        assertNull(DayHint.of("背单词", day))
        assertEquals(Except.HOLIDAY, DayHint.of("高数课", Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.MONDAY)))?.repeat?.except)
        assertEquals(Shift.EARLIER, DayHint.of("还信用卡", Repeat(RepeatUnit.MONTH, monthDays = setOf(15)))?.repeat?.shift)
    }

    @Test fun `导出给别的日历也不会在放假时响`() {
        val now = LocalDateTime.parse("2026-12-15T10:00")
        val task = Task("a", "打卡", date = d("2026-12-31"), time = LocalTime.of(8, 0), repeat = Repeat.WORKING)
        val text = Ics.write(listOf(task), java.time.Instant.parse("2026-12-15T02:00:00Z")).replace("\r\n ", "")
        assertTrue("RRULE:FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR\r\n" in text, text)
        val skip = assertNotNull(Regex("EXDATE:(.*)\r").find(text)).groupValues[1].split(',')
        val extra = assertNotNull(Regex("RDATE:(.*)\r").find(text)).groupValues[1].split(',')
        assertEquals("20270101T080000", skip.first())
        assertEquals(listOf("20270131T080000", "20270214T080000", "20270508T080000", "20270926T080000", "20271009T080000"), extra)
        assertTrue("20271005T080000" in skip && "20270104T080000" !in skip)
        val back = Ics.read(text, now, ZoneId.of("Asia/Shanghai")).first.single()
        assertEquals(task.repeat, back.repeat)
        assertEquals(task.date, back.date)
    }
}

package moe.ouom.kantodo.core

import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class AlertsTest {
    private val day = LocalDate.of(2026, 12, 15) // 星期二
    private val sleep = SleepWindow(23 * 60, 7 * 60)
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private fun task(title: String, time: LocalTime? = t(15), date: LocalDate = day, repeat: Repeat? = null) = Task("a", title, date = date, time = time, repeat = repeat)
    private fun times(task: Task, date: LocalDate = day) = AlertPlan.of(task, date, sleep).map { "${it.at.toLocalDate().dayOfMonth} ${it.at.toLocalTime()} ${it.kind}" }

    @Test fun `提醒按内容分段`() {
        assertEquals(listOf("15 14:50 PREP", "15 15:00 DUE", "15 15:15 NUDGE"), times(task("洗衣服")))
        assertEquals(listOf("14 20:00 PREP", "15 14:00 PREP", "15 15:00 DUE", "15 15:15 NUDGE"), times(task("期末考试")))
        assertEquals(listOf("15 13:00 PREP", "15 14:30 PREP", "15 15:00 DUE", "15 15:10 NUDGE", "15 15:30 NUDGE", "15 16:00 NUDGE"), times(task("交报告").copy(must = true)))
        assertEquals(listOf("15 15:00 DUE"), times(task("吃药")))
        assertEquals(listOf("14 20:00 PREP"), times(task("交房租", null)))
        assertEquals(emptyList(), times(task("洗衣服", null)))
        assertEquals(listOf("15 14:55 PREP", "15 15:00 DUE", "15 15:15 NUDGE"), times(task("洗衣服").copy(alerts = listOf(5))))
    }

    @Test fun `预备提醒不吵醒人`() {
        // 7:10 上课，提前 15 分钟仍在睡眠时段，挪到前一晚睡前半小时
        assertEquals("14 22:30 PREP", times(task("上课", t(7, 10))).first())
        assertEquals(listOf("14 20:00 PREP", "15 05:00 PREP", "15 06:30 DUE"), times(task("坐高铁", t(6, 30))))
        assertEquals(listOf("15 22:40 PREP", "15 22:50 DUE"), times(task("洗衣服", t(22, 50))))
    }

    @Test fun `下一个提醒会跨到下一次重复`() {
        val daily = task("背单词", t(20), repeat = Repeat(RepeatUnit.DAY))
        assertEquals(day.atTime(19, 50), AlertPlan.next(daily, day.atTime(10, 0), sleep)?.at)
        assertEquals(day.atTime(20, 15), AlertPlan.next(daily, day.atTime(20, 0), sleep)?.at)
        assertEquals(day.plusDays(1).atTime(19, 50), AlertPlan.next(daily, day.atTime(20, 15), sleep)?.at)
        assertNull(AlertPlan.next(daily.copy(doneAt = 1), day.atTime(10, 0), sleep))
        assertNull(AlertPlan.next(task("洗衣服"), day.atTime(16, 0), sleep))
        val water = task("喝水", t(9), repeat = Repeat(RepeatUnit.HOUR, 2))
        assertEquals(day.atTime(13, 0), AlertPlan.next(water, day.atTime(11, 0), sleep)?.at)
        assertEquals(day.plusDays(1).atTime(9, 0), AlertPlan.next(water, day.atTime(21, 0), sleep)?.at)
    }

    @Test fun `完成重复任务会生成下一次`() {
        val now = day.atTime(21, 0)
        val rule = Repeat(RepeatUnit.WEEK, weekdays = setOf(MONDAY, WEDNESDAY, FRIDAY))
        val n = assertNotNull(Series.nextAfter(task("跑步", date = day.minusDays(1), repeat = rule), now))
        assertEquals(day.plusDays(1), n.date)
        assertEquals("a@2026-12-16", n.id)
        val m = assertNotNull(Series.nextAfter(n.copy(doneAt = 1), day.plusDays(1).atTime(9, 0)))
        assertEquals("a@2026-12-18", m.id)
        assertEquals("a", m.series)
        // 过期很久的任务不产生大量提醒
        assertEquals(day.plusDays(1), Series.nextAfter(task("背单词", date = day.minusDays(30), repeat = Repeat(RepeatUnit.DAY)), now)?.date)
        assertNull(Series.nextAfter(task("背单词", repeat = Repeat(RepeatUnit.DAY, until = day)), now))
    }

    @Test fun `错过的重复任务挪到最近一次`() {
        val now = day.atTime(6, 0)
        assertEquals(day, Series.roll(task("背单词", date = day.minusDays(5), repeat = Repeat(RepeatUnit.DAY)), now).date)
        // 上周五的周报留在“没做完”
        val weekly = task("周报", date = day.minusDays(4), repeat = Repeat(RepeatUnit.WEEK, weekdays = setOf(FRIDAY)))
        assertSame(weekly, Series.roll(weekly, now))
        assertEquals(t(13), Series.roll(task("喝水", t(9), repeat = Repeat(RepeatUnit.HOUR, 2)), day.atTime(14, 0)).time)
    }

    @Test fun `按月重复不漂移`() {
        val r = Repeat(RepeatUnit.MONTH, monthDays = setOf(31))
        assertEquals(listOf(2 to 28, 3 to 31, 4 to 30), generateSequence(r.nextDate(LocalDate.of(2027, 1, 31))) { r.nextDate(it) }.take(3).map { it.monthValue to it.dayOfMonth }.toList())
        val fri = Repeat(RepeatUnit.MONTH, nth = NthWeekday(-1, FRIDAY))
        assertEquals(LocalDate.of(2026, 12, 25), fri.firstOnOrAfter(day))
        assertEquals(LocalDate.of(2027, 1, 29), fri.nextDate(LocalDate.of(2026, 12, 25)))
        assertEquals(LocalDate.of(2027, 3, 15), Repeat(RepeatUnit.MONTH, 3, monthDays = setOf(15)).nextDate(day))
    }

    @Test fun `规则存取`() {
        for (r in listOf(
            Repeat(RepeatUnit.DAY, 3), Repeat(RepeatUnit.WEEK, 2, setOf(MONDAY, FRIDAY), until = day), Repeat(RepeatUnit.MONTH, monthDays = setOf(1, -1)),
            Repeat(RepeatUnit.MONTH, nth = NthWeekday(-1, FRIDAY)), Repeat(RepeatUnit.YEAR), Repeat(RepeatUnit.MINUTE, 30, from = t(10), to = t(18, 30)),
        )) assertEquals(r, Repeat.parseRule(r.toRule()), r.toRule())
        assertEquals(day.plusDays(4), Repeat.parseRule("FREQ=DAILY;COUNT=5", day)?.until)
        assertEquals(NthWeekday(2, MONDAY), Repeat.parseRule("FREQ=MONTHLY;BYDAY=2MO")?.nth)
        assertNull(Repeat.parseRule("FREQ=SECONDLY"))
        assertNull(Repeat.parseRule("乱写"))
        assertNull(Repeat.parseRule("FREQ=DAILY;INTERVAL=0"))
    }

    @Test fun `连续次数`() {
        val rule = Repeat(RepeatUnit.DAY)
        val open = task("背单词", date = day, repeat = rule).copy(id = "a@x", series = "a")
        fun done(vararg ago: Long) = ago.map { task("背单词", date = day.minusDays(it), repeat = rule).copy(id = "d$it", series = "a", doneAt = 1) }
        assertEquals(3, Series.streak(open, done(1, 2, 3, 5)))
        assertEquals(0, Series.streak(open, done(2, 3)))
        assertEquals(1, Series.streak(open.copy(doneAt = 1), done() + open.copy(doneAt = 1)))
    }

    @Test fun `时间冲突`() {
        val a = task("开会", t(15)).copy(id = "x", durationMin = 60)
        assertEquals("x", Planner.conflict(listOf(a), task("写字", t(15, 30)))?.id)
        assertNull(Planner.conflict(listOf(a), task("写字", t(16))))
        assertNull(Planner.conflict(listOf(a), a))
    }

    @Test fun `早晚汇总`() {
        val tasks = listOf(task("交报告").copy(must = true), task("洗衣服", null).copy(id = "b"), task("旧的", date = day.minusDays(1)).copy(id = "c"))
        assertEquals("今天 1 件必做，共 2 件", Briefs.morning(tasks, day).title)
        assertEquals(listOf("15:00 交报告", "洗衣服", "另有 1 件之前没做完"), Briefs.morning(tasks, day).lines)
        assertEquals("还有 1 件必做没做", Briefs.evening(tasks, day, 0)?.title)
        assertNull(Briefs.evening(emptyList(), day, 0))
        assertTrue(Briefs.evening(tasks.map { it.copy(doneAt = 1) }, day, 50)!!.lines.first().startsWith("专注了 50 分钟"))
    }
}

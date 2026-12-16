package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CheckInTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 12, 15)
    private fun at(h: Int, m: Int) = day.atTime(h, m).atZone(zone).toInstant().toEpochMilli()
    private val task = Task("a", "写报告", date = day, time = LocalTime.of(14, 30), durationMin = 120, must = true)

    @Test fun `没签到就没有圆环`() {
        assertTrue(task.lasting)
        assertFalse(task.running)
        assertNull(task.endsAt)
        assertNull(task.progress(at(15, 0)))
        assertFalse(Task("b", "回邮件", date = day).lasting)
    }

    @Test fun `签到后按时长走，走完那一刻算完成`() {
        val t = task.copy(startedAt = at(14, 35))
        assertTrue(t.running)
        assertEquals(at(16, 35), t.endsAt)
        assertEquals(0.25f, t.progress(at(15, 5)))
        assertEquals(1f, t.progress(at(18, 0)))
        assertEquals(90, t.minutesLeft(at(15, 5)))
        assertEquals(1, t.minutesLeft(at(16, 34) + 30_000))
        assertEquals(0, t.minutesLeft(at(17, 0)))
        assertFalse(t.copy(doneAt = t.endsAt).running)
        // 时长被改没了，就不再算签到中
        assertFalse(t.copy(durationMin = null).running)
    }

    @Test fun `签到后不再催，只在走完时叫一声`() {
        val t = task.copy(startedAt = at(14, 35))
        val next = AlertPlan.next(t, LocalDateTime.of(day, LocalTime.of(14, 36)), null, zone = zone)!!
        assertEquals(AlertKind.FINISH, next.kind)
        assertEquals(LocalDateTime.of(day, LocalTime.of(16, 35)), next.at)
        assertNull(AlertPlan.next(t, LocalDateTime.of(day, LocalTime.of(16, 36)), null, zone = zone))
        assertEquals(AlertKind.NUDGE, AlertPlan.next(task, LocalDateTime.of(day, LocalTime.of(14, 31)), null, zone = zone)!!.kind)
    }

    @Test fun `按签到算准点：准时签到、走完时长，不算拖延`() {
        val done = task.copy(startedAt = at(14, 32), doneAt = at(16, 32))
        val e = Attendance.entries(listOf(done), emptyList(), day.plusDays(1), zone).single()
        assertEquals(Outcome.ON_TIME, e.outcome)
        assertEquals(2, e.delayMin)
        assertTrue(Attendance.punctual(e))
    }

    @Test fun `晚上签到做到过了零点，还算当天做的`() {
        val late = Task("n", "夜跑", date = day, time = LocalTime.of(22, 30), durationMin = 120, must = true)
        val start = day.atTime(22, 30).atZone(zone).toInstant().toEpochMilli()
        val e = Attendance.entries(listOf(late.copy(startedAt = start, doneAt = start + 120 * 60_000L)), emptyList(), day.plusDays(2), zone).single()
        assertEquals(Outcome.ON_TIME, e.outcome)
        assertEquals(0, e.delayMin)
        // 第二天才签到的，是补做
        val next = day.plusDays(1).atTime(8, 0).atZone(zone).toInstant().toEpochMilli()
        assertEquals(Outcome.LATE, Attendance.entries(listOf(late.copy(startedAt = next, doneAt = next + 120 * 60_000L)), emptyList(), day.plusDays(2), zone).single().outcome)
    }

    @Test fun `签到了正在做的重复任务，过了零点不挪到第二天`() {
        val daily = Task("d", "夜跑", date = day, time = LocalTime.of(22, 30), durationMin = 120, repeat = Repeat.parseRule("FREQ=DAILY"))
        val running = daily.copy(startedAt = day.atTime(22, 40).atZone(zone).toInstant().toEpochMilli())
        val past = day.plusDays(1).atTime(0, 5)
        assertTrue(Series.roll(running, past) === running)
        assertEquals(day.plusDays(1), Series.roll(daily, past).date)
        // 从签到当天推算，不跳过第二天
        val done = running.copy(doneAt = running.endsAt)
        assertEquals(day.plusDays(1), Series.nextAfter(done, day.atTime(22, 40))!!.date)
    }

    @Test fun `重复的事下一次要重新签到`() {
        val daily = task.copy(repeat = Repeat.parseRule("FREQ=DAILY"), startedAt = at(14, 30), doneAt = at(16, 30))
        val next = Series.nextAfter(daily, day.atTime(16, 31))!!
        assertNull(next.startedAt)
        assertNull(next.doneAt)
    }
}

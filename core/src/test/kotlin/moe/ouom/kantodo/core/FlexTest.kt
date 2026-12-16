package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class FlexTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 12, 16)
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private fun now(h: Int, m: Int = 0): LocalDateTime = day.atTime(h, m)
    private fun ms(at: LocalDateTime) = at.atZone(zone).toInstant().toEpochMilli()
    private val daily = Task("d", "背单词", date = day, time = t(9), durationMin = 30, repeat = Repeat(RepeatUnit.DAY))
    private val once = Task("o", "写报告", date = day, time = t(10), durationMin = 60)

    @Test fun `改了就记下原定的，改回去记录就没了`() {
        val a = Flex.set(daily, t(10, 30), 20)
        assertEquals(t(10, 30), a.time)
        assertEquals(20, a.durationMin)
        assertEquals(Usual(t(9), 30), a.usual)
        // 再次调整时原定值不变
        val b = Flex.set(a, t(14), 20)
        assertEquals(Usual(t(9), 30), b.usual)
        assertEquals(daily, Flex.set(b, t(9), 30))
        assertEquals(daily, b.regular())
        assertSame(daily, daily.regular())
        assertEquals(daily, Flex.set(daily, t(9), 30))
    }

    @Test fun `本来没钟点的也能临时定一个`() {
        val loose = Task("l", "洗衣服", date = day)
        val a = Flex.set(loose, t(20), null)
        assertEquals(Usual(null, null), a.usual)
        assertEquals(loose, a.regular())
    }

    @Test fun `往后推：没到点从原定算，过了点从现在算并凑整`() {
        assertEquals(t(9, 30), Flex.later(daily, now(8, 12), 30))
        assertEquals(t(9, 15), Flex.later(daily, now(9, 0), 15))
        // 9:07 取整到 9:10 再加
        assertEquals(t(9, 40), Flex.later(daily, now(9, 7), 30))
        assertEquals(t(9, 40), Flex.later(daily, now(9, 10), 30))
        // 没钟点的从现在算
        assertEquals(t(15, 0), Flex.later(Task("l", "洗衣服", date = day), now(14, 41), 15))
        // 推不过今天
        assertEquals(t(23, 59), Flex.later(daily.copy(time = t(23, 30)), now(22, 0), 120))
    }

    @Test fun `只有今天没做没签到的能改`() {
        assertTrue(Flex.allowed(daily, day))
        assertTrue(Flex.allowed(once, day))
        assertFalse(Flex.allowed(daily, day.plusDays(1)))
        assertFalse(Flex.allowed(once.copy(date = null, time = null), day))
        assertFalse(Flex.allowed(once.copy(doneAt = 1), day))
        assertFalse(Flex.allowed(once.copy(startedAt = ms(now(10))), day))
        assertFalse(Flex.allowed(Task("h", "喝水", date = day, time = t(9), repeat = Repeat(RepeatUnit.HOUR)), day))
    }

    @Test fun `后面的跟着挪一样多，别的不动`() {
        val later = Task("a", "开会", date = day, time = t(11))
        val evening = Task("b", "跑步", date = day, time = t(19), repeat = Repeat(RepeatUnit.DAY))
        val earlier = Task("c", "早饭", date = day, time = t(8))
        val done = Task("e", "交表", date = day, time = t(12), doneAt = 1)
        val going = Task("f", "上课", date = day, time = t(13), durationMin = 90, startedAt = ms(now(13)))
        val loose = Task("g", "洗衣服", date = day)
        val tomorrow = Task("i", "体检", date = day.plusDays(1), time = t(15))
        val hourly = Task("h", "喝水", date = day, time = t(15), repeat = Repeat(RepeatUnit.HOUR))
        val all = listOf(once, later, evening, earlier, done, going, loose, tomorrow, hourly)
        assertEquals(listOf("a", "b"), Flex.after(all, once, day).map { it.id })

        val moved = Flex.move(all, once, t(10, 45), 60, withLater = true, today = day)
        assertEquals(listOf("o" to t(10, 45), "a" to t(11, 45), "b" to t(19, 45)), moved.map { it.id to it.time })
        assertEquals(Usual(t(19), null), moved[2].usual)
        assertEquals(listOf("o"), Flex.move(all, once, t(10, 45), 60, withLater = false, today = day).map { it.id })
        assertEquals(listOf(t(9, 30), t(10, 30), t(18, 30)), Flex.move(all, once, t(9, 30), 60, true, day).map { it.time })
        assertEquals(listOf("o"), Flex.move(all, once, t(10), 30, true, day).map { it.id })
        assertTrue(Flex.move(all, once, t(10), 60, true, day).isEmpty())
        // 没有时间的任务没有后续
        assertEquals(listOf("g"), Flex.move(all, loose, t(10), null, true, day).map { it.id })
    }

    @Test fun `跟着挪的不过夜`() {
        val late = Task("z", "洗澡", date = day, time = t(23, 20))
        val moved = Flex.move(listOf(once, late), once, t(12), 60, true, day)
        assertEquals(t(23, 59), moved[1].time)
        assertEquals(Usual(t(23, 20), null), moved[1].usual)
    }

    @Test fun `重复的事下一次照原定的来`() {
        val today = Flex.set(daily, t(15), 10)
        val next = Series.nextAfter(today.copy(doneAt = ms(now(15, 20))), now(15, 20))!!
        assertEquals(day.plusDays(1), next.date)
        assertEquals(t(9), next.time)
        assertEquals(30, next.durationMin)
        assertNull(next.usual)
        // 计划页的预告使用原定时间
        val coming = Series.upcoming(today, day.plusDays(2))
        assertEquals(listOf(t(9), t(9)), coming.map { it.time })
        assertTrue(coming.all { it.usual == null && it.durationMin == 30 })
        // 原本没有时间的任务，下一次仍没有
        val loose = Flex.set(Task("l", "浇花", date = day, repeat = Repeat(RepeatUnit.DAY)), t(18), null)
        assertNull(Series.nextAfter(loose.copy(doneAt = ms(now(18))), now(18))!!.time)
    }

    @Test fun `今天没做，第二天挪过去时回到原定`() {
        val today = Flex.set(daily, t(15), 10)
        assertSame(today, Series.roll(today, now(23, 50)))
        val rolled = Series.roll(today, day.plusDays(1).atTime(0, 5))
        assertEquals(day.plusDays(1), rolled.date)
        assertEquals(t(9), rolled.time)
        assertEquals(30, rolled.durationMin)
        assertNull(rolled.usual)
        // 不重复的任务过了当天恢复原定时间，日期不变
        val one = Flex.set(once, t(16), 60)
        assertSame(one, Series.roll(one, now(23, 50)))
        assertEquals(once, Series.roll(one, day.plusDays(1).atTime(8, 0)))
        // 重复已结束的同样恢复
        val last = Flex.set(daily.copy(repeat = Repeat(RepeatUnit.DAY, until = day)), t(15), 30)
        val ended = Series.roll(last, day.plusDays(1).atTime(8, 0))
        assertEquals(day, ended.date)
        assertEquals(t(9), ended.time)
        assertNull(ended.usual)
        // 进行中的不变
        val going = one.copy(startedAt = ms(now(16)))
        assertSame(going, Series.roll(going, day.plusDays(1).atTime(0, 5)))
    }

    @Test fun `提醒跟着今天改的钟点走，明天照旧`() {
        val today = Flex.set(daily.copy(alerts = emptyList()), t(15), 30)
        val due = AlertPlan.next(today, now(9, 0), null, nudge = false, zone = zone)!!
        assertEquals(now(15), due.at)
        assertEquals(AlertKind.DUE, due.kind)
        // 下一个提醒为明天的原定时间
        assertEquals(day.plusDays(1).atTime(9, 0), AlertPlan.next(today, now(15, 1), null, nudge = false, zone = zone)!!.at)
    }

    @Test fun `缺勤按那天实际排的钟点记，后面漏的照原定`() {
        val today = Flex.set(daily, t(15), 30)
        val marks = Attendance.passed(today, day.plusDays(3).atTime(9, 0), zone)
        assertEquals(listOf(day to t(15), day.plusDays(1) to t(9), day.plusDays(2) to t(9)), marks.map { it.day to it.time })
        assertEquals(listOf(t(9), t(9)), Attendance.passed(daily, day.plusDays(2).atTime(9, 0), zone).map { it.time })
    }

    @Test fun `在编辑里没动时间就还是临时的，动了就是正式改`() {
        val today = Flex.set(daily, t(15), 30)
        val draft = Draft.of(today, now(10))
        val renamed = draft.copy(text = "背单词 50 个").resolve(now(10), null)
        assertEquals(t(15), renamed.time)
        assertEquals(Usual(t(9), 30), renamed.usual)
        // 改时间为永久修改
        val timed = draft.copy(time = Pick(t(16))).resolve(now(10), null)
        assertEquals(t(16), timed.time)
        assertNull(timed.usual)
        assertEquals(t(16), Series.nextAfter(timed.copy(doneAt = ms(now(17))), now(17))!!.time)
        // 改时长同上
        assertNull(draft.copy(duration = Pick(45)).resolve(now(10), null).usual)
        // 只改日期则恢复原定时间
        val moved = Draft.of(Flex.set(once, t(16), 20), now(10)).copy(date = Pick(day.plusDays(2))).resolve(now(10), null)
        assertEquals(day.plusDays(2), moved.date)
        assertEquals(t(10), moved.time)
        assertEquals(60, moved.durationMin)
        assertNull(moved.usual)
    }
}

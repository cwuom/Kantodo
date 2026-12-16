package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RulesTest {
    private val day = LocalDate.of(2026, 12, 15)
    private fun w(bed: String, wake: String) = SleepWindow(LocalTime.parse(bed).minuteOfDay, LocalTime.parse(wake).minuteOfDay)

    @Test fun `跨午夜的睡眠时段`() {
        val s = w("23:00", "07:00")
        assertEquals(480, s.lengthMin)
        assertTrue(s.contains(LocalTime.of(23, 0)) && s.contains(LocalTime.of(3, 0)))
        assertFalse(s.contains(LocalTime.of(7, 0)) || s.contains(LocalTime.of(22, 59)))
        assertEquals(192, s.minutesUntilBed(day.atTime(19, 48)))
        assertEquals(0, s.minutesUntilBed(day.atTime(1, 0)))
        assertEquals(0f, s.dayProgress(day.atTime(7, 0)))
        assertEquals(0.5f, s.dayProgress(day.atTime(15, 0)))
        assertEquals(1f, s.dayProgress(day.atTime(23, 30)))
    }

    @Test fun `只有完整盖住旧时段才算更严`() {
        val old = w("23:00", "07:00")
        assertTrue(old.isAtLeastAsStrictAs(old))
        assertTrue(w("22:30", "07:00").isAtLeastAsStrictAs(old))
        assertTrue(w("23:00", "07:30").isAtLeastAsStrictAs(old))
        assertFalse(w("23:15", "07:15").isAtLeastAsStrictAs(old))
        assertFalse(w("22:00", "06:45").isAtLeastAsStrictAs(old))
        assertFalse(w("00:00", "08:00").isAtLeastAsStrictAs(old))
    }

    @Test fun `时段长度限制`() {
        assertFalse(w("23:00", "23:15").isValid)
        assertFalse(w("08:00", "23:00").isValid)
        assertTrue(w("22:00", "10:00").isValid)
    }

    private fun task(id: String, date: LocalDate? = day, must: Boolean = false, time: LocalTime? = null, done: Boolean = false) =
        Task(id, id, date = date, must = must, time = time, doneAt = if (done) 1 else null)

    @Test fun `今天视图的分组和顺序`() {
        val plan = Planner.today(
            listOf(
                task("晚", must = true, time = LocalTime.of(21, 0)),
                task("早", must = true, time = LocalTime.of(9, 0), done = true),
                task("没日期", date = null),
                task("已完成", done = true),
                task("昨天没做", date = day.minusDays(1), must = true),
                task("昨天做完", date = day.minusDays(1), done = true),
                task("明天", date = day.plusDays(1)),
                task("很早以前做完", date = null, done = true),
                task("今天补完", date = day.minusDays(2)).copy(doneAt = day.atTime(9, 0).toInstant(ZoneOffset.UTC).toEpochMilli()),
            ),
            day,
            ZoneOffset.UTC,
        )
        assertEquals(listOf("早", "晚"), plan.must.map { it.id })
        assertEquals(listOf("今天补完", "昨天没做"), plan.overdue.map { it.id })
        assertEquals(listOf("没日期", "已完成"), plan.rest.map { it.id })
        assertEquals(listOf("晚", "昨天没做", "没日期"), Planner.queue(plan).map { it.id })
    }

    @Test fun `每天最多三件必做`() {
        val tasks = listOf("a", "b", "c").map { task(it, must = true) }
        assertFalse(Planner.canAddMust(tasks, day))
        assertTrue(Planner.canAddMust(tasks, day, editing = "a"))
        assertTrue(Planner.canAddMust(tasks, day.plusDays(1)))
    }

    @Test fun `计时器暂停、继续、加时`() {
        var t = FocusTimer.ofMinutes(25).start(0)
        assertEquals(15 * 60_000L, t.left(10 * 60_000L))
        t = t.pause(10 * 60_000L)
        assertEquals(15 * 60_000L, t.left(99 * 60_000L))
        t = t.start(100 * 60_000L).extend(5 * 60_000L, 100 * 60_000L)
        assertEquals(20 * 60_000L, t.left(100 * 60_000L))
        assertFalse(t.finished(119 * 60_000L))
        assertTrue(t.finished(121 * 60_000L))
        assertEquals(1f, t.progress(LocalDateTime.MAX.year.toLong() * 1_000_000))
    }
}

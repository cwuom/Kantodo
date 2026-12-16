package moe.ouom.kantodo.core

import java.nio.charset.Charset
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExchangeTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val now = LocalDateTime.of(2026, 12, 15, 10, 0)
    private val day = now.toLocalDate()
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)
    private fun read(s: String, have: List<Task> = emptyList()) = Importer.read(s, have, now, zone)

    private val samples = listOf(
        Task("1", "交报告, 带上「明天」的草稿; 第\\二版", "打开草稿", day.plusDays(1), t(15), 90, true, Priority.HIGH, listOf("工作", "急"), note = "A302\n带电脑", alerts = listOf(1440, 60)),
        Task("2", "每周例会", date = day.plusDays(3), time = t(9), repeat = Repeat(RepeatUnit.WEEK, weekdays = setOf(FRIDAY), until = day.plusDays(60)), alerts = emptyList()),
        Task("3", "交房租", date = LocalDate.of(2026, 12, 31), repeat = Repeat(RepeatUnit.MONTH, monthDays = setOf(-1))),
        Task("4", "没有日期的事"),
        Task("5", "喝水", date = day, time = t(11), repeat = Repeat(RepeatUnit.HOUR, 2, to = t(19))),
        Task("6", "=HYPERLINK(1)", date = day, tags = listOf("a")),
    )

    @Test fun `ics 导出再导入不变`() {
        val text = Ics.write(samples, Instant.EPOCH)
        assertTrue(text.split("\r\n").all { it.toByteArray().size <= 75 }, "每行不超过 75 字节")
        assertEquals(samples, read(text).items.map { it.task })
        assertTrue(read(text, samples).items.all { it.known })
    }

    @Test fun `csv 导出再导入不变`() {
        val r = read(Csv.write(samples)).items.map { it.task }
        assertEquals(samples.map { it.copy(id = "", alerts = it.alerts) }, r.map { it.copy(id = "") })
    }

    @Test fun `文字导出再导入不变`() {
        val some = samples.filter { '\n' !in it.note }
        val r = read(PlainText.write(some, day)).items.map { it.task.copy(id = "") }
        assertEquals(some.map { it.copy(id = "") }.toSet(), r.toSet())
    }

    @Test fun `别家日历的文件`() {
        val text = """
            BEGIN:VCALENDAR
            BEGIN:VTIMEZONE
            TZID:Asia/Shanghai
            BEGIN:STANDARD
            DTSTART:19700101T000000
            END:STANDARD
            END:VTIMEZONE
            BEGIN:VEVENT
            UID:course-1
            DTSTART;TZID=Asia/Shanghai:20260907T080000
            DTEND;TZID=Asia/Shanghai:20260907T094000
            RRULE:FREQ=WEEKLY;UNTIL=20270110T160000Z;INTERVAL=1
            SUMMARY:高等
              数学
            LOCATION:一教 302
            DESCRIPTION:第1 - 2节\n一教 302\n张老师
            BEGIN:VALARM
            TRIGGER:-PT20M
            ACTION:DISPLAY
            END:VALARM
            END:VEVENT
            BEGIN:VEVENT
            UID:utc
            DTSTART:20261216T010000Z
            DURATION:PT1H
            SUMMARY:跨时区会议
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20261222
            DTEND;VALUE=DATE:20261225
            SUMMARY:出差
            END:VEVENT
            BEGIN:VEVENT
            DTSTART;VALUE=DATE:20200101
            SUMMARY:很久以前
            END:VEVENT
            BEGIN:VEVENT
            DTSTART:坏的
            SUMMARY:坏数据
            END:VEVENT
            BEGIN:VEVENT
            STATUS:CANCELLED
            DTSTART;VALUE=DATE:20261222
            SUMMARY:取消了
            END:VEVENT
            END:VCALENDAR
        """.trimIndent()
        val r = read(text)
        assertEquals(1, r.skipped)
        val (math, meeting, trip, old) = r.items
        assertEquals(listOf("高等 数学", LocalDate.of(2026, 12, 21), t(8), 100, listOf(20)), math.task.let { listOf(it.title, it.date, it.time, it.durationMin, it.alerts) })
        assertEquals(Repeat(RepeatUnit.WEEK, weekdays = setOf(MONDAY), until = LocalDate.of(2027, 1, 10)), math.task.repeat)
        assertEquals(listOf(LocalDate.of(2026, 12, 16), t(9), 60), meeting.task.let { listOf(it.date, it.time, it.durationMin) })
        assertEquals(LocalDate.of(2026, 12, 24), trip.task.repeat?.until)
        assertTrue(old.past)
    }

    @Test fun `国内 Excel 存的 GBK 表格`() {
        val csv = "任务名称,日期,开始时间,结束时间,分类\n交作业,2026/12/18,8:30,9:30,学习\n,,,,\n取快递,明天,,,\n"
        val r = Importer.read(csv.toByteArray(Charset.forName("GBK")), emptyList(), now, zone)
        assertEquals("表格", r.source)
        assertEquals(listOf("交作业", "取快递"), r.items.map { it.task.title })
        assertEquals(listOf(LocalDate.of(2026, 12, 18), t(8, 30), 60, listOf("学习")), r.items[0].task.let { listOf(it.date, it.time, it.durationMin, it.tags) })
        assertEquals(day.plusDays(1), r.items[1].task.date)
    }

    @Test fun `课程表格子`() {
        val text = "时间\t周一\t周二\t周三\t周四\n8:00-9:40\t高等数学\t\t英语\t\n下午2点\t\t\t\t体育\n第7-8节\t\t选修\t\t\n"
        val r = read(text).items.map { it.task }
        assertEquals(listOf("高等数学", "英语", "体育", "选修"), r.map { it.title })
        assertEquals(listOf(MONDAY, WEDNESDAY, THURSDAY), r.take(3).map { it.repeat!!.weekdays.single() })
        assertEquals(t(8) to 100, r[0].time to r[0].durationMin)
        assertEquals(t(14), r[2].time)
        assertEquals("第7-8节", r[3].note)
    }

    @Test fun `随手粘贴的文字`() {
        val r = read("明天下午3点 开会\n每周一 交周报\n买牛奶")
        assertEquals("文字", r.source)
        assertEquals(listOf("开会", "交周报", "买牛奶"), r.items.map { it.task.title })
        assertEquals(0, read("").items.size)
    }

    @Test fun `草稿里谁最后动过听谁的`() {
        var d = Draft().type("明天下午3点 交报告", now, null)
        assertEquals(day.plusDays(1).atTime(15, 0), d.resolve(now, null).let { it.date!!.atTime(it.time) })
        d = d.copy(time = Pick(t(16)))
        assertEquals(t(16), d.resolve(now, null).time)
        // 继续输入，识别结果不变时保留手动选择
        d = d.type("明天下午3点 交报告给老师", now, null)
        assertEquals(t(16), d.resolve(now, null).time)
        d = d.type("明天下午5点 交报告给老师", now, null)
        assertEquals(t(17), d.resolve(now, null).time)
        // 点掉“明天”后退回标题
        d = d.clear(Field.DATE, now, null)
        assertNull(d.resolve(now, null).date)
        assertTrue(d.resolve(now, null).title.startsWith("明天"))
    }

    @Test fun `编辑时不重新识别旧标题`() {
        val task = Task("a", "明天会更好", date = day.plusDays(3), time = t(8), tags = listOf("歌"), repeat = Repeat(RepeatUnit.WEEK, weekdays = setOf(FRIDAY)))
        assertEquals(task, Draft.of(task, now).resolve(now, null))
        assertEquals(setOf(MONDAY), Draft.of(task, now).copy(date = Pick(LocalDate.of(2026, 12, 21))).resolve(now, null).repeat?.weekdays)
        assertEquals(listOf("歌", "新"), Draft.of(task, now).copy(tags = Pick(listOf("歌", "新"))).resolve(now, null).tags)
        val r = Draft.of(task, now).type("明天会更好 晚上9点", now, null).resolve(now, null)
        assertEquals("明天会更好" to t(21), r.title to r.time)
    }

    @Test fun `面板里直接选重复`() {
        val r = Draft(text = "跑步", repeat = Pick(Repeat(RepeatUnit.WEEK, weekdays = setOf(FRIDAY)))).resolve(now, null)
        assertEquals(LocalDate.of(2026, 12, 18), r.date)
        assertEquals(day, Draft(text = "跑步", must = Pick(true)).resolve(now, null).date)
    }

    @Test fun `树越久越大`() {
        val sizes = listOf(0, 5, 25, 60, 120, 180).map { Forest.size(it * 60_000L) }
        assertEquals(sizes.sorted(), sizes)
        assertEquals(1f, sizes.last())
        fun tree(ago: Long, min: Int) = Tree("$ago", null, "", Species.CAMPHOR, day.minusDays(ago).atTime(9, 0).atZone(zone).toInstant().toEpochMilli(), min * 60_000L)
        val trees = listOf(tree(1, 25), tree(1, 5), tree(2, 30), tree(4, 30))
        assertEquals(2, Forest.streak(trees, day, zone))
        assertEquals(30, Forest.minutesOn(trees, day.minusDays(1), zone))
        assertEquals(listOf(Species.CAMPHOR, Species.CHERRY), Forest.unlocked(90))
    }
}

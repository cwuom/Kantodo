package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LocaleTest {
    /** 星期二。 */
    private val now = LocalDateTime.of(2026, 12, 15, 10, 0)
    private val day = now.toLocalDate()
    private val all = ResWords.translated + ""
    private val holder = Regex("%\\d+\\$[sd]|%[sd]|%%")

    @Test
    fun `每种语言的条目齐全，占位符一致`() {
        val english = ResWords.of("").texts
        val problems = ResWords.translated.flatMap { lang ->
            val texts = ResWords.of(lang).texts
            val names = { m: Map<String, String> -> m.keys.map { it.substringBefore(':') }.toSet() }
            (names(english) - names(texts)).filter { it != "app_name" }.map { "$lang 缺 $it" } + (names(texts) - names(english)).map { "$lang 多 $it" } +
                texts.mapNotNull { (key, value) ->
                    val base = english[key.substringBefore(':') + ":other"] ?: english.getValue(key)
                    val a = holder.findAll(base).map { it.value }.toSet()
                    val b = holder.findAll(value).map { it.value }.toSet()
                    // 单数可以把数字写成文字
                    if (a == b || key.endsWith(":one") && (b - a).isEmpty()) null else "$lang $key: $value"
                }
        }
        assertEquals(emptyList(), problems)
    }

    @Test
    fun `输入框里的示例能认出来`() = all.forEach { lang ->
        ResWords.speaking(lang) {
            val hint = ResWords.of(lang).texts.getValue("title_hint")
            val p = QuickAdd.parse(hint, now)
            assertEquals(setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY), p.repeat?.weekdays, "$lang ${hint}")
            assertEquals(LocalTime.of(20, 0), p.time, lang)
            assertTrue(p.title.length in 2..12, "$lang ${p.title}")
        }
    }

    private fun task(title: String, date: LocalDate?, time: String? = null, repeat: Repeat? = null, alerts: List<Int>? = null, minutes: Int? = null, must: Boolean = false, priority: Priority = Priority.NONE, tags: List<String> = emptyList(), step: String = "", note: String = "") =
        Task(id = "", title = title, firstStep = step, date = date, time = time?.let(LocalTime::parse), durationMin = minutes, must = must, priority = priority, tags = tags, note = note, repeat = repeat, alerts = alerts)

    private val samples = listOf(
        task("Buy milk", null),
        task("Call Ana", day.plusDays(1), "15:30"),
        task("Meeting tomorrow at 5pm", day.plusDays(3), "09:00", minutes = 45, alerts = listOf(30, 10)),
        task("跑步", day.plusDays(1), "20:00", Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY, DayOfWeek.FRIDAY)), tags = listOf("sport")),
        task("Rent", LocalDate.of(2027, 1, 1), null, Repeat(RepeatUnit.MONTH, monthDays = setOf(1)), listOf(Lead.EVENING), must = true, priority = Priority.HIGH),
        task("Standup", day.plusDays(1), "09:30", Repeat.WORKING, emptyList()),
        task("Read", day, "22:00", Repeat(RepeatUnit.DAY, 3, until = LocalDate.of(2027, 3, 1)), minutes = 20, step = "open the book", note = "chapter 3"),
        task("Games", LocalDate.of(2026, 12, 25), "19:00", Repeat(RepeatUnit.MONTH, nth = NthWeekday(-1, DayOfWeek.FRIDAY)), listOf(1440, 60)),
        task("Birthday", LocalDate.of(2027, 5, 4), null, Repeat(RepeatUnit.YEAR)),
        task("Swim", day.plusDays(6), "07:15", Repeat(RepeatUnit.WEEK, 2, weekdays = setOf(DayOfWeek.MONDAY), except = Except.HOLIDAY)),
        task("Water", day, "11:00", Repeat(RepeatUnit.HOUR, 2, from = LocalTime.of(9, 0), to = LocalTime.of(18, 0))),
        task("每天下午三点提醒我", day.plusDays(2)),
    )

    @Test
    fun `各语言导出的表格和文字能读回`() = all.forEach { lang ->
        ResWords.speaking(lang) {
            fun read(x: String) = Importer.read(x, emptyList(), now, ZoneId.of("Asia/Shanghai")).items.map { it.task.copy(id = "") }
            assertEquals(samples.joinToString("\n"), read(Csv.write(samples)).joinToString("\n"), "$lang CSV")
            assertEquals(samples.map { it.toString() }.sorted().joinToString("\n"), read(PlainText.write(samples, day)).map { it.toString() }.sorted().joinToString("\n"), "$lang text\n" + PlainText.write(samples, day))
        }
    }

    @Test
    fun `繁体界面导出繁体`() = ResWords.speaking("zh-rTW") {
        val csv = Csv.write(samples)
        assertTrue("標題,日期,時間,時長(分鐘)" in csv, csv)
        assertTrue(csv.none { it in "标题时间钟备注周节" }, csv)
    }

    @Test
    fun `别的语言的表头和课程表`() {
        ResWords.speaking("es") {
            val t = Importer.read("Asunto;Fecha;Hora;Prioridad\nDentista;2026-12-20;16:30;Alta\n", emptyList(), now, ZoneId.of("Asia/Shanghai")).items.single().task
            assertEquals(listOf("Dentista", "2026-12-20", "16:30", "HIGH"), listOf(t.title, "${t.date}", "${t.time}", "${t.priority}"))
        }
        for ((lang, head) in listOf("de" to "Zeit;Mo;Di;Mi;Do;Fr", "fr" to "Heure;Lundi;Mardi;Mercredi;Jeudi;Vendredi", "ja" to "時間;月;火;水;木;金", "ko" to "시간;월;화;수;목;금", "ru" to "Время;Пн;Вт;Ср;Чт;Пт", "" to "Time;Mon;Tue;Wed;Thu;Fri", "zh-rTW" to "時間;週一;週二;週三;週四;週五")) ResWords.speaking(lang) {
            val found = Importer.read("$head\n8:00-9:30;A;B;;C;\n", emptyList(), now, ZoneId.of("Asia/Shanghai")).items.map { it.task }
            assertEquals(listOf("A MONDAY 08:00 90", "B TUESDAY 08:00 90", "C THURSDAY 08:00 90"), found.map { "${it.title} ${it.repeat?.weekdays?.single()} ${it.time} ${it.durationMin}" }, "$lang $head")
        }
    }

    @Test
    fun `按标题猜类型`() {
        for ((title, want) in listOf(
            "Flight to Tokyo" to Occasion.FLIGHT, "Vuelo a Madrid" to Occasion.FLIGHT, "飛行機" to Occasion.FLIGHT, "Dentist" to Occasion.APPOINTMENT, "Zahnarzt" to Occasion.APPOINTMENT, "Врач" to Occasion.APPOINTMENT, "치과" to Occasion.APPOINTMENT,
            "Team meeting" to Occasion.MEETING, "Réunion équipe" to Occasion.MEETING, "Prüfung Mathe" to Occasion.EXAM, "試験" to Occasion.EXAM, "Pagar aluguel" to Occasion.DEADLINE, "Submit report" to Occasion.DEADLINE, "Drink water" to Occasion.QUICK, "薬を飲む" to Occasion.QUICK,
            "看醫生 掛號" to Occasion.APPOINTMENT, "開會" to Occasion.MEETING, "Paint the fence" to Occasion.OTHER, "Training plan" to Occasion.OTHER,
        )) assertEquals(want, Occasion.of(title), title)
    }
}

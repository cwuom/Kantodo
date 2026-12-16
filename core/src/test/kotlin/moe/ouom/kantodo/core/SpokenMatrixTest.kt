package moe.ouom.kantodo.core

import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertTrue

/** 把常见说法拼成句子逐条核对，防止某种组合漏掉。 */
class SpokenMatrixTest {
    private val now = LocalDateTime.of(2026, 12, 15, 10, 0)

    private val repeats = listOf(
        "每天" to "FREQ=DAILY", "每日" to "FREQ=DAILY", "天天" to "FREQ=DAILY", "每个工作日" to "FREQ=DAILY;X-EXCEPT=REST", "每周一三五" to "FREQ=WEEKLY;BYDAY=MO,WE,FR", "每周六" to "FREQ=WEEKLY;BYDAY=SA",
        "每个星期天" to "FREQ=WEEKLY;BYDAY=SU", "每月15号" to "FREQ=MONTHLY;BYMONTHDAY=15", "周一到周五每天" to "FREQ=WEEKLY;BYDAY=MO,TU,WE,TH,FR", "隔天" to "FREQ=DAILY;INTERVAL=2", "明天" to null, "后天" to null, "周五" to null, "下周一" to null, "12月20号" to null,
    )
    private val clocks = listOf(
        "下午三点" to "15:00", "下午3点" to "15:00", "下午 3 点" to "15:00", "下午三点钟" to "15:00", "下午3点整" to "15:00", "15点" to "15:00", "15:00" to "15:00", "下午3:00" to "15:00",
        "下午五点 30" to "17:30", "下午五点30" to "17:30", "下午5点30" to "17:30", "下午 5 点 30 分" to "17:30", "下午五点三十" to "17:30", "下午五点三十分" to "17:30", "下午五点半" to "17:30", "下午 5 点 半" to "17:30", "下午5:30" to "17:30", "下午 5：30" to "17:30", "下午5.30" to "17:30", "下午 5 30" to "17:30", "17点30" to "17:30", "17 点 30" to "17:30", "17:30" to "17:30", "十七点三十" to "17:30",
        "早上七点零五" to "07:05", "早上 7 点 05" to "07:05", "早上7点一刻" to "07:15", "早上七点三刻" to "07:45", "上午十点二十五" to "10:25", "中午十二点半" to "12:30", "晚上八点" to "20:00", "晚上 8 点 20" to "20:20", "晚上十一点四十" to "23:40", "晚上八点左右" to "20:00", "晚上差十分八点" to "19:50", "晚上八点过五分" to "20:05",
    )
    private val asks = listOf("", "提醒我", "叫我", "喊我", "通知我", "记得提醒我", "提醒我要", "提醒一下我", "提醒我一下", "准时叫我", "的时候提醒我", "就叫我", "给我发个提醒", "设个闹钟叫我", "，提醒我", " 提醒 我 ", " 叫我 ")
    private val tasks = listOf("吃饭", "吃药", "给妈妈打电话", "背单词", "写 2 篇日记", "去健身房")

    private fun check(x: String, title: String, time: String, rule: String?): String? {
        val p = QuickAdd.parse(x, now)
        val got = "${p.title} ${p.time} ${p.repeat?.toRule()}"
        val ok = p.title.replace(" ", "") == title.replace(" ", "") && p.time == LocalTime.parse(time) && p.repeat?.toRule() == rule && p.date != null && p.durationMin == null
        return if (ok) null else "$x => $got"
    }

    private fun all(sentence: (String, String, String, String) -> String): List<String> = buildList {
        for ((i, r) in repeats.withIndex()) for ((j, c) in clocks.withIndex()) for ((k, ask) in asks.withIndex()) {
            val task = tasks[(i + j + k) % tasks.size]
            check(sentence(r.first, c.first, ask, task), task, c.second, r.second)?.let(::add)
        }
    }

    private fun none(bad: List<String>) = assertTrue(bad.isEmpty(), "${bad.size} 条\n" + bad.shuffled(java.util.Random(1)).take(60).sorted().joinToString("\n"))

    @Test
    fun `日期 时间 提醒 事情`() = none(all { r, c, a, t -> "$r$c$a$t" })

    @Test
    fun `用空格隔开`() = none(all { r, c, a, t -> "$r $c $a $t" })

    @Test
    fun `事情在前`() = none(all { r, c, a, t -> if (a.isEmpty() || a.startsWith("的") || a == "就叫我" || a == "提醒我要" || "闹钟" in a || "发个" in a) "$t $r$c" else "$t，$r$c$a" })

    @Test
    fun `提醒在前`() = none(all { r, c, a, t -> if (a.trim().trim('，') in setOf("提醒我", "叫我", "通知我", "喊我")) "${a.trim().trim('，')}$r$c$t" else "帮我$r$c$t" })

    @Test
    fun `时间在日期前面`() = none(all { r, c, a, t -> "$c $r$a$t" })
}

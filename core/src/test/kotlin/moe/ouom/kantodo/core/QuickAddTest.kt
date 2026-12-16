package moe.ouom.kantodo.core

import java.time.DayOfWeek
import java.time.DayOfWeek.FRIDAY
import java.time.DayOfWeek.MONDAY
import java.time.DayOfWeek.SATURDAY
import java.time.DayOfWeek.SUNDAY
import java.time.DayOfWeek.THURSDAY
import java.time.DayOfWeek.WEDNESDAY
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlin.test.fail

class QuickAddTest {
    // 2026-12-15 是星期二
    private val now = LocalDateTime.of(2026, 12, 15, 19, 48)
    private val morning = now.toLocalDate().atTime(10, 0)
    private val today = now.toLocalDate()
    private fun parse(s: String, at: LocalDateTime = now) = QuickAdd.parse(s, at).copy(hits = emptyList())
    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day)
    private fun t(h: Int, m: Int = 0) = LocalTime.of(h, m)

    /** 汇总所有不符合的用例。 */
    private fun <T> check(vararg cases: Pair<String, T>, actual: (String) -> T) {
        val bad = cases.filter { (s, want) -> actual(s) != want }.map { (s, want) -> "$s\n    要 $want\n    得 ${actual(s)}" }
        if (bad.isNotEmpty()) fail("${bad.size} 条不对：\n" + bad.joinToString("\n"))
    }

    @Test fun `一句话里写全`() {
        assertEquals(
            ParsedTask("交报告", today.plusDays(1), t(15), null, listOf("工作"), Priority.HIGH),
            parse("明天下午3点 交报告 #工作 !高"),
        )
        assertEquals(
            ParsedTask("背单词", today, t(20), 30, listOf("英语"), repeat = Repeat(RepeatUnit.DAY, 3), alerts = listOf(10)),
            parse("每隔三天晚上8点 背单词 30分钟 提前10分钟提醒 #英语"),
        )
        assertEquals(
            ParsedTask("写论文", d(12, 18), t(15), 120, must = true, firstStep = "打开文档"),
            parse("周五下午三点到五点写论文 必做，先打开文档"),
        )
    }

    @Test fun `标题干净`() = check(
        "后天早上八点半背单词" to "背单词",
        "提醒我明天下午3点开会" to "开会",
        "记得提醒我 周五 交作业" to "交作业",
        "明天的会议" to "会议",
        "和小王明天3点开会" to "和小王开会",
        "每天8点叫我起床" to "起床",
        "周日起床后跑步" to "跑步",
        "从明天开始每天跑步30分钟" to "跑步",
        "下周一起每天背单词" to "背单词",
        "下周一一起吃饭" to "一起吃饭",
        "我要在周五下午去银行" to "去银行",
        "晚上8点看《明天下午3点》" to "看《明天下午3点》",
        "看 https://a.com/2026/12/31 明天" to "看 https://a.com/2026/12/31",
        "Review PR tomorrow 3pm" to "Review PR",
        "每周五下午5点前交周报" to "交周报",
        "12月31日前 交年终总结" to "交年终总结",
        "下午茶 买蛋糕" to "下午茶 买蛋糕",
        "明天" to "",
        "每天早上8点" to "",
        "下个月3号是妈妈生日" to "妈妈生日",
        "后天晚上7点半看话剧提前1小时出门" to "看话剧提前1小时出门",
        "本周日晚上8点抢票!!!" to "抢票",
        "每三天一次浇花" to "浇花",
    ) { parse(it).title }

    @Test fun `重复`() = check(
        "每天 背单词" to Repeat(RepeatUnit.DAY),
        "天天锻炼" to Repeat(RepeatUnit.DAY),
        "每晚10点 泡脚" to Repeat(RepeatUnit.DAY),
        "每天晚上洗碗" to Repeat(RepeatUnit.DAY),
        "每早跑步" to Repeat(RepeatUnit.DAY),
        "隔天 洗头" to Repeat(RepeatUnit.DAY, 2),
        "每隔一天 洗头" to Repeat(RepeatUnit.DAY, 2),
        "每两天 浇花" to Repeat(RepeatUnit.DAY, 2),
        "每隔三天 浇花" to Repeat(RepeatUnit.DAY, 3),
        "每隔3天浇花" to Repeat(RepeatUnit.DAY, 3),
        "每3天 浇花" to Repeat(RepeatUnit.DAY, 3),
        "每隔十天 体检" to Repeat(RepeatUnit.DAY, 10),
        "每周五 写周报" to Repeat(RepeatUnit.WEEK, weekdays = setOf(FRIDAY)),
        "每周一三五 跑步" to Repeat(RepeatUnit.WEEK, weekdays = setOf(MONDAY, WEDNESDAY, FRIDAY)),
        "每周一、三、五跑步" to Repeat(RepeatUnit.WEEK, weekdays = setOf(MONDAY, WEDNESDAY, FRIDAY)),
        "每周一和周四 健身" to Repeat(RepeatUnit.WEEK, weekdays = setOf(MONDAY, THURSDAY)),
        "每个星期天 大扫除" to Repeat(RepeatUnit.WEEK, weekdays = setOf(SUNDAY)),
        "周一到周五每天8点 打卡" to Repeat(RepeatUnit.WEEK, weekdays = Repeat.WORKDAYS),
        "每周一到周五 打卡" to Repeat(RepeatUnit.WEEK, weekdays = Repeat.WORKDAYS),
        "每个工作日 9点 站会" to Repeat.WORKING,
        "工作日早上8点 赶地铁" to Repeat.WORKING,
        "每个周末 打扫" to Repeat(RepeatUnit.WEEK, weekdays = Repeat.WEEKEND),
        "每周六日 打扫" to Repeat(RepeatUnit.WEEK, weekdays = Repeat.WEEKEND),
        "每周 复盘" to Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.TUESDAY)),
        "每周一次 大扫除" to Repeat(RepeatUnit.WEEK, weekdays = setOf(DayOfWeek.TUESDAY)),
        "每周三次 健身" to Repeat(RepeatUnit.WEEK, weekdays = setOf(MONDAY, WEDNESDAY, FRIDAY)),
        "每两周 周三 例会" to Repeat(RepeatUnit.WEEK, 2, setOf(WEDNESDAY)),
        "每两周的周三 例会" to Repeat(RepeatUnit.WEEK, 2, setOf(WEDNESDAY)),
        "隔周五 交周报" to Repeat(RepeatUnit.WEEK, 2, setOf(FRIDAY)),
        "每月15号 还信用卡" to Repeat(RepeatUnit.MONTH, monthDays = setOf(15)),
        "每个月1号和15号 对账" to Repeat(RepeatUnit.MONTH, monthDays = setOf(1, 15)),
        "每月最后一天 交租" to Repeat(RepeatUnit.MONTH, monthDays = setOf(-1)),
        "每月底 盘点" to Repeat(RepeatUnit.MONTH, monthDays = setOf(-1)),
        "每个月 理发" to Repeat(RepeatUnit.MONTH, monthDays = setOf(15)),
        "每3个月 换滤芯" to Repeat(RepeatUnit.MONTH, 3, monthDays = setOf(15)),
        "每季度 体检" to Repeat(RepeatUnit.MONTH, 3, monthDays = setOf(15)),
        "每月第一个周一 例会" to Repeat(RepeatUnit.MONTH, nth = NthWeekday(1, MONDAY)),
        "每月最后一个周五 聚餐" to Repeat(RepeatUnit.MONTH, nth = NthWeekday(-1, FRIDAY)),
        "每年12月25日 送礼物" to Repeat(RepeatUnit.YEAR),
        "每小时 喝水" to Repeat(RepeatUnit.HOUR),
        "每隔两小时 喝水" to Repeat(RepeatUnit.HOUR, 2),
        "每半小时 站起来" to Repeat(RepeatUnit.MINUTE, 30),
        "每45分钟 站起来" to Repeat(RepeatUnit.MINUTE, 45),
        "每天9点到18点每小时喝水" to Repeat(RepeatUnit.HOUR, from = t(9), to = t(18)),
        "每天 打卡 到12月31日" to Repeat(RepeatUnit.DAY, until = d(12, 31)),
        "每天 打卡 直到月底" to Repeat(RepeatUnit.DAY, until = d(12, 31)),
        "连续7天 早起" to Repeat(RepeatUnit.DAY, until = d(12, 21)),
        "从明天开始坚持21天每天跑步" to Repeat(RepeatUnit.DAY, until = d(1, 5, 2027)),
        "每周五 上课 共8次" to Repeat(RepeatUnit.WEEK, weekdays = setOf(FRIDAY), until = d(2, 5, 2027)),
        "周三到周五 出差" to Repeat(RepeatUnit.DAY, until = d(12, 18)),
        "every day 8am run" to Repeat(RepeatUnit.DAY),
        "every 2 weeks review" to Repeat(RepeatUnit.WEEK, 2, setOf(DayOfWeek.TUESDAY)),
        "周一三五早上六点半晨跑" to Repeat(RepeatUnit.WEEK, weekdays = setOf(MONDAY, WEDNESDAY, FRIDAY)),
        "周三和周五 下午3点 辅导" to Repeat(RepeatUnit.WEEK, weekdays = setOf(WEDNESDAY, FRIDAY), until = d(12, 18)),
        "下周二到周四去上海出差" to Repeat(RepeatUnit.DAY, until = d(12, 24)),
        "三天一次浇花" to Repeat(RepeatUnit.DAY, 3),
        "每三天一次浇花" to Repeat(RepeatUnit.DAY, 3),
        "隔两天浇一次花" to Repeat(RepeatUnit.DAY, 2),
        "每0天 浇花" to null,
        "每个人都要签字" to null,
        "每次都检查" to null,
        "写一篇每日新闻的评论" to Repeat(RepeatUnit.DAY),
    ) { parse(it).repeat }

    @Test fun `重复任务的第一次`() = check(
        "每天8点 背单词" to d(12, 16).atTime(8, 0),
        "每天22:00 背单词" to today.atTime(22, 0),
        "每周五下午5点 周报" to d(12, 18).atTime(17, 0),
        "每周二 9:00 站会" to d(12, 22).atTime(9, 0),
        "每月10号 10:00 还款" to d(1, 10, 2027).atTime(10, 0),
        "从下周一开始每天7点 跑步" to d(12, 21).atTime(7, 0),
        "每天晚上12点 睡觉" to d(12, 16).atTime(0, 0),
        "每隔三天早上9点 浇花" to d(12, 16).atTime(9, 0),
        "每隔2小时 喝水" to today.atTime(21, 0),
        "每年12月25日 10:00 送礼物" to d(12, 25).atTime(10, 0),
    ) { s -> parse(s).let { it.date!!.atTime(it.time ?: LocalTime.MIDNIGHT) } }

    @Test fun `时刻`() = check(
        "晚上8:15 开会" to t(20, 15),
        "下午两点一刻 开会" to t(14, 15),
        "晚上十一点三刻 开会" to t(23, 45),
        "中午12点 开会" to t(12),
        "中午1点 开会" to t(13),
        "凌晨1点 开会" to t(1),
        "今晚12点 抢票" to t(0),
        "明天3点 开会" to t(15),
        "明天3点半开会" to t(15, 30),
        "明天三点四十 开会" to t(15, 40),
        "明天8点05 开会" to t(8, 5),
        "明天8点30分开会" to t(8, 30),
        "明天10点 睡觉" to t(22),
        "明天7点吃晚饭" to t(19),
        "明天7点吃早饭" to t(7),
        "明天九点洗衣服" to t(9),
        "周五 九点洗衣服" to t(9),
        "每天八点背单词" to t(8),
        "明天15时 开会" to t(15),
        "明天 07:05 出发" to t(7, 5),
        "明天 3:30 开会" to t(15, 30),
        "8点 看书" to t(20),
        "8PM movie" to t(20),
        "明天晚上 看电影" to t(20),
        "明早跑步" to t(8),
        "明天傍晚散步" to t(18),
        "今晚 洗衣服" to t(20),
        "睡前 背单词" to t(22, 30),
        "２０：３０ 看书" to t(20, 30),
        "明天下午３點 開會" to t(15),
        "8点3个人开会" to t(20),
        "明天早八 高数" to t(8),
        "十点睡觉" to t(22),
        "7:30 看新闻联播" to t(7, 30),
        "8:00-9:40 高等数学" to t(8),
        "call mom tonight at 9" to t(21),
        "五点建议整理成文档" to null,
        "学一点 Compose" to null,
        "明天 讲两点意见" to null,
        "买 3 个苹果" to null,
        "25:70 测试" to null,
        "3小时训练" to null,
    ) { parse(it).time }

    @Test fun `晚上过了零点算第二天`() {
        assertEquals(d(12, 16).atTime(0, 0), parse("今晚12点 抢票").let { it.date!!.atTime(it.time) })
        assertEquals(d(12, 16).atTime(1, 0), parse("今晚1点 看球").let { it.date!!.atTime(it.time) })
        assertEquals(LocalTime.of(22, 30), parse("今晚洗衣服", today.atTime(21, 50)).time)
    }

    @Test fun `只写几点时取最近的`() {
        assertEquals(today.atTime(15, 0), parse("3点开会", morning).let { it.date!!.atTime(it.time) })
        assertEquals(today.atTime(11, 0), parse("11点开会", morning).let { it.date!!.atTime(it.time) })
        assertEquals(today.atTime(21, 0), parse("9点开会").let { it.date!!.atTime(it.time) })
        assertEquals(today.plusDays(1).atTime(9, 0), parse("09:00 开会").let { it.date!!.atTime(it.time) })
        assertEquals(today.plusDays(1).atTime(15, 0), parse("3点开会").let { it.date!!.atTime(it.time) })
    }

    @Test fun `过多久以后`() = check(
        "10分钟后 关火" to today.atTime(19, 58),
        "半小时后 收衣服" to today.atTime(20, 18),
        "一个半小时后开会" to today.atTime(21, 18),
        "过两小时 给妈妈打电话" to today.atTime(21, 48),
        "5个小时后 吃药" to d(12, 16).atTime(0, 48),
    ) { s -> parse(s).let { p -> p.time?.let { p.date!!.atTime(it) } } }

    @Test fun `日期`() = check(
        "今天 交作业" to today,
        "周五 交作业" to d(12, 18),
        "周二 交作业" to today,
        "下周五 交作业" to d(12, 25),
        "下下周一 交作业" to d(12, 28),
        "这周日 大扫除" to d(12, 20),
        "周末 大扫除" to d(12, 19),
        "下周末 大扫除" to d(12, 26),
        "下周 交报告" to d(12, 21),
        "大后天 回访" to d(12, 18),
        "三天后 回访" to d(12, 18),
        "两周后 回访" to d(12, 29),
        "半个月后 回访" to d(12, 30),
        "一个月以后 回访" to d(1, 15, 2027),
        "12月31日 跨年" to d(12, 31),
        "1月8号 考试" to d(1, 8, 2027),
        "十二月二十号 考试" to d(12, 20),
        "2027年3月5日 考试" to d(3, 5, 2027),
        "2027-03-05 考试" to d(3, 5, 2027),
        "12/31 跨年" to d(12, 31),
        "20号 交房租" to d(12, 20),
        "5号 交房租" to d(1, 5, 2027),
        "月底 盘点" to d(12, 31),
        "下个月5号 体检" to d(1, 5, 2027),
        "下个月 体检" to d(1, 1, 2027),
        "下月底 体检" to d(1, 31, 2027),
        "年底 总结" to d(12, 31),
        "春节前 买票" to d(2, 6, 2027),
        "除夕 包饺子" to d(2, 5, 2027),
        "中秋节 回家" to d(9, 15, 2027),
        "圣诞节 送礼物" to d(12, 25),
        "周五前交论文" to d(12, 18),
        "3天内回复邮件" to d(12, 18),
        "本周内交材料" to d(12, 20),
        "12.25圣诞派对" to d(12, 25),
        "2027.1.3体测" to d(1, 3, 2027),
        "submit report by friday" to d(12, 18),
        "next friday demo" to d(12, 25),
        "2月30日 测试" to null,
        "去3号楼 取快递" to null,
        "坐5号线" to null,
        "周报" to null,
        "整理周报" to null,
        "写周五前端评审稿" to d(12, 18),
    ) { parse(it).date }

    @Test fun `期限`() {
        assertTrue(parse("周五前交论文").deadline)
        assertEquals("前端评审", parse("周五前端评审").title)
        assertFalse(parse("周五前端评审").deadline)
    }

    @Test fun `时长`() = check(
        "背单词 30分钟" to 30,
        "半小时 散步" to 30,
        "写代码 一个半小时" to 90,
        "写代码 1.5小时" to 90,
        "写代码 1小时40分钟" to 100,
        "写代码 两小时" to 120,
        "写代码 2h" to 120,
        "冥想 一刻钟" to 15,
        "写代码 3个番茄" to 75,
        "明天14:00-15:30 开会" to 90,
        "明天下午2点到4点半 开会" to 150,
        "明天8-9点 开会" to 60,
        "明天晚上9点到11点 看球" to 120,
        "写代码" to null,
        "每天跑步30分钟" to 30,
        "提前30分钟提醒 明天3点开会" to null,
    ) { parse(it).durationMin }

    @Test fun `提醒`() = check(
        "明天3点开会 提前10分钟提醒我" to listOf(10),
        "明天3点开会，提前半小时" to listOf(30),
        "明天3点开会 提前一天和1小时提醒" to listOf(1440, 60),
        "明天3点开会 10分钟前提醒" to listOf(10),
        "后天考试 前一天晚上提醒我" to listOf(Lead.EVENING),
        "明天3点开会 不用提醒" to emptyList(),
        "每天8点 吃药 不用提前" to emptyList(),
        "每天8点吃药，不用提前提醒" to emptyList(),
        "明天3点开会" to null,
        "明天提前10分钟到教室" to null,
    ) { parse(it).alerts }

    @Test fun `第一步和备注`() {
        assertEquals("写论文" to "打开文档", parse("写论文 第一步：打开文档").let { it.title to it.firstStep })
        assertEquals("写论文" to "打开文档", parse("写论文，先打开文档").let { it.title to it.firstStep })
        parse("写论文，先打开文档 明天3点 #学习").let {
            assertEquals(listOf("写论文", "打开文档", today.plusDays(1), t(15), listOf("学习")), listOf(it.title, it.firstStep, it.date, it.time, it.tags))
        }
        assertEquals("开会" to "带电脑 A302", parse("明天开会 备注：带电脑 A302").let { it.title to it.note })
        assertEquals("先去银行", parse("先去银行").title)
    }

    @Test fun `普通内容不会被误认`() {
        for (s in listOf(
            "买 3 个苹果", "看第5章", "整理周报", "学一点 Compose 动画", "讲两点意见", "优化 1.0 版本", "加油!", "复习第三节课",
            "看书", "给 a@b.com 回信", "升级到 2.5.0", "整理下午的照片", "买早饭", "去三里屯", "做 100 个俯卧撑", "十个想法",
            "点一点数", "写日记", "周会纪要", "半天没动静", "8个人的座位", "看时间简史",
        )) assertEquals(ParsedTask(s), parse(s), s)
    }

    @Test fun `随便乱拼也不会崩`() {
        val bits = "每|隔|三|3|天|周|一|五|月|号|点|半|到|-|提前|分钟|小时|后|前|内|明天|下|晚上|提醒|#a|!高|开会|，|先|第一步|备注：|共|次|连续|99|0|:|30|/|.| |底|年|工作日|周末|节假日|休息日|跳过|除了|只在|遇|顺延|除外|不用|十|百|两|「|」|the|every|mon|at".split("|")
        val random = java.util.Random(7)
        repeat(20_000) {
            val s = (0..random.nextInt(12)).joinToString("") { bits[random.nextInt(bits.size)] }
            val p = QuickAdd.parse(s, now)
            assertTrue(p.hits.zipWithNext().all { (a, b) -> a.range.last < b.range.first }, s)
            assertTrue(p.repeat == null || p.date != null, s)
        }
    }

    @Test fun `点掉的识别会退回标题`() {
        val text = "明天会更好 歌词"
        assertEquals(today.plusDays(1), parse(text).date)
        val r = QuickAdd.parse(text, now, ignored = setOf("明天"))
        assertNull(r.date)
        assertEquals(text, r.title)
    }

    @Test fun `高亮位置对得上原文`() {
        for (s in listOf("明天下午３點 交报告 #工作 !高", "每隔三天晚上8点 背单词 30分钟 提前10分钟提醒", "写论文，先打开文档 明天3点")) {
            val r = QuickAdd.parse(s, now)
            assertTrue(r.hits.isNotEmpty())
            r.hits.forEach { assertEquals(it.text, s.substring(it.range)) }
            assertTrue(r.hits.zipWithNext().all { (a, b) -> a.range.last < b.range.first }, "$s 重叠")
        }
    }

    @Test fun `粘贴整段日程`() {
        val r = QuickAdd.parseLines(
            """
            周三：
            1. 8:00-9:40 高等数学
            2. 下午2点 英语课 #课程
            - [x] 已经做完的

            12月18日
            - 交实验报告
            · 明天 取快递
            每周五 写周报
            """.trimIndent(),
            now,
        )
        assertEquals(
            listOf(
                Triple("高等数学", d(12, 16), t(8)), Triple("英语课", d(12, 16), t(14)), Triple("交实验报告", d(12, 18), null),
                Triple("取快递", d(12, 16), null), Triple("写周报", d(12, 18), null),
            ),
            r.map { Triple(it.title, it.date, it.time) },
        )
        assertEquals(100, r[0].durationMin)
    }

    @Test fun `写成文字再读回来，结果不变`() {
        val base = Task("x", "交报告", time = t(15), durationMin = 90, tags = listOf("工作", "急"), priority = Priority.HIGH, must = true, firstStep = "打开草稿", note = "A302", alerts = listOf(1440, 60))
        val rules = listOf(
            null, Repeat(RepeatUnit.DAY), Repeat(RepeatUnit.DAY, 3), Repeat(RepeatUnit.WEEK, weekdays = setOf(FRIDAY, MONDAY)), Repeat(RepeatUnit.WEEK, weekdays = Repeat.WORKDAYS),
            Repeat(RepeatUnit.WEEK, weekdays = setOf(SATURDAY, SUNDAY)), Repeat(RepeatUnit.WEEK, 2, setOf(WEDNESDAY)), Repeat(RepeatUnit.MONTH, monthDays = setOf(15, -1)), Repeat(RepeatUnit.MONTH, 3, monthDays = setOf(1)),
            Repeat(RepeatUnit.MONTH, nth = NthWeekday(2, THURSDAY)), Repeat(RepeatUnit.MONTH, nth = NthWeekday(-1, FRIDAY)), Repeat(RepeatUnit.YEAR), Repeat(RepeatUnit.DAY, until = d(3, 1, 2027)),
            Repeat(RepeatUnit.HOUR, 2, from = t(10), to = t(18)),
            Repeat.WORKING, Repeat.RESTING, Repeat(RepeatUnit.DAY, except = Except.HOLIDAY), Repeat(RepeatUnit.DAY, 3, except = Except.REST), Repeat(RepeatUnit.DAY, 2, except = Except.WORKDAY),
            Repeat(RepeatUnit.WEEK, weekdays = setOf(FRIDAY), except = Except.HOLIDAY), Repeat(RepeatUnit.WEEK, weekdays = Repeat.WORKDAYS, except = Except.HOLIDAY),
            Repeat(RepeatUnit.WEEK, weekdays = Repeat.WORKDAYS + SATURDAY), Repeat(RepeatUnit.WEEK, 2, setOf(MONDAY), except = Except.REST, shift = Shift.LATER),
            Repeat(RepeatUnit.MONTH, monthDays = setOf(15), except = Except.REST, shift = Shift.LATER), Repeat(RepeatUnit.MONTH, monthDays = setOf(-1), except = Except.REST, shift = Shift.EARLIER),
            Repeat(RepeatUnit.MONTH, monthDays = setOf(1), except = Except.HOLIDAY, shift = Shift.LATER), Repeat(RepeatUnit.MONTH, 2, nth = NthWeekday(1, MONDAY), except = Except.REST),
            Repeat(RepeatUnit.HOUR, 2, except = Except.REST), Repeat(RepeatUnit.HOUR, 1, weekdays = Repeat.WORKDAYS, from = t(10), to = t(18)), Repeat(RepeatUnit.MINUTE, 45, weekdays = setOf(MONDAY, FRIDAY), except = Except.HOLIDAY),
        )
        for (rule in rules) for (days in if (rule == null) listOf(-400L, -1L, 0L, 1L, 2L, 30L, 400L) else listOf(1L, 30L)) {
            val date = rule?.firstOnOrAfter(today.plusDays(days)) ?: today.plusDays(days)
            val task = base.copy(date = date, repeat = rule, time = if (rule?.intraday == true) rule.from else base.time, durationMin = if (rule?.intraday == true) null else 90)
            val text = QuickAdd.format(task, today)
            val p = parse(text)
            assertEquals(task, base.copy(title = p.title, date = p.date, time = p.time, durationMin = p.durationMin, tags = p.tags, priority = p.priority, must = p.must, firstStep = p.firstStep, note = p.note, alerts = p.alerts, repeat = p.repeat), text)
        }
        for (title in listOf("看书", "明天会更好", "讨论每天的安排", "提前 10 分钟到")) {
            val text = QuickAdd.format(Task("y", title), today)
            assertEquals(ParsedTask(title), parse(text), text)
        }
        assertEquals(emptyList(), parse(QuickAdd.format(Task("y", "看书", date = today, alerts = emptyList()), today)).alerts)
    }

    @Test fun `排除和顺延`() {
        val day = Repeat(RepeatUnit.DAY)
        fun week(vararg d: DayOfWeek, n: Int = 1) = Repeat(RepeatUnit.WEEK, n, d.toSet())
        val m15 = Repeat(RepeatUnit.MONTH, monthDays = setOf(15))
        val notSunday = DayOfWeek.entries.toSet() - SUNDAY
        check(
            "每天早上8点 打卡 跳过休息日" to Repeat.WORKING,
            "每天打卡，周末和节假日除外" to Repeat.WORKING,
            "每天 打卡 除了周末和节假日" to Repeat.WORKING,
            "每天打卡 只在工作日" to Repeat.WORKING,
            "只在工作日打卡" to Repeat.WORKING,
            "每个法定工作日 打卡" to Repeat.WORKING,
            "每天跑步 排除工作日" to Repeat.RESTING,
            "每天 跑步 工作日除外" to Repeat.RESTING,
            "除了工作日每天跑步" to Repeat.RESTING,
            "工作日以外每天跑步" to Repeat.RESTING,
            "跑步 排除工作日" to Repeat.RESTING,
            "每天跑步，只在休息日" to Repeat.RESTING,
            "每个休息日 跑步" to Repeat.RESTING,
            "休息日 睡到自然醒" to Repeat.RESTING,
            "每天跑步 跳过节假日" to day.copy(except = Except.HOLIDAY),
            "每天跑步 节假日休息" to day.copy(except = Except.HOLIDAY),
            "每天背单词，遇到放假不算" to day.copy(except = Except.HOLIDAY),
            "只在放假的时候每天跑步" to Repeat.RESTING,
            "每月15号 还信用卡 遇周末提前 早上9点" to m15.copy(except = Except.REST, shift = Shift.EARLIER),
            "每天背单词 周末不用提醒" to week(*Repeat.WORKDAYS.toTypedArray()),
            "每天背单词 周末除外" to week(*Repeat.WORKDAYS.toTypedArray()),
            "除周日外每天 背单词" to week(*notSunday.toTypedArray()),
            "每天背单词 除了周日" to week(*notSunday.toTypedArray()),
            "每天背单词 周三休息" to week(*(DayOfWeek.entries - WEDNESDAY).toTypedArray()),
            "每天大扫除 周末除外" to week(*Repeat.WORKDAYS.toTypedArray()),
            "每隔三天 浇花 跳过休息日" to Repeat(RepeatUnit.DAY, 3, except = Except.REST),
            "每周六 上课 节假日除外" to week(SATURDAY).copy(except = Except.HOLIDAY),
            "每周一到周五 上课，跳过节假日" to week(*Repeat.WORKDAYS.toTypedArray()).copy(except = Except.HOLIDAY),
            "每周五 交周报 遇节假日提前" to week(FRIDAY).copy(except = Except.HOLIDAY, shift = Shift.EARLIER),
            "每周五交周报，如果遇到节假日就提前到周四" to week(FRIDAY).copy(except = Except.HOLIDAY, shift = Shift.EARLIER),
            "每月15号 还信用卡 遇周末顺延" to m15.copy(except = Except.REST, shift = Shift.LATER),
            "每月15号 还信用卡，遇到休息日提前到工作日" to m15.copy(except = Except.REST, shift = Shift.EARLIER),
            "每月15号交房租，节假日顺延到下一个工作日" to m15.copy(except = Except.HOLIDAY, shift = Shift.LATER),
            "每月15号 对账 周末跳过" to m15.copy(except = Except.REST),
            "工作日每两小时 站起来" to Repeat(RepeatUnit.HOUR, 2, except = Except.REST),
            "每个工作日 每45分钟 站起来" to Repeat(RepeatUnit.MINUTE, 45, except = Except.REST),
            "周一到周五每小时喝水 节假日除外" to Repeat(RepeatUnit.HOUR, until = d(12, 25)).copy(except = Except.HOLIDAY),
            "每周一到周五每小时喝水" to Repeat(RepeatUnit.HOUR, weekdays = Repeat.WORKDAYS),
            "每小时喝水 只在周一到周五" to Repeat(RepeatUnit.HOUR, weekdays = Repeat.WORKDAYS),
            "every weekday 8am standup" to Repeat.WORKING,
            "every day 8am run except holidays" to day.copy(except = Except.HOLIDAY),
            "every day run skip weekends" to week(*Repeat.WORKDAYS.toTypedArray()),
            "每个工作日 站会 提前10分钟提醒" to Repeat.WORKING,
            "每逢工作日提前一晚提醒我 收拾书包" to Repeat.WORKING,
        ) { parse(it, morning).repeat }
        check(
            "每天早上8点 打卡 跳过休息日" to "打卡",
            "每天打卡，周末和节假日除外" to "打卡",
            "只在工作日打卡" to "打卡",
            "除了工作日每天跑步" to "跑步",
            "每周五交周报，如果遇到节假日就提前到周四" to "交周报",
            "每月15号交房租，节假日顺延到下一个工作日" to "交房租",
            "每天背单词 周末不用提醒" to "背单词",
            "每天大扫除 周末除外" to "大扫除",
            "每月15号，遇休息日顺延 交房租" to "交房租",
            "每天提醒我安排节假日值班" to "安排节假日值班",
            "整理节假日安排" to "整理节假日安排",
            "明天 写节假日通知" to "写节假日通知",
            "每周三休息" to "休息",
            "每年12月25日 送礼物 跳过节假日" to "送礼物 跳过节假日",
            "跳过工作日会议" to "跳过工作日会议",
            "讨论项目顺延" to "讨论项目顺延",
            "每天 盼着放假" to "盼着放假",
            "每周一 看看谁的项目要顺延" to "看看谁的项目要顺延",
            "每个周末不用加班" to "不用加班",
            "每天写工作日志" to "写工作日志",
            "每天安排休息日程" to "安排休息日程",
            "every day 8am run except holidays" to "run",
        ) { parse(it, morning).title }
        // 排除的是周末，不是关闭提醒
        assertNull(parse("每天背单词 周末不用提醒").alerts)
        // 没有重复含义时“周末”是日期
        assertEquals(d(12, 19), parse("周末 大扫除").date)
        // 周五晚上的“每个工作日”从下周一开始
        assertEquals(d(12, 21), parse("每个工作日早上8点 打卡", LocalDateTime.of(2026, 12, 18, 20, 0)).date)
        // 元旦放假三天，4 号是下一个工作日
        assertEquals(d(1, 4, 2027), parse("每个工作日早上8点 打卡", LocalDateTime.of(2026, 12, 31, 20, 0)).date)
    }
}

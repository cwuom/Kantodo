package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import moe.ouom.kantodo.core.UseEvent.Kind.BOOT
import moe.ouom.kantodo.core.UseEvent.Kind.CLOSE
import moe.ouom.kantodo.core.UseEvent.Kind.OPEN
import moe.ouom.kantodo.core.UseEvent.Kind.SCREEN_OFF
import moe.ouom.kantodo.core.UseEvent.Kind.SHUTDOWN

class UsageTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 12, 15)
    private fun at(h: Int, m: Int, s: Int = 0, d: LocalDate = day) = d.atTime(h, m, s).atZone(zone).toInstant().toEpochMilli()
    private fun open(t: Long, app: String, page: String = "Main") = UseEvent(t, OPEN, app, page)
    private fun close(t: Long, app: String, page: String = "Main") = UseEvent(t, CLOSE, app, page)
    private val video = "tv.danmaku.bili"
    private val chat = "com.tencent.mm"
    private val gpt = "com.openai.chatgpt"

    @Test fun `开着到关掉算一段`() {
        val got = Usage.days(listOf(open(at(9, 0), video), close(at(9, 30), video)), at(12, 0), zone)
        assertEquals(mapOf(day to mapOf(video to 1800)), got)
    }

    @Test fun `同一个应用里换界面，旧界面晚到的停了不能把时间掐断`() {
        // 系统的顺序：旧界面暂停、新界面启动、旧界面停止
        val e = listOf(
            open(at(9, 0), chat, "Home"), close(at(9, 5), chat, "Home"), open(at(9, 5), chat, "Chat"), close(at(9, 5, 1), chat, "Home"),
            close(at(9, 40), chat, "Chat"),
        )
        assertEquals(2400, Usage.days(e, at(12, 0), zone)[day]!![chat])
    }

    @Test fun `切到别的应用，各算各的`() {
        val e = listOf(
            open(at(9, 0), video), close(at(9, 20), video), open(at(9, 20), chat), close(at(9, 20, 1), video),
            close(at(9, 30), chat),
        )
        val got = Usage.days(e, at(12, 0), zone)[day]!!
        assertEquals(1200, got[video])
        assertEquals(600, got[chat])
    }

    @Test fun `熄屏就停，哪怕没等到应用自己的记录`() {
        val e = listOf(open(at(23, 0), video), UseEvent(at(23, 10), SCREEN_OFF), open(at(7, 0, d = day.plusDays(1)), chat), close(at(7, 5, d = day.plusDays(1)), chat))
        val got = Usage.days(e, at(8, 0, d = day.plusDays(1)), zone)
        assertEquals(600, got[day]!![video])
        assertEquals(mapOf(chat to 300), got[day.plusDays(1)])
    }

    @Test fun `跨零点的一段按天拆开`() {
        val e = listOf(open(at(23, 40), video), close(at(0, 30, d = day.plusDays(1)), video))
        val got = Usage.days(e, at(8, 0, d = day.plusDays(1)), zone)
        assertEquals(1200, got[day]!![video])
        assertEquals(1800, got[day.plusDays(1)]!![video])
    }

    @Test fun `还开着的算到现在`() {
        assertEquals(900, Usage.days(listOf(open(at(9, 0), video)), at(9, 15), zone)[day]!![video])
    }

    @Test fun `没关机就重启了，只算到最后一条记录`() {
        val e = listOf(open(at(9, 0), video), close(at(9, 10), video, "Other"), UseEvent(at(15, 0), BOOT), open(at(15, 1), chat), close(at(15, 2), chat))
        val got = Usage.days(e, at(16, 0), zone)[day]!!
        assertEquals(600, got[video])
        assertEquals(60, got[chat])
    }

    @Test fun `关机就停`() {
        val e = listOf(open(at(9, 0), video), UseEvent(at(9, 5), SHUTDOWN), UseEvent(at(15, 0), BOOT))
        assertEquals(300, Usage.days(e, at(16, 0), zone)[day]!![video])
    }

    @Test fun `漏记了熄屏，一段最多算六小时`() {
        val e = listOf(open(at(1, 0), video), open(at(20, 0), chat), close(at(20, 1), chat))
        assertEquals(6 * 3600, Usage.days(e, at(21, 0), zone)[day]!![video])
    }

    @Test fun `时间往回拨了不会出负数`() {
        val e = listOf(open(at(9, 0), video), close(at(8, 50), video), open(at(9, 10), chat), close(at(9, 20), chat))
        val got = Usage.days(e, at(10, 0), zone)[day]!!
        assertTrue(got.values.all { it > 0 })
        assertEquals(600, got[chat])
    }

    @Test fun `分类：认识的、像游戏的、自己报的`() {
        assertEquals(AppClass.FUN, AppKinds.of(video))
        assertEquals(AppClass.STUDY, AppKinds.of(gpt))
        assertEquals(AppClass.STUDY, AppKinds.of("com.anthropic.claude"))
        assertEquals(AppClass.FUN, AppKinds.of("com.tencent.tmgp.sgame"))
        assertEquals(AppClass.FUN, AppKinds.of("com.miHoYo.Yuanshen"))
        assertEquals(AppClass.OTHER, AppKinds.of("com.example.notes"))
        assertEquals(AppClass.FUN, AppKinds.of("com.example.feed", AppClass.FUN))
        // 微信自报为社交
        assertEquals(AppClass.OTHER, AppKinds.of(chat, AppClass.FUN))
    }

    private fun share(play: Int, study: Int, other: Int) = UseShare(play * 60, study * 60, other * 60)

    @Test fun `占比和算不算多`() {
        val limit = UseLimit(40, 60)
        assertNull(UseShare().percent)
        assertEquals(50, share(60, 30, 30).percent)
        assertTrue(Usage.over(share(60, 30, 30), limit))
        // 时长不足
        assertFalse(Usage.over(share(40, 0, 0), limit))
        // 学习不限时长，并拉低占比
        assertFalse(Usage.over(share(60, 300, 0), limit))
        assertFalse(Usage.over(share(90, 100, 100), limit))
    }

    @Test fun `提醒一次以后，每多半小时再说一次`() {
        val limit = UseLimit(40, 60)
        assertTrue(Usage.warn(share(70, 10, 10), limit, null))
        assertFalse(Usage.warn(share(80, 10, 10), limit, 70 * 60))
        assertTrue(Usage.warn(share(100, 10, 10), limit, 70 * 60))
        // 占比回落后不再提醒
        assertFalse(Usage.warn(share(100, 200, 10), limit, 70 * 60))
    }

    @Test fun `一段时间的汇总`() {
        val kind = { a: String -> AppKinds.of(a) }
        val all = listOf(
            UseDay(day.minusDays(1), listOf(AppTime(video, 7200), AppTime(chat, 1800))),
            UseDay(day, listOf(AppTime(video, 1800), AppTime(gpt, 5400), AppTime(chat, 1800))),
            UseDay(day.minusDays(9), listOf(AppTime(video, 9999))),
        )
        val r = Usage.report(all, Period.last(7, day), UseLimit(), kind)
        assertEquals(listOf(video, gpt, chat), r.apps.map { it.app })
        assertEquals(9000, r.apps[0].seconds)
        assertEquals(UseShare(9000, 5400, 3600), r.share)
        assertEquals(50, r.share.percent)
        assertEquals(1, r.overDays)
        assertTrue(r.on(day.minusDays(1))!!.over)
        assertFalse(r.on(day)!!.over)
        assertNull(r.on(day.minusDays(3)))
    }

    @Test fun `提醒怎么说`() {
        val b = Usage.warning(UseShare(8040, 1200, 2400), listOf("抖音" to 4200, "哔哩哔哩" to 2400, "微博" to 600))
        assertEquals("今天娱乐占了 69%", b.title)
        assertEquals(listOf("已经 2 小时 14 分，抖音 1 小时 10 分，哔哩哔哩 40 分钟。"), b.lines)
        assertEquals("今天娱乐 2 小时 14 分，占 69%", Usage.evening(UseShare(8040, 1200, 2400), UseLimit()))
        assertNull(Usage.evening(UseShare(600, 1200, 2400), UseLimit()))
    }
}

package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import moe.ouom.kantodo.core.Signal.Kind.APP
import moe.ouom.kantodo.core.Signal.Kind.APP_END
import moe.ouom.kantodo.core.Signal.Kind.LOCK
import moe.ouom.kantodo.core.Signal.Kind.SCREEN_OFF
import moe.ouom.kantodo.core.Signal.Kind.SCREEN_ON
import moe.ouom.kantodo.core.Signal.Kind.UNLOCK

class SleepSenseTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val day = LocalDate.of(2026, 12, 14)
    private val plan = SleepWindow(23 * 60, 7 * 60)
    private val habit = Habit.of(plan)
    private val from = "14 08:00"
    private val until = "15 20:00"

    private fun at(s: String) = LocalDateTime.parse("2026-12-${s.take(2)}T${s.drop(3)}").atZone(zone).toEpochSecond()
    private fun hm(t: Long) = SleepStats.hm(t, zone)

    private fun use(from: String, to: String, app: String = "bili") = listOf(
        Signal(at(from), SCREEN_ON), Signal(at(from) + 2, UNLOCK), Signal(at(from) + 3, APP, app),
        Signal(at(to), APP_END, app), Signal(at(to), SCREEN_OFF), Signal(at(to) + 1, LOCK),
    )

    /** 一行感知日志。 */
    private fun move(from: String, to: String, level: Int) = "A ${at(from)} ${(at(to) - at(from)) / 60} $level"
    private fun touch(from: String, to: String) = "T ${at(from)} ${(at(to) - at(from)) / 60}"

    /** 持续移动且有触摸。 */
    private fun held(from: String, to: String) = listOf(move(from, to, 3), touch(from, to))

    /** 有数据但静止。 */
    private fun sense(vararg lines: List<String>, caps: String = "atsp") =
        Sense.parse(listOf("S ${at(from)} 1 $caps", move(from, until, 0)) + lines.flatMap { it }, at(from), at(until))

    private fun find(signals: List<Signal>, sense: Sense?, desk: List<LongRange> = emptyList()) =
        Sleep.detect(day, Sleep.timeline(signals, emptyList(), at(from), at(until), sense, desk), habit, plan, Sleep.need(plan), zone)

    private val morning = use("15 07:10", "15 07:30") + use("15 12:00", "15 19:00")
    private val awake = held("15 07:10", "15 07:30") + held("15 12:00", "15 19:00")

    @Test fun `放着视频睡着了`() {
        // 屏幕亮到 2:30，但 23:41 之后没有触摸和移动
        val signals = use("14 21:00", "15 02:30") + morning
        assertEquals("02:42", hm(find(signals, null).night!!.asleep))
        val n = find(signals, sense(held("14 21:00", "14 23:41"), awake)).night!!
        assertEquals("23:41", hm(n.down))
        assertEquals("23:53", hm(n.asleep))
        assertEquals("07:10", hm(n.woke))
        assertTrue(n.has(SleepNight.SCREEN))
        assertTrue(n.has(SleepNight.SENSED))
        // 入睡后屏幕仍亮的时间不算睡前使用
        assertEquals(41, n.lateMin)
        assertEquals(100, n.confidence)
    }

    @Test fun `读不到触屏就不敢说亮着屏的时候没人在看`() {
        val signals = use("14 21:00", "15 02:30") + morning
        val n = find(signals, sense(listOf(move("14 21:00", "14 23:41", 3)), caps = "a")).night!!
        assertEquals("02:42", hm(n.asleep))
        assertFalse(n.has(SleepNight.SCREEN))
    }

    @Test fun `手机立着看完一集再按电源键是醒着看完的`() {
        // 23:05 后静止，熄屏前按了电源键
        val signals = use("14 22:00", "14 23:50") + morning
        val n = find(signals, sense(held("14 22:00", "14 23:05"), listOf(touch("14 23:49", "14 23:50")), awake)).night!!
        assertEquals("23:50", hm(n.down))
        assertEquals("00:02", hm(n.asleep))
        assertFalse(n.has(SleepNight.SCREEN))
    }

    @Test fun `按电源键那一下落在熄屏的那半分钟里也算数`() {
        // 23:50:30 按电源键熄屏，记在 23:50
        val signals = use("14 22:00", "14 23:50:30") + morning
        val n = find(signals, sense(held("14 22:00", "14 23:05"), listOf(touch("14 23:50", "14 23:51")), awake)).night!!
        assertEquals("23:50", hm(n.down))
        assertFalse(n.has(SleepNight.SCREEN))
    }

    @Test fun `亮着屏睡了三个钟头又醒来关掉`() {
        // 0:10 起静止，3:40 醒来触摸后熄屏
        val signals = use("14 22:00", "15 03:45") + morning
        val n = find(signals, sense(held("14 22:00", "15 00:10"), held("15 03:40", "15 03:45"), awake)).night!!
        assertEquals("00:22", hm(n.asleep))
        assertEquals("07:10", hm(n.woke))
        assertEquals(listOf("03:40"), n.wakes.map { hm(it.at) })
    }

    @Test fun `熄着屏带着手机在外面走不算睡`() {
        val signals = use("14 19:00", "14 23:30") + morning
        assertEquals("23:42", hm(find(signals, null).night!!.asleep))
        val walk = listOf(move("14 23:50", "15 00:40", 3), "W ${at("14 23:52")} s", "W ${at("15 00:20")} s")
        val n = find(signals, sense(held("14 19:00", "14 23:30"), walk, awake)).night!!
        assertEquals("00:40", hm(n.down))
        assertEquals("00:52", hm(n.asleep))
    }

    @Test fun `早上先拿起手机走动过一阵才解锁`() {
        val signals = use("14 19:00", "14 23:40") + use("15 07:15", "15 07:30") + use("15 12:00", "15 19:00")
        assertEquals("07:15", hm(find(signals, null).night!!.woke))
        val n = find(signals, sense(held("14 19:00", "14 23:40"), listOf("W ${at("15 06:40")} p", move("15 06:40", "15 06:50", 3)), held("15 07:15", "15 07:30"))).night!!
        assertEquals("06:40", hm(n.woke))
        assertEquals("23:52", hm(n.asleep))
    }

    @Test fun `睡着以后手机动了几下不算醒`() {
        val signals = use("14 19:00", "14 23:40") + morning
        val n = find(signals, sense(held("14 19:00", "14 23:40"), listOf(move("15 02:00", "15 02:01", 2), move("15 04:30", "15 04:32", 2), move("15 05:10", "15 05:11", 1)), awake)).night!!
        assertEquals("23:52", hm(n.asleep))
        assertEquals("07:10", hm(n.woke))
        assertTrue(n.wakes.isEmpty())
        assertEquals(2, n.stirs)
        assertEquals(0, n.awakeMin)
    }

    @Test fun `熄了屏还在摆弄手机就是还没睡`() {
        val signals = use("14 19:00", "14 23:40") + morning
        val n = find(signals, sense(held("14 19:00", "14 23:40"), listOf(move("14 23:46", "14 23:47", 2), move("14 23:53", "14 23:54", 2)), awake)).night!!
        assertEquals("23:59", hm(n.asleep))
        assertEquals(0, n.stirs)
    }

    @Test fun `电脑上还有人在用就不算睡`() {
        val signals = use("14 19:00", "14 23:00") + morning
        assertEquals("23:12", hm(find(signals, null).night!!.asleep))
        val n = find(signals, null, desk = listOf(at("14 23:10")..at("15 01:30"))).night!!
        assertEquals("01:30", hm(n.down))
        assertEquals("01:42", hm(n.asleep))
    }

    @Test fun `日志认不出的行跳过`() {
        assertNull(Sense.parse(listOf("", "hello", "A x 1 2", "S ${at(from)} 1 at"), at(from), at(until)))
        val s = assertNotNull(Sense.parse(listOf("A ${at("14 22:00")} 3 2", "A ${at("14 22:01")} 1 3", "T ${at("14 22:02")} 1", "W ${at("14 22:10")} p", "W ${at("14 22:11")} s", "Z 1 2 3", "A 12"), at(from), at(until)))
        assertEquals(listOf(2, 3, 2, -1), listOf("14 22:00", "14 22:01", "14 22:02", "14 22:03").map { s.level(at(it)) })
        assertTrue(s.touched(at("14 22:02") + 30))
        assertFalse(s.touched(at("14 22:01")))
        assertTrue(s.touch)
        assertEquals(2, s.level(at("14 22:10")))
        assertTrue(s.walked(at("14 22:11")))
        assertFalse(s.still(at("14 22:03")))
        assertEquals(-1, s.level(at("13 22:00")))
    }
}

class RhythmTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val today = LocalDate.of(2026, 12, 15) // 周二
    private val plan = SleepWindow(23 * 60, 7 * 60)

    /** [bed] 和 [wake] 为钟点，过零点的加 24，如 25.5 为 1:30。 */
    private fun night(ago: Long, bed: Double, wake: Double, flags: Int = 0): SleepNight {
        val d = today.minusDays(ago)
        val base = d.atStartOfDay(zone).toEpochSecond()
        val a = base + (bed * 3600).toLong()
        return SleepNight(d, a - 720, a, base + ((wake + 24) * 3600).toLong(), flags = flags, planBed = plan.bed, planWake = plan.wake)
    }

    private fun clock(m: Int) = SleepStats.clock(m)

    @Test fun `没有记录就按计划来`() {
        val r = SleepStats.rhythm(emptyList(), plan, null, today, zone)
        assertEquals(480 to 0, r.need to r.basis)
        assertEquals(listOf("23:00", "07:00", "22:45", "23:00"), listOf(r.asleep, r.rise, r.lights, r.tonight).map(::clock))
        assertEquals(0, r.step)
        assertEquals(480, r.minutes)
        assertNull(r.onset)
    }

    @Test fun `睡得太晚就一晚一晚往前挪`() {
        val r = SleepStats.rhythm((1L..10L).map { night(it, 25.5, 7.0) }, plan, null, today, zone)
        assertEquals("01:30", clock(r.onset!!))
        assertEquals("23:00", clock(r.asleep))
        assertEquals(20, r.step)
        assertEquals("01:10", clock(r.tonight))
        assertEquals("00:55", clock(r.lights))
        assertEquals(listOf("01:10", "00:50", "00:30", "00:10", "23:50", "23:30", "23:10", "23:00"), r.path.map(::clock))
        assertEquals(350, r.minutes)
        assertTrue("每晚早 20 分钟，8 晚后到" in SleepStats.say(r))
    }

    @Test fun `差得不多就直接到位，欠了觉再早一点`() {
        // 平均 23:15 入睡、6 点起床，有睡眠欠账
        val r = SleepStats.rhythm((1L..7L).map { night(it, 23.25, 6.0) }, plan, null, today, zone)
        assertEquals(0, r.step)
        assertTrue(r.debt >= 300)
        assertEquals(30, r.extra)
        assertEquals("22:30", clock(r.tonight))
        assertEquals("22:15", clock(r.lights))
        assertEquals("08:00", clock(r.lie))
    }

    @Test fun `本来就睡得早的不往后拉`() {
        val r = SleepStats.rhythm((1L..7L).map { night(it, 22.0, 7.0) }, plan, null, today, zone)
        assertEquals("22:00", clock(r.tonight))
        assertTrue("保持就行" in SleepStats.say(r))
    }

    @Test fun `身体要睡多久看不上闹钟的休息日`() {
        // 工作日 6.5 小时，周末自然醒 9 小时
        val nights = (1L..28L).map { ago ->
            val d = today.minusDays(ago)
            if (Sleep.free(d)) night(ago, 24.0, 9.0) else night(ago, 24.5, 7.0, SleepNight.ALARM)
        }
        val (need, basis) = SleepStats.needOf(nights)
        assertEquals(8, basis)
        // 周均约 7 小时 13 分，与休息日的 9 小时取中间
        assertEquals(485, need)
        // 未设时段时，起床时间取工作日平均
        val r = SleepStats.rhythm(nights, null, null, today, zone)
        assertEquals("07:00", clock(r.rise))
        assertEquals("22:55", clock(r.asleep))
        // 有目标时按目标
        assertEquals("23:30", clock(SleepStats.rhythm(nights, plan, 450, today, zone).asleep))
    }
}

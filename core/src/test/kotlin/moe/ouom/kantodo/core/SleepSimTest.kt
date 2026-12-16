package moe.ouom.kantodo.core

import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.Random
import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertTrue
import moe.ouom.kantodo.core.Signal.Kind.APP
import moe.ouom.kantodo.core.Signal.Kind.APP_END
import moe.ouom.kantodo.core.Signal.Kind.LOCK
import moe.ouom.kantodo.core.Signal.Kind.SCREEN_OFF
import moe.ouom.kantodo.core.Signal.Kind.SCREEN_ON
import moe.ouom.kantodo.core.Signal.Kind.UNLOCK

/** 按几种作息生成模拟夜晚，与已知的入睡和起床时间比较。 */
class SleepSimTest {
    private val zone = ZoneId.of("Asia/Shanghai")
    private val start = LocalDate.of(2026, 10, 12)

    /** [bed] [rise] 为从中午起的分钟数，[sd] 为每日波动。 */
    private class Person(val name: String, val bed: Int, val rise: Int, val sd: Int, val weekend: Int, val plan: SleepWindow?)

    private class Truth(val day: LocalDate, val asleep: Long, val woke: Long, val allNight: Boolean)

    private val people = listOf(
        Person("按时睡的", 11 * 60, 19 * 60, 20, 30, SleepWindow(23 * 60, 7 * 60)),
        Person("熬夜的", 14 * 60, 20 * 60 + 30, 50, 120, SleepWindow(23 * 60, 7 * 60)),
        Person("没定时段的夜猫子", 15 * 60, 23 * 60, 60, 60, null),
        Person("很不规律的", 13 * 60, 20 * 60, 110, 150, SleepWindow(23 * 60 + 30, 7 * 60 + 30)),
    )

    private fun Random.between(a: Int, b: Int) = a + nextInt(b - a + 1)
    private fun Random.chance(p: Double) = nextDouble() < p

    private fun MutableList<Signal>.use(from: Long, to: Long, app: String) {
        add(Signal(from, SCREEN_ON)); add(Signal(from + 1, UNLOCK)); add(Signal(from + 2, APP, app))
        add(Signal(to, APP_END, app)); add(Signal(to, SCREEN_OFF)); add(Signal(to + 1, LOCK))
    }

    /** 清醒时段内零散的使用，偶尔有较长空档。 */
    private fun MutableList<Signal>.awake(r: Random, from: Long, to: Long, endOnPhone: Boolean) {
        var t = from
        while (t < to - 120) {
            val len = minOf(r.between(1, 25) * 60L, to - t)
            use(t, t + len, listOf("bili", "wechat", "douyin", "zhihu")[r.nextInt(4)])
            t += len
            // 白天常有一两小时空档，睡前三小时内约十分之一的概率
            val late = endOnPhone && t > to - 3 * 3600
            var gap = if (r.chance(if (late) 0.013 else 0.12)) (if (late) r.between(60, 150) else r.between(60, 260)) else r.between(2, 45)
            if (endOnPhone && !late && t + gap * 60L > to - 3 * 3600) gap = r.between(2, 45)
            t += gap * 60L
        }
        // 睡前最后一次使用
        if (endOnPhone) use(to - r.between(3, 30) * 60L, to, "bili")
    }

    private fun simulate(p: Person, seed: Long, nights: Int): Pair<List<Signal>, List<Truth>> {
        val r = Random(seed)
        val out = ArrayList<Signal>()
        val truth = ArrayList<Truth>()
        var up = start.atTime(8, 0).atZone(zone).toEpochSecond()
        for (k in 0 until nights) {
            val day = start.plusDays(k.toLong())
            val noon = day.atTime(12, 0).atZone(zone).toEpochSecond()
            val free = Sleep.free(day)
            if (r.chance(0.03)) {
                val next = noon + 24 * 3600 + r.between(-60, 60) * 60L
                out.awake(r, up, noon + 8 * 3600L, false)
                // 通宵，没有长空档
                var t = noon + 8 * 3600L
                while (t < next) { out.use(t, t + 20 * 60L, "game"); t += 35 * 60L }
                truth += Truth(day, 0, 0, true)
                up = next
                continue
            }
            val down = noon + (p.bed + (if (free) p.weekend else 0) + (r.nextGaussian() * p.sd).toInt()) * 60L
            val asleep = down + r.between(4, 25) * 60L
            var woke = noon + (p.rise + (if (free) p.weekend else 0) + (r.nextGaussian() * (if (free) p.sd else p.sd / 3)).toInt()) * 60L
            if (woke < asleep + 150 * 60L) woke = asleep + 150 * 60L
            out.awake(r, up, down, true)
            // 夜间通知和醒来
            repeat(r.between(0, 6)) { val t = asleep + r.nextInt((woke - asleep).toInt()); out.add(Signal(t, SCREEN_ON)); out.add(Signal(t + r.between(4, 10), SCREEN_OFF)) }
            if (woke - asleep > 4 * 3600 && r.chance(0.25)) { val t = asleep + r.between(100, ((woke - asleep) / 60 - 60).toInt()) * 60L; out.use(t, t + r.between(1, 9) * 60L, "wechat") }
            if (woke - asleep > 4 * 3600 && r.chance(0.12)) { val t = asleep + r.between(100, ((woke - asleep) / 60 - 60).toInt()) * 60L; out.add(Signal(t, SCREEN_ON)); out.add(Signal(t + r.between(21, 45), SCREEN_OFF)) }
            // 工作日闹钟，偶尔赖床
            if (!free && r.chance(0.8)) {
                out.add(Signal(woke, APP, "com.android.deskclock")); out.add(Signal(woke + 1, SCREEN_ON))
                out.add(Signal(woke + 40, APP_END, "com.android.deskclock")); out.add(Signal(woke + 40, SCREEN_OFF))
                up = woke + (if (r.chance(0.3)) r.between(5, 20) else r.between(1, 3)) * 60L
            } else up = woke
            truth += Truth(day, asleep, woke, false)
        }
        out.awake(r, up, up + 6 * 3600, false)
        return out to truth
    }

    @Test fun `造出来的一千多个夜晚`() {
        val on = ArrayList<Long>()
        val off = ArrayList<Long>()
        var missed = 0
        var total = 0
        var falseNone = 0
        var caughtNone = 0
        var none = 0
        val report = StringBuilder()
        var far = 0
        for (p in people) for (seed in 1L..12L) {
            val (signals, truth) = simulate(p, seed * 31 + p.bed, 28)
            val from = start.atTime(8, 0).atZone(zone).toEpochSecond()
            val until = signals.maxOf { it.at } + 60
            val line = Sleep.timeline(signals, emptyList(), from, until)
            val found = Sleep.scan(truth.map { it.day }, line, emptyList(), p.plan, Sleep.need(p.plan), zone).associateBy { it.day }
            val pon = ArrayList<Long>()
            for (t in truth.dropLast(1)) {
                val n = found[t.day]
                if (t.allNight) { none++; if (n != null && n.none) caughtNone++; continue }
                total++
                if (n == null) { missed++; continue }
                if (n.none) { falseNone++; continue }
                on += abs(n.asleep - t.asleep) / 60; off += abs(n.woke - t.woke) / 60; pon += abs(n.asleep - t.asleep) / 60
                if (abs(n.asleep - t.asleep) > 3600 || abs(n.woke - t.woke) > 3600) far++
            }
            if (seed == 1L) report.append("${p.name}: 入睡误差中位 ${pon.sorted()[pon.size / 2]} 分\n")
        }
        fun List<Long>.q(f: Double) = sorted()[((size - 1) * f).toInt()]
        report.append("共 $total 晚，没认出来 $missed，误判通宵 $falseNone，有一头差出一小时的 $far；通宵 $none 晚认出 $caughtNone\n")
        report.append("入睡误差 中位 ${on.q(0.5)} 90% ${on.q(0.9)} 95% ${on.q(0.95)} 分；超过 1 小时的 ${on.count { it > 60 }}\n")
        report.append("醒来误差 中位 ${off.q(0.5)} 90% ${off.q(0.9)} 95% ${off.q(0.95)} 分；超过 1 小时的 ${off.count { it > 60 }}\n")
        File("build/sleep-sim.txt").writeText(report.toString())
        assertTrue(missed + falseNone <= total * 0.03, report.toString())
        assertTrue(far <= total * 0.08, report.toString())
        assertTrue(on.q(0.5) <= 10 && on.q(0.9) <= 30, report.toString())
        assertTrue(off.q(0.5) <= 5 && off.q(0.9) <= 30, report.toString())
        assertTrue(caughtNone >= none * 0.8, report.toString())
    }
}

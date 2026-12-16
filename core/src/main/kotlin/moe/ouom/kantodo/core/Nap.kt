package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** 白天的一次小睡。[day] 是醒着的那一天，时间均为 epoch 秒。 */
data class Nap(
    val day: LocalDate,
    val asleep: Long,
    val woke: Long,
    /** 置信度，0 到 100。 */
    val confidence: Int,
    val flags: Int = 0,
    /** 用户确认过的结果，未确认为 null。 */
    val real: Boolean? = null,
) {
    val minutes: Int get() = ((woke - asleep) / 60).toInt()

    /** 计入统计：用户确认，或未确认但置信度足够。 */
    val counted: Boolean get() = real ?: (confidence >= SURE)

    /** 需要询问用户。 */
    val asking: Boolean get() = real == null && confidence < SURE

    fun has(flag: Int): Boolean = flags and flag != 0

    companion object {
        const val ALARM = 1
        /** 手机全程静止，有感知记录佐证。 */
        const val SENSED = 2
        const val SHORT = 4
        /** 入睡时屏幕可能还亮着。 */
        const val SCREEN = 8

        /** 达到此分数直接计入。 */
        const val SURE = 65
        /** 低于此分数忽略。 */
        const val LEAST = 40
    }
}

/**
 * 手机静止不等于睡着，所以综合几项证据打分：是否全程静止、前一晚是否睡眠不足、
 * 是否在午后、是否被闹钟叫醒、用户对相近时段的历史确认。
 */
object Naps {
    private const val MIN = 60L
    private const val SHORTEST = 30 * MIN
    /** 没有睡眠不足时，安静超过此时长多半是手机不在身边。 */
    private const val LONGEST = 240 * MIN
    /** 起床后一个半小时内的空档归入夜间睡眠。 */
    private const val AFTER_WAKE = 90 * MIN
    /** 距离平时入睡不到两个半小时的归入夜间睡眠。 */
    private const val BEFORE_BED = 150 * MIN
    private const val LATENCY = 10 * MIN
    private const val LEARN_DAYS = 42L

    /**
     * 两端都有活动才算，未结束的空档不处理。
     */
    fun find(day: LocalDate, line: Timeline, nights: List<SleepNight>, history: List<Nap>, plan: SleepWindow?, need: Int, zone: ZoneId): List<Nap> {
        val known = nights.filter { !it.skipped }
        val prev = known.find { it.day == day.minusDays(1) }
        val next = known.find { it.day == day }
        val habit = Habit.learn(known.filter { it.day < day }, plan, zone)
        val up = prev?.takeIf { !it.none }?.woke ?: (Sleep.clock(day.minusDays(1), habit.onset, zone) + habit.length * MIN)
        val usual = min(Sleep.clock(day, habit.onset, zone), plan?.let { Sleep.clock(day, it.bed, zone) } ?: Long.MAX_VALUE)
        val bed = min(usual, next?.takeIf { !it.none }?.down ?: Long.MAX_VALUE)
        val lo = up + AFTER_WAKE
        val hi = bed - BEFORE_BED
        if (hi - lo < SHORTEST) return emptyList()
        val short = prev?.let { if (it.none) need else need - it.minutes }
        val longest = if ((short ?: 0) >= 150) (need + 60) * MIN else LONGEST
        val sense = line.sense
        // 屏幕自己亮起而手机未动，是通知
        fun passing(b: Bout) = sense != null && b.kind == Awake.GLANCE && b.seconds <= 90 && sense.level(b.from) >= 0 && sense.still(b.from) && sense.still(b.to)
        val awake = line.bouts.filterNot(::passing)
        val told = history.filter { it.real != null && it.day != day && abs(it.day.toEpochDay() - day.toEpochDay()) <= LEARN_DAYS }
        val out = ArrayList<Nap>()
        for (k in 0 until awake.lastIndex) {
            val a = awake[k].to
            val after = awake[k + 1]
            val b = after.from
            val quiet = b - a
            if (a < lo || b > hi || quiet < SHORTEST || quiet > longest) continue
            // 关机期间没有数据
            if (line.blind.any { it.first < b && it.last > a }) continue
            if (known.any { !it.none && it.asleep < b && it.woke > a }) continue
            val sensed = sense != null && sense.covered(a, b) >= 0.85
            val alarm = after.alarm || after.kind == Awake.ALARM
            val lit = line.idle.sumOf { (min(it.last, b) - max(it.first, a)).coerceAtLeast(0) } * 2 > quiet
            val mid = (a + b) / 2
            var c = 30
            if (sensed) c += 20
            if (alarm) c += 25
            c += when {
                short == null -> -5
                short >= 150 -> 20
                short >= 60 -> 12
                short <= 15 -> -8
                else -> 0
            }
            // 醒来后五到十小时是午后困倦期
            val since = (mid - up) / MIN
            if (since in 300..600) c += 10 else if (since < 180) c -= 10
            val length = quiet / MIN
            if (length <= 120) c += 5 else if (length > 180 && (short ?: 0) < 60) c -= 15
            // 手机频繁被碰，人多半醒着
            val stirs = line.stirs.count { it > a + 20 * MIN && it < b }
            if (stirs * 60 > length * 3) c -= 10
            if (lit) c -= 10
            val clock = Sleep.minuteOf(mid, zone)
            val same = told.filter { abs(Sleep.turn(Sleep.minuteOf((it.asleep + it.woke) / 2, zone) - clock)) <= 90 }
            c += min(20, 8 * same.count { it.real == true }) - min(30, 10 * same.count { it.real == false })
            // 既无感知记录也没有闹钟佐证时，最多到询问
            if (!sensed && !alarm) c = min(c, Nap.SURE - 5)
            c = c.coerceIn(0, 100)
            if (c < Nap.LEAST) continue
            var asleep = a + min(LATENCY, quiet / 4)
            line.stirs.filter { it > a && it <= a + 20 * MIN }.maxOrNull()?.let { asleep = max(asleep, min(it + 5 * MIN, b - 20 * MIN)) }
            if (b - asleep < 20 * MIN) continue
            val flags = (if (alarm) Nap.ALARM else 0) or (if (sensed) Nap.SENSED else 0) or (if ((short ?: 0) >= 60) Nap.SHORT else 0) or (if (lit) Nap.SCREEN else 0)
            out += Nap(day, asleep, b, c, flags)
        }
        return out
    }

    /** 合并新旧结果，保留用户确认过的。 */
    fun merge(old: List<Nap>, found: List<Nap>): List<Nap> {
        val kept = old.filter { it.real != null }
        return (kept + found.filter { f -> kept.none { it.asleep < f.woke && f.asleep < it.woke } }).sortedBy { it.asleep }
    }

    fun minutes(naps: List<Nap>): Map<LocalDate, Int> = naps.filter { it.counted }.groupBy { it.day }.mapValues { (_, v) -> v.sumOf { it.minutes } }

    fun say(n: Nap, zone: ZoneId): String = Txt.FROM_TO(SleepStats.hm(n.asleep, zone), SleepStats.hm(n.woke, zone))
}

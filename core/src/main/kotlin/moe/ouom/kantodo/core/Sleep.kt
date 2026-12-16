package moe.ouom.kantodo.core

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

private const val DAY = 1440
private const val MIN = 60L
private const val HOUR = 3600L

data class Signal(val at: Long, val kind: Kind, val app: String? = null) {
    enum class Kind { SCREEN_ON, SCREEN_OFF, UNLOCK, LOCK, APP, APP_END, BOOT, SHUTDOWN, PLUG, UNPLUG }
}

/**
 * USE 使用手机，FOCUS 专注，ALARM 闹钟，GLANCE 短暂亮屏，MOVE 熄屏移动，DESK 使用电脑。
 */
enum class Awake(val rank: Int) {
    USE(0), FOCUS(1), ALARM(4), GLANCE(5), MOVE(3), DESK(2);

    /** 明确醒着，而不是短暂动了一下。 */
    val strong: Boolean get() = rank <= 3
}

/** 一段连续的清醒，[active] 是亮屏秒数。 */
data class Bout(val from: Long, val to: Long, val kind: Awake, val active: Long, val apps: Map<String, Long> = emptyMap(), val alarm: Boolean = false) {
    val seconds: Long get() = to - from

    operator fun plus(o: Bout): Bout {
        val all = HashMap(apps)
        o.apps.forEach { (k, v) -> all.merge(k, v, Long::plus) }
        return Bout(from, max(to, o.to), if (o.kind.rank < kind.rank) o.kind else kind, active + o.active, all, alarm || o.alarm)
    }

    /** 截取 [a] 到 [b]，应用用时按比例分摊。 */
    fun part(a: Long, b: Long): Bout {
        val f = (b - a).toDouble() / seconds.coerceAtLeast(1)
        return copy(from = a, to = b, active = b - a, apps = apps.mapValues { (it.value * f).toLong() })
    }
}

/**
 * 移动级别：0 静止，1 碰了一下，2 断续，3 持续；-1 无数据。
 */
class Sense private constructor(private val base: Long, private val levels: ByteArray, private val touches: BooleanArray, private val walks: BooleanArray, /** 读得到触屏。 */ val touch: Boolean) {
    val from: Long get() = base * MIN
    val until: Long get() = (base + levels.size) * MIN

    private fun index(at: Long): Int = (Math.floorDiv(at, MIN) - base).toInt()

    fun level(at: Long): Int = index(at).let { if (it in levels.indices) levels[it].toInt() else -1 }

    fun touched(at: Long): Boolean = index(at).let { it in touches.indices && touches[it] }

    /** 这一分钟触发过明显移动传感器（走路、坐车）。 */
    fun walked(at: Long): Boolean = index(at).let { it in walks.indices && walks[it] }

    /** 有数据、基本静止且无触摸。 */
    fun still(at: Long): Boolean = level(at).let { it == 0 || it == 1 } && !touched(at)

    /** [from] 到 [to] 之间有数据的比例。 */
    fun covered(from: Long, to: Long): Double {
        val a = max(index(from), 0)
        val b = min(index(to), levels.size)
        if (to <= from) return 0.0
        var n = 0
        for (i in a until b) if (levels[i] >= 0) n++
        return n * MIN.toDouble() / (to - from)
    }

    companion object {
        /**
         * `S 时间 版本 能力`、`A 时间 分钟数 级别`、`T 时间 分钟数`、`W 时间 s
         * p`。无法识别的行跳过。
         */
        fun parse(lines: List<String>, from: Long, until: Long): Sense? {
            val base = Math.floorDiv(from, MIN)
            val size = (Math.floorDiv(until, MIN) - base + 1).toInt()
            if (size <= 0 || size > 60 * DAY) return null
            val levels = ByteArray(size) { -1 }
            val touches = BooleanArray(size)
            val walks = BooleanArray(size)
            var touch = false
            var any = false
            for (line in lines) {
                val p = line.trim().split(' ')
                if (p.size < 3) continue
                val at = p[1].toLongOrNull() ?: continue
                val i = (Math.floorDiv(at, MIN) - base).toInt()
                when (p[0]) {
                    "S" -> if (p.size >= 4 && 't' in p[3]) touch = true
                    "A" -> {
                        val n = p[2].toIntOrNull() ?: continue
                        val lv = p.getOrNull(3)?.toIntOrNull()?.coerceIn(0, 3) ?: continue
                        for (k in max(i, 0) until min(i + n, size)) { if (lv > levels[k]) levels[k] = lv.toByte(); any = true }
                    }
                    "T" -> {
                        val n = p[2].toIntOrNull() ?: continue
                        touch = true
                        for (k in max(i, 0) until min(i + n, size)) { touches[k] = true; any = true }
                    }
                    "W" -> if (i in 0 until size) {
                        // 拿起至少算动过，走路坐车算持续移动
                        val lv = if (p[2] == "s") 3 else 2
                        if (lv > levels[i]) levels[i] = lv.toByte()
                        if (p[2] == "s") walks[i] = true
                        any = true
                    }
                }
            }
            return if (any) Sense(base, levels, touches, walks, touch) else null
        }
    }
}

/** [from] 到 [until] 之间的全部活动。[spans] 是每次亮屏，[bouts] 是合并后的清醒段，[blind] 是关机时段。 */
class Timeline(
    val bouts: List<Bout>,
    val spans: List<Bout>,
    val blind: List<LongRange>,
    val from: Long,
    val until: Long,
    val keyguard: Boolean,
    /** 屏幕亮着但无活动的时段，不算清醒。 */
    val idle: List<LongRange> = emptyList(),
    /** 熄屏时手机被碰动的时刻。 */
    val stirs: List<Long> = emptyList(),
    val sense: Sense? = null,
)

data class Wake(val at: Long, val minutes: Int, val kind: Awake, val app: String? = null)

data class AppUse(val app: String, val minutes: Int)

/**
 * [down] 是最后一次放下手机，[asleep] 是估计的入睡时间。
 */
data class SleepNight(
    val day: LocalDate,
    val down: Long,
    val asleep: Long,
    val woke: Long,
    val wakes: List<Wake> = emptyList(),
    /** 夜间清醒分钟数，含重新入睡的时间。 */
    val awakeMin: Int = 0,
    /** 过了睡觉时间仍在用手机的分钟数，未设时段为 0。 */
    val lateMin: Int = 0,
    /** 睡前一个半小时内使用最多的应用。 */
    val apps: List<AppUse> = emptyList(),
    /** 置信度，0 到 100。 */
    val confidence: Int = 100,
    val flags: Int = 0,
    val planBed: Int? = null,
    val planWake: Int? = null,
    val edited: Boolean = false,
    val skipped: Boolean = false,
    /** 睡着后手机被碰动的次数，手机在床上才有意义。 */
    val stirs: Int = 0,
) {
    val minutes: Int get() = max(0, ((woke - asleep) / MIN).toInt() - awakeMin)
    val none: Boolean get() = has(NONE)
    fun has(flag: Int): Boolean = flags and flag != 0

    /** 计划入睡时间对应到这一晚的时刻。 */
    fun bedAt(zone: ZoneId): Long? = planBed?.let { Sleep.clock(day, it, zone) }

    /** 比计划晚的分钟数，提前为负。 */
    fun lateBy(zone: ZoneId): Int? = bedAt(zone)?.let { ((asleep - it) / MIN).toInt() }

    companion object {
        /** 很早就放下手机，入睡时间按计划估算。 */
        const val EST_ONSET = 1
        /** 醒来很久才碰手机，醒来时间为估算。 */
        const val EST_WAKE = 2
        /** 期间关过机。 */
        const val BLIND = 4
        const val ALARM = 8
        const val SNOOZE = 16
        const val NONE = 32
        /** 另有时段同样像睡眠。 */
        const val UNSURE = 64
        /** 有感知记录佐证。 */
        const val SENSED = 128
        /** 入睡时屏幕还亮着。 */
        const val SCREEN = 256
    }
}

/** 平时的入睡和起床时间（当天第几分钟）。记录少时偏向计划值。 */
data class Habit(val onset: Int, val wake: Int, val onsetSpread: Int = 75, val wakeSpread: Int = 75, val nights: Int = 0) {
    val length: Int get() = Math.floorMod(wake - onset, DAY).let { if (it == 0) 480 else it }

    /** 该钟点平时处于睡眠的概率，0.2 到 1。 */
    fun asleep(minute: Int): Double {
        val half = length / 2.0
        val x = Math.floorMod(minute - onset - length / 2 + DAY / 2, DAY) - DAY / 2
        return FLOOR + (1 - FLOOR) * sig((x + half) / onsetSpread * STEEP) * sig((half - x) / wakeSpread * STEEP)
    }

    companion object {
        private const val FLOOR = 0.2
        private const val STEEP = 1.7
        private fun sig(x: Double) = 1 / (1 + exp(-x))

        fun of(plan: SleepWindow?): Habit =
            if (plan == null) Habit(23 * 60 + 30, 7 * 60 + 30, 120, 120) else Habit(Math.floorMod(plan.bed + 20, DAY), plan.wake)

        /** 只用可信的夜晚学习，估算的一端不参与。 */
        fun learn(history: List<SleepNight>, plan: SleepWindow?, zone: ZoneId): Habit {
            val base = of(plan)
            val good = history.filter { !it.skipped && !it.none && (it.edited || it.confidence >= 50) }.sortedByDescending { it.day }.take(28)
            val (o, os) = blend(base.onset, base.onsetSpread, good.filter { it.edited || !it.has(SleepNight.EST_ONSET) }.map { Sleep.minuteOf(it.asleep, zone) })
            val (w, ws) = blend(base.wake, base.wakeSpread, good.filter { it.edited || !it.has(SleepNight.EST_WAKE) }.map { Sleep.minuteOf(it.woke, zone) })
            return Habit(o, w, os, ws, good.size)
        }

        private fun blend(prior: Int, spread: Int, seen: List<Int>): Pair<Int, Int> {
            if (seen.size < 3) return prior to spread
            val (mid, mad) = Sleep.center(seen)
            // 满八晚后完全采用实际值
            val w = (seen.size / 8.0).coerceAtMost(1.0)
            return Math.floorMod(prior + (w * Sleep.turn(mid - prior)).roundToInt(), DAY) to (w * mad + (1 - w) * spread).roundToInt().coerceIn(40, 120)
        }
    }
}

/** [night] 为 null 且 [pending] 为真：这一晚尚未结束。两者都没有：数据不足。 */
data class Detection(val night: SleepNight?, val pending: Boolean = false)

/**
 * 先把零散的亮屏合并成清醒段，中间的空档是候选睡眠；再枚举起止空档的组合并打分：
 * 按该钟点平时的睡眠概率加减分，连续安静越久加分越多，中途每次醒来扣分，取最高分。
 */
object Sleep {
    /** 间隔小于此值的亮屏视为连续。 */
    private const val MERGE = 3 * MIN
    /** 锁屏状态亮屏超过此时长才算在看，更短的多为通知。 */
    private const val GLANCE = 20L
    /** 放下手机到入睡的默认估计。 */
    private const val LATENCY = 12 * MIN
    /** 清醒超过此时长，前后不算同一觉。 */
    private const val BRIDGE = 150 * MIN
    /** 两次使用之间短于此时长的空档不算入睡。 */
    private const val STRETCH = 40 * MIN
    private const val MIN_SCORE = 45.0
    /** 睡眠概率高于此值的钟点才加分。 */
    private const val LIKELY = 0.35
    /** 连续安静超过两小时后，每分钟的额外加分。 */
    private const val LONG_FROM = 120
    private const val LONG_GAIN = 0.35
    private const val MIN_SLEEP = 60
    /** 亮屏但无触摸无移动超过此时长，视为没在看。 */
    private const val PASSIVE_END = 20 * MIN
    /** 无活动超过此时长，即使之后又碰了也视为睡着过。 */
    private const val PASSIVE_MID = 75 * MIN
    private val CLOCK = Regex("clock|alarm", RegexOption.IGNORE_CASE)

    private class Span(val from: Long, var unlocked: Boolean, var seen: Boolean) {
        var touch = from
        var alarm = false
        var app: String? = null
        var since = 0L
        val apps = HashMap<String, Long>()

        fun start(name: String, at: Long) {
            stop(at)
            app = name
            since = at
            if (!unlocked && CLOCK.containsMatchIn(name)) alarm = true
        }

        fun stop(at: Long) {
            val a = app ?: return
            if (at > since) apps.merge(a, at - since, Long::plus)
            app = null
        }

        fun bout(to: Long, keyguard: Boolean): Bout? {
            val len = to - from
            val kind = when {
                // 未设锁屏的手机每次亮屏都是解锁状态，短的仍按通知处理
                unlocked && (keyguard || apps.isNotEmpty() || len >= GLANCE) -> Awake.USE
                unlocked -> return null
                alarm -> Awake.ALARM
                len < GLANCE -> return null
                apps.isNotEmpty() -> Awake.USE  // 锁屏上接电话、拍照
                else -> Awake.GLANCE
            }
            return Bout(from, to, kind, len, apps, alarm)
        }
    }

    /** 从 [b] 里移除亮屏但无活动的部分，记入 [idle]。 */
    private fun trim(b: Bout, sense: Sense, idle: MutableList<LongRange>): List<Bout> {
        if (b.kind != Awake.USE || b.active <= 0 || b.seconds < PASSIVE_END) return listOf(b)
        val out = ArrayList<Bout>()
        var start = b.from
        var run = -1L
        var m = (b.from / MIN + 1) * MIN
        fun piece(to: Long) { if (to - start >= GLANCE) out += b.part(start, to) }
        // 按电源键熄屏的那一分钟也算活动
        while (m <= b.to) {
            if (sense.still(m)) { if (run < 0) run = m }
            else {
                if (run >= 0 && m - run >= PASSIVE_MID) { piece(run); idle += run..m; start = m }
                run = -1
            }
            m += MIN
        }
        if (run >= 0 && b.to - run >= PASSIVE_END) { piece(run); idle += run..b.to } else piece(b.to)
        return out
    }

    /** 熄屏移动：连续几分钟或走路算清醒，零星一两下记入 [stirs]。 */
    private fun motion(sense: Sense, screens: List<Bout>, from: Long, until: Long, raw: MutableList<Bout>, stirs: MutableList<Long>) {
        val on = screens.sortedBy { it.from }
        var s = 0
        fun lit(at: Long): Boolean {
            while (s < on.size && on[s].to <= at) s++
            return s < on.size && on[s].from < at + MIN
        }
        var start = -1L
        var last = -1L
        var n = 0
        var hard = 0
        var walk = false
        fun end() {
            if (start < 0) return
            if ((n >= 5 && hard >= 2) || (walk && n >= 2)) raw += Bout(start, last + MIN, Awake.MOVE, 0) else stirs += start
            start = -1; n = 0; hard = 0; walk = false
        }
        var m = (max(from, sense.from) + MIN - 1) / MIN * MIN
        val stop = min(until, sense.until)
        while (m < stop) {
            val lv = sense.level(m)
            if (lv >= 2 && !lit(m)) {
                if (start >= 0 && m - last > 3 * MIN) end()
                if (start < 0) start = m
                last = m
                n++
                if (lv >= 3) hard++
                if (sense.walked(m)) walk = true
            }
            m += MIN
        }
        end()
    }

    /** [focus] 专注时段和 [desk] 电脑使用时段都算清醒。[sense] 可选，有则更准确。 */
    fun timeline(signals: List<Signal>, focus: List<LongRange>, from: Long, until: Long, sense: Sense? = null, desk: List<LongRange> = emptyList()): Timeline {
        val sorted = signals.sortedBy { it.at }
        val keyguard = sorted.any { it.kind == Signal.Kind.UNLOCK || it.kind == Signal.Kind.LOCK }
        val raw = ArrayList<Bout>()
        val blind = ArrayList<LongRange>()
        var locked = keyguard
        var open: Span? = null
        var last = from
        var off: Long? = null
        fun close(at: Long) {
            val s = open ?: return
            open = null
            val end = max(at, s.from)
            s.stop(end)
            s.bout(end, keyguard)?.let(raw::add)
        }
        for (e in sorted) {
            when (e.kind) {
                Signal.Kind.SCREEN_ON -> {
                    val s = open
                    // 有的应用在亮屏前就开始记录
                    if (s != null && !s.seen) { if (e.at - s.touch <= 10) s.seen = true else close(s.touch) }
                    if (open == null) open = Span(e.at, !locked, true)
                }
                Signal.Kind.SCREEN_OFF -> close(e.at)
                Signal.Kind.UNLOCK -> { locked = false; open?.unlocked = true }
                Signal.Kind.LOCK -> locked = true
                Signal.Kind.APP -> {
                    val name = e.app ?: continue
                    val s = open ?: Span(e.at, !locked, false).also { open = it }
                    s.start(name, e.at)
                }
                Signal.Kind.APP_END -> open?.let { s ->
                    if (s.app == e.app) s.stop(e.at)
                    if (!s.seen && s.app == null) close(e.at)
                }
                Signal.Kind.SHUTDOWN -> { close(e.at); off = e.at }
                Signal.Kind.BOOT -> {
                    close(last)
                    blind += (off ?: last)..e.at
                    off = null
                    locked = keyguard
                }
                // 插拔充电线需要有人操作
                Signal.Kind.PLUG, Signal.Kind.UNPLUG -> raw += Bout(e.at, e.at + 30, Awake.GLANCE, 0)
            }
            open?.touch = e.at
            last = e.at
        }
        close(until)
        val idle = ArrayList<LongRange>()
        val stirs = ArrayList<Long>()
        if (sense != null) {
            val screens = raw.filter { it.active > 0 }
            if (sense.touch) {
                val kept = raw.flatMap { trim(it, sense, idle) }
                raw.clear()
                raw += kept
            }
            motion(sense, screens, from, until, raw, stirs)
        }
        focus.forEach { if (it.last > it.first) raw += Bout(it.first, it.last, Awake.FOCUS, 0) }
        desk.forEach { if (it.last > it.first) raw += Bout(it.first, it.last, Awake.DESK, 0) }

        val spans = raw.filter { it.active > 0 && it.to > from && it.from < until }.sortedBy { it.from }
        val bouts = ArrayList<Bout>()
        for (b in raw.sortedBy { it.from }) {
            if (b.to <= from || b.from >= until) continue
            val c = if (b.from < from || b.to > until) b.copy(from = max(b.from, from), to = min(b.to, until)) else b
            val p = bouts.lastOrNull()
            if (p != null && c.from - p.to < MERGE) bouts[bouts.lastIndex] = p + c else bouts += c
        }
        return Timeline(bouts, spans, blind, from, until, keyguard, idle, stirs, sense)
    }

    /** [time] 是钟点对应的得分，可正可负。 */
    private class Gap(val from: Long, val to: Long, val prev: Bout?, val next: Bout?, val openStart: Boolean, val openEnd: Boolean, val time: Double, /** 关机的秒数。 */ val dark: Long) {
        val seconds: Long get() = to - from
        val raw: Int get() = (seconds / MIN).toInt()

        /** 连续安静的分钟数。关机时段只在平时睡眠的钟点内计算。 */
        val quiet: Int get() = if (time > 0) raw else ((seconds - dark) / MIN).toInt()
    }

    private class Bounds(val asleep: Long, val woke: Long, val flags: Int, val long: Boolean)

    private class Pick(val i: Int, val j: Int, val score: Double, val bounds: Bounds)

    fun detect(day: LocalDate, line: Timeline, habit: Habit, plan: SleepWindow?, need: Int, zone: ZoneId): Detection {
        val noon = day.atTime(12, 0).atZone(zone).toEpochSecond()
        // 中点落在当天 16 点到次日 16 点之间才算这一晚
        val lo = noon + 4 * HOUR
        val hi = lo + 24 * HOUR
        if (line.until <= lo) return Detection(null, true)
        if (line.from >= hi) return Detection(null)
        val w0 = noon - 8 * HOUR
        val w1 = noon + 40 * HOUR
        val off = zone.rules.getOffset(Instant.ofEpochSecond(noon)).totalSeconds
        val gaps = gaps(line, w0, w1, habit, off)

        val onTyp = clock(day, habit.onset, zone)
        val wakeTyp = onTyp + habit.length * MIN
        val bed = plan?.let { clock(day, it.bed, zone) }
        val rise = if (plan != null && bed != null) bed + plan.lengthMin * MIN else null
        val long = (max(need, habit.length) + 90) * MIN
        val cap = max(660, max(need, habit.length) + 150) * MIN

        fun bounds(i: Int, j: Int): Bounds? {
            val s = gaps[i].from
            val e = gaps[j].to
            var asleep = s + min(LATENCY, gaps[i].seconds / 4)
            var woke = e
            var flags = 0
            // 熄屏后持续有动作说明还没睡，间隔较长的是翻身
            var t = s
            for (x in line.stirs) {
                if (x <= s) continue
                if (x - t > 10 * MIN || x - s > 45 * MIN || x >= e) break
                t = x + MIN
            }
            if (t > s) asleep = max(asleep, min(t + 5 * MIN, e - MIN))
            // 时长异常时修正偏离平时更远的一端
            val goal = min(bed ?: onTyp, onTyp)
            if (woke - asleep > long && s < goal - 2 * HOUR && goal < woke - HOUR) { asleep = max(asleep, goal); flags = flags or SleepNight.EST_ONSET }
            val up = max(rise ?: wakeTyp, wakeTyp)
            if (woke - asleep > cap && e > up + 90 * MIN) { woke = min(e, max(up, asleep + need * MIN)); flags = flags or SleepNight.EST_WAKE }
            if (woke <= asleep) return null
            return Bounds(asleep, woke, flags, woke - asleep > cap)
        }

        val picks = ArrayList<Pick>()
        var openBest = Double.NEGATIVE_INFINITY
        for (i in gaps.indices) {
            var sum = 0.0
            var longest = 0
            for (j in i until gaps.size) {
                if (j > i) {
                    val b = gaps[j].prev ?: break
                    if (b.seconds > BRIDGE) break
                    sum -= cost(b)
                }
                sum += gaps[j].time
                longest = max(longest, gaps[j].quiet)
                // 安静时长超过应睡时长的部分不再加分
                val score = sum + LONG_GAIN * max(0, min(longest, need) - LONG_FROM)
                if (j > i) {
                    // 躺下不到一小时又使用手机，算还没睡
                    val first = gaps[i].next ?: break
                    // 离平时入睡还早的空档要求更长
                    val strong = first.kind.strong && first.seconds >= 3 * MIN
                    val lead = if (gaps[i].from < onTyp - 30 * MIN) { if (strong) 120 else 100 } else if (strong) 75 else 45
                    if (gaps[i].raw < lead) break
                    // 最后一小段太短不算；到了平时起床时间后的空档多半是洗漱出门
                    val b = gaps[j].prev ?: break
                    val morning = b.kind.strong && (b.alarm || b.from > wakeTyp - 90 * MIN)
                    if (gaps[j].raw < if (morning) 60 else 25) continue
                }
                if (score < MIN_SCORE) continue
                val b = bounds(i, j) ?: continue
                if ((b.asleep + b.woke) / 2 !in lo until hi) continue
                if ((b.woke - b.asleep) / MIN < MIN_SLEEP) continue
                if (gaps[j].openEnd) { openBest = max(openBest, score); continue }
                if (gaps[i].openStart || b.flags == SleepNight.EST_ONSET or SleepNight.EST_WAKE) continue
                picks += Pick(i, j, score, b)
            }
        }
        val best = picks.maxByOrNull { it.score }
        val over = line.until >= hi
        if (openBest > (best?.score ?: Double.NEGATIVE_INFINITY)) return Detection(null, true)
        if (best == null) {
            if (!over) return Detection(null, true)
            // 记录完整且平时睡眠的钟点大半在用手机，才判定为没睡
            val busy = line.bouts.sumOf { (min(it.to, wakeTyp) - max(it.from, onTyp)).coerceAtLeast(0) }
            val whole = line.from <= lo && line.blind.none { it.last > lo && it.first < hi } && busy * 2 >= wakeTyp - onTyp
            return Detection(if (whole) SleepNight(day, wakeTyp, wakeTyp, wakeTyp, confidence = 70, flags = SleepNight.NONE, planBed = plan?.bed, planWake = plan?.wake) else null)
        }
        val night = build(day, line, gaps, best, picks, bed, plan, cap)
        // 天亮前不下结论
        if (!over && line.until < wakeTyp - 90 * MIN && night.minutes < need * 0.6) return Detection(null, true)
        return Detection(night)
    }

    private fun gaps(line: Timeline, w0: Long, w1: Long, habit: Habit, off: Int): List<Gap> {
        val out = ArrayList<Gap>()
        fun add(from: Long, to: Long, prev: Bout?, next: Bout?) {
            if (to <= w0 || from >= w1 || to <= from) return
            // 超出这两天的部分视为未知
            val a = max(from, w0)
            val b = min(to, w1)
            val time = weight(a, b, habit, off)
            val dark = line.blind.sumOf { (min(it.last, b) - max(it.first, a)).coerceAtLeast(0) }
            val dim = if (time > 0 && dark > 0) 0.8 else 1.0
            out += Gap(a, b, prev, next, prev == null || a > from, next == null || b < to, time * dim, dark)
        }
        val all = ArrayList<Bout>()
        for (b in line.bouts) {
            val p = all.lastOrNull()
            if (p != null && p.kind.strong && b.kind.strong && b.from - p.to < STRETCH) all[all.lastIndex] = p + b else all += b
        }
        if (all.isEmpty()) { add(line.from, line.until, null, null); return out }
        add(line.from, all.first().from, null, all.first())
        for (k in 0 until all.lastIndex) add(all[k].to, all[k + 1].from, all[k], all[k + 1])
        add(all.last().to, line.until, all.last(), null)
        return out
    }

    private fun weight(from: Long, to: Long, habit: Habit, off: Int): Double {
        var sum = 0.0
        var t = from
        while (t < to) {
            val step = min(300L, to - t)
            sum += (habit.asleep(Math.floorMod((t + step / 2 + off) / MIN, DAY.toLong()).toInt()) - LIKELY) * step / 60.0
            t += step
        }
        return sum
    }

    /** 每次醒来的扣分，使后一段必须自身足够像睡眠才会被接上。 */
    private fun cost(b: Bout): Double = when (b.kind) {
        Awake.USE, Awake.FOCUS, Awake.MOVE, Awake.DESK -> b.seconds / 120.0 + 5
        Awake.ALARM -> max(1.0, b.seconds / 120.0)
        Awake.GLANCE -> 2.0
    }

    private fun build(day: LocalDate, line: Timeline, gaps: List<Gap>, best: Pick, picks: List<Pick>, bed: Long?, plan: SleepWindow?, cap: Long): SleepNight {
        val b = best.bounds
        val down = gaps[best.i].from
        var flags = b.flags
        val wakes = ArrayList<Wake>()
        var awake = 0
        for (k in best.i until best.j) {
            val x = gaps[k].next ?: continue
            if (x.from < b.asleep || x.to > b.woke) continue
            val m = ((x.seconds + 59) / MIN).toInt().coerceAtLeast(1)
            wakes += Wake(x.from, m, x.kind, x.apps.maxByOrNull { it.value }?.key)
            awake += m + if (x.kind.strong) min(5, gaps[k + 1].raw / 4) else 0
            if (x.kind == Awake.ALARM || x.alarm) flags = flags or SleepNight.SNOOZE
        }
        val after = gaps[best.j].next
        if (after != null && (after.alarm || after.kind == Awake.ALARM) && !b.flagged(SleepNight.EST_WAKE)) flags = flags or SleepNight.ALARM
        val dark = line.blind.any { it.last > b.asleep && it.first < b.woke }
        if (dark) flags = flags or SleepNight.BLIND
        val rival = picks.any { (it.j < best.i || it.i > best.j) && it.score >= best.score * 0.6 }
        if (rival) flags = flags or SleepNight.UNSURE
        val sensed = (line.sense?.covered(b.asleep, b.woke) ?: 0.0) >= 0.6
        if (sensed) flags = flags or SleepNight.SENSED
        val screen = line.idle.any { it.first <= down + MIN && it.last > down }
        if (screen) flags = flags or SleepNight.SCREEN
        val stirs = line.stirs.count { s -> s > b.asleep + 5 * MIN && s < b.woke - 5 * MIN && wakes.none { abs(it.at - s) < 5 * MIN } }

        var late = 0L
        val used = HashMap<String, Double>()
        for (x in line.spans) {
            if (x.from >= down) break
            if (x.to <= down - 10 * HOUR || x.seconds <= 0) continue
            fun within(a: Long) = (min(x.to, down) - max(x.from, a)).coerceAtLeast(0)
            if (bed != null && x.kind == Awake.USE) late += within(bed)
            val near = within(down - 90 * MIN).toDouble() / x.seconds
            if (near > 0) x.apps.forEach { (k, v) -> used.merge(k, v * near, Double::plus) }
        }
        val before = gaps[best.i].prev
        var c = 100
        if (b.flagged(SleepNight.EST_ONSET)) c -= 25
        if (b.flagged(SleepNight.EST_WAKE)) c -= 25
        if (dark) c -= 20
        if (before == null || !before.kind.strong) c -= 15
        if (after != null && after.kind == Awake.GLANCE) c -= 10
        if (wakes.count { it.kind.strong } > 3) c -= 10
        if (rival) c -= 15
        if (!line.keyguard) c -= 10
        if (b.long) c -= 15
        // 屏幕还亮着就没了活动，降低置信度
        if (screen) c -= 10
        if (sensed) c += 10
        return SleepNight(
            day, down, b.asleep, b.woke, wakes, awake, ((late + 30) / MIN).toInt(),
            // 多留几个，过滤掉桌面和系统界面后再取前三
            used.filter { it.value >= 120 }.entries.sortedByDescending { it.value }.take(8).map { AppUse(it.key, (it.value / 60).roundToInt()) },
            c.coerceIn(5, 100), flags, plan?.bed, plan?.wake, stirs = stirs,
        )
    }

    private fun Bounds.flagged(f: Int) = flags and f != 0

    /**
     * 用户改过的和标为不算的保持不变。
     */
    fun scan(days: List<LocalDate>, line: Timeline, history: List<SleepNight>, plan: SleepWindow?, need: Int, zone: ZoneId): List<SleepNight> {
        val known = history.associateBy { it.day }.toSortedMap()
        val out = ArrayList<SleepNight>()
        for (day in days.sorted()) {
            val old = known[day]
            if (old != null && (old.edited || old.skipped)) continue
            val past = known.values.filter { it.day < day }
            val rest = free(day)
            val same = past.filter { free(it.day) == rest && !it.skipped && !it.none }
            val habit = Habit.learn(if (same.size >= 4) same else past, plan, zone)
            val night = detect(day, line, habit, plan, need, zone).night ?: continue
            known[day] = night
            out += night
        }
        return out
    }

    fun free(day: LocalDate): Boolean = !WorkCalendar.workday(day.plusDays(1))

    /** 未设目标时的应睡时长：取睡眠时段长度并限制在合理范围。 */
    fun need(plan: SleepWindow?): Int = plan?.lengthMin?.coerceIn(360, 570) ?: 480

    fun clock(day: LocalDate, minute: Int, zone: ZoneId): Long =
        (if (minute >= DAY / 2) day else day.plusDays(1)).atTime(minute / 60, minute % 60).atZone(zone).toEpochSecond()

    fun time(at: Long, zone: ZoneId): LocalDateTime = LocalDateTime.ofInstant(Instant.ofEpochSecond(at), zone)

    fun minuteOf(at: Long, zone: ZoneId): Int = time(at, zone).let { it.hour * 60 + it.minute }

    /** 两个钟点的差，绕零点取近路，-720 到 719。 */
    fun turn(d: Int): Int = Math.floorMod(d + DAY / 2, DAY) - DAY / 2

    fun mean(minutes: List<Int>): Int {
        val x = minutes.sumOf { cos(it * 2 * PI / DAY) }
        val y = minutes.sumOf { sin(it * 2 * PI / DAY) }
        return Math.floorMod((atan2(y, x) * DAY / (2 * PI)).roundToInt(), DAY)
    }

    /** 一组钟点的中位数和波动分钟数，不受个别异常值影响。 */
    fun center(minutes: List<Int>): Pair<Int, Int> {
        val m = mean(minutes)
        val offs = minutes.map { turn(it - m) }.sorted()
        val med = offs[offs.size / 2]
        val mad = offs.map { abs(it - med) }.sorted()[offs.size / 2]
        return Math.floorMod(m + med, DAY) to (mad * 1.4826).roundToInt()
    }
}

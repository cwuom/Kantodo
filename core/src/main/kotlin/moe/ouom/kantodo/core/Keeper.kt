package moe.ouom.kantodo.core

import kotlin.math.abs

/** 不宜锁屏的原因。 */
enum class Busy { CALL, ALARM, MAP }

/** 前台停在哪里：锁定界面、允许停留的通话界面、其他。 */
enum class Front { LOCK, PHONE, OTHER }

/** 守护要发的通知，分钟数从零点算起。 */
sealed interface GuardNote {
    data class Soon(val minutes: Int, val bed: Int, val wake: Int) : GuardNote
    data class Bed(val wake: Int) : GuardNote
    data class Gray(val minutes: Int) : GuardNote
    /** [sleeping] 表示已过睡觉时间。 */
    data class Locking(val seconds: Int, val sleeping: Boolean) : GuardNote
    data class Skipped(val bed: Int, val left: Int) : GuardNote
    data class UsedUp(val max: Int) : GuardNote
    data class Eased(val bed: Int, val wake: Int) : GuardNote
    data object Morning : GuardNote
    data object Back : GuardNote
}

/**
 * 免 root 守护的规则，与 guard/android-ksu/guard.sh 保持一致。
 * 只推算状态，变灰、锁屏、通知和落盘交给 [Hands]。非线程安全，由调用方串行执行。
 */
class Keeper(saved: String, private val hands: Hands) {
    interface Hands {
        /** 开机秒数，含休眠。 */
        val up: Long

        /** 系统时间，epoch 秒。 */
        val wall: Long

        /** 系统是否自动校时，否则不信任系统时间的变化。 */
        val auto: Boolean

        /** 时区偏移秒数。 */
        val zone: Int

        /** 第几次开机。 */
        val boot: Int
        val awake: Boolean

        /** 停在系统锁屏。 */
        val keyguard: Boolean
        val front: Front
        fun busy(): Busy?
        fun gray(on: Boolean)

        /** 返回是否执行了锁屏。 */
        fun lockScreen(): Boolean
        fun pullBack()
        fun tell(note: GuardNote)

        /** 锁屏记录由 [NightLog] 读取，措辞与守护脚本一致。 */
        fun log(line: String)

        /** 返回是否写入成功。 */
        fun save(text: String): Boolean
    }

    private class Rule(val bed: Int, val wake: Int, val gap: Int, val zone: Int, val born: Long)

    private class Next(val due: Long, val bed: Int, val wake: Int, val gap: Int, val off: Boolean)

    /** [left] 离起床的秒数，不在时段内为 0；[until] 离睡觉的秒数，在时段内为 0；[into] 距最近一次睡觉时刻的秒数。 */
    private class Window(val left: Int, val until: Int, val into: Int, val span: Int)

    private var rule: Rule? = null
    private var next: Next? = null
    private var passes = listOf<Long>()
    private var skipUntil: Long? = null

    private var locked = false
    private var kind = LockKind.MANUAL
    private var remaining = 0
    private var hold = 0
    private var every = 0

    private var used = 0
    private var off = 0
    private var warned = false
    private var delayed = false
    private var stage = 0
    private var jammed = false
    private var begun = false

    private var last = hands.up
    private var savedAt = last

    /** 可信时间 = base + 开机秒数。忽略手动改时间，只接受自动校时。 */
    private var base = hands.wall - last
    private var jumped = false
    private val now: Long get() = base + last

    init {
        load(saved)
    }

    /** 推进到当前时刻。[lit] 是最近一次亮屏到现在的秒数，熄屏为 0。 */
    fun tick(lit: Int) = step(lit) {}

    /** 强制锁定，变灰并停在锁定界面。只会延长。 */
    fun hold(seconds: Int) = step(0) { if (seconds > 0) begin(seconds, EVERY, LockKind.MANUAL, holding = true) }

    /** 设定每晚的时段。更严的立即生效，放宽的在本晚开始后要等到次日。 */
    fun set(window: SleepWindow) = step(0) {
        if (!window.isValid) return@step
        val old = rule
        val free = old == null || fresh(old) || canEase()
        if (free || window.isAtLeastAsStrictAs(SleepWindow(old.bed, old.wake))) store(window.bed, window.wake, EVERY, old?.born ?: now)
        else postpone(Next(dueAfter(old), window.bed, window.wake, EVERY, off = false), old)
    }

    fun disable() = step(0) {
        val old = rule ?: return@step
        if (fresh(old) || canEase()) drop() else postpone(Next(dueAfter(old), 0, 0, 0, off = true), old)
    }

    /** 强制关闭今晚的灰屏，七天内最多 [PASS_MAX] 晚，同一晚只计一次。不影响强制锁定。 */
    fun skipTonight() = step(0) {
        val r = rule ?: return@step
        val w = window(r)
        if (fresh(r) || w.left == 0 || skipping()) return@step
        val mine = passes.any { now - it in 0 until w.into + HALF_DAY }
        val recent = recentPasses()
        if (!mine) {
            if (recent.size >= PASS_MAX) {
                hands.log("七天里已经强制关过 ${recent.size} 晚，今晚关不掉")
                hands.tell(GuardNote.UsedUp(PASS_MAX))
                return@step
            }
            val before = passes
            passes = recent + (now - w.into)
            // 先落盘再关闭，写入失败则放弃
            if (!persist()) {
                passes = before
                return@step
            }
        }
        skipUntil = now + w.left
        hands.log("强制关掉今晚的灰屏，七天里第 ${recentPasses().size} 晚")
        if (locked && kind == LockKind.SLEEP) {
            if (hold > 0) {
                remaining = hold
                kind = LockKind.MANUAL
            } else release()
        }
        persist()
        hands.tell(GuardNote.Skipped(r.bed, PASS_MAX - recentPasses().size))
    }

    /** 交给 root 守护后撤掉这边的规则，恢复彩色。 */
    fun standDown() {
        if (rule == null && !locked && next == null) return
        if (locked) release()
        rule = null
        next = null
        skipUntil = null
        hands.log("改由守护模块执行")
        persist()
    }

    val idle: Boolean get() = rule == null && !locked

    /** 离下一次需要处理的时刻还有几秒，没有则为 null。 */
    fun nextIn(): Int? = buildList {
        if (locked) {
            add(remaining)
            if (hold > 0) add(hold)
        }
        next?.let { add((it.due - now).toInt()) }
        val r = rule ?: return@buildList
        if (fresh(r)) add((r.born + GRACE - now).toInt())
        val w = window(r)
        add(w.left)
        add(w.until)
        add(w.until - SOON_FAR)
        add(w.until - SOON_NEAR)
    }.filter { it > 0 }.minOrNull()

    fun status(link: GuardLink): GuardStatus {
        val r = rule
        val left = r?.let { window(it).left } ?: 0
        return GuardStatus(
            link = link,
            locked = locked,
            kind = kind,
            remainingSec = if (locked) remaining else 0,
            holdSec = if (locked) hold else 0,
            usedSec = used,
            everySec = every,
            rule = r?.let { SleepWindow(it.bed, it.wake) },
            pending = next?.let { PendingRule(it.due, if (it.off) null else SleepWindow(it.bed, it.wake)) },
            ruleFresh = r != null && fresh(r),
            canEase = canEase(),
            passLeft = (PASS_MAX - recentPasses().size).coerceAtLeast(0),
            nightOn = left > 0 && !skipping(),
            nightSkipped = left > 0 && skipping(),
        )
    }

    private fun step(lit: Int, act: () -> Unit) {
        val t = hands.up
        val delta = (t - last).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        last = t
        sync()
        if (locked) {
            remaining -= delta
            if (hold > 0) hold = (hold - delta).coerceAtLeast(0)
            if (remaining <= 0) finish()
        }
        begun = false
        act()
        schedule()
        if (!locked) return
        hands.gray(true)
        keepIn()
        if (!begun) watch(delta, lit.coerceAtMost(delta))
        if (last - savedAt >= SAVE_SEC) persist()
    }

    private fun sync() {
        val b = hands.wall - last
        val d = abs(b - base)
        when {
            d <= 5 -> {
                base = b
                jumped = false
            }
            hands.auto -> {
                hands.log("系统自动校时，变化 ${d}s")
                base = b
                jumped = false
            }
            !jumped -> {
                jumped = true
                hands.log("系统时间被手动改了 ${d}s，睡眠时段不受影响")
            }
        }
    }

    private fun window(r: Rule): Window {
        val span = Math.floorMod(r.wake - r.bed, DAY_MIN) * 60
        val into = Math.floorMod(now + r.zone - r.bed * 60L, DAY_SEC.toLong()).toInt()
        return if (into < span) Window(span - into, 0, into, span) else Window(0, DAY_SEC - into, into, span)
    }

    private fun fresh(r: Rule) = now - r.born in 0 until GRACE
    private fun canEase(): Boolean = rule?.let { window(it).left == 0 } == true
    private fun recentPasses() = passes.filter { abs(now - it) < WEEK }

    private fun skipping(): Boolean = skipUntil?.let { now < it } == true

    /** 放宽的生效时刻：过完这一晚。 */
    private fun dueAfter(r: Rule): Long = window(r).let { if (it.left > 0) now + it.left else now + it.until + it.span }

    private fun store(bed: Int, wake: Int, gap: Int, born: Long) {
        rule = Rule(bed, wake, gap, hands.zone, born)
        next = null
        stage = 0
        hands.log("睡眠时段设为 ${hhmm(bed)} 到 ${hhmm(wake)}，锁屏间隔 ${gap}s")
        persist()
    }

    private fun drop() {
        rule = null
        next = null
        hands.log("睡眠时段已停用")
        persist()
    }

    private fun postpone(n: Next, r: Rule) {
        next = n
        hands.log("放宽修改已记下，过完这个睡眠时段才生效")
        persist()
        hands.tell(GuardNote.Eased(r.bed, r.wake))
    }

    private fun applyNext() {
        val n = next ?: return
        if (locked || (now < n.due && !canEase())) return
        if (n.off) drop() else store(n.bed, n.wake, n.gap, rule?.born ?: now)
    }

    private fun schedule() {
        applyNext()
        skipUntil?.let {
            if (now >= it) {
                skipUntil = null
                persist()
            }
        }
        val r = rule ?: return
        if (fresh(r)) return
        val w = window(r)
        when {
            w.left > 60 -> if (!skipping() && (!locked || remaining + 60 < w.left)) begin(w.left, r.gap, LockKind.SLEEP) // 最后一分钟不再开始
            w.left > 0 || locked -> {}
            w.until > SOON_FAR -> stage = 0
            else -> {
                // 接近五分钟提醒时跳过前一次
                val now = if (w.until <= SOON_NEAR) SOON_NEAR else if (w.until <= SOON_NEAR * 2) return else SOON_FAR
                if (stage != now && hands.awake) {
                    stage = now
                    hands.tell(GuardNote.Soon((w.until + 59) / 60, r.bed, r.wake))
                }
            }
        }
    }

    private fun begin(seconds: Int, gap: Int, why: LockKind, holding: Boolean = false) {
        val want = seconds.coerceAtMost(if (holding) HOLD_MAX else MAX)
        val fresh = !locked
        val was = kind
        if (fresh) {
            remaining = 0
            hold = 0
            every = gap
            used = 0
            off = 0
            warned = false
            delayed = false
            begun = true
        }
        if (want > remaining) {
            remaining = want
            kind = why
        }
        if (holding && want > hold) hold = want
        // 锁定中只能改得更严
        if (gap > 0 && (every == 0 || gap < every)) every = gap
        locked = true
        // 先落盘再变灰
        if (!persist() && fresh) {
            hands.log("状态写入失败，不锁定")
            locked = false
            remaining = 0
            hold = 0
            return
        }
        hands.log("锁定（${kind.name.lowercase()}），剩余 ${remaining}s")
        hands.gray(true)
        if ((!fresh && was == kind) || !hands.awake || hold > 0) return
        hands.tell(if (kind == LockKind.SLEEP) GuardNote.Bed(rule?.wake ?: 0) else GuardNote.Gray((remaining + 59) / 60))
    }

    private fun release() {
        hands.gray(false)
        locked = false
        remaining = 0
        hold = 0
    }

    private fun finish() {
        val slept = kind == LockKind.SLEEP
        release()
        hands.log("到点恢复")
        val r = rule
        // 时区变化从下一晚开始生效
        if (slept && r != null && r.zone != hands.zone && next == null) store(r.bed, r.wake, r.gap, r.born) else persist()
        if (hands.awake) hands.tell(if (slept) GuardNote.Morning else GuardNote.Back)
    }

    /** 强制锁定期间离开锁定界面时拉回，通话、响铃、闹钟和系统锁屏除外。 */
    private fun keepIn() {
        if (hold <= 0 || !hands.awake || hands.keyguard || hands.front != Front.OTHER) return
        val busy = hands.busy()
        if (busy == null || busy == Busy.MAP) hands.pullBack()
    }

    /** 累计亮屏时间，达到间隔后锁屏。 */
    private fun watch(delta: Int, lit: Int) {
        if (every <= 0) return
        val dark = delta - lit
        if (dark > 0) {
            off += dark
            if (off >= REST) {
                used = 0
                warned = false
            }
        }
        if (!hands.awake) return
        used += lit
        if (lit > 0) off = 0
        // 应用被冻结过，一次累计了很久，先提醒再锁
        if (used >= every && !warned && !delayed) used = every - WARN
        if (used >= every) {
            val busy = hands.busy()
            if (busy != null) {
                if (!delayed) hands.log("该锁屏了，推迟：$busy")
                delayed = true
            } else if (delayed) { // 重新给出提醒时间
                delayed = false
                warned = false
                used = every - WARN
            } else if (hands.lockScreen()) {
                hands.log("强制锁屏（已亮屏 ${used}s）")
                used = 0
                warned = false
                jammed = false
            } else if (!jammed) {
                jammed = true
                hands.log("没有锁屏的权限")
            }
        }
        if (!warned && !delayed && !jammed && used >= every - WARN) {
            warned = true
            hands.tell(GuardNote.Locking(WARN, kind == LockKind.SLEEP))
        }
    }

    private fun persist(): Boolean {
        savedAt = last
        return hands.save(
            buildString {
                append("clock ${hands.boot} $base $last\n")
                if (locked) append("lock $remaining $hold $every ${kind.name.lowercase()}\n")
                rule?.run { append("rule $bed $wake $gap $zone $born\n") }
                next?.run { append("next $due $bed $wake $gap ${if (off) 1 else 0}\n") }
                recentPasses().forEach { append("pass $it\n") }
                skipUntil?.let { append("skip $it\n") }
            },
        )
    }

    /** 损坏的行忽略，宁可提前解锁。 */
    private fun load(text: String) {
        val lines = text.lineSequence().map { it.trim().split(' ') }.filter { it.size > 1 }.toList()
        fun row(name: String, size: Int) = lines.firstOrNull { it[0] == name && it.size == size + 1 }?.drop(1)
        // 上次记下的时刻，按可信时间算
        var then: Long? = null
        var sameBoot = false
        row("clock", 3)?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 3 }?.let { (boot, b, up) ->
            // 同一次开机内沿用原来的基准，改系统时间再重启应用也不受影响
            sameBoot = boot == hands.boot.toLong() && up <= last
            if (sameBoot) base = b
            then = b + up
        }
        row("rule", 5)?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 5 }?.let { (bed, wake, gap, zone, born) ->
            if (legal(bed, wake) && gap in EVERY..MAX && abs(zone) <= ZONE_MAX) rule = Rule(bed.toInt(), wake.toInt(), gap.toInt(), zone.toInt(), born)
        }
        row("next", 5)?.mapNotNull { it.toLongOrNull() }?.takeIf { it.size == 5 }?.let { (due, bed, wake, gap, drop) ->
            if (rule != null && (drop == 1L || legal(bed, wake) && gap in EVERY..MAX)) next = Next(due, bed.toInt(), wake.toInt(), gap.toInt(), drop == 1L)
        }
        passes = lines.filter { it[0] == "pass" && it.size == 2 }.mapNotNull { it[1].toLongOrNull() }
        // 一晚最长 12 小时，超出说明文件损坏
        skipUntil = row("skip", 1)?.first()?.toLongOrNull()?.takeIf { it - now in 1..HALF_DAY }
        val lock = row("lock", 4) ?: return
        val (left, held, gap) = lock.take(3).map { it.toIntOrNull() ?: return }
        if (left <= 0 || held < 0 || gap < 0) return
        // 关机时间也计入。不自动校时的话系统时间不可信，重启后从原来的剩余时间继续
        val gone = then?.takeIf { it <= now && (sameBoot || hands.auto) }?.let { (now - it).coerceAtMost(MAX.toLong()).toInt() } ?: 0
        locked = true
        kind = if (lock[3] == "sleep") LockKind.SLEEP else LockKind.MANUAL
        remaining = left.coerceAtMost(MAX) - gone
        hold = (held.coerceAtMost(HOLD_MAX) - gone).coerceAtLeast(0)
        every = if (gap == 0) 0 else gap.coerceAtLeast(EVERY)
        hands.log("恢复锁定，剩余 ${remaining}s")
    }

    private fun legal(bed: Long, wake: Long) =
        bed in 0 until DAY_MIN && wake in 0 until DAY_MIN && SleepWindow(bed.toInt(), wake.toInt()).isValid

    private fun hhmm(minute: Int) = "%02d:%02d".format(minute / 60, minute % 60)

    companion object {
        /** 七天内强制关闭的上限。 */
        const val PASS_MAX = 2

        /** 灰屏期间每亮屏这么多秒锁屏一次。 */
        const val EVERY = 60

        /** 首次设定后可随意修改的秒数。 */
        const val GRACE = 120

        /** 锁屏前的提醒秒数。 */
        const val WARN = 30

        /** 连续熄屏达到此时长后重新计时。 */
        const val REST = 300
        const val MAX = 43200

        /** 单次强制锁定的上限。 */
        const val HOLD_MAX = 14400
        private const val SOON_FAR = 1800
        private const val SOON_NEAR = 300
        private const val SAVE_SEC = 60
        private const val WEEK = 604800
        private const val HALF_DAY = 43200
        private const val DAY_MIN = 1440
        private const val DAY_SEC = 86400
        private const val ZONE_MAX = 50400
    }
}

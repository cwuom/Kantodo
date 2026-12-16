package moe.ouom.kantodo.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** 场景与 guard/android-ksu/test/sim-test.py 对应，时钟和手机都是替身。 */
class KeeperTest {
    private val day = LocalDate.of(2026, 12, 16)
    private val cst = ZoneOffset.ofHours(8)

    private fun at(clock: String, days: Long = 0): Long {
        val p = clock.split(':').map(String::toInt)
        return day.plusDays(days).atTime(p[0], p[1], p.getOrElse(2) { 0 }).toEpochSecond(cst)
    }

    /** 睡眠规则，默认设定已久，不在可随意修改的两分钟内。 */
    private fun rule(bed: String, wake: String, gap: Int = 60, born: Long = at("12:00", -5)): String {
        fun m(s: String) = s.split(':').let { it[0].toInt() * 60 + it[1].toInt() }
        return "rule ${m(bed)} ${m(wake)} $gap 28800 $born\n"
    }

    private val usual = rule("23:00", "07:00")
    private val window = SleepWindow(23 * 60, 7 * 60)

    private inner class Phone(var saved: String, start: Long, override var boot: Int = 1, override var auto: Boolean = true) : Keeper.Hands {
        override var up = 1000L
        private val epoch0 = start - up
        var skew = 0L
        override val wall get() = epoch0 + up + skew
        override var zone = 28800
        private var litAt: Long? = up
        override val awake get() = litAt != null
        override var keyguard = false
        override var front = Front.OTHER
        var busy: Busy? = null
        var gray = false
        var canLock = true
        var canSave = true

        /** 锁屏后隔几秒又拿起来，null 表示不再拿。 */
        var rewake: Long? = null
        val locks = mutableListOf<Long>()
        val pulls = mutableListOf<Long>()
        val notes = mutableListOf<Pair<Long, GuardNote>>()
        val log = StringBuilder()
        val since get() = up - 1000
        private var darkAt = 0L

        override fun busy() = busy
        override fun gray(on: Boolean) { gray = on }
        override fun lockScreen(): Boolean {
            if (!canLock) return false
            locks += since
            screen(false)
            return true
        }
        override fun pullBack() {
            pulls += since
            front = Front.LOCK
        }
        override fun tell(note: GuardNote) { notes += since to note }
        override fun log(line: String) {
            val t = LocalDateTime.ofEpochSecond(wall, 0, cst)
            log.append("%02d-%02d %02d:%02d:%02d %s\n".format(t.monthValue, t.dayOfMonth, t.hour, t.minute, t.second, line))
        }
        override fun save(text: String): Boolean {
            if (canSave) saved = text
            return canSave
        }

        fun screen(on: Boolean) {
            if (on == awake) return
            litAt = if (on) up else null
            darkAt = up
        }

        var keeper = Keeper(saved, this)
            private set
        val status get() = keeper.status(GuardLink.READY)

        /** 杀掉应用再启动。 */
        fun restart(newBoot: Boolean = false, uptime: Long = up) {
            if (newBoot) boot++
            up = uptime
            keeper = Keeper(saved, this)
        }

        private fun tick() = keeper.tick(litAt?.let { (up - it).toInt() } ?: 0)

        /**
         * 走 [seconds] 秒。和应用里一样：灰屏且亮着时每秒一次，其余时候只在 [Keeper.nextIn]、亮灭屏和有事发生时才动。
         */
        fun run(seconds: Long, events: Map<Int, Phone.() -> Unit> = emptyMap()): Phone {
            val end = up + seconds
            val from = up
            tick()
            var due = keeper.nextIn()?.let { up + it }
            while (up < end) {
                up++
                var act = false
                events[(up - from).toInt()]?.let { it(); act = true }
                rewake?.let { if (!awake && up - darkAt >= it) { screen(true); act = true } }
                if (act || (awake && status.locked) || (due != null && up >= due)) {
                    tick()
                    due = keeper.nextIn()?.let { up + it }
                }
            }
            return this
        }

        inline fun <reified T : GuardNote> told() = notes.filter { it.second is T }
    }

    private fun phone(start: String, saved: String = usual, days: Long = 0) = Phone(saved, at(start, days))

    @Test
    fun 每亮屏一分钟锁一次_锁前半分钟提醒() {
        val p = phone("23:30").apply { rewake = 5 }.run(300)
        val gaps = p.locks.zipWithNext { a, b -> b - a }
        assertTrue(p.locks.size == 4 && gaps.all { it in 60..68 }, "${p.locks}")
        val warns = p.told<GuardNote.Locking>().map { it.first }
        assertTrue(warns.zip(p.locks).all { (w, l) -> l - w in 28..32 }, "$warns ${p.locks}")
        assertTrue(p.told<GuardNote.Locking>().all { (it.second as GuardNote.Locking).sleeping })
        // 记录能被统计页读懂
        val night = NightLog.parse(p.log.toString(), day).single()
        assertEquals(4, night.locks)
        assertEquals(day, night.day)
    }

    @Test
    fun 通话闹钟导航时不锁_结束后留半分钟() {
        for (b in Busy.entries) {
            val p = phone("23:30").apply { busy = b }.run(200)
            assertTrue(p.locks.isEmpty(), "$b")
        }
        val p = phone("23:30").apply { busy = Busy.CALL }.run(200, mapOf(120 to { busy = null }))
        assertTrue(p.locks.single() in 148L..154L, "${p.locks}")
    }

    @Test
    fun 息屏两秒骗不过计时_真休息五分钟才重新算() {
        val trick = phone("23:30").run(80, mapOf(50 to { screen(false) }, 52 to { screen(true) }))
        assertTrue(trick.locks.first() <= 66, "${trick.locks}")
        val rest = phone("23:30").run(400, mapOf(50 to { screen(false) }, 360 to { screen(true) }))
        assertTrue(rest.locks.isEmpty(), "${rest.locks}")
    }

    @Test
    fun 休眠醒来不会立刻锁() {
        val p = phone("23:30").run(40)
        p.screen(false)
        p.up += 3600
        p.screen(true)
        p.run(50)
        assertTrue(p.locks.isEmpty(), "${p.locks}")
    }

    @Test
    fun 应用被冻结很久_先提醒再锁() {
        val p = phone("23:30").run(5)
        p.up += 600
        p.run(0)
        assertTrue(p.locks.isEmpty() && p.told<GuardNote.Locking>().isNotEmpty())
        p.run(32)
        assertEquals(1, p.locks.size)
    }

    @Test
    fun 没有锁屏权限时不反复提醒() {
        val p = phone("23:30").apply { canLock = false }.run(400)
        assertTrue(p.gray && p.told<GuardNote.Locking>().size == 1 && Regex("没有锁屏的权限").findAll(p.log).count() == 1)
    }

    @Test
    fun 睡前两次提醒_准点变灰() {
        val p = phone("22:20").run(2500)
        val soon = p.told<GuardNote.Soon>().map { (it.second as GuardNote.Soon).minutes }
        assertEquals(listOf(30, 5), soon)
        assertEquals(2400L, p.told<GuardNote.Bed>().single().first)
        assertTrue(p.gray)
        // 这一轮之前的亮屏不算，变灰满一分钟才锁
        assertEquals(2460L, p.locks.single())
        assertEquals(listOf(5), phone("22:52").run(400).told<GuardNote.Soon>().map { (it.second as GuardNote.Soon).minutes })
    }

    @Test
    fun 跨午夜到起床恢复() {
        val p = phone("23:59").run(10)
        p.screen(false)
        p.run(at("06:59:50", 1) - p.wall)
        p.screen(true)
        p.run(100)
        assertFalse(p.gray)
        assertEquals(1, Regex("锁定（").findAll(p.log).count())
        assertTrue(p.notes.last().second == GuardNote.Morning)
    }

    @Test
    fun 睡着时不响通知_半夜拿起立刻灰() {
        val p = phone("22:20").apply { screen(false) }
        p.run(at("02:00", 1) - p.wall)
        assertTrue(p.notes.isEmpty() && p.gray)
        p.screen(true)
        p.run(5)
        assertTrue(p.status.remainingSec in 5 * 3600 - 20..5 * 3600, "${p.status.remainingSec}")
    }

    @Test
    fun 关机一晚_早上是彩色() {
        val p = phone("23:30").run(60)
        fun morning(auto: Boolean, clock: String) = Phone(p.saved, at(clock, 1), boot = 2, auto = auto).apply { gray = true }.run(5)
        assertFalse(morning(true, "08:30").gray)
        // 关了自动校时，系统时间不可信，不能提前解锁
        assertTrue(morning(false, "08:30").gray)
        val night = morning(true, "03:00")
        assertTrue(night.gray && night.status.remainingSec in 4 * 3600 - 20..4 * 3600, "${night.status}")
    }

    @Test
    fun 应用被杀后接着锁() {
        val p = phone("23:30").run(50)
        p.up += 1800
        p.restart()
        p.run(2)
        assertTrue(p.gray && p.awake)
        assertEquals(at("07:00", 1), p.wall + p.status.remainingSec)
    }

    @Test
    fun 手动改时间没有用() {
        val p = phone("22:58").apply { auto = false }.run(140, mapOf(30 to { skew = -21600 }))
        assertTrue(p.gray)
        // 改完时间再杀掉应用也没有用
        val q = phone("23:30").apply { auto = false }.run(60)
        q.skew = 9 * 3600
        q.restart()
        q.run(5)
        assertTrue(q.gray)
        val real = phone("22:58").run(140, mapOf(30 to { skew = -21600 }))
        assertFalse(real.gray)
    }

    @Test
    fun 临睡前改时区没有用() {
        assertTrue(phone("22:58").run(140, mapOf(30 to { zone = -28800 })).gray)
    }

    @Test
    fun 时区变化从下一晚生效() {
        val p = phone("06:58").run(150, mapOf(10 to { zone = 32400 }))
        assertTrue("rule 1380 420 60 32400 " in p.saved, p.saved)
    }

    @Test
    fun 放宽和停用_开始前立即生效_开始后过完这晚() {
        val later = SleepWindow(60, 420)
        val before = phone("22:58").run(140, mapOf(10 to { keeper.set(later) }))
        assertTrue(!before.gray && before.status.rule == later)
        val stop = phone("22:58").run(140, mapOf(10 to { keeper.disable() }))
        assertTrue(!stop.gray && stop.status.rule == null)

        for (act in listOf<Phone.() -> Unit>({ keeper.set(later) }, { keeper.disable() })) {
            val night = phone("23:30").run(60, mapOf(20 to act))
            assertTrue(night.gray && night.status.rule == window && night.status.pending != null)
            assertEquals(GuardNote.Eased(1380, 420), night.told<GuardNote.Eased>().single().second)
            assertEquals(at("07:00", 1), night.status.pending?.dueEpoch)
            // 第二天早上生效，重启过也一样
            night.screen(false)
            night.restart()
            night.run(at("07:00:30", 1) - night.wall)
            assertTrue(!night.gray && night.status.pending == null && night.status.rule != window, "${night.status}")
        }
    }

    @Test
    fun 更严的修改夜里也立即生效() {
        val p = phone("22:45").run(30, mapOf(5 to { keeper.set(SleepWindow(22 * 60 + 40, 420)) }))
        assertTrue(p.gray)
        val q = phone("23:30").run(60, mapOf(20 to { keeper.set(SleepWindow(1380, 480)) }))
        assertTrue(q.status.remainingSec > 8 * 3600, "${q.status}")
    }

    @Test
    fun 记下停用以后再打开就不停用() {
        val p = phone("23:30").run(40, mapOf(10 to { keeper.disable() }, 25 to { keeper.set(window) }))
        assertTrue(p.status.pending == null && p.status.rule == window)
        val q = phone("14:00").run(60, mapOf(5 to { keeper.disable() }, 30 to { keeper.set(window) }))
        assertTrue(q.status.rule == window && !q.gray)
    }

    @Test
    fun 首次设定两分钟内可撤回() {
        val undo = phone("14:00", "").run(300, mapOf(5 to { keeper.set(SleepWindow(780, 1200)) }, 60 to { keeper.disable() }))
        assertTrue(!undo.gray && undo.status.rule == null && "锁定（" !in undo.log)
        val p = phone("14:00", "").run(130, mapOf(5 to { keeper.set(SleepWindow(780, 1200)) }))
        assertTrue(p.gray)
        assertEquals(125L, p.told<GuardNote.Bed>().single().first)
    }

    @Test
    fun 强制关闭_当晚恢复_明晚照常() {
        val p = phone("23:30").run(90, mapOf(20 to { keeper.skipTonight() }))
        assertFalse(p.gray)
        assertTrue(p.status.nightSkipped && p.status.passLeft == 1 && p.status.rule == window)
        assertEquals(GuardNote.Skipped(1380, 1), p.told<GuardNote.Skipped>().single().second)
        // 重复点、重存时段、重启都不会又变灰，也只算一晚
        p.keeper.skipTonight()
        p.keeper.set(window)
        p.restart()
        p.run(60)
        assertTrue(!p.gray && p.status.passLeft == 1)
        p.run(at("23:01", 1) - p.wall)
        assertTrue(p.gray && p.status.nightOn && p.status.passLeft == 1)
    }

    @Test
    fun 七天里最多关两晚() {
        fun pass(days: Long) = "pass ${at("23:00", -days)}\n"
        val third = phone("23:30", usual + pass(1) + pass(3)).run(60, mapOf(20 to { keeper.skipTonight() }))
        assertTrue(third.gray && third.status.passLeft == 0 && third.told<GuardNote.UsedUp>().size == 1)
        val old = phone("23:30", usual + pass(8) + pass(2)).run(60, mapOf(20 to { keeper.skipTonight() }))
        assertTrue(!old.gray && old.status.passLeft == 0)
        assertEquals(2, Regex("pass ").findAll(old.saved).count())
        val noon = phone("14:00").run(40, mapOf(5 to { keeper.skipTonight() }))
        assertTrue(noon.status.passLeft == 2)
    }

    @Test
    fun 记不下就不关() {
        val p = phone("23:30").run(60, mapOf(20 to { canSave = false; keeper.skipTonight() }))
        assertTrue(p.gray && p.status.passLeft == 2)
    }

    @Test
    fun 强制锁定_切走就拉回_到点放开() {
        val p = phone("14:00", "").apply { rewake = 2 }
        p.keeper.hold(100)
        p.run(130, mapOf(20 to { front = Front.OTHER }, 40 to { front = Front.OTHER }, 115 to { front = Front.OTHER }))
        assertEquals(listOf(0L, 20L, 40L), p.pulls)
        assertTrue(!p.gray && p.notes.last().second == GuardNote.Back)
    }

    @Test
    fun 强制锁定不拦通话_闹钟和系统锁屏_但拦地图() {
        fun pulls(act: Phone.() -> Unit): Int {
            val p = phone("14:00", "")
            p.keeper.hold(100)
            return p.run(50, mapOf(20 to act)).pulls.size
        }
        assertEquals(1, pulls { front = Front.PHONE })
        assertEquals(1, pulls { busy = Busy.CALL; front = Front.OTHER })
        assertEquals(1, pulls { busy = Busy.ALARM; front = Front.OTHER })
        assertEquals(1, pulls { keyguard = true; front = Front.OTHER })
        assertEquals(2, pulls { busy = Busy.MAP; front = Front.OTHER })
    }

    @Test
    fun 强制锁定不能缩短_最多四小时() {
        val p = phone("14:00", "")
        p.keeper.hold(100)
        p.run(30, mapOf(10 to { keeper.hold(5) }))
        assertTrue(p.status.holdSec in 60..80, "${p.status}")
        val q = phone("14:00", "").apply { keeper.hold(43200) }
        assertEquals(Keeper.HOLD_MAX, q.status.holdSec)
    }

    @Test
    fun 强制锁定接上睡眠时段后只留灰屏() {
        val p = phone("22:59").apply { rewake = 2 }
        p.keeper.hold(100)
        p.run(160, mapOf(80 to { front = Front.OTHER }, 130 to { front = Front.OTHER }))
        assertEquals(2, p.pulls.size)
        assertTrue(p.gray && !p.status.holding && p.status.kind == LockKind.SLEEP)
    }

    @Test
    fun 强制锁定中关灰屏_锁定照旧() {
        val p = phone("23:30")
        p.keeper.hold(600)
        p.run(100, mapOf(30 to { keeper.skipTonight() }))
        assertTrue(p.gray && p.status.holdSec in 480..600)
        p.run(540)
        assertFalse(p.gray)
    }

    @Test
    fun 重启后强制锁定扣掉关机时间() {
        val p = phone("14:00", "").apply { keeper.hold(1800) }.run(5)
        val over = Phone(p.saved, at("15:00"), boot = 2).run(5)
        assertTrue(over.pulls.isEmpty() && !over.gray)
        val half = Phone(p.saved, at("14:10"), boot = 2).run(5)
        assertTrue(half.pulls.size == 1 && half.status.holdSec in 1150..1200, "${half.status}")
    }

    @Test
    fun 损坏的记录不会锁屏也不会放人() {
        for (bad in listOf("rule 1380 420", "rule 08 x 60 28800 1700000000", "rule 1380 1380 60 28800 1700000000", "rule 0 1200 60 28800 1700000000", "x", "", "lock 5 a 60 sleep", "next 1 2"))
            assertFalse(phone("23:30", bad).run(15).gray, bad)
        for (bad in listOf("skip x", "skip 99999", "skip ${at("07:00", 31)}", "skip ${at("07:00", 1)} 1"))
            assertTrue(phone("23:30", usual + bad).run(15).gray, bad)
    }

    @Test
    fun 写不进去就不锁() {
        val p = phone("23:30").apply { canSave = false }.run(30)
        assertFalse(p.gray)
    }

    @Test
    fun 交给守护模块后撤掉规则() {
        val p = phone("23:30").run(30)
        p.keeper.standDown()
        p.run(60)
        assertTrue(!p.gray && p.keeper.idle && p.keeper.nextIn() == null)
        assertNull(Phone(p.saved, at("23:40")).run(10).status.rule)
    }
}

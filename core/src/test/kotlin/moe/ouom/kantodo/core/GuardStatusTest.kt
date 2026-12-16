package moe.ouom.kantodo.core

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuardStatusTest {
    @Test fun `强制锁定中`() {
        val s = GuardStatus.parse("version 3\nrunning\nlive 1 1500 1499 42 60 manual 1797307831\n")
        assertTrue(s.holding)
        assertEquals(18, s.untilLockSec)
        assertEquals(LockKind.MANUAL, s.kind)
        assertNull(s.rule)
    }

    @Test fun `睡眠时段和待生效的修改`() {
        val s = GuardStatus.parse("version 3\nrunning\nlive 0 0 0 0 0 none 1797307831\nrule 1 1380 420 60 28800 1797300000\nnext 1 1797400000 1410 420 60")
        assertEquals(GuardLink.READY, s.link)
        assertEquals(SleepWindow(1380, 420), s.rule)
        assertEquals(PendingRule(1797400000, SleepWindow(1410, 420)), s.pending)
        assertNull(s.untilLockSec)
        assertEquals(PendingRule(1797400000, null), GuardStatus.parse("version 3\nrunning\nnext 1 1797400000 off 0 60").pending)
    }

    @Test fun `刚设定的两分钟内可以随便改`() {
        fun fresh(now: Long) = GuardStatus.parse("version 3\nrunning\nlive 0 0 0 0 0 none $now\nrule 1 0 420 60 28800 1797312252").ruleFresh
        assertTrue(fresh(1797312252) && fresh(1797312371))
        assertEquals(false, fresh(1797312372))
        assertEquals(false, GuardStatus.parse("version 3\nrunning\nlive 0 0 0 0 0 none 1797312252").ruleFresh)
    }

    @Test fun `守护进程没在跑时不相信旧状态`() {
        val s = GuardStatus.parse("version 3\nlive 1 1500 1499 42 60 manual 1797307831")
        assertEquals(GuardLink.STOPPED, s.link)
        assertEquals(false, s.locked)
    }

    @Test fun `旧版和乱码`() {
        assertEquals(GuardLink.OUTDATED, GuardStatus.parse("用法: guard.sh daemon|lock <秒>").link)
        assertEquals(GuardLink.OUTDATED, GuardStatus.parse("").link)
        assertNull(GuardStatus.parse("version 3\nrunning\nrule 1 9999 420 60 0 0").rule)
    }

    @Test fun `强制关掉灰屏的次数`() {
        val rule = "rule 1 1380 420 60 28800 1797300000\n"
        val gray = GuardStatus.parse("version 7\nrunning\nlive 1 20000 0 12 60 sleep 1797307831 0 2 1\n$rule")
        assertEquals(2, gray.passLeft)
        assertTrue(gray.nightOn && !gray.nightSkipped && gray.locked)
        val off = GuardStatus.parse("version 7\nrunning\nlive 0 0 0 0 0 none 1797307831 0 1 2\n$rule")
        assertEquals(1, off.passLeft)
        assertTrue(off.nightSkipped && !off.nightOn && !off.locked)
        val day = GuardStatus.parse("version 7\nrunning\nlive 0 0 0 0 0 none 1797307831 1 0 0\n$rule")
        assertEquals(0, day.passLeft)
        assertFalse(day.nightOn || day.nightSkipped)
        // 旧版模块不报告
        val old = GuardStatus.parse("version 5\nrunning\nlive 1 20000 0 12 60 sleep 1797307831 0\n$rule")
        assertNull(old.passLeft)
        assertFalse(old.nightOn || old.nightSkipped)
    }

    @Test fun `这一晚还没开始时能立即放宽`() {
        val rule = "rule 1 1380 420 60 28800 1797300000\n"
        assertTrue(GuardStatus.parse("version 5\nrunning\nlive 0 0 0 0 0 none 1797307831 1\n$rule").canEase)
        assertFalse(GuardStatus.parse("version 5\nrunning\nlive 0 0 0 0 0 none 1797307831 0\n$rule").canEase)
        // 旧版模块不报告此项
        assertFalse(GuardStatus.parse("version 3\nrunning\nlive 0 0 0 0 0 none 1797307831\n$rule").canEase)
    }

    @Test fun `新版守护进程办完会回话`() {
        // 版本 8 起命令等待处理完成，旧版需要轮询
        assertTrue(GuardStatus.parse("version 8\nrunning\nlive 0 0 0 0 0 none 1797307831").acks)
        assertFalse(GuardStatus.parse("version 7\nrunning\nlive 0 0 0 0 0 none 1797307831").acks)
        assertFalse(GuardStatus.parse("乱码").acks)
    }
}

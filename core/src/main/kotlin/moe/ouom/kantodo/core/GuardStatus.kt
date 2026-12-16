package moe.ouom.kantodo.core

/** SETUP：免 root 方式还没有给全权限。 */
enum class GuardLink { CHECKING, NO_ROOT, NO_MODULE, OUTDATED, STOPPED, SETUP, READY }

enum class LockKind { SLEEP, MANUAL }

/** 感知进程的状态：NONE 模块版本过旧，OFF 未开启，IDLE 已开启但未运行，ON 运行中。 */
enum class Sensing { NONE, OFF, IDLE, ON }

/** 待生效的放宽修改，[window] 为 null 表示停用。 */
data class PendingRule(val dueEpoch: Long, val window: SleepWindow?)

data class GuardStatus(
    val link: GuardLink,
    val locked: Boolean = false,
    val kind: LockKind = LockKind.MANUAL,
    val remainingSec: Int = 0,
    val holdSec: Int = 0,
    val usedSec: Int = 0,
    val everySec: Int = 0,
    val rule: SleepWindow? = null,
    val pending: PendingRule? = null,
    /** 首次设定后的两分钟内，修改立即生效。 */
    val ruleFresh: Boolean = false,
    /** 放宽和停用是否立即生效。旧版模块不报告此项，视为否。 */
    val canEase: Boolean = false,
    /** 七天内剩余的强制关闭次数，旧版模块不报告时为 null。 */
    val passLeft: Int? = null,
    val nightOn: Boolean = false,
    val nightSkipped: Boolean = false,
    val sense: Sensing = Sensing.NONE,
    val version: Int = 0,
    /** 由应用自己执行时，root 守护不可用的原因；由模块执行时为 null。 */
    val rootless: GuardLink? = null,
) {
    val holding: Boolean get() = locked && holdSec > 0

    /** 规则是否能读能改。免 root 时无障碍服务没开也能按时变灰，只是不锁屏。 */
    val usable: Boolean get() = link == GuardLink.READY || link == GuardLink.SETUP && rule != null

    /** 该版本起命令会唤醒守护进程并等待完成；更早的版本靠轮询，最长 5 秒。 */
    val acks: Boolean get() = version >= ACKS

    /** 守护进程是否支持到点唤醒应用。部分系统会冻结后台应用及其闹钟。 */
    val wakes: Boolean get() = version >= WAKES

    /** 距离下一次锁屏的亮屏秒数，未开启为 null。 */
    val untilLockSec: Int? get() = if (locked && everySec > 0) (everySec - usedSec).coerceAtLeast(0) else null

    companion object {
        const val REQUIRED_VERSION = 3
        const val ACKS = 8

        const val WAKES = 10
        private const val GRACE_SEC = 120

        /** 解析 `guard.sh info` 的输出，格式需与脚本保持一致。 */
        fun parse(output: String): GuardStatus {
            val lines = output.lineSequence().map { it.trim().split(' ') }.filter { it[0].isNotEmpty() }.associateBy { it[0] }
            val version = lines["version"]?.getOrNull(1)?.toIntOrNull()
            if (version == null || version < REQUIRED_VERSION) return GuardStatus(GuardLink.OUTDATED)
            val rule = lines["rule"]?.ints(1)?.takeIf { it.size >= 3 }?.let { window(it[1], it[2]) }
            val pending = lines["next"]?.let { p ->
                val due = p.getOrNull(2)?.toLongOrNull() ?: return@let null
                if (p.getOrNull(3) == "off") PendingRule(due, null)
                else window(p.getOrNull(3)?.toLongOrNull(), p.getOrNull(4)?.toLongOrNull())?.let { PendingRule(due, it) }
            }
            val live = lines["live"]
            val now = live?.getOrNull(7)?.toLongOrNull()
            val born = lines["rule"]?.getOrNull(6)?.toLongOrNull()
            val base = GuardStatus(
                link = if ("running" in lines) GuardLink.READY else GuardLink.STOPPED,
                rule = rule,
                pending = pending,
                ruleFresh = rule != null && now != null && born != null && now - born in 0 until GRACE_SEC,
                canEase = rule != null && live?.getOrNull(8) == "1",
                passLeft = live?.getOrNull(9)?.toIntOrNull()?.coerceAtLeast(0),
                nightOn = rule != null && live?.getOrNull(10) == "1",
                nightSkipped = rule != null && live?.getOrNull(10) == "2",
                sense = lines["sense"]?.let { s ->
                    when {
                        s.getOrNull(1) != "1" -> Sensing.NONE
                        s.getOrNull(2) != "1" -> Sensing.OFF
                        s.getOrNull(3) != "1" -> Sensing.IDLE
                        else -> Sensing.ON
                    }
                } ?: Sensing.NONE,
                version = version,
            )
            if (base.link != GuardLink.READY || live == null || live.size < 7 || live[1] != "1") return base
            return base.copy(
                locked = true,
                remainingSec = live[2].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                holdSec = live[3].toIntOrNull()?.coerceAtLeast(0) ?: 0,
                usedSec = live[4].toIntOrNull() ?: 0,
                everySec = live[5].toIntOrNull() ?: 0,
                kind = if (live[6] == "sleep") LockKind.SLEEP else LockKind.MANUAL,
            )
        }

        private fun List<String>.ints(from: Int) = drop(from).mapNotNull { it.toLongOrNull() }

        private fun window(bed: Long?, wake: Long?): SleepWindow? {
            if (bed == null || wake == null || bed !in 0..1439 || wake !in 0..1439) return null
            return SleepWindow(bed.toInt(), wake.toInt()).takeIf { it.isValid }
        }
    }
}

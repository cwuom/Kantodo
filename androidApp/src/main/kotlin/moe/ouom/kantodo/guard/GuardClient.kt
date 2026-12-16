package moe.ouom.kantodo.guard

import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.core.GuardStatus
import moe.ouom.kantodo.core.SleepWindow

/** KernelSU 守护进程的客户端。应用只能提交请求，是否执行由守护进程决定。 */
class GuardClient {
    private val shell = RootShell(GuardEnv.shell)
    private val state = MutableStateFlow(GuardStatus(GuardLink.CHECKING))
    val status: StateFlow<GuardStatus> = state

    suspend fun refresh(): GuardStatus {
        val out = shell.run("if [ -f $SCRIPT ]; then sh $SCRIPT info 2>&1; else echo $MISSING; fi")
        return when {
            out == null -> GuardStatus(GuardLink.NO_ROOT)
            MISSING in out -> GuardStatus(GuardLink.NO_MODULE)
            else -> GuardStatus.parse(out)
        }.also { state.value = it }
    }

    suspend fun setSleep(window: SleepWindow) {
        request("sleep ${clock(window.bed)} ${clock(window.wake)}")
    }

    suspend fun disableSleep() = request("sleep off")

    /** 强制关闭今晚的灰屏，次数由守护进程校验。 */
    suspend fun skipTonight() = request("sleep skip")

    /** 强制锁定，锁定界面由守护进程拉起。 */
    suspend fun hold(seconds: Int) = request("hold $seconds")

    /** 每晚的锁屏记录，只取需要的行。 */
    suspend fun nightLog(): String? = shell.run("grep -E '锁定（|强制锁屏|到点恢复' $LOG 2>/dev/null | tail -n 1500")

    /** 授予悬浮窗权限，返回是否成功。 */
    suspend fun allowPop(pkg: String): Boolean {
        val out = shell.run("appops set $pkg SYSTEM_ALERT_WINDOW allow 2>&1; appops get $pkg SYSTEM_ALERT_WINDOW 2>&1") ?: return false
        return "allow" in out
    }

    /** 提交闹钟时刻表。每个时刻延后一秒，让系统闹钟先触发，避免重新登记时覆盖它。 */
    suspend fun wake(times: List<Pair<Long, Boolean>>) {
        val args = times.joinToString(" ") { (at, device) -> "${at / 1000 + 1}${if (device) "" else "n"}" }
        shell.run("sh $SCRIPT wake $args >/dev/null 2>&1")
    }

    /** 加入电池优化白名单，否则无法从后台启动应用的服务。 */
    suspend fun allowIdle(pkg: String): Boolean {
        val out = shell.run("cmd deviceidle whitelist +$pkg 2>&1") ?: return false
        return "Added" in out
    }

    /** 授予使用情况访问，返回是否成功。 */
    suspend fun allowUsage(pkg: String, on: Boolean): Boolean {
        val out = shell.run("appops set $pkg GET_USAGE_STATS ${if (on) "allow" else "default"} 2>&1; appops get $pkg GET_USAGE_STATS 2>&1") ?: return false
        return ("allow" in out) == on
    }

    /** 充电线插拔记录，每行为 epoch 秒和 1 或 0。 */
    suspend fun powerLog(): String? = shell.run("tail -n 400 $POWER 2>/dev/null")

    /** 感知日志，读取前通知感知进程刷新缓冲。模块过旧或未开启时为空。 */
    suspend fun senseLog(): String? = shell.run(
        // 进程号可能已被复用，确认是感知进程后再发信号
        "p=\$(cat $SENSE.pid 2>/dev/null); case \"\$(readlink /proc/\$p/exe 2>/dev/null)\" in */kantodo-sense*) kill -USR1 \$p 2>/dev/null;; esac; " +
            "sleep 0.2; tail -n 5000 $SENSE 2>/dev/null",
    )

    /** 开关感知进程，与“记录睡眠”同步。 */
    suspend fun sense(on: Boolean) {
        shell.run("sh $SCRIPT sense ${if (on) "on" else "off"} >/dev/null 2>&1")
    }

    suspend fun close() = shell.close()

    private suspend fun request(args: String) {
        val before = state.value
        if (before.acks) {
            // 新版命令会等待处理完成，读一次即可
            shell.run("sh $SCRIPT $args >/dev/null 2>&1")
            refresh()
            return
        }
        // 旧版空闲时 5 秒轮询一次，放到后台执行并在此轮询结果
        shell.run("sh $SCRIPT $args >/dev/null 2>&1 &")
        repeat(16) {
            delay(500)
            if (refresh() != before && it >= 1) return
        }
    }

    private fun clock(minute: Int) = String.format(Locale.ROOT, "%02d:%02d", minute / 60, minute % 60)

    private companion object {
        val SCRIPT = GuardEnv.SCRIPT
        val LOG = GuardEnv.LOG
        val POWER = GuardEnv.LOG.substringBeforeLast('/') + "/power.log"
        val SENSE = GuardEnv.LOG.substringBeforeLast('/') + "/sense.log"
        const val MISSING = "__missing__"
    }
}

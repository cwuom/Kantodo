package moe.ouom.kantodo.guard

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import moe.ouom.kantodo.KantodoApp
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.core.GuardStatus
import moe.ouom.kantodo.core.SleepWindow

/** 睡眠守护的入口。有 KernelSU 模块时交给它，否则由应用自己执行。 */
class Guard(private val app: KantodoApp) {
    private val root = GuardClient()
    val local = LocalGuard(app)
    private val prefs = app.getSharedPreferences("guard", Context.MODE_PRIVATE)
    private val state = MutableStateFlow(GuardStatus(GuardLink.CHECKING))
    val status: StateFlow<GuardStatus> = state

    /** 模块在这台手机上用过。su 偶尔失败时不自动换成免 root 方式，由用户决定。旧版本只有模块能设定时段。 */
    private var rooted: Boolean
        get() = prefs.getBoolean(ROOTED, app.settings.values.value.sleep != null)
        set(value) {
            if (value != rooted || !prefs.contains(ROOTED)) prefs.edit { putBoolean(ROOTED, value) }
        }

    /** 正在用免 root 方式时，root 不可用的原因。 */
    @Volatile private var rootless = prefs.getString(ROOTLESS, null)?.let { n -> GuardLink.entries.find { it.name == n } }
        set(value) {
            if (value == field) return
            field = value
            if (value != null) rooted = false
            prefs.edit { putString(ROOTLESS, value?.name) }
        }

    /** 还要不要试一次 su。有的 root 管理器每次拒绝都会提示，免 root 时只在打开应用后试。 */
    @Volatile private var ask = rootless == null
    private var asked = false

    /** 打开应用时调用。免 root 守护已经在用的话，每次进程启动只试一次。 */
    fun recheck() {
        if (!asked || !local.running) ask = true
    }

    suspend fun refresh(): GuardStatus {
        val known = rootless
        if (known != null && !ask) return local.status(known).also { state.value = it }
        ask = false
        asked = true
        var s = root.refresh()
        rootless = s.link.takeIf { !rooted && (it == GuardLink.NO_ROOT || it == GuardLink.NO_MODULE) }
        if (s.link == GuardLink.READY) {
            rooted = true
            // 刚装上模块，把原来的时段交过去
            val mine = local.rule()
            if (mine != null && s.rule == null) {
                root.setSleep(mine)
                s = root.status.value
            }
            if (mine == null || s.rule != null) local.standDown()
        }
        return (rootless?.let { local.status(it) } ?: s).also { state.value = it }
    }

    /** 不再等 root，改用免 root 方式，沿用原来的时段。 */
    suspend fun goRootless() {
        val window = app.settings.values.value.sleep
        rooted = false
        val s = refresh()
        if (window != null && s.rootless != null && s.rule == null) setSleep(window)
    }

    suspend fun setSleep(window: SleepWindow) = run({ local.set(window, it) }) { root.setSleep(window) }
    suspend fun disableSleep() = run({ local.disable(it) }) { root.disableSleep() }

    /** 强制关闭今晚的灰屏，次数由守护校验。 */
    suspend fun skipTonight() = run({ local.skipTonight(it) }) { root.skipTonight() }

    /** 强制锁定，锁定界面由守护拉起。 */
    suspend fun hold(seconds: Int) = run({ local.hold(seconds, it) }) { root.hold(seconds) }

    private suspend fun run(own: suspend (GuardLink) -> GuardStatus, module: suspend () -> Unit) {
        val why = rootless
        state.value = if (why != null) own(why) else {
            module()
            root.status.value
        }
    }

    suspend fun nightLog(): String? = if (rootless != null) local.nightLog() else root.nightLog()
    suspend fun powerLog(): String? = if (rootless != null) local.powerLog() else root.powerLog()
    suspend fun senseLog(): String? = if (rootless != null) null else root.senseLog()

    suspend fun allowPop(pkg: String): Boolean = rootless == null && root.allowPop(pkg)
    suspend fun allowIdle(pkg: String): Boolean = rootless == null && root.allowIdle(pkg)
    suspend fun allowUsage(pkg: String, on: Boolean): Boolean = rootless == null && root.allowUsage(pkg, on)
    suspend fun wake(times: List<Pair<Long, Boolean>>) = root.wake(times)
    suspend fun sense(on: Boolean) {
        if (rootless == null) root.sense(on)
    }

    suspend fun close() = root.close()

    private companion object {
        const val ROOTED = "rooted"
        const val ROOTLESS = "rootless"
    }
}

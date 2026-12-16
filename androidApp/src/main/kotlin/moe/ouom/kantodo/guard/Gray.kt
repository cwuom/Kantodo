package moe.ouom.kantodo.guard

import android.Manifest
import android.annotation.SuppressLint
import android.app.AutomaticZenRule
import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.Condition
import android.service.notification.ZenDeviceEffects
import androidx.annotation.RequiresApi
import androidx.core.content.edit
import moe.ouom.kantodo.MainActivity
import moe.ouom.kantodo.R
import moe.ouom.kantodo.text.str

/** 变灰的办法：COLOR 改系统的色彩校正，MODE 用系统模式的黑白效果，VEIL 盖一层灰色。 */
enum class GrayWay { COLOR, MODE, VEIL }

/** 没有 root 时让屏幕变灰，用哪种办法取决于已有的权限。 */
internal class Gray(private val context: Context, private val veil: (Boolean) -> Unit) {
    private val prefs = context.getSharedPreferences("gray", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** 电脑上执行过一次授权命令。 */
    private val canColor get() = context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED

    val way: GrayWay
        get() = when {
            canColor -> GrayWay.COLOR
            canMode -> GrayWay.MODE
            else -> GrayWay.VEIL
        }

    private val canMode get() = Build.VERSION.SDK_INT >= 35 && manager.isNotificationPolicyAccessGranted

    /** 正在生效的办法，落盘后应用重启也能还原。 */
    private var active: GrayWay?
        get() = prefs.getString(ACTIVE, null)?.let { n -> GrayWay.entries.find { it.name == n } }
        @SuppressLint("ApplySharedPref")
        set(value) {
            if (value == active) return
            prefs.edit(commit = true) { if (value == null) remove(ACTIVE) else putString(ACTIVE, value.name) }
        }

    /** 可重复调用，被改回彩色时重新变灰。 */
    fun set(on: Boolean) {
        val before = active
        if (!on) {
            before?.let(::clear)
            active = null
            return
        }
        val want = way
        if (before == null) active = want
        // 用不了就退回灰罩
        val done = if (apply(want)) want else GrayWay.VEIL.also { veil(true) }
        if (before != null && before != done) clear(before)
        active = done
    }

    private fun apply(way: GrayWay): Boolean = runCatching {
        when (way) {
            GrayWay.COLOR -> color(true)
            GrayWay.MODE -> if (Build.VERSION.SDK_INT >= 35) mode(true) else false
            GrayWay.VEIL -> {
                veil(true)
                true
            }
        }
    }.getOrDefault(false)

    private fun clear(way: GrayWay) {
        runCatching {
            when (way) {
                GrayWay.COLOR -> color(false)
                GrayWay.MODE -> if (Build.VERSION.SDK_INT >= 35) mode(false)
                GrayWay.VEIL -> veil(false)
            }
        }
    }

    /** 色彩校正的单色模式。先记下用户原来的设置，恢复时写回。 */
    private fun color(on: Boolean): Boolean {
        val r = context.contentResolver
        if (on) {
            val enabled = Settings.Secure.getString(r, ENABLED)
            val mode = Settings.Secure.getString(r, MODE)
            if (enabled == "1" && mode == "0") return true
            if (!prefs.contains(OLD_MODE)) prefs.edit(commit = true) {
                putString(OLD_ENABLED, enabled.orEmpty())
                putString(OLD_MODE, mode.orEmpty())
            }
            Settings.Secure.putString(r, MODE, "0")
            return Settings.Secure.putString(r, ENABLED, "1")
        }
        if (!prefs.contains(OLD_MODE)) return true
        Settings.Secure.putString(r, MODE, prefs.getString(OLD_MODE, null)?.ifEmpty { null })
        Settings.Secure.putString(r, ENABLED, prefs.getString(OLD_ENABLED, null)?.ifEmpty { null })
        prefs.edit(commit = true) {
            remove(OLD_MODE)
            remove(OLD_ENABLED)
        }
        return true
    }

    /** Android 15 起应用可以建一个带黑白效果的模式，不拦任何通知。卸载后系统会自动移除。 */
    @RequiresApi(35)
    private fun mode(on: Boolean): Boolean {
        val saved = prefs.getString(RULE, null)
        val id = saved?.takeIf { manager.getAutomaticZenRule(it) != null }
            ?: if (on) manager.addAutomaticZenRule(zenRule()).also { prefs.edit(commit = true) { putString(RULE, it) } } else return true
        // 用户在系统设置里停用了这个模式
        if (on && manager.getAutomaticZenRule(id)?.isEnabled != true) return false
        val state = manager.getAutomaticZenRuleState(id)
        if (on) {
            if (state == Condition.STATE_TRUE) return true
            // 手动关过的模式要先报告结束，再报告开始才会重新生效
            manager.setAutomaticZenRuleState(id, condition(false))
            manager.setAutomaticZenRuleState(id, condition(true))
        } else if (state != Condition.STATE_FALSE) manager.setAutomaticZenRuleState(id, condition(false))
        return true
    }

    @RequiresApi(35)
    private fun zenRule() = AutomaticZenRule.Builder(str(R.string.gray_mode_name), CONDITION)
        .setConfigurationActivity(ComponentName(context, MainActivity::class.java))
        .setType(AutomaticZenRule.TYPE_OTHER)
        .setIconResId(R.drawable.ic_notification)
        .setTriggerDescription(str(R.string.gray_mode_about))
        .setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
        .setDeviceEffects(ZenDeviceEffects.Builder().setShouldDisplayGrayscale(true).build())
        .build()

    @RequiresApi(35)
    private fun condition(on: Boolean) =
        Condition(CONDITION, "", if (on) Condition.STATE_TRUE else Condition.STATE_FALSE, Condition.SOURCE_SCHEDULE)

    private companion object {
        val CONDITION: Uri = Uri.parse("condition://moe.ouom.kantodo/gray")
        const val ENABLED = "accessibility_display_daltonizer_enabled"
        const val MODE = "accessibility_display_daltonizer"
        const val ACTIVE = "active"
        const val RULE = "rule"
        const val OLD_ENABLED = "old_enabled"
        const val OLD_MODE = "old_mode"
    }
}

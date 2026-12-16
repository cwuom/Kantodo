package moe.ouom.kantodo.guard

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import androidx.core.content.ContextCompat
import moe.ouom.kantodo.KantodoApp

/**
 * 免 root 守护用的无障碍服务：锁屏、得知前台是哪个应用、盖灰色。
 * 不申请读取窗口内容，看不到屏幕上的文字和输入。
 */
class NightService : AccessibilityService() {
    private val guard get() = (application as KantodoApp).guard.local

    /** 前台应用的包名，未知为 null。 */
    @Volatile var front: String? = null
        private set

    /** 最近一次切换界面的时刻。 */
    @Volatile var frontAt = 0L
        private set

    /** 最近一次亮屏的开机秒数，熄屏为 null。 */
    @Volatile var litAt: Long? = null
        private set

    private var veil: View? = null
    private val activities = HashMap<ComponentName, Boolean>()

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> litAt = SystemClock.elapsedRealtime() / 1000
                Intent.ACTION_SCREEN_OFF -> litAt = null
                Intent.ACTION_POWER_CONNECTED -> return guard.power(true)
                Intent.ACTION_POWER_DISCONNECTED -> return guard.power(false)
            }
            guard.poke()
        }
    }

    override fun onServiceConnected() {
        if (getSystemService(PowerManager::class.java).isInteractive) litAt = SystemClock.elapsedRealtime() / 1000
        val events = listOf(Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF, Intent.ACTION_USER_PRESENT, Intent.ACTION_POWER_CONNECTED, Intent.ACTION_POWER_DISCONNECTED)
        ContextCompat.registerReceiver(this, receiver, IntentFilter().apply { events.forEach(::addAction) }, ContextCompat.RECEIVER_NOT_EXPORTED)
        guard.attach(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val name = ComponentName(event.packageName?.toString() ?: return, event.className?.toString() ?: return)
        // 对话框、输入法和通知栏也会触发，只认界面
        if (!isActivity(name)) return
        front = name.packageName
        frontAt = SystemClock.elapsedRealtime()
        guard.poke()
    }

    private fun isActivity(name: ComponentName) = activities.getOrPut(name) {
        try {
            packageManager.getActivityInfo(name, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        stop()
        return false
    }

    override fun onDestroy() {
        stop()
        super.onDestroy()
    }

    private var stopped = false

    private fun stop() {
        if (stopped) return
        stopped = true
        unregisterReceiver(receiver)
        cover(false)
        guard.detach(this)
    }

    fun lock(): Boolean = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)

    fun closeShade() {
        performGlobalAction(GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE)
    }

    /** 在最上层盖一层灰色，不拦触摸。须在主线程调用。 */
    fun cover(on: Boolean) {
        if (on == (veil != null)) return
        val windows = getSystemService(WindowManager::class.java)
        veil?.let {
            runCatching { windows.removeViewImmediate(it) }
            veil = null
        }
        if (!on || stopped) return
        val view = View(this).apply { setBackgroundColor(VEIL) }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "Kantodo"
        }
        if (runCatching { windows.addView(view, params) }.isSuccess) veil = view
    }

    private companion object {
        /** 半透明的中灰，颜色变淡但仍能看清小字。 */
        const val VEIL = 0x80808080.toInt()
    }
}

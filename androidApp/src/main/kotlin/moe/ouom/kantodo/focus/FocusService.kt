package moe.ouom.kantodo.focus

import android.app.KeyguardManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.AudioManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.ouom.kantodo.KantodoApp
import moe.ouom.kantodo.notify.Notifier

/** 专注期间的前台服务：显示剩余时间并检测是否切到其他应用。熄屏、锁屏和通话不算离开。 */
class FocusService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val app get() = application as KantodoApp
    private var watching = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val session = app.focus.session.value
        if (session == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, Notifier.RUNNING_ID, app.notifier.running(session, System.currentTimeMillis()), type)
        if (!watching) {
            watching = true
            scope.launch {
                app.focus.session.collect { s ->
                    if (s == null || s.timer.finished(System.currentTimeMillis())) stop() else app.notifier.updateRunning(s, System.currentTimeMillis())
                }
            }
            scope.launch { watch() }
        }
        return START_NOT_STICKY
    }

    private suspend fun watch() {
        var since = 0L
        while (true) {
            delay(1000)
            val s = app.focus.session.value ?: return
            val now = System.currentTimeMillis()
            if (s.timer.finished(now)) {
                // 结束通知由闹钟发送，这里只移除常驻通知
                delay(1500)
                app.focusControl.finished()
                return stop()
            }
            if (!s.strict || !s.timer.running || !away()) {
                since = 0
                continue
            }
            if (since == 0L) since = now
            if (now - since >= GRACE_MS) {
                app.focusControl.leave(since)
                app.notifier.focusAway()
                since = 0
            }
        }
    }

    private fun away(): Boolean =
        !app.visible.value &&
            getSystemService(PowerManager::class.java).isInteractive &&
            !getSystemService(KeyguardManager::class.java).isKeyguardLocked &&
            getSystemService(AudioManager::class.java).mode == AudioManager.MODE_NORMAL

    private fun stop() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private companion object {
        /** 十秒以内不算离开。 */
        const val GRACE_MS = 10_000L
    }
}

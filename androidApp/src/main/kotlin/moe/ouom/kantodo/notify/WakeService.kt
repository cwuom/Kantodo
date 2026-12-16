package moe.ouom.kantodo.notify

import android.app.Activity
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import androidx.core.app.ServiceCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.ouom.kantodo.KantodoApp

/**
 * 部分系统（一加、OPPO）会冻结后台应用并扣住闹钟，应用被唤醒后系统会放行。
 * 这里重新登记闹钟并提交时刻表，作为对守护进程的应答。
 * 需要 DUMP 权限，只有 shell 和 root 能启动。
 */
class WakeService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as KantodoApp
        // 以前台服务启动时必须立即显示通知
        if (intent?.getBooleanExtra(FOREGROUND, false) == true) runCatching {
            ServiceCompat.startForeground(this, Notifier.WAKE_ID, app.notifier.waking(), if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE else 0)
        }
        // 先应答，避免守护进程升级唤醒方式
        app.wakeSoon()
        app.scope.launch {
            runCatching { app.restore() }
            // 保留数秒，等待提醒处理完成
            delay(LINGER_MS)
            stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    /** 短时前台服务到达系统时限。 */
    override fun onTimeout(startId: Int) {
        stopSelf()
    }

    private companion object {
        const val FOREGROUND = "fg"
        const val LINGER_MS = 6_000L
    }
}

/** 服务无法唤醒时的后备：不显示内容的 Activity，启动后立即关闭。会短暂打断前台应用，仅用于任务提醒。 */
class WakeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as KantodoApp
        app.wakeSoon()
        app.scope.launch { runCatching { app.restore() } }
        finish()
    }
}

package moe.ouom.kantodo.lock

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.ouom.kantodo.KantodoApp
import moe.ouom.kantodo.ui.NightScreen
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.glassSupported
import moe.ouom.kantodo.ui.rememberNow

/** 强制锁定界面。拦截由守护进程负责，这里只负责显示；锁定结束或连续读不到状态时自动关闭。 */
class LockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.isNavigationBarContrastEnforced = false
        val app = application as KantodoApp
        setContent {
            val guard by app.guard.status.collectAsStateWithLifecycle()
            val tasks by app.tasks.tasks.collectAsStateWithLifecycle(emptyList())
            BackHandler {}
            CompositionLocalProvider(LocalGlassEnabled provides glassSupported(this)) {
                if (guard.holding) NightScreen(guard, tasks, rememberNow(), onCall = ::dial)
                else Box(Modifier.fillMaxSize().background(Color(0xFF121212)))
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var misses = 0
                while (misses < 3) {
                    misses = if (app.guard.refresh().holding) 0 else misses + 1
                    delay(1000)
                }
                finishAndRemoveTask()
            }
        }
    }

    override fun onStop() {
        super.onStop()
        val app = application as KantodoApp
        app.scope.launch { app.guard.close() }
    }

    private fun dial() {
        try {
            startActivity(Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
            // 设备没有拨号应用
        }
    }
}

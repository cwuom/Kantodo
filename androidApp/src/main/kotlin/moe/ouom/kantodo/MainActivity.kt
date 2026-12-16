package moe.ouom.kantodo

import android.Manifest
import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import androidx.core.content.IntentCompat
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java.io.File
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.guard.GrayWay
import moe.ouom.kantodo.guard.NightService
import moe.ouom.kantodo.lock.LockActivity
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Platform
import moe.ouom.kantodo.ui.Root
import moe.ouom.kantodo.ui.Tab
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.glassSupported
import moe.ouom.kantodo.ui.rememberTabs
import moe.ouom.kantodo.ui.sleep.GuardSetup

class MainActivity : ComponentActivity(), Platform {
    private val model: AppModel by viewModels { AppModel.Factory }
    private var requestedTab by mutableStateOf<Tab?>(null)
    private var notifications by mutableStateOf(true)
    override var canPop by mutableStateOf(true)
        private set
    override var canWake by mutableStateOf(true)
        private set
    override var setup by mutableStateOf(GuardSetup())
        private set
    private var saving = ExportFormat.ICS

    private val askPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notifications = model.notificationsAllowed
        // 拒绝过两次后系统不再弹窗，只能去设置
        if (!granted && asked && Build.VERSION.SDK_INT >= 33 && !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS)) openNotificationSettings()
    }
    private var asked = false
    private val openFile = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { model.readImport(contentResolver, it) } }
    private val createFile = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> r.data?.data?.let { model.writeExport(contentResolver, it, saving) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        darkBars(false)
        if (savedInstanceState == null) handle(intent) else saving = ExportFormat.entries[savedInstanceState.getInt(SAVING)]
        setContent {
            val tabs = rememberTabs()
            LaunchedEffect(requestedTab) {
                requestedTab?.let(tabs::go)
                requestedTab = null
            }
            CompositionLocalProvider(LocalGlassEnabled provides glassSupported(this)) { Root(model, tabs, notifications, this) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    val s = model.refreshGuard()
                    canPop = (application as KantodoApp).notifier.canPop
                    if (s.rootless != null) setup = readSetup()
                    if (s.holding) startActivity(Intent(this@MainActivity, LockActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    val ms = when {
                        s.locked -> 1000L
                        s.link != GuardLink.READY -> 5000L
                        else -> 3000L
                    }
                    delay(ms)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(SAVING, saving.ordinal)
    }

    override fun onStart() {
        super.onStart()
        notifications = model.notificationsAllowed
        // 从系统设置返回时权限可能已变化
        val app = application as KantodoApp
        canPop = app.notifier.canPop
        canWake = app.notifier.canWake
        app.guard.recheck()
        setup = readSetup()
        model.returned()
    }

    override fun onStop() {
        super.onStop()
        model.releaseGuard()
    }

    private fun handle(intent: Intent) {
        // 切换页面前先收起弹层
        if (intent.action == TODAY || intent.action == STATS || intent.action == FOCUS || intent.action == USAGE || intent.action == SLEEP) model.resets++
        when (intent.action) {
            TODAY -> {
                model.reviewing = false
                requestedTab = Tab.TODAY
            }
            STATS -> model.reviewing = true
            SLEEP -> {
                model.reviewing = false
                requestedTab = Tab.SLEEP
            }
            USAGE -> {
                model.reviewing = true
                model.useJumps++
            }
            FLEX -> model.adjusting = intent.data?.schemeSpecificPart
            FOCUS -> {
                model.reviewing = false
                requestedTab = Tab.FOCUS
                val id = intent.data?.schemeSpecificPart ?: return
                lifecycleScope.launch {
                    if (model.focus.value?.taskId != id) model.tasks.filterNotNull().first().find { it.id == id }?.let { model.startFocus(it) }
                }
            }
            Intent.ACTION_VIEW -> intent.data?.let { model.readImport(contentResolver, it) }
            Intent.ACTION_SEND -> {
                val file = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                if (file != null) model.readImport(contentResolver, file) else intent.getStringExtra(Intent.EXTRA_TEXT)?.let(model::readImport)
            }
        }
    }

    override fun darkBars(on: Boolean) {
        val clear = android.graphics.Color.TRANSPARENT
        val bars = if (on) SystemBarStyle.dark(clear) else SystemBarStyle.light(clear, clear)
        enableEdgeToEdge(bars, bars)
        window.isNavigationBarContrastEnforced = false
    }

    override fun askNotifications() {
        if (Build.VERSION.SDK_INT < 33) return openNotificationSettings()
        asked = !shouldShowRequestPermissionRationale(Manifest.permission.POST_NOTIFICATIONS) && getPreferences(MODE_PRIVATE).getBoolean(ASKED, false)
        getPreferences(MODE_PRIVATE).edit().putBoolean(ASKED, true).apply()
        askPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    private fun openNotificationSettings() = open(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, packageName))

    override fun pickFile() {
        try {
            openFile.launch(arrayOf("text/*", "application/ics", "application/octet-stream", "application/vnd.ms-excel"))
        } catch (_: ActivityNotFoundException) {
            model.show(Toast(str(R.string.no_file_picker)))
        }
    }

    override fun paste() {
        val text = getSystemService(ClipboardManager::class.java).primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (text.isNullOrBlank()) model.show(Toast(str(R.string.clipboard_empty))) else model.readImport(text)
    }

    override fun share(format: ExportFormat) {
        lifecycleScope.launch {
            val text = model.export(format)
            if (format == ExportFormat.TEXT) open(Intent.createChooser(Intent(Intent.ACTION_SEND).setType(format.mime).putExtra(Intent.EXTRA_TEXT, text), null))
            else shareFile(fileName(format), format.mime, text)
        }
    }

    override fun allowPop() {
        lifecycleScope.launch {
            // 有 root 时直接授权
            if (!model.grantPop()) open(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, "package:$packageName".toUri()))
            canPop = (application as KantodoApp).notifier.canPop
        }
    }

    override fun allowWake() {
        if (Build.VERSION.SDK_INT >= 34) open(Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, "package:$packageName".toUri()))
    }

    override fun usageAccess() {
        open(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
        model.show(Toast(str(R.string.usage_access_steps), label = ""))
    }

    private fun readSetup(): GuardSetup {
        val local = (application as KantodoApp).guard.local
        return GuardSetup(
            service = local.running,
            mode = if (Build.VERSION.SDK_INT >= 35) getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted else null,
            color = local.way == GrayWay.COLOR,
            idle = getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName),
            restricted = Build.VERSION.SDK_INT >= 33,
        )
    }

    override fun allowService() {
        // 多数系统会定位到这一项，不支持的忽略附加参数
        val name = ComponentName(this, NightService::class.java).flattenToString()
        open(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).putExtra(HIGHLIGHT, name).putExtra(":settings:show_fragment_args", Bundle().apply { putString(HIGHLIGHT, name) }))
    }

    override fun allowMode() = try {
        // 直达本应用的开关，没有公开的常量
        startActivity(Intent("android.settings.NOTIFICATION_POLICY_ACCESS_DETAIL_SETTINGS", "package:$packageName".toUri()))
    } catch (_: ActivityNotFoundException) {
        open(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
    }

    @SuppressLint("BatteryLife")
    override fun allowIdle() = open(
        if (setup.idle) Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        else Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, "package:$packageName".toUri()),
    )

    override fun appInfo() = open(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))

    override fun copyGrant() {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("adb", "adb shell pm grant $packageName ${Manifest.permission.WRITE_SECURE_SETTINGS}"))
        // Android 13 起系统会提示已复制
        if (Build.VERSION.SDK_INT < 33) model.show(Toast(str(R.string.setup_copied), label = ""))
    }

    override fun shareStats() {
        lifecycleScope.launch { shareFile(str(R.string.stats_file_name, LocalDate.now()), ExportFormat.CSV.mime, model.statsTable()) }
    }

    private suspend fun shareFile(name: String, mime: String, text: String) {
        val file = withContext(Dispatchers.IO) { File(cacheDir, "export").apply { mkdirs() }.resolve(name).apply { writeText(text) } }
        val uri = FileProvider.getUriForFile(this, "$packageName.files", file)
        val send = Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM, uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        send.clipData = ClipData.newRawUri(file.name, uri)
        open(Intent.createChooser(send, null))
    }

    override fun saveFile(format: ExportFormat) {
        saving = format
        try {
            createFile.launch(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(format.mime).putExtra(Intent.EXTRA_TITLE, fileName(format)))
        } catch (_: ActivityNotFoundException) {
            model.show(Toast(str(R.string.no_file_picker)))
        }
    }

    private fun fileName(format: ExportFormat) = "Kantodo-${LocalDate.now()}.${format.extension}"

    private fun open(intent: Intent) {
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            model.show(Toast(str(R.string.no_app_for_it)))
        }
    }

    companion object {
        const val TODAY = "moe.ouom.kantodo.OPEN_TODAY"
        const val FOCUS = "moe.ouom.kantodo.OPEN_FOCUS"
        const val FLEX = "moe.ouom.kantodo.OPEN_FLEX"
        const val STATS = "moe.ouom.kantodo.OPEN_STATS"
        const val USAGE = "moe.ouom.kantodo.OPEN_USAGE"
        const val SLEEP = "moe.ouom.kantodo.OPEN_SLEEP"
        private const val HIGHLIGHT = ":settings:fragment_args_key"
        private const val SAVING = "saving"
        private const val ASKED = "asked_notifications"
    }
}

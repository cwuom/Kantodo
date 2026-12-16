package moe.ouom.kantodo

import android.content.ContentResolver
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.kantodo.core.AlertKind
import moe.ouom.kantodo.core.AppClass
import moe.ouom.kantodo.core.Csv
import moe.ouom.kantodo.core.Draft
import moe.ouom.kantodo.core.Entry
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.core.GuardStatus
import moe.ouom.kantodo.core.Ics
import moe.ouom.kantodo.core.ImportPreview
import moe.ouom.kantodo.core.Importer
import moe.ouom.kantodo.core.Mark
import moe.ouom.kantodo.core.Nap
import moe.ouom.kantodo.core.Night
import moe.ouom.kantodo.core.NightLog
import moe.ouom.kantodo.core.Outcome
import moe.ouom.kantodo.core.PlainText
import moe.ouom.kantodo.core.Sensing
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.core.UseDay
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.data.FocusSession
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.focus.FocusControl
import moe.ouom.kantodo.text.monthDay
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.spanText

data class Toast(val text: String, val label: String = str(R.string.undo), val action: (() -> Unit)? = null)

enum class ExportFormat(@param:StringRes private val name_: Int, @param:StringRes private val use: Int, val extension: String, val mime: String) {
    ICS(R.string.format_calendar, R.string.format_calendar_about, "ics", "text/calendar"),
    CSV(R.string.format_table, R.string.format_table_about, "csv", "text/csv"),
    TEXT(R.string.format_text, R.string.format_text_about, "txt", "text/plain");

    val label: String get() = str(name_)
    val about: String get() = str(use)
}

class AppModel(private val app: KantodoApp) : ViewModel() {
    /** null 表示尚未加载。 */
    val tasks: StateFlow<List<Task>?> = app.tasks.tasks.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)
    val guard: StateFlow<GuardStatus> = app.guard.status
    val focus: StateFlow<FocusSession?> = app.focus.session
    val trees: StateFlow<List<Tree>> = app.focus.forest.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val settings: StateFlow<Settings> = app.settings.values
    val marks: StateFlow<List<Mark>> = app.tasks.marked.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val nights: StateFlow<List<Night>> = app.tasks.nights.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val slept: StateFlow<List<SleepNight>> = app.sleep.nights.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val naps: StateFlow<List<Nap>> = app.sleep.naps.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val used: StateFlow<List<UseDay>> = app.usage.days.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    private val sleepAllowedState = MutableStateFlow(app.sleep.allowed())

    /** 使用情况访问权限，睡眠检测依赖它。 */
    val sleepAllowed: StateFlow<Boolean> = sleepAllowedState

    var reviewing by mutableStateOf(false)

    /** 每次从通知进入时加一，页面据此收起弹层和“全部任务”。 */
    var resets by mutableIntStateOf(0)

    /** 每次从娱乐提醒进入时加一，统计页据此切到今天的应用。 */
    var useJumps by mutableIntStateOf(0)
    private var nightsRead = 0L

    private val toastState = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = toastState

    private val busyState = MutableStateFlow(false)

    val guardBusy: StateFlow<Boolean> = busyState

    val notificationsAllowed: Boolean get() = app.notifier.allowed

    /** 未保存就关闭的草稿，下次新建时恢复。 */
    var unsaved by mutableStateOf<Draft?>(null)

    /** 待用户确认的导入内容。 */
    var importing by mutableStateOf<ImportPreview?>(null)

    init {
        // 强行停止会清掉闹钟，启动时重新登记并补发
        app.scope.launch { runCatching { app.restore() } }
    }

    fun rollForward() = launch {
        // 先结算签到，避免进行中的重复任务被当成未完成而推进
        app.tasks.settle()
        app.tasks.rollForward()
    }

    private fun clock(millis: Long) = java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalTime().let { "%02d:%02d".format(it.hour, it.minute) }

    /** 勾选。有时长的任务首次勾选为签到，进行中再次点击只提示剩余时间。 */
    fun toggle(task: Task) = launch {
        if (!task.done && task.running) {
            show(Toast(str(R.string.toast_finishes_at, clock(task.endsAt ?: 0)), str(R.string.undo_check_in)) { launch { app.tasks.start(task.id, false) } })
            return@launch
        }
        if (!task.done && task.lasting) {
            app.tasks.start(task.id, true)
            show(Toast(str(R.string.toast_checked_in, clock(System.currentTimeMillis() + (task.durationMin ?: 0) * 60_000L))) { launch { app.tasks.start(task.id, false) } })
            return@launch
        }
        app.tasks.setDone(task.id, !task.done)
        val next = if (!task.done && task.repeat != null) app.tasks.all().find { !it.done && it.series == (task.series ?: task.id) } else null
        next?.date?.let { show(Toast(str(R.string.toast_next_time, monthDay(it))) { launch { app.tasks.setDone(task.id, false) } }) }
    }

    /** 应用在前台时由这里结算，不依赖闹钟。 */
    private val settling = viewModelScope.launch {
        app.tasks.tasks.map { list -> list.mapNotNull { t -> t.endsAt.takeIf { t.running } }.minOrNull() }.distinctUntilChanged().collectLatest { end ->
            if (end != null) {
                delay((end - System.currentTimeMillis()).coerceAtLeast(0) + 200)
                // 结算会取消对应的闹钟，通知在这里发
                app.tasks.settle().forEach { app.notifier.task(it, AlertKind.FINISH, null) }
            }
        }
    }

    fun save(draft: Draft, now: LocalDateTime) {
        val made = draft.resolveAll(now, settings.value.sleep, System.currentTimeMillis()) { UUID.randomUUID().toString() }
        unsaved = null
        launch { made.forEach { app.tasks.save(it) } }
    }

    fun put(task: Task, message: String? = null, before: Task? = null) = launch {
        app.tasks.save(task)
        if (message != null) show(Toast(message, action = before?.let { b -> { launch { app.tasks.save(b) } } }))
    }

    fun delete(tasks: List<Task>) = launch {
        val ids = tasks.map { it.id }
        app.tasks.delete(ids)
        show(Toast(if (tasks.size == 1) str(R.string.toast_deleted_one, tasks[0].title) else qty(R.plurals.toast_deleted, tasks.size)) { launch { app.tasks.restore(ids) } })
    }

    fun complete(tasks: List<Task>) = launch {
        // 有时长的任务只能签到
        val (sign, finish) = tasks.filterNot { it.done || it.running }.partition { it.lasting }
        finish.forEach { app.tasks.setDone(it.id, true) }
        sign.forEach { app.tasks.start(it.id, true) }
        val text = clauses(if (finish.isNotEmpty()) qty(R.plurals.toast_done, finish.size) else null, if (sign.isNotEmpty()) qty(R.plurals.toast_started, sign.size) else null)
        if (text.isEmpty()) show(Toast(str(R.string.toast_already_running))) else show(Toast(text) {
            launch {
                finish.forEach { app.tasks.setDone(it.id, false) }
                sign.forEach { app.tasks.start(it.id, false) }
            }
        })
    }

    /** 改日期。过期任务移动后不占用当天的必做名额。 */
    fun move(tasks: List<Task>, to: LocalDate, label: String) = launch {
        val open = tasks.filterNot { it.done }
        app.tasks.saveAll(
            open.map { t ->
                val rule = t.repeat
                if (rule != null) t.copy(date = rule.firstOnOrAfter(to)) else t.copy(date = to, time = if (t.date?.isBefore(LocalDate.now()) == true) null else t.time, must = false)
            },
            moved = true,
        )
        show(Toast(if (open.size == 1) str(R.string.toast_moved_one, label) else qty(R.plurals.toast_moved, open.size, label)) { launch { app.tasks.saveAll(open) } })
    }

    fun undate(tasks: List<Task>) = launch {
        app.tasks.saveAll(tasks.map { it.copy(date = null, time = null, repeat = null, must = false) })
        show(Toast(str(R.string.toast_undated)) { launch { app.tasks.saveAll(tasks) } })
    }

    /** 仅调整今天。[before] 用于撤销；时间变了的同时清掉旧通知。 */
    fun flex(changed: List<Task>, before: List<Task>, message: String) = launch {
        if (changed.isEmpty()) return@launch
        app.tasks.saveAll(changed)
        changed.forEach { app.notifier.dismissTask(it.id) }
        show(Toast(message) { launch { app.tasks.saveAll(before) } })
    }

    /** 从提醒弹窗进入时待调整的任务，界面处理后清空。 */
    var adjusting by mutableStateOf<String?>(null)

    fun skip(task: Task) = launch {
        val next = app.tasks.skip(task)
        show(if (next == null) Toast(str(R.string.toast_last_time)) else Toast(str(R.string.toast_skipped, monthDay(next.date!!))) { launch { app.tasks.save(task) } })
    }

    /** 补签或请假，可撤销。 */
    fun excuse(entries: List<Entry>, outcome: Outcome) = launch {
        entries.forEach { app.tasks.setOutcome(it.id, outcome) }
        val leave = outcome == Outcome.LEAVE
        val text = if (entries.size == 1) entries[0].title.let { if (leave) str(R.string.toast_excused_one, it) else str(R.string.toast_made_up_one, it) }
        else entries.size.let { if (leave) qty(R.plurals.toast_excused, it) else qty(R.plurals.toast_made_up, it) }
        show(Toast(text) { launch { entries.forEach { app.tasks.setOutcome(it.id, it.outcome) } } })
    }

    suspend fun statsTable(): String = withContext(Dispatchers.Default) { Stats.csv(app.tasks.entries()) }

    fun readImport(resolver: ContentResolver, uri: Uri) = launch {
        val bytes = withContext(Dispatchers.IO) {
            try {
                resolver.openInputStream(uri)?.use { it.readAtMost(MAX_FILE + 1) }
            } catch (_: IOException) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
        when {
            bytes == null -> show(Toast(str(R.string.import_cannot_open)))
            bytes.size > MAX_FILE -> show(Toast(str(R.string.import_too_big)))
            else -> preview { Importer.read(bytes, app.tasks.all(), LocalDateTime.now(), ZoneId.systemDefault(), settings.value.sleep) }
        }
    }

    fun readImport(text: String) = launch { preview { Importer.read(text, app.tasks.all(), LocalDateTime.now(), ZoneId.systemDefault(), settings.value.sleep) } }

    private suspend fun preview(read: suspend () -> ImportPreview) {
        val p = withContext(Dispatchers.Default) { read() }
        if (p.items.isEmpty()) show(Toast(str(R.string.import_nothing))) else importing = p
    }

    fun confirmImport(tasks: List<Task>) = launch {
        val now = System.currentTimeMillis()
        // 编号冲突时换新的，不覆盖已有任务
        val have = app.tasks.all().mapTo(HashSet()) { it.id }
        val fresh = tasks.mapIndexed { i, t -> t.copy(id = if (t.id in have) UUID.randomUUID().toString() else t.id, createdAt = now + i) }
        app.tasks.saveAll(fresh)
        app.tasks.rollForward()
        importing = null
        show(Toast(qty(R.plurals.toast_imported, fresh.size)) { launch { app.tasks.delete(fresh.map { it.id }) } })
    }

    /** 导出未完成的任务。 */
    suspend fun export(format: ExportFormat): String = withContext(Dispatchers.Default) {
        // 重复任务导出整个系列，不带当天的临时调整
        val open = app.tasks.all().filterNot { it.done }.map { if (it.repeat != null) it.regular() else it }.sortedWith(compareBy({ it.date ?: LocalDate.MAX }, { it.time }))
        when (format) {
            ExportFormat.ICS -> Ics.write(open, Instant.now())
            ExportFormat.CSV -> Csv.write(open)
            ExportFormat.TEXT -> PlainText.write(open, LocalDate.now())
        }
    }

    fun writeExport(resolver: ContentResolver, uri: Uri, format: ExportFormat) = launch {
        val text = export(format)
        val ok = withContext(Dispatchers.IO) {
            try {
                resolver.openOutputStream(uri, "wt")?.use { it.write(text.toByteArray()) } != null
            } catch (_: IOException) {
                false
            }
        }
        show(Toast(if (ok) str(R.string.toast_saved) else str(R.string.toast_not_saved)))
    }

    fun startFocus(task: Task?, minutes: Int? = task?.durationMin ?: FocusControl.DEFAULT_MINUTES) = app.focusControl.start(task, minutes)
    fun toggleFocus() = app.focusControl.toggle()
    fun extendFocus(minutes: Int) = app.focusControl.extend(minutes)
    fun switchFocus(task: Task?) = app.focusControl.switchTo(task)
    fun setStrict(on: Boolean) = app.focusControl.setStrict(on)

    fun endFocus(done: Task?) = launch {
        val tree = app.focusControl.end(done)
        if (done != null && !done.done) show(Toast(str(R.string.toast_finished, done.title)) { launch { app.tasks.setDone(done.id, false) } })
        else if (tree != null) show(Toast(str(R.string.toast_planted, tree.species.label, spanText(tree.minutes))))
        else show(Toast(str(R.string.toast_too_short)))
    }

    /** 计时结束时由界面调用，与闹钟重复触发无副作用。 */
    fun focusFinished() = launch { app.focusControl.finished() }

    fun returned() {
        val away = app.focusControl.back()
        if (away != null) show(Toast(str(R.string.toast_away, if (away < 60_000) str(R.string.seconds, away / 1000) else str(R.string.minutes, away / 60_000))))
        app.focusControl.ensureService()
        launch { app.tasks.settle() }
        syncSleep()
    }

    fun syncSleep() {
        app.scope.launch {
            sleepAllowedState.value = app.sleep.allowed()
            // 感知开关由 refreshGuard 同步，需先读到守护进程的状态
            runCatching { refreshGuard() }
            runCatching { app.sleep.sync() }
            runCatching { app.usage.sync() }
        }
    }

    fun appKind(pkg: String): AppClass = app.usage.kind(pkg)
    fun appIcon(pkg: String, px: Int): Bitmap? = app.usage.icon(pkg, px)

    /** 申请使用情况访问。有 root 直接授权，否则调用 [manual] 打开系统设置。 */
    fun allowUsage(manual: () -> Unit) = launch {
        val ok = runCatching { app.sleep.grant() }.getOrDefault(false)
        sleepAllowedState.value = app.sleep.allowed()
        if (ok) runCatching { app.usage.sync() } else manual()
    }

    /** 同步感知开关到守护进程。 */
    private fun senseSleep() {
        app.scope.launch { runCatching { app.sleep.sense(); refreshGuard() } }
    }

    fun untrackSleep() {
        change { it.copy(track = false) }
        senseSleep()
    }

    /** 开始记录睡眠，权限处理同上。 */
    fun trackSleep(manual: () -> Unit) = launch {
        change { it.copy(track = true) }
        val ok = runCatching { app.sleep.grant() }.getOrDefault(false)
        sleepAllowedState.value = app.sleep.allowed()
        if (ok) app.sleep.sync() else manual()
        senseSleep()
    }

    fun editSleep(day: LocalDate, asleep: Long, woke: Long) = launch { app.sleep.edit(day, asleep, woke) }
    /** 标为不算的夜晚进入归档，可恢复。 */
    fun skipSleep(day: LocalDate, skipped: Boolean) {
        launch { app.sleep.skip(day, skipped) }
        if (skipped) show(Toast(str(R.string.toast_archived)) { skipSleep(day, false) })
    }
    fun resetSleep(day: LocalDate) = launch { app.sleep.reset(day) }
    fun markNap(nap: Nap, real: Boolean?) = launch { app.sleep.mark(nap, real) }
    fun appLabel(pkg: String): String = app.sleep.label(pkg)
    fun nextAlarm(): LocalDateTime? = app.sleep.nextAlarm()

    private var senseSet = 0L

    /** 授予悬浮窗权限，强提醒需要。无 root 返回 false。 */
    suspend fun grantPop(): Boolean = runCatching { app.guard.allowPop(app.packageName) }.getOrDefault(false) && app.notifier.canPop

    private val flags by lazy { app.getSharedPreferences("flags", android.content.Context.MODE_PRIVATE) }

    private var wakesSent = false

    suspend fun refreshGuard(): GuardStatus = app.guard.refresh().also { s ->
        app.noteSleep(s)
        val now = System.currentTimeMillis()
        // 首次连上守护进程时授权一次，之后尊重用户在系统设置里的选择
        if (s.link == GuardLink.READY && s.rootless == null && app.settings.values.value.strong && !app.notifier.canPop && !flags.getBoolean(POP_TRIED, false)) {
            flags.edit { putBoolean(POP_TRIED, true) }
            grantPop()
        }
        // 模块刚升级时还没有时刻表，首次连上时提交
        if (s.link == GuardLink.READY && s.wakes && !wakesSent) {
            wakesSent = true
            app.wakeSoon()
            // 不在电池优化白名单时系统禁止从后台启动服务，同样只设置一次
            if (!app.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(app.packageName) && !flags.getBoolean(IDLE_TRIED, false)) {
                flags.edit { putBoolean(IDLE_TRIED, true) }
                runCatching { app.guard.allowIdle(app.packageName) }
            }
        }
        // 感知开关与守护进程不一致时补发，半分钟内只试一次
        if (s.link == GuardLink.READY && s.sense != Sensing.NONE && (s.sense != Sensing.OFF) != app.sleep.on && now - senseSet > 30_000) {
            senseSet = now
            runCatching { app.sleep.sense() }
        }
        if ((s.link == GuardLink.READY || s.link == GuardLink.SETUP) && now - nightsRead > NIGHTS_MS) {
            nightsRead = now
            app.guard.nightLog()?.let { app.tasks.saveNights(NightLog.parse(it, LocalDate.now())) }
        }
    }

    fun releaseGuard() {
        app.scope.launch { app.guard.close() }
    }

    fun setSleep(window: SleepWindow) = request { app.guard.setSleep(window) }

    private val wishState = MutableStateFlow<Boolean?>(null)

    /** 睡眠开关的目标状态，守护进程应答前界面以此为准。 */
    val sleepWish: StateFlow<Boolean?> = wishState
    private var wanted: Pair<Boolean, SleepWindow>? = null
    private var switching = false

    /** 切换睡眠开关。处理期间的多次点击只执行最后一次。 */
    fun switchSleep(on: Boolean, window: SleepWindow) {
        wishState.value = on
        wanted = on to window
        if (switching) return
        switching = true
        launch {
            try {
                while (true) {
                    val (want, w) = wanted ?: break
                    wanted = null
                    busyState.first { !it }
                    busyState.value = true
                    try {
                        if (want) app.guard.setSleep(w) else app.guard.disableSleep()
                    } finally {
                        busyState.value = false
                    }
                }
            } finally {
                switching = false
                wishState.value = null
            }
        }
    }
    fun skipTonight() = request { app.guard.skipTonight() }
    fun hold(seconds: Int) = request { app.guard.hold(seconds) }
    fun goRootless() = request { app.guard.goRootless() }

    /** 试几秒变灰的效果。 */
    fun previewGray() {
        launch { app.guard.local.preview() }
    }

    fun change(update: (Settings) -> Settings) {
        fun alerts(s: Settings) = listOf(s.morning, s.evening, s.nudge, s.weekly, s.funWarn)
        val before = alerts(settings.value)
        app.settings.update(update)
        if (alerts(settings.value) != before) app.resync()
    }

    private fun request(block: suspend () -> Unit) {
        if (busyState.value) return
        busyState.value = true
        launch {
            try {
                block()
            } finally {
                busyState.value = false
            }
        }
    }

    fun show(toast: Toast) {
        toastState.value = toast
        launch {
            delay(5000)
            toastState.compareAndSet(toast, null)
        }
    }

    fun dismissToast() {
        toastState.value = null
    }

    private fun launch(block: suspend () -> Unit) {
        viewModelScope.launch { block() }
    }

    companion object {
        private const val MAX_FILE = 5 * 1024 * 1024
        private const val POP_TRIED = "pop_tried"
        private const val IDLE_TRIED = "idle_tried"
        private const val NIGHTS_MS = 10 * 60_000L
        val Factory = viewModelFactory { initializer { AppModel(this[APPLICATION_KEY] as KantodoApp) } }
    }
}

/** readNBytes 需要 Android 13。 */
private fun InputStream.readAtMost(limit: Int): ByteArray {
    val out = ByteArrayOutputStream()
    val buffer = ByteArray(16 * 1024)
    while (out.size() < limit) {
        val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
        if (n < 0) break
        out.write(buffer, 0, n)
    }
    return out.toByteArray()
}

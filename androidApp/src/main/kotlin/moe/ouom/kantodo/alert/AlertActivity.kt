package moe.ouom.kantodo.alert

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import moe.ouom.kantodo.KantodoApp
import moe.ouom.kantodo.MainActivity
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.AlertKind
import moe.ouom.kantodo.core.Flex
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.notify.AlarmReceiver
import moe.ouom.kantodo.notify.Reminders
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.PrimaryButton
import moe.ouom.kantodo.ui.SoftButton
import moe.ouom.kantodo.ui.SwitchRow
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.rememberNow
import moe.ouom.kantodo.ui.today.flexText

/** 强提醒弹窗。到点或催促时覆盖当前界面，熄屏时点亮屏幕，锁屏上可见。多个任务依次排队。 */
class AlertActivity : ComponentActivity() {
    private class Entry(val id: String, val kind: AlertKind, val start: LocalDateTime?)

    private val queue = mutableStateListOf<Entry>()

    /** 尚未确认显示的提醒，窗口获得焦点后才算显示。 */
    private val fresh = ArrayList<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val bars = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        window.isNavigationBarContrastEnforced = false
        setShowWhenLocked(true)
        setTurnScreenOn(true)
        // 背景模糊，不支持的设备只有压暗
        window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.attributes = window.attributes.apply { blurBehindRadius = (22 * resources.displayMetrics.density).toInt() }
        // 重建时恢复队列，不重复处理旧的 intent
        val kept = savedInstanceState?.getStringArrayList(QUEUE)
        if (kept == null) take(intent) else kept.forEach { line ->
            val (kind, start, id) = line.split('|', limit = 3).takeIf { it.size == 3 } ?: return@forEach
            queue += Entry(id, AlertKind.entries.getOrNull(kind.toIntOrNull() ?: -1) ?: AlertKind.DUE, start.ifEmpty { null }?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() })
        }
        val app = application as KantodoApp
        setContent {
            val tasks by app.tasks.tasks.collectAsStateWithLifecycle(null)
            val list = tasks
            val entry = if (list == null) null else queue.firstOrNull { e -> list.any { it.id == e.id && !it.done && !it.running } }
            val task = entry?.let { e -> list?.find { it.id == e.id } }
            LaunchedEffect(list, entry) {
                if (list != null && entry == null) finish()
            }
            val now = rememberNow()
            Box(Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp), Alignment.Center) {
                if (entry != null && task != null) {
                    val waiting = queue.count { e -> e !== entry && list.orEmpty().any { it.id == e.id && !it.done && !it.running } }
                    val today = now.toLocalDate()
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        Card(
                            task, entry.kind, entry.start, now,
                            // 仅今天的任务可以调整，并统计可顺延的后续任务
                            behind = if (Flex.allowed(task, today)) Flex.after(list.orEmpty(), task, today).size else null,
                            onFocus = { open(task.id, MainActivity.FOCUS) },
                            onDone = { act(task.id, AlarmReceiver.TASK_DONE) },
                            onLater = { act(task.id, AlarmReceiver.TASK_SNOOZE) },
                            onFlex = { to, later -> flex(task, Flex.move(list.orEmpty(), task, to, task.durationMin, later, today)) },
                            onPick = { open(task.id, MainActivity.FLEX) },
                            onClose = { drop(task.id) },
                        )
                        if (waiting > 0) Text(qty(R.plurals.alert_waiting, waiting), 14.sp, color = Color.White.copy(alpha = .86f))
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        take(intent)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putStringArrayList(QUEUE, ArrayList(queue.map { "${it.kind.ordinal}|${it.start ?: ""}|${it.id}" }))
    }

    override fun onStart() {
        super.onStart()
        up = true
    }

    override fun onStop() {
        super.onStop()
        up = false
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) shown()
    }

    /** 获得焦点后确认显示。正在关闭的不算。 */
    private fun shown() {
        if (isFinishing) return
        seen += fresh
        fresh.clear()
    }

    private fun take(intent: Intent) {
        val id = intent.data?.schemeSpecificPart ?: return
        val kind = AlertKind.entries.getOrNull(intent.getIntExtra(AlarmReceiver.KIND, AlertKind.DUE.ordinal)) ?: AlertKind.DUE
        val start = intent.getStringExtra(AlarmReceiver.START)?.let { runCatching { LocalDateTime.parse(it) }.getOrNull() }
        queue.removeAll { it.id == id }
        queue.add(0, Entry(id, kind, start))
        fresh += id
        if (hasWindowFocus()) shown()
    }

    private fun drop(id: String) {
        queue.removeAll { it.id == id }
    }

    /** 与通知按钮走相同的处理。 */
    private fun act(id: String, action: String) {
        sendBroadcast(Intent(this, AlarmReceiver::class.java).setAction(action).setData(Reminders.taskUri(id)))
        drop(id)
    }

    /** 应用“只改今天”，已调整的任务移出队列。 */
    private fun flex(task: Task, changed: List<Task>) {
        val app = application as KantodoApp
        if (changed.isNotEmpty()) {
            app.scope.launch {
                app.tasks.saveAll(changed)
                changed.forEach { app.notifier.dismissTask(it.id) }
            }
            Toast.makeText(applicationContext, flexText(task, changed), Toast.LENGTH_SHORT).show()
        }
        queue.removeAll { e -> e.id == task.id || changed.any { it.id == e.id } }
    }

    /** 打开应用继续：开始专注或自选时间。 */
    private fun open(id: String, action: String) {
        val open = Intent(this, MainActivity::class.java).setAction(action).setData(Reminders.taskUri(id)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val app = application as KantodoApp
        val go = {
            // 自选时间可能取消，先保留通知
            if (action == MainActivity.FOCUS) app.notifier.dismissTask(id)
            startActivity(open)
            finish()
        }
        val keyguard = getSystemService(KeyguardManager::class.java)
        if (!keyguard.isKeyguardLocked) return go()
        // 锁屏状态先解锁
        keyguard.requestDismissKeyguard(this, object : KeyguardManager.KeyguardDismissCallback() {
            override fun onDismissSucceeded() = go()
        })
    }

    companion object {
        /** 已确认显示的提醒。未显示时发送方改发通知。 */
        private val seen: MutableSet<String> = ConcurrentHashMap.newKeySet()

        @Volatile var up = false
            private set

        private const val QUEUE = "queue"

        fun intent(context: Context, id: String, kind: AlertKind, start: LocalDateTime?): Intent =
            Intent(context, AlertActivity::class.java).setData(Reminders.taskUri(id))
                .putExtra(AlarmReceiver.KIND, kind.ordinal)
                .putExtra(AlarmReceiver.START, start?.toString())

        /** 直接启动弹窗。后台启动被拦截时没有回调，因此等待焦点确认；熄屏时需要先亮屏，等待更久。 */
        suspend fun show(context: Context, id: String, kind: AlertKind, start: LocalDateTime?): Boolean {
            seen -= id
            try {
                context.startActivity(intent(context, id, kind, start).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: RuntimeException) {
                return false
            }
            repeat(25) {
                if (id in seen) return true
                delay(100)
            }
            return id in seen
        }
    }
}

/** [behind] 是后续任务数，null 表示该任务不能调整，隐藏“只改今天”。 */
@Composable
private fun Card(
    task: Task,
    kind: AlertKind,
    start: LocalDateTime?,
    now: LocalDateTime,
    behind: Int?,
    onFocus: () -> Unit,
    onDone: () -> Unit,
    onLater: () -> Unit,
    onFlex: (LocalTime, Boolean) -> Unit,
    onPick: () -> Unit,
    onClose: () -> Unit,
) {
    val pop = remember(task.id) { Animatable(0f) }
    LaunchedEffect(task.id) { pop.animateTo(1f, spring(dampingRatio = .78f, stiffness = 420f)) }
    val late = remember(task.id, kind) { start?.let { Duration.between(it, LocalDateTime.now()).toMinutes() }?.takeIf { it > 0 } }
    val head = when {
        kind == AlertKind.NUDGE && late != null -> str(R.string.minutes_late, late)
        kind == AlertKind.NUDGE -> str(R.string.not_started)
        else -> str(R.string.its_time)
    }
    var flexing by remember(task.id) { mutableStateOf(false) }
    AnimatedContent(
        flexing && behind != null,
        Modifier
            .widthIn(max = 420.dp).fillMaxWidth()
            .graphicsLayer {
                val v = pop.value
                alpha = v.coerceIn(0f, 1f)
                scaleX = .92f + .08f * v
                scaleY = .92f + .08f * v
            }
            .background(Palette.Card, RoundedCornerShape(36.dp))
            .padding(start = 24.dp, end = 24.dp, top = 28.dp, bottom = 14.dp)
            .semantics { liveRegion = LiveRegionMode.Assertive },
        transitionSpec = { fadeIn(tween(220, 80)) togetherWith fadeOut(tween(100)) using SizeTransform(clip = false) { _, _ -> spring(.9f, 420f) } },
        label = "face",
    ) { flex ->
        if (flex) Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(str(R.string.flex_title), 15.sp, Modifier.weight(1f), Palette.Accent, FontWeight.SemiBold, maxLines = 1)
                task.time?.let { Text(str(R.string.was_planned, clockText(task.usual?.time ?: it)), 15.sp, color = Palette.InkMuted, weight = FontWeight.Medium) }
            }
            Spacer(Modifier.height(10.dp))
            Text(task.title, 22.sp, color = Palette.Ink, weight = FontWeight.SemiBold, line = 1.24.em, maxLines = 2)
            Spacer(Modifier.height(8.dp))
            Text(if (task.repeat != null) str(R.string.flex_ask_repeat) else str(R.string.flex_ask), 16.sp, color = Palette.InkSoft)
            Spacer(Modifier.height(22.dp))
            var withLater by remember(task.id) { mutableStateOf(false) }
            Flex.LATER.chunked(2).forEach { pair ->
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    pair.forEach { m ->
                        val to = Flex.later(task, now, m)
                        SoftButton(clockText(to), Modifier.weight(1f)) { onFlex(to, withLater) }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            behind?.takeIf { it > 0 }?.let { n -> SwitchRow(qty(R.plurals.flex_shift_later, n), "", withLater) { withLater = it } }
            Row(Modifier.fillMaxWidth()) {
                Box(Modifier.weight(1f).press(onClick = onPick).heightIn(min = 48.dp), Alignment.Center) {
                    Text(str(R.string.flex_pick), 15.sp, color = Palette.InkMuted, weight = FontWeight.Medium, align = TextAlign.Center)
                }
                Box(Modifier.weight(1f).press { flexing = false }.heightIn(min = 48.dp), Alignment.Center) {
                    Text(str(R.string.back), 15.sp, color = Palette.InkMuted, weight = FontWeight.Medium, align = TextAlign.Center)
                }
            }
        } else Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(head, 15.sp, Modifier.weight(1f), Palette.Accent, FontWeight.SemiBold, maxLines = 1)
                task.time?.let { Text(clockText(it), 15.sp, color = Palette.InkMuted, weight = FontWeight.Medium) }
            }
            Spacer(Modifier.height(10.dp))
            Text(task.title, 26.sp, color = Palette.Ink, weight = FontWeight.SemiBold, line = 1.24.em, maxLines = 3)
            Spacer(Modifier.height(8.dp))
            Text(if (task.firstStep.isEmpty()) str(R.string.two_minutes) else str(R.string.first_step_is, task.firstStep), 16.sp, color = Palette.InkSoft, maxLines = 3)
            Spacer(Modifier.height(26.dp))
            PrimaryButton(str(R.string.start_focus), Modifier.fillMaxWidth(), onClick = onFocus)
            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                SoftButton(if (task.lasting) str(R.string.check_in) else str(R.string.mark_done), Modifier.weight(1f), onClick = onDone)
                SoftButton(str(R.string.in_minutes, AlarmReceiver.SNOOZE_MIN), Modifier.weight(1f), onClick = onLater)
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth()) {
                if (behind != null) Box(Modifier.weight(1f).press { flexing = true }.heightIn(min = 48.dp), Alignment.Center) {
                    Text(str(R.string.flex_title), 15.sp, color = Palette.InkMuted, weight = FontWeight.Medium, align = TextAlign.Center)
                }
                Box(Modifier.weight(1f).press(onClick = onClose).heightIn(min = 48.dp), Alignment.Center) {
                    Text(str(R.string.got_it), 15.sp, color = Palette.InkMuted, weight = FontWeight.Medium, align = TextAlign.Center)
                }
            }
        }
    }
}

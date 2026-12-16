package moe.ouom.kantodo.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.LocalDate
import java.time.ZoneId
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext
import moe.ouom.kantodo.AppModel
import moe.ouom.kantodo.ExportFormat
import moe.ouom.kantodo.R
import moe.ouom.kantodo.Toast
import moe.ouom.kantodo.core.Attendance
import moe.ouom.kantodo.core.Draft
import moe.ouom.kantodo.core.Flex
import moe.ouom.kantodo.core.ImportPreview
import moe.ouom.kantodo.core.LockKind
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.core.Pick
import moe.ouom.kantodo.core.Planner
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Usage
import moe.ouom.kantodo.core.UseShare
import moe.ouom.kantodo.text.dayInside
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.add.TaskSheet
import moe.ouom.kantodo.ui.focus.FocusScreen
import moe.ouom.kantodo.ui.glass.Backdrop
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.backdropSource
import moe.ouom.kantodo.ui.glass.glass
import moe.ouom.kantodo.ui.glass.rememberBackdrop
import moe.ouom.kantodo.ui.manage.DateSheet
import moe.ouom.kantodo.ui.manage.ImportSheet
import moe.ouom.kantodo.ui.manage.ManageScreen
import moe.ouom.kantodo.ui.manage.MenuSheet
import moe.ouom.kantodo.ui.manage.MoreSheet
import moe.ouom.kantodo.ui.manage.PickSheet
import moe.ouom.kantodo.ui.plan.PlanScreen
import moe.ouom.kantodo.ui.sleep.GuardSetup
import moe.ouom.kantodo.ui.sleep.HoldSheet
import moe.ouom.kantodo.ui.sleep.SetupSheet
import moe.ouom.kantodo.ui.sleep.SleepScreen
import moe.ouom.kantodo.ui.sleep.nightProgress
import moe.ouom.kantodo.ui.stats.Metric
import moe.ouom.kantodo.ui.stats.SleepActions
import moe.ouom.kantodo.ui.stats.StatsScreen
import moe.ouom.kantodo.ui.stats.StatsSheet
import moe.ouom.kantodo.ui.stats.StatsSheetView
import moe.ouom.kantodo.ui.stats.StatsState
import moe.ouom.kantodo.ui.stats.UseActions
import moe.ouom.kantodo.ui.today.FlexSheet
import moe.ouom.kantodo.ui.today.TodayScreen

private sealed interface Sheet {
    data class Edit(val draft: Draft) : Sheet
    data class Menu(val task: Task) : Sheet
    data class Adjust(val task: Task) : Sheet
    data class Move(val tasks: List<Task>) : Sheet
    data class Import(val preview: ImportPreview) : Sheet
    data object Pick : Sheet
    data object More : Sheet
    data object Hold : Sheet
    data object Setup : Sheet
    data class Review(val kind: StatsSheet) : Sheet
}

/** 需要 Activity 处理的系统交互。 */
interface Platform {
    fun askNotifications()
    fun pickFile()
    fun paste()
    fun share(format: ExportFormat)
    fun saveFile(format: ExportFormat)
    fun shareStats()

    fun usageAccess()

    /** 强提醒所需的两项权限状态。 */
    val canPop: Boolean
    val canWake: Boolean

    fun allowPop()
    fun allowWake()

    /** 免 root 守护的授权状态和入口。 */
    val setup: GuardSetup
    fun allowService()
    fun allowMode()
    fun allowIdle()
    fun appInfo()
    fun copyGrant()

    /** 状态栏使用浅色文字。 */
    fun darkBars(on: Boolean)
}

val NAV_HEIGHT = 64.dp

/** 底部导航的总高度，列表据此留白。 */
@Composable
fun navSpace() = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + NAV_HEIGHT + 28.dp

@Composable
fun Root(model: AppModel, tabs: TabState, notifications: Boolean, platform: Platform) {
    val guard by model.guard.collectAsStateWithLifecycle()
    // 睡眠时段内应用只显示夜间页面
    AnimatedContent(
        guard.locked && guard.kind == LockKind.SLEEP,
        transitionSpec = { fadeIn(tween(1000)) togetherWith ExitTransition.KeepUntilTransitionsFinished },
        label = "night",
    ) { night ->
        if (night) {
            val tasks by model.tasks.collectAsStateWithLifecycle()
            LaunchedEffect(Unit) { platform.darkBars(true) }
            val busy by model.guardBusy.collectAsStateWithLifecycle()
            NightScreen(guard, tasks.orEmpty(), rememberNow(), busy = busy, onSkip = model::skipTonight)
        } else Main(model, tabs, notifications, platform)
    }
}

@Composable
private fun Main(model: AppModel, tabs: TabState, notifications: Boolean, platform: Platform) {
    val tasks by model.tasks.collectAsStateWithLifecycle()
    val guard by model.guard.collectAsStateWithLifecycle()
    val busy by model.guardBusy.collectAsStateWithLifecycle()
    val sleepWish by model.sleepWish.collectAsStateWithLifecycle()
    val focus by model.focus.collectAsStateWithLifecycle()
    val trees by model.trees.collectAsStateWithLifecycle()
    val settings by model.settings.collectAsStateWithLifecycle()
    val marks by model.marks.collectAsStateWithLifecycle()
    val nights by model.nights.collectAsStateWithLifecycle()
    val slept by model.slept.collectAsStateWithLifecycle()
    val naps by model.naps.collectAsStateWithLifecycle()
    val used by model.used.collectAsStateWithLifecycle()
    val sleepAllowed by model.sleepAllowed.collectAsStateWithLifecycle()
    val toast by model.toast.collectAsStateWithLifecycle()
    val now = rememberNow()
    val today = now.toLocalDate()
    val page = rememberBackdrop()
    val scene = rememberBackdrop()
    val screen = rememberBackdrop()
    val world = remember { WorldState() }
    val manage = remember { PushState() }
    val review = remember { PushState() }
    val stats = remember { StatsState() }
    var sheet by remember { mutableStateOf<Sheet?>(null) }
    var managing by remember { mutableStateOf(false) }
    var picked by remember { mutableStateOf<Pick<String?>?>(null) }
    val all = tasks.orEmpty()
    val sleep = remember(sleepAllowed, settings.track, guard.sense, guard.rootless) {
        SleepActions(
            sleepAllowed && settings.track, model::appLabel,
            onTrack = { model.trackSleep(platform::usageAccess) },
            onStop = model::untrackSleep,
            onEdit = model::editSleep, onSkip = model::skipSleep, onReset = model::resetSleep, onNap = model::markNap,
            onBed = { stats.sheet = null; model.reviewing = false; tabs.go(Tab.SLEEP) },
            sense = guard.sense.takeIf { guard.rootless == null },
        )
    }

    val use = remember(sleepAllowed) { UseActions(sleepAllowed, model::appLabel, model::appIcon, model::appKind) { model.allowUsage(platform::usageAccess) } }
    val limit = settings.useLimit
    val kinds = settings.kinds
    val play by produceState<UseShare?>(null, used, today, limit, kinds) {
        value = withContext(Dispatchers.Default) { used.find { it.day == today }?.let { Usage.share(it.apps, model::appKind) }?.takeIf { Usage.over(it, limit) } }
    }
    val jumps = model.useJumps
    val jumped = remember { intArrayOf(jumps) }
    LaunchedEffect(jumps) {
        if (jumps == jumped[0]) return@LaunchedEffect
        jumped[0] = jumps
        stats.useToday(today)
    }

    val dark by remember {
        derivedStateOf { if (review.value > .5f) stats.dark else if (manage.value > .5f) false else tabs.pos > 2.55f }
    }
    LaunchedEffect(dark) { platform.darkBars(dark) }

    LaunchedEffect(today) { model.rollForward() }
    LaunchedEffect(model.importing) { model.importing?.let { sheet = Sheet.Import(it) } }
    val run = animateFloatAsState(if (focus != null) 1f else 0f, spring(.94f, 70f), label = "run")
    LaunchedEffect(Unit) { world.running = { run.value } }
    world.day = guard.rule.orDefault().dayProgress(now)
    world.night = nightProgress(guard.rule.orDefault(), now)

    /** 关闭弹层，有未保存的改动时提供恢复入口。 */
    fun dismiss() {
        val s = sheet
        if (s == null) stats.sheet = null
        val base = (s as? Sheet.Edit)?.draft?.base
        if (base != null) {
            val d = model.unsaved
            // 比较前先归一化，导入的标题整理后会变化，不算改动
            if (d?.base?.id == base.id && d.resolve(now, settings.sleep) != Draft.of(base, now).resolve(now, settings.sleep)) model.show(Toast(str(R.string.unsaved_changes), str(R.string.keep_editing)) { sheet = Sheet.Edit(d) })
            model.unsaved = null
        }
        if (s is Sheet.Import) model.importing = null
        sheet = null
    }
    // 从通知进入时先收起弹层和“全部任务”
    val resets = model.resets
    val seen = remember { intArrayOf(resets) }
    LaunchedEffect(resets) {
        if (resets == seen[0]) return@LaunchedEffect
        seen[0] = resets
        dismiss()
        stats.sheet = null
        managing = false
    }
    // 从提醒弹窗进入，打开对应任务的“只改今天”
    val adjusting = model.adjusting
    LaunchedEffect(adjusting, tasks) {
        val list = tasks ?: return@LaunchedEffect
        val id = adjusting ?: return@LaunchedEffect
        model.adjusting = null
        val t = list.find { it.id == id }?.takeIf { Flex.allowed(it, today) } ?: return@LaunchedEffect
        stats.sheet = null
        managing = false
        model.reviewing = false
        tabs.go(Tab.TODAY)
        sheet = Sheet.Adjust(t)
    }
    fun add(date: LocalDate? = null) {
        val kept = model.unsaved?.takeIf { it.base == null && !it.blank }
        sheet = Sheet.Edit((kept ?: Draft()).let { if (date == null) it else it.copy(date = Pick(date)) })
    }
    fun focusOn(task: Task?) {
        model.startFocus(task)
        sheet = null
        managing = false
        model.reviewing = false
        tabs.go(Tab.FOCUS)
    }
    // 预告的后几次点击后打开任务本身
    fun real(t: Task) = all.find { it.id == t.id } ?: t
    val actions = TaskActions(model::toggle, { sheet = Sheet.Edit(Draft.of(real(it), now)) }, { sheet = Sheet.Menu(real(it)) })
    val week = remember(tasks, marks, today) { Stats.report(Attendance.entries(all, marks, today, ZoneId.systemDefault()), emptyList(), emptyList(), Period.last(7, today), ZoneId.systemDefault()) }
    val queue = remember(tasks, today) { Planner.queue(Planner.today(all, today, ZoneId.systemDefault())) }
    val current = focus
    val focusTask = if (current != null) all.find { it.id == current.taskId }
    else picked.let { p -> if (p == null) queue.firstOrNull() else p.value?.let { id -> all.find { it.id == id && !it.done } } }

    BackHandler(tabs.tab != Tab.TODAY && sheet == null && !managing && !model.reviewing) { tabs.go(Tab.TODAY) }

    Box(Modifier.fillMaxSize().background(Palette.Paper)) {
        Box(Modifier.fillMaxSize().backdropSource(screen)) {
            Box(Modifier.fillMaxSize().under { maxOf(manage.value, review.value) }) {
                Box(Modifier.fillMaxSize().backdropSource(page)) {
                    World(world, { tabs.pos }, Modifier.fillMaxSize().backdropSource(scene))
                    Paper(world, { tabs.pos }, { tabs.sunk }, Modifier.fillMaxSize())
                    Pages(tabs, Modifier.fillMaxSize()) { t ->
                        when (t) {
                            Tab.TODAY -> TodayScreen(
                                tasks, guard.rule, now, world, scene, actions,
                                muted = !notifications && all.any { !it.done && it.date != null },
                                onUnmute = platform::askNotifications,
                                onSleep = { tabs.go(Tab.SLEEP) },
                                onAll = { managing = true },
                                week = week,
                                play = play,
                                onUse = {
                                    stats.useToday(today)
                                    model.reviewing = true
                                },
                                onStats = { model.reviewing = true },
                                onMore = { sheet = Sheet.More },
                                onMoveOverdue = { model.move(it, today, dayInside(today, today)) },
                            )
                            Tab.PLAN -> PlanScreen(all, guard.rule, now, world, scene, actions, ::add)
                            Tab.FOCUS -> FocusScreen(
                                focus, focusTask, queue.isNotEmpty(), trees, settings, today, world, scene, model,
                                front = tabs.tab == Tab.FOCUS,
                                onPickTask = { sheet = Sheet.Pick },
                                onLeave = { tabs.go(Tab.TODAY) },
                            )
                            Tab.SLEEP -> SleepScreen(
                                guard = guard,
                                busy = busy && sheet != Sheet.Hold,
                                now = now,
                                world = world,
                                scene = scene,
                                onSave = model::setSleep,
                                wish = sleepWish,
                                onSwitch = model::switchSleep,
                                onHold = { sheet = Sheet.Hold },
                                onSetup = { sheet = Sheet.Setup },
                                onRootless = model::goRootless,
                                slept = slept,
                                naps = naps,
                                settings = settings,
                                sleep = sleep,
                                alarm = remember(now.hour, now.minute / 10, sleep.tracking) { if (sleep.tracking) model.nextAlarm() else null },
                                onReport = { stats.switch(Metric.NIGHT); model.reviewing = true },
                            )
                        }
                    }
                }
                NavBar(
                    tabs, page, focusing = focus != null, onAdd = ::add,
                    modifier = Modifier.align(Alignment.BottomCenter).graphicsLayer {
                        val hide = run.value * tabs.near(Tab.FOCUS).let { it * it }
                        translationY = hide * 130.dp.toPx()
                        alpha = 1f - hide * .6f
                    },
                )
            }
            Push(managing, manage, onBack = { managing = false }, Modifier.under { review.value }) {
                ManageScreen(
                    all, today, actions,
                    onBack = { managing = false },
                    onComplete = model::complete,
                    onMove = { sheet = Sheet.Move(it) },
                    onDelete = model::delete,
                )
            }
            Push(model.reviewing, review, onBack = { model.reviewing = false }) {
                StatsScreen(
                    stats, all, marks, trees, nights, slept, naps, used, settings, today, sleep, use,
                    onBack = { model.reviewing = false },
                    onExcuse = model::excuse,
                    onOpen = { sheet = Sheet.Menu(real(it)) },
                    onEdit = { sheet = Sheet.Edit(Draft.of(real(it), now)) },
                )
            }
        }
        val top = sheet ?: stats.sheet?.let(Sheet::Review)
        SheetHost(top, screen, onDismiss = ::dismiss) { s ->
            when (s) {
                is Sheet.Edit -> TaskSheet(
                    start = s.draft,
                    tasks = all,
                    now = now,
                    settings = settings,
                    onDraft = { model.unsaved = it },
                    onSave = { draft, another ->
                        val task = draft.resolve(now, settings.sleep)
                        model.save(draft, now)
                        if (another) model.show(Toast(str(R.string.toast_added, task.title))) else sheet = null
                        if (task.date != null && !notifications) platform.askNotifications()
                    },
                    onSplit = {
                        model.unsaved = null
                        sheet = null
                        model.readImport(it)
                    },
                    onDelete = {
                        model.unsaved = null
                        s.draft.base?.let { model.delete(listOf(it)) }
                        sheet = null
                    },
                )
                is Sheet.Menu -> {
                    val t = s.task
                    val day = t.date ?: today
                    fun then(block: () -> Unit) = {
                        sheet = null
                        block()
                    }
                    MenuSheet(
                        t, today, Planner.canAddMust(all, day, t.id),
                        onFocus = { focusOn(t) },
                        onToggle = then { model.toggle(t) },
                        onMust = then { model.put(t.copy(must = !t.must, date = t.date?.takeIf { it >= today } ?: today), if (t.must) str(R.string.not_must) else str(R.string.now_must), t) },
                        onMove = { d -> then { model.move(listOf(t), d, dayInside(d, today)) }() },
                        onDate = { sheet = Sheet.Move(listOf(t)) },
                        onFlex = if (Flex.allowed(t, today)) ({ sheet = Sheet.Adjust(t) }) else null,
                        onSkip = then { model.skip(t) },
                        onEdit = { sheet = Sheet.Edit(Draft.of(t, now)) },
                        onDelete = then { model.delete(listOf(t)) },
                    )
                }
                is Sheet.Adjust -> FlexSheet(s.task, all, now, settings.sleep) { changed, message ->
                    sheet = null
                    model.flex(changed, changed.mapNotNull { c -> all.find { it.id == c.id } }, message)
                }
                is Sheet.Move -> DateSheet(
                    if (s.tasks.size == 1) str(R.string.move_where) else qty(R.plurals.move_many_where, s.tasks.size), s.tasks.singleOrNull()?.date, today,
                    busy = { d -> all.count { !it.done && it.date == d } },
                ) { d ->
                    sheet = null
                    if (d != null) model.move(s.tasks, d, dayInside(d, today)) else model.undate(s.tasks)
                }
                is Sheet.Import -> ImportSheet(s.preview, today) {
                    sheet = null
                    model.confirmImport(it)
                }
                Sheet.Pick -> PickSheet(queue, focusTask?.id, today) {
                    sheet = null
                    if (focus != null) model.switchFocus(it) else picked = Pick(it?.id)
                }
                Sheet.More -> MoreSheet(
                    settings, all.count { !it.done },
                    onFile = {
                        sheet = null
                        platform.pickFile()
                    },
                    onPaste = {
                        sheet = null
                        platform.paste()
                    },
                    onShare = platform::share,
                    onSave = platform::saveFile,
                    canPop = platform.canPop,
                    canWake = platform.canWake,
                    onPop = platform::allowPop,
                    onWake = platform::allowWake,
                    onChange = model::change,
                )
                Sheet.Hold -> {
                    // 等锁定界面出现后再收起
                    LaunchedEffect(guard.holding) { if (guard.holding) sheet = null }
                    HoldSheet(now, busy, guard.rootless != null, onStart = model::hold)
                }
                Sheet.Setup -> SetupSheet(
                    platform.setup, !guard.locked,
                    onService = platform::allowService,
                    onAppInfo = platform::appInfo,
                    onMode = platform::allowMode,
                    onIdle = platform::allowIdle,
                    onCopy = platform::copyGrant,
                    onTry = model::previewGray,
                )
                is Sheet.Review -> StatsSheetView(s.kind, stats, all, marks, nights, slept, naps, settings, today, sleep, use, model::change, platform::shareStats)
            }
        }
        val over = managing || model.reviewing
        val onFocus = tabs.tab == Tab.FOCUS && !over
        Appear(
            toast != null,
            // 专注页底部是按钮，提示改放在上方
            Modifier.align(if (top != null || onFocus) Alignment.TopCenter else Alignment.BottomCenter).padding(
                bottom = navSpace() + 4.dp,
                top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + if (top != null || !onFocus) 10.dp else if (focus == null) 112.dp else 204.dp,
            ),
            enter = fadeIn(tween(160)) + slideInVertically(spring(.7f, 420f)) { it * 2 / 3 } + scaleIn(spring(.7f, 420f), .9f),
            exit = fadeOut(tween(180)) + slideOutVertically(tween(220)) { it / 3 } + scaleOut(tween(220), .95f),
        ) {
            val shown = rememberLast(toast)
            if (shown != null) ToastView(shown, screen, tabs.tab == Tab.SLEEP && top == null && !over, model::dismissToast)
        }
    }
}

/** 底部导航，支持点击和拖动切页。 */
@Composable
private fun NavBar(tabs: TabState, backdrop: Backdrop, focusing: Boolean, onAdd: () -> Unit, modifier: Modifier) {
    // 颜色分档变化，减少重组
    val dark by remember { derivedStateOf { (((tabs.sunk - .55f) / .42f).coerceIn(0f, 1f) * 14).roundToInt() / 14f } }
    val style = GlassStyle.lerp(GlassStyle.Paper, GlassStyle.Night, dark)
    val ink = lerp(Palette.Ink, Palette.OnNight, dark)
    val glass = LocalGlassEnabled.current
    val haptic = LocalHapticFeedback.current
    val lift by animateFloatAsState(if (tabs.dragging) 1f else 0f, spring(.6f, 420f), label = "lift")
    LaunchedEffect(tabs) {
        snapshotFlow { tabs.tab }.distinctUntilChanged().drop(1).collect { if (tabs.dragging) haptic.performHapticFeedback(HapticFeedbackType.SegmentTick) }
    }
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
        Row(
            Modifier
                .widthIn(max = 460.dp)
                .padding(horizontal = 20.dp)
                .padding(bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .height(NAV_HEIGHT)
                    .graphicsLayer {
                        scaleX = 1f + .025f * lift
                        scaleY = 1f + .025f * lift
                    }
                    .glass(backdrop, 32.dp, style, glass)
                    .pointerInput(tabs) {
                        val last = Tab.entries.size
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            val cell = size.width.toFloat() / last
                            fun place(x: Float) = x / cell - .5f
                            var dragging = false
                            // 保持手指与选中块的相对位置
                            var grip = 0f
                            fun begin(x: Float) {
                                dragging = true
                                grip = (tabs.pos - place(x)).takeIf { abs(it) < .5f } ?: 0f
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                tabs.drag(place(x) + grip)
                            }
                            // 长按 0.3 秒也开始拖动，从按下时计时
                            val hold = down.uptimeMillis + 300
                            var at = down.uptimeMillis
                            while (true) {
                                val event = if (dragging) awaitPointerEvent() else withTimeoutOrNull((hold - at).coerceAtLeast(1)) { awaitPointerEvent() }
                                if (event == null) {
                                    begin(down.position.x)
                                    continue
                                }
                                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                                at = change.uptimeMillis
                                if (!change.pressed) {
                                    if (dragging) tabs.release()
                                    else if (change.position.x in 0f..size.width.toFloat() && change.position.y in 0f..size.height.toFloat()) {
                                        tabs.go(Tab.entries[(change.position.x / cell).toInt().coerceIn(0, last - 1)])
                                    }
                                    change.consume()
                                    break
                                }
                                if (!dragging && abs(change.position.x - down.position.x) > viewConfiguration.touchSlop) begin(change.position.x)
                                else if (dragging) tabs.drag(place(change.position.x) + grip)
                                if (dragging) change.consume()
                            }
                            if (tabs.dragging) tabs.release()
                        }
                    }
                    .padding(5.dp)
                    .drawBehind {
                        val cell = size.width / Tab.entries.size
                        // 按速度拉伸
                        val stretch = (abs(tabs.speed) * .045f).coerceAtMost(.42f)
                        val w = cell * (1 + stretch + .10f * lift)
                        val h = size.height * (1 - stretch * .18f + .06f * lift)
                        val x = (cell * (tabs.pos + .5f) - w / 2).coerceIn(-cell * .12f, size.width - w + cell * .12f)
                        drawRoundRect(ink.copy(alpha = lerp(.10f, .17f, dark)), Offset(x, (size.height - h) / 2), Size(w, h), CornerRadius(h / 2))
                        if (lift > 0f) drawRoundRect(Color.White.copy(alpha = .34f * lift * (1 - dark * .6f)), Offset(x, (size.height - h) / 2), Size(w, h), CornerRadius(h / 2), style = androidx.compose.ui.graphics.drawscope.Stroke(1.2.dp.toPx()))
                    },
            ) {
                Tab.entries.forEach { t ->
                    Column(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .semantics(mergeDescendants = true) {
                                role = Role.Tab
                                selected = t == tabs.tab
                                onClick {
                                    tabs.go(t)
                                    true
                                }
                            }
                            .graphicsLayer {
                                val s = 1f + .08f * tabs.near(t)
                                scaleX = s
                                scaleY = s
                            },
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        // 专注进行中图标变为朱红
                        IconView(t.icon, if (t == Tab.FOCUS && focusing) lerp(Palette.Accent, Palette.AccentOnDark, dark) else ink)
                        Text(t.label, 11.sp, color = ink, weight = if (t == tabs.tab) FontWeight.SemiBold else FontWeight.Medium)
                    }
                }
            }
            Box(
                Modifier
                    .press(depth = .9f, onClick = onAdd)
                    .semantics { contentDescription = str(R.string.add_task) }
                    .size(NAV_HEIGHT)
                    .glass(backdrop, 32.dp, style, glass),
                contentAlignment = Alignment.Center,
            ) {
                IconView(Icon.Add, lerp(Palette.Accent, Palette.AccentOnDark, dark), size = 27.dp)
            }
        }
    }
}

@Composable
private fun ToastView(toast: Toast, backdrop: Backdrop, dark: Boolean, onDismiss: () -> Unit) {
    val ink = if (dark) Palette.OnNight else Palette.Ink
    Box(
        Modifier
            .padding(horizontal = 20.dp)
            .widthIn(max = 420.dp)
            .height(50.dp)
            .glass(backdrop, 25.dp, if (dark) GlassStyle.Night else GlassStyle.Bright, LocalGlassEnabled.current),
    ) {
        // 连续提示时只替换文字
        Swap(toast, align = Alignment.CenterStart) { t ->
            Row(Modifier.height(50.dp).padding(start = 20.dp, end = if (t.action == null) 20.dp else 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(t.text, 15.sp, Modifier.weight(1f, fill = false), color = ink, maxLines = 1)
                val action = t.action
                if (action != null) Box(
                    Modifier.height(44.dp).press {
                        onDismiss()
                        action()
                    }.padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(t.label, 15.sp, color = if (dark) Palette.AccentOnDark else Palette.Accent, weight = FontWeight.SemiBold) }
            }
        }
    }
}

/** 列表底部渐隐，保证导航文字可读。 */
@Composable
fun BottomFade(modifier: Modifier = Modifier, color: Color = Palette.Paper) = Box(
    modifier.fillMaxWidth().height(navSpace() + 30.dp).background(
        Brush.verticalGradient(0f to color.copy(alpha = 0f), .5f to color.copy(alpha = .8f), .9f to color),
    ),
)

fun SleepWindow?.orDefault() = this ?: SleepWindow.DEFAULT

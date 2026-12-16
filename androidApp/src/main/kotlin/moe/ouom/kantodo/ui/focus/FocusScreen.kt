package moe.ouom.kantodo.ui.focus

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import moe.ouom.kantodo.AppModel
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Forest
import moe.ouom.kantodo.core.Species
import moe.ouom.kantodo.core.Task
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.core.clauses
import moe.ouom.kantodo.data.FocusSession
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.focus.FocusControl
import moe.ouom.kantodo.text.cap
import moe.ouom.kantodo.text.monthDay
import moe.ouom.kantodo.text.qty
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.Planted
import moe.ouom.kantodo.ui.RoundGlassButton
import moe.ouom.kantodo.ui.Swap
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.WORLD_WIDTH
import moe.ouom.kantodo.ui.WorldState
import moe.ouom.kantodo.ui.glass.Backdrop
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.glass
import moe.ouom.kantodo.ui.navSpace
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.spanText

private val Pale = Color(0xFFF2F6F8)
private val PaleSoft = Color(0xFFBAD1D3)
private const val SEED = .012f

/** 专注页。树和山由背景绘制，这里只有文字和按钮。 */
@Composable
fun FocusScreen(
    session: FocusSession?,
    task: Task?,
    canPick: Boolean,
    trees: List<Tree>,
    settings: Settings,
    today: LocalDate,
    world: WorldState,
    scene: Backdrop,
    model: AppModel,
    /** 当前页是否为专注页。 */
    front: Boolean,
    onPickTask: () -> Unit,
    onLeave: () -> Unit,
) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val timer = session?.timer
    LaunchedEffect(timer) {
        now = System.currentTimeMillis()
        while (timer != null && timer.running && !timer.finished(now)) {
            delay(timer.left(now) % 1000 + 5)
            now = System.currentTimeMillis()
        }
        if (timer?.finished(now) == true) model.focusFinished()
    }
    val species = session?.species ?: settings.species
    val art = remember(session?.id, species) { TreeArt(species, (session?.id ?: "seed").hashCode()) }
    val shake = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    var label by remember { mutableStateOf<Planted?>(null) }
    var ready by remember { mutableStateOf(false) }

    LaunchedEffect(art) { world.growing = art }
    // 树的大小平滑过渡
    val grown = animateFloatAsState(if (timer == null) SEED else Forest.size(timer.spent(now)).coerceAtLeast(SEED), spring(1f, 60f), label = "grown")
    val progress = animateFloatAsState(if (timer == null) .16f else if (session.open) (timer.spent(now) / 5_400_000f).coerceAtMost(1f) else timer.progress(now), spring(1f, 60f), label = "progress")
    LaunchedEffect(Unit) {
        world.grown = { grown.value }
        world.progress = { progress.value }
    }
    LaunchedEffect(Unit) { world.shake = { shake.value } }

    BoxWithConstraints(
        Modifier.fillMaxSize().pointerInput(Unit) {
            detectTapGestures { at ->
                val k = size.width / WORLD_WIDTH
                val h = size.height / k
                val hit = world.treeAt(at.x / k, at.y / k, h)
                val middle = kotlin.math.abs(at.x / k - 195f) < 90f && at.y / k < world.ground(195f, h, false) + 14f && at.y > size.height * .25f
                label = null
                if (hit != null && !(middle && world.running() > .5f)) {
                    label = hit
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                } else if (middle) {
                    haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    scope.launch {
                        shake.snapTo(0f)
                        shake.animateTo(1f, tween(1500, easing = LinearEasing))
                        shake.snapTo(0f)
                    }
                }
            }
        },
    ) {
        val k = maxWidth.value / WORLD_WIDTH
        val height = maxHeight.value / k
        // 计时结束时已保存记录，收工后才移入树林
        val others = remember(trees, session?.id) { trees.filter { it.id != session?.id } }
        LaunchedEffect(others, k, height, density) {
            val fresh = ready && others.lastOrNull()?.id != world.forest.firstOrNull()?.tree?.id && others.size > world.forest.size
            ready = true
            val planted = withContext(Dispatchers.Default) { world.plant(others, k * density.density, height) }
            val pop = Animatable(if (fresh) 0f else 1f)
            world.pop = { pop.value }
            world.forest = planted
            pop.animateTo(1f, spring(.62f, 120f))
        }
        val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

        Idle(
            session == null, task, canPick, trees, settings, today, scene, model, top, onPickTask,
            Modifier.graphicsLayer {
                val r = world.running()
                alpha = (1f - r * 2.4f).coerceIn(0f, 1f)
                translationY = r * 60.dp.toPx()
            },
        ) { panel -> world.lift = (620f + height - 844f - (maxHeight.value - panel) / k + 30f).coerceIn(60f, 300f) }
        if (session != null || world.running() > .01f) Running(
            session, task, now, scene, model, top, front, onPickTask, onLeave,
            Modifier.graphicsLayer {
                val r = world.running()
                alpha = ((r - .45f) / .5f).coerceIn(0f, 1f)
                translationY = (1 - r) * -26.dp.toPx()
            },
        )
        label?.let { p ->
            val at = world.topOf(p, height)
            LaunchedEffect(p) {
                delay(3500)
                label = null
            }
            TreeLabel(p.tree, Modifier.offset(((at.x * k).dp - 108.dp).coerceIn(12.dp, maxWidth - 228.dp), (at.y * k).dp - 62.dp), scene)
        }
    }
}

@Composable
private fun TreeLabel(tree: Tree, modifier: Modifier, scene: Backdrop) = Column(
    modifier.widthIn(min = 216.dp, max = 216.dp).glass(scene, 20.dp, GlassStyle.Bright, LocalGlassEnabled.current).padding(horizontal = 14.dp, vertical = 8.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
) {
    val day = with(Forest) { tree.day(ZoneId.systemDefault()) }
    Text(tree.title.ifEmpty { str(R.string.free_focus) }, 15.sp, weight = FontWeight.SemiBold, maxLines = 1)
    Text(clauses(tree.species.label.cap(), spanText(tree.minutes), monthDay(day)), 13.sp, color = Palette.InkSoft, maxLines = 1)
}

private val presets = listOf(15, 25, 45, 60, 90)

/** 任务时长不在预设档位时，替换最接近的一档。 */
private fun lengthsFor(own: Int?): List<Int> {
    if (own == null || own in presets) return presets
    val near = presets.minBy { kotlin.math.abs(it - own) }
    return presets.map { if (it == near) own else it }
}

@Composable
private fun Idle(
    active: Boolean,
    task: Task?,
    canPick: Boolean,
    trees: List<Tree>,
    settings: Settings,
    today: LocalDate,
    scene: Backdrop,
    model: AppModel,
    top: Dp,
    onPickTask: () -> Unit,
    modifier: Modifier,
    onPanel: (heightDp: Float) -> Unit,
) {
    val density = LocalDensity.current
    val zone = ZoneId.systemDefault()
    val total = trees.sumOf { it.minutes }
    val minutes = Forest.minutesOn(trees, today, zone)
    val streak = remember(trees, today) { Forest.streak(trees, today, zone) }
    val own = task?.durationMin?.coerceIn(5, 180)
    val lengths = lengthsFor(own)
    // -1 为使用任务时长，0 为不限时
    var chosen by rememberSaveable(task?.id) { mutableIntStateOf(-1) }
    var locked by remember { mutableStateOf<Species?>(null) }
    val length: Int? = if (chosen == 0) null else if (chosen > 0) chosen else own ?: FocusControl.DEFAULT_MINUTES
    val space = navSpace()

    Box(modifier.fillMaxSize()) {
        Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = top + 10.dp)) {
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.Top) {
                Text(str(R.string.tab_focus), 40.sp, Modifier.weight(1f).semantics { heading() }, weight = FontWeight.SemiBold, line = 1.2.em, spacing = (-.5).sp, maxLines = 1, fit = true)
                val strict = settings.strict
                Row(
                    Modifier.selectable(strict, null, indication = null, enabled = active, role = Role.Switch) { model.setStrict(!strict) }
                        .height(46.dp).glass(scene, 23.dp, GlassStyle.Bright, LocalGlassEnabled.current).padding(start = 14.dp, end = 16.dp),
                    Arrangement.spacedBy(7.dp), Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(9.dp).background(if (strict) Palette.Accent else Palette.Ring, CircleShape))
                    SwapText(if (strict) str(R.string.strict_on) else str(R.string.strict_off), 15.sp, weight = FontWeight.Medium, maxLines = 1, fit = true)
                }
            }
            Text(
                when {
                    trees.isEmpty() -> str(R.string.focus_intro)
                    minutes > 0 -> clauses(str(R.string.focus_today, spanText(minutes)), if (streak > 1) qty(R.plurals.days_in_a_row, streak) else null)
                    else -> qty(R.plurals.focus_none_today, trees.size)
                },
                15.sp, color = Palette.InkSoft, weight = FontWeight.Medium,
            )
        }
        Column(
            Modifier.align(Alignment.BottomCenter).widthIn(max = 460.dp).fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = space - 4.dp)
                .onSizeChanged { onPanel(it.height / density.density + space.value - 4f) },
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().press(enabled = active && canPick, depth = .98f, onClick = onPickTask).heightIn(min = 48.dp).padding(horizontal = 4.dp),
                Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    SwapText(task?.title ?: str(R.string.free_focus), 20.sp, color = Pale, weight = FontWeight.SemiBold, maxLines = 1)
                    SwapText(
                        locked?.let { str(R.string.unlock_in, spanText(it.unlockMinutes - total), it.label) } ?: task?.firstStep?.ifEmpty { null }?.let { str(R.string.first_step_is, it) } ?: str(R.string.plant_a, settings.species.label),
                        14.sp, color = PaleSoft, maxLines = 1,
                    )
                }
                if (canPick) Text(str(R.string.switch_task), 15.sp, color = Pale, weight = FontWeight.Medium)
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(7.dp)) {
                (lengths + null).forEach { m ->
                    val on = m == length
                    Box(
                        Modifier.weight(1f).height(44.dp).background(if (on) Pale else Pale.copy(alpha = .13f), CircleShape)
                            .selectable(on, null, indication = null, enabled = active, role = Role.RadioButton) { chosen = m ?: 0 }
                            .semantics { contentDescription = if (m == null) str(R.string.no_limit_full) else str(R.string.minutes, m) },
                        Alignment.Center,
                    ) { Text(if (m == null) str(R.string.no_limit) else "$m", 16.sp, color = if (on) Palette.Ink else Pale, weight = FontWeight.Medium, maxLines = 1) }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                Species.entries.forEach { s ->
                    SpeciesCell(s, s == settings.species, total >= s.unlockMinutes, active) {
                        if (total >= s.unlockMinutes) {
                            locked = null
                            model.change { it.copy(species = s) }
                        } else locked = s
                    }
                }
            }
            Box(
                Modifier.fillMaxWidth().press(enabled = active) { model.startFocus(task, length) }.height(58.dp).background(Palette.Accent, CircleShape),
                Alignment.Center,
            ) { SwapText(if (length == null) str(R.string.start_open) else str(R.string.start_minutes, length), 18.sp, color = Color.White, weight = FontWeight.SemiBold, align = Alignment.Center) }
        }
    }
}

@Composable
private fun RowScope.SpeciesCell(s: Species, on: Boolean, open: Boolean, active: Boolean, onClick: () -> Unit) {
    val art = remember(s) { TreeArt(s, 7) }
    Column(
        Modifier.weight(1f).height(64.dp).background(if (on) Pale.copy(alpha = .24f) else Pale.copy(alpha = .08f), RoundedCornerShape(20.dp))
            .selectable(on, null, indication = null, enabled = active, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = if (open) s.label else str(R.string.still_locked, s.label) }.padding(top = 5.dp),
        Arrangement.spacedBy(1.dp), Alignment.CenterHorizontally,
    ) {
        Canvas(Modifier.size(50.dp, 36.dp).graphicsLayer { alpha = if (open) 1f else .34f }) {
            with(art) { draw(Offset(size.width / 2, size.height), size.height * .94f, .62f) }
        }
        if (open) Text(s.label.cap(), 12.sp, color = Pale, weight = FontWeight.Medium, maxLines = 1, fit = true) else IconView(Icon.Lock, PaleSoft, size = 14.dp)
    }
}

@Composable
private fun Running(
    current: FocusSession?,
    task: Task?,
    now: Long,
    scene: Backdrop,
    model: AppModel,
    top: Dp,
    front: Boolean,
    onPickTask: () -> Unit,
    onLeave: () -> Unit,
    modifier: Modifier,
) {
    // 退场动画期间保留上一轮的内容
    var last by remember { mutableStateOf(current) }
    if (current != null && current != last) last = current
    val session = current ?: last ?: return
    val active = current != null && front
    val timer = session.timer
    val finished = timer.finished(now)
    val spent = timer.spent(now)
    var asking by remember(session.id) { mutableStateOf(false) }

    Column(modifier.fillMaxSize().padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(top = top + 8.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            RoundGlassButton(Icon.Down, str(R.string.look_around), scene, GlassStyle.Mist) { if (active) onLeave() }
            if (!finished) Row(Modifier.height(46.dp).glass(scene, 23.dp, GlassStyle.Mist, LocalGlassEnabled.current), verticalAlignment = Alignment.CenterVertically) {
                TopAction(str(R.string.switch_task), active, onPickTask)
                if (!session.open) TopAction(str(R.string.add_five), active) { model.extendFocus(5) }
            }
        }
        Text(session.title.ifEmpty { str(R.string.free_focus) }, 20.sp, Modifier.padding(top = 20.dp, start = 8.dp, end = 8.dp), weight = FontWeight.SemiBold, align = TextAlign.Center, maxLines = 2)
        // 倒计时向上取整
        val sec = if (session.open || finished) (spent / 1000).toInt() else ((timer.left(now) + 999) / 1000).toInt()
        val clock = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%02d:%02d".format(sec / 60, sec % 60)
        Text(
            clock, if (sec >= 3600) 74.sp else 96.sp,
            Modifier.semantics { contentDescription = str(R.string.minutes_seconds, sec / 60, sec % 60).let { if (session.open || finished) str(R.string.focused_for, it) else str(R.string.time_left, it) } },
            weight = FontWeight.ExtraLight, line = 1.1.em, spacing = (-4).sp, maxLines = 1,
        )
        if (!timer.running && !finished) Text(str(R.string.tree_is_paused), 15.sp, color = Palette.InkSoft, weight = FontWeight.Medium)
        Box(Modifier.weight(1f))
        val step = when {
            asking -> if (spent < Forest.MIN_MINUTES * 60_000L) str(R.string.end_too_early, Forest.MIN_MINUTES) else str(R.string.end_size)
            finished && task != null -> str(R.string.ask_finished, task.title)
            finished -> str(R.string.stretch)
            task?.firstStep?.isNotEmpty() == true -> str(R.string.first_step_is, task.firstStep)
            session.strict -> str(R.string.screen_off_ok)
            else -> str(R.string.two_minutes_short)
        }
        SwapText(
            if (finished) str(R.string.grew_a, session.species.label) else if (asking) str(R.string.ask_end) else if (spent < 60_000) str(R.string.just_planted, session.species.label) else str(R.string.growing_for, session.species.label, spanText((spent / 60_000).toInt())),
            14.sp, color = PaleSoft, align = Alignment.Center,
        )
        Swap(step, Modifier.padding(top = 2.dp, bottom = 26.dp), Alignment.TopCenter) {
            Text(it, 18.sp, color = Pale, weight = FontWeight.Medium, align = TextAlign.Center, maxLines = 2)
        }
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Row(Modifier.widthIn(max = 440.dp).fillMaxWidth().padding(bottom = bottom + 14.dp), Arrangement.spacedBy(12.dp)) {
            when {
                asking -> {
                    GlassButton(str(R.string.keep_going), null, scene, active) { asking = false }
                    Solid(str(R.string.end), active) { model.endFocus(null) }
                }
                finished -> {
                    GlassButton(str(R.string.add_fifteen), null, scene, active) { model.extendFocus(15) }
                    if (task == null) Solid(str(R.string.finish_up), active) { model.endFocus(null) }
                    else {
                        GlassButton(str(R.string.not_finished), null, scene, active) { model.endFocus(null) }
                        Solid(str(R.string.mark_done), active) { model.endFocus(task) }
                    }
                }
                else -> {
                    GlassButton(if (timer.running) str(R.string.pause) else str(R.string.resume), if (timer.running) Icon.Pause else Icon.Play, scene, active, model::toggleFocus)
                    if (task != null) {
                        GlassButton(str(R.string.end), null, scene, active) { asking = true }
                        Solid(str(R.string.mark_done), active) { model.endFocus(task) }
                    } else Solid(str(R.string.end), active) { asking = true }
                }
            }
        }
    }
}

@Composable
private fun TopAction(text: String, active: Boolean, onClick: () -> Unit) = Box(
    Modifier.press(enabled = active, onClick = onClick).height(46.dp).padding(horizontal = 15.dp),
    Alignment.Center,
) { Text(text, 15.sp, weight = FontWeight.Medium) }

@Composable
private fun RowScope.GlassButton(text: String, icon: Icon?, scene: Backdrop, active: Boolean, onClick: () -> Unit) = Row(
    Modifier.weight(1f).press(enabled = active, onClick = onClick).height(62.dp).glass(scene, 31.dp, GlassStyle.MistDark, LocalGlassEnabled.current),
    Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
    Alignment.CenterVertically,
) {
    if (icon != null) IconView(icon, Color.White, size = 20.dp)
    Text(text, 17.sp, color = Color.White, weight = FontWeight.SemiBold, maxLines = 1, fit = true)
}

@Composable
private fun RowScope.Solid(text: String, active: Boolean, onClick: () -> Unit) = Box(
    Modifier.weight(1f).press(enabled = active, onClick = onClick).height(62.dp).background(Palette.Accent, CircleShape),
    contentAlignment = Alignment.Center,
) { Text(text, 17.sp, color = Color.White, weight = FontWeight.SemiBold) }

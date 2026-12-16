package moe.ouom.kantodo.ui.sleep

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import java.time.ZoneId
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.core.GuardStatus
import moe.ouom.kantodo.core.Nap
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.SleepStats
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.minuteOfDay
import moe.ouom.kantodo.data.Settings
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.BottomFade
import moe.ouom.kantodo.ui.Icon
import moe.ouom.kantodo.ui.IconView
import moe.ouom.kantodo.ui.Knob
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.Roll
import moe.ouom.kantodo.ui.Swap
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.WorldState
import moe.ouom.kantodo.ui.clockText
import moe.ouom.kantodo.ui.glass.Backdrop
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.glass
import moe.ouom.kantodo.ui.navSpace
import moe.ouom.kantodo.ui.press
import moe.ouom.kantodo.ui.stats.SleepActions
import moe.ouom.kantodo.ui.widest

@Composable
fun SleepScreen(
    guard: GuardStatus,
    busy: Boolean,
    now: LocalDateTime,
    world: WorldState,
    scene: Backdrop,
    onSave: (SleepWindow) -> Unit,
    /** 切换“每晚执行”。[wish] 是守护进程应答前的目标状态。 */
    wish: Boolean?,
    onSwitch: (Boolean, SleepWindow) -> Unit,
    onHold: () -> Unit,
    /** 打开免 root 守护的授权引导。 */
    onSetup: () -> Unit,
    onRootless: () -> Unit,
    slept: List<SleepNight>,
    naps: List<Nap>,
    settings: Settings,
    sleep: SleepActions,
    alarm: LocalDateTime?,
    onReport: () -> Unit,
) {
    val scroll = rememberScrollState()
    val saved = guard.rule
    // 有待生效的修改时以它为起点
    val base = guard.pending?.window ?: saved ?: settings.lastSleep ?: SleepWindow.DEFAULT
    var draft by remember(base) { mutableStateOf(base) }
    val dirty = saved != null && draft != base
    val ready = guard.usable
    // 灰屏后停用要到次日早上生效
    val real = saved != null && guard.pending?.let { it.window == null } != true
    // 先更新界面，应答后以守护进程为准
    val on = wish ?: real

    LaunchedEffect(Unit) { world.sleepScroll = { scroll.value.toFloat() } }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val k = maxWidth / 390.dp  // 随屏幕宽度缩放
        Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(bottom = navSpace())) {
            Box(Modifier.fillMaxWidth().height(352.dp * k)) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 24.dp, end = 20.dp, top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + 10.dp),
                    Arrangement.SpaceBetween,
                    Alignment.CenterVertically,
                ) {
                    Text(str(R.string.tab_sleep), 40.sp, Modifier.semantics { heading() }, color = Palette.OnNight, weight = FontWeight.SemiBold, line = 1.2.em, spacing = (-.5).sp)
                    if (guard.link == GuardLink.READY) Row(
                        Modifier.press(onClick = onHold).height(46.dp).glass(scene, 23.dp, GlassStyle.Night, LocalGlassEnabled.current) { scroll.value }
                            .padding(start = 14.dp, end = 18.dp),
                        Arrangement.spacedBy(7.dp),
                        Alignment.CenterVertically,
                    ) {
                        IconView(Icon.Lock, Palette.OnNight, size = 20.dp)
                        Text(str(R.string.lock_now), 15.sp, color = Palette.OnNight, weight = FontWeight.Medium)
                    }
                }
                Column(Modifier.fillMaxWidth().offset(y = 190.dp * k), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(str(R.string.sleep_length), 15.sp, color = Color(0xFFD1D5D7))
                    val h = draft.lengthMin / 60
                    val m = draft.lengthMin % 60
                    // 数字和汉字混排时逐位滚动基线不齐，整句替换
                    Swap(if (m == 0) str(R.string.hours, h) else str(R.string.hours_minutes_big, h, m), align = Alignment.TopCenter, forward = { old, new -> new >= old }) {
                        Text(it, 46.sp, color = Color(0xFFFDF3EC), weight = FontWeight.Light, line = 1.14.em, spacing = (-1).sp, align = TextAlign.Center)
                    }
                }
                ArcEnd(Icon.Sleep, Palette.Moon, scene, { scroll.value }, Modifier.align(Alignment.TopStart).offset(49.dp * k - 27.dp, 312.dp * k - 27.dp))
                ArcEnd(Icon.Today, Palette.AccentOnDark, scene, { scroll.value }, Modifier.align(Alignment.TopStart).offset(341.dp * k - 27.dp, 312.dp * k - 27.dp))
            }
            BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp)) {
                // 名称和时间并排放不下时改成上下两行，两张卡片保持一致
                val tall = widest(listOf(str(R.string.bedtime), str(R.string.wake_up)), 15.sp, 0.dp, 400.dp) + widest(listOf("00:00"), 32.sp, 0.dp, 400.dp) + 8.dp > (maxWidth - 12.dp) / 2 - 36.dp
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp)) {
                    TimeCard(str(R.string.bedtime), draft.bed, tall, scene, { scroll.value }) { d -> draft.shiftBed(d).takeIf { it.isValid }?.let { draft = it } }
                    TimeCard(str(R.string.wake_up), draft.wake, tall, scene, { scroll.value }) { d -> draft.shiftWake(d).takeIf { it.isValid }?.let { draft = it } }
                }
            }
            if (guard.link == GuardLink.SETUP) Row(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).fillMaxWidth().press(depth = .98f, onClick = onSetup)
                    .background(Palette.NightCard, RoundedCornerShape(24.dp)).padding(start = 20.dp, end = 18.dp, top = 14.dp, bottom = 14.dp),
                Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f), Arrangement.spacedBy(2.dp)) {
                    Text(str(R.string.guard_start), 17.sp, color = Palette.AccentOnDark, weight = FontWeight.Medium)
                    Text(str(R.string.guard_start_about), 14.sp, color = Palette.OnNightMuted)
                }
                IconView(Icon.Forward, Palette.AccentOnDark, size = 14.dp)
            }
            if (ready) Row(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).fillMaxWidth().heightIn(min = 60.dp)
                    .toggleable(on, role = Role.Switch) { v -> onSwitch(v, if (saved != null) base else draft) }
                    .background(Palette.NightCard, RoundedCornerShape(24.dp)).padding(start = 20.dp, end = 16.dp),
                Arrangement.SpaceBetween, Alignment.CenterVertically,
            ) {
                Text(str(R.string.every_night), 17.sp, color = Palette.OnNight, weight = FontWeight.Medium)
                Knob(on, true, lit = Color(0xFF3F9AA3), dim = Color(0x33FFFFFF))
            }
            val note = when {
                ready && wish == true && !real -> Note(str(R.string.night_on))
                ready && wish == false && real && (guard.ruleFresh || guard.canEase) -> Note(str(R.string.night_off))
                else -> noteFor(guard, saved, draft, dirty)
            }
            if (note.text.isNotEmpty()) SwapText(
                note.text, 14.sp,
                Modifier.padding(start = 26.dp, end = 26.dp, top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = if (note.warn) Color(0xFFFFAE90) else Palette.OnNightMuted, line = 1.5.em,
            )
            // 模块用过但现在连不上
            if (guard.link == GuardLink.NO_ROOT || guard.link == GuardLink.NO_MODULE) Text(
                str(R.string.go_rootless), 15.sp,
                Modifier.padding(start = 14.dp, top = 2.dp).press(enabled = !busy, onClick = onRootless).padding(horizontal = 12.dp, vertical = 10.dp),
                color = Palette.AccentOnDark, weight = FontWeight.Medium,
            )
            AnimatedVisibility(ready && dirty) {
                Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp), Arrangement.spacedBy(12.dp)) {
                    Action(str(R.string.discard), false, !busy) { draft = base }
                    Action(if (busy) str(R.string.saving) else str(R.string.save), true, !busy) { onSave(draft) }
                }
            }

            val zone = remember { ZoneId.systemDefault() }
            val need = settings.sleepNeed
            val counted = remember(slept) { slept.filter { !it.skipped } }
            val last = counted.find { it.day == now.toLocalDate().minusDays(1) }
            val tonight = remember(counted, naps, saved, need, alarm, now.hour, now.minute / 5) {
                if (sleep.tracking) SleepStats.tonight(now, saved, need, SleepStats.debt(counted, need, naps), alarm) else null
            }
            val rhythm = remember(counted, naps, saved, settings.need, now.toLocalDate()) { SleepStats.rhythm(counted, saved, settings.need, now.toLocalDate(), zone, naps) }
            // 距离目标较远时显示今晚的步骤，否则显示上床时间
            val hint = when {
                !sleep.tracking -> null
                rhythm.step == 0 && tonight != null -> SleepStats.evening(tonight)
                else -> str(R.string.lights_out_tonight, SleepStats.clock(rhythm.lights), Stats.span(rhythm.minutes))
            }
            SleepCard(
                last, remember(last, need) { last?.let { SleepStats.score(it, need, null, zone) } }, sleep.tracking, counted.isNotEmpty(), need, hint,
                sleep.label, sleep.onTrack, onReport, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
            )
            Column(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).fillMaxWidth().background(Palette.NightCard, RoundedCornerShape(26.dp))
                    .padding(horizontal = 18.dp, vertical = 2.dp).animateContentSize(),
            ) {
                InfoRow(str(R.string.keep_locking), str(R.string.keep_locking_value))
                Line()
                InfoRow(str(R.string.bed_reminder), str(R.string.bed_reminder_value))
                Line()
                InfoRow(str(R.string.never_interrupts), str(R.string.never_interrupts_value))
                if (ready || guard.rootless != null) {
                    Line()
                    val own = guard.rootless != null
                    InfoRow(str(R.string.guard_by), str(if (own) R.string.guard_by_app else R.string.guard_by_module), onSetup.takeIf { own })
                }
            }
        }
        BottomFade(Modifier.align(Alignment.BottomCenter), Palette.Night)
    }
}

/** 未到睡觉时间时，月亮停在弧线起点。 */
fun nightProgress(w: SleepWindow, now: LocalDateTime): Float {
    val t = now.toLocalTime()
    return if (w.contains(t)) Math.floorMod(t.minuteOfDay - w.bed, 1440) / w.lengthMin.toFloat() else .345f
}

private class Note(val text: String, val warn: Boolean = false)

private fun noteFor(guard: GuardStatus, saved: SleepWindow?, draft: SleepWindow, dirty: Boolean): Note {
    when (guard.link) {
        GuardLink.CHECKING -> return Note(str(R.string.guard_checking))
        GuardLink.NO_ROOT -> return Note(str(R.string.guard_no_root), true)
        GuardLink.NO_MODULE -> return Note(str(R.string.guard_no_module), true)
        GuardLink.OUTDATED -> return Note(str(R.string.guard_outdated), true)
        GuardLink.STOPPED -> return Note(str(R.string.guard_stopped), true)
        GuardLink.SETUP -> return if (saved == null) Note("") else Note(str(R.string.guard_service_off), true)
        GuardLink.READY -> Unit
    }
    val pending = guard.pending
    if (saved == null) return Note(str(R.string.night_off))
    val old = str(R.string.from_to, clockText(saved.bed), clockText(saved.wake))
    // 本晚未开始时修改立即生效
    val free = guard.ruleFresh || guard.canEase
    if (!dirty) return when {
        guard.nightSkipped && pending == null -> Note(str(R.string.night_skipped))
        pending == null -> Note(
            when {
                free -> str(R.string.night_on)
                // 旧版模块不报告是否已开始
                guard.passLeft == null -> str(R.string.guard_old_switch)
                else -> str(R.string.night_started)
            },
        )
        pending.window == null -> Note(str(R.string.night_stops_tomorrow, old), true)
        else -> Note(str(R.string.night_changes_tomorrow, old), true)
    }
    return if (free || draft.isAtLeastAsStrictAs(saved)) Note(str(R.string.night_saves_now))
    else Note(str(R.string.night_loosen_tomorrow, old), true)
}

@Composable
private fun ArcEnd(icon: Icon, color: Color, scene: Backdrop, redraw: () -> Any?, modifier: Modifier) = Box(
    modifier.size(54.dp).glass(scene, 27.dp, GlassStyle.Night, LocalGlassEnabled.current, redraw),
    contentAlignment = Alignment.Center,
) { IconView(icon, color, size = 25.dp) }

@Composable
private fun RowScope.TimeCard(label: String, minute: Int, tall: Boolean, scene: Backdrop, redraw: () -> Any?, onShift: (Int) -> Unit) = Column(
    Modifier.weight(1f).glass(scene, 30.dp, GlassStyle.Night, LocalGlassEnabled.current, redraw).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    if (tall) Column(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, Arrangement.spacedBy(2.dp)) {
        Text(label, 15.sp, color = Color(0xFFDBDFE0), maxLines = 1, fit = true)
        Roll(clockText(minute), 32.sp, color = Palette.OnNight, line = 1.2.em, spacing = (-.5).sp)
    } else Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(label, 15.sp, color = Color(0xFFDBDFE0))
        Roll(clockText(minute), 32.sp, color = Palette.OnNight, line = 1.2.em, spacing = (-.5).sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Step(Icon.Minus, str(R.string.earlier_15, label)) { onShift(-15) }
        Step(Icon.Plus, str(R.string.later_15, label)) { onShift(15) }
    }
}

@Composable
private fun RowScope.Step(icon: Icon, label: String, onClick: () -> Unit) = Box(
    Modifier.weight(1f).press(depth = .93f, onClick = onClick).semantics { contentDescription = label }.height(44.dp)
        .background(Palette.OnNight.copy(alpha = .13f), CircleShape),
    contentAlignment = Alignment.Center,
) { IconView(icon, Palette.OnNight, size = 22.dp) }

@Composable
private fun RowScope.Action(text: String, primary: Boolean, enabled: Boolean, onClick: () -> Unit) = Box(
    Modifier.weight(1f).press(enabled = enabled, onClick = onClick).height(52.dp).alpha(if (enabled) 1f else .6f)
        .background(if (primary) Palette.Accent else Palette.OnNight.copy(alpha = .13f), CircleShape),
    contentAlignment = Alignment.Center,
) { Text(text, 17.sp, color = Color.White, weight = FontWeight.SemiBold) }

@Composable
private fun InfoRow(name: String, value: String, onClick: (() -> Unit)? = null) = FlowRow( // 一行放不下时内容换到下一行
    (if (onClick != null) Modifier.press(depth = .98f, onClick = onClick) else Modifier).fillMaxWidth().heightIn(min = 56.dp).padding(vertical = 8.dp),
    Arrangement.SpaceBetween,
    Arrangement.spacedBy(2.dp, Alignment.CenterVertically),
    Alignment.CenterVertically,
) {
    Text(name, 16.sp, Modifier.padding(end = 14.dp), color = Palette.OnNight)
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(value, 15.sp, color = Color(0xFFA5BCBF))
        if (onClick != null) IconView(Icon.Forward, Color(0xFFA5BCBF), size = 12.dp)
    }
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(.5.dp).background(Palette.OnNight.copy(alpha = .14f)))

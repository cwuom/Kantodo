package moe.ouom.kantodo.ui.sleep

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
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
import moe.ouom.kantodo.core.GuardLink
import moe.ouom.kantodo.core.GuardStatus
import moe.ouom.kantodo.core.Nap
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.SleepStats
import moe.ouom.kantodo.core.SleepWindow
import moe.ouom.kantodo.core.Stats
import moe.ouom.kantodo.core.minuteOfDay
import moe.ouom.kantodo.data.Settings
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
    val ready = guard.link == GuardLink.READY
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
                    Text("睡眠", 40.sp, Modifier.semantics { heading() }, color = Palette.OnNight, weight = FontWeight.SemiBold, line = 1.2.em, spacing = (-.5).sp)
                    if (ready) Row(
                        Modifier.press(onClick = onHold).height(46.dp).glass(scene, 23.dp, GlassStyle.Night, LocalGlassEnabled.current) { scroll.value }
                            .padding(start = 14.dp, end = 18.dp),
                        Arrangement.spacedBy(7.dp),
                        Alignment.CenterVertically,
                    ) {
                        IconView(Icon.Lock, Palette.OnNight, size = 20.dp)
                        Text("现在锁定", 15.sp, color = Palette.OnNight, weight = FontWeight.Medium)
                    }
                }
                Column(Modifier.fillMaxWidth().offset(y = 190.dp * k), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("睡", 15.sp, color = Color(0xFFD1D5D7))
                    val h = draft.lengthMin / 60
                    val m = draft.lengthMin % 60
                    // 数字和汉字混排时逐位滚动基线不齐，整句替换
                    Swap(if (m == 0) "$h 小时" else "$h 时 $m 分", align = Alignment.TopCenter, forward = { old, new -> new >= old }) {
                        Text(it, 46.sp, color = Color(0xFFFDF3EC), weight = FontWeight.Light, line = 1.14.em, spacing = (-1).sp, align = TextAlign.Center)
                    }
                }
                ArcEnd(Icon.Sleep, Palette.Moon, scene, { scroll.value }, Modifier.align(Alignment.TopStart).offset(49.dp * k - 27.dp, 312.dp * k - 27.dp))
                ArcEnd(Icon.Today, Palette.AccentOnDark, scene, { scroll.value }, Modifier.align(Alignment.TopStart).offset(341.dp * k - 27.dp, 312.dp * k - 27.dp))
            }
            Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp), Arrangement.spacedBy(12.dp)) {
                TimeCard("睡觉", draft.bed, scene, { scroll.value }) { d -> draft.shiftBed(d).takeIf { it.isValid }?.let { draft = it } }
                TimeCard("起床", draft.wake, scene, { scroll.value }) { d -> draft.shiftWake(d).takeIf { it.isValid }?.let { draft = it } }
            }
            if (ready) Row(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).fillMaxWidth().heightIn(min = 60.dp)
                    .toggleable(on, role = Role.Switch) { v -> onSwitch(v, if (saved != null) base else draft) }
                    .background(Palette.NightCard, RoundedCornerShape(24.dp)).padding(start = 20.dp, end = 16.dp),
                Arrangement.SpaceBetween, Alignment.CenterVertically,
            ) {
                Text("每晚执行", 17.sp, color = Palette.OnNight, weight = FontWeight.Medium)
                Knob(on, true, lit = Color(0xFF3F9AA3), dim = Color(0x33FFFFFF))
            }
            val note = when {
                ready && wish == true && !real -> Note("到点屏幕变灰。开始前随时能关。")
                ready && wish == false && real && (guard.ruleFresh || guard.canEase) -> Note("没开。打开后到点屏幕变灰。")
                else -> noteFor(guard, saved, draft, dirty)
            }
            SwapText(
                note.text, 14.sp,
                Modifier.padding(start = 26.dp, end = 26.dp, top = 14.dp).semantics { liveRegion = LiveRegionMode.Polite },
                color = if (note.warn) Color(0xFFFFAE90) else Palette.OnNightMuted, line = 1.5.em,
            )
            AnimatedVisibility(ready && dirty) {
                Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp), Arrangement.spacedBy(12.dp)) {
                    Action("不改了", false, !busy) { draft = base }
                    Action(if (busy) "正在保存" else "保存", true, !busy) { onSave(draft) }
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
                else -> "今晚 ${SleepStats.clock(rhythm.lights)} 躺下，能睡 ${Stats.span(rhythm.minutes)}"
            }
            SleepCard(
                last, remember(last, need) { last?.let { SleepStats.score(it, need, null, zone) } }, sleep.tracking, counted.isNotEmpty(), need, hint,
                sleep.label, sleep.onTrack, onReport, Modifier.padding(start = 20.dp, end = 20.dp, top = 16.dp),
            )
            Column(
                Modifier.padding(start = 20.dp, end = 20.dp, top = 12.dp).fillMaxWidth().background(Palette.NightCard, RoundedCornerShape(26.dp))
                    .padding(horizontal = 18.dp, vertical = 2.dp).animateContentSize(),
            ) {
                InfoRow("还在用就锁屏", "每亮屏 1 分钟")
                Line()
                InfoRow("睡前提醒", "提前 30 和 5 分钟")
                Line()
                InfoRow("不会打断", "通话、闹钟、导航")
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
        GuardLink.CHECKING -> return Note("正在连接守护进程…")
        GuardLink.NO_ROOT -> return Note("还没有 root 权限。到 KernelSU 的“超级用户”里允许 Kantodo，再回到这里。", true)
        GuardLink.NO_MODULE -> return Note("还没装守护模块。到 KernelSU 的“模块”里安装 kantodo_guard，再重启一次。", true)
        GuardLink.OUTDATED -> return Note("守护模块的版本太旧，到 KernelSU 里更新 kantodo_guard，再重启一次。", true)
        GuardLink.STOPPED -> return Note("守护进程没有在运行。重启手机后会自动启动。", true)
        GuardLink.READY -> Unit
    }
    val pending = guard.pending
    if (saved == null) return Note("没开。打开后到点屏幕变灰。")
    val old = "${clockText(saved.bed)} 到 ${clockText(saved.wake)}"
    // 本晚未开始时修改立即生效
    val free = guard.ruleFresh || guard.canEase
    if (!dirty) return when {
        guard.nightSkipped && pending == null -> Note("今晚的灰屏已经关掉，明晚照常。")
        pending == null -> Note(
            when {
                free -> "到点屏幕变灰。开始前随时能关。"
                // 旧版模块不报告是否已开始
                guard.passLeft == null -> "守护模块还是旧的，更新后开关才立刻生效。"
                else -> "今晚已经开始，开关要到明早才生效。"
            },
        )
        pending.window == null -> Note("今晚仍按 $old 执行，明早起停用。", true)
        else -> Note("今晚仍按 $old，明早起生效。", true)
    }
    return if (free || draft.isAtLeastAsStrictAs(saved)) Note("保存后立刻生效。")
    else Note("今晚已经开始，放宽要到明早，今晚仍按 $old。", true)
}

@Composable
private fun ArcEnd(icon: Icon, color: Color, scene: Backdrop, redraw: () -> Any?, modifier: Modifier) = Box(
    modifier.size(54.dp).glass(scene, 27.dp, GlassStyle.Night, LocalGlassEnabled.current, redraw),
    contentAlignment = Alignment.Center,
) { IconView(icon, color, size = 25.dp) }

@Composable
private fun RowScope.TimeCard(label: String, minute: Int, scene: Backdrop, redraw: () -> Any?, onShift: (Int) -> Unit) = Column(
    Modifier.weight(1f).glass(scene, 30.dp, GlassStyle.Night, LocalGlassEnabled.current, redraw).padding(14.dp),
    verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).semantics(mergeDescendants = true) {}, Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Text(label, 15.sp, color = Color(0xFFDBDFE0))
        Roll(clockText(minute), 32.sp, color = Palette.OnNight, line = 1.2.em, spacing = (-.5).sp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Step(Icon.Minus, "${label}提早 15 分钟") { onShift(-15) }
        Step(Icon.Plus, "${label}推迟 15 分钟") { onShift(15) }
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
private fun InfoRow(name: String, value: String) = Row(
    Modifier.fillMaxWidth().heightIn(min = 56.dp),
    Arrangement.SpaceBetween,
    Alignment.CenterVertically,
) {
    Text(name, 16.sp, color = Palette.OnNight)
    Text(value, 15.sp, color = Color(0xFFA5BCBF))
}

@Composable
private fun Line() = Box(Modifier.fillMaxWidth().height(.5.dp).background(Palette.OnNight.copy(alpha = .14f)))

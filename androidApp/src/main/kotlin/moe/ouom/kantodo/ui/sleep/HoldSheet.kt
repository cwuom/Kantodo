package moe.ouom.kantodo.ui.sleep

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDateTime
import kotlinx.coroutines.launch
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.minuteOfDay
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Choice
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.RevealValue
import moe.ouom.kantodo.ui.SheetBody
import moe.ouom.kantodo.ui.SwapText
import moe.ouom.kantodo.ui.Text
import moe.ouom.kantodo.ui.clockText

private const val TRIAL = 30
private fun choices() = listOf(TRIAL to str(R.string.try_30s), 900 to str(R.string.len_15m), 1800 to str(R.string.len_30m), 3600 to str(R.string.len_1h), 7200 to str(R.string.len_2h))
private const val PRESS_MS = 1500

/** 强制锁定，长按开始，开始后无法取消。 */
@Composable
fun HoldSheet(now: LocalDateTime, busy: Boolean, rootless: Boolean, onStart: (seconds: Int) -> Unit) = SheetBody {
    var seconds by rememberSaveable { mutableIntStateOf(TRIAL) }
    var asked by remember { mutableStateOf(false) }
    Text(str(R.string.hold_title), 24.sp, Modifier.semantics { heading() }, weight = FontWeight.SemiBold)
    FlowRow(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Arrangement.spacedBy(8.dp), maxItemsInEachRow = 3) {
        choices().forEach { (value, label) -> Choice(label, value == seconds, Modifier.weight(1f), !busy, 48.dp) { seconds = value } }
    }
    val end = clockText(now.toLocalTime().plusSeconds(seconds.toLong()).minuteOfDay)
    SwapText(
        if (seconds == TRIAL) str(R.string.hold_trial_about)
        else str(R.string.hold_about, end),
        16.sp, color = Palette.InkSoft, line = 1.55.em,
    )
    RevealValue(str(if (rootless) R.string.hold_failed_app else R.string.hold_failed).takeIf { asked && !busy }) { Text(it, 15.sp, color = Palette.Accent, line = 1.5.em) }
    PressToStart(busy, if (seconds == TRIAL) 400 else PRESS_MS) {
        asked = true
        onStart(seconds)
    }
}

@Composable
private fun PressToStart(busy: Boolean, pressMs: Int, onStart: () -> Unit) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val progress = remember { Animatable(0f) }
    val start by rememberUpdatedState(onStart)
    val hold by rememberUpdatedState(pressMs)
    // 锁定失败时重置进度
    LaunchedEffect(busy) { if (!busy) progress.snapTo(0f) }
    Box(
        Modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(CircleShape)
            .background(Palette.Accent)
            .drawBehind { drawRect(Color.Black.copy(alpha = .26f), size = Size(size.width * progress.value, size.height)) }
            .semantics {
                role = Role.Button
                onLongClick(str(R.string.hold_start)) {
                    start()
                    true
                }
            }
            .alpha(if (busy) .6f else 1f)
            .pointerInput(busy) {
                if (busy) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    val run = scope.launch {
                        progress.animateTo(1f, tween((hold * (1 - progress.value)).toInt(), easing = LinearEasing))
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        start()
                    }
                    // 允许手指轻微移动，并避免触发弹层下拉
                    while (true) {
                        val c = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        c.consume()
                        if (!c.pressed || c.position.y < -size.height || c.position.y > size.height * 2) break
                    }
                    run.cancel()
                    scope.launch { progress.animateTo(0f, tween(200)) }
                }
            },
        contentAlignment = Alignment.Center,
    ) { SwapText(if (busy) str(R.string.hold_starting) else str(R.string.hold_press), 18.sp, color = Color.White, weight = FontWeight.SemiBold, align = Alignment.Center) }
}

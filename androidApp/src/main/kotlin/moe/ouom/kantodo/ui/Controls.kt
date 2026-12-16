package moe.ouom.kantodo.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.isOutOfBounds
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import moe.ouom.kantodo.ui.glass.Backdrop
import moe.ouom.kantodo.ui.glass.GlassStyle
import moe.ouom.kantodo.ui.glass.LocalGlassEnabled
import moe.ouom.kantodo.ui.glass.glass

/** 横向列表延伸到弹层两侧边缘。 */
fun Modifier.bleed(by: Dp): Modifier = layout { measurable, constraints ->
    val extra = by.roundToPx()
    val p = measurable.measure(constraints.copy(minWidth = constraints.maxWidth + extra * 2, maxWidth = constraints.maxWidth + extra * 2))
    layout(constraints.maxWidth, p.height) { p.place(-extra, 0) }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val bg by animateColorAsState(if (enabled) Palette.Accent else Palette.Ring, label = "bg")
    Box(
        modifier.press(enabled = enabled, onClick = onClick).height(56.dp).background(bg, CircleShape).padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) { SwapText(text, 18.sp, color = Color.White, weight = FontWeight.SemiBold, align = Alignment.Center, maxLines = 1, fit = true) }
}

@Composable
fun SoftButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, color: Color = Palette.Ink, onClick: () -> Unit) {
    val ink by animateColorAsState(if (enabled) color else Palette.InkMuted, label = "ink")
    Box(
        modifier.press(enabled = enabled, onClick = onClick).height(56.dp).background(Palette.Teal.copy(alpha = .12f), CircleShape).padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, 16.sp, color = ink, weight = FontWeight.SemiBold, maxLines = 1, fit = true) }
}

@Composable
fun Choice(text: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, height: Dp = 42.dp, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) Palette.Teal else Palette.Teal.copy(alpha = .11f), label = "bg")
    val ink by animateColorAsState(if (on) Color.White else Palette.Ink, label = "ink")
    val source = remember { MutableInteractionSource() }
    Box(
        modifier.sink(source).height(height).background(bg, CircleShape).selectable(on, source, indication = null, enabled = enabled, role = Role.RadioButton, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, 15.sp, color = ink, weight = FontWeight.Medium, maxLines = 1, fit = true) }
}

/** [Segmented] 的配色。 */
class SegmentStyle(val track: Color, val thumb: Color, val on: Color, val off: Color) {
    companion object {
        val Paper = SegmentStyle(Palette.Teal.copy(alpha = .10f), Palette.Teal, Color.White, Palette.Ink)
        val Glass = SegmentStyle(Color.Transparent, Palette.Teal.copy(alpha = .92f), Color.White, Palette.Ink)
        val GlassNight = SegmentStyle(Color.Transparent, Palette.OnNight.copy(alpha = .9f), Palette.Ink, Palette.OnNight)
        val Scene = SegmentStyle(Palette.OnNight.copy(alpha = .13f), Palette.OnNight, Palette.Ink, Palette.OnNight)

        fun lerp(a: SegmentStyle, b: SegmentStyle, t: Float) = if (t <= 0f) a else if (t >= 1f) b else SegmentStyle(lerp(a.track, b.track, t), lerp(a.thumb, b.thumb, t), lerp(a.on, b.on, t), lerp(a.off, b.off, t))
    }
}

/** 分段选择器，支持点击和横向滑动，选中底色随速度拉伸。 */
@Composable
fun <T> Segmented(
    options: List<Pair<T, String>>,
    value: T?,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    size: TextUnit = 15.sp,
    style: SegmentStyle = SegmentStyle.Paper,
    enabled: Boolean = true,
    onPick: (T) -> Unit,
) {
    val index = options.indexOfFirst { it.first == value }
    val last = rememberLast(index.takeIf { it >= 0 }) ?: 0
    val pos = remember { Animatable(last.toFloat()) }
    val show by animateFloatAsState(if (index >= 0) 1f else 0f, label = "show")
    LaunchedEffect(last) { pos.animateTo(last.toFloat(), spring(.82f, 420f)) }
    val haptic = LocalHapticFeedback.current
    val pick by rememberUpdatedState(onPick)
    val now by rememberUpdatedState(index)
    val list by rememberUpdatedState(options)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val names = options.map { it.second }
    val needs = remember(names, size, density) { names.map { measurer.measure(it, textStyle(size, weight = FontWeight.Medium), maxLines = 1).size.width + with(density) { 14.dp.toPx() } } }
    BoxWithConstraints(modifier.fillMaxWidth().height(height)) {
        val shares = remember(needs, constraints.maxWidth) { shares(needs, constraints.maxWidth.toFloat()) }
        val edges by rememberUpdatedState(shares.runningFold(0f, Float::plus))
        Row(
            Modifier.fillMaxSize().background(style.track, CircleShape)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    // 只在跨格时回调一次
                    var under = -1
                    detectHorizontalDragGestures(onDragStart = { under = -1 }) { change, _ ->
                        change.consume()
                        val i = edges.drop(1).indexOfFirst { change.position.x < it * this.size.width }.let { if (it < 0) list.lastIndex else it }.coerceIn(list.indices)
                        if (i != under) {
                            under = i
                            if (i != now) {
                                haptic.performHapticFeedback(HapticFeedbackType.SegmentTick)
                                pick(list[i].first)
                            }
                        }
                    }
                }
                .drawBehind {
                    if (show == 0f) return@drawBehind
                    val inset = 3.dp.toPx()
                    val room = this.size.width - inset * 2
                    val at = pos.value.toInt().coerceIn(0, maxOf(0, options.size - 2))
                    val step = pos.value - at
                    fun edge(i: Int) = edges[i.coerceIn(0, options.size)] * room
                    val left = edge(at) + (edge(at + 1) - edge(at)) * step
                    val cell = edge(at + 1) + (edge(at + 2) - edge(at + 1)) * step - left
                    val stretch = (kotlin.math.abs(pos.velocity) * .03f).coerceAtMost(.35f)
                    val w = cell * (1 + stretch)
                    val h = this.size.height - inset * 2
                    val x = (inset + left + cell / 2 - w / 2).coerceIn(inset, maxOf(inset, this.size.width - inset - w))
                    drawRoundRect(style.thumb, Offset(x, inset), Size(w, h), CornerRadius(h / 2), alpha = show)
                },
        ) {
            options.forEachIndexed { i, (v, name) ->
                val on = i == index
                val ink by animateColorAsState(if (on) style.on else style.off, tween(200), label = "ink")
                Box(
                    Modifier.weight(shares[i]).fillMaxHeight().selectable(on, null, indication = null, enabled = enabled, role = Role.RadioButton) { pick(v) }.padding(horizontal = 5.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(name, size, color = ink, weight = FontWeight.Medium, maxLines = 1, fit = true) }
            }
        }
    }
}

/** 各格占的比例。平均分放得下就平均分，放不下时按文字宽度分。 */
private fun shares(needs: List<Float>, width: Float): List<Float> {
    val sum = needs.sum()
    if (width <= 0f || needs.all { it <= width / needs.size }) return needs.map { 1f / needs.size }
    val spare = ((width - sum) / needs.size).coerceAtLeast(0f)
    return needs.map { (it + spare) / (sum + spare * needs.size) }
}

/** 滑杆，[value] 在 [range] 内步进，每步有触感反馈。 */
@Composable
fun Slide(value: Int, range: IntRange, label: String, modifier: Modifier = Modifier, step: Int = 1, onChange: (Int) -> Unit) {
    val haptic = LocalHapticFeedback.current
    val part by animateFloatAsState((value - range.first) / (range.last - range.first).toFloat(), spring(.9f, 900f), label = "slide")
    var held by remember { mutableStateOf(false) }
    val grow by animateFloatAsState(if (held) 1f else 0f, spring(.6f, 500f), label = "grow")
    val current by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    Box(
        modifier.fillMaxWidth().height(44.dp)
            .semantics {
                contentDescription = label
                progressBarRangeInfo = ProgressBarRangeInfo(value.toFloat(), range.first.toFloat()..range.last.toFloat(), (range.last - range.first) / step - 1)
                setProgress {
                    change(it.roundToInt().coerceIn(range))
                    true
                }
            }
            .pointerInput(range, step) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    held = true
                    fun at(x: Float) {
                        val knob = 14.dp.toPx()
                        val p = ((x - knob) / (size.width - knob * 2)).coerceIn(0f, 1f)
                        val v = range.first + (p * (range.last - range.first) / step).roundToInt() * step
                        if (v != current) {
                            haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
                            change(v)
                        }
                    }
                    // 横向滑动才接管，纵向留给弹层
                    val drag = awaitHorizontalTouchSlopOrCancellation(down.id) { c, _ -> c.consume() }
                    if (drag != null) {
                        at(drag.position.x)
                        while (true) {
                            val c = awaitPointerEvent().changes.firstOrNull { it.id == drag.id } ?: break
                            if (!c.pressed) break
                            c.consume()
                            at(c.position.x)
                        }
                    } else {
                        currentEvent.changes.firstOrNull { it.id == down.id && it.changedToUp() && !it.isOutOfBounds(size, extendedTouchPadding) }?.let { up ->
                            up.consume()
                            at(up.position.x)
                        }
                    }
                    held = false
                }
            }
            .drawBehind {
                val knob = 14.dp.toPx()
                val thick = 6.dp.toPx()
                val y = size.height / 2
                val x = knob + (size.width - knob * 2) * part
                drawRoundRect(Palette.Teal.copy(alpha = .16f), Offset(0f, y - thick / 2), Size(size.width, thick), CornerRadius(thick / 2))
                drawRoundRect(Palette.Teal, Offset(0f, y - thick / 2), Size(x, thick), CornerRadius(thick / 2))
                val r = knob * (1 + .12f * grow)
                drawCircle(Color.Black.copy(alpha = .10f), r + 1.5.dp.toPx(), Offset(x, y + 1.dp.toPx()))
                drawCircle(Color.White, r, Offset(x, y))
            },
    )
}

/** 分组列表的一行，首末行圆角，行增减时圆角有过渡。[rule] 是分隔线左边距，Dp.Unspecified 不画。 */
fun Modifier.segment(first: Boolean, last: Boolean, color: Color = Palette.Card, rule: Dp = 18.dp): Modifier = composed {
    val a by animateDpAsState(if (first) CARD else 0.dp, label = "top")
    val b by animateDpAsState(if (last) CARD else 0.dp, label = "bottom")
    drawBehind {
        val top = CornerRadius(a.toPx())
        val bottom = CornerRadius(b.toPx())
        drawPath(Path().apply { addRoundRect(RoundRect(Rect(Offset.Zero, size), top, top, bottom, bottom)) }, color)
        if (!last && rule.isSpecified) drawRect(Palette.Ink.copy(alpha = .07f), Offset(rule.toPx(), size.height - 1.dp.toPx()), Size(size.width - rule.toPx(), 1.dp.toPx()))
    }
}

private val CARD = 24.dp

fun Modifier.card(color: Color = Palette.Card): Modifier = background(color, RoundedCornerShape(CARD))

/** 按压缩放，供自行处理点击的组件使用。 */
fun Modifier.sink(source: MutableInteractionSource, depth: Float = .95f): Modifier = composed {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) depth else 1f, spring(.55f, 1500f), label = "sink")
    graphicsLayer {
        scaleX = s
        scaleY = s
    }
}

@Composable
fun SwitchRow(title: String, note: String, on: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, icon: Icon? = null, onChange: (Boolean) -> Unit) = Row(
    modifier.fillMaxWidth().heightIn(min = 56.dp)
        .toggleable(on, null, indication = null, enabled = enabled, role = Role.Switch, onValueChange = onChange)
        .padding(horizontal = 4.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    if (icon != null) IconView(icon, Palette.Ink, Modifier.padding(end = 14.dp), 22.dp)
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title, 17.sp, weight = if (icon != null) FontWeight.Medium else FontWeight.Normal, color = if (enabled) Palette.Ink else Palette.InkMuted)
        if (note.isNotEmpty()) Text(note, 14.sp, color = Palette.InkSoft)
    }
    Knob(on, enabled)
}

@Composable
internal fun Knob(on: Boolean, enabled: Boolean, lit: Color = Palette.Teal, dim: Color = Color(0xFF869B9D)) {
    val track by animateColorAsState(if (on) lit.copy(alpha = if (enabled) 1f else .6f) else dim.copy(alpha = dim.alpha * if (enabled) 1f else .5f), label = "track")
    val knob by animateDpAsState(if (on) 24.dp else 2.dp, spring(.7f, 600f), label = "knob")
    Box(Modifier.size(64.dp, 30.dp).background(track, CircleShape)) {
        Box(Modifier.offset { IntOffset(knob.roundToPx(), 2.dp.roundToPx()) }.size(38.dp, 26.dp).background(Color.White, CircleShape))
    }
}

/** 需要额外授权才能使用的功能行，与 [SwitchRow] 对齐。 */
@Composable
fun FixRow(title: String, note: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().press(depth = .98f, onClick = onClick).heightIn(min = 56.dp).padding(horizontal = 4.dp, vertical = 6.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Column(Modifier.weight(1f).padding(end = 12.dp)) {
        Text(title, 17.sp, color = Palette.Accent, weight = FontWeight.Medium)
        Text(note, 14.sp, color = Palette.InkSoft)
    }
    IconView(Icon.Forward, Palette.Accent, size = 14.dp)
}

@Composable
fun ActionRow(icon: Icon, title: String, note: String = "", color: Color = Palette.Ink, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().press(depth = .98f, onClick = onClick).heightIn(min = 52.dp).padding(horizontal = 4.dp, vertical = 6.dp),
    Arrangement.spacedBy(14.dp),
    Alignment.CenterVertically,
) {
    IconView(icon, color, size = 22.dp)
    Column(Modifier.weight(1f)) {
        Text(title, 17.sp, color = color, weight = FontWeight.Medium)
        if (note.isNotEmpty()) Text(note, 14.sp, color = Palette.InkSoft)
    }
}

@Composable
fun RoundGlassButton(icon: Icon, label: String, backdrop: Backdrop, style: GlassStyle, modifier: Modifier = Modifier, ink: Color = Palette.Ink, size: Dp = 46.dp, redrawOn: () -> Any? = { null }, onClick: () -> Unit) = Box(
    modifier.press(depth = .92f, onClick = onClick).semantics { contentDescription = label }.size(size)
        .glass(backdrop, size / 2, style, LocalGlassEnabled.current, redrawOn),
    contentAlignment = Alignment.Center,
) { IconView(icon, ink, size = 22.dp) }

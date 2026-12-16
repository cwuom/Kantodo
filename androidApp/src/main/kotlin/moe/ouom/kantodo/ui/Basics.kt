package moe.ouom.kantodo.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import kotlinx.coroutines.delay
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.WorkCalendar
import moe.ouom.kantodo.text.str

/** 等宽数字，避免倒计时和时间列抖动。 */
fun textStyle(
    size: TextUnit,
    color: Color = Palette.Ink,
    weight: FontWeight = FontWeight.Normal,
    line: TextUnit = 1.34.em,
    align: TextAlign = TextAlign.Unspecified,
    spacing: TextUnit = TextUnit.Unspecified,
    decoration: TextDecoration? = null,
) = TextStyle(
    color = color,
    fontSize = size,
    fontWeight = weight,
    lineHeight = line,
    textAlign = align,
    letterSpacing = spacing,
    textDecoration = decoration,
    fontFeatureSettings = "tnum",
    platformStyle = PlatformTextStyle(includeFontPadding = false),
    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
)

/** 一列里最宽的文字有多宽。各语言长短差别大，固定宽度放不下。 */
@Composable
fun widest(labels: List<String>, size: TextUnit, min: Dp, max: Dp = 96.dp, weight: FontWeight = FontWeight.Normal): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    return remember(labels, size, weight, density, min, max) {
        with(density) { labels.maxOf { measurer.measure(it, textStyle(size, weight = weight), maxLines = 1).size.width }.toDp() + 1.dp }.coerceIn(min, max)
    }
}

@Composable
fun Text(
    text: String,
    size: TextUnit,
    modifier: Modifier = Modifier,
    color: Color = Palette.Ink,
    weight: FontWeight = FontWeight.Normal,
    line: TextUnit = 1.34.em,
    align: TextAlign = TextAlign.Unspecified,
    spacing: TextUnit = TextUnit.Unspecified,
    decoration: TextDecoration? = null,
    maxLines: Int = Int.MAX_VALUE,
    fit: Boolean = false,
    balanced: Boolean = false,
) = BasicText(
    text = text,
    modifier = modifier,
    style = textStyle(size, color, weight, line, align, spacing, decoration).let { if (balanced) it.copy(lineBreak = LineBreak.Heading) else it },
    maxLines = maxLines,
    softWrap = maxLines > 1,
    overflow = TextOverflow.Ellipsis,
    onTextLayout = if (TextTrace.on) ({ r -> if (r.hasVisualOverflow) TextTrace.cut(text) }) else null,
    // 放不下时先缩小字号，仍放不下才省略
    autoSize = if (fit) TextAutoSize.StepBased(minFontSize = if (size.value <= 13f) size * .8f else 12.sp, maxFontSize = size) else null,
)

/** 仅调试版：记录被截断的文字，logcat 过滤 KantodoText。 */
object TextTrace {
    @Volatile var on = false
    private val seen = java.util.Collections.synchronizedSet(HashSet<String>())
    fun cut(text: String) {
        if (seen.add(text)) android.util.Log.w("KantodoText", "显示不全：$text")
    }
}

/** 按压缩放反馈。 */
fun Modifier.press(
    enabled: Boolean = true,
    label: String? = null,
    role: Role = Role.Button,
    depth: Float = .96f,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit,
): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(
        if (pressed && enabled) depth else 1f,
        spring(dampingRatio = .55f, stiffness = Spring.StiffnessMedium),
        label = "press",
    )
    graphicsLayer {
        scaleX = scale
        scaleY = scale
    }.combinedClickable(source, indication = null, enabled = enabled, onClickLabel = label, role = role, onLongClickLabel = onLongClick?.let { str(R.string.more_actions) }, onLongClick = onLongClick, onClick = onClick)
}

/** 当前时间，整分钟更新。 */
@Composable
fun rememberNow(): LocalDateTime {
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L - System.currentTimeMillis() % 60_000L + 50)
        }
    }
    return now
}

/** 日历上的放假和调休标记。 */
enum class DayMark { REST, WORK }

fun dayMark(date: LocalDate): DayMark? = if (WorkCalendar.makeup(date)) DayMark.WORK else if (WorkCalendar.holiday(date) != null) DayMark.REST else null

fun DayMark.label(): String = if (this == DayMark.REST) str(R.string.mark_rest) else str(R.string.mark_work)

fun DayMark.about(): String = if (this == DayMark.REST) str(R.string.holiday_about) else str(R.string.makeup_about)

fun spanText(minutes: Int): String {
    val h = minutes / 60
    val m = minutes % 60
    return when {
        h == 0 -> str(R.string.minutes, m)
        m == 0 -> str(R.string.hours, h)
        else -> str(R.string.hours_minutes, h, m)
    }
}

fun clockText(time: LocalTime) = "%02d:%02d".format(time.hour, time.minute)

fun clockText(minuteOfDay: Int) = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)

package moe.ouom.kantodo.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.util.lerp
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.floor
import kotlin.math.roundToInt
import moe.ouom.kantodo.R
import moe.ouom.kantodo.core.Count
import moe.ouom.kantodo.core.DayStat
import moe.ouom.kantodo.core.Outcome
import moe.ouom.kantodo.core.Period
import moe.ouom.kantodo.core.Report
import moe.ouom.kantodo.core.SleepNight
import moe.ouom.kantodo.core.UseReport
import moe.ouom.kantodo.text.dayShort
import moe.ouom.kantodo.text.monthShort
import moe.ouom.kantodo.text.shortDate
import moe.ouom.kantodo.text.str
import moe.ouom.kantodo.ui.Palette
import moe.ouom.kantodo.ui.RidgeMesh
import moe.ouom.kantodo.ui.WORLD_WIDTH
import moe.ouom.kantodo.ui.sleep.SleepLook

/** 图表配色，仅用于图形，文字使用墨色。 */
internal object Ink {
    val OnTime = Color(0xFF00856F)
    val Late = Color(0xFFB8841A)
    val Missed = Color(0xFFB8381A)
    val Leave = Color(0xFFB9C4C1)

    val Ember = Color(0xFFE0694A)

    fun of(o: Outcome): Color = when (o) {
        Outcome.ON_TIME -> OnTime
        Outcome.LATE -> Late
        Outcome.MISSED -> Missed
        else -> Leave
    }
}

/** 一个数据点：一天、一周或一个月。[parts] 自下而上堆叠。 */
internal class Peak(val period: Period, val axis: String, val parts: List<Int>) {
    val total: Int get() = parts.sum()
}

internal fun peaks(r: Report, metric: Metric, today: LocalDate, slept: List<SleepNight> = emptyList(), use: UseReport? = null): List<Peak> {
    val nights = slept.associateBy { it.day }
    // 今晚尚未开始，不画为零
    val days = r.days.let { if (metric == Metric.NIGHT && it.size > 1 && it.last().day == today && today !in nights) it.dropLast(1) else it }
    val groups = when {
        days.size <= 31 -> days.map { listOf(it) }
        days.size <= 190 -> days.reversed().chunked(7).map { it.reversed() }.reversed()
        else -> days.groupBy { YearMonth.from(it.day) }.values.toList()
    }
    return groups.map { g ->
        val d = g.first().day
        val axis = when {
            days.size > 190 -> monthShort(d)
            days.size > 10 -> shortDate(d)
            d == today -> if (metric == Metric.NIGHT) str(R.string.tonight_short) else str(R.string.today_short)
            else -> dayShort(d.dayOfWeek)
        }
        Peak(Period(d, g.last().day), axis, parts(g, metric, nights, use))
    }
}

private fun parts(g: List<DayStat>, metric: Metric, nights: Map<LocalDate, SleepNight>, use: UseReport?): List<Int> = when (metric) {
    // 由近到远：学习、其他、娱乐的每日分钟数，合并时取平均
    Metric.USE -> g.mapNotNull { use?.on(it.day)?.share }.let { d ->
        if (d.isEmpty()) listOf(0, 0, 0) else listOf(d.sumOf { it.study }, d.sumOf { it.other }, d.sumOf { it.play }).map { it / 60 / d.size }
    }
    Metric.ATTEND -> g.map { it.count }.sum().let { listOf(it.onTime, it.late, it.missed) }
    Metric.FOCUS -> listOf(g.sumOf { it.focusMin }, 0, 0)
    // 每晚睡眠分钟数，合并时取平均
    Metric.NIGHT -> g.mapNotNull { nights[it.day] }.let { n -> listOf(if (n.isEmpty()) 0 else n.sumOf { it.minutes } / n.size, 0, 0) }
}

internal fun List<Count>.sum(): Count = fold(Count()) { a, b -> Count(a.onTime + b.onTime, a.late + b.late, a.missed + b.missed, a.leave + b.leave, a.moved + b.moved) }

private val counts = listOf(2, 4, 5, 6, 8, 10, 12, 15, 20, 25, 30, 40, 50, 60, 80, 100, 150, 200, 300)
private val minutes = listOf(30, 60, 120, 180, 240, 300, 360, 480, 600, 900, 1200, 1800, 2400, 3600, 6000)

/** 纵轴最大值取整。 */
internal fun niceMax(peaks: List<Peak>, metric: Metric): Int {
    val n = peaks.maxOfOrNull { it.total } ?: 0
    return (if (metric == Metric.ATTEND) counts else minutes).firstOrNull { it >= n } ?: n
}

private const val COLS = 196
private const val PAD = 24f

/** 第 [i] 个点的画布横坐标。 */
internal fun peakX(i: Float, n: Int): Float = PAD + (WORLD_WIDTH - PAD * 2) * (i + .5f) / n

/** 横坐标对应的数据点。 */
internal fun peakAt(x: Float, n: Int): Int = floor((x * WORLD_WIDTH - PAD) / (WORLD_WIDTH - PAD * 2) * n).toInt().coerceIn(0, n - 1)

/** 三层山脊在各列的高度，点之间平滑插值，数据点处精确。 */
private class Shape(peaks: List<Peak>, metric: Metric) {
    val rows: Array<FloatArray>

    init {
        val max = niceMax(peaks, metric).toFloat()
        val n = peaks.size
        rows = Array(3) { layer ->
            val at = FloatArray(n) { i -> peaks[i].parts.take(layer + 1).sum() / max }
            FloatArray(COLS) { c ->
                if (n == 0) return@FloatArray 0f
                val p = (WORLD_WIDTH * c / (COLS - 1) - PAD) / (WORLD_WIDTH - PAD * 2) * n - .5f
                val i = floor(p).toInt()
                val f = p - i
                lerp(at[i.coerceIn(0, n - 1)], at[(i + 1).coerceIn(0, n - 1)], f * f * (3 - 2 * f))
            }
        }
    }
}

private class Sky(val a: Color, val b: Color, val c: Color)

private val skies = listOf(
    Sky(Color(0xFFC2D8E0), Color(0xFFE8EEF1), Color(0xFFF8E7D8)),
    Sky(Color(0xFFC9DEE5), Color(0xFFEEF2F4), Color(0xFFFCEDDE)),
    Sky(Color(0xFF0A131D), Color(0xFF1B3140), Color(0xFF2F4954)),
)

private val Ridge = Color(0xFF7FA0A8)

internal val Foot = Color(0xFF0B353D)
private val FootNight = Color(0xFF0E1B25)

/**
 * [base] 山脚到顶边的像素，[tall] 最高的山高，[sunTop] 太阳默认高度。
 */
@Composable
internal fun Hills(peaks: List<Peak>, metric: Metric, picked: Int?, base: () -> Float, tall: Dp, sunTop: Dp, modifier: Modifier = Modifier) {
    val shape = remember(peaks) { Shape(peaks, metric) }
    // 数据变化时从当前形状过渡
    var from by remember { mutableStateOf<Array<FloatArray>?>(null) }
    var to by remember { mutableStateOf<Array<FloatArray>?>(null) }
    val t = remember { Animatable(0f) }
    LaunchedEffect(shape) {
        val a = from
        val b = to
        from = if (a == null || b == null) Array(3) { FloatArray(COLS) } else Array(3) { l -> FloatArray(COLS) { c -> lerp(a[l][c], b[l][c], t.value) } }
        to = shape.rows
        t.snapTo(0f)
        t.animateTo(1f, spring(.78f, 130f, .001f))
    }
    val night by animateFloatAsState(if (metric == Metric.NIGHT) 1f else 0f, tween(700), label = "night")
    val noon by animateFloatAsState(if (metric == Metric.FOCUS) 1f else 0f, tween(600), label = "noon")
    val use by animateFloatAsState(if (metric == Metric.USE) 1f else 0f, tween(500), label = "use")
    val down by animateFloatAsState(if (picked != null) 1f else 0f, spring(.82f, 150f), label = "down")
    val count = peaks.size
    val spot = remember { Animatable(count - 1f) }
    LaunchedEffect(picked, count) { if (picked != null) if (down < .05f) spot.snapTo(picked.toFloat()) else spot.animateTo(picked.toFloat(), spring(.86f, 420f)) }
    val mesh = remember { List(3) { RidgeMesh(COLS) } }

    Canvas(modifier) {
        val k = size.width / WORLD_WIDTH
        val foot = base() / k
        val h = tall.toPx() / k
        fun mix(x: Color, y: Color, z: Color) = lerp(lerp(x, y, noon), z, night)
        val a = from
        val b = to
        fun at(layer: Int, x: Float): Float {
            if (a == null || b == null) return 0f
            val p = (x / WORLD_WIDTH * (COLS - 1)).coerceIn(0f, COLS - 1f)
            val i = p.toInt().coerceAtMost(COLS - 2)
            return lerp(lerp(a[layer][i], a[layer][i + 1], p - i), lerp(b[layer][i], b[layer][i + 1], p - i), t.value).coerceAtLeast(0f)
        }
        scale(k, k, pivot = Offset.Zero) {
            drawRect(
                Brush.verticalGradient(
                    0f to mix(skies[0].a, skies[1].a, skies[2].a), .5f to mix(skies[0].b, skies[1].b, skies[2].b), 1f to mix(skies[0].c, skies[1].c, skies[2].c),
                    startY = 0f, endY = foot,
                ),
                size = Size(WORLD_WIDTH, size.height / k),
            )
            if (night > 0f) for (i in 0 until 26) {
                drawCircle(Palette.Moon, .6f + (i * 7 % 5) * .16f, Offset(i * 137.5f % WORLD_WIDTH, 24f + i * 61.8f % (foot * .62f)), alpha = night * (.25f + (i * 13 % 10) * .05f))
            }
            // 最大值参考线
            drawLine(
                lerp(Palette.Ink, Palette.OnNight, night), Offset(PAD, foot - h), Offset(WORLD_WIDTH - PAD, foot - h), 1f,
                StrokeCap.Round, PathEffect.dashPathEffect(floatArrayOf(.1f, 6f)), alpha = .30f,
            )
            val idle = Offset(WORLD_WIDTH * .80f, sunTop.toPx() / k)
            val x = peakX(spot.value, count.coerceAtLeast(1))
            val r = lerp(lerp(30f, 22f, night), 12f, down)
            val top = foot - at(2, x) * h
            val sun = Offset(lerp(idle.x, x, down), lerp(idle.y, top - r - 3f, down * down * (3 - 2 * down)))
            drawCircle(lerp(Palette.Sun, Palette.Moon, night), r, sun)

            val end = lerp(Foot, FootNight, night)
            // 应用视图的中间层为“其他”
            val tops = listOf(lerp(Ink.OnTime, SleepLook.Night.asleep, night), lerp(Ink.Late, Ridge, use), Ink.Missed)
            for (l in 2 downTo 0) {
                // 没有数据的层沉到下层之后，避免露边
                mesh[l].draw(this, foot + 6f, tops[l], if (l == 0) end else lerp(tops[l], end, .35f), soft = .6f / k) { cx ->
                    val v = at(l, cx)
                    val own = if (l == 0) 1f else ((v - at(l - 1, cx)) * h / 3f).coerceIn(0f, 1f)
                    foot - v * h + (1 - own) * 3f
                }
            }
            if (down > .01f) drawLine(Color.White, Offset(x, sun.y + r + 2f), Offset(x, foot), 1.2f, alpha = .55f * down)
        }
    }
}

/** 今天页的缩略图。 */
@Composable
internal fun HillsThumb(week: Report, today: LocalDate, modifier: Modifier) {
    val shape = remember(week, today) { Shape(peaks(week, Metric.ATTEND, today), Metric.ATTEND) }
    val grow = remember { Animatable(0f) }
    LaunchedEffect(Unit) { grow.animateTo(1f, spring(.75f, 90f, .001f)) }
    val mesh = remember { List(3) { RidgeMesh(COLS) } }
    Canvas(modifier.clearAndSetSemantics {}) {
        val k = size.width / WORLD_WIDTH
        val end = size.height / k
        val foot = end * .84f
        scale(k, k, pivot = Offset.Zero) {
            drawRect(Brush.verticalGradient(listOf(skies[0].a, skies[0].b, skies[0].c), 0f, foot), size = Size(WORLD_WIDTH, end))
            drawCircle(Palette.Sun, 20f, Offset(WORLD_WIDTH * .88f, end * .24f))
            val tops = listOf(Ink.OnTime, Ink.Late, Ink.Missed)
            for (l in 2 downTo 0) mesh[l].draw(this, end, tops[l], if (l == 0) Foot else lerp(tops[l], Foot, .35f), soft = .6f / k) { x ->
                val c = (x / WORLD_WIDTH * (COLS - 1)).roundToInt().coerceIn(0, COLS - 1)
                val own = if (l == 0) 1f else ((shape.rows[l][c] - shape.rows[l - 1][c]) * 20f).coerceIn(0f, 1f)
                foot - shape.rows[l][c] * foot * .72f * grow.value + (1 - own) * 6f
            }
        }
    }
}

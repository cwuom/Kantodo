package moe.ouom.kantodo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import moe.ouom.kantodo.core.Forest
import moe.ouom.kantodo.core.Tree
import moe.ouom.kantodo.ui.focus.TreeArt

/** 画布宽固定 390，绘制时按屏幕宽度缩放。 */
const val WORLD_WIDTH = 390f
private const val DEEP = 2200f
private const val COLUMNS = 99

/** 山脊在各横坐标的高度，由路径采样得到。 */
private class Heights(private val y: FloatArray) {
    /** 超出画布的部分镜像延续，镜头平移时保持连续。 */
    fun at(x: Float): Float {
        val w = WORLD_WIDTH
        var t = x % (2 * w)
        if (t < 0) t += 2 * w
        if (t > w) t = 2 * w - t
        val i = t.toInt().coerceIn(0, y.size - 2)
        return y[i] + (y[i + 1] - y[i]) * (t - i)
    }

    fun moved(dx: Float, dy: Float) = Heights(FloatArray(y.size) { at(it + dx) + dy })

    companion object {
        fun of(curve: String): Heights {
            val path = PathParser().parsePathString(curve).toPath()
            val m = PathMeasure().apply { setPath(path, false) }
            val out = FloatArray(WORLD_WIDTH.toInt() + 1)
            val n = 1600
            var last = m.getPosition(0f)
            for (k in 1..n) {
                val p = m.getPosition(m.length * k / n)
                for (x in kotlin.math.ceil(last.x).toInt()..floor(p.x).toInt()) if (x in out.indices) {
                    val f = if (p.x == last.x) 0f else (x - last.x) / (p.x - last.x)
                    out[x] = last.y + (p.y - last.y) * f
                }
                last = p
            }
            out[out.lastIndex] = m.getPosition(m.length).y
            return Heights(out)
        }
    }
}

private class Layer(val heights: Heights, top: Long, bottom: Long, val base: Float) {
    val top = Color(top)
    val bottom = Color(bottom)
}

/** 一页的风景。[fromBottom] 的图层以屏幕底部为基准。 */
private class Scene(val sky: List<Pair<Float, Color>>, val layers: List<Layer>, val fromBottom: Boolean = false)

private object Scenes {
    private fun sky(vararg s: Pair<Float, Long>) = s.map { it.first to Color(it.second) }

    private val far = Heights.of("M0 176 C28 160 44 168 70 148 C92 131 104 138 124 154 C150 174 168 150 196 139 C216 131 230 146 252 152 C282 160 300 136 326 130 C350 125 370 142 390 138")
    private val mid = Heights.of("M0 214 C30 206 52 186 82 190 C112 194 124 212 154 208 C186 203 204 172 238 170 C268 168 282 196 312 198 C342 200 364 182 390 178")
    private val near = Heights.of("M0 240 C40 222 66 236 102 246 C140 256 168 236 204 232 C244 228 268 250 306 246 C338 243 362 226 390 222")
    private val front = Heights.of("M0 626 C40 608 66 622 102 632 C140 642 168 622 204 618 C244 614 268 636 306 632 C338 629 362 612 390 608")

    val today = Scene(
        sky(0f to 0xFFC4DAE2, 187f to 0xFFE8EFF2, 340f to 0xFFF8E9DC, 844f to 0xFFF8E9DC),
        listOf(
            Layer(far, 0xFF97B7BB, 0xFFDADEE0, 340f), Layer(mid, 0xFF55848B, 0xFFA3C1C4, 340f),
            Layer(near, 0xFF18454D, 0xFF44747C, 340f), Layer(front.moved(0f, -290f), 0xFF113B42, 0xFF24535B, 520f),
        ),
    )
    val plan = Scene(
        sky(0f to 0xFFC9DEE5, 120f to 0xFFEDF2F4, 260f to 0xFFFCEDE0, 844f to 0xFFFCEDE0),
        listOf(
            Layer(far.moved(210f, -8f), 0xFFADC8CB, 0xFFE3E7E9, 300f), Layer(mid.moved(170f, -18f), 0xFF77A0A5, 0xFFB6D0D2, 300f),
            Layer(near.moved(120f, -16f), 0xFF3A6A72, 0xFF669298, 300f), Layer(front.moved(90f, -320f), 0xFF1F4E56, 0xFF35646C, 480f),
        ),
    )
    val focus = Scene(
        sky(0f to 0xFFC7DBE2, 287f to 0xFFEAF0F2, 506f to 0xFFF8E8DA, 844f to 0xFFF8E8DA),
        listOf(
            Layer(far.moved(0f, 294f), 0xFF9FBDC0, 0xFFD2D6D8, 844f), Layer(mid.moved(0f, 306f), 0xFF5F8C93, 0xFF8CAEB2, 844f),
            Layer(Heights.of("M0 566 C34 548 58 560 92 544 C128 528 150 556 186 560 C226 564 250 536 288 540 C326 544 356 566 390 556"), 0xFF285B64, 0xFF44747C, 844f),
            Layer(front, 0xFF113B42, 0xFF0B282D, 844f),
        ),
        fromBottom = true,
    )
    val sleep = Scene(
        sky(0f to 0xFF0A131D, 248f to 0xFF1B3140, 400f to 0xFF2C4650, 844f to 0xFF2C4650),
        listOf(
            Layer(far.moved(0f, 140f), 0xFF34505A, 0xFF233B46, 560f), Layer(mid.moved(0f, 120f), 0xFF1D343F, 0xFF142631, 560f),
            Layer(front.moved(0f, -260f), 0xFF11212B, 0xFF0C1720, 560f), Layer(front.moved(140f, -190f), 0xFF0C1720, 0xFF0C1720, 560f),
        ),
    )
    val all = listOf(today, plan, focus, sleep)

    val focusArc: Path = PathParser().parsePathString("M34 486 Q195 246 356 486").toPath()
    val sleepArc: Path = PathParser().parsePathString("M49 312 A146 146 0 0 1 341 312").toPath()
}

private val dots = Stroke(1.6f, cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(.1f, 7.5f)))

/** 树的位置，[back] 在后方山脊上，尺寸较小。 */
private class Spot(val x: Float, val back: Boolean = false, val scale: Float = 1f)

/** 新树在前，正中留给生长中的树。 */
private val spots = listOf(
    Spot(312f), Spot(76f), Spot(268f, back = true), Spot(122f, back = true), Spot(358f, scale = .86f), Spot(30f, scale = .9f),
    Spot(334f, back = true), Spot(50f, back = true), Spot(214f, back = true, scale = .8f), Spot(176f, back = true, scale = .9f),
    Spot(276f, scale = .62f), Spot(112f, scale = .66f), Spot(376f, back = true), Spot(14f, back = true, scale = .9f),
)

class Planted internal constructor(val tree: Tree, internal val index: Int, internal val image: ImageBitmap, internal val height: Float)

/** 各页传给背景的参数，只在绘制阶段读取，不触发重组。 */
@Stable
class WorldState {
    /** 白天的进度，决定太阳高度。 */
    var day by mutableFloatStateOf(0f)

    /** 夜晚的进度。 */
    var night by mutableFloatStateOf(0f)

    /** 进场动画进度。 */
    var rise: () -> Float by mutableStateOf({ 1f })

    /** 纸面上沿的像素位置，未测量时为极大值。 */
    var todayPaper: () -> Float by mutableStateOf({ Float.MAX_VALUE })
    var planPaper: () -> Float by mutableStateOf({ Float.MAX_VALUE })

    var sleepScroll: () -> Float by mutableStateOf({ 0f })

    /** 专注状态的过渡，0 到 1。 */
    var running: () -> Float by mutableStateOf({ 0f })

    /** 本轮专注的进度，决定太阳位置。 */
    var progress: () -> Float by mutableStateOf({ .16f })

    /** 未专注时山体的上移量，画布单位。 */
    var lift by mutableFloatStateOf(178f)

    var forest by mutableStateOf<List<Planted>>(emptyList())

    /** 最新一棵树的生长进度。 */
    var pop: () -> Float by mutableStateOf({ 1f })

    /** 生长中的树，[grown] 为大小。 */
    var growing by mutableStateOf<TreeArt?>(null)
    var grown: () -> Float by mutableStateOf({ 0f })

    /** 点击树的晃动进度。 */
    var shake: () -> Float by mutableStateOf({ 0f })

    /** 预渲染最近的树并放置。耗时，需在后台线程调用。 */
    fun plant(trees: List<Tree>, k: Float, height: Float): List<Planted> = trees.sortedBy { it.startedAt }.withIndex().toList().takeLast(spots.size).reversed().map { (n, t) ->
        // 位置固定，满后替换最早的
        val i = n % spots.size
        val s = spots[i]
        val g = Forest.size(t.spentMs)
        // 矮屏幕上适当缩小
        val room = ((height - 520f) / 300f).coerceIn(.5f, 1f)
        val h = (30f + 104f * g) * s.scale * room * if (s.back) .62f else 1f
        Planted(t, i, TreeArt(t.species, t.id.hashCode()).image(h * k, g), h)
    }

    /** 命中测试，坐标为画布单位。 */
    fun treeAt(x: Float, y: Float, height: Float): Planted? = forest.filter { p ->
        val s = spots[p.index]
        val base = ground(s.x, height, s.back)
        kotlin.math.abs(x - s.x) < (p.height * .4f).coerceAtLeast(20f) && y in base - p.height - 12f..base + 12f
    }.minByOrNull { kotlin.math.abs(x - spots[it.index].x) }

    /** 树顶位置，用于放置说明。 */
    fun topOf(p: Planted, height: Float): Offset = spots[p.index].let { Offset(it.x, ground(it.x, height, it.back) - p.height) }

    internal fun ground(x: Float, height: Float, back: Boolean): Float =
        Scenes.focus.layers[if (back) 2 else 3].heights.at(x) + height - 844f - lift * (1 - running())
}

/** 生长中的树高，画布单位。 */
fun growingHeight(grown: Float) = 36f + 262f * grown

/** 四页共用的背景：早晨、正午、黄昏、夜晚。切页时镜头右移，各元素连续插值。 */
@Composable
fun World(world: WorldState, pos: () -> Float, modifier: Modifier = Modifier) {
    val ridges = remember { List(4) { RidgeMesh() } }
    Canvas(modifier) {
        val p = pos().coerceIn(-.3f, 3.3f)
        val a = floor(p).toInt().coerceIn(0, 2)
        val f = (p - a).coerceIn(0f, 1f)
        val k = size.width / WORLD_WIDTH
        val height = size.height / k
        val run = world.running()
        val lift = world.lift * (1 - run)
        val one = Scenes.all[a]
        val two = Scenes.all[a + 1]
        fun shift(s: Scene) = if (s.fromBottom) height - 844f - lift else 0f
        val sa = shift(one)
        val sb = shift(two)
        val scroll = world.sleepScroll() * .5f * weight(p, Tab.SLEEP)
        // 视差
        fun ridge(i: Int, x: Float): Float {
            val pan = 46f + 44f * i
            return mix(one.layers[i].heights.at(x + pan * (p - a)) + sa, two.layers[i].heights.at(x + pan * (p - a - 1)) + sb, f)
        }

        scale(k, k, pivot = Offset.Zero) {
            drawRect(
                Brush.verticalGradient(
                    *Array(4) { i -> mix(one.sky[i].first, two.sky[i].first, f) / DEEP to lerp(one.sky[i].second, two.sky[i].second, f) },
                    startY = 0f, endY = DEEP,
                ),
                size = Size(WORLD_WIDTH, height),
            )
            translate(top = -scroll / k) {
                arcs(p, height, lift, run)
                bodies(world, p, height, lift, run)
                val rise = if (p < 1f) (1f - world.rise()) * (1f - p) else 0f
                for (i in 0..3) {
                    val la = one.layers[i]
                    val lb = two.layers[i]
                    ridges[i].draw(this, mix(la.base + sa, lb.base + sb, f), lerp(la.top, lb.top, f), lerp(la.bottom, lb.bottom, f), soft = .6f / k) { x ->
                        ridge(i, x) + rise * (18f + 16f * i)
                    }
                    val near = weight(p, Tab.FOCUS)
                    if (i >= 2 && near > .02f) {
                        val pan = 46f + 44f * i
                        trees(world, i == 2, near, k) { x0 -> Offset(x0 - pan * (p - 2f), ridge(i, x0 - pan * (p - 2f))) }
                    }
                }
            }
        }
    }
}

/**
 * 每列四个顶点：山脊外侧（透明，抗锯齿）、山脊、渐变终点、底部。
 */
internal class RidgeMesh(private val columns: Int = COLUMNS) {
    private val xy = FloatArray(columns * 8)
    private val argb = IntArray(columns * 4)
    private val index = ShortArray((columns - 1) * 18).also { out ->
        var n = 0
        for (c in 0 until columns - 1) for (row in 0..2) {
            val a = c * 4 + row
            for (v in intArrayOf(a, a + 1, a + 4, a + 1, a + 5, a + 4)) out[n++] = v.toShort()
        }
    }
    private val paint = android.graphics.Paint().apply { color = android.graphics.Color.WHITE }

    inline fun draw(scope: DrawScope, end: Float, from: Color, to: Color, soft: Float, height: (Float) -> Float) {
        var top = Float.MAX_VALUE
        for (c in 0 until columns) {
            val x = WORLD_WIDTH * c / (columns - 1)
            val y = height(x)
            if (y < top) top = y
            for (row in 0..3) xy[c * 8 + row * 2] = x
            xy[c * 8 + 3] = y
        }
        fill(top, end.coerceAtLeast(top + 20f), from, to, soft)
        scope.drawContext.canvas.nativeCanvas.drawVertices(android.graphics.Canvas.VertexMode.TRIANGLES, xy.size, xy, 0, null, 0, argb, 0, index, 0, index.size, paint)
    }

    fun fill(top: Float, base: Float, from: Color, to: Color, soft: Float) {
        val last = to.toArgb()
        for (c in 0 until columns) {
            val y = xy[c * 8 + 3]
            val t = ((y - top) / (base - top)).coerceIn(0f, 1f)
            val color = Color(mix(from.red, to.red, t), mix(from.green, to.green, t), mix(from.blue, to.blue, t)).toArgb()
            xy[c * 8 + 1] = y - soft
            xy[c * 8 + 3] = y + soft
            xy[c * 8 + 5] = maxOf(base, y + soft)
            xy[c * 8 + 7] = DEEP
            argb[c * 4] = color and 0x00FFFFFF
            argb[c * 4 + 1] = color
            argb[c * 4 + 2] = last
            argb[c * 4 + 3] = last
        }
    }
}

/** 山脊上的树，[place] 返回横坐标对应的位置。 */
private fun DrawScope.trees(world: WorldState, back: Boolean, near: Float, k: Float, place: (Float) -> Offset) {
    val show = ((near - .25f) / .5f).coerceIn(0f, 1f)
    if (show == 0f) return
    for (p in world.forest) {
        val s = spots[p.index]
        if (s.back != back) continue
        val base = place(s.x)
        val size = if (p.index == 0) world.pop() else 1f
        withTransform({
            translate(base.x, base.y + 2.5f)
            scale(size / k, size / k, pivot = Offset.Zero)
        }) { drawImage(p.image, Offset(-p.image.width / 2f, -p.image.height.toFloat()), alpha = show) }
    }
    val art = world.growing
    if (back || art == null) return
    val base = place(195f) + Offset(0f, 3f)
    val g = world.grown()
    val tall = growingHeight(g) * show
    val shake = world.shake()
    val sway = if (shake in .001f..1f) sin(shake * 22f) * 2.6f * (1 - shake) else 0f
    with(art) { draw(base, tall, g, sway) }
    if (shake in .001f..1f && g > .06f) for (i in 0 until 9) {
        val x = base.x + (i * 37 % 100 / 100f - .5f) * tall * .8f + sin(shake * 9f + i) * 9f
        val y = base.y - tall * (.45f + i * 23 % 40 / 100f) * (1 - shake) - 4f * (1 - shake)
        drawOval(art.leafColor(i), Offset(x, y), Size(5.5f, 3.6f), alpha = (1 - shake) * 1.6f.coerceAtMost(1f))
    }
}

private fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun weight(p: Float, tab: Tab) = (1f - kotlin.math.abs(p - tab.ordinal)).coerceIn(0f, 1f)

private fun DrawScope.arcs(p: Float, height: Float, lift: Float, run: Float) {
    val focus = weight(p, Tab.FOCUS)
    if (focus > .3f && run > .01f) translate(top = height - 844f - lift * .6f) {
        drawPath(Scenes.focusArc, Palette.Ink, alpha = .34f * (focus - .3f) / .7f * run, style = dots)
    }
    val sleep = weight(p, Tab.SLEEP)
    if (sleep > .3f) drawPath(Scenes.sleepArc, Color(0xFFEFE7D3), alpha = .34f * (sleep - .3f) / .7f, style = dots)
}

private fun DrawScope.bodies(world: WorldState, p: Float, height: Float, lift: Float, run: Float) {
    val q = world.progress().coerceIn(0f, 1f)
    val r = 1 - q
    val down = height - 844f - lift * .6f
    val arc = Offset(r * r * 34 + 2 * r * q * 195 + q * q * 356, r * r * 486 + 2 * r * q * 246 + q * q * 486 + down)
    val suns = listOf(
        Offset(216f, 62f + 136f * world.day.coerceIn(0f, 1f).pow(2.6f)),
        Offset(222f, 52f),
        Offset(mix(292f, arc.x, run), mix(206f, arc.y, run)),
        Offset(372f, 620f),
    )
    val a = floor(p).toInt().coerceIn(0, 2)
    val f = (p - a).coerceIn(0f, 1f)
    drawCircle(Palette.Sun, 33f, Offset(mix(suns[a].x, suns[a + 1].x, f), mix(suns[a].y, suns[a + 1].y, f * f * (3 - 2 * f))))
    if (p > 2.02f) {
        val angle = PI * (1 + world.night.coerceIn(0f, 1f))
        val end = Offset(195f + 146f * cos(angle).toFloat(), 312f + 146f * sin(angle).toFloat())
        val m = (p - 2f).coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
        drawCircle(Palette.Moon, 19f, Offset(mix(40f, end.x, m), mix(560f, end.y, m)))
    }
}

/** 列表下的纸面，今天和计划共用。独立图层，滚动时不重绘背景。 */
@Composable
fun Paper(world: WorldState, pos: () -> Float, sunk: () -> Float, modifier: Modifier = Modifier) = Canvas(modifier) {
    val low = size.height + 60.dp.toPx()
    val up = mix(world.todayPaper().coerceAtMost(low), world.planPaper().coerceAtMost(low), pos().coerceIn(0f, 1f))
    val y = mix(up, low, sunk()).coerceAtLeast(0f)
    if (y >= size.height) return@Canvas
    val r = 34.dp.toPx() * (y / 80.dp.toPx()).coerceIn(0f, 1f)
    drawRoundRect(Palette.Paper, Offset(0f, y), Size(size.width, size.height - y + r), CornerRadius(r))
}

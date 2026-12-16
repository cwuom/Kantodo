package moe.ouom.kantodo.ui.focus

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random
import moe.ouom.kantodo.core.Species

/** 树的外观参数，颜色分暗、中、亮三层。 */
private class Look(
    val trunk: Long,
    val dark: Long,
    val mid: Long,
    val light: Long,
    /** 树干高度、枝条张角和逐级缩短的比例。 */
    val stem: Float,
    val spread: Float,
    val shrink: Float,
    val leaf: Float,
    /** 叶团的纵向压缩比例。 */
    val flat: Float,
    /** 枝条向上弯曲的程度。 */
    val upright: Float,
)

private val looks = mapOf(
    Species.CAMPHOR to Look(0xFF3B3029, 0xFF034C52, 0xFF0C767B, 0xFF50A9A9, .34f, 36f, .74f, .150f, .92f, .12f),
    Species.CHERRY to Look(0xFF4B3538, 0xFFC27884, 0xFFE3A3A8, 0xFFF8D6D0, .30f, 44f, .76f, .140f, .86f, .04f),
    Species.MAPLE to Look(0xFF40302A, 0xFF8A2E1D, 0xFFBF4C2C, 0xFFE8875A, .32f, 40f, .74f, .145f, .66f, .10f),
    Species.GINKGO to Look(0xFF4A4034, 0xFFB07F26, 0xFFD9AA3F, 0xFFF3D782, .36f, 25f, .78f, .125f, 1f, .34f),
)

/** 由种子决定形状的树，生长时枝条逐级伸出。 */
class TreeArt(val species: Species, seed: Int) {
    private class Twig(val turn: Float, val length: Float, val birth: Float, val leaf: Float, val kids: List<Twig>)
    private class Blob(val x: Float, val y: Float, val r: Float)

    private val look = looks.getValue(species)
    private val root: Twig = Random(seed).let { r -> twig(r, 0, look.stem, 0f) }
    private val unit: Float

    init {
        val full = Shape().also { walk(root, 0f, 0f, 0f, .05f, 1f, 0, it) }
        unit = 1f / -(full.blobs.minOf { it.y - it.r })
    }

    private fun twig(r: Random, depth: Int, length: Float, turn: Float): Twig {
        val count = when (depth) { 0 -> 3; 1 -> 3; 2 -> 2 + r.nextInt(2); 3 -> 2; else -> 0 }
        val kids = List(count) { i ->
            val side = if (count == 1) 0f else i * 2f / (count - 1) - 1f
            twig(r, depth + 1, length * look.shrink * (.86f + r.nextFloat() * .26f), side * look.spread + (r.nextFloat() - .5f) * 16f)
        }
        return Twig(turn, length, BIRTHS[depth], look.leaf * (.82f + r.nextFloat() * .36f) * (if (depth < 2) .9f else 1f), kids)
    }

    private class Shape {
        val blobs = ArrayList<Blob>(96)
        val lines = ArrayList<FloatArray>(96)
    }

    private fun walk(t: Twig, x: Float, y: Float, angle: Float, width: Float, grown: Float, depth: Int, out: Shape) {
        val g = smooth((grown - t.birth) / SPAN)
        if (g <= 0f) return
        val a = (angle + t.turn) * (1 - look.upright * (depth * .3f))
        val rad = a * 0.017453292f
        val l = t.length * g
        val x2 = x + sin(rad) * l
        val y2 = y - cos(rad) * l
        out.lines += floatArrayOf(x, y, x2, y2, width * (.5f + .5f * g))
        t.kids.forEach { walk(it, x2, y2, a, width * .62f, grown, depth + 1, out) }
        val covered = t.kids.firstOrNull()?.let { smooth((grown - it.birth) / SPAN) } ?: 0f
        val r = t.leaf * g * (if (depth == 0) 1f - covered else 1f - .25f * covered)
        if (r > .004f) out.blobs += Blob(x2, y2, r)
    }

    /** [base] 为树根，[height] 为当前高度，[grown] 为生长进度。 */
    fun DrawScope.draw(base: Offset, height: Float, grown: Float, sway: Float = 0f) {
        val s = Shape().also { walk(root, 0f, 0f, 0f, .05f, grown, 0, it) }
        if (s.lines.isEmpty()) return
        val tall = -min(s.blobs.minOfOrNull { it.y - it.r } ?: -.1f, -.1f)
        val k = height / tall
        val canopy = smooth((grown - .015f) / .07f)
        fun at(x: Float, y: Float) = Offset(base.x + x * k, base.y + y * k)
        rotate(sway, base) {
            val middle = s.blobs.sumOf { it.y.toDouble() }.toFloat() / s.blobs.size.coerceAtLeast(1)
            if (canopy > 0f) s.blobs.forEach { b -> blob(Color(look.dark), at(b.x + b.r * .16f, b.y + b.r * .30f), b.r * k * canopy) }
            s.lines.forEach { l -> drawLine(Color(look.trunk), at(l[0], l[1]), at(l[2], l[3]), l[4] * k * unit.coerceAtMost(1.2f) * (1.5f - .5f * grown), StrokeCap.Round) }
            if (canopy > 0f) {
                s.blobs.forEach { b -> blob(Color(look.mid), at(b.x - b.r * .04f, b.y - b.r * .05f), b.r * .9f * k * canopy) }
                // 光源在左上方
                s.blobs.forEach { b -> if (b.y - b.x * .5f < middle + .03f) blob(Color(look.light), at(b.x - b.r * .26f, b.y - b.r * .32f), b.r * .52f * k * canopy) }
            }
            if (canopy < 1f) sprout(at(s.lines[0][2], s.lines[0][3]), height * .42f * (1 - canopy))
        }
    }

    private fun DrawScope.blob(color: Color, c: Offset, r: Float) = drawOval(color, Offset(c.x - r, c.y - r * look.flat), Size(r * 2, r * 2 * look.flat))

    /** 幼苗的子叶。 */
    private fun DrawScope.sprout(tip: Offset, size: Float) {
        val leaf = Path().apply {
            moveTo(tip.x, tip.y)
            quadraticTo(tip.x + size * .35f, tip.y - size * .62f, tip.x + size, tip.y - size * .34f)
            quadraticTo(tip.x + size * .62f, tip.y + size * .16f, tip.x, tip.y)
            close()
        }
        drawPath(leaf, Color(look.mid))
        val mirror = Path().apply {
            moveTo(tip.x, tip.y)
            quadraticTo(tip.x - size * .26f, tip.y - size * .72f, tip.x - size * .86f, tip.y - size * .56f)
            quadraticTo(tip.x - size * .66f, tip.y + size * .02f, tip.x, tip.y)
            close()
        }
        drawPath(mirror, Color(look.light))
    }

    /** 渲染成位图缓存，树根在底边中点。 */
    fun image(height: Float, grown: Float): ImageBitmap {
        val w = (height * ASPECT).toInt().coerceAtLeast(1)
        val h = (height * 1.08f).toInt().coerceAtLeast(1)
        val bitmap = ImageBitmap(w, h)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, Canvas(bitmap), Size(w.toFloat(), h.toFloat())) {
            draw(Offset(w / 2f, h.toFloat()), height, grown)
        }
        // 硬件位图，避免重复上传
        return bitmap.asAndroidBitmap().copy(Bitmap.Config.HARDWARE, false)?.asImageBitmap() ?: bitmap
    }

    fun leafColor(i: Int) = Color(listOf(look.mid, look.light, look.dark)[i % 3])

    companion object {
        const val ASPECT = 1.5f
        private const val SPAN = .3f
        private val BIRTHS = floatArrayOf(-.28f, .02f, .12f, .27f, .44f)
        private fun smooth(t: Float): Float = t.coerceIn(0f, 1f).let { it * it * (3 - 2 * it) }
    }
}

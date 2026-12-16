package moe.ouom.kantodo.ui

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser

/** 画布宽固定 390，绘制时按屏幕宽度缩放。 */
private const val W = 390f
private const val DEEP = 1600f

/** 山脊，颜色从山顶渐变到 [base]，以下保持不变。 */
private class Ridge(ridge: String, top: Long, bottom: Long, base: Float) {
    val path: Path = PathParser().parsePathString("$ridge V$DEEP H0Z").toPath()
    val brush = Brush.verticalGradient(listOf(Color(top), Color(bottom)), startY = path.getBounds().top, endY = base)
}

private fun sky(end: Float, vararg stops: Pair<Float, Long>) =
    Brush.verticalGradient(*stops.map { it.first to Color(it.second) }.toTypedArray(), startY = 0f, endY = end)

/** [shift] 使不同高度的屏幕上山脚位置一致。 */
private inline fun DrawScope.scene(designHeight: Float?, block: DrawScope.(shift: Float) -> Unit) {
    val k = size.width / W
    val shift = if (designHeight == null) 0f else size.height / k - designHeight
    scale(k, k, pivot = Offset.Zero) { block(shift) }
}

private fun DrawScope.ridge(r: Ridge, dy: Float) = translate(top = dy) { drawPath(r.path, r.brush) }

private object Ash {
    val sky = sky(844f, 0f to 0xFF0F0F0F, .7f to 0xFF2E2E2E, 1f to 0xFF4A4A4A)
    val ridges = listOf(
        Ridge("M0 486 C40 470 62 480 96 452 C124 429 142 438 170 458 C200 480 224 442 258 428 C286 417 304 440 332 446 C356 451 374 438 390 430", 0xFF5E5E5E, 0xFF474747, 844f),
        Ridge("M0 540 C28 524 44 532 70 512 C92 495 104 502 124 518 C150 538 168 514 196 503 C216 495 230 510 252 516 C282 524 300 500 326 494 C350 489 370 506 390 502", 0xFF474747, 0xFF303030, 844f),
        Ridge("M0 604 C30 596 52 576 82 580 C112 584 124 602 154 598 C186 593 204 562 238 560 C268 558 282 586 312 588 C342 590 364 572 390 568", 0xFF2D2D2D, 0xFF1D1D1D, 844f),
        Ridge("M0 672 C40 654 66 668 102 678 C140 688 168 668 204 664 C244 660 268 682 306 678 C338 675 362 658 390 654", 0xFF1B1B1B, 0xFF101010, 844f),
    )
}

/** 灰屏后的配色。 */
@Composable
fun GrayScene(modifier: Modifier = Modifier, moon: () -> Float = { 1f }) = Canvas(modifier) {
    scene(844f) { shift ->
        drawRect(Ash.sky, size = Size(W, 844f + shift.coerceAtLeast(0f)))
        moon().let { if (it > 0f) drawCircle(Color(0xFFE6E6E6), 35f, Offset(286f, 150f), alpha = it) }
        Ash.ridges.forEach { ridge(it, shift) }
    }
}

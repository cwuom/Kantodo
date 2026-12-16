package moe.ouom.kantodo.ui.glass

import android.content.Context
import android.graphics.BlurMaskFilter
import android.graphics.Paint
import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp

/** 系统关闭模糊或低于 Android 13 时为 false，使用不透明度更高的底色。 */
val LocalGlassEnabled = compositionLocalOf { true }

fun glassSupported(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 33 && Settings.Global.getInt(context.contentResolver, "disable_window_blurs", 0) == 0

/** 玻璃的背景内容，由 [backdropSource] 录制，[glass] 使用。 */
@Stable
class Backdrop {
    internal var layer: GraphicsLayer? = null
    internal var place: LayoutCoordinates? = null
    internal val origin: Offset get() = place?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
    internal val users = mutableSetOf<GlassNode>()
}

@Composable
fun rememberBackdrop(): Backdrop = remember { Backdrop() }

data class GlassStyle(
    /** 从左上到右下的三段底色。 */
    val top: Color,
    val middle: Color,
    val bottom: Color,
    /** 不支持着色器时的底色。 */
    val solid: Color,
    val rim: Float,
    val shadow: Color,
    val blur: Dp = 10.dp,
    val saturation: Float = 1.7f,
    val bezel: Dp = 20.dp,
    val bend: Dp = 26.dp,
) {
    companion object {
        private fun white(a: Float) = Color.White.copy(alpha = a)
        private val ice = Color(0xFFE2F0F4)

        val Paper = GlassStyle(white(.58f), white(.26f), white(.40f), Color(0xF2FAFCFD), .95f, Color(0x1F0E1F25))
        val Bright = Paper.copy(top = white(.70f), middle = white(.42f), bottom = white(.54f))
        val Mist = GlassStyle(white(.46f), white(.20f), white(.30f), Color(0xE6E9EEF1), .85f, Color(0x2E0E1F25))
        val MistDark = Mist.copy(solid = Color(0xE6285B64))
        val Night = GlassStyle(
            ice.copy(alpha = .24f), ice.copy(alpha = .08f), ice.copy(alpha = .15f),
            Color(0xF2223A47), .55f, Color(0x57000000),
        )
        val Gray = Night.copy(top = white(.22f), middle = white(.07f), bottom = white(.14f), solid = Color(0xF2303030), saturation = 1f)
        val Sheet = GlassStyle(
            Color(0xF5F7FBFD), Color(0xECF5F9FB), Color(0xF0F7FBFD), Color(0xFCF7FAFB), 1f, Color(0x3D0E1F25),
            blur = 22.dp, bezel = 26.dp, bend = 34.dp,
        )

        fun lerp(a: GlassStyle, b: GlassStyle, t: Float) = if (t <= 0f) a else if (t >= 1f) b else a.copy(
            top = lerp(a.top, b.top, t),
            middle = lerp(a.middle, b.middle, t),
            bottom = lerp(a.bottom, b.bottom, t),
            solid = lerp(a.solid, b.solid, t),
            shadow = lerp(a.shadow, b.shadow, t),
            rim = a.rim + (b.rim - a.rim) * t,
            saturation = a.saturation + (b.saturation - a.saturation) * t,
        )
    }
}

fun Modifier.backdropSource(backdrop: Backdrop): Modifier = this then SourceElement(backdrop)

/** 液态玻璃：背景模糊、边缘折射、底色和高光。背后有滚动内容时用 [redrawOn] 读取滚动位置以触发重绘。 */
fun Modifier.glass(
    backdrop: Backdrop,
    radius: Dp,
    style: GlassStyle,
    enabled: Boolean = true,
    redrawOn: () -> Any? = { null },
): Modifier = this then GlassElement(backdrop, radius, style, enabled, redrawOn)

private data class SourceElement(val backdrop: Backdrop) : ModifierNodeElement<SourceNode>() {
    override fun create() = SourceNode(backdrop)
    override fun update(node: SourceNode) = node.update(backdrop)
}

private class SourceNode(private var backdrop: Backdrop) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var layer: GraphicsLayer? = null

    override fun onAttach() {
        layer = requireGraphicsContext().createGraphicsLayer().also { backdrop.layer = it }
    }

    override fun onDetach() {
        layer?.let { requireGraphicsContext().releaseGraphicsLayer(it) }
        if (backdrop.layer === layer) backdrop.layer = null
        layer = null
    }

    fun update(new: Backdrop) {
        if (backdrop.layer === layer) backdrop.layer = null
        backdrop = new
        backdrop.layer = layer
        invalidateDraw()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        backdrop.place = coordinates
    }

    override fun ContentDrawScope.draw() {
        val target = layer ?: return drawContent()
        val scope = this
        target.record { scope.drawContent() }
        drawLayer(target)
        backdrop.users.forEach { it.invalidateDraw() }
    }
}

private data class GlassElement(
    val backdrop: Backdrop,
    val radius: Dp,
    val style: GlassStyle,
    val enabled: Boolean,
    val redrawOn: () -> Any?,
) : ModifierNodeElement<GlassNode>() {
    override fun create() = GlassNode(backdrop, radius, style, enabled, redrawOn)
    override fun update(node: GlassNode) = node.update(backdrop, radius, style, enabled, redrawOn)
}

internal class GlassNode(
    private var backdrop: Backdrop,
    private var radius: Dp,
    private var style: GlassStyle,
    private var enabled: Boolean,
    private var redrawOn: () -> Any?,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {
    private var layer: GraphicsLayer? = null

    /** 缩小的背景，模糊在其上进行，像素量为原来的 1/16。 */
    private var small: GraphicsLayer? = null
    private var smallBlur = 0f
    private var place: LayoutCoordinates? = null
    private var lens: Lens? = null
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var shadowBlur = 0f

    override fun onAttach() {
        val g = requireGraphicsContext()
        layer = g.createGraphicsLayer()
        small = g.createGraphicsLayer()
        backdrop.users += this
    }

    override fun onDetach() {
        backdrop.users -= this
        val g = requireGraphicsContext()
        layer?.let { g.releaseGraphicsLayer(it) }
        small?.let { g.releaseGraphicsLayer(it) }
        layer = null
        small = null
        smallBlur = 0f
        lens = null
    }

    fun update(backdrop: Backdrop, radius: Dp, style: GlassStyle, enabled: Boolean, redrawOn: () -> Any?) {
        this.backdrop.users -= this
        backdrop.users += this
        this.backdrop = backdrop
        this.radius = radius
        this.style = style
        this.enabled = enabled
        this.redrawOn = redrawOn
        invalidateDraw()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        place = coordinates
        invalidateDraw()
    }

    /** 由 GPU 计算的圆角矩形阴影。 */
    private fun ContentDrawScope.shadow() {
        val blur = 28.dp.toPx()
        if (blur != shadowBlur) {
            shadowBlur = blur
            shadowPaint.maskFilter = BlurMaskFilter(blur, BlurMaskFilter.Blur.NORMAL)
        }
        shadowPaint.color = style.shadow.toArgb()
        val down = 10.dp.toPx()
        val r = radius.toPx().coerceAtMost(size.minDimension / 2)
        drawContext.canvas.nativeCanvas.drawRoundRect(0f, down, size.width, size.height + down, r, r, shadowPaint)
    }

    override fun ContentDrawScope.draw() {
        val _ = redrawOn()
        shadow()
        val source = backdrop.layer
        val target = layer
        val mini = small
        if (enabled && Build.VERSION.SDK_INT >= 33 && source != null && target != null && mini != null) {
            val l = lens ?: Lens().also { lens = it }
            l.configure(size.width, size.height, radius.toPx(), style, this)?.let { target.renderEffect = it }
            val here = place?.takeIf { it.isAttached }?.positionInRoot() ?: Offset.Zero
            val shift = backdrop.origin - here
            // 背景缩小后模糊
            val blur = style.blur.toPx() / SHRINK
            if (blur != smallBlur) {
                smallBlur = blur
                mini.renderEffect = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP).asComposeRenderEffect()
            }
            val w = kotlin.math.ceil(size.width / SHRINK).toInt().coerceAtLeast(1)
            val h = kotlin.math.ceil(size.height / SHRINK).toInt().coerceAtLeast(1)
            mini.record(IntSize(w, h)) {
                scale(1f / SHRINK, 1f / SHRINK, Offset.Zero) { translate(shift.x, shift.y) { drawLayer(source) } }
            }
            // 放大并应用折射
            target.record { scale(SHRINK, SHRINK, Offset.Zero) { drawLayer(mini) } }
            drawLayer(target)
        } else {
            val corner = CornerRadius(radius.toPx())
            drawRoundRect(style.solid, cornerRadius = corner)
            drawRoundRect(
                Brush.verticalGradient(listOf(Color.White.copy(alpha = style.rim * .6f), Color.White.copy(alpha = style.rim * .15f))),
                cornerRadius = corner,
                style = Stroke(1.dp.toPx()),
            )
        }
        drawContent()
    }
}

/** 背景缩小比例。 */
private const val SHRINK = 4f

@RequiresApi(33)
private class Lens {
    private val shader = RuntimeShader(LENS)
    private var w = -1f
    private var h = -1f
    private var radius = -1f
    private var style: GlassStyle? = null

    /** 参数未变返回 null。每帧调用，逐项比较以避免分配对象。 */
    fun configure(w: Float, h: Float, radius: Float, style: GlassStyle, density: androidx.compose.ui.unit.Density): androidx.compose.ui.graphics.RenderEffect? {
        if (w == this.w && h == this.h && radius == this.radius && style == this.style) return null
        this.w = w
        this.h = h
        this.radius = radius
        this.style = style
        with(density) {
            shader.setFloatUniform("size", w, h)
            shader.setFloatUniform("radius", radius.coerceAtMost(minOf(w, h) / 2))
            shader.setFloatUniform("bezel", style.bezel.toPx().coerceAtMost(minOf(w, h) / 2))
            shader.setFloatUniform("bend", style.bend.toPx().coerceAtMost(minOf(w, h) / 2))
            shader.setFloatUniform("px", 1.dp.toPx())
            shader.setFloatUniform("saturation", style.saturation)
            shader.setFloatUniform("rim", style.rim)
            shader.setColorUniform("top", style.top.toArgb())
            shader.setColorUniform("middle", style.middle.toArgb())
            shader.setColorUniform("bottom", style.bottom.toArgb())
            return RenderEffect.createRuntimeShaderEffect(shader, "content").asComposeRenderEffect()
        }
    }
}

private const val LENS = """
uniform shader content;
uniform float2 size;
uniform float radius;
uniform float bezel;
uniform float bend;
uniform float px;
uniform float saturation;
uniform float rim;
layout(color) uniform half4 top;
layout(color) uniform half4 middle;
layout(color) uniform half4 bottom;

half4 main(float2 xy) {
    float2 p = xy - size * 0.5;
    float2 s = float2(p.x < 0.0 ? -1.0 : 1.0, p.y < 0.0 ? -1.0 : 1.0);
    float2 q = abs(p) - size * 0.5 + radius;
    float2 m = max(q, 0.0);
    float d = length(m) + min(max(q.x, q.y), 0.0) - radius;  // 到边缘的距离，内部为负
    float2 n = (m.x > 0.0 || m.y > 0.0) ? normalize(m + 1e-4) : (q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0));
    n *= s;

    // 边缘按圆弧截面折射，三通道略微错开形成色散
    float e = clamp(1.0 + d / bezel, 0.0, 1.0);
    float curve = 1.0 - sqrt(max(1.0 - e * e, 0.0));
    float2 shift = -n * curve * bend;
    half3 c;
    c.r = content.eval(xy + shift * 0.94).r;
    c.g = content.eval(xy + shift).g;
    c.b = content.eval(xy + shift * 1.06).b;

    half luma = dot(c, half3(0.2126, 0.7152, 0.0722));
    c = clamp(mix(half3(luma), c, half(saturation)), 0.0, 1.0);

    float t = clamp((xy.y + xy.x * 0.27) / (size.y + size.x * 0.27), 0.0, 1.0);
    half4 tint = t < 0.45 ? mix(top, middle, half(t / 0.45)) : mix(middle, bottom, half((t - 0.45) / 0.55));
    c = mix(c, tint.rgb, tint.a);

    // 左上主高光和右下次高光
    float facing = dot(n, normalize(float2(-0.45, -0.9)));
    float light = facing > 0.0 ? mix(0.35, 1.0, facing) : mix(0.2, 0.6, -facing);
    float line = smoothstep(-1.7 * px, -0.5 * px, d);
    float glow = curve * curve * 0.16;
    c += half3((line * light * 0.85 + glow * light) * rim) * (1.0 - c);

    float a = clamp(0.5 - d, 0.0, 1.0);
    return half4(c * half(a), half(a));
}
"""

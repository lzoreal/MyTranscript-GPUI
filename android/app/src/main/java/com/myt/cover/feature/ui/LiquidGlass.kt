package com.myt.cover.feature.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Android 13+ AGSL 液态玻璃材质：SDF 圆角、边缘折射高光、顶部内高光、底部内阴影、按压提亮。
 * 低于 API 33 时直接返回原 Modifier，沿用调用方的半透明渐变兜底。
 *
 * 性能约定（见架构与性能评审 P1-2）：
 * - RuntimeShader/Paint 按绘制线程缓存复用，不在 drawWithCache 缓存块里反复创建/编译；
 * - press 传入 State<Float> 且只在 onDrawBehind 读取，按压动画只触发重绘，不会让缓存块失效或重组。
 * - quality 控制玻璃材质分级：极致完整 AGSL，标准减弱装饰层并关闭后景折射，关闭跳过所有着色器。
 */
fun Modifier.liquidGlassSurface(
    cornerRadius: Dp = 16.dp,
    circle: Boolean = false,
    tint: Color = Color(0xFF1A2229),
    tintAlpha: Float = 0.62f,
    press: State<Float>? = null,
    quality: GlassQuality = GlassQuality.AUTO,
): Modifier {
    val effective = resolveGlassQuality(quality)
    if (effective == GlassQuality.OFF || Build.VERSION.SDK_INT < 33) return this
    val detail = if (effective == GlassQuality.HIGH) 1f else 0.35f
    return this.drawWithCache {
        val radiusPx = cornerRadius.toPx()
        val tr = tint.red
        val tg = tint.green
        val tb = tint.blue
        val ta = tintAlpha.coerceIn(0f, 1f)
        onDrawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@onDrawBehind
            val r = if (circle) min(w, h) / 2f else radiusPx.coerceAtMost(min(w, h) / 2f)
            drawIntoCanvas { canvas ->
                liquidGlassRenderer().draw(
                    canvas = canvas.nativeCanvas,
                    width = w,
                    height = h,
                    radius = r,
                    tr = tr,
                    tg = tg,
                    tb = tb,
                    alpha = ta,
                    press = press?.value?.coerceIn(0f, 1f) ?: 0f,
                    detail = detail,
                )
            }
        }
    }
}

@RequiresApi(33)
private class GlassRenderer {
    private val shader = RuntimeShader(LIQUID_GLASS_AGSL)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = this@GlassRenderer.shader }

    fun draw(
        canvas: Canvas,
        width: Float,
        height: Float,
        radius: Float,
        tr: Float,
        tg: Float,
        tb: Float,
        alpha: Float,
        press: Float,
        detail: Float,
    ) {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("radius", radius)
        shader.setFloatUniform("tint", tr, tg, tb)
        shader.setFloatUniform("tintAlpha", alpha)
        shader.setFloatUniform("press", press)
        shader.setFloatUniform("detail", detail)
        paint.shader = shader
        canvas.drawRoundRect(0f, 0f, width, height, radius, radius, paint)
    }
}

private val glassRenderers = ThreadLocal<GlassRenderer>()

@RequiresApi(33)
private fun liquidGlassRenderer(): GlassRenderer {
    var renderer = glassRenderers.get()
    if (renderer == null) {
        renderer = GlassRenderer()
        glassRenderers.set(renderer)
    }
    return renderer
}

private const val LIQUID_GLASS_AGSL = """
uniform float2 size;
uniform float radius;
uniform float3 tint;
uniform float tintAlpha;
uniform float press;
uniform float detail;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 p = coord - halfSize;
    float d = sdRoundBox(p, halfSize, radius);
    float mask = 1.0 - smoothstep(-0.75, 0.75, d);
    if (mask <= 0.001) {
        return half4(0.0);
    }

    float gy = clamp(coord.y / max(size.y, 1.0), 0.0, 1.0);
    float gx = clamp(coord.x / max(size.x, 1.0), 0.0, 1.0);

    // 中性玻璃体：只用明度变化表现厚度，不引入任何彩色倾向。
    float3 col = tint;
    col += float3(1.0) * (1.0 - smoothstep(0.0, 0.66, gy)) * 0.05;

    // SDF 梯度作为内法线，让边缘高光严格跟随形状（圆钮/胶囊/面板一致）。
    float e = 1.25;
    float2 g = float2(
        sdRoundBox(p + float2(e, 0.0), halfSize, radius) - sdRoundBox(p - float2(e, 0.0), halfSize, radius),
        sdRoundBox(p + float2(0.0, e), halfSize, radius) - sdRoundBox(p - float2(0.0, e), halfSize, radius)
    );
    float2 n = normalize(g + float2(1e-5));
    float ndl = clamp(dot(n, normalize(float2(-0.55, -0.84))), 0.0, 1.0);
    float depthIn = max(-d, 0.0);

    // 边缘折射带：窄而清晰的亮边 + 极薄的内圈过渡。
    float rimBand = (1.0 - smoothstep(0.0, 2.2, depthIn)) * mask;
    float spec = pow(ndl, 4.0) * (1.0 - smoothstep(0.0, 2.8, depthIn)) * mask;
    col += float3(1.0) * spec * 0.50 * (0.75 + 0.25 * detail);
    col += float3(1.0) * rimBand * (0.035 + 0.075 * ndl) * detail;

    // 顶部 1px 内高光 + 底部内阴影：同心圆角，模拟玻璃倒角。
    float innerTop = (1.0 - smoothstep(0.0, 2.0, coord.y)) * mask;
    float innerBottom = (1.0 - smoothstep(0.0, 2.4, size.y - coord.y)) * mask;
    col += float3(1.0) * innerTop * 0.22;
    col -= float3(0.035) * innerBottom * 0.50;

    // 左上大面积环境光，强度很低，只负责把材质从「纯色块」里拉出来。
    float ambient = (1.0 - smoothstep(0.0, 0.60, gy)) * (1.0 - smoothstep(0.15, 0.85, gx * 0.45 + gy * 0.55));
    col += float3(1.0) * ambient * 0.032 * detail;

    // 按压微微提亮并加强边缘高光（不改变色相）。
    col += float3(1.0) * press * 0.05;

    float alpha = tintAlpha * (0.92 + 0.14 * (1.0 - gy));
    alpha = clamp(alpha + spec * 0.16 + innerTop * 0.20 * detail + press * 0.03, 0.0, 0.94);
    return half4(clamp(col, 0.0, 1.0) * alpha, alpha) * mask;
}
"""

/** 根页面捕获层句柄：由 MainActivity 提供，底栏玻璃可采样页面区域做真实背景模糊与折射。 */
class GlassBackdropHost {
    var layer: androidx.compose.ui.graphics.layer.GraphicsLayer? = null
}

val LocalGlassBackdrop = androidx.compose.runtime.staticCompositionLocalOf<GlassBackdropHost?> { null }

/**
 * 封面墙拖动/惯性期间置 true：暂停底栏的后景整层录制与模糊采样，
 * 抬手静止约 260ms 后恢复，避免滚动时每帧多做一次全屏离屏录制 + 高斯模糊。
 */
val LocalBackdropPause = androidx.compose.runtime.compositionLocalOf { androidx.compose.runtime.mutableStateOf(false) }

/**
 * 真实后景采样：把根页面已录制的 GraphicsLayer 按玻璃在根坐标系的位置偏移采样到玻璃下方。
 * API 33+ 走「内层高斯模糊 + 外层 AGSL 边缘位移/色散」的 RenderEffect 链，模拟玻璃边缘折射；
 * API 31-32 仅做高斯模糊；API 31 以下直接跳过，保留原有半透明兜底材质。
 */
@Composable
fun Modifier.liquidGlassBackdrop(
    host: GlassBackdropHost?,
    positionInRoot: androidx.compose.ui.geometry.Offset,
    blurRadius: Dp = 16.dp,
    cornerRadius: Dp = 16.dp,
    circle: Boolean = false,
    refraction: Dp = 16.dp,
    dispersion: Float = 0.035f,
    saturation: Float = 1.8f,
    quality: GlassQuality = GlassQuality.AUTO,
): Modifier {
    val effective = resolveGlassQuality(quality)
    if (effective == GlassQuality.OFF || Build.VERSION.SDK_INT < 31 || host == null) return this
    val pausedState = LocalBackdropPause.current
    return this.drawWithCache {
        val blurPx = blurRadius.toPx().coerceAtLeast(0.1f)
        val refractPx = refraction.toPx().coerceAtLeast(0f)
        val cornerPx = cornerRadius.toPx()
        val shader = if (effective == GlassQuality.HIGH && Build.VERSION.SDK_INT >= 33 && refractPx > 0f) {
            createBackdropRefractionShader()
        } else {
            null
        }
        // 原型玻璃：blur(26px) saturate(180%)；标准档仅保留模糊 + 增饱和，不做折射色散。
        val backdropEffect = createBackdropEffect(shader, blurPx, saturation)
        onDrawBehind {
            if (pausedState.value) return@onDrawBehind
            val layer = host.layer ?: return@onDrawBehind
            if (positionInRoot == androidx.compose.ui.geometry.Offset.Zero) return@onDrawBehind
            val w = size.width
            val h = size.height
            if (Build.VERSION.SDK_INT >= 33 && shader != null && w > 0f && h > 0f) {
                val r = if (circle) min(w, h) / 2f else cornerPx.coerceAtMost(min(w, h) / 2f)
                setBackdropRefractUniforms(
                    shader = shader,
                    posX = positionInRoot.x,
                    posY = positionInRoot.y,
                    width = w,
                    height = h,
                    radius = r,
                    refractPx = refractPx,
                    dispersion = dispersion.coerceIn(0f, 0.35f),
                )
            }
            layer.renderEffect = backdropEffect
            translate(-positionInRoot.x, -positionInRoot.y) {
                drawLayer(layer)
            }
            layer.renderEffect = null
        }
    }
}

@RequiresApi(33)
private fun createBackdropRefractionShader(): RuntimeShader? =
    runCatching { RuntimeShader(LIQUID_GLASS_REFRACT_AGSL) }
        .onFailure { android.util.Log.w("LiquidGlass", "折射着色器编译失败，回退高斯模糊", it) }
        .getOrNull()

/** 原型玻璃的 blur + saturate 组合；供首页顶栏等独立背景层复用（API 31+）。 */
@RequiresApi(31)
fun glassSaturatedBlurEffect(
    blurPx: Float,
    saturation: Float,
): androidx.compose.ui.graphics.RenderEffect =
    glassSaturatedBlurEffectAndroid(blurPx, saturation).asComposeRenderEffect()

@RequiresApi(31)
private fun glassSaturatedBlurEffectAndroid(
    blurPx: Float,
    saturation: Float,
): android.graphics.RenderEffect {
    val blur = android.graphics.RenderEffect.createBlurEffect(
        blurPx, blurPx, android.graphics.Shader.TileMode.CLAMP,
    )
    val matrix = android.graphics.ColorMatrix().apply {
        setSaturation(saturation.coerceIn(0.5f, 2.5f))
    }
    val saturate = android.graphics.RenderEffect.createColorFilterEffect(
        android.graphics.ColorMatrixColorFilter(matrix),
    )
    return android.graphics.RenderEffect.createChainEffect(saturate, blur)
}

@RequiresApi(31)
private fun createBackdropEffect(
    shader: RuntimeShader?,
    blurPx: Float,
    saturation: Float,
): androidx.compose.ui.graphics.RenderEffect {
    val blurred = glassSaturatedBlurEffectAndroid(blurPx, saturation)
    val result = if (Build.VERSION.SDK_INT >= 33 && shader != null) {
        applyBackdropRefraction(shader, blurred)
    } else {
        blurred
    }
    return result.asComposeRenderEffect()
}

@RequiresApi(33)
private fun setBackdropRefractUniforms(
    shader: RuntimeShader,
    posX: Float,
    posY: Float,
    width: Float,
    height: Float,
    radius: Float,
    refractPx: Float,
    dispersion: Float,
) {
    shader.setFloatUniform("glassPos", posX, posY)
    shader.setFloatUniform("glassSize", width, height)
    shader.setFloatUniform("radius", radius)
    shader.setFloatUniform("refractPx", refractPx)
    shader.setFloatUniform("dispersion", dispersion)
}

@RequiresApi(33)
private fun applyBackdropRefraction(
    shader: RuntimeShader,
    blurred: android.graphics.RenderEffect,
): android.graphics.RenderEffect {
    val refract = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
    return android.graphics.RenderEffect.createChainEffect(refract, blurred)
}

/**
 * 后景折射着色器：以玻璃圆角 SDF 的解析梯度作为法线，在靠近边缘的折射带内
 * 向外偏移采样坐标（外凸透镜观感），RGB 三通道按 dispersion 做轻微径向色散。
 * 玻璃中心区域不偏移，保持后景清晰；输入 content 已由内层 BlurEffect 模糊。
 */
private const val LIQUID_GLASS_REFRACT_AGSL = """
uniform shader content;
uniform float2 glassPos;
uniform float2 glassSize;
uniform float radius;
uniform float refractPx;
uniform float dispersion;

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

float sdAt(float2 p, float2 hs, float r) {
    return sdRoundBox(p, hs, r);
}

half4 main(float2 coord) {
    float2 local = coord - glassPos;
    float2 hs = glassSize * 0.5;
    float2 p = local - hs;
    float d = sdRoundBox(p, hs, radius);
    // 只处理玻璃边缘折射带，内部直接返回原始模糊后景（省采样）。
    if (d > 1.5 || d < -refractPx * 4.2) {
        return content.eval(coord);
    }

    float e = 2.0;
    float2 g = float2(
        sdAt(p + float2(e, 0.0), hs, radius) - sdAt(p - float2(e, 0.0), hs, radius),
        sdAt(p + float2(0.0, e), hs, radius) - sdAt(p - float2(0.0, e), hs, radius)
    );
    float2 n = g / max(length(g), 0.0001);

    // 边缘 0~1.6*refract 的强折射权重 + 稍宽的柔和过渡。
    float edge = 1.0 - smoothstep(-refractPx * 1.6, 0.0, d);
    float soft = 1.0 - smoothstep(-refractPx * 4.2, 0.0, d);
    float amount = refractPx * (0.74 * edge + 0.12 * soft);

    float2 sr = coord + n * amount * (1.0 + dispersion);
    float2 sg = coord + n * amount;
    float2 sb = coord + n * amount * (1.0 - dispersion);
    half4 cr = content.eval(sr);
    half4 cg = content.eval(sg);
    half4 cb = content.eval(sb);
    return half4(cr.r, cg.g, cb.b, cg.a);
}
"""

package com.myt.cover.feature

import android.graphics.Paint
import android.graphics.RuntimeShader
import android.os.Build
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.min

/**
 * Android 13+ AGSL 液态玻璃材质：SDF 圆角、边缘折射高光、顶部内高光、底部内阴影、按压提亮。
 * 低于 API 33 时直接返回原 Modifier，沿用调用方的半透明渐变兜底。
 */
fun Modifier.liquidGlassSurface(
    cornerRadius: Dp = 16.dp,
    circle: Boolean = false,
    tint: Color = Color(0xFF1A2229),
    tintAlpha: Float = 0.62f,
    press: Float = 0f,
): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    return this.drawWithCache {
        val shader = RuntimeShader(LIQUID_GLASS_AGSL)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val radiusPx = cornerRadius.toPx()
        val tr = tint.red
        val tg = tint.green
        val tb = tint.blue
        val ta = tintAlpha.coerceIn(0f, 1f)
        val pv = press.coerceIn(0f, 1f)
        onDrawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@onDrawBehind
            val r = if (circle) min(w, h) / 2f else radiusPx.coerceAtMost(min(w, h) / 2f)
            shader.setFloatUniform("size", w, h)
            shader.setFloatUniform("radius", r)
            shader.setFloatUniform("tint", tr, tg, tb)
            shader.setFloatUniform("tintAlpha", ta)
            shader.setFloatUniform("press", pv)
            paint.shader = shader
            drawIntoCanvas { canvas ->
                canvas.nativeCanvas.drawRoundRect(0f, 0f, w, h, r, r, paint)
            }
        }
    }
}

private const val LIQUID_GLASS_AGSL = """
uniform float2 size;
uniform float radius;
uniform float3 tint;
uniform float tintAlpha;
uniform float press;

float hash21(float2 p) {
    return fract(sin(dot(p, float2(127.1, 311.7))) * 43758.5453);
}

float sdRoundBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + r;
    return length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
}

half4 main(float2 coord) {
    float2 p = coord - size * 0.5;
    float d = sdRoundBox(p, size * 0.5, radius);
    float inside = 1.0 - smoothstep(-0.8, 0.8, d);
    if (inside <= 0.001) {
        return half4(0.0);
    }

    // 基础玻璃底色：中上部略亮、底部压暗，形成厚度感。
    float gy = coord.y / max(size.y, 1.0);
    float gx = coord.x / max(size.x, 1.0);
    float3 col = tint;
    col += float3(0.10, 0.12, 0.15) * (1.0 - smoothstep(0.0, 0.72, gy));
    col -= float3(0.10, 0.10, 0.12) * smoothstep(0.58, 1.0, gy) * 0.55;

    // 边界法线近似：左上受光更强，右下压暗。
    float2 n = p / max(length(p), 1.0);
    float light = max(dot(n, normalize(float2(-0.62, -0.84))), 0.0);
    float rim = smoothstep(-7.0, 0.0, d) * inside;

    // 边缘折射高光与冷色色散。
    float3 accent = float3(0.56, 0.89, 1.0);
    col += float3(1.0) * rim * (0.10 + 0.34 * light);
    col += accent * rim * 0.10 * (0.4 + 0.6 * (1.0 - gy));
    col += float3(0.86, 0.72, 1.0) * rim * 0.045 * light;

    // 顶部 1px 内高光 + 底部 1px 内阴影（同心圆角边缘）。
    float topEdge = (1.0 - smoothstep(0.0, 2.2, coord.y)) * smoothstep(-2.2, 0.0, d);
    float bottomEdge = smoothstep(0.0, 2.4, size.y - coord.y) * smoothstep(-2.4, 0.0, d);
    col += float3(1.0) * topEdge * 0.22;
    col -= float3(0.0, 0.0, 0.02) * (1.0 - bottomEdge) * 0.45;

    // 斜向镜面光带，随按压略提亮。
    float band = exp(-pow((gx * 0.9 + gy * 0.55 - 0.52) * 5.5, 2.0));
    col += float3(1.0) * band * (0.045 + press * 0.05) * (1.0 - gy * 0.5);

    // 内圈折射光晕：边缘往内 7~18px 的柔和厚度过渡。
    float halo = (1.0 - smoothstep(-18.0, -7.0, d)) * (1.0 - smoothstep(-7.0, 0.0, d));
    col += float3(0.72, 0.86, 1.0) * halo * 0.055 * (0.35 + 0.65 * light);

    // 2~3% 细颗粒，打破纯渐变塑料感。
    float grain = (hash21(floor(coord * 1.35)) - 0.5) * 0.026;
    col += float3(grain);

    // 中心微提亮，避免纯深色玻璃发闷。
    col += float3(0.03, 0.04, 0.05) * (1.0 - smoothstep(0.0, 0.55, length(p / max(size, 1.0))));
    col += float3(1.0) * press * 0.045;

    float a = tintAlpha + rim * 0.22 + band * 0.015;
    a = clamp(a, 0.0, 0.96) * inside;
    return half4(clamp(col, 0.0, 1.0) * a, a);
}
"""

/** 根页面捕获层句柄：由 MainActivity 提供，底栏玻璃可采样页面区域做真实背景模糊。 */
class GlassBackdropHost {
    var layer: androidx.compose.ui.graphics.layer.GraphicsLayer? = null
}

val LocalGlassBackdrop = androidx.compose.runtime.staticCompositionLocalOf<GlassBackdropHost?> { null }

/**
 * 真实后景采样：把根页面已录制的 GraphicsLayer 按玻璃在根坐标系的位置偏移，
 * 以高斯模糊绘制到玻璃表面下方；API 31 以下直接跳过，保留原有半透明材质。
 */
fun Modifier.liquidGlassBackdrop(
    host: GlassBackdropHost?,
    positionInRoot: androidx.compose.ui.geometry.Offset,
    blurRadius: Dp = 16.dp,
): Modifier {
    if (Build.VERSION.SDK_INT < 31 || host == null) return this
    return this.drawWithCache {
        val blurPx = blurRadius.toPx().coerceAtLeast(0.1f)
        onDrawBehind {
            val layer = host.layer ?: return@onDrawBehind
            if (positionInRoot == androidx.compose.ui.geometry.Offset.Zero) return@onDrawBehind
            layer.renderEffect = androidx.compose.ui.graphics.BlurEffect(
                blurPx, blurPx, androidx.compose.ui.graphics.TileMode.Clamp,
            )
            translate(-positionInRoot.x, -positionInRoot.y) {
                drawLayer(layer)
            }
            layer.renderEffect = null
        }
    }
}

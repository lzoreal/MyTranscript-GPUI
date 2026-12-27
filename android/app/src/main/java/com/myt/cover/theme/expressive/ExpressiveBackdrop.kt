package com.myt.cover.theme.expressive

import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import kotlin.math.max

/**
 * 表现力主题的局部 backdrop：仅由设置页的液态玻璃强度样张自建并供样张内的玻璃圆片采样
 * （[com.kyant.backdrop.backdrops.LayerBackdrop]）。一级页面不再给整页录制 backdrop——
 * 底栏 / 迷你条 / 浮层都是实底（opaqueFill）不采样后景，整页录制只会每帧白录一层全屏图层。
 * 未提供或设备不支持时，[exGlass] 退回 AGSL 高光 + 实底兜底，保证列表不透字。
 */
val LocalExBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * 液态玻璃强度模型：0 关闭，1–100 线性增强（与滑块进度一一对应）：
 * 模糊 4→18dp、铺纱透明度、高光/内阴影亮度、折射强度全部随强度单调增强；
 * 真实 backdrop 路径与设置页样张共用这套数值，避免「样张/底栏/滑块」三种观感。
 */
internal data class ExGlassLook(
    val active: Boolean,
    val strength: Float,
    val blurFactor: Float,
    val blurDp: Float,
    val veilAlpha: Float,
    val frostAlpha: Float,
    val highlightAlpha: Float,
    val innerShadowAlpha: Float,
    val lensScale: Float,
) {
    companion object {
        val Inactive = ExGlassLook(
            active = false,
            strength = 0f,
            blurFactor = 0f,
            blurDp = 0f,
            veilAlpha = 0f,
            frostAlpha = 0f,
            highlightAlpha = 0f,
            innerShadowAlpha = 0f,
            lensScale = 1f,
        )
    }
}

internal fun resolveExGlassLook(
    dark: Boolean,
    enabled: Boolean,
    effective: com.myt.cover.feature.ui.GlassQuality,
    strength: Int,
): ExGlassLook {
    if (!enabled || effective == com.myt.cover.feature.ui.GlassQuality.OFF) return ExGlassLook.Inactive
    val clamped = strength.coerceIn(0, 100)
    if (clamped <= 0) return ExGlassLook.Inactive
    val s = clamped / 100f
    val blurDp = lerp(4f, 18f, s)
    // 强度直接作用在所有材质层上：从轻薄通透连续过渡到厚重磨砂，不设 50% 跳变点。
    // 满强度时铺纱接近不透明（亮 94% / 暗 88%），确保底栏与浮层不把底层文字/按钮透成重影。
    val veilAlpha = if (dark) lerp(0.10f, 0.72f, s) else lerp(0.08f, 0.94f, s)
    val frostAlpha = if (dark) 0.16f * s else 0f
    val highlightAlpha = (if (dark) 0.58f else 0.82f) * lerp(0.30f, 1f, s)
    val innerShadowAlpha = (if (dark) 0.20f else 0.10f) * lerp(0.30f, 1f, s)
    return ExGlassLook(
        active = true,
        strength = s,
        blurFactor = blurDp / 12f,
        blurDp = blurDp,
        veilAlpha = veilAlpha,
        frostAlpha = frostAlpha,
        highlightAlpha = highlightAlpha,
        innerShadowAlpha = innerShadowAlpha,
        lensScale = lerp(0.40f, 1f, s),
    )
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction.coerceIn(0f, 1f)

/** 玻璃表面铺纱：透明度随强度线性增加；暗色叠加乳灰纱模拟 iOS 27 磨砂感。 */
internal fun DrawScope.drawExGlassVeil(dark: Boolean, look: ExGlassLook, fill: Color? = null) {
    if (!look.active) return
    if (!dark) {
        drawRect(Color.White.copy(alpha = look.veilAlpha))
    } else {
        drawRect(Color.Black.copy(alpha = look.veilAlpha))
        if (look.frostAlpha > 0f) {
            drawRect(Color(0xFF666666).copy(alpha = look.frostAlpha))
        }
    }
    // 调用方传入的填充色（如首页 Hero 的 surfaceLow）保留少量色相识别，不把表面盖实。
    if (fill != null && fill.alpha > 0f) {
        drawRect(fill.copy(alpha = 0.14f * look.strength))
    }
}

/** 实际模糊半径（dp）：4dp → 18dp 随强度线性增长，封顶 18dp 以避开部分 GPU 的 RenderEffect 半径上限。 */
internal fun exGlassBlurDp(look: ExGlassLook): Float =
    look.blurDp.coerceAtMost(18f)

/** 真实 backdrop 玻璃效果：vibrancy + 色彩控制 + 强度模糊 + 按强度缩放的边缘折射。 */
internal fun BackdropEffectScope.exGlassEffects(look: ExGlassLook, large: Boolean, shape: androidx.compose.ui.graphics.Shape) {
    vibrancy()
    colorControls(
        brightness = 0.05f * look.strength,
        contrast = 1f,
        saturation = 1.2f + 0.3f * look.strength,
    )
    blur(exGlassBlurDp(look).dp.toPx())
    // 圆角卡片/胶囊才支持 SDF 边缘折射；矩形等形状直接跳过。
    if (shape is androidx.compose.foundation.shape.CornerBasedShape) {
        val lensHeight = (if (large) 12.dp.toPx() else size.minDimension / 4f) * look.lensScale
        val lensAmount = (if (large) 18.dp.toPx() else size.minDimension / 2f) * look.lensScale
        lens(lensHeight, lensAmount, depthEffect = false, chromaticAberration = false)
    }
}
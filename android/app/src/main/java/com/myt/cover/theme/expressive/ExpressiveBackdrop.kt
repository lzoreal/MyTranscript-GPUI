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
 * 表现力主题的页面 backdrop：由一级页面把「氛围底 + 页面内容」录进 LayerBackdrop，
 * 底栏 / 迷你条 / 浮层与卡片通过 drawBackdrop 对真实后景做模糊、增饱和、折射与着色铺纱。
 * 未提供或设备不支持时退回原来的实底 + 高光兜底，保证列表不透字。
 */
val LocalExBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * 与 SimpMusic 的 Liquid glass look 对齐的玻璃程度：
 * - 0 仍由调用方/开关当作关闭；
 * - 1–50 从 Clear 收薄到默认（blur ×0.25→×1，黑/白纱 ×0.3→×1）；
 * - 50–100 从默认到 Tinted（blur ×1→×4；亮色白纱最高 0.85，暗色黑纱退成 #666 30%）。
 */
internal data class ExGlassLook(
    val active: Boolean,
    val tint: Float,
    val clearing: Float,
    val frosting: Float,
    val blurFactor: Float,
    val baseScrim: Float,
) {
    companion object {
        val Inactive = ExGlassLook(false, 0f, 0f, 0f, 1f, 0f)
    }
}

internal fun resolveExGlassLook(
    dark: Boolean,
    enabled: Boolean,
    effective: com.myt.cover.feature.ui.GlassQuality,
    strength: Int,
): ExGlassLook {
    if (!enabled || effective == com.myt.cover.feature.ui.GlassQuality.OFF) return ExGlassLook.Inactive
    val s = strength.coerceIn(0, 100)
    if (s <= 0) return ExGlassLook.Inactive
    val tint = s / 100f
    val clearing = ((0.5f - tint) / 0.5f).coerceIn(0f, 1f)
    val frosting = ((tint - 0.5f) / 0.5f).coerceIn(0f, 1f)
    val blurFactor = lerp(1f, 0.25f, clearing) * lerp(1f, 4f, frosting)
    // 暗色页面亮度低，基准黑纱略厚保证正文可读；亮色以白纱为主。
    val baseScrim = if (dark) 0.30f else 0.28f
    return ExGlassLook(
        active = true,
        tint = tint,
        clearing = clearing,
        frosting = frosting,
        blurFactor = blurFactor,
        baseScrim = baseScrim,
    )
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction.coerceIn(0f, 1f)

/** 玻璃表面铺纱：Clear 变薄；Tinted 暗色换成 iOS 27 的乳灰纱，亮色走向近实底白纱。 */
internal fun DrawScope.drawExGlassVeil(dark: Boolean, look: ExGlassLook, fill: Color? = null) {
    if (!look.active) return
    val clear = look.baseScrim * lerp(1f, 0.3f, look.clearing)
    val frost = look.frosting
    if (!dark) {
        val alpha = lerp(clear, max(look.baseScrim, 0.85f), frost)
        drawRect(Color.White.copy(alpha = alpha))
    } else {
        drawRect(Color.Black.copy(alpha = clear * (1f - frost)))
        if (frost > 0f) {
            drawRect(Color(0xFF666666).copy(alpha = 0.30f * frost))
        }
    }
    // 调用方传入的填充色（如首页 Hero 的 surfaceLow）保留少量色相识别，不把表面盖实。
    if (fill != null && fill.alpha > 0f) {
        drawRect(fill.copy(alpha = 0.22f))
    }
}

/** 实际模糊半径（dp）：基准 12dp × blurFactor，封顶 18dp 以避开部分 GPU 的 RenderEffect 半径上限。 */
internal fun exGlassBlurDp(look: ExGlassLook): Float =
    (12f * look.blurFactor).coerceAtMost(18f)

/** 真实 backdrop 玻璃效果：vibrancy + 色彩控制 + 亮度无关的固定基准模糊 × look 系数 + 边缘折射。 */
internal fun BackdropEffectScope.exGlassEffects(look: ExGlassLook, large: Boolean, shape: androidx.compose.ui.graphics.Shape) {
    vibrancy()
    colorControls(brightness = 0.05f, contrast = 1f, saturation = 1.5f)
    blur(exGlassBlurDp(look).dp.toPx())
    // 圆角卡片/胶囊才支持 SDF 边缘折射；矩形等形状直接跳过。
    if (shape is androidx.compose.foundation.shape.CornerBasedShape) {
        val lensHeight = if (large) 12.dp.toPx() else size.minDimension / 4f
        val lensAmount = if (large) 18.dp.toPx() else size.minDimension / 2f
        lens(lensHeight, lensAmount, depthEffect = false, chromaticAberration = false)
    }
}
package com.myt.cover.theme.expressive

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.BackdropEffectScope
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.effects.vibrancy
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality
import kotlin.math.max

/**
 * 表现力主题的局部 backdrop：一级页由 [ExpressiveApp] 通过 [ExBackdropSource] 把页面录制为
 * 带空闲闸门的快照层（滚动/动画期间沿用上一张快照，不逐帧重录），仅经 CompositionLocal 提供给
 * 底部 chrome（底栏 / 迷你条 / 搜索钮）做清透玻璃采样；页内组件拿到 null，不会各自触发离屏采样。
 * 设置页的液态玻璃强度样张自建一份小 backdrop 供圆片采样。
 * 未提供、关闭液态玻璃或设备不支持时，[exGlass] / [exFloatingGlass] 退回半透明/实底兜底，保证列表不透字。
 */
val LocalExBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/**
 * 根层浮层 / 菜单的内容隔离：这些面板均使用不透明实底，不允许内部卡片再通过
 * [LocalExBackdrop] 采样页面录制层。既避免底层列表透成重影，也杜绝根层
 * `drawBackdrop` 在反复开合时与 `layerBackdrop` 形成 HWUI RenderNode 自引用递归。
 */
@Composable
internal fun ExNoBackdrop(content: @Composable () -> Unit) {
    androidx.compose.runtime.CompositionLocalProvider(LocalExBackdrop provides null, content = content)
}

/**
 * 液态玻璃外观模型（对齐 SimpMusic 的 `LiquidGlassLook` / iOS 27 Liquid Glass 滑杆语义）：
 * 滑杆位置 0–100 是「清透 ↔ 着色」而不是「关闭 ↔ 加厚」，默认 50 为标准外观：
 * - 0（清透）：模糊 ×0.25、铺纱 ×0.3；
 * - 50（标准）：基础模糊 / 铺纱，等同 SimpMusic 的默认观感；
 * - 100（着色）：模糊 ×4，浅色转近乎实的白霜（0.85），深色转 #666 × 0.3 的乳灰磨砂。
 * 是否启用玻璃只由开关（`glass` / `GlassQuality`）决定，滑杆 0 仍是清透玻璃，不再等同关闭。
 * 真实 backdrop 路径与设置页样张共用这套数值，避免「样张/底栏/滑杆」三种观感。
 */
internal data class ExGlassLook(
    val active: Boolean,
    /** 滑杆归一化位置：0 最清透、0.5 标准、1 最着色。 */
    val tint: Float,
    val clearing: Float,
    val frosting: Float,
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
            tint = 0.5f,
            clearing = 0f,
            frosting = 0f,
            blurFactor = 1f,
            blurDp = 8f,
            veilAlpha = 0f,
            frostAlpha = 0f,
            highlightAlpha = 0f,
            innerShadowAlpha = 0f,
            lensScale = 1f,
        )
    }
}

/** 默认外观滑杆位置（标准）；与 SimpMusic `LiquidGlassLook.DEFAULT = 0.5` 对齐。 */
internal const val EX_GLASS_TINT_DEFAULT = 50

private const val GLASS_CLEAR_BLUR = 0.25f
private const val GLASS_TINT_BLUR = 4f
private const val GLASS_CLEAR_VEIL = 0.3f
private const val GLASS_TINTED_LIGHT_ALPHA = 0.85f
private const val GLASS_TINTED_DARK_ALPHA = 0.3f
private val GlassTintedDarkVeil = Color(0xFF666666)

internal fun exGlassClearing(tint: Float): Float =
    ((0.5f - tint.coerceIn(0f, 1f)) / 0.5f).coerceIn(0f, 1f)

internal fun exGlassFrosting(tint: Float): Float =
    ((tint.coerceIn(0f, 1f) - 0.5f) / 0.5f).coerceIn(0f, 1f)

internal fun exGlassBlurFactor(tint: Float): Float {
    val clear = exGlassClearing(tint)
    val frost = exGlassFrosting(tint)
    return lerp(1f, GLASS_CLEAR_BLUR, clear) * lerp(1f, GLASS_TINT_BLUR, frost)
}

internal fun resolveExGlassLook(
    dark: Boolean,
    enabled: Boolean,
    effective: com.myt.cover.feature.ui.GlassQuality,
    strength: Int,
): ExGlassLook {
    if (!enabled || effective == com.myt.cover.feature.ui.GlassQuality.OFF) return ExGlassLook.Inactive
    val tint = strength.coerceIn(0, 100) / 100f
    val clearing = exGlassClearing(tint)
    val frosting = exGlassFrosting(tint)
    val blurFactor = exGlassBlurFactor(tint)
    val blurDp = 8f * blurFactor
    // 卡片/浮层的基准铺纱保持在中点旧观感，再按 SimpMusic 的清透/着色曲线收放：
    // 清透收薄到 0.3×；浅色着色过渡到 0.85 白霜，深色黑色铺纱退场、改叠 0.3 的 #666 乳灰霜。
    val baseVeil = if (dark) lerp(0.10f, 0.72f, 0.5f) else lerp(0.08f, 0.94f, 0.5f)
    val clearVeil = baseVeil * lerp(1f, GLASS_CLEAR_VEIL, clearing)
    val veilAlpha = if (dark) {
        clearVeil * (1f - frosting)
    } else {
        lerp(clearVeil, max(baseVeil, GLASS_TINTED_LIGHT_ALPHA), frosting)
    }
    val frostAlpha = if (dark) GLASS_TINTED_DARK_ALPHA * frosting else 0f
    // 高光/内阴影只在清透端略收薄，标准与着色保持满层玻璃质感。
    val edgeFactor = 1f - clearing * 0.35f
    val highlightAlpha = (if (dark) 0.58f else 0.82f) * edgeFactor
    val innerShadowAlpha = (if (dark) 0.20f else 0.10f) * edgeFactor
    return ExGlassLook(
        active = true,
        tint = tint,
        clearing = clearing,
        frosting = frosting,
        blurFactor = blurFactor,
        blurDp = blurDp,
        veilAlpha = veilAlpha,
        frostAlpha = frostAlpha,
        highlightAlpha = highlightAlpha,
        innerShadowAlpha = innerShadowAlpha,
        lensScale = 1f,
    )
}

private fun lerp(start: Float, stop: Float, fraction: Float): Float =
    start + (stop - start) * fraction.coerceIn(0f, 1f)

/** 玻璃表面铺纱：透明度随清透/着色变化；暗色叠加乳灰纱模拟 iOS 27 磨砂感。 */
internal fun DrawScope.drawExGlassVeil(dark: Boolean, look: ExGlassLook, fill: Color? = null) {
    if (!look.active) return
    if (!dark) {
        drawRect(Color.White.copy(alpha = look.veilAlpha))
    } else {
        drawRect(Color.Black.copy(alpha = look.veilAlpha))
        if (look.frostAlpha > 0f) {
            drawRect(GlassTintedDarkVeil.copy(alpha = look.frostAlpha))
        }
    }
    // 调用方传入的填充色（如首页 Hero 的 surfaceLow）保留少量色相识别，不把表面盖实。
    if (fill != null && fill.alpha > 0f) {
        drawRect(fill.copy(alpha = 0.14f * (1f - look.clearing * 0.5f)))
    }
}

/**
 * 悬浮底栏 / 迷你播放条 / 搜索圆钮专用的「清透玻璃」材质。
 *
 * 与 [exGlass] 的区别：面板材质严格按控件自身的真实轮廓（胶囊 / 圆）绘制——整条绘制链先 `clip(shape)`，
 * 再在轮廓内做真实后景模糊（[LocalExBackdrop] 由一级页外壳录制页面内容）+ 纯平中性薄纱；
 * 不铺白底、不加外投影、不加白色亮边或顶部柔光，避免出现比胶囊更大的矩形玻璃层/光晕。
 * 玻璃关闭或无 backdrop（低版本 / 预览 / 单测无录制层）时退回半透明表面，仍严格裁在轮廓内。
 */
@Composable
internal fun Modifier.exFloatingGlass(
    shape: Shape,
    overlay: Color = Color.Transparent,
    /** 额外模糊量（dp）：迷你播放条这类承载单行文字、后方又是大标题列表的胶囊需要比底栏更强的后景模糊来消除透字重影。 */
    blurBoostDp: Float = 0f,
): Modifier {
    val chrome = LocalExpressiveChrome.current
    val p = chrome.palette
    val quality = LocalGlassQuality.current
    val effective = resolveGlassQuality(quality)
    val look = resolveExGlassLook(p.dark, chrome.glass, effective, chrome.glassStrength)
    val backdrop = LocalExBackdrop.current
    if (look.active && backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // 清透玻璃外观（SimpMusic 同口径）：基础模糊 8dp × blurFactor（清透 ×0.25 ≈2dp，标准 8dp，
        // 着色 ×4 ≈32dp）。基准铺纱仍是薄纱（亮色压暗 4%，暗色提亮 6%）：清透收到 0.3×；着色时
        // 浅色换成 0.85 白霜、深色把白纱退场换成 #666 × 0.3 的乳灰霜；不做高饱和 vibrancy，浅蓝底不泛青。
        val blurDp = (look.blurDp + blurBoostDp).coerceIn(2f, 32f)
        val baseVeil = if (p.dark) 0.06f else 0.04f
        val clearVeil = baseVeil * lerp(1f, GLASS_CLEAR_VEIL, look.clearing)
        val frost = look.frosting
        val surfaceAlpha = if (p.dark) clearVeil * (1f - frost) else lerp(clearVeil, GLASS_TINTED_LIGHT_ALPHA, frost)
        val frostGrey = if (p.dark) GLASS_TINTED_DARK_ALPHA * frost else 0f
        return this
            // 先裁轮廓再画 backdrop：整个模糊层（含 RenderEffect 外溢）都限定在胶囊/圆自身面积内，
            // 不会在控件外接矩形四角露出玻璃或形成「大矩形包住面板」。
            .clip(shape)
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                highlight = null,
                shadow = null,
                innerShadow = null,
                effects = {
                    colorControls(
                        brightness = 0.05f,
                        contrast = 1f,
                        saturation = 1.2f + 0.3f * look.tint,
                    )
                    blur(blurDp.dp.toPx())
                    // 边缘浅折射与 SimpMusic 一致：高度保持在不大于短边一半，避免宽胶囊中轴出现接缝。
                    if (shape is androidx.compose.foundation.shape.CornerBasedShape) {
                        lens(
                            refractionHeight = size.minDimension / 4f,
                            refractionAmount = size.minDimension / 2f,
                            depthEffect = false,
                        )
                    }
                },
                onDrawSurface = {
                    if (p.dark) {
                        drawRect(Color.White.copy(alpha = surfaceAlpha))
                        if (frostGrey > 0f) drawRect(GlassTintedDarkVeil.copy(alpha = frostGrey))
                    } else if (frost > 0f) {
                        drawRect(Color.White.copy(alpha = surfaceAlpha))
                    } else {
                        drawRect(Color.Black.copy(alpha = surfaceAlpha))
                    }
                    if (overlay.alpha > 0f) drawRect(overlay)
                },
            )
    }
    val fallbackBase = if (p.dark) p.surfaceHigh.copy(alpha = 0.70f) else p.surface.copy(alpha = 0.72f)
    return this
        .clip(shape)
        .background(fallbackBase)
        .then(if (overlay.alpha > 0f) Modifier.background(overlay) else Modifier)
}

/** 实际模糊半径（dp）：基础 8dp × 外观系数（2dp / 8dp / 32dp），卡片路径封顶 18dp 避开部分 GPU 的 RenderEffect 半径上限。 */
internal fun exGlassBlurDp(look: ExGlassLook): Float =
    look.blurDp.coerceAtMost(18f)

/** 真实 backdrop 玻璃效果：vibrancy + 色彩控制 + 外观模糊 + 边缘折射（对齐 SimpMusic 效果链）。 */
internal fun BackdropEffectScope.exGlassEffects(look: ExGlassLook, large: Boolean, shape: androidx.compose.ui.graphics.Shape) {
    vibrancy()
    colorControls(
        brightness = 0.05f,
        contrast = 1f,
        saturation = 1.5f,
    )
    blur(exGlassBlurDp(look).dp.toPx())
    // 圆角卡片/胶囊才支持 SDF 边缘折射；矩形等形状直接跳过。
    if (shape is androidx.compose.foundation.shape.CornerBasedShape) {
        val lensHeight = (if (large) 12.dp.toPx() else size.minDimension / 4f) * look.lensScale
        val lensAmount = (if (large) 18.dp.toPx() else size.minDimension / 2f) * look.lensScale
        lens(
            refractionHeight = lensHeight,
            refractionAmount = lensAmount,
            depthEffect = false,
            chromaticAberration = false,
        )
    }
}
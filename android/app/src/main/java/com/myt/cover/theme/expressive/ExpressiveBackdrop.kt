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
): Modifier {
    val chrome = LocalExpressiveChrome.current
    val p = chrome.palette
    val quality = LocalGlassQuality.current
    val effective = resolveGlassQuality(quality)
    val look = resolveExGlassLook(p.dark, chrome.glass, effective, chrome.glassStrength)
    val backdrop = LocalExBackdrop.current
    if (look.active && backdrop != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        // 清透玻璃：模糊 8→16dp 磨柔底层内容；铺纱用与参考稿同向的中性色（亮色压暗 2%→4.5%，
        // 暗色提亮 3%→8%），不做高饱和 vibrancy，浅蓝底不会被推到青绿。
        val blurDp = lerp(8f, 16f, look.strength)
        val veil = if (p.dark) lerp(0.03f, 0.08f, look.strength) else lerp(0.02f, 0.045f, look.strength)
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
                        brightness = 0f,
                        contrast = 1f,
                        saturation = 1f + 0.04f * look.strength,
                    )
                    blur(blurDp.dp.toPx())
                },
                onDrawSurface = {
                    drawRect(if (p.dark) Color.White.copy(alpha = veil) else Color.Black.copy(alpha = veil))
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
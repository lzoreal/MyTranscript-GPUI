package com.myt.cover.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.Motion
import kotlin.math.min

/**
 * 按压原语（Motion 3.0 S1）：
 * - 按压进度由 `interactionSource.interactions` 流驱动 `Animatable`（`Motion.Spring.Snappy`），
 *   组合期不读任何动画值 → **按压 0 重组**；旧实现用 `collectIsPressedAsState + animateFloatAsState`，每次按压重组 2 次且逐帧读动画值。
 * - 缩放与高亮都在 `drawWithContent` 里按 `press.value` 计算 → 只失效绘制阶段，**不新建 RenderEffect / RenderNode**；
 *   旧实现每帧重建 ColorMatrix RenderEffect 并按按压状态增删 graphicsLayer。
 * - 高亮用 8% 白色叠加（原型 `.is-press brightness(1.14)` 的暗底观感）：圆角上限 12dp，避免整块矩形高亮溢出圆钮。
 */
@Composable
fun Modifier.motionPress(
    source: MutableInteractionSource,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    pressScale: Float = 0.98f,
    highlight: Float = 0.08f,
    onClick: () -> Unit,
): Modifier {
    val press = remember { Animatable(0f) }
    val motionOn = Motion.enabled()
    LaunchedEffect(source, motionOn) {
        if (!motionOn) {
            press.snapTo(0f)
            return@LaunchedEffect
        }
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> press.animateTo(1f, Motion.Spring.Snappy)
                is PressInteraction.Release, is PressInteraction.Cancel -> press.animateTo(0f, Motion.Spring.Snappy)
            }
        }
    }
    return this
        .drawWithContent {
            val p = press.value
            if (p <= 0.0001f) {
                this@drawWithContent.drawContent()
            } else {
                val s = 1f - (1f - pressScale) * p
                scale(s, s, pivot = center) { this@drawWithContent.drawContent() }
                if (highlight > 0f) {
                    val r = min(12.dp.toPx(), size.minDimension / 2f)
                    drawRoundRect(
                        color = Color.White.copy(alpha = highlight * p),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                    )
                }
            }
        }
        .clickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
        )
}

/** 同 [motionPress]，额外支持长按（底栏长按二级菜单等 6 处）。 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.motionPressCombined(
    source: MutableInteractionSource,
    enabled: Boolean = true,
    role: Role? = Role.Button,
    pressScale: Float = 0.98f,
    highlight: Float = 0.08f,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
): Modifier {
    val press = remember { Animatable(0f) }
    val motionOn = Motion.enabled()
    LaunchedEffect(source, motionOn) {
        if (!motionOn) {
            press.snapTo(0f)
            return@LaunchedEffect
        }
        source.interactions.collect { interaction ->
            when (interaction) {
                is PressInteraction.Press -> press.animateTo(1f, Motion.Spring.Snappy)
                is PressInteraction.Release, is PressInteraction.Cancel -> press.animateTo(0f, Motion.Spring.Snappy)
            }
        }
    }
    return this
        .drawWithContent {
            val p = press.value
            if (p <= 0.0001f) {
                this@drawWithContent.drawContent()
            } else {
                val s = 1f - (1f - pressScale) * p
                scale(s, s, pivot = center) { this@drawWithContent.drawContent() }
                if (highlight > 0f) {
                    val r = min(12.dp.toPx(), size.minDimension / 2f)
                    drawRoundRect(
                        color = Color.White.copy(alpha = highlight * p),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                    )
                }
            }
        }
        .combinedClickable(
            interactionSource = source,
            indication = null,
            enabled = enabled,
            role = role,
            onClick = onClick,
            onLongClick = onLongClick,
        )
}
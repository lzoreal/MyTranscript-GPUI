package com.myt.cover.theme.expressive

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.Motion

/** 单点活动波透明度：progress 0→1 对应 0.26→1（反向循环由 infiniteRepeatable 负责）。 */
internal fun exLoadingDotAlpha(progress: Float): Float =
    0.26f + 0.74f * progress.coerceIn(0f, 1f)

/**
 * 连续任务的三点活动波：逐点错峰 0.26↔1 透明度 + 1.2dp 轻起落（620ms，140ms 步进），
 * 一个循环接一个循环不断流；关闭界面动效或 [active] 为 false 时退化为静态点。
 * 用于加载中 / 实时识别中 / 等待语音等「任务仍在进行」的状态。
 */
@Composable
fun ExLoadingDots(
    tint: Color,
    modifier: Modifier = Modifier,
    dotSize: Dp = 4.5.dp,
    dotGap: Dp = 5.dp,
    active: Boolean = true,
) {
    val animate = exMicroMotionOn() && active
    val transition = if (animate) rememberInfiniteTransition(label = "exLoadingDots") else null
    val liftPx = with(LocalDensity.current) { 1.2.dp.toPx() }
    val staticAlpha = if (active) 0.82f else 0.35f
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dotGap),
    ) {
        repeat(3) { index ->
            // 动画值只在图层阶段读：循环期间零重组，避免三点每帧刷新整行。
            val progressState = if (transition != null) {
                transition.animateFloat(
                    initialValue = 0f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(Motion.DOT_LOOP, easing = Motion.Breathe),
                        repeatMode = RepeatMode.Reverse,
                        initialStartOffset = StartOffset(index * Motion.BREATH_STEP),
                    ),
                    label = "exLoadingDot$index",
                )
            } else {
                null
            }
            Box(
                Modifier
                    .size(dotSize)
                    .graphicsLayer {
                        val a = progressState?.let { exLoadingDotAlpha(it.value) } ?: staticAlpha
                        alpha = a
                        translationY = if (progressState != null) -(1f - a) * liftPx else 0f
                    }
                    .clip(CircleShape)
                    .background(tint),
            )
        }
    }
}
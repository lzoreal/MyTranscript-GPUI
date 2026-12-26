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
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.Motion

/**
 * 加载三点：逐点错峰 0.30↔1 透明度呼吸（620ms，140ms 步进）；关闭界面动效时静态等亮。
 * 用于歌词等待占位等「正在等数据」的状态，替换静止圆点。
 */
@Composable
fun ExLoadingDots(
    tint: Color,
    modifier: Modifier = Modifier,
    dotSize: Dp = 4.5.dp,
    dotGap: Dp = 5.dp,
) {
    val motionOn = LocalExpressiveMotion.current
    val transition = if (motionOn) rememberInfiniteTransition(label = "exLoadingDots") else null
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dotGap),
    ) {
        repeat(3) { index ->
            val alpha = if (transition != null) {
                val animated by transition.animateFloat(
                    initialValue = 0.30f,
                    targetValue = 1f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(620, easing = Motion.Std),
                        repeatMode = RepeatMode.Reverse,
                        initialStartOffset = StartOffset(index * 140),
                    ),
                    label = "exLoadingDot$index",
                )
                animated
            } else {
                1f
            }
            Box(
                Modifier
                    .size(dotSize)
                    .graphicsLayer { this.alpha = alpha }
                    .clip(CircleShape)
                    .background(tint),
            )
        }
    }
}
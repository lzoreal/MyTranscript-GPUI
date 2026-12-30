package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.Motion
import kotlin.math.roundToInt

/** 出错态文案色：深色底用柔和红，浅色底用深红（沿用表现力主题既有错误提示色）。 */
internal fun exLiveErrColor(p: ExpressivePalette): Color =
    if (p.dark) Color(0xFFFF8A80) else Color(0xFFB3261E)

/**
 * 实时识别不再单开界面：识别结果按播放头同步后映射进原有文字稿 / 字幕条 / 电台在播卡，
 * 这里只提供统一的状态与当前句文案，供各原有界面复用。
 */
internal fun exLiveStatus(live: ExLiveAsr): String = when {
    live.err -> live.text.ifBlank { "实时识别不可用" }
    live.paused -> "已暂停"
    live.stream -> "实时识别 · 跟随直播"
    live.tapped -> "实时识别 · 跟随播放"
    live.leadSecs > 0 && live.aheadSec >= 1.0 -> "实时识别 · 已预识别 ${live.aheadSec.roundToInt()} 秒"
    else -> "实时识别中…"
}

/** 当前播放位置对应的实时字幕句（已同步，不含提前量）；还没出字时给占位文案。 */
internal fun exLiveCaption(live: ExLiveAsr): String = when {
    live.err -> live.text.ifBlank { "实时识别不可用" }
    live.lines.isNotEmpty() -> live.lines.last().text
    live.paused -> "已暂停"
    else -> "实时识别中…"
}

/**
 * 实时识别状态文案：状态本身切换仍走 [ExStateText]；「已预识别 N 秒」把数字拆成
 * [ExAnimatedCounter]，每秒只让变化的数位轻换，整行不再每秒淡出重进，连续识别时保持稳定。
 */
@Composable
internal fun ExLiveStatusText(
    live: ExLiveAsr,
    color: Color,
    size: TextUnit = 12.5.sp,
    weight: FontWeight = FontWeight.SemiBold,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
) {
    val full = exLiveStatus(live)
    val counting = !live.err && !live.paused && !live.stream && !live.tapped &&
        live.leadSecs > 0 && live.aheadSec >= 1.0
    if (counting) {
        Row(
            modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(full) },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ExText(
                text = "实时识别 · 已预识别",
                color = color,
                size = size,
                weight = weight,
                maxLines = 1,
            )
            ExAnimatedCounter(
                value = live.aheadSec.roundToInt(),
                prefix = " ",
                suffix = " 秒",
                color = color,
                size = size,
                weight = weight,
            )
        }
    } else {
        ExStateText(
            text = full,
            color = color,
            size = size,
            weight = weight,
            maxLines = maxLines,
            modifier = modifier,
        )
    }
}

/**
 * 实时字幕换句：识别结果逐句追加/改写时，旧句向上淡走 4dp，新句从下方 8dp 淡入落定
 * （[Motion.CONTENT] Decel / [Motion.FAST] Accel），与全站句带换气、状态文案切换同一套节奏。
 * 不滚动、不弹跳、不闪光标；关闭界面动效时直接替换。高度保持目标句 maxLines，避免推挤上下控件太多。
 */
@Composable
internal fun ExLiveCaptionText(
    text: String,
    color: Color,
    size: TextUnit,
    weight: FontWeight,
    modifier: Modifier = Modifier,
    maxLines: Int = 2,
    lineHeight: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign = TextAlign.Start,
    alignment: Alignment = Alignment.CenterStart,
) {
    // 还没出第一句时是持续任务：用三点活动波表达「正在识别」，其余句子仍走下面的换句动效。
    if (text == "实时识别中…") {
        ExThinkingText(
            text = text,
            modifier = modifier,
            color = color,
            size = size,
            weight = weight,
            lineHeight = lineHeight,
            maxLines = maxLines,
            dotSize = 4.dp,
            dotGap = 3.5.dp,
            dotColor = color.copy(alpha = 0.72f),
            textAlign = textAlign,
        )
        return
    }
    if (!exMicroMotionOn()) {
        ExText(
            text = text,
            modifier = modifier,
            color = color,
            size = size,
            weight = weight,
            maxLines = maxLines,
            lineHeight = lineHeight,
            textAlign = textAlign,
        )
        return
    }
    val lift = with(LocalDensity.current) { 8.dp.roundToPx() }
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(tween(Motion.CONTENT, easing = Motion.Decel)) +
                slideInVertically(tween(Motion.CONTENT, easing = Motion.Decel)) { lift }) togetherWith
                (fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
                    slideOutVertically(tween(Motion.FAST, easing = Motion.Accel)) { -lift / 2 })
        },
        contentAlignment = alignment,
        label = "exLiveCaption",
    ) { shown ->
        ExText(
            text = shown,
            modifier = Modifier.fillMaxWidth(),
            color = color,
            size = size,
            weight = weight,
            maxLines = maxLines,
            lineHeight = lineHeight,
            textAlign = textAlign,
        )
    }
}

/** 实时识别的连续任务标记：活跃时三点活动波（620ms 循环不断流），暂停 / 关闭动效时静态变淡。 */
@Composable
internal fun ExLivePulseDot(
    active: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 6.dp,
    color: Color = exPalette().primary,
) {
    ExLoadingDots(
        tint = if (active) color else color.copy(alpha = 0.42f),
        modifier = modifier,
        dotSize = (size * 0.62f).coerceAtLeast(3.dp),
        dotGap = (size * 0.45f).coerceAtLeast(2.dp),
        active = active,
    )
}

/**
 * 实时识别新追加的句子上桌：只给最新一句一次 180ms 淡入 + 8dp 上移（[Motion.CONTENT] Decel），
 * 之后同一项不再重复播；关闭动效或首次进入会话的存量行直接静止呈现。
 */
@Composable
internal fun ExLiveLineReveal(
    animate: Boolean,
    revealKey: Any?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val motionOn = exMicroMotionOn()
    val progress = remember(revealKey) { Animatable(if (animate && motionOn) 0f else 1f) }
    LaunchedEffect(revealKey, animate, motionOn) {
        if (animate && motionOn) {
            progress.snapTo(0f)
            progress.animateTo(1f, tween(Motion.CONTENT, easing = Motion.Decel))
        } else if (progress.value != 1f) {
            progress.snapTo(1f)
        }
    }
    val liftPx = with(LocalDensity.current) { 8.dp.toPx() }
    Box(
        modifier.graphicsLayer {
            alpha = progress.value
            translationY = liftPx * (1f - progress.value)
        },
    ) { content() }
}
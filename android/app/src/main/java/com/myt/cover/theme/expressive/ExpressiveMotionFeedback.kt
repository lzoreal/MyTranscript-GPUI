package com.myt.cover.theme.expressive

import android.provider.Settings as AndroidSettings
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.AppToastBus
import com.myt.cover.ui.AppToastEvent
import com.myt.cover.ui.Motion
import kotlinx.coroutines.delay

/**
 * 表现力主题的「克制优雅」微动效原语：
 * 数字逐位滚动 / 状态文案轻换 / 骨架屏呼吸与内容揭示 / 自绘 Toast / 计数 Badge / 思考呼吸。
 *
 * 全部时长 / 曲线 / 循环取自 [Motion] 语义 token；关闭「界面动效」或系统动画缩放为 0 时回退静态。
 * 参数与 [D:\gpui-probe\out\motion-restraint-prototype-2026-12-27\index.html] 原型一致：
 * 数字 4dp / [Motion.CONTENT]、状态 2dp / [Motion.CONTENT] / [Motion.FAST]、
 * 骨架逐行错峰明暗波 / [Motion.AMBIENT_LOOP] + [Motion.REVEAL]、Toast 10dp / 0.98 / [Motion.CONTENT] / [Motion.EXIT] / [Motion.TOAST_HOLD]、
 * Badge 0.86→1 / [Motion.CONTROL]、连续任务三点活动波（[ExLoadingDots] / [Motion.DOT_LOOP] + [Motion.BREATH_STEP]）。
 */

/** 微动效统一门控：主题「界面动效」开 + 系统动画缩放未关闭（开发者选项/无障碍「移除动画」）。 */
@Composable
internal fun exMicroMotionOn(): Boolean {
    val themeOn = LocalExpressiveMotion.current
    val context = LocalContext.current
    val systemOn = remember(context) {
        runCatching {
            AndroidSettings.Global.getFloat(
                context.contentResolver,
                AndroidSettings.Global.ANIMATOR_DURATION_SCALE,
                1f,
            ) > 0f
        }.getOrDefault(true)
    }
    return themeOn && systemOn
}

/** 空态统一入场（Vibe #022）：[Motion.EMPTY_IN] Decel 淡入 + 6dp 上移；关闭界面动效时直接静态。 */
fun Modifier.exEmptyAppear(key: Any? = Unit): Modifier = composed {
    val motionOn = exMicroMotionOn()
    val progress = remember(key, motionOn) { Animatable(if (motionOn) 0f else 1f) }
    LaunchedEffect(key, motionOn) {
        if (motionOn) {
            progress.animateTo(1f, tween(Motion.EMPTY_IN, easing = Motion.Decel))
        } else {
            progress.snapTo(1f)
        }
    }
    val liftPx = with(LocalDensity.current) { 6.dp.toPx() }
    graphicsLayer {
        alpha = progress.value
        translationY = liftPx * (1f - progress.value)
    }
}

/**
 * 数字滚动：整数变化时只让发生变化的数位淡入并上移 4dp（180ms，接近临界阻尼），无 3D 滚轮与弹跳。
 * 整行用单一语义节点暴露完整文本（如「下载本集音频 35%」），视觉拆分不影响读屏与测试。
 */
@Composable
fun ExAnimatedCounter(
    value: Int,
    modifier: Modifier = Modifier,
    prefix: String = "",
    suffix: String = "",
    color: Color = exPalette().onSurface,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Normal,
    lineHeight: TextUnit = TextUnit.Unspecified,
) {
    val motionOn = exMicroMotionOn()
    val text = value.toString()
    val full = prefix + text + suffix
    // 普通数组保存上一帧文本：不触发重组，避免动画协程被中途取消。
    val prevRef = remember { arrayOfNulls<String>(1) }
    val liftPx = with(LocalDensity.current) { 4.dp.toPx() }
    Row(
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(full) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (prefix.isNotEmpty()) {
            ExText(
                text = prefix,
                modifier = Modifier.alignByBaseline(),
                color = color,
                size = size,
                weight = weight,
                lineHeight = lineHeight,
                tabularNums = true,
            )
        }
        text.forEachIndexed { index, ch ->
            val old = prevRef[0]
            val changed = motionOn && old != null && old.getOrNull(index) != ch
            key(index, ch) {
                val progress = remember { Animatable(if (changed) 0f else 1f) }
                LaunchedEffect(Unit) {
                    if (changed && progress.value < 1f) {
                        progress.animateTo(1f, tween(Motion.CONTENT, easing = Motion.Decel))
                    }
                }
                ExText(
                    text = ch.toString(),
                    modifier = Modifier
                        .alignByBaseline()
                        .graphicsLayer {
                            alpha = progress.value
                            translationY = liftPx * (1f - progress.value)
                        },
                    color = color,
                    size = size,
                    weight = weight,
                    lineHeight = lineHeight,
                    tabularNums = true,
                )
            }
        }
        if (suffix.isNotEmpty()) {
            ExText(
                text = suffix,
                modifier = Modifier.alignByBaseline(),
                color = color,
                size = size,
                weight = weight,
                lineHeight = lineHeight,
                tabularNums = true,
            )
        }
    }
    SideEffect { prevRef[0] = text }
}

/** 状态文案切换：旧文案 120ms 淡出，新文案上移 2dp + 淡入 180ms；关闭动效时直接替换。 */
@Composable
fun ExStateText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = exPalette().onSurface,
    size: TextUnit = 14.sp,
    weight: FontWeight = FontWeight.Normal,
    maxLines: Int = 1,
    lineHeight: TextUnit = TextUnit.Unspecified,
    letterSpacing: TextUnit = TextUnit.Unspecified,
    textAlign: TextAlign = TextAlign.Start,
) {
    if (!exMicroMotionOn()) {
        ExText(
            text = text,
            modifier = modifier,
            color = color,
            size = size,
            weight = weight,
            maxLines = maxLines,
            lineHeight = lineHeight,
            letterSpacing = letterSpacing,
            textAlign = textAlign,
        )
        return
    }
    val liftPx = with(LocalDensity.current) { 2.dp.roundToPx() }
    AnimatedContent(
        targetState = text,
        modifier = modifier,
        transitionSpec = {
            (fadeIn(tween(Motion.CONTENT, easing = Motion.Decel)) +
                slideInVertically(tween(Motion.CONTENT, easing = Motion.Decel)) { liftPx }) togetherWith
                fadeOut(tween(Motion.FAST, easing = Motion.Accel))
        },
        contentAlignment = Alignment.CenterStart,
        label = "exStateText",
    ) { target ->
        ExText(
            text = target,
            color = color,
            size = size,
            weight = weight,
            maxLines = maxLines,
            lineHeight = lineHeight,
            letterSpacing = letterSpacing,
            textAlign = textAlign,
        )
    }
}

/** 骨架单行透明度：wave 0→1 线性推进，行号错峰 0.16 个周期，范围 0.50→0.82 再回到 0.50。 */
internal fun exSkeletonLineAlpha(wave: Float, index: Int): Float {
    val phase = ((wave + index * 0.16f) % 1f + 1f) % 1f
    return 0.50f + 0.32f * (0.5f + 0.5f * kotlin.math.cos(2.0 * Math.PI * phase).toFloat())
}

/**
 * 骨架波共享时钟：同一组骨架共用一条向下流动的明暗波，避免每个占位块各自呼吸造成视觉噪点。
 * 关闭动效返回 null，骨架块退化为静态 0.7。
 */
@Composable
fun rememberExSkeletonWave(): State<Float>? {
    val motionOn = exMicroMotionOn()
    return if (motionOn) {
        val transition = rememberInfiniteTransition(label = "exSkeleton")
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(Motion.AMBIENT_LOOP / 2, easing = Motion.Linear),
                repeatMode = RepeatMode.Restart,
            ),
            label = "exSkeletonWave",
        )
    } else {
        null
    }
}

/**
 * 骨架基础块：只保留形态（圆角/胶囊/圆形由 shape 决定）与共享波相位，不画边框与分隔线。
 * [phase] 用整数格错峰，调用方按阅读顺序递增，让明暗波沿版面向下流动。
 */
@Composable
fun ExSkeletonBlock(
    modifier: Modifier = Modifier,
    wave: State<Float>?,
    phase: Int = 0,
    shape: Shape = RoundedCornerShape(4.dp),
) {
    val p = exPalette()
    Box(
        modifier
            .clip(shape)
            .background(p.onSurface.copy(alpha = 0.11f))
            .graphicsLayer {
                val t = wave?.value
                alpha = if (t == null) 0.72f else exSkeletonLineAlpha(t, phase)
            },
    )
}

/** 骨架屏占位：逐行错峰明暗波（0.50↔0.82，约 900ms 一循环），沿列表向下连续流动；关闭动效时静态 0.72。 */
@Composable
fun ExSkeletonLines(
    modifier: Modifier = Modifier,
    lineCount: Int = 3,
    lineHeight: Dp = 13.dp,
    lineSpacing: Dp = 10.dp,
    widths: List<Float> = emptyList(),
    radius: Dp = 4.dp,
) {
    val wave = rememberExSkeletonWave()
    val resolvedWidths = if (widths.isEmpty()) {
        List(lineCount) { i -> when (i % 3) { 0 -> 1f; 1 -> 0.94f; else -> 0.68f } }
    } else {
        widths.take(lineCount)
    }
    Column(
        modifier = modifier.testTag("ex-skeleton"),
        verticalArrangement = Arrangement.spacedBy(lineSpacing),
    ) {
        resolvedWidths.forEachIndexed { index, widthFraction ->
            ExSkeletonBlock(
                modifier = Modifier
                    .fillMaxWidth(widthFraction.coerceIn(0.05f, 1f))
                    .height(lineHeight),
                wave = wave,
                phase = index,
                shape = RoundedCornerShape(radius),
            )
        }
    }
}

/** 骨架屏 → 内容：加载结束用 240ms 交叉淡入揭示真实内容；关闭动效时直接切换。 */
@Composable
fun ExSkeletonReveal(
    loading: Boolean,
    modifier: Modifier = Modifier,
    skeleton: @Composable () -> Unit,
    content: @Composable () -> Unit,
) {
    if (!exMicroMotionOn()) {
        Box(modifier) {
            if (loading) skeleton() else content()
        }
        return
    }
    // 直接用显隐 + alpha 交叉淡入，避免 Crossfade 缓存内容 lambda 导致
    // 组合局部（阅读字号/行距等）变化后子树不随状态更新重排。
    val alpha by animateFloatAsState(
        targetValue = if (loading) 0f else 1f,
        animationSpec = tween(Motion.REVEAL, easing = Motion.Decel),
        label = "exSkeletonReveal",
    )
    Box(modifier) {
        if (loading) {
            Box(Modifier.graphicsLayer { this.alpha = 1f - alpha }) { skeleton() }
        } else {
            Box(Modifier.graphicsLayer { this.alpha = alpha }) { content() }
        }
    }
}

/** 计数 Badge：出现 86%→100% + 淡入 160ms，计数变化原地淡入 140ms，归零 120ms 缩小淡出。 */
@Composable
fun ExCountBadge(
    count: Int,
    modifier: Modifier = Modifier,
    backgroundColor: Color = exPalette().primary,
    contentColor: Color = exPalette().onPrimary,
    minWidth: Dp = 22.dp,
    minHeight: Dp = 20.dp,
    fontSize: TextUnit = 11.5.sp,
) {
    val motionOn = exMicroMotionOn()
    if (!motionOn) {
        if (count > 0) {
            ExBadgePill(
                count = count,
                modifier = modifier,
                backgroundColor = backgroundColor,
                contentColor = contentColor,
                minWidth = minWidth,
                minHeight = minHeight,
                fontSize = fontSize,
                animateCount = false,
            )
        }
        return
    }
    var shown by remember { mutableIntStateOf(if (count > 0) count else 1) }
    if (count > 0) shown = count
    AnimatedVisibility(
        visible = count > 0,
        modifier = modifier,
        enter = fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
            scaleIn(tween(Motion.CONTROL, easing = Motion.Decel), initialScale = 0.86f),
        exit = fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
            scaleOut(tween(Motion.FAST, easing = Motion.Accel), targetScale = 0.86f),
        label = "exCountBadge",
    ) {
        ExBadgePill(
            count = shown,
            backgroundColor = backgroundColor,
            contentColor = contentColor,
            minWidth = minWidth,
            minHeight = minHeight,
            fontSize = fontSize,
            animateCount = true,
        )
    }
}

@Composable
private fun ExBadgePill(
    count: Int,
    modifier: Modifier = Modifier,
    backgroundColor: Color,
    contentColor: Color,
    minWidth: Dp,
    minHeight: Dp,
    fontSize: TextUnit,
    animateCount: Boolean,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = minWidth, minHeight = minHeight)
            .clip(RoundedCornerShape(50))
            .background(backgroundColor)
            .padding(horizontal = 7.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (animateCount) {
            AnimatedContent(
                targetState = count,
                transitionSpec = {
                    fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) togetherWith
                        fadeOut(tween(Motion.FAST, easing = Motion.Accel))
                },
                contentAlignment = Alignment.Center,
                label = "exBadgeCount",
            ) { n ->
                ExText(
                    text = n.toString(),
                    color = contentColor,
                    size = fontSize,
                    weight = FontWeight.Bold,
                    maxLines = 1,
                    tabularNums = true,
                )
            }
        } else {
            ExText(
                text = count.toString(),
                color = contentColor,
                size = fontSize,
                weight = FontWeight.Bold,
                maxLines = 1,
                tabularNums = true,
            )
        }
    }
}

/** 底栏未读圆点：出现/消失做 160ms 的 86%→100% 轻缩放淡入淡出，替代直接显隐。 */
@Composable
fun ExPresenceDot(
    visible: Boolean,
    modifier: Modifier = Modifier,
    size: Dp = 6.dp,
    color: Color = exPalette().primary,
) {
    if (!exMicroMotionOn()) {
        if (visible) {
            Box(modifier.size(size).clip(CircleShape).background(color))
        }
        return
    }
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(tween(Motion.CONTROL, easing = Motion.Decel)) +
            scaleIn(tween(Motion.CONTROL, easing = Motion.Decel), initialScale = 0.86f),
        exit = fadeOut(tween(Motion.FAST, easing = Motion.Accel)) +
            scaleOut(tween(Motion.FAST, easing = Motion.Accel), targetScale = 0.86f),
        label = "exPresenceDot",
    ) {
        Box(Modifier.size(size).clip(CircleShape).background(color))
    }
}

/**
 * 连续任务状态行：左侧三点活动波（[ExLoadingDots]，620ms 循环不断流）+ 文案；
 * 文案去掉末尾省略号后由 [ExStateText] 做 2dp/[Motion.CONTENT] 轻换（语义仍保留完整原文）。
 * [active] 为 false（已暂停 / 出错）时三点静止变淡；关闭界面动效时整体静态。
 */
@Composable
fun ExThinkingText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = exPalette().onSurfaceVariant,
    size: TextUnit = 13.sp,
    weight: FontWeight = FontWeight.Medium,
    lineHeight: TextUnit = TextUnit.Unspecified,
    maxLines: Int = 2,
    dotSize: Dp = 4.5.dp,
    dotGap: Dp = 4.5.dp,
    dotColor: Color = exPalette().primary,
    active: Boolean = true,
    textAlign: TextAlign = TextAlign.Start,
) {
    val spoken = text
    val visual = text.removeSuffix("…").removeSuffix("...")
    Row(
        modifier = modifier.clearAndSetSemantics { this.text = AnnotatedString(spoken) },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(dotGap),
    ) {
        ExLoadingDots(
            tint = if (active) dotColor else dotColor.copy(alpha = 0.42f),
            dotSize = dotSize,
            dotGap = dotGap,
            active = active,
        )
        ExStateText(
            text = visual,
            color = color,
            size = size,
            weight = weight,
            maxLines = maxLines,
            lineHeight = lineHeight,
            textAlign = textAlign,
        )
    }
}

/** 自绘 Toast 宿主：挂在 [ExpressiveApp] 根层最上方；底部居中上浮，不移动迷你播放条。 */
@Composable
fun ExToastHost(
    bottomPadding: Dp = 0.dp,
    modifier: Modifier = Modifier,
) {
    DisposableEffect(Unit) {
        AppToastBus.attachHost()
        onDispose { AppToastBus.detachHost() }
    }
    val event = AppToastBus.current
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, bottom = bottomPadding),
        contentAlignment = Alignment.BottomCenter,
    ) {
        if (event != null) {
            key(event.id) {
                ExToastCard(event = event, onDismissed = { AppToastBus.consume(event) })
            }
        }
    }
}

@Composable
private fun ExToastCard(
    event: AppToastEvent,
    onDismissed: () -> Unit,
) {
    val p = exPalette()
    val motionOn = exMicroMotionOn()
    // 入场用 MutableTransitionState 直接置为目标态（首帧即开始进入，不依赖协程调度）；
    // 停留与退场由 LaunchedEffect 驱动，保证自动收起且新事件到来时以新 id 重建。
    val visibleState = remember { MutableTransitionState(false).apply { targetState = true } }
    val liftPx = with(LocalDensity.current) { 10.dp.roundToPx() }
    val outPx = with(LocalDensity.current) { 4.dp.roundToPx() }
    LaunchedEffect(event.id) {
        delay(Motion.TOAST_HOLD.toLong())
        visibleState.targetState = false
        delay((Motion.EXIT + 40).toLong())
        onDismissed()
    }
    val enter = if (motionOn) {
        fadeIn(tween(Motion.CONTENT, easing = Motion.Decel)) +
            slideInVertically(tween(Motion.CONTENT, easing = Motion.Decel)) { liftPx } +
            scaleIn(tween(Motion.CONTENT, easing = Motion.Decel), initialScale = 0.98f)
    } else {
        EnterTransition.None
    }
    val exit = if (motionOn) {
        fadeOut(tween(Motion.EXIT, easing = Motion.Accel)) +
            slideOutVertically(tween(Motion.EXIT, easing = Motion.Accel)) { outPx } +
            scaleOut(tween(Motion.EXIT, easing = Motion.Accel), targetScale = 0.99f)
    } else {
        ExitTransition.None
    }
    AnimatedVisibility(visibleState = visibleState, enter = enter, exit = exit, label = "exToast") {
        val background = if (p.dark) p.surfaceTop else p.onSurface
        val foreground = if (p.dark) p.onSurface else p.surface
        Box(
            modifier = Modifier
                .testTag("ex-toast")
                .widthIn(max = 320.dp)
                .clip(RoundedCornerShape(50))
                .background(background)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            ExText(
                text = event.message,
                color = foreground,
                size = 13.sp,
                weight = FontWeight.Medium,
                maxLines = 2,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
}
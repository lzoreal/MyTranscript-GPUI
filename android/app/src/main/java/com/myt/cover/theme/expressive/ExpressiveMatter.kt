package com.myt.cover.theme.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myt.cover.feature.ui.GlassQuality
import com.myt.cover.feature.ui.LocalGlassQuality
import com.myt.cover.feature.ui.resolveGlassQuality
import com.myt.cover.ui.motion.Matter
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** 硬币堆拖拽步长：手指每滑过 0.30 个盘径，焦点换一层。 */
private const val DRAG_STEP_RATIO = 0.30f

/**
 * 硬币堆（实体动效语言「卷叠 Stacking」的落地组件）。
 *
 * 一列同质实体立在同一根中轴上：焦点层正对镜头，其余按深度 z 后退，
 * 缩放、倾斜、景深模糊、不透明度、阴影全部由 [Matter.coinFrame] 从 z 派生，不单独打关键帧。
 * 上下拖动跟手滚动（上滑看下一项），松手用 [Matter.Drag] 回弹落位到最近一层；关闭界面动效时直接跳层不加动画。
 *
 * [content] 只负责画一层圆盘内容（直径 [discSize]），所有几何变换由本组件施加。
 */
@Composable
fun ExCoinStack(
    count: Int,
    focus: Int,
    onFocusChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    discSize: Dp = 148.dp,
    visibleRadius: Int = 4,
    tag: String = "ex-coin-stack",
    content: @Composable (index: Int) -> Unit,
) {
    val motionOn = LocalExpressiveMotion.current
    val quality = resolveGlassQuality(LocalGlassQuality.current)
    // 景深模糊只在 HIGH 档且系统支持 RenderEffect 时开；其它档位退化为透明度衰减。
    val blurOn = motionOn && quality == GlassQuality.HIGH && android.os.Build.VERSION.SDK_INT >= 31
    val density = LocalDensity.current
    val dragStepDp = discSize.value * DRAG_STEP_RATIO
    val safeFocus = if (count <= 0) 0 else focus.coerceIn(0, count - 1)

    val focusAnim = remember { Animatable(safeFocus.toFloat()) }
    LaunchedEffect(safeFocus, count, motionOn) {
        if (count <= 0) return@LaunchedEffect
        if (motionOn) focusAnim.animateTo(safeFocus.toFloat(), Matter.Settle)
        else focusAnim.snapTo(safeFocus.toFloat())
    }

    var dragging by remember { mutableStateOf(false) }
    var dragDeltaDp by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val latestFocus = rememberUpdatedState(safeFocus)
    val latestOnChange = rememberUpdatedState(onFocusChange)
    val latestCount = rememberUpdatedState(count)
    val latestStep = rememberUpdatedState(dragStepDp)

    val liveFocus = if (dragging) {
        Matter.focusAfterDrag(safeFocus, -dragDeltaDp, dragStepDp, count)
    } else {
        focusAnim.value
    }

    Box(
        modifier = modifier
            .testTag(tag)
            .semantics { contentDescription = "硬币堆，第 ${safeFocus + 1} 项，共 $count 项" }
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onDragStart = {
                        dragging = true
                        dragDeltaDp = 0f
                    },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        dragDeltaDp += with(this) { dragAmount.toDp().value }
                    },
                    onDragEnd = {
                        val raw = Matter.focusAfterDrag(
                            latestFocus.value,
                            -dragDeltaDp,
                            latestStep.value,
                            latestCount.value,
                        )
                        val next = Matter.settleIndex(raw, latestCount.value)
                        dragging = false
                        scope.launch {
                            // 从松手处续上，再回弹到最近一层（不停顿、不跳帧）。
                            focusAnim.snapTo(raw)
                            if (next != latestFocus.value) {
                                latestOnChange.value(next)
                            } else {
                                focusAnim.animateTo(next.toFloat(), Matter.Drag)
                            }
                        }
                    },
                    onDragCancel = { dragging = false },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        if (count <= 0) return@Box
        val window = Matter.visibleWindow(liveFocus.roundToInt(), count, visibleRadius)
        val camDistPx = with(density) { Matter.cameraDistance(discSize.value).dp.toPx() }
        // 远处的先画、焦点最后画：用绘制顺序代替 zIndex，避免每帧改图层顺序。
        window.sortedByDescending { abs(it - liveFocus) }.forEach { index ->
            val frame = Matter.coinFrame(index - liveFocus)
            Box(
                modifier = Modifier
                    .size(discSize)
                    .graphicsLayer {
                        translationY = frame.offsetY.dp.toPx()
                        scaleX = frame.scale
                        scaleY = frame.scale
                        rotationX = frame.tiltX
                        cameraDistance = camDistPx
                        alpha = frame.alpha
                        transformOrigin = TransformOrigin.Center
                        renderEffect = if (blurOn && frame.blurDp > 0.4f) {
                            val r = frame.blurDp.dp.toPx()
                            BlurEffect(r, r, TileMode.Decal)
                        } else {
                            null
                        }
                    },
            ) {
                content(index)
            }
        }
    }
}

/**
 * 刻度：中轴上的一列细刻度，正中的一条用主题 primary 标记当前项（唯一强调色只做位置指示）。
 * 只在绘制期读 [focus]，不重组。
 */
@Composable
fun ExRankTicks(
    count: Int,
    focus: Int,
    modifier: Modifier = Modifier,
    span: Int = 5,
) {
    val p = exPalette()
    Canvas(modifier.size(width = 20.dp, height = 168.dp)) {
        if (count <= 0) return@Canvas
        val cy = size.height / 2f
        val gap = size.height / (span * 2 + 1)
        for (k in -span..span) {
            val idx = focus + k
            if (idx !in 0 until count) continue
            val y = cy + k * gap
            val focused = k == 0
            val w = (if (focused) 18f else 8f + 4f * (1f - abs(k) / span.toFloat())).dp.toPx()
            drawLine(
                color = if (focused) p.primary else p.onSurface.copy(alpha = 0.20f),
                start = Offset(size.width - w, y),
                end = Offset(size.width, y),
                strokeWidth = (if (focused) 2.5f else 1.5f).dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
    }
}
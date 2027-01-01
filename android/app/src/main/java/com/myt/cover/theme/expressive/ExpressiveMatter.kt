package com.myt.cover.theme.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.motion.Matter
import com.myt.cover.ui.motion.reelFrame
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 转盘（实体动效语言「转盘 Reel」的落地组件）。
 *
 * 一列同质圆盘排在一条横轴上：焦点盘正对镜头，左右各一台邻盘只做轻微缩小、侧转与淡化（由 [reelFrame] 派生），
 * 克制表达「还有上一台 / 下一台」。左右拖动跟手转盘（左滑看下一台），
 * 松手用 [Matter.Drag] 落位到最近一档；关闭拟物动效时直接跳档。
 *
 * [content] 只负责画一枚圆盘（直径 [discSize]，由调用方 clip），几何变换由本组件施加。
 */
@Composable
fun ExReel(
    count: Int,
    focus: Int,
    onFocusChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    discSize: Dp = 188.dp,
    visibleRadius: Int = 1,
    tag: String = "ex-reel",
    content: @Composable (index: Int, focused: Boolean) -> Unit,
) {
    val motionOn = LocalExpressiveMatter.current
    val density = LocalDensity.current
    val dragStepDp = discSize.value * Matter.REEL_DRAG_STEP_RATIO
    val safeFocus = if (count <= 0) 0 else focus.coerceIn(0, count - 1)

    val focusAnim = remember { Animatable(safeFocus.toFloat()) }
    LaunchedEffect(safeFocus, count, motionOn) {
        if (count <= 0) return@LaunchedEffect
        if (motionOn) focusAnim.animateTo(safeFocus.toFloat(), Matter.Settle) else focusAnim.snapTo(safeFocus.toFloat())
    }

    var dragging by remember { mutableStateOf(false) }
    var dragDeltaDp by remember { mutableFloatStateOf(0f) }
    val scope = rememberCoroutineScope()
    val latestFocus = rememberUpdatedState(safeFocus)
    val latestOnChange = rememberUpdatedState(onFocusChange)
    val latestCount = rememberUpdatedState(count)
    val latestStep = rememberUpdatedState(dragStepDp)

    // 逐帧的浮点焦点只在图层阶段读（见下），组合期只关心「焦点落在哪一档」：
    // 用 derivedStateOf 收成 Int，跨过半档才重组一次，旋转 / 拖拽期间不再每帧重组整组圆盘内容。
    val focusNow by remember(safeFocus, dragStepDp, count) {
        derivedStateOf {
            val f = if (dragging) {
                Matter.focusAfterDrag(safeFocus, -dragDeltaDp, dragStepDp, count)
            } else {
                focusAnim.value
            }
            f.roundToInt()
        }
    }

    Box(
        modifier = modifier
            .testTag(tag)
            .semantics { contentDescription = "转盘，第 ${safeFocus + 1} 项，共 $count 项" }
            .then(
                if (motionOn) {
                    Modifier.pointerInput(count) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                dragging = true
                                dragDeltaDp = 0f
                            },
                            onHorizontalDrag = { change, dragAmount ->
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
                                    // 从松手处续上，再回弹到最近一档（不停顿、不跳帧）。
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
                    }
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center,
    ) {
        if (count <= 0) return@Box
        val window = Matter.visibleWindow(focusNow, count, visibleRadius)
        val camDistPx = with(density) { Matter.cameraDistance(discSize.value).dp.toPx() }
        // 远处的先画、焦点最后画：用绘制顺序代替 zIndex，避免每帧改图层顺序。
        window.sortedByDescending { abs(it - focusNow) }.forEach { index ->
            Box(
                modifier = Modifier
                    .size(discSize)
                    .graphicsLayer {
                        // 弹簧 / 拖拽的逐帧焦点只在图层阶段读：每帧只失效图层，不触发重组。
                        val f = if (dragging) {
                            Matter.focusAfterDrag(safeFocus, -dragDeltaDp, dragStepDp, count)
                        } else {
                            focusAnim.value
                        }
                        val frame = reelFrame(index - f)
                        translationX = frame.offsetX.dp.toPx()
                        scaleX = frame.scale
                        scaleY = frame.scale
                        rotationY = frame.rotationY
                        cameraDistance = camDistPx
                        alpha = frame.alpha
                        transformOrigin = TransformOrigin.Center
                    },
            ) {
                content(index, index == focusNow)
            }
        }
    }
}
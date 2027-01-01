package com.myt.cover.ui.motion

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateTo
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.myt.cover.ui.Motion
import kotlin.math.abs
import kotlinx.coroutines.launch

/** 浮层跟手消退方向：播放器向下拉、我的页向右滑。 */
enum class DismissAxis { Down, Right }

/** 跟手超过该进度即松手关闭（与 Sheet 拖拽 0.28 同量级，浮层略松 → 0.25）。 */
internal const val DISMISS_FOLLOW_FRACTION = 0.25f
/** 松手速度（dp/s）超过该值直接关闭（对齐 Sheet 的 900dp/s 判定）。 */
internal const val DISMISS_FOLLOW_VELOCITY_DP = 900f
/** 跟手时浮层内容让出的圆角上限（dp），随进度线性回正。 */
internal const val DISMISS_FOLLOW_CORNER_DP = 24f

/** 松手判定纯函数：进度超阈值或沿轴速度超阈值即关闭。 */
internal fun dismissFollowShouldDismiss(progress: Float, velocityPx: Float, velocityThresholdPx: Float): Boolean =
    progress > DISMISS_FOLLOW_FRACTION || velocityPx > velocityThresholdPx

/** 跟手相位对浮层的不透明度/圆角压缩：p=0 全屏直角，p→1 让出圆角并略缩。 */
internal fun dismissFollowScale(progress: Float): Float = 1f - 0.04f * progress.coerceIn(0f, 1f)

/**
 * 浮层跟手消退容器（Motion 3.0 S8）：
 * - 沿 [axis] 方向拖动（子节点未消费该方向位移时）逐帧平移浮层本体，圆角 24dp×(1-p) 回正、背层可见；
 * - 松手按 [dismissFollowShouldDismiss]：关闭 → 150ms accel 滑出后回调 [onDismiss]；否则以松手初速度弹簧回位（Motion.Spring.Drag）；
 * - 系统预测性返回（API33+）走 [predictiveDismiss]：跟手阶段直接把系统进度映射为同一 progress；
 * - 进度写入 [mutableFloatStateOf]，只在 graphicsLayer / draw 读取 → 跟手 0 重组；[onProgress] 供宿主同步背层缩放。
 */
@Composable
fun DismissFollowBox(
    axis: DismissAxis,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    onProgress: (Float) -> Unit = {},
    content: @Composable BoxScope.() -> Unit,
) {
    val motionOn = Motion.enabled()
    val scope = rememberCoroutineScope()
    val progressState = remember { mutableFloatStateOf(0f) }
    var closing by remember { mutableStateOf(false) }
    val currentOnDismiss by rememberUpdatedState(onDismiss)
    val currentOnProgress by rememberUpdatedState(onProgress)
    val density = LocalDensity.current
    val velocityThresholdPx = with(density) { DISMISS_FOLLOW_VELOCITY_DP.dp.toPx() }
    val cornerPx = with(density) { DISMISS_FOLLOW_CORNER_DP.dp.toPx() }

    fun writeProgress(p: Float) {
        val c = p.coerceIn(0f, 1f)
        progressState.floatValue = c
        currentOnProgress(c)
    }

    fun animateOut() {
        if (closing) return
        closing = true
        scope.launch {
            val start = progressState.floatValue
            if (motionOn && start < 1f) {
                Animatable(start).animateTo(1f, tween(Motion.EXIT, easing = Motion.Accel)) {
                    writeProgress(value)
                }
            } else {
                writeProgress(1f)
            }
            currentOnDismiss()
        }
    }

    fun springBack(from: Float, initialVelocity: Float) {
        if (!motionOn) {
            writeProgress(0f)
            return
        }
        scope.launch {
            Animatable(from).animateTo(0f, Motion.Spring.Drag, initialVelocity = initialVelocity) {
                writeProgress(value)
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .predictiveDismiss(
                enabled = !closing,
                onProgress = { p -> writeProgress(p) },
                onCancel = {
                    val from = progressState.floatValue
                    scope.launch {
                        if (motionOn) {
                            Animatable(from).animateTo(0f, Motion.Spring.Settle) { writeProgress(value) }
                        } else {
                            writeProgress(0f)
                        }
                    }
                },
                onCommit = { animateOut() },
            ),
    ) {
        val wPx = constraints.maxWidth.toFloat().coerceAtLeast(1f)
        val hPx = constraints.maxHeight.toFloat().coerceAtLeast(1f)
        val span = if (axis == DismissAxis.Down) hPx else wPx
        val maxCorner = cornerPx.coerceAtMost(minOf(wPx, hPx) / 2f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(motionOn, closing, axis) {
                    if (!motionOn || closing) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val tracker = VelocityTracker()
                        var dragging = false
                        var total = 0f
                        val slop = viewConfiguration.touchSlop
                        do {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id } ?: break
                            tracker.addPosition(change.uptimeMillis, change.position)
                            if (!dragging) {
                                val delta = if (axis == DismissAxis.Down) {
                                    change.position.y - down.position.y
                                } else {
                                    change.position.x - down.position.x
                                }
                                // 子节点已消费（列表滚动 / 滑块拖动）时绝不抢手势。
                                if (delta > slop && !change.isConsumed) {
                                    dragging = true
                                    total = delta - slop
                                    writeProgress(total / span)
                                    event.changes.forEach { if (it.positionChanged()) it.consume() }
                                }
                            } else {
                                val d = if (axis == DismissAxis.Down) {
                                    change.position.y - change.previousPosition.y
                                } else {
                                    change.position.x - change.previousPosition.x
                                }
                                total += d
                                writeProgress(total / span)
                                event.changes.forEach { if (it.positionChanged()) it.consume() }
                            }
                        } while (event.changes.any { it.pressed })
                        if (dragging) {
                            val v = tracker.calculateVelocity()
                            val velocity = if (axis == DismissAxis.Down) v.y else v.x
                            if (dismissFollowShouldDismiss(progressState.floatValue, velocity, velocityThresholdPx)) {
                                animateOut()
                            } else {
                                springBack(progressState.floatValue, velocity.coerceAtLeast(0f))
                            }
                        }
                    }
                }
                .graphicsLayer {
                    val p = progressState.floatValue.coerceIn(0f, 1f)
                    if (p <= 0f) {
                        translationX = 0f
                        translationY = 0f
                        if (clip) clip = false
                        return@graphicsLayer
                    }
                    if (axis == DismissAxis.Down) translationY = p * hPx else translationX = p * wPx
                    val s = dismissFollowScale(p)
                    scaleX = s
                    scaleY = s
                    // 跟手时圆角 24dp×(1-p) 回正，露出下层页面。
                    val r = maxCorner * (1f - p)
                    if (r > 0.5f) {
                        shape = androidx.compose.foundation.shape.RoundedCornerShape(r)
                        clip = true
                    } else {
                        clip = false
                    }
                },
        ) {
            content()
        }
    }
}
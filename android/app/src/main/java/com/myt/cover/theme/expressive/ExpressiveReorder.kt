package com.myt.cover.theme.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import com.myt.cover.ui.Motion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * 列表拖动排序的跟手动画控制器（首页「调整布局」与「底栏」配置浮层共用）。
 *
 * 交互约定：
 * - 按住拖动把手后，被拖行立刻「浮起」（轻微放大 + 投影 + 高亮底），位移严格跟手；
 * - 手指越过相邻行中线即换位：被拖行扣回一格位移保持连续，邻居用 [Motion.Spring.Settle] 让位；
 * - 松手后被拖行弹簧落位并收回浮起态；
 * - 关闭「界面动效」（[LocalExpressiveMotion]）时，换位 / 让位 / 落位都直接生效，仍保留跟手位移与高亮。
 */
@Stable
internal class ExReorderController<T : Any>(
    val stepPx: Float,
    private val scope: CoroutineScope,
    private val haptics: HapticFeedback,
    private val visibleProvider: () -> List<T>,
    private val onMove: (item: T, visibleDelta: Int) -> Unit,
) {
    /** 由 [rememberExReorderController] 在每次组合时同步主题的「界面动效」开关。 */
    var motionOn: Boolean = true

    var dragging: T? by mutableStateOf(null)
        private set

    /** 被拖行相对自己槽位的实时位移（px），只在 [dragging] 非空时有意义。 */
    var dragPx: Float by mutableFloatStateOf(0f)
        private set

    /** 拖拽中的本地可见序号：不等待状态回传，连续换位时立即生效。 */
    private var localIndex = -1
    private var settleJob: Job? = null

    fun start(item: T) {
        settleJob?.cancel()
        val idx = visibleProvider().indexOf(item)
        if (idx < 0) return
        localIndex = idx
        dragging = item
        dragPx = 0f
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    fun drag(item: T, deltaY: Float) {
        if (dragging != item || localIndex < 0) return
        dragPx += deltaY
        val threshold = stepPx * 0.5f
        val dir = when {
            dragPx > threshold -> 1
            dragPx < -threshold -> -1
            else -> 0
        }
        if (dir == 0) return
        val vis = visibleProvider()
        val to = (localIndex + dir).coerceIn(0, vis.lastIndex)
        if (to == localIndex) {
            // 顶 / 底边界：停在半格内，不越界也不换位。
            dragPx = dir * stepPx * 0.45f
            return
        }
        localIndex = to
        dragPx -= dir * stepPx
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onMove(item, dir)
    }

    fun end() {
        val item = dragging ?: return
        settleJob?.cancel()
        val startPx = dragPx
        if (!motionOn || abs(startPx) < 0.5f) {
            dragPx = 0f
            dragging = null
            localIndex = -1
            return
        }
        settleJob = scope.launch {
            val anim = Animatable(startPx)
            anim.animateTo(0f, Motion.Spring.Settle) {
                dragPx = value
            }
            if (dragging == item) {
                dragPx = 0f
                dragging = null
                localIndex = -1
            }
        }
    }
}

@Composable
internal fun <T : Any> rememberExReorderController(
    visible: List<T>,
    stepDp: Dp,
    onMove: (item: T, visibleDelta: Int) -> Unit,
): ExReorderController<T> {
    val motionOn = LocalExpressiveMotion.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val stepPx = with(LocalDensity.current) { stepDp.toPx() }
    val latestVisible by rememberUpdatedState(visible)
    val latestMove by rememberUpdatedState(onMove)
    val controller = remember(stepPx) {
        ExReorderController(
            stepPx = stepPx,
            scope = scope,
            haptics = haptics,
            visibleProvider = { latestVisible },
            onMove = { item, delta -> latestMove(item, delta) },
        )
    }
    controller.motionOn = motionOn
    return controller
}

/**
 * 列表行修饰：被拖行跟手位移 + 浮起（放大 1.02、投影、圆角裁形），其余行在可见序号变化时
 * 从旧槽位弹簧滑入新槽位（增删 / 恢复默认 / 被别的行挤开都走这条路）。需配合 `key(item)` 使用。
 */
@Composable
internal fun <T : Any> Modifier.exReorderItem(
    controller: ExReorderController<T>,
    item: T,
    index: Int,
): Modifier {
    val isDragging = controller.dragging == item
    val shift = remember { Animatable(0f) }
    var prevIndex by remember { mutableIntStateOf(index) }
    LaunchedEffect(index) {
        val delta = prevIndex - index
        prevIndex = index
        if (controller.dragging == item || delta == 0 || !controller.motionOn) {
            shift.snapTo(0f)
            return@LaunchedEffect
        }
        shift.snapTo(delta * controller.stepPx)
        shift.animateTo(0f, Motion.Spring.Settle)
    }
    LaunchedEffect(isDragging) {
        if (isDragging) shift.snapTo(0f)
    }
    return this
        .zIndex(if (isDragging) 1f else 0f)
        .graphicsLayer {
            translationY = if (isDragging) controller.dragPx else shift.value
            val lift = if (isDragging && controller.motionOn) 1.02f else 1f
            scaleX = lift
            scaleY = lift
            if (isDragging && controller.motionOn) {
                shape = RoundedCornerShape(16.dp)
                shadowElevation = 14.dp.toPx()
            }
        }
}

/** 绑在拖动把手上的收拾手势：按下即跟手，松手 / 取消后弹簧落位。 */
internal fun <T : Any> Modifier.exReorderDragHandle(
    controller: ExReorderController<T>,
    item: T,
): Modifier = pointerInput(controller, item) {
    detectDragGestures(
        onDragStart = { controller.start(item) },
        onDragEnd = { controller.end() },
        onDragCancel = { controller.end() },
    ) { change, dragAmount ->
        change.consume()
        controller.drag(item, dragAmount.y)
    }
}

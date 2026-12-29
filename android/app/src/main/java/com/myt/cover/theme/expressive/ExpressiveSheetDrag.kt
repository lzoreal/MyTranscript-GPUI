package com.myt.cover.theme.expressive

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 底部二级菜单 / 浮层的「下滑关闭」状态机：
 * - 面板空白处 / 抓手区域：竖向拖拽直接跟随手指；
 * - 列表 / 长内容在顶部时：由 [nestedScrollConnection] 接管下拉越界量，同样带动面板下移；
 * - 松手超过阈值或快速下滑 → 触发关闭；否则弹回原位。
 */
@Stable
internal class ExSheetDragState(
    private val thresholdPx: Float,
    private val dismissVelocityPx: Float,
) {
    var offsetY by mutableFloatStateOf(0f)
        private set

    private var scope: CoroutineScope? = null
    private var anim: Job? = null
    private var pointerActive = false
    private var dismissPending = false
    internal var onDismiss: () -> Unit = {}

    fun attach(scope: CoroutineScope, onDismiss: () -> Unit) {
        this.scope = scope
        this.onDismiss = onDismiss
    }

    fun beginDrag() {
        if (dismissPending) return
        pointerActive = true
        anim?.cancel()
    }

    fun dragBy(dy: Float) {
        if (dismissPending) return
        anim?.cancel()
        offsetY = (offsetY + dy).coerceAtLeast(0f)
    }

    fun endDrag(velocityY: Float = 0f) {
        pointerActive = false
        if (dismissPending) return
        settle(velocityY = velocityY)
    }

    fun cancelDrag() {
        pointerActive = false
        if (dismissPending) return
        settle(velocityY = 0f)
    }

    /** 打开浮层时复位手势状态；关闭退场期间保留 [offsetY]，让退场动画从当前拖拽位置连续接上。 */
    fun reset() {
        anim?.cancel()
        settleJob?.cancel()
        pointerActive = false
        dismissPending = false
        offsetY = 0f
    }

    /** 拖拽结束或列表越界滚动停止后，按位移 / 速度决定关闭还是弹回。 */
    fun settle(velocityY: Float) {
        if (dismissPending) return
        val current = offsetY
        if (current <= 0f) return
        if (current >= thresholdPx || velocityY >= dismissVelocityPx) {
            dismissNow()
            return
        }
        val sc = scope ?: run {
            offsetY = 0f
            return
        }
        anim?.cancel()
        anim = sc.launch {
            Animatable(current).animateTo(
                targetValue = 0f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow),
            ) {
                offsetY = value.coerceAtLeast(0f)
            }
            offsetY = 0f
        }
    }

    private fun dismissNow() {
        if (dismissPending) return
        dismissPending = true
        pointerActive = false
        anim?.cancel()
        settleJob?.cancel()
        // 不复位 offsetY、不在退场期间重新接收手势：面板从手指松开时的位置继续滑出，不再跳回顶部重播退场。
        val close = onDismiss
        onDismiss = {}
        close()
    }

    private var settleJob: Job? = null

    val nestedScrollConnection: NestedScrollConnection = object : NestedScrollConnection {
        override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
            if (dismissPending || pointerActive) return Offset.Zero
            if (available.y > 0f) {
                // 内容已经在顶部，手指继续下拉：把越界量转成面板位移。
                dragBy(available.y)
                scheduleSettleIfIdle()
                return Offset(0f, available.y)
            }
            if (available.y < 0f && offsetY > 0f) {
                // 已经拉下一截后又往上推：先收回面板位移，再交回列表。
                val next = (offsetY + available.y).coerceAtLeast(0f)
                val used = next - offsetY
                anim?.cancel()
                offsetY = next
                scheduleSettleIfIdle()
                return Offset(0f, used)
            }
            return Offset.Zero
        }

        override suspend fun onPreFling(available: Velocity): Velocity {
            if (dismissPending || offsetY <= 0f) return Velocity.Zero
            settle(velocityY = available.y)
            return Velocity.Zero
        }
    }

    private fun scheduleSettleIfIdle() {
        settleJob?.cancel()
        val sc = scope ?: return
        settleJob = sc.launch {
            delay(120)
            if (!dismissPending && !pointerActive && offsetY > 0f) settle(velocityY = 0f)
        }
    }
}

/** 沉浸式播放 sheet 的拖拽关闭状态：由 [ExPlayerSheet] 提供，抓手组件消费。 */
internal val LocalExPlayerSheetDrag = staticCompositionLocalOf<ExSheetDragState?> { null }

@Composable
internal fun rememberExSheetDragState(
    onDismiss: () -> Unit,
    threshold: Dp = 92.dp,
): ExSheetDragState {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismiss)
    val state = remember {
        ExSheetDragState(
            thresholdPx = with(density) { threshold.toPx() },
            dismissVelocityPx = with(density) { 900.dp.toPx() },
        )
    }
    state.attach(scope) { latestDismiss() }
    return state
}

/** 给底部面板根节点挂上「下拉跟随 + 列表到顶越界联动 + 松手回弹/关闭」。 */
internal fun Modifier.exSheetDrag(state: ExSheetDragState): Modifier =
    this
        .nestedScroll(state.nestedScrollConnection)
        .pointerInput(state) {
            detectVerticalDragGestures(
                onDragStart = { state.beginDrag() },
                onVerticalDrag = { change, dragAmount ->
                    if (dragAmount != 0f) {
                        change.consume()
                        state.dragBy(dragAmount)
                    }
                },
                onDragEnd = { state.endDrag() },
                onDragCancel = { state.cancelDrag() },
            )
        }

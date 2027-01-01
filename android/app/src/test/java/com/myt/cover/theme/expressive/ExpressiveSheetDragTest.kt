package com.myt.cover.theme.expressive

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 下滑关闭状态机回归：触发关闭后保留当前拖拽位移供退场动画连续衔接，
 * 退场期间不再响应手势；下次打开（reset）才复位到顶。
 */
class ExpressiveSheetDragTest {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)

    private fun state(onDismiss: () -> Unit = {}) =
        ExSheetDragState(thresholdPx = 100f, dismissVelocityPx = 800f).apply {
            attach(scope, onDismiss)
        }

    @Test
    fun dismissKeepsOffsetAndIgnoresGesturesUntilReset() {
        var dismissed = 0
        val drag = state { dismissed++ }
        drag.beginDrag()
        drag.dragBy(140f)
        assertEquals(140f, drag.offsetY, 0.001f)

        drag.endDrag()
        assertEquals(1, dismissed)
        // 关键：关闭瞬间不清零，退场动画从手指松开位置继续。
        assertEquals(140f, drag.offsetY, 0.001f)

        // 退场期间残余手势 / 列表滚动不能再改面板位置或重复触发关闭。
        drag.beginDrag()
        drag.dragBy(60f)
        drag.endDrag()
        drag.cancelDrag()
        assertEquals(140f, drag.offsetY, 0.001f)
        assertEquals(1, dismissed)

        // 下次打开时复位。
        drag.reset()
        assertEquals(0f, drag.offsetY, 0.001f)
        drag.beginDrag()
        drag.dragBy(30f)
        assertEquals(30f, drag.offsetY, 0.001f)
    }

    @Test
    fun fastFlingDismissesEvenBelowDistanceThreshold() {
        var dismissed = false
        val drag = state { dismissed = true }
        drag.beginDrag()
        drag.dragBy(20f)
        drag.settle(velocityY = 900f)
        assertTrue(dismissed)
        assertEquals(20f, drag.offsetY, 0.001f)
    }
}
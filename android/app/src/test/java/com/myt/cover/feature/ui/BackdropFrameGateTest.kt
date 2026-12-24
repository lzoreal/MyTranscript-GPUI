package com.myt.cover.feature.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackdropFrameGateTest {
    private val ms = 1_000_000L

    @Test
    fun firstCallAlwaysRecords() {
        val gate = BackdropFrameGate()
        assertTrue(gate.shouldRecord(0L))
    }

    @Test
    fun consecutiveFramesDuringMotionAreSkipped() {
        val gate = BackdropFrameGate(minFrameGapNanos = 56 * ms)
        assertTrue(gate.shouldRecord(1_000 * ms))
        // 60Hz 连续帧：每 16.7ms 重绘一次，全部跳过。
        for (i in 1..10) {
            assertFalse(gate.shouldRecord(1_000 * ms + i * 16_666_667L))
        }
    }

    @Test
    fun recordsAgainOnceIdleRefreshArrives() {
        val gate = BackdropFrameGate(minFrameGapNanos = 56 * ms)
        assertTrue(gate.shouldRecord(1_000 * ms))
        assertFalse(gate.shouldRecord(1_016 * ms))
        // 动画结束 80ms 后的补录 tick 距离上一帧足够久。
        assertTrue(gate.shouldRecord(1_096 * ms))
        // 补录后的下一帧若紧跟（仍有动画）再次跳过。
        assertFalse(gate.shouldRecord(1_112 * ms))
    }

    @Test
    fun exactThresholdCountsAsIdle() {
        val gate = BackdropFrameGate(minFrameGapNanos = 56 * ms)
        assertTrue(gate.shouldRecord(0L))
        assertTrue(gate.shouldRecord(56 * ms))
    }
}

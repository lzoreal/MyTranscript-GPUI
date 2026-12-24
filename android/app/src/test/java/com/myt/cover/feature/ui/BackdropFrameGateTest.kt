package com.myt.cover.feature.ui

import org.junit.Assert.assertEquals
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
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        assertTrue(gate.shouldRecord(1_000 * ms))
        // 60Hz 连续帧：每 16.7ms 重绘一次，全部跳过（FROZEN：沿用上一张快照不再录制）。
        for (i in 1..10) {
            assertFalse(gate.shouldRecord(1_000 * ms + i * 16_666_667L))
        }
    }

    @Test
    fun recordsAgainOnceIdleRefreshArrives() {
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        assertTrue(gate.shouldRecord(1_000 * ms))
        assertFalse(gate.shouldRecord(1_016 * ms))
        // 动画结束 80ms 后的补录 tick 距离上一帧足够久。
        assertTrue(gate.shouldRecord(1_096 * ms))
        // 补录后的下一帧若紧跟（仍有动画）再次跳过。
        assertFalse(gate.shouldRecord(1_112 * ms))
    }

    @Test
    fun exactThresholdCountsAsIdle() {
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        assertTrue(gate.shouldRecord(0L))
        assertTrue(gate.shouldRecord(56 * ms))
    }

    @Test
    fun noteAttemptKeepsGateBusyWhilePaused() {
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        assertTrue(gate.shouldRecord(0L))
        // 墙面拖拽暂停期间只记尝试不录制。
        var t = 16 * ms
        repeat(20) {
            gate.noteAttempt(t)
            assertTrue(gate.isDrawing(t + 1 * ms, 56 * ms))
            t += 16 * ms
        }
        // 抬手后最后一帧仍算"刚画过"：首帧不补录。
        assertFalse(gate.shouldRecord(t))
        // 静止 80ms 后，补录帧距离上帧够久，允许录制。
        assertTrue(gate.shouldRecord(t + 80 * ms))
    }

    @Test
    fun isDrawingBecomesFalseAfterIdleGap() {
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        assertFalse(gate.isDrawing(0L))
        gate.noteAttempt(100 * ms)
        assertTrue(gate.isDrawing(100 * ms, 56 * ms))
        assertTrue(gate.isDrawing(150 * ms, 56 * ms))
        assertFalse(gate.isDrawing(156 * ms, 56 * ms))
    }

    @Test
    fun resetForcesNextRecord() {
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        assertTrue(gate.shouldRecord(1_000 * ms))
        assertFalse(gate.shouldRecord(1_016 * ms))
        gate.reset()
        // 模态关闭/恢复后首帧必定重新录制（当作首次调用）。
        assertTrue(gate.shouldRecord(1_020 * ms))
    }

    @Test
    fun throttledRecordsEveryGapEvenDuringContinuousMotion() {
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        val gap = 48 * ms
        // THROTTLED：连续 60Hz 帧里每满 48ms 录一次（第 1、4、7…帧），而不是全跳过。
        val recorded = (0..9).map { i -> gate.shouldRecordThrottled(i * 16 * ms, gap) }
        assertEquals(listOf(true, false, false, true, false, false, true, false, false, true), recorded)
    }

    @Test
    fun throttledTimestampOnlyAdvancesOnSuccessfulRecord() {
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        val gap = 48 * ms
        assertTrue(gate.shouldRecordThrottled(0L, gap))
        // 被跳过的尝试不得推迟下一次成功录制的时间点。
        assertFalse(gate.shouldRecordThrottled(20 * ms, gap))
        assertFalse(gate.shouldRecordThrottled(40 * ms, gap))
        assertTrue(gate.shouldRecordThrottled(48 * ms, gap))
    }

    @Test
    fun throttledCountsAsDrawingForIdleDetection() {
        val gate = BackdropFrameGate(idleGapNanos = 56 * ms)
        assertTrue(gate.shouldRecordThrottled(100 * ms, 48 * ms))
        assertTrue(gate.isDrawing(110 * ms, 56 * ms))
        assertFalse(gate.isDrawing(160 * ms, 56 * ms))
    }

    @Test
    fun defaultPolicyIsFrozenWith48msThrottleReady() {
        assertEquals(BackdropMotionMode.FROZEN, MotionBackdrop.mode)
        assertEquals(48, MotionBackdrop.throttleMs)
        assertEquals(48 * ms, MotionBackdrop.throttleGapNanos)
    }

    @Test
    fun defaultIdleGapIs56ms() {
        assertEquals(56 * ms, BackdropFrameGate.IDLE_GAP_NANOS)
    }
}
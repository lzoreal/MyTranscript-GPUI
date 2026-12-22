package com.myt.cover.feature.playback

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class PcmQueueTest {
    @Test fun appendUsesAnchorUntilFirstRealChunkThenActualStart() {
        val q = PcmQueue(30.0)
        assertEquals(30.0, q.headTimeSec(), 0.0001)
        assertEquals(0L, q.available())

        // 解码器实际输出从 29.5s（sync 帧略早）开始：时间轴采用真实起点
        q.append(ShortArray(1000), 29.5)
        assertEquals(29.5, q.headTimeSec(), 0.0001)
        assertEquals(29.5 + 1000.0 / 16_000.0, q.bufferedEndSec(), 0.0001)

        // 后续分段沿用连续时间轴，不再看 actualStartSec
        q.append(ShortArray(2000), 99.0)
        assertEquals(29.5 + 3000.0 / 16_000.0, q.bufferedEndSec(), 0.0001)
    }

    @Test fun implausibleActualStartFallsBackToAnchor() {
        val q = PcmQueue(60.0)
        // 差值超过 40 秒（或解码器给出 0）视为不可信，退回锚点 60s
        q.append(ShortArray(1600), 0.0)
        assertEquals(60.0, q.headTimeSec(), 0.0001)

        val q2 = PcmQueue(60.0)
        q2.append(ShortArray(1600), Double.NaN)
        assertEquals(60.0, q2.headTimeSec(), 0.0001)

        val q3 = PcmQueue(0.0)
        q3.append(ShortArray(1600), null)
        assertEquals(0.0, q3.headTimeSec(), 0.0001)
    }

    @Test fun appendAfterDrainKeepsTimelineContinuous() {
        val q = PcmQueue(10.0)
        q.append(ShortArray(16_000) { 1 }, 10.0)
        assertEquals(16_000, q.take(16_000).size)
        assertEquals(0L, q.available())
        assertEquals(11.0, q.headTimeSec(), 0.0001)

        // 缓冲被取空后追加的新段：时间轴从 11s 接着走，不会被重置回锚点
        q.append(ShortArray(16_000) { 2 }, 10.0)
        assertEquals(11.0, q.headTimeSec(), 0.0001)
        assertEquals(12.0, q.bufferedEndSec(), 0.0001)
    }

    @Test fun takeAssemblesAcrossChunks() {
        val q = PcmQueue(0.0)
        q.append(ShortArray(4) { 1 }, 0.0)
        q.append(ShortArray(3) { 2 }, null)
        q.append(ShortArray(3) { 3 }, null)

        assertArrayEquals(shortArrayOf(1, 1, 1, 1, 2, 2, 2, 3, 3, 3), q.take(10))
        assertEquals(0L, q.available())
        assertEquals(10.0 / 16_000.0, q.headTimeSec(), 0.000001)
    }

    @Test fun discardSkipsPartAcrossChunksAndAdvancesHead() {
        val q = PcmQueue(0.0)
        q.append(ShortArray(5) { 7 }, 0.0)
        q.append(ShortArray(5) { 8 }, null)
        q.discard(7)
        assertEquals(3L, q.available())
        assertEquals(7.0 / 16_000.0, q.headTimeSec(), 0.000001)
        // 剩下的应是原第二段的后 3 个 8
        assertArrayEquals(shortArrayOf(8, 8, 8), q.take(3))
    }

    @Test fun resetClearsBufferAndUsesNewAnchor() {
        val q = PcmQueue(20.0)
        q.append(ShortArray(32_000), 20.0)
        q.take(16_000)
        q.reset(120.0)
        assertEquals(0L, q.available())
        assertEquals(120.0, q.headTimeSec(), 0.0001)

        // 重置后第一段重新允许用解码器真实起点校准
        q.append(ShortArray(1600), 119.2)
        assertEquals(119.2, q.headTimeSec(), 0.0001)
    }

    @Test fun emptySamplesAreIgnored() {
        val q = PcmQueue(5.0)
        q.append(ShortArray(0), 1.0)
        assertEquals(0L, q.available())
        assertEquals(5.0, q.headTimeSec(), 0.0001)
        q.append(ShortArray(10), 5.0)
        assertEquals(5.0, q.headTimeSec(), 0.0001)
    }
}
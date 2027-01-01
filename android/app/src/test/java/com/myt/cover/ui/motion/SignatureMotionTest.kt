package com.myt.cover.ui.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SignatureMotionTest {
    @Test
    fun nextEpisodeFollowsQueueWrapAround() {
        assertEquals("b", Signature.nextEpisodeId(listOf("a", "b", "c"), "a"))
        assertEquals("c", Signature.nextEpisodeId(listOf("a", "b", "c"), "b"))
        assertNull(Signature.nextEpisodeId(listOf("a", "b", "c"), "c"))
        assertNull(Signature.nextEpisodeId(listOf("a"), "a"))
        assertNull(Signature.nextEpisodeId(listOf("a", "b"), "x"))
        assertNull(Signature.nextEpisodeId(emptyList(), "a"))
        assertNull(Signature.nextEpisodeId(listOf("a", "b"), null))
    }

    @Test
    fun neighborFramePeeksEnoughToReadAsAFullDisc() {
        val done = Signature.neighborFrame(1f, +1)
        assertEquals(0f, done.extraDp, 0.001f)
        assertEquals(0.94f, done.scale, 0.001f)
        assertEquals(1f, done.alpha, 0.001f)
        // 推进起点退到屏外，方向随左右镜像
        val start = Signature.neighborFrame(0f, +1)
        assertEquals(Signature.NEIGHBOR_TRAVEL_DP, start.extraDp, 0.001f)
        assertEquals(-Signature.NEIGHBOR_TRAVEL_DP, Signature.neighborFrame(0f, -1).extraDp, 0.001f)
        // 克制：邻标始终小于主标、始终半透明；同时露出宽度要够看出是一枚圆标（≥ 30dp），不再只是一弯月牙
        assertTrue(done.scale < 1f)
        assertTrue(Signature.NEIGHBOR_ALPHA in 0.6f..0.9f)
        assertEquals(Signature.NEIGHBOR_PEEK_DP, 34f, 0.001f)
        assertTrue(Signature.NEIGHBOR_PEEK_DP >= 30f)
    }

    @Test
    fun swapOffsetsStayWithinEighteenDp() {
        assertEquals(Signature.SWAP_DISTANCE_DP, Signature.swapOffsetDp(0f, incoming = true), 0.001f)
        assertEquals(0f, Signature.swapOffsetDp(1f, incoming = true), 0.001f)
        assertEquals(0f, Signature.swapOffsetDp(0f, incoming = false), 0.001f)
        assertEquals(-Signature.SWAP_DISTANCE_DP, Signature.swapOffsetDp(1f, incoming = false), 0.001f)
        assertTrue(Signature.SWAP_DISTANCE_DP <= 18f)
        assertTrue(Signature.NEXT_PEEK_DP <= 8f)
    }

    @Test
    fun transcriptBreathBookmarkAndProjectionStayRestrained() {
        // 句带换气：只沿换句方向推 6dp，不跨句不位移
        assertEquals(Signature.LINE_SHIFT_DP, Signature.lineBreathStart(3, 4), 0.001f)
        assertEquals(-Signature.LINE_SHIFT_DP, Signature.lineBreathStart(4, 3), 0.001f)
        assertEquals(0f, Signature.lineBreathStart(4, 4), 0.001f)
        assertTrue(Signature.LINE_SHIFT_DP <= 6f)

        // 书签落页：从上方 14dp 落到 0，渐显并轻微放大，数值有界
        val start = Signature.bookmarkDrop(0f)
        val end = Signature.bookmarkDrop(1f)
        assertEquals(-Signature.BOOKMARK_DROP_DP, start.offsetDp, 0.001f)
        assertEquals(0f, end.offsetDp, 0.001f)
        assertEquals(0f, start.alpha, 0.001f)
        assertEquals(1f, end.alpha, 0.001f)
        assertTrue(start.scale < end.scale && end.scale == 1f)
        assertTrue(Signature.BOOKMARK_DROP_DP <= 14f)

        // 时间投影：落在最后一个起点不晚于目标秒的句；空稿 -1，早于首句归 0
        val starts = listOf(0.0, 4.0, 9.5, 15.0)
        assertEquals(0, Signature.projectedLineIndex(starts, 0.0))
        assertEquals(0, Signature.projectedLineIndex(starts, 3.99))
        assertEquals(1, Signature.projectedLineIndex(starts, 4.0))
        assertEquals(2, Signature.projectedLineIndex(starts, 12.0))
        assertEquals(3, Signature.projectedLineIndex(starts, 999.0))
        assertEquals(0, Signature.projectedLineIndex(starts, -5.0))
        assertEquals(-1, Signature.projectedLineIndex(emptyList(), 5.0))
    }
}
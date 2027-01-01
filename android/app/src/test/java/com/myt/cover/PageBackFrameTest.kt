package com.myt.cover

import com.myt.cover.ui.pageBackFrame
import org.junit.Assert.assertEquals
import org.junit.Test

class PageBackFrameTest {
    @Test
    fun mapsProgressToOutgoingAndIncomingFrames() {
        val w = 1080f
        val start = pageBackFrame(0f, w)
        assertEquals(0f, start.outgoingTx, 0.001f)
        assertEquals(1f, start.outgoingAlpha, 0.001f)
        assertEquals(-w * 0.04f, start.incomingTx, 0.001f)
        assertEquals(0.85f, start.incomingAlpha, 0.001f)

        val mid = pageBackFrame(0.5f, w)
        assertEquals(w * 0.05f, mid.outgoingTx, 0.001f)
        assertEquals(1f - 0.175f, mid.outgoingAlpha, 0.001f)
        assertEquals(-w * 0.02f, mid.incomingTx, 0.001f)
        assertEquals(0.925f, mid.incomingAlpha, 0.001f)

        val end = pageBackFrame(1f, w)
        assertEquals(w * 0.10f, end.outgoingTx, 0.001f)
        assertEquals(0.65f, end.outgoingAlpha, 0.001f)
        assertEquals(0f, end.incomingTx, 0.001f)
        assertEquals(1f, end.incomingAlpha, 0.001f)
    }

    @Test
    fun clampsOutOfRangeProgress() {
        val over = pageBackFrame(3f, 1000f)
        assertEquals(100f, over.outgoingTx, 0.001f)
        assertEquals(0.65f, over.outgoingAlpha, 0.001f)
        val under = pageBackFrame(-1f, 1000f)
        assertEquals(0f, under.outgoingTx, 0.001f)
        assertEquals(1f, under.outgoingAlpha, 0.001f)
    }
}
package com.myt.cover.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetDragTest {
    @Test
    fun progressIsZeroForZeroOrNegativeHeight() {
        assertEquals(0f, sheetDragProgress(100f, 0f), 0.0001f)
        assertEquals(0f, sheetDragProgress(100f, -1f), 0.0001f)
    }

    @Test
    fun progressScalesBy45PercentOfHeight() {
        // 面板高 1000px：拖 450px 达到满进度 1。
        assertEquals(0.5f, sheetDragProgress(225f, 1000f), 0.001f)
        assertEquals(1f, sheetDragProgress(450f, 1000f), 0.001f)
        // 超过上限不溢出。
        assertEquals(1f, sheetDragProgress(2000f, 1000f), 0.001f)
        // 向上欠拖（负位移）归零。
        assertEquals(0f, sheetDragProgress(-50f, 1000f), 0.001f)
    }

    @Test
    fun dismissRequiresMoreThan28PercentProgress() {
        // 1000px 高：阈值进度 0.28 → 拖拽 0.28*450 = 126px。
        assertFalse(sheetDragShouldDismiss(dragPx = 126f, panelHeightPx = 1000f, velocityY = 0f, velocityThresholdPx = 1000f))
        assertTrue(sheetDragShouldDismiss(dragPx = 130f, panelHeightPx = 1000f, velocityY = 0f, velocityThresholdPx = 1000f))
    }

    @Test
    fun fastDownwardFlingDismissesEvenWithSmallDrag() {
        assertTrue(sheetDragShouldDismiss(dragPx = 10f, panelHeightPx = 1000f, velocityY = 1200f, velocityThresholdPx = 1000f))
    }

    @Test
    fun upwardFlingNeverDismisses() {
        assertFalse(sheetDragShouldDismiss(dragPx = 10f, panelHeightPx = 1000f, velocityY = -3000f, velocityThresholdPx = 1000f))
    }
}
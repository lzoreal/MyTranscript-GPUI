package com.myt.cover.ui.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatterMotionTest {
    @Test fun dragAndSettleClampToRange() {
        assertEquals(0f, Matter.focusAfterDrag(0, -500f, 50f, 10), 0.0001f)
        assertEquals(9f, Matter.focusAfterDrag(0, 500f, 50f, 10), 0.0001f)
        assertEquals(2.4f, Matter.focusAfterDrag(1, 70f, 50f, 10), 0.0001f)
        assertEquals(0f, Matter.focusAfterDrag(3, 100f, 50f, 1), 0.0001f)

        assertEquals(2, Matter.settleIndex(2.4f, 10))
        assertEquals(3, Matter.settleIndex(2.6f, 10))
        assertEquals(0, Matter.settleIndex(-4f, 10))
        assertEquals(9, Matter.settleIndex(99f, 10))
        assertEquals(0, Matter.settleIndex(5f, 1))
    }

    @Test fun visibleWindowClampsAtBothEnds() {
        assertEquals(0..3, Matter.visibleWindow(0, 10, 3))
        assertEquals(6..9, Matter.visibleWindow(9, 10, 3))
        assertEquals(4..10, Matter.visibleWindow(7, 20, 3))
        assertEquals(IntRange.EMPTY, Matter.visibleWindow(0, 0, 3))
    }

    @Test fun cameraDistanceMatchesFieldOfView() {
        // 400dp 高的视口，视场角 52°：D = 200 / tan(26°) ≈ 410.1dp
        assertEquals(410.1f, Matter.cameraDistance(400f), 0.5f)
        assertTrue("视口越高相机越远", Matter.cameraDistance(800f) > Matter.cameraDistance(400f))
    }

    @Test fun reelFrameIsRestrained() {
        val center = reelFrame(0f)
        assertEquals(0f, center.offsetX, 0.001f)
        assertEquals(1f, center.scale, 0.001f)
        assertEquals(0f, center.rotationY, 0.001f)
        assertEquals(1f, center.alpha, 0.001f)

        // 右邻：156dp 跨度按 1-e^-1.35 压缩 ≈ 115.6dp；只缩小 13.8%、侧转 14°、淡化 10%
        val right = reelFrame(1f)
        assertEquals(115.6f, right.offsetX, 0.2f)
        assertEquals(0.862f, right.scale, 0.002f)
        assertEquals(Matter.REEL_TILT_PER_LEVEL_DEG, right.rotationY, 0.01f)
        assertEquals(0.90f, right.alpha, 0.001f)
        // 左侧镜像
        val left = reelFrame(-1f)
        assertEquals(-right.offsetX, left.offsetX, 0.001f)
        assertEquals(-right.rotationY, left.rotationY, 0.001f)

        // 越远越靠里、越小、越淡，但幅度都有上限/下限（不做夸张的 3D 扇面）
        val far = reelFrame(3f)
        assertTrue("远处偏移更靠边", far.offsetX > right.offsetX && far.offsetX < Matter.REEL_SPAN_DP)
        assertTrue("远处更小", far.scale < right.scale)
        assertEquals(Matter.REEL_TILT_DEG, far.rotationY, 0.01f)
        assertEquals(Matter.REEL_ALPHA_FLOOR, reelFrame(8f).alpha, 0.001f)
        assertTrue("侧转上限不超过 20°", Matter.REEL_TILT_DEG <= 20f)
        assertTrue("邻盘透明度不低于 0.55", right.alpha >= 0.55f)
    }

    @Test fun tuckFrameIsSubtleAndGrowsFromAnchor() {
        val start = Matter.tuckFrame(0f, anchorY = 1800f, sheetBottom = 2400f)
        assertEquals(0.97f, start.scaleX, 0.001f)
        assertEquals(0.95f, start.scaleY, 0.001f)
        assertEquals(-48f, start.translationY, 0.001f) // 抬升封顶 48dp，不做整块从小长到大
        assertEquals(0f, start.alpha, 0.001f)

        val mid = Matter.tuckFrame(0.5f, anchorY = 1800f, sheetBottom = 2400f)
        assertEquals(0.985f, mid.scaleX, 0.001f)
        assertEquals(0.975f, mid.scaleY, 0.001f)
        assertEquals(-24f, mid.translationY, 0.001f)
        assertEquals(1f, mid.alpha, 0.001f) // 前 30% 就淡入到位

        val end = Matter.tuckFrame(1f, anchorY = 1800f, sheetBottom = 2400f)
        assertEquals(1f, end.scaleX, 0.001f)
        assertEquals(1f, end.scaleY, 0.001f)
        assertEquals(0f, end.translationY, 0.001f)
        assertEquals(1f, end.alpha, 0.001f)
    }
}
package com.myt.cover.ui.motion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MatterMotionTest {
    @Test fun focusFrameIsIdentity() {
        val f = Matter.coinFrame(0f)
        assertEquals(0f, f.offsetY, 0.0001f)
        assertEquals(1f, f.scale, 0.0001f)
        assertEquals(0f, f.tiltX, 0.0001f)
        assertEquals(0f, f.blurDp, 0.0001f)
        assertEquals(1f, f.alpha, 0.0001f)
        assertEquals(0f, f.zIndex, 0.0001f)
    }

    @Test fun stackIsSymmetricAroundFocus() {
        val above = Matter.coinFrame(-2f)
        val below = Matter.coinFrame(2f)
        assertEquals(-below.offsetY, above.offsetY, 0.0001f)
        assertEquals(-below.tiltX, above.tiltX, 0.0001f)
        assertEquals(below.scale, above.scale, 0.0001f)
        assertEquals(below.blurDp, above.blurDp, 0.0001f)
        assertEquals(below.alpha, above.alpha, 0.0001f)
    }

    @Test fun deeperLayersShrinkBlurAndFadeMonotonically() {
        var lastScale = Float.MAX_VALUE
        var lastBlur = -1f
        var lastAlpha = Float.MAX_VALUE
        for (d in 1..8) {
            val f = Matter.coinFrame(d.toFloat())
            assertTrue("scale 应随深度递减", f.scale < lastScale)
            assertTrue("blur 应随深度递增或封顶", f.blurDp >= lastBlur)
            assertTrue("alpha 应随深度递减（到下限后不再变）", f.alpha <= lastAlpha && f.alpha >= Matter.MIN_ALPHA)
            assertTrue("zIndex 应随深度递减", f.zIndex < 0f)
            lastScale = f.scale
            lastBlur = f.blurDp
            lastAlpha = f.alpha
        }
    }

    @Test fun blurTiltAlphaAndShadowAreCapped() {
        val far = Matter.coinFrame(20f)
        assertEquals(Matter.MAX_BLUR_DP, far.blurDp, 0.0001f)
        assertEquals(Matter.MAX_TILT_DEG, far.tiltX, 0.0001f)
        assertEquals(Matter.MIN_ALPHA, far.alpha, 0.0001f)
        assertEquals(8f + 2f * 6f, far.shadowDp, 0.0001f)
    }

    @Test fun followStaggerGrowsThenStopsAtMax() {
        assertEquals(0, Matter.followDelayMs(0))
        assertEquals(36, Matter.followDelayMs(3))
        assertEquals(Matter.FOLLOW_MAX * Matter.FOLLOW_STEP_MS, Matter.followDelayMs(Matter.FOLLOW_MAX + 5))
        assertTrue(Matter.followDampingRatio(1) < Matter.followDampingRatio(0))
        assertEquals(0.71f * 0.94f * 0.94f, Matter.followDampingRatio(2), 0.0001f)
        assertTrue("阻尼下限兜底", Matter.followDampingRatio(80) >= 0.30f)
    }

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
        // 400dp 高的视口，视场角 78°：D = 200 / tan(39°) ≈ 246.9dp
        assertEquals(246.9f, Matter.cameraDistance(400f), 0.5f)
        assertTrue("视口越高相机越远", Matter.cameraDistance(800f) > Matter.cameraDistance(400f))
    }
}
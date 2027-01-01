package com.myt.cover.theme.expressive

import com.myt.cover.ui.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 连续任务动效循环守卫：活动波与骨架波必须持续变化、有错峰，且周期足够肉眼可见。 */
class ExpressiveMotionLoopTest {
    @Test
    fun loadingDotsCycleThroughVisibleAlphaRange() {
        assertEquals(0.26f, exLoadingDotAlpha(0f), 0.0001f)
        assertEquals(1f, exLoadingDotAlpha(1f), 0.0001f)
        // 越界输入钳制到合法透明度区间。
        assertEquals(0.26f, exLoadingDotAlpha(-1f), 0.0001f)
        assertEquals(1f, exLoadingDotAlpha(2f), 0.0001f)
        // 一个循环内相邻采样必须持续变化，不能「动一下就停」。
        val samples = listOf(0f, 0.25f, 0.5f, 0.75f).map(::exLoadingDotAlpha)
        assertEquals(4, samples.distinct().size)
        assertTrue("单点透明度跨度 ≥ 0.5", samples.max() - samples.min() >= 0.5f)
    }

    @Test
    fun loadingDotsLoopIsStaggeredAndContinuouslyRepeating() {
        assertTrue("一个来回循环 ≥ 1s，肉眼可辨", Motion.DOT_LOOP * 2 >= 1000)
        assertTrue("三点错峰步进 > 0", Motion.BREATH_STEP > 0)
        assertTrue("错峰不超过半程", Motion.BREATH_STEP * 2 < Motion.DOT_LOOP)
    }

    @Test
    fun skeletonWaveFlowsDownTheLines() {
        val line = (0..40).map { step -> exSkeletonLineAlpha(step / 40f, 0) }
        assertTrue("单行波幅范围 0.50..0.82", line.min() >= 0.50f && line.max() <= 0.82f)
        assertTrue("单行波幅 ≥ 0.3", line.max() - line.min() >= 0.3f)
        // 相邻两行在同一时刻处于不同明暗；下一行相位落后 0.16 周期。
        assertNotEquals(exSkeletonLineAlpha(0.24f, 0), exSkeletonLineAlpha(0.24f, 1), 0.02f)
        assertEquals(exSkeletonLineAlpha(0f, 1), exSkeletonLineAlpha(0.16f, 0), 0.01f)
        // 半周期一循环：至少 600ms，保证一个循环跨多帧。
        assertTrue(Motion.AMBIENT_LOOP / 2 >= 600)
    }
}
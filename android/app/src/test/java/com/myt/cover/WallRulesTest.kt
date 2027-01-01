package com.myt.cover

import com.myt.cover.data.WallRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WallRulesTest {
    @Test
    fun nearestColsSnapsToPrototypeLensSteps() {
        assertEquals(8, WallRules.nearestCols(8f))
        assertEquals(8, WallRules.nearestCols(7.4f))
        assertEquals(6, WallRules.nearestCols(6.4f))
        assertEquals(5, WallRules.nearestCols(4.9f))
        assertEquals(4, WallRules.nearestCols(4.2f))
        assertEquals(3, WallRules.nearestCols(2.8f))
        assertEquals(2, WallRules.nearestCols(1f))
        assertEquals(8, WallRules.nearestCols(99f))
    }

    @Test
    fun cellAndPitchMatchPrototypeBlockGeometry() {
        // 390 宽、3pt 缝：4 栏基准格 (390-9)/4=95.25；缩到 6 栏格 63.5；放到 2 栏格 190.5
        assertEquals(95.25f, WallRules.cellPx(390f, 3f, 4), 0.001f)
        assertEquals(63.5f, WallRules.cellPx(390f, 3f, 6), 0.001f)
        assertEquals(190.5f, WallRules.cellPx(390f, 3f, 2), 0.001f)
        assertEquals(98.25f, WallRules.pitchPx(390f, 3f, 4), 0.001f)
        assertEquals(4, WallRules.BLOCK_COLS)
    }

    @Test
    fun densityThresholdsMatchPrototype74And118() {
        assertEquals(WallRules.Density.Tiny, WallRules.densityForCell(48f))
        assertEquals(WallRules.Density.Tiny, WallRules.densityForCell(74f))
        assertEquals(WallRules.Density.Mid, WallRules.densityForCell(74.1f))
        assertEquals(WallRules.Density.Mid, WallRules.densityForCell(95f))
        assertEquals(WallRules.Density.Mid, WallRules.densityForCell(117.9f))
        assertEquals(WallRules.Density.Big, WallRules.densityForCell(118f))
        assertEquals(WallRules.Density.Big, WallRules.densityForCell(191f))
    }

    @Test
    fun anchoredOffsetKeepsSameWallCellUnderAnchor() {
        val anchor = 300f
        val oldPitch = 100f
        val offset = 40f
        val contentBefore = (anchor + offset) / oldPitch
        val newPitch = 125f
        val moved = WallRules.anchoredOffset(offset, oldPitch, newPitch, anchor)
        assertEquals(contentBefore, (anchor + moved) / newPitch, 0.0001f)
        assertEquals(offset, WallRules.anchoredOffset(offset, 0f, newPitch, anchor), 0.0001f)
    }

    @Test
    fun radioContentIndexIsInBoundsAndCoversPool() {
        val pool = 14
        val seen = HashSet<Int>()
        for (k in 0 until pool) {
            val idx = WallRules.radioContentIndex(pool, 0, 0, k, 4)
            assertTrue(idx in 0 until pool)
            seen.add(idx)
        }
        assertEquals(pool, seen.size)
        assertEquals(0, WallRules.radioContentIndex(0, -3, 2, 1, 4))
        for (r in -3..5) {
            for (b in -2..3) {
                val idx = WallRules.radioContentIndex(pool, r, b, 2, 4)
                assertTrue(idx in 0 until pool)
            }
        }
        // 大目录首屏按顺序铺排：首个台在首行，第 2 个台不会散到几百行之后。
        val bigPool = 974
        assertEquals(0, WallRules.radioContentIndex(bigPool, 0, 0, 0, 4))
        assertEquals(1, WallRules.radioContentIndex(bigPool, 0, 0, 1, 4))
        assertEquals(4, WallRules.radioContentIndex(bigPool, 1, 0, 0, 3))
    }

    @Test
    fun flingThresholdUsesVelocityMagnitude() {
        assertTrue(WallRules.shouldFling(600f, 0f, 400f))
        assertTrue(WallRules.shouldFling(300f, 300f, 400f))
        assertTrue(!WallRules.shouldFling(200f, 200f, 400f))
        assertTrue(!WallRules.shouldFling(0f, 0f, 400f))
        assertTrue(!WallRules.shouldFling(399f, 0f, 400f))
    }

    @Test
    fun zoomSettleScaleAndPopDirection() {
        // 缩小（6 栏 → 4 栏方向：newPitch 更大，新格更大）：从旧比例 <1 起步，需要轻弹而非露边缩放。
        val zoomIn = WallRules.zoomSettleStartScale(63.5f + 3f, 95.25f + 3f)
        assertTrue(zoomIn < 1f)
        assertTrue(WallRules.zoomSettleNeedsPop(zoomIn))
        // 放大（4 栏 → 6 栏）：s0>1，放大绘制再收敛到 1，不露背景边。
        val zoomOut = WallRules.zoomSettleStartScale(98.25f, 66.5f)
        assertEquals(98.25f / 66.5f, zoomOut, 0.0001f)
        assertTrue(zoomOut > 1f)
        assertTrue(!WallRules.zoomSettleNeedsPop(zoomOut))
        // 同档位与非法输入不触发落位。
        assertEquals(1f, WallRules.zoomSettleStartScale(98.25f, 98.25f), 0.0001f)
        assertEquals(1f, WallRules.zoomSettleStartScale(0f, 98.25f), 0.0001f)
        assertEquals(1f, WallRules.zoomSettleStartScale(98.25f, -1f), 0.0001f)
        assertTrue(!WallRules.zoomSettleNeedsPop(1f))
    }

    @Test
    fun offsetFlingVelocityIsOppositeToFingerVelocity() {
        // 墙面绘制为 translation = base - offset：手指右滑（vx>0）→ offset 应减小，内容才会继续向右；
        // 手指上滑（vy<0）→ offset 应增大，内容才会继续向上。取反后惯性才跟手。
        assertEquals(-800f, WallRules.offsetFlingVelocity(800f), 0f)
        assertEquals(800f, WallRules.offsetFlingVelocity(-800f), 0f)
        assertEquals(0f, WallRules.offsetFlingVelocity(0f), 0f)
    }

    @Test
    fun radioUniformIndexFillsDenseFourColumnRowsInOrder() {
        // 电台墙密排：每行恒 4 个 1 格瓦片，按行优先顺序铺排，负坐标同样落回池内。
        assertEquals(0, WallRules.radioUniformIndex(0, 2, 1, 3))
        assertEquals(0, WallRules.radioUniformIndex(14, 0, 0, 0))
        assertEquals(3, WallRules.radioUniformIndex(14, 0, 0, 3))
        assertEquals(4, WallRules.radioUniformIndex(14, 1, 0, 0))
        assertEquals(5, WallRules.radioUniformIndex(14, 1, 0, 1))
        assertEquals(4, WallRules.radioUniformIndex(14, 0, 1, 0))
        assertEquals(2, WallRules.radioUniformIndex(974, 0, 0, 2))
        for (r in -3..5) {
            for (b in -2..3) {
                for (k in 0..3) {
                    val idx = WallRules.radioUniformIndex(51, r, b, k)
                    assertTrue(idx in 0 until 51)
                }
            }
        }
    }
}

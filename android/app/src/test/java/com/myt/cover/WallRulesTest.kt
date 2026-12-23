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

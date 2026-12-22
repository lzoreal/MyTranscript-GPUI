package com.myt.cover.feature.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class RefreshRateControllerTest {
    private val modes = listOf(
        RefreshRateController.Mode(1, 1220, 2712, 60f),
        RefreshRateController.Mode(2, 1220, 2712, 90f),
        RefreshRateController.Mode(3, 1220, 2712, 120f),
        RefreshRateController.Mode(4, 1080, 2400, 144f),
        RefreshRateController.Mode(5, 1080, 2400, 120f),
    )

    @Test
    fun keepsCurrentResolutionAndPicks120hz() {
        val best = RefreshRateController.chooseBestMode(modes, 1220, 2712)
        assertEquals(3, best?.modeId)
        assertEquals(120f, best?.refreshRate)
    }

    @Test
    fun capsAbove120WhenNo120ModeAtSameResolution() {
        val only144 = listOf(RefreshRateController.Mode(9, 1220, 2712, 144f))
        assertEquals(9, RefreshRateController.chooseBestMode(only144, 1220, 2712)?.modeId)
    }

    @Test
    fun fallsBackToAnyResolutionWhenCurrentMissing() {
        val best = RefreshRateController.chooseBestMode(modes, 800, 600)
        // 当前分辨率找不到时，从全部模式里选最高不超过 120Hz 的档。
        assertEquals(120f, best?.refreshRate)
        assert(best?.modeId == 3 || best?.modeId == 5)
    }

    @Test
    fun lowPowerCapSelects60hzMode() {
        val low = RefreshRateController.chooseBestMode(modes, 1220, 2712, RefreshRateController.LOW_TARGET_HZ)
        assertEquals(1, low?.modeId)
        assertEquals(60f, low?.refreshRate)
    }

    @Test
    fun lowPowerCapWithout60hzPicksLowestAvailable() {
        val pool = listOf(
            RefreshRateController.Mode(7, 1220, 2712, 120f),
            RefreshRateController.Mode(8, 1220, 2712, 90f),
        )
        val low = RefreshRateController.chooseBestMode(pool, 1220, 2712, RefreshRateController.LOW_TARGET_HZ)
        assertEquals(8, low?.modeId)
        assertEquals(90f, low?.refreshRate)
    }

    @Test
    fun emptyModesReturnsNull() {
        assertEquals(null, RefreshRateController.chooseBestMode(emptyList(), 1220, 2712))
    }
}
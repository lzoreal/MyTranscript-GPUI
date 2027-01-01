package com.myt.cover

import com.myt.cover.reader.ReaderStyle
import org.junit.Assert.assertEquals
import org.junit.Test

class ReaderStyleTest {

    @Test
    fun defaultMetricsKeepCurrentLineLargerAndChineseSmaller() {
        val m = ReaderStyle.metrics(20f, 1.45f)
        assertEquals(20f, m.normalEnSp, 0.01f)
        assertEquals(24f, m.currentEnSp, 0.01f)
        assertEquals(14f, m.normalZhSp, 0.01f)
        assertEquals(16f, m.currentZhSp, 0.01f)
        assertEquals(29f, m.normalEnLineHeightSp, 0.01f)
        assertEquals(34.8f, m.currentEnLineHeightSp, 0.01f)
        assertEquals(20.3f, m.normalZhLineHeightSp, 0.01f)
        assertEquals(23.2f, m.currentZhLineHeightSp, 0.01f)
    }

    @Test
    fun metricsClampOutOfRangeInputs() {
        val large = ReaderStyle.metrics(100f, 99f)
        val max = ReaderStyle.metrics(ReaderStyle.MAX_FONT_SP, ReaderStyle.MAX_LEAD)
        assertEquals(max.normalEnSp, large.normalEnSp, 0.01f)
        assertEquals(max.currentEnLineHeightSp, large.currentEnLineHeightSp, 0.01f)

        val tiny = ReaderStyle.metrics(1f, 0.1f)
        val min = ReaderStyle.metrics(ReaderStyle.MIN_FONT_SP, ReaderStyle.MIN_LEAD)
        assertEquals(min.normalEnSp, tiny.normalEnSp, 0.01f)
        assertEquals(min.normalEnLineHeightSp, tiny.normalEnLineHeightSp, 0.01f)
        // 小字号下中文也不低于 12pt 可读下限
        assertEquals(12f, tiny.normalZhSp, 0.01f)
    }

    @Test
    fun snapFontAndLeadRoundToFineSliderSteps() {
        assertEquals(20.5f, ReaderStyle.snapFont(20.3f), 1e-6f)
        assertEquals(16f, ReaderStyle.snapFont(1f), 1e-6f)
        assertEquals(28f, ReaderStyle.snapFont(99f), 1e-6f)
        assertEquals(1.55f, ReaderStyle.snapLead(1.53f), 1e-6f)
        assertEquals(1.3f, ReaderStyle.snapLead(0.1f), 1e-6f)
        assertEquals(1.65f, ReaderStyle.snapLead(9f), 1e-6f)
    }

    @Test
    fun labelsMatchPresetOptions() {
        assertEquals("标准", ReaderStyle.fontLabel(20f))
        assertEquals("大", ReaderStyle.fontLabel(24f))
        assertEquals("特大", ReaderStyle.fontLabel(99f))
        assertEquals("标准", ReaderStyle.leadLabel(1.45f))
        assertEquals("紧凑", ReaderStyle.leadLabel(1.0f))
        assertEquals("宽松", ReaderStyle.leadLabel(9.0f))
    }

    @Test
    fun distantLinesBlurInPrototypeSteps() {
        assertEquals(0f, ReaderStyle.distantBlurDp(-2), 0.001f)
        assertEquals(0f, ReaderStyle.distantBlurDp(0), 0.001f)
        assertEquals(0f, ReaderStyle.distantBlurDp(1), 0.001f)
        assertEquals(0.5f, ReaderStyle.distantBlurDp(2), 0.001f)
        assertEquals(1.1f, ReaderStyle.distantBlurDp(3), 0.001f)
        assertEquals(1.8f, ReaderStyle.distantBlurDp(4), 0.001f)
        assertEquals(1.8f, ReaderStyle.distantBlurDp(9), 0.001f)
    }
}

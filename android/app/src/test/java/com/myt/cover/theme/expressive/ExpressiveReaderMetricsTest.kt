package com.myt.cover.theme.expressive

import com.myt.cover.reader.ReaderStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 字幕样式（字号 / 行距）派生排版尺寸的纯规则验收。 */
class ExpressiveReaderMetricsTest {
    @Test
    fun baseline_matches_existing_transcript_hierarchy() {
        val m = exReaderMetrics(17f, 1.5f)
        assertEquals(23f, m.currentEnSp, 0.05f)
        assertEquals(14.5f, m.normalEnSp, 0.05f)
        assertEquals(28f, m.focusEnSp, 0.05f)
        assertEquals(29f, m.currentEnLineSp, 0.05f)
        assertEquals(20f, m.normalEnLineSp, 0.05f)
        assertEquals(34f, m.focusEnLineSp, 0.05f)
        assertEquals(16.5f, m.currentZhSp, 0.05f)
        assertEquals(13f, m.normalZhSp, 0.05f)
        assertEquals(20f, m.zhCurrentEnSp, 0.05f)
        assertEquals(13f, m.zhNormalEnSp, 0.05f)
    }

    @Test
    fun larger_font_scales_every_transcript_and_video_size() {
        val small = exReaderMetrics(16f, 1.5f)
        val large = exReaderMetrics(28f, 1.5f)
        assertTrue(large.currentEnSp > small.currentEnSp)
        assertTrue(large.normalEnSp > small.normalEnSp)
        assertTrue(large.focusEnSp > small.focusEnSp)
        assertTrue(large.zhCurrentEnSp > small.zhCurrentEnSp)
        assertTrue(large.currentZhSp > small.currentZhSp)
        assertTrue(large.normalZhSp > small.normalZhSp)
        assertTrue(large.scale > small.scale)
        // 字号变大时行高也要跟着变，否则大字会叠在一起。
        assertTrue(large.currentEnLineSp > small.currentEnLineSp * 1.4f)
    }

    @Test
    fun larger_lead_keeps_font_size_but_opens_line_height() {
        val tight = exReaderMetrics(20f, 1.3f)
        val loose = exReaderMetrics(20f, 1.65f)
        assertEquals(tight.currentEnSp, loose.currentEnSp, 0.001f)
        assertEquals(tight.normalZhSp, loose.normalZhSp, 0.001f)
        assertTrue(loose.currentEnLineSp > tight.currentEnLineSp)
        assertTrue(loose.normalEnLineSp > tight.normalEnLineSp)
        assertTrue(loose.focusEnLineSp > tight.focusEnLineSp)
        assertTrue(loose.currentZhLineSp > tight.currentZhLineSp)
        assertTrue(loose.leadScale > tight.leadScale)
    }

    @Test
    fun metrics_clamp_out_of_range_preferences() {
        val low = exReaderMetrics(1f, 0.1f)
        val min = exReaderMetrics(ReaderStyle.MIN_FONT_SP, ReaderStyle.MIN_LEAD)
        val high = exReaderMetrics(99f, 9f)
        val max = exReaderMetrics(ReaderStyle.MAX_FONT_SP, ReaderStyle.MAX_LEAD)
        assertEquals(min.currentEnSp, low.currentEnSp, 0.001f)
        assertEquals(min.currentEnLineSp, low.currentEnLineSp, 0.001f)
        assertEquals(max.currentEnSp, high.currentEnSp, 0.001f)
        assertEquals(max.currentEnLineSp, high.currentEnLineSp, 0.001f)
    }

    @Test
    fun paragraph_gap_is_independent_from_font_and_lead() {
        val base = exReaderMetrics(20f, 1.5f, 18f)
        val wideGap = exReaderMetrics(20f, 1.5f, 32f)
        val tightLead = exReaderMetrics(20f, 1.3f, 18f)
        assertEquals(18f, base.paragraphGapDp, 0.001f)
        assertEquals(32f, wideGap.paragraphGapDp, 0.001f)
        // 段间距只改句/段间留白，不改字号与行内行高。
        assertEquals(base.currentEnSp, wideGap.currentEnSp, 0.001f)
        assertEquals(base.currentEnLineSp, wideGap.currentEnLineSp, 0.001f)
        assertTrue(tightLead.leadScale < base.leadScale)
        assertTrue(tightLead.currentEnLineSp < base.currentEnLineSp)
        assertEquals(18f, tightLead.paragraphGapDp, 0.001f)
    }

    @Test
    fun paragraph_gap_clamps_and_snaps() {
        assertEquals(ReaderStyle.MIN_PARA_DP, exReaderMetrics(17f, 1.5f, 0f).paragraphGapDp, 0.001f)
        assertEquals(ReaderStyle.MAX_PARA_DP, exReaderMetrics(17f, 1.5f, 999f).paragraphGapDp, 0.001f)
        assertEquals(22f, ReaderStyle.snapPara(21.6f), 0.001f)
        assertEquals(18f, ReaderStyle.snapPara(18.2f), 0.001f)
        assertEquals("18 dp", ReaderStyle.paraLabel(18.2f))
    }
}
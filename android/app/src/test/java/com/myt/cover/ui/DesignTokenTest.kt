package com.myt.cover.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 设计 token 不变量：字号下限、层级顺序、文字对比度与动效时长上界。 */
class DesignTokenTest {

    @Test
    fun typeScaleStaysOnTwelveSpGridOrAbove() {
        assertEquals(12.sp, TypeScale.Meta)
        assertEquals(13.sp, TypeScale.Caption)
        assertEquals(14.sp, TypeScale.Label)
        assertEquals(15.sp, TypeScale.Body)
        assertEquals(16.sp, TypeScale.Subtitle)
        assertEquals(18.sp, TypeScale.SectionTitle)
        assertEquals(20.sp, TypeScale.Title)
        assertEquals(24.sp, TypeScale.Headline)
        assertEquals(28.sp, TypeScale.DisplaySmall)
        assertEquals(32.sp, TypeScale.DisplaySize)
        assertEquals(40.sp, TypeScale.Stat)
        assertEquals(48.sp, TypeScale.Metric)
        val sizes = listOf(
            TypeScale.Meta, TypeScale.Caption, TypeScale.Label, TypeScale.Body,
            TypeScale.Subtitle, TypeScale.SectionTitle, TypeScale.Title, TypeScale.Headline,
            TypeScale.DisplaySmall, TypeScale.DisplaySize, TypeScale.Stat, TypeScale.Metric,
        )
        assertTrue("字阶必须全部 ≥ 12sp", sizes.all { it.value >= 12f })
        assertTrue("字阶必须严格递增", sizes.zipWithNext().all { (a, b) -> a.value < b.value })
        assertEquals("旧别名必须保持兼容", TypeScale.Body, TypeScale.BodySize)
        assertEquals(TypeScale.Caption, TypeScale.CaptionSize)
    }

    @Test
    fun radiusScaleStaysMonotonic() {
        val radii = listOf(
            Radius.Tiny, Radius.Chip, Radius.Tile, Radius.Control,
            Radius.Card, Radius.Sheet, Radius.Pill,
        )
        assertTrue("圆角档位必须严格递增", radii.zipWithNext().all { (a, b) -> a.value < b.value })
        assertEquals(20f, Radius.Card.value, 0.001f)
        assertEquals(24f, Radius.Sheet.value, 0.001f)
    }

    @Test
    fun secondaryAndTertiaryTextKeepReadableAlphaOverDarkScrim() {
        // Color 的 alpha 以 8bit 存储，允许量化误差。
        assertEquals(0.80f, Tokens.T2.alpha, 0.005f)
        assertEquals(0.72f, Tokens.T3.alpha, 0.005f)
        assertEquals(0.28f, Tokens.T4.alpha, 0.005f)
        // T3 叠在页面最深底 ScrimBackdrop 上仍应 ≥ 4.5:1（WCAG AA 正文）。
        val bg = Tokens.ScrimBackdrop
        val fg = composite(Tokens.T3, bg)
        val ratio = (fg.luminance() + 0.05f) / (bg.luminance() + 0.05f)
        assertTrue("T3 over ScrimBackdrop contrast=$ratio", ratio >= 4.5f)
        // T2 叠在 10:1 染色底上同样 ≥ 4.5:1。
        val tinted = Color(0xFF3A2410)
        assertTrue((composite(Tokens.T2, tinted).luminance() + 0.05f) / (tinted.luminance() + 0.05f) >= 4.5f)
    }

    @Test
    fun motionTokensStayWithinPerceptualBudget() {
        assertTrue(Motion.FAST in 90..140)
        assertTrue(Motion.BASE in 180..260)
        assertTrue(Motion.SLOW in 260..360)
        assertTrue("整页换页不得超过 220ms", Motion.PAGE <= 220)
        assertTrue("错峰总时长不得超过 80ms", Motion.STEP * Motion.MAX_STAGGER <= 80)
        assertTrue(Motion.FAST < Motion.BASE && Motion.BASE < Motion.SLOW)
    }

    private fun composite(fg: Color, bg: Color): Color {
        val a = fg.alpha
        return Color(
            red = fg.red * a + bg.red * (1f - a),
            green = fg.green * a + bg.green * (1f - a),
            blue = fg.blue * a + bg.blue * (1f - a),
            alpha = 1f,
        )
    }
}

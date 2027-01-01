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
        assertTrue(Motion.PRESS in 110..160)
        assertTrue(Motion.FAST in 120..170)
        assertTrue(Motion.EXIT in 150..200)
        assertTrue(Motion.CONTROL in 170..220)
        assertTrue(Motion.BASE in 230..300)
        assertTrue(Motion.SLOW in 320..420)
        assertTrue("整屏染色换色不拖沓", Motion.TINT in 360..480)
        assertTrue("进度平滑不作为转场使用", Motion.SEEK in 400..560)
        assertTrue("退场必须快于进场", Motion.EXIT < Motion.BASE)
        assertTrue("页面级进场沿用 BASE，不得另起时长", Motion.PAGE == Motion.BASE)
        assertTrue("整页换页不得超过 300ms", Motion.PAGE <= 300)
        assertTrue("错峰总时长不得超过 80ms", Motion.STEP * Motion.MAX_STAGGER <= 80)
        assertTrue(Motion.FAST < Motion.BASE && Motion.BASE < Motion.SLOW)
    }

    @Test
    fun scrimTokensStayDarkAndReadable() {
        // 文字承载面必须足够深：墨色画布、面板、浮层、墙顶遮罩的不透明度/亮度守住下限。
        assertTrue("墨色画布底部必须是不透明深底", Tokens.ScrimBackdrop.alpha >= 0.99f)
        assertTrue("墨色画布顶部应接近深灰蓝", Tokens.InkTop.luminance() < 0.02f)
        assertTrue("浮层面板需足够不透明以承托正文", Tokens.OverlayPanel.alpha >= 0.75f)
        assertTrue("墙顶纱需压住封面高光", Tokens.WallScrimTop.alpha >= 0.9f)
        // 搜索分组标题在墨色画布上的对比度 ≥ 4.5:1。
        val bg = Tokens.InkMid
        val ratio = (Tokens.SectionLabel.luminance() + 0.05f) / (bg.luminance() + 0.05f)
        assertTrue("SectionLabel over InkMid contrast=$ratio", ratio >= 4.5f)
        // 实时识别错误色在浮层底上 ≥ 4.5:1。
        val panel = composite(Tokens.OverlayPanel, Tokens.ScrimBackdrop)
        val errFg = composite(Tokens.DangerSoft, panel)
        val errRatio = (errFg.luminance() + 0.05f) / (panel.luminance() + 0.05f)
        assertTrue("DangerSoft over OverlayPanel contrast=$errRatio", errRatio >= 4.5f)
    }

    /** Porter-Duff source-over：前景叠在背景上，保留结果 alpha，可链式叠加半透明层。 */
    private fun composite(fg: Color, bg: Color): Color {
        val aF = fg.alpha
        val aB = bg.alpha
        val outA = aF + aB * (1f - aF)
        if (outA <= 0f) return Color.Transparent
        fun channel(f: Float, b: Float) = (f * aF + b * aB * (1f - aF)) / outA
        return Color(
            red = channel(fg.red, bg.red),
            green = channel(fg.green, bg.green),
            blue = channel(fg.blue, bg.blue),
            alpha = outA,
        )
    }
}

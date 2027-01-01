package com.myt.cover

import com.myt.cover.data.CoverTint
import com.myt.cover.data.TintPair
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class CoverTintTest {

    private fun argb(r: Int, g: Int, b: Int): Int = (0xFF shl 24) or (r shl 16) or (g shl 8) or b

    private fun solid(r: Int, g: Int, b: Int, w: Int = 24, h: Int = 24): IntArray =
        IntArray(w * h) { argb(r, g, b) }

    @Test
    fun vividRedCoverProducesDeepRedPairWithReadableContrast() {
        val pixels = solid(214, 42, 48)
        val pair = CoverTint.extract(pixels, 24, 24)
        assertNotNull(pair)
        pair!!
        val top = pair.c1.toInt()
        val topLch = CoverTint.oklchFromArgb(top)
        // 主色相保持在红色附近，而不是发灰或被拉去别的色系
        assertTrue("hue=${topLch.h}", topLch.h < 35f || topLch.h > 330f)
        // 顶色仍有颜色（彩度不低于下限），且足够深保证白字可读
        assertTrue("chroma=${topLch.c}", topLch.c >= 0.055f)
        assertTrue("contrast=${CoverTint.contrastWithWhite(pair.c1)}", CoverTint.contrastWithWhite(pair.c1) >= 4.5)
        // 底部比顶部更深
        assertTrue(CoverTint.relativeLuminance(pair.c2) < CoverTint.relativeLuminance(pair.c1))
        // 同输入重复取色结果稳定
        assertEquals(pair, CoverTint.extract(pixels, 24, 24))
    }

    @Test
    fun coolBlueCoverKeepsBlueHueAndDeepensBottom() {
        val pixels = solid(36, 104, 188)
        val pair = CoverTint.extract(pixels, 24, 24)!!
        val topLch = CoverTint.oklchFromArgb(pair.c1.toInt())
        assertTrue("hue=${topLch.h}", topLch.h in 210f..285f)
        assertTrue(CoverTint.contrastWithWhite(pair.c1) >= 4.5)
        val deepLch = CoverTint.oklchFromArgb(pair.c2.toInt())
        assertTrue(deepLch.l < topLch.l)
        assertTrue(deepLch.c > 0.03f)
    }

    @Test
    fun brightNeonCoverIsDarkenedUntilWhiteTextIsReadable() {
        val pixels = solid(250, 232, 60)
        val pair = CoverTint.extract(pixels, 24, 24)!!
        // 高亮黄色若按原亮度当背景会看不清白字，必须被守门压暗
        assertTrue(CoverTint.contrastWithWhite(pair.c1) >= 4.5)
        assertTrue(CoverTint.relativeLuminance(pair.c1) <= 0.19)
    }

    @Test
    fun mixedCoverUsesDominantAccentAndSecondaryHueShift() {
        // 70% 紫色 + 30% 青绿色：主色取紫，底部略向副色偏移
        val pixels = IntArray(100) { i -> if (i < 70) argb(112, 58, 168) else argb(32, 156, 138) }
        val pair = CoverTint.extract(pixels, 10, 10)!!
        val topLch = CoverTint.oklchFromArgb(pair.c1.toInt())
        val deepLch = CoverTint.oklchFromArgb(pair.c2.toInt())
        assertTrue("hue=${topLch.h}", topLch.h in 285f..335f)
        val delta = ((deepLch.h - topLch.h + 540f) % 360f) - 180f
        assertTrue("delta=$delta", delta < -2f || delta > 2f)
        assertTrue(CoverTint.contrastWithWhite(pair.c1) >= 4.5)
    }

    @Test
    fun grayscaleOrEmptyCoverReturnsNullAndFallsBack() {
        val grey = solid(128, 128, 128)
        assertNull(CoverTint.extract(grey, 24, 24))
        assertNull(CoverTint.extract(IntArray(0), 0, 0))
        val fallback = TintPair(0xFF1E3E59, 0xFF0B1F2E)
        assertEquals(fallback, CoverTint.extractOrFallback(grey, 24, 24, fallback))
    }

    @Test
    fun sampledPairsMatchCoverTintDepthBandAndReadableContrast() {
        val covers = listOf(solid(214, 42, 48), solid(36, 104, 188), solid(250, 232, 60))
        covers.forEach { pixels ->
            val pair = CoverTint.extract(pixels, 24, 24)!!
            val top = CoverTint.oklchFromArgb(pair.c1.toInt())
            val deep = CoverTint.oklchFromArgb(pair.c2.toInt())
            assertTrue("topL=${top.l}", top.l in 0.33f..0.42f)
            assertTrue("topC=${top.c}", top.c in 0.05f..0.125f)
            assertTrue("contrast=${CoverTint.contrastWithWhite(pair.c1)}", CoverTint.contrastWithWhite(pair.c1) >= 8.0)
            assertTrue("deepL=${deep.l}", deep.l in 0.19f..0.27f)
            assertTrue("deepC=${deep.c}", deep.c >= 0.03f)
            assertTrue("deep should stay in the same hue family", abs(hueDelta(top.h, deep.h)) <= 12f)
        }
    }

    @Test
    fun largeCalmFieldBeatsSmallNeonAccent() {
        // 82% 蓝灰底 + 18% 高饱和红：大面积主色应赢，不能被小色块霓虹带偏成红。
        val pixels = IntArray(60 * 60) { i -> if (i < 60 * 60 * 0.82) argb(60, 90, 140) else argb(255, 30, 30) }
        val pair = CoverTint.extract(pixels, 60, 60)!!
        val top = CoverTint.oklchFromArgb(pair.c1.toInt())
        assertTrue("hue=${top.h}", top.h in 220f..300f)
        assertTrue(CoverTint.contrastWithWhite(pair.c1) >= 8.0)
    }

    @Test
    fun ensureReadableKeepsCuratedTintAndOnlyDarkensLowContrastSeed() {
        val curated = TintPair(0xFF58340F, 0xFF2C1905)
        assertEquals(curated, CoverTint.ensureReadable(curated))
        val brightRed = TintPair(0xFFB61E20, 0xFF55090A)
        val fixed = CoverTint.ensureReadable(brightRed)
        assertTrue(
            "contrast=${CoverTint.contrastWithWhite(fixed.c1)}",
            CoverTint.contrastWithWhite(fixed.c1) >= CoverTint.TEXT_MIN_CONTRAST,
        )
        assertEquals(10.0, CoverTint.TEXT_MIN_CONTRAST, 0.0)
        assertEquals(brightRed.c2, fixed.c2)
        val top = CoverTint.oklchFromArgb(fixed.c1.toInt())
        assertTrue("hue=${top.h}", top.h in 15f..40f)
    }

    @Test
    fun textSurfaceGateKeepsCuratedAndDarkensBrightTintToTen() {
        // 原型内置 0xFF58340F 本身 10.98:1，保持原样。
        val curated = TintPair(0xFF58340F, 0xFF2C1905)
        assertEquals(curated, CoverTint.ensureReadable(curated))
        // 8–10:1 之间的染色面（白字可读但叠玻璃后不足）也会被压到文字面档。
        listOf(0xFF345A7F, 0xFF2F6B4F, 0xFF6B4A1F).forEach { argb ->
            val pair = CoverTint.ensureReadable(TintPair(argb, 0xFF0C1116))
            val contrast = CoverTint.contrastWithWhite(pair.c1)
            assertTrue("argb=${Integer.toHexString(argb.toInt())} contrast=$contrast",
                contrast >= CoverTint.TEXT_MIN_CONTRAST)
            assertEquals(0xFF0C1116L, pair.c2)
        }
    }

    private fun hueDelta(a: Float, b: Float): Float = ((b - a + 540f) % 360f) - 180f
}
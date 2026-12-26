package com.myt.cover.theme.expressive

import com.myt.cover.feature.ui.GlassQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** exGlass 强度插值纯函数：核对 0 / 50 / 100、暗亮两套与档位/开关边界。 */
class ExpressiveGlassTest {
    @Test
    fun dark_high_at_100_matches_existing_full_strength() {
        val l = resolveExGlassLayers(dark = true, effective = GlassQuality.HIGH, enabled = true, strength = 100)
        assertTrue(l.active)
        assertEquals(0.22f, l.topAlpha, 1e-4f)
        assertEquals(0.60f, l.edgeStartAlpha, 1e-4f)
        assertEquals(0.42f, l.edgeAlpha, 1e-4f)
        assertEquals(0.20f, l.fillAlpha, 1e-4f)
        assertEquals(0.06f, l.bottomWashAlpha, 1e-4f)
        assertEquals(0.46f, l.bevelAlpha, 1e-4f)
    }

    @Test
    fun strength_scales_every_glass_layer_linearly() {
        val full = resolveExGlassLayers(dark = true, effective = GlassQuality.HIGH, enabled = true, strength = 100)
        val half = resolveExGlassLayers(dark = true, effective = GlassQuality.HIGH, enabled = true, strength = 50)
        assertTrue(half.active)
        assertEquals(full.topAlpha * 0.5f, half.topAlpha, 1e-4f)
        assertEquals(full.edgeStartAlpha * 0.5f, half.edgeStartAlpha, 1e-4f)
        assertEquals(full.edgeAlpha * 0.5f, half.edgeAlpha, 1e-4f)
        assertEquals(full.fillAlpha * 0.5f, half.fillAlpha, 1e-4f)
        assertEquals(full.bottomWashAlpha * 0.5f, half.bottomWashAlpha, 1e-4f)
        assertEquals(full.bevelAlpha * 0.5f, half.bevelAlpha, 1e-4f)
    }

    @Test
    fun light_high_full_strength_keeps_bright_palette_alphas() {
        val l = resolveExGlassLayers(dark = false, effective = GlassQuality.HIGH, enabled = true, strength = 100)
        assertTrue(l.active)
        assertEquals(0.62f, l.topAlpha, 1e-4f)
        assertEquals(0.42f, l.fillAlpha, 1e-4f)
        assertEquals(0.20f, l.bottomWashAlpha, 1e-4f)
        assertEquals(0.46f, l.bevelAlpha, 1e-4f)
    }

    @Test
    fun standard_tier_uses_softer_glass_layers_and_scales_with_strength() {
        val dark = resolveExGlassLayers(dark = true, effective = GlassQuality.STANDARD, enabled = true, strength = 100)
        assertEquals(0.15f, dark.topAlpha, 1e-4f)
        assertEquals(0.26f, dark.edgeAlpha, 1e-4f)
        assertEquals(0.13f, dark.fillAlpha, 1e-4f)
        assertEquals(0.30f, dark.bevelAlpha, 1e-4f)
        val light = resolveExGlassLayers(dark = false, effective = GlassQuality.STANDARD, enabled = true, strength = 100)
        assertEquals(0.46f, light.topAlpha, 1e-4f)
        assertEquals(0.30f, light.fillAlpha, 1e-4f)
    }

    @Test
    fun zero_strength_or_disabled_or_quality_off_is_inactive_solid_fallback() {
        assertFalse(resolveExGlassLayers(true, GlassQuality.HIGH, true, 0).active)
        assertFalse(resolveExGlassLayers(true, GlassQuality.HIGH, false, 100).active)
        assertFalse(resolveExGlassLayers(true, GlassQuality.OFF, true, 100).active)
        assertFalse(resolveExGlassLayers(true, GlassQuality.STANDARD, true, -10).active)
    }

    @Test
    fun settings_search_indexes_glass_strength_and_transparency_keywords() {
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "玻璃强度"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "强度"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "通透"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "透明"))
    }

    @Test
    fun snap_glass_strength_rounds_to_5_and_clamps() {
        assertEquals(100, ExpressiveMapping.snapGlassStrength(999))
        assertEquals(0, ExpressiveMapping.snapGlassStrength(-5))
        assertEquals(50, ExpressiveMapping.snapGlassStrength(52))
        assertEquals(55, ExpressiveMapping.snapGlassStrength(53))
        assertEquals(35, ExpressiveMapping.snapGlassStrength(35f))
    }

    @Test
    fun backdrop_glass_look_maps_clear_to_tinted_and_is_inactive_at_zero() {
        val full = resolveExGlassLook(dark = true, enabled = true, effective = GlassQuality.HIGH, strength = 100)
        assertTrue(full.active)
        assertEquals(1f, full.tint, 1e-4f)
        assertEquals(0f, full.clearing, 1e-4f)
        assertEquals(1f, full.frosting, 1e-4f)
        assertEquals(4f, full.blurFactor, 1e-4f)

        val mid = resolveExGlassLook(dark = true, enabled = true, effective = GlassQuality.HIGH, strength = 50)
        assertTrue(mid.active)
        assertEquals(0f, mid.clearing, 1e-4f)
        assertEquals(0f, mid.frosting, 1e-4f)
        assertEquals(1f, mid.blurFactor, 1e-4f)

        val clear = resolveExGlassLook(dark = true, enabled = true, effective = GlassQuality.HIGH, strength = 25)
        assertTrue(clear.active)
        assertEquals(0.5f, clear.clearing, 1e-4f)
        assertEquals(0f, clear.frosting, 1e-4f)
        assertEquals(0.625f, clear.blurFactor, 1e-4f)

        assertFalse(resolveExGlassLook(true, true, GlassQuality.HIGH, 0).active)
        assertFalse(resolveExGlassLook(true, false, GlassQuality.HIGH, 100).active)
        assertFalse(resolveExGlassLook(true, true, GlassQuality.OFF, 100).active)

        // 实际模糊半径随强度增长但封顶 18dp，避免部分 GPU 在高半径下退化。
        assertEquals(12f, exGlassBlurDp(mid), 1e-4f)
        assertTrue(exGlassBlurDp(full) <= 18f + 1e-4f)
        assertEquals(18f, exGlassBlurDp(full), 1e-4f)
        assertTrue(exGlassBlurDp(full) > exGlassBlurDp(resolveExGlassLook(true, true, GlassQuality.HIGH, 55)))
    }

    @Test
    fun apple_style_forces_monochrome_dark_chrome_for_podcast_radio_and_transcript() {
        assertTrue(isApplePodcastStyle(ExPlayerStyle.AppleMusic))
        assertFalse(isApplePodcastStyle(ExPlayerStyle.Expressive))
        assertFalse(isApplePodcastStyle(ExPlayerStyle.Classic))
        val colored = ExpressiveChrome(
            palette = ExpressivePalettes.from(0xFF1E3E59, 0xFF0B1F2E, dark = true),
            glass = true,
            glassStrength = 80,
        )
        val apple = applePodcastChrome(colored)
        assertTrue(apple.palette.dark)
        assertEquals(androidx.compose.ui.graphics.Color.White, apple.palette.primary)
        assertFalse(apple.glass)
        // 三处共用同一份 Apple 黑白 chrome：主色为白、正文接近白、无彩色表面。
        assertEquals(1f, apple.palette.primary.red, 1e-4f)
        assertEquals(1f, apple.palette.primary.green, 1e-4f)
        assertEquals(1f, apple.palette.primary.blue, 1e-4f)
        assertTrue(apple.palette.onSurface.red > 0.9f)
        assertTrue("Apple 黑白套正文应近中性灰", kotlin.math.abs(apple.palette.onSurface.red - apple.palette.onSurface.green) < 0.02f)
        assertTrue("Apple 黑白套正文应近中性灰", kotlin.math.abs(apple.palette.onSurface.green - apple.palette.onSurface.blue) < 0.02f)
    }
}
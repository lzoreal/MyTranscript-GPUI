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
    fun backdrop_glass_look_scales_every_layer_linearly_with_strength() {
        val full = resolveExGlassLook(dark = true, enabled = true, effective = GlassQuality.HIGH, strength = 100)
        assertTrue(full.active)
        assertEquals(1f, full.strength, 1e-4f)
        assertEquals(1.5f, full.blurFactor, 1e-4f)
        assertEquals(18f, full.blurDp, 1e-4f)
        assertEquals(0.72f, full.veilAlpha, 1e-4f)
        assertEquals(0.16f, full.frostAlpha, 1e-4f)
        assertEquals(0.58f, full.highlightAlpha, 1e-4f)
        assertEquals(0.20f, full.innerShadowAlpha, 1e-4f)
        assertEquals(1f, full.lensScale, 1e-4f)

        val mid = resolveExGlassLook(dark = true, enabled = true, effective = GlassQuality.HIGH, strength = 50)
        assertTrue(mid.active)
        assertEquals(0.5f, mid.strength, 1e-4f)
        assertEquals(11f, mid.blurDp, 1e-4f)
        assertEquals(0.41f, mid.veilAlpha, 1e-4f)
        assertEquals(0.08f, mid.frostAlpha, 1e-4f)
        assertEquals(0.377f, mid.highlightAlpha, 1e-4f)
        assertEquals(0.13f, mid.innerShadowAlpha, 1e-4f)
        assertEquals(0.70f, mid.lensScale, 1e-4f)

        val lightFull = resolveExGlassLook(dark = false, enabled = true, effective = GlassQuality.HIGH, strength = 100)
        assertEquals(0.94f, lightFull.veilAlpha, 1e-4f)
        assertEquals(0f, lightFull.frostAlpha, 1e-4f)
        assertEquals(0.82f, lightFull.highlightAlpha, 1e-4f)
        assertEquals(0.10f, lightFull.innerShadowAlpha, 1e-4f)

        assertFalse(resolveExGlassLook(true, true, GlassQuality.HIGH, 0).active)
        assertFalse(resolveExGlassLook(true, false, GlassQuality.HIGH, 100).active)
        assertFalse(resolveExGlassLook(true, true, GlassQuality.OFF, 100).active)

        // 同一暗/亮主题下，滑块进度越小材质越薄：模糊、铺纱、高光、内阴影、折射全部单调递增。
        val quarter = resolveExGlassLook(dark = false, enabled = true, effective = GlassQuality.HIGH, strength = 25)
        assertTrue(exGlassBlurDp(full) > exGlassBlurDp(mid))
        assertTrue(exGlassBlurDp(mid) > exGlassBlurDp(quarter))
        assertEquals(18f, exGlassBlurDp(full), 1e-4f)
        assertEquals(7.5f, exGlassBlurDp(quarter), 1e-4f)
        assertTrue(lightFull.veilAlpha > quarter.veilAlpha)
        assertTrue(full.highlightAlpha > mid.highlightAlpha)
        assertTrue(full.innerShadowAlpha > mid.innerShadowAlpha)
        assertTrue(full.lensScale > mid.lensScale)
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
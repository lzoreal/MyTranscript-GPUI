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
}
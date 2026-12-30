package com.myt.cover.theme.expressive

import com.myt.cover.feature.ui.GlassQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** exGlass 玻璃层纯函数：核对清透 / 标准 / 着色、暗亮两套与档位/开关边界。 */
class ExpressiveGlassTest {
    @Test
    fun dark_tinted_at_100_keeps_full_glass_layers() {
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
    fun clear_thins_glass_layers_to_three_quarters_but_stays_active() {
        val full = resolveExGlassLayers(dark = true, effective = GlassQuality.HIGH, enabled = true, strength = 100)
        val standard = resolveExGlassLayers(dark = true, effective = GlassQuality.HIGH, enabled = true, strength = 50)
        // 中点（标准外观）与着色端之间不改变 AGSL 层厚度，只由模糊/铺纱曲线区分。
        assertEquals(full.topAlpha, standard.topAlpha, 1e-4f)
        val clear = resolveExGlassLayers(dark = true, effective = GlassQuality.HIGH, enabled = true, strength = 0)
        assertTrue(clear.active)
        assertEquals(full.topAlpha * 0.75f, clear.topAlpha, 1e-4f)
        assertEquals(full.edgeStartAlpha * 0.75f, clear.edgeStartAlpha, 1e-4f)
        assertEquals(full.edgeAlpha * 0.75f, clear.edgeAlpha, 1e-4f)
        assertEquals(full.fillAlpha * 0.75f, clear.fillAlpha, 1e-4f)
        assertEquals(full.bottomWashAlpha * 0.75f, clear.bottomWashAlpha, 1e-4f)
        assertEquals(full.bevelAlpha * 0.75f, clear.bevelAlpha, 1e-4f)
    }

    @Test
    fun light_tinted_keeps_bright_palette_alphas() {
        val l = resolveExGlassLayers(dark = false, effective = GlassQuality.HIGH, enabled = true, strength = 100)
        assertTrue(l.active)
        assertEquals(0.62f, l.topAlpha, 1e-4f)
        assertEquals(0.42f, l.fillAlpha, 1e-4f)
        assertEquals(0.20f, l.bottomWashAlpha, 1e-4f)
        assertEquals(0.46f, l.bevelAlpha, 1e-4f)
    }

    @Test
    fun standard_tier_uses_softer_glass_layers_and_clear_still_thins_them() {
        val dark = resolveExGlassLayers(dark = true, effective = GlassQuality.STANDARD, enabled = true, strength = 50)
        assertEquals(0.15f, dark.topAlpha, 1e-4f)
        assertEquals(0.26f, dark.edgeAlpha, 1e-4f)
        assertEquals(0.13f, dark.fillAlpha, 1e-4f)
        assertEquals(0.30f, dark.bevelAlpha, 1e-4f)
        val light = resolveExGlassLayers(dark = false, effective = GlassQuality.STANDARD, enabled = true, strength = 100)
        assertEquals(0.46f, light.topAlpha, 1e-4f)
        assertEquals(0.30f, light.fillAlpha, 1e-4f)
        val clear = resolveExGlassLayers(dark = true, effective = GlassQuality.STANDARD, enabled = true, strength = 0)
        assertTrue(clear.active)
        assertEquals(0.15f * 0.75f, clear.topAlpha, 1e-4f)
    }

    @Test
    fun disabled_or_quality_off_is_inactive_but_clear_strength_stays_active() {
        assertTrue(resolveExGlassLayers(true, GlassQuality.HIGH, true, 0).active)
        assertTrue(resolveExGlassLayers(true, GlassQuality.STANDARD, true, -10).active)
        assertFalse(resolveExGlassLayers(true, GlassQuality.HIGH, false, 100).active)
        assertFalse(resolveExGlassLayers(true, GlassQuality.OFF, true, 100).active)
    }

    @Test
    fun settings_search_indexes_glass_look_and_transparency_keywords() {
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "液态玻璃"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "液态玻璃外观"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "外观"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "清透"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "着色"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "通透"))
        assertTrue(ExpressiveMapping.settingsCardMatches(ExSettingsCard.Appearance, "透明"))
    }

    @Test
    fun snap_glass_tint_snaps_to_default_center_else_rounds_to_5_and_clamps() {
        assertEquals(100, ExpressiveMapping.snapGlassStrength(999))
        assertEquals(0, ExpressiveMapping.snapGlassStrength(-5))
        // 中点 ±5% 吸附带：52 归默认 50，而不是进位到 55。
        assertEquals(50, ExpressiveMapping.snapGlassStrength(52))
        assertEquals(50, ExpressiveMapping.snapGlassStrength(47))
        assertEquals(50, ExpressiveMapping.snapGlassStrength(53))
        assertEquals(55, ExpressiveMapping.snapGlassStrength(56))
        assertEquals(45, ExpressiveMapping.snapGlassStrength(45))
        assertEquals(35, ExpressiveMapping.snapGlassStrength(35f))
    }

    @Test
    fun backdrop_glass_look_follows_clear_standard_tinted_curve() {
        val tintedDark = resolveExGlassLook(dark = true, enabled = true, effective = GlassQuality.HIGH, strength = 100)
        assertTrue(tintedDark.active)
        assertEquals(1f, tintedDark.tint, 1e-4f)
        assertEquals(0f, tintedDark.clearing, 1e-4f)
        assertEquals(1f, tintedDark.frosting, 1e-4f)
        assertEquals(4f, tintedDark.blurFactor, 1e-4f)
        assertEquals(32f, tintedDark.blurDp, 1e-4f)
        // 暗色着色：黑色铺纱退场、改叠 0.3 的 #666 乳灰磨砂。
        assertEquals(0f, tintedDark.veilAlpha, 1e-4f)
        assertEquals(0.30f, tintedDark.frostAlpha, 1e-4f)
        assertEquals(0.58f, tintedDark.highlightAlpha, 1e-4f)
        assertEquals(0.20f, tintedDark.innerShadowAlpha, 1e-4f)
        assertEquals(1f, tintedDark.lensScale, 1e-4f)

        val standardDark = resolveExGlassLook(dark = true, enabled = true, effective = GlassQuality.HIGH, strength = 50)
        assertTrue(standardDark.active)
        assertEquals(0f, standardDark.clearing, 1e-4f)
        assertEquals(0f, standardDark.frosting, 1e-4f)
        assertEquals(1f, standardDark.blurFactor, 1e-4f)
        assertEquals(8f, standardDark.blurDp, 1e-4f)
        assertEquals(0.41f, standardDark.veilAlpha, 1e-4f)
        assertEquals(0f, standardDark.frostAlpha, 1e-4f)
        assertEquals(0.58f, standardDark.highlightAlpha, 1e-4f)
        assertEquals(0.20f, standardDark.innerShadowAlpha, 1e-4f)

        val clearDark = resolveExGlassLook(dark = true, enabled = true, effective = GlassQuality.HIGH, strength = 0)
        assertTrue(clearDark.active)
        assertEquals(1f, clearDark.clearing, 1e-4f)
        assertEquals(0.25f, clearDark.blurFactor, 1e-4f)
        assertEquals(2f, clearDark.blurDp, 1e-4f)
        assertEquals(0.41f * 0.3f, clearDark.veilAlpha, 1e-4f)
        assertEquals(0f, clearDark.frostAlpha, 1e-4f)
        assertEquals(0.58f * 0.65f, clearDark.highlightAlpha, 1e-4f)
        assertEquals(0.20f * 0.65f, clearDark.innerShadowAlpha, 1e-4f)

        val tintedLight = resolveExGlassLook(dark = false, enabled = true, effective = GlassQuality.HIGH, strength = 100)
        assertEquals(0.85f, tintedLight.veilAlpha, 1e-4f)
        assertEquals(0f, tintedLight.frostAlpha, 1e-4f)
        assertEquals(0.82f, tintedLight.highlightAlpha, 1e-4f)
        assertEquals(0.10f, tintedLight.innerShadowAlpha, 1e-4f)

        val standardLight = resolveExGlassLook(dark = false, enabled = true, effective = GlassQuality.HIGH, strength = 50)
        assertEquals(0.51f, standardLight.veilAlpha, 1e-4f)
        val clearLight = resolveExGlassLook(dark = false, enabled = true, effective = GlassQuality.HIGH, strength = 0)
        assertEquals(0.51f * 0.3f, clearLight.veilAlpha, 1e-4f)
        assertEquals(0.82f * 0.65f, clearLight.highlightAlpha, 1e-4f)
        assertEquals(0.10f * 0.65f, clearLight.innerShadowAlpha, 1e-4f)

        assertFalse(resolveExGlassLook(true, false, GlassQuality.HIGH, 100).active)
        assertFalse(resolveExGlassLook(true, true, GlassQuality.OFF, 100).active)

        // 模糊半径随位置单调递增（清透 2dp → 标准 8dp → 着色 32dp，卡片路径封顶 18dp）。
        assertTrue(exGlassBlurDp(tintedDark) > exGlassBlurDp(standardDark))
        assertTrue(exGlassBlurDp(standardDark) > exGlassBlurDp(clearDark))
        assertEquals(18f, exGlassBlurDp(tintedDark), 1e-4f)
        assertEquals(8f, exGlassBlurDp(standardDark), 1e-4f)
        assertEquals(2f, exGlassBlurDp(clearDark), 1e-4f)
        // 浅色：从清透到着色铺纱单调变厚。
        assertTrue(tintedLight.veilAlpha > standardLight.veilAlpha)
        assertTrue(standardLight.veilAlpha > clearLight.veilAlpha)
        assertTrue(standardDark.highlightAlpha > clearDark.highlightAlpha)
        assertTrue(standardDark.innerShadowAlpha > clearDark.innerShadowAlpha)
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
package com.myt.cover.theme.expressive

import androidx.compose.ui.graphics.Color
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class ExpressiveA11yTest {
    private fun lin(v: Float): Float =
        if (v <= 0.04045f) v / 12.92f else ((v + 0.055f) / 1.055f).pow(2.4f)

    private fun luminance(c: Color): Float =
        0.2126f * lin(c.red) + 0.7152f * lin(c.green) + 0.0722f * lin(c.blue)

    private fun contrast(a: Color, b: Color): Float {
        val x = luminance(a)
        val y = luminance(b)
        return (maxOf(x, y) + 0.05f) / (minOf(x, y) + 0.05f)
    }

    @Test
    fun defaultOffReturnsSamePalette() {
        val base = ExpressivePalettes.from(0L, 0L, dark = false, dynamic = false)
        assertSame(base, ExpressiveA11y.apply(base, highContrast = false, eink = false))
    }

    @Test
    fun highContrastRaisesContrastOnLowContrastPalette() {
        for (dark in listOf(false, true)) {
            val base = ExpressivePalettes.from(0L, 0L, dark = dark, dynamic = false)
            val low = base.copy(
                onSurface = base.surface,
                onSurfaceVariant = base.surface,
                onSurfaceFaint = base.surface,
                primary = base.surface,
                onPrimary = base.surface,
                primaryContainer = base.surface,
                onPrimaryContainer = base.surface,
                glassEdge = base.surface,
            )
            val fixed = ExpressiveA11y.apply(low, highContrast = true, eink = false)
            assertTrue("dark=$dark onSurface ${contrast(fixed.onSurface, fixed.surface)}", contrast(fixed.onSurface, fixed.surface) >= 7f)
            assertTrue(contrast(fixed.onSurfaceVariant, fixed.surface) >= 4.5f)
            assertTrue(contrast(fixed.onSurfaceFaint, fixed.surface) >= 4.5f)
            assertTrue(contrast(fixed.primary, fixed.surface) >= 4.5f)
            assertTrue(contrast(fixed.onPrimary, fixed.primary) >= 4.5f)
            assertTrue(contrast(fixed.primaryContainer, fixed.surface) >= 4.5f)
            assertTrue(contrast(fixed.onPrimaryContainer, fixed.primaryContainer) >= 4.5f)
            assertTrue(contrast(fixed.glassEdge, fixed.surface) >= 1.8f)
            assertTrue(contrast(fixed.surfaceLow, fixed.surface) >= 1.5f)
            assertTrue(contrast(fixed.surfaceHigh, fixed.surface) >= 1.5f)
        }
    }

    @Test
    fun einkGrayscalesPaletteAndKeepsContrast() {
        val base = ExpressivePalettes.from(0L, 0L, dark = true, dynamic = true)
        val mono = ExpressiveA11y.apply(base, highContrast = false, eink = true)
        for (c in listOf(
            mono.surface,
            mono.surfaceLow,
            mono.surfaceHigh,
            mono.surfaceTop,
            mono.onSurface,
            mono.onSurfaceVariant,
            mono.primary,
            mono.onPrimary,
            mono.primaryContainer,
            mono.onPrimaryContainer,
            mono.secondaryContainer,
            mono.onSecondaryContainer,
            mono.glowA,
            mono.glowB,
            mono.glassFill,
            mono.glassEdge,
            mono.cardFill,
            mono.scrim,
            mono.sheet,
        )) {
            assertEquals(c.red, c.green, 1e-6f)
            assertEquals(c.green, c.blue, 1e-6f)
        }
        assertTrue(contrast(mono.onSurface, mono.surface) >= 7f)
        assertTrue(contrast(mono.onSurfaceVariant, mono.surface) >= 4.5f)
        assertTrue(contrast(mono.primary, mono.surface) >= 4.5f)
        assertTrue(contrast(mono.glassEdge, mono.surface) >= 1.8f)
    }
}

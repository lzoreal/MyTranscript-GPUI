package com.myt.cover.feature.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GlassQualityTest {
    @Test fun fromKeyFallsBackToAuto() {
        assertEquals(GlassQuality.HIGH, GlassQuality.fromKey("high"))
        assertEquals(GlassQuality.STANDARD, GlassQuality.fromKey("standard"))
        assertEquals(GlassQuality.OFF, GlassQuality.fromKey("off"))
        assertEquals(GlassQuality.AUTO, GlassQuality.fromKey("auto"))
        assertEquals(GlassQuality.AUTO, GlassQuality.fromKey("unknown"))
        assertEquals(GlassQuality.AUTO, GlassQuality.fromKey(null))
    }

    @Test fun autoResolvesBySdkLevel() {
        assertEquals(GlassQuality.HIGH, resolveGlassQuality(GlassQuality.AUTO, 35))
        assertEquals(GlassQuality.STANDARD, resolveGlassQuality(GlassQuality.AUTO, 31))
        assertEquals(GlassQuality.OFF, resolveGlassQuality(GlassQuality.AUTO, 30))
    }

    @Test fun explicitHighDegradesBySdkLevel() {
        assertEquals(GlassQuality.HIGH, resolveGlassQuality(GlassQuality.HIGH, 33))
        assertEquals(GlassQuality.STANDARD, resolveGlassQuality(GlassQuality.HIGH, 31))
        assertEquals(GlassQuality.OFF, resolveGlassQuality(GlassQuality.HIGH, 30))
    }

    @Test fun standardAndOffRespectSdkFloor() {
        assertEquals(GlassQuality.STANDARD, resolveGlassQuality(GlassQuality.STANDARD, 35))
        assertEquals(GlassQuality.STANDARD, resolveGlassQuality(GlassQuality.STANDARD, 31))
        assertEquals(GlassQuality.OFF, resolveGlassQuality(GlassQuality.STANDARD, 30))
        assertEquals(GlassQuality.OFF, resolveGlassQuality(GlassQuality.OFF, 35))
    }
}
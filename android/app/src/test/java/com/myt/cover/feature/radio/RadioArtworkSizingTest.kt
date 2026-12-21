package com.myt.cover.feature.radio

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioArtworkSizingTest {

    @Test fun sampleSizeDownscalesLargeCoversToMaxEdge() {
        assertEquals(16, RadioArtworkSizing.sampleSize(3000, 3000))
        assertEquals(8, RadioArtworkSizing.sampleSize(2000, 1000))
        assertEquals(2, RadioArtworkSizing.sampleSize(512, 256))
        assertEquals(1, RadioArtworkSizing.sampleSize(256, 256))
        assertEquals(1, RadioArtworkSizing.sampleSize(200, 100))
    }

    @Test fun sampleSizeHandlesInvalidBoundsSafely() {
        assertEquals(1, RadioArtworkSizing.sampleSize(0, 0))
        assertEquals(1, RadioArtworkSizing.sampleSize(-1, 500))
        assertEquals(1, RadioArtworkSizing.sampleSize(500, 500, 0))
    }

    @Test fun bitmapBytesUsesArgb8888AndInvalidReturnsZero() {
        assertEquals(256 * 256 * 4, RadioArtworkSizing.bitmapBytes(256, 256))
        assertEquals(0, RadioArtworkSizing.bitmapBytes(0, 100))
        // 缓存预算按字节而非张数计：10MB 里大约能放 40 张 256px 封面
        assertTrue(RadioArtworkSizing.bitmapBytes(256, 256) * 6 < RadioArtworkSizing.MAX_CACHE_BYTES)
        assertTrue(RadioArtworkSizing.bitmapBytes(3000, 3000) > RadioArtworkSizing.MAX_CACHE_BYTES)
    }
}
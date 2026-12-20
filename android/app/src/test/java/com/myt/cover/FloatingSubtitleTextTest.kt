package com.myt.cover

import com.myt.cover.model.TranscriptLine
import com.myt.cover.subtitle.FloatingSubtitleText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingSubtitleTextTest {
    private fun line(i: Int, start: Double, end: Double, en: String, zh: String = "") =
        TranscriptLine(index = i, startSec = start, endSec = end, en = en, zh = zh, words = emptyList())

    private val lines = listOf(
        line(0, 0.0, 4.0, "First sentence.", "第一句。"),
        line(1, 4.0, 9.5, "Second sentence.", ""),
        line(2, 9.5, 14.0, "Third sentence.", "第三句。"),
    )

    @Test fun indexAtHandlesBoundaries() {
        assertEquals(-1, FloatingSubtitleText.indexAt(emptyList(), 3.0))
        assertEquals(0, FloatingSubtitleText.indexAt(lines, -1.0))
        assertEquals(0, FloatingSubtitleText.indexAt(lines, 0.0))
        assertEquals(0, FloatingSubtitleText.indexAt(lines, 3.99))
        assertEquals(1, FloatingSubtitleText.indexAt(lines, 4.0))
        assertEquals(1, FloatingSubtitleText.indexAt(lines, 9.49))
        assertEquals(2, FloatingSubtitleText.indexAt(lines, 9.5))
        assertEquals(2, FloatingSubtitleText.indexAt(lines, 999.0))
    }

    @Test fun composeRespectsBilingualToggleAndClock() {
        val bilingual = FloatingSubtitleText.compose(lines, 5.0, true)!!
        assertEquals("Second sentence.", bilingual.primary)
        assertEquals("", bilingual.secondary)
        assertEquals("0:04–0:09", bilingual.footer)

        val zh = FloatingSubtitleText.compose(lines, 10.0, true)!!
        assertEquals("Third sentence.", zh.primary)
        assertEquals("第三句。", zh.secondary)

        val englishOnly = FloatingSubtitleText.compose(lines, 1.0, false)!!
        assertEquals("First sentence.", englishOnly.primary)
        assertEquals("", englishOnly.secondary)

        assertNull(FloatingSubtitleText.compose(emptyList(), 1.0, true))
    }

    @Test fun clockFormatsMinutesAndSeconds() {
        assertEquals("0:00", FloatingSubtitleText.clock(0.0))
        assertEquals("0:07", FloatingSubtitleText.clock(7.8))
        assertEquals("2:05", FloatingSubtitleText.clock(125.0))
        assertEquals("0:00", FloatingSubtitleText.clock(-3.0))
        assertTrue(FloatingSubtitleText.clock(59.9).endsWith(":59"))
    }
}
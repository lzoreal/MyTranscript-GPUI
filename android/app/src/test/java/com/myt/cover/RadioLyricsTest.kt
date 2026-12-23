package com.myt.cover

import com.myt.cover.data.RadioLyricsRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RadioLyricsTest {
    @Test fun lrcParsesOffsetsMultiTagsAndOrdering() {
        val lrc = """
            [ar:Artist]
            [offset:-500]
            [00:12.50][00:42.50]Chorus
            [00:05.00]First line
            [00:20.00]
        """.trimIndent()
        val lines = RadioLyricsRules.parseLrc(lrc)
        assertEquals(3, lines.size)
        assertEquals(5500L, lines[0].timeMs)
        assertEquals("First line", lines[0].text)
        assertEquals(13000L, lines[1].timeMs)
        assertEquals("Chorus", lines[1].text)
        assertEquals(43000L, lines[2].timeMs)
    }

    @Test fun activeLineFindsLastStartedLine() {
        val lines = listOf(
            com.myt.cover.data.RadioLyricLine(1000, "a"),
            com.myt.cover.data.RadioLyricLine(3000, "b"),
            com.myt.cover.data.RadioLyricLine(6000, "c"),
        )
        assertEquals(-1, RadioLyricsRules.activeIndex(lines, 999))
        assertEquals(0, RadioLyricsRules.activeIndex(lines, 1000))
        assertEquals(1, RadioLyricsRules.activeIndex(lines, 5999))
        assertEquals(2, RadioLyricsRules.activeIndex(lines, 9000))
    }

    @Test fun searchParsesSyncedBeforePlain() {
        val raw = """[{"trackName":"x","syncedLyrics":"[00:01.00]A\n[00:02.00]B","plainLyrics":"A\nB"}]"""
        val lyrics = RadioLyricsRules.parseSearch(raw)!!
        assertTrue(lyrics.synced)
        assertEquals(2, lyrics.lines.size)
    }

    @Test fun searchFallsBackToPlainLyrics() {
        val raw = """[{"trackName":"x","syncedLyrics":null,"plainLyrics":"line one\nline two"}]"""
        val lyrics = RadioLyricsRules.parseSearch(raw)!!
        assertTrue(!lyrics.synced)
        assertEquals(2, lyrics.lines.size)
    }
}
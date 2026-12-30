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

    @Test fun versionsKeepSyncedAndPlainWithMetadata() {
        val raw = """[
            {"id":11,"trackName":"Song","artistName":"Artist","albumName":"Live","duration":210,"syncedLyrics":null,"plainLyrics":"plain a\nplain b"},
            {"id":22,"trackName":"Song","artistName":"Artist","albumName":"Album","duration":200,"syncedLyrics":"[00:01.00]A\n[00:02.00]B","plainLyrics":"A\nB"},
            {"id":24,"trackName":"Song","artistName":"Artist","albumName":"Acoustic","duration":200,"syncedLyrics":"[00:01.00]A\n[00:02.00]B","plainLyrics":"A\nB"}
        ]""".trimIndent()
        val versions = RadioLyricsRules.parseVersions(raw)
        assertEquals(3, versions.size)
        assertEquals("Album", versions[1].albumName)
        assertEquals(200L, versions[1].durationSec)
        assertTrue(versions[1].lyrics.synced)
        assertTrue(!versions[0].lyrics.synced)
        assertEquals(1, RadioLyricsRules.preferredVersionIndex(versions))
        assertEquals(2, RadioLyricsRules.nextVersionIndex(1, versions.size))
        assertEquals(0, RadioLyricsRules.nextVersionIndex(2, versions.size))
    }

    @Test fun querySearchUrlEncodesKeywordAndRejectsBlank() {
        assertEquals(null, RadioLyricsRules.querySearchUrl("   "))
        val url = RadioLyricsRules.querySearchUrl("周杰伦 晴天")!!
        assertTrue(url.startsWith("https://lrclib.net/api/search?q="))
        assertTrue(url.contains("%20"))
    }

    @Test fun searchFallsBackToPlainLyrics() {
        val raw = """[{"trackName":"x","syncedLyrics":null,"plainLyrics":"line one\nline two"}]"""
        val lyrics = RadioLyricsRules.parseSearch(raw)!!
        assertTrue(!lyrics.synced)
        assertEquals(2, lyrics.lines.size)
    }

    @Test fun nullLyricsAreTreatedAsMissingNotLiteralNullLine() {
        val raw = """[
            {"id":1,"trackName":"Instrumental","artistName":"Artist","syncedLyrics":null,"plainLyrics":null},
            {"id":2,"trackName":"Real","artistName":"Artist","syncedLyrics":null,"plainLyrics":"real line"}
        ]"""
        val versions = RadioLyricsRules.parseVersions(raw)
        assertEquals(1, versions.size)
        assertEquals("Real", versions[0].trackName)
        assertEquals(listOf("real line"), versions[0].lyrics.lines.map { it.text })
        // 只有无歌词条目时不生成任何「null」歌词版本
        assertTrue(RadioLyricsRules.parseVersions("""[{"trackName":"x","syncedLyrics":null,"plainLyrics":null}]""").isEmpty())
    }
}
package com.myt.cover

import com.myt.cover.data.RadioLyricsRules
import com.myt.cover.data.RadioProgram
import com.myt.cover.data.RadioReplayProgram
import com.myt.cover.data.RadioReplayRules
import com.myt.cover.data.RadioSchedule
import com.myt.cover.data.RadioStation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class RadioReplayLyricsTest {
    private fun station(url: String = "https://stream.example/live.mp3") = RadioStation(
        id = "cooltv:bbc_radio_one_" + Integer.toHexString(url.hashCode()),
        name = "BBC Radio 1",
        url = url,
        replayApi = "/api/replay",
    )

    @Test fun sidRestoresFromCatalogIdAndUrlHash() {
        val s = station("https://icecast.bbc.co.uk/radio1")
        assertEquals("bbc_radio_one", RadioReplayRules.sidOf(s))
    }

    @Test fun replayUrlUsesSidAndRange() {
        val u = RadioReplayRules.replayUrl(station(), 1_700_000_000L, 1_700_003_600L)
        assertEquals("https://cooltv.top/api/replay?sid=bbc_radio_one&s=1700000000&e=1700003600", u)
    }

    @Test fun replayUrlSupportsAbsoluteApi() {
        val s = station().copy(replayApi = "https://radio.example/api/replay")
        assertEquals("https://radio.example/api/replay?sid=bbc_radio_one&s=1&e=2", RadioReplayRules.replayUrl(s, 1, 2))
    }

    @Test fun blankReplayApiDisablesReplay() {
        assertNull(RadioReplayRules.replayUrl(station().copy(replayApi = ""), 1, 2))
    }

    @Test fun parseReplayTrackAcceptsArrayAndDuration() {
        val t = RadioReplayRules.parseTrack("""{"ok":true,"urls":["https://a.example/1.mp3","https://a.example/2.mp3"],"dur":3600}""")
        assertNotNull(t)
        assertEquals(2, t!!.urls.size)
        assertEquals(3600L, t.durationSec)
    }

    @Test fun parseReplayTrackRejectsFailureAndNonHttp() {
        assertNull(RadioReplayRules.parseTrack("""{"ok":false,"message":"no"}"""))
        assertNull(RadioReplayRules.parseTrack("""{"ok":true,"urls":["javascript:alert(1)"]}"""))
    }

    @Test fun parseDayRowsReadsEpochAndTitle() {
        val rows = RadioReplayRules.parseDayRows(
            """{"ok":true,"rows":[[1700000000,1700003600,"Breakfast Show","https://i.example/a.jpg","","desc"]]}"""
        )
        assertEquals(1, rows.size)
        assertEquals("Breakfast Show", rows[0].title)
        assertEquals("https://i.example/a.jpg", rows[0].coverUrl)
        assertEquals(3600L, rows[0].endSec - rows[0].startSec)
    }

    @Test fun programEpochRangeHandlesNormalAndOvernight() {
        val zone = ZoneId.of("Asia/Shanghai")
        val schedule = RadioSchedule("p", "P", "Asia/Shanghai", "2026-12-23", emptyList(), 0L)
        val (s1, e1) = RadioReplayRules.epochRange(schedule, RadioProgram(480, 540, "A"), zone)!!
        assertEquals(3600L, e1 - s1)
        val (s2, e2) = RadioReplayRules.epochRange(schedule, RadioProgram(1350, 60, "B"), zone)!!
        assertEquals(150L * 60, e2 - s2)
    }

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
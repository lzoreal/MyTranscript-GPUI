package com.myt.nshhost

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloatingSubtitleRulesTest {
    private fun lines(vararg pairs: Pair<Long, String>): List<LyricLineSpec> =
        pairs.map { (time, text) -> LyricLineSpec(time, text) }

    @Test
    fun normalizeTrimsCollapsesCapsAndFallsBackToIdlePrimary() {
        val frame = FloatingSubtitleRules.normalize(
            header = "  节目 · 第一集  ",
            primary = "   ",
            secondary = "line\nwith   spaces",
            footer = "1".repeat(80),
        )
        assertEquals("节目 · 第一集", frame.header)
        assertEquals(FloatingSubtitleRules.DEFAULT_PRIMARY, frame.primary)
        assertEquals("line with spaces", frame.secondary)
        assertEquals(FloatingSubtitleRules.MAX_FOOTER, frame.footer.length)

        val capped = FloatingSubtitleRules.normalize("h".repeat(400), "p".repeat(400), "s".repeat(400), "f")
        assertEquals(FloatingSubtitleRules.MAX_HEADER, capped.header.length)
        assertEquals(FloatingSubtitleRules.MAX_PRIMARY, capped.primary.length)
        assertEquals(FloatingSubtitleRules.MAX_SECONDARY, capped.secondary.length)
    }

    @Test
    fun clockFormatsMinutesAndSeconds() {
        assertEquals("0:00", FloatingSubtitleRules.clock(-500L))
        assertEquals("0:04", FloatingSubtitleRules.clock(4_900L))
        assertEquals("1:05", FloatingSubtitleRules.clock(65_000L))
        assertEquals("12:00", FloatingSubtitleRules.clock(720_000L))
    }

    @Test
    fun lineIndexAtPicksLastStartedLineAndClampsBeforeFirst() {
        val list = lines(1_000L to "a", 5_000L to "b", 9_000L to "c")
        assertEquals(-1, FloatingSubtitleRules.lineIndexAt(emptyList(), 5_000L))
        assertEquals(0, FloatingSubtitleRules.lineIndexAt(list, 0L))
        assertEquals(0, FloatingSubtitleRules.lineIndexAt(list, 4_999L))
        assertEquals(1, FloatingSubtitleRules.lineIndexAt(list, 5_000L))
        assertEquals(2, FloatingSubtitleRules.lineIndexAt(list, 60_000L))
    }

    @Test
    fun lyricFrameShowsCurrentAndNextWithTimeRange() {
        val session = SessionState(title = "Episode 1", artist = "Podcast", status = "playing", positionMs = 6_000L)
        val lyrics = LyricsSpec(
            enabled = true,
            trackTitle = "Episode 1",
            lines = lines(1_000L to "first", 5_000L to "second", 9_000L to "third"),
        )
        val frame = FloatingSubtitleRules.lyricFrame(session, lyrics)!!
        assertEquals("Episode 1 · Podcast", frame.header)
        assertEquals("second", frame.primary)
        assertEquals("third", frame.secondary)
        assertEquals("0:05–0:09", frame.footer)
    }

    @Test
    fun lyricFrameLastLineFallsBackToFourSecondRange() {
        val session = SessionState(title = "Episode 1", status = "playing", positionMs = 20_000L)
        val lyrics = LyricsSpec(enabled = true, trackTitle = "Episode 1", lines = lines(1_000L to "only"))
        val frame = FloatingSubtitleRules.lyricFrame(session, lyrics)!!
        assertEquals("Episode 1", frame.header)
        assertEquals("only", frame.primary)
        assertEquals("", frame.secondary)
        assertEquals("0:01–0:05", frame.footer)
    }

    @Test
    fun lyricFrameIsNullForMissingOrForeignLyrics() {
        val session = SessionState(title = "Episode 1", status = "playing", positionMs = 6_000L)
        assertNull(FloatingSubtitleRules.lyricFrame(session, LyricsSpec()))
        val foreign = LyricsSpec(enabled = true, trackTitle = "Other Song", lines = lines(1_000L to "first"))
        assertNull(FloatingSubtitleRules.lyricFrame(session, foreign))
        val lyricTitleMismatch = LyricsSpec(enabled = true, trackTitle = "", lines = lines(1_000L to "first"))
        val frame = FloatingSubtitleRules.lyricFrame(session, lyricTitleMismatch)
        assertEquals("first", frame?.primary)
    }

    @Test
    fun pushedFrameWinsOnlyForItsOwnTrack() {
        val pushed = FloatingSubtitleRules.Pushed(
            title = "Episode 1",
            frame = FloatingSubtitleRules.Frame("Episode 1 · Trailer", "pushed line", "next pushed line", "0:04–0:09"),
        )
        val session = SessionState(title = "Episode 1", artist = "Trailer", status = "playing", positionMs = 6_000L)
        val lyrics = LyricsSpec(enabled = true, trackTitle = "Episode 1", lines = lines(1_000L to "first", 5_000L to "second"))
        val resolved = FloatingSubtitleRules.resolve(session, lyrics, pushed)
        assertEquals("pushed line", resolved.primary)
        assertEquals("next pushed line", resolved.secondary)

        val otherSession = session.copy(title = "Episode 2")
        val fallback = FloatingSubtitleRules.resolve(otherSession, LyricsSpec(), pushed)
        assertEquals(FloatingSubtitleRules.DEFAULT_PRIMARY, fallback.primary)
        assertEquals("", fallback.header)
        assertEquals("", fallback.secondary)
    }

    @Test
    fun resolveFallsBackToHostLyricsWhenNoPushedFrameMatches() {
        val session = SessionState(title = "Song", artist = "Artist", status = "playing", positionMs = 6_000L)
        val lyrics = LyricsSpec(enabled = true, trackTitle = "Song", lines = lines(1_000L to "first", 5_000L to "second", 9_000L to "third"))
        val pushedForOldTrack = FloatingSubtitleRules.Pushed(
            title = "Old",
            frame = FloatingSubtitleRules.Frame("", "stale", "", ""),
        )
        val resolved = FloatingSubtitleRules.resolve(session, lyrics, pushedForOldTrack)
        assertEquals("Song · Artist", resolved.header)
        assertEquals("second", resolved.primary)
        assertEquals("third", resolved.secondary)
        assertEquals("0:05–0:09", resolved.footer)
    }

    @Test
    fun resolveDefaultsToIdlePlaceholderWithoutPushOrLyrics() {
        val resolved = FloatingSubtitleRules.resolve(SessionState(title = "Episode", status = "playing"), LyricsSpec(), null)
        assertEquals(FloatingSubtitleRules.Frame("", FloatingSubtitleRules.DEFAULT_PRIMARY, "", ""), resolved)
    }

    @Test
    fun serviceRunsOnlyWhenEnabledGrantedAndPlaying() {
        assertTrue(FloatingSubtitleRules.shouldRun(enabled = true, canDrawOverlays = true, hasTrack = true, playing = true))
        assertFalse(FloatingSubtitleRules.shouldRun(enabled = false, canDrawOverlays = true, hasTrack = true, playing = true))
        assertFalse(FloatingSubtitleRules.shouldRun(enabled = true, canDrawOverlays = false, hasTrack = true, playing = true))
        assertFalse(FloatingSubtitleRules.shouldRun(enabled = true, canDrawOverlays = true, hasTrack = false, playing = true))
        assertFalse(FloatingSubtitleRules.shouldRun(enabled = true, canDrawOverlays = true, hasTrack = true, playing = false))
    }

    @Test
    fun verticalDragIsClampedAndThresholdUsesSlop() {
        assertEquals(-30, FloatingSubtitleRules.clampVertical(-100, -30, 900))
        assertEquals(900, FloatingSubtitleRules.clampVertical(5_000, -30, 900))
        assertEquals(400, FloatingSubtitleRules.clampVertical(400, -30, 900))
        assertEquals(-30, FloatingSubtitleRules.clampVertical(10, -30, -80))

        assertFalse(FloatingSubtitleRules.dragThresholdPassed(2f, -2f, 4f))
        assertTrue(FloatingSubtitleRules.dragThresholdPassed(5f, 0f, 4f))
        assertTrue(FloatingSubtitleRules.dragThresholdPassed(0f, -6f, 4f))
    }

    @Test
    fun busPublishesDeduplicatesAndResets() {
        FloatingSubtitleBus.reset()
        val seen = ArrayList<FloatingSubtitleRules.Pushed?>()
        val listener: (FloatingSubtitleRules.Pushed?) -> Unit = { seen.add(it) }
        FloatingSubtitleBus.addListener(listener)
        try {
            val frame = FloatingSubtitleRules.normalize("h", "first line", "next line", "0:01–0:05")
            FloatingSubtitleBus.publish("  Episode 1  ", frame)
            FloatingSubtitleBus.publish("Episode 1", frame)
            assertEquals(1, seen.size)
            assertEquals("Episode 1", FloatingSubtitleBus.current()?.title)
            assertEquals("first line", FloatingSubtitleBus.current()?.frame?.primary)

            FloatingSubtitleBus.reset()
            FloatingSubtitleBus.reset()
            assertNull(FloatingSubtitleBus.current())
            assertEquals(2, seen.size)
        } finally {
            FloatingSubtitleBus.removeListener(listener)
        }
    }
}

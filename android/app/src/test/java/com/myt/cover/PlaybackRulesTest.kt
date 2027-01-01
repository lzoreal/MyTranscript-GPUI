package com.myt.cover

import com.myt.cover.model.Episode
import com.myt.cover.playback.PlaybackRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackRulesTest {

    private fun ep(id: String, audio: Boolean = true) = Episode(
        id = id,
        showId = "smartless",
        title = "Episode $id",
        dateLabel = "今天",
        durationSec = 600,
        audioUrl = if (audio) "https://example.com/$id.mp3" else null,
    )

    private val episodes = listOf(ep("a"), ep("b"), ep("c"))

    @Test
    fun autoNextPicksFollowingEpisodeInSameShow() {
        val next = PlaybackRules.autoNextEpisode(episodes, "a", autoNext = true, sleepAtEnd = false)
        assertEquals("b", next?.id)
    }

    @Test
    fun autoNextStopsAtLastEpisode() {
        assertNull(PlaybackRules.autoNextEpisode(episodes, "c", autoNext = true, sleepAtEnd = false))
    }

    @Test
    fun autoNextDisabledReturnsNull() {
        assertNull(PlaybackRules.autoNextEpisode(episodes, "a", autoNext = false, sleepAtEnd = false))
    }

    @Test
    fun sleepAtEndBlocksAutoNext() {
        assertNull(PlaybackRules.autoNextEpisode(episodes, "a", autoNext = true, sleepAtEnd = true))
    }

    @Test
    fun skipsEpisodeWithoutAudio() {
        val list = listOf(ep("a"), ep("sample", audio = false), ep("c"))
        assertNull(PlaybackRules.autoNextEpisode(list, "a", autoNext = true, sleepAtEnd = false))
    }

    @Test
    fun unknownCurrentIdReturnsNull() {
        assertNull(PlaybackRules.autoNextEpisode(episodes, "missing", autoNext = true, sleepAtEnd = false))
    }

    @Test
    fun freshEpisodeSkipsIntroWhenEnabled() {
        val start = PlaybackRules.startPositionMs(
            savedMs = 0L,
            durationMs = 3_600_000L,
            fromBeginning = false,
            skipIntro = true,
        )
        assertEquals(15_000L, start)
    }

    @Test
    fun freshEpisodeStartsAtZeroWhenSkipIntroDisabled() {
        val start = PlaybackRules.startPositionMs(
            savedMs = 0L,
            durationMs = 3_600_000L,
            fromBeginning = false,
            skipIntro = false,
        )
        assertEquals(0L, start)
    }

    @Test
    fun savedMidProgressResumesEvenWithSkipIntro() {
        val start = PlaybackRules.startPositionMs(
            savedMs = 123_000L,
            durationMs = 3_600_000L,
            fromBeginning = false,
            skipIntro = true,
        )
        assertEquals(123_000L, start)
    }

    @Test
    fun finishedEpisodeRestartsFromIntroWhenSkipping() {
        assertEquals(
            15_000L,
            PlaybackRules.startPositionMs(3_595_000L, 3_600_000L, fromBeginning = false, skipIntro = true),
        )
        assertEquals(
            0L,
            PlaybackRules.startPositionMs(3_595_000L, 3_600_000L, fromBeginning = false, skipIntro = false),
        )
    }

    @Test
    fun explicitRestartSkipsIntroOnlyForLongAudio() {
        assertEquals(
            15_000L,
            PlaybackRules.startPositionMs(120_000L, 3_600_000L, fromBeginning = true, skipIntro = true),
        )
        assertEquals(
            0L,
            PlaybackRules.startPositionMs(0L, 20_000L, fromBeginning = true, skipIntro = true),
        )
        assertEquals(
            0L,
            PlaybackRules.startPositionMs(0L, 0L, fromBeginning = false, skipIntro = true),
        )
    }

    @Test
    fun gaplessAdvancesOnlyInFinalTailWithAllConditionsMet() {
        val duration = 3_600_000L
        assertTrue(PlaybackRules.shouldGaplessAdvance(true, true, false, duration - 14_000L, duration))
        assertFalse(PlaybackRules.shouldGaplessAdvance(false, true, false, duration - 14_000L, duration))
        assertFalse(PlaybackRules.shouldGaplessAdvance(true, false, false, duration - 14_000L, duration))
        assertFalse(PlaybackRules.shouldGaplessAdvance(true, true, true, duration - 14_000L, duration))
        assertFalse(PlaybackRules.shouldGaplessAdvance(true, true, false, duration - 16_000L, duration))
    }

    @Test
    fun gaplessIgnoresShortEpisodesAndUnknownDuration() {
        assertFalse(PlaybackRules.shouldGaplessAdvance(true, true, false, 45_000L, 59_000L))
        assertFalse(PlaybackRules.shouldGaplessAdvance(true, true, false, 0L, 0L))
        assertTrue(PlaybackRules.shouldGaplessAdvance(true, true, false, 50_000L, 60_000L))
    }
}

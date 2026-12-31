package com.myt.cover.feature.playback

import com.myt.cover.model.Episode
import com.myt.cover.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun flowEp(id: String, title: String) = Episode(
    id = id, showId = "show1", title = title, dateLabel = "12-21",
    durationSec = 120, audioUrl = "https://example.com/$id.mp3",
)

class PlaybackFlowControllerTest {
    private class Harness {
        val ep1 = flowEp("ep1", "第一集")
        val ep2 = flowEp("ep2", "第二集")
        var playback = PlaybackUiState()
        var progress: Map<String, Long> = emptyMap()
        val saved = mutableListOf<Map<String, Long>>()
        var autoNext = true
        var gapless = true
        var live = false
        var now = 1_000_000L
        var pauses = 0
        val played = mutableListOf<String>()
        val toasts = mutableListOf<String>()
        var sleep = SleepTimerState()
        var episodes: List<Episode> = listOf(ep1, ep2)
        val mediaEnded = mutableListOf<String>()
        val controller = PlaybackFlowController(
            playbackState = { playback },
            episodeById = { id -> episodes.firstOrNull { it.id == id } },
            episodesOf = { episodes },
            liveStationActive = { live },
            progress = { progress },
            onProgress = { progress = it },
            saveProgress = { saved += it },
            autoNext = { autoNext },
            gapless = { gapless },
            onPause = { pauses += 1 },
            onPlayEpisode = { played += it.id },
            onChange = { sleep = it },
            toast = { toasts += it },
            nowMs = { now },
            onMediaEnded = { mediaEnded += it.id },
        )
    }

    @Test fun timedSleepPausesWhenExpired() {
        val h = Harness()
        h.controller.setSleep("15")
        assertEquals("15", h.sleep.key)
        assertEquals(1_000_000L + 15 * 60_000L, h.sleep.endsAtMs)
        h.now += 15 * 60_000L
        h.controller.checkSleepTimer()
        assertEquals(1, h.pauses)
        assertEquals("off", h.sleep.key)
        assertTrue(h.toasts.last().contains("睡眠定时结束"))
    }

    @Test fun endSleepResetsAfterPlaybackEnds() {
        val h = Harness()
        h.controller.setSleep("end")
        assertTrue(h.sleep.atEnd)
        h.playback = PlaybackUiState(connected = true, ended = true, currentMediaId = "ep1", durationMs = 120_000)
        h.controller.onPlaybackEnded()
        assertFalse(h.sleep.atEnd)
        assertTrue(h.played.isEmpty()) // 播完本集睡眠：不再自动下一集
        assertTrue(h.toasts.last().contains("睡眠定时结束"))
        assertEquals(120_000L, h.progress["ep1"])
    }

    @Test fun gaplessAdvancesInFinalFifteenSeconds() {
        val h = Harness()
        h.playback = PlaybackUiState(connected = true, isPlaying = true, currentMediaId = "ep1", positionMs = 110_000, durationMs = 120_000)
        h.controller.tickGapless()
        assertEquals("ep2", h.played.single())
        assertTrue(h.toasts.last().contains("无缝接续"))
    }

    @Test fun liveStationBlocksGapless() {
        val h = Harness()
        h.live = true
        h.playback = PlaybackUiState(connected = true, isPlaying = true, currentMediaId = "ep1", positionMs = 119_000, durationMs = 120_000)
        h.controller.tickGapless()
        assertTrue(h.played.isEmpty())
    }

    @Test fun musicEpisodeEndHandsOffToMusicQueueIgnoringPodcastAutoNext() {
        val h = Harness()
        val music = flowEp("music:netease:wy:1", "歌曲一")
        h.episodes = listOf(music, flowEp("music:netease:wy:2", "歌曲二"))
        h.playback = PlaybackUiState(connected = true, ended = true, currentMediaId = music.id, durationMs = 180_000)
        h.controller.onPlaybackEnded()
        assertEquals(listOf(music.id), h.mediaEnded)
        assertTrue(h.played.isEmpty())
    }

    @Test fun musicEpisodeSkipsGaplessPrefetch() {
        val h = Harness()
        val music = flowEp("music:qq:tx:mid1", "歌曲一")
        h.episodes = listOf(music, flowEp("music:qq:tx:mid2", "歌曲二"))
        h.playback = PlaybackUiState(connected = true, isPlaying = true, currentMediaId = music.id, positionMs = 179_000, durationMs = 180_000)
        h.controller.tickGapless()
        assertTrue(h.mediaEnded.isEmpty())
        assertTrue(h.played.isEmpty())
    }

    @Test fun playbackEndedAdvancesToNextEpisodeOfSameShow() {
        val h = Harness()
        h.playback = PlaybackUiState(connected = true, ended = true, currentMediaId = "ep1", durationMs = 120_000)
        h.controller.onPlaybackEnded()
        assertEquals("ep2", h.played.single())
        assertEquals(120_000L, h.progress["ep1"])
    }

    @Test fun playbackEndedStopsWhenAutoNextOff() {
        val h = Harness()
        h.autoNext = false
        h.playback = PlaybackUiState(connected = true, ended = true, currentMediaId = "ep1", durationMs = 120_000)
        h.controller.onPlaybackEnded()
        assertTrue(h.played.isEmpty())
    }

    @Test fun sleepAtEndStopsMusicQueueAndResetsSleep() {
        val h = Harness()
        val music = flowEp("music:qq:tx:mid1", "歌曲一")
        h.episodes = listOf(music)
        h.controller.setSleep("end")
        h.playback = PlaybackUiState(connected = true, ended = true, currentMediaId = music.id, durationMs = 180_000)
        h.controller.onPlaybackEnded()
        assertTrue(h.mediaEnded.isEmpty())
        assertFalse(h.sleep.atEnd)
        assertTrue(h.played.isEmpty())
    }
}


package com.myt.cover.feature.ui

import com.myt.cover.model.Episode
import com.myt.cover.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private fun progressEp() = Episode(
    id = "ep1", showId = "show1", title = "第一集", dateLabel = "12-21",
    durationSec = 120, audioUrl = "https://example.com/ep1.mp3",
)

class ProgressControllerTest {
    private class FakePrefs : ProgressPrefs {
        val saved = mutableListOf<Map<String, Long>>()
        override fun saveProgress(progress: Map<String, Long>) { saved += progress }
    }

    private class Harness {
        val prefs = FakePrefs()
        var playback = PlaybackUiState()
        var progress: Map<String, Long> = emptyMap()
        var now = 1_000L
        var listenPersists = 0
        val controller = ProgressController(
            prefs = prefs,
            episodeById = { id -> progressEp().takeIf { it.id == id } },
            playbackState = { playback },
            progress = { progress },
            onProgress = { progress = it },
            persistListenLog = { listenPersists += 1 },
            now = { now },
        )
    }

    @Test fun tickingPlayingUpdatesUiEachSecondAndSavesEveryFive() {
        val h = Harness()
        h.playback = PlaybackUiState(connected = true, isPlaying = true, currentMediaId = "ep1", positionMs = 10_000, durationMs = 120_000)
        h.controller.tick()
        assertEquals(10_000L, h.progress["ep1"])
        assertTrue(h.prefs.saved.isEmpty())
        h.playback = h.playback.copy(positionMs = 12_000)
        h.now += 1_000
        h.controller.tick()
        assertEquals(12_000L, h.progress["ep1"])
        h.playback = h.playback.copy(positionMs = 15_000)
        h.now += 4_000
        h.controller.tick()
        assertEquals(15_000L, h.progress["ep1"])
        assertEquals(1, h.prefs.saved.size)
        assertEquals(1, h.listenPersists)
    }

    @Test fun pauseSavesChangedPositionImmediately() {
        val h = Harness()
        h.playback = PlaybackUiState(connected = true, isPlaying = false, currentMediaId = "ep1", positionMs = 30_000, durationMs = 120_000)
        h.controller.tick()
        assertEquals(30_000L, h.progress["ep1"])
        assertEquals(1, h.prefs.saved.size)
    }

    @Test fun endedClampsToFullDuration() {
        val h = Harness()
        h.playback = PlaybackUiState(connected = true, isPlaying = false, ended = true, currentMediaId = "ep1", positionMs = 100, durationMs = 120_000)
        h.controller.updateFromPlayback(save = true)
        assertEquals(120_000L, h.progress["ep1"])
    }
}
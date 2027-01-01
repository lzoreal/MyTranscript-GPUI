package com.myt.cover.feature.library

import com.myt.cover.model.Episode
import com.myt.cover.playback.ListenLog
import com.myt.cover.playback.ListenLogCodec
import com.myt.cover.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

private fun listenEp() = Episode(
    id = "ep1", showId = "show1", title = "第一集", dateLabel = "12-21",
    durationSec = 120, audioUrl = "https://example.com/ep1.mp3",
)

class ListenStatsControllerTest {
    private class FakePrefs : ListenStatsPrefs {
        override var listenLogJson: String = ""
    }

    private class Harness {
        val prefs = FakePrefs()
        var playback = PlaybackUiState()
        var now = 1_700_000_000_000L
        var elapsed = 1_000L
        var emitted: ListenLog = ListenLog()
        val controller = ListenStatsController(
            prefs = prefs,
            episodeById = { id -> listenEp().takeIf { it.id == id } },
            showNameOf = { "节目一" },
            playbackState = { playback },
            onChange = { emitted = it },
            nowMs = { now },
            elapsed = { elapsed },
        )
    }

    @Test fun tickAccumulatesAndPersistsPlayback() {
        val h = Harness()
        h.playback = PlaybackUiState(connected = true, isPlaying = true, currentMediaId = "ep1", positionMs = 5_000, durationMs = 120_000)
        h.controller.tick() // first tick only establishes baseline
        h.elapsed += 500
        h.playback = h.playback.copy(positionMs = 5_500)
        h.controller.tick()
        h.controller.persist()
        assertTrue(h.prefs.listenLogJson.isNotBlank())
        val decoded = ListenLogCodec.decode(h.prefs.listenLogJson)
        assertEquals(1, decoded.days.size)
        assertTrue(h.emitted.days.isNotEmpty())
    }

    @Test fun markReadPersistsReadMarker() {
        val h = Harness()
        h.controller.restore(ListenLog())
        h.controller.markRead("ep1")
        assertTrue(h.prefs.listenLogJson.contains("read"))
    }

    @Test fun resetClearsStateAndPrefs() {
        val h = Harness()
        h.controller.markRead("ep1")
        h.controller.reset()
        assertEquals("", h.prefs.listenLogJson)
        assertEquals(0, h.emitted.days.size)
    }

    @Test fun inactivePlaybackResetsClockWithoutRecording() {
        val h = Harness()
        h.playback = PlaybackUiState(connected = true, isPlaying = true, currentMediaId = "ep1", positionMs = 5_000, durationMs = 120_000)
        h.controller.tick()
        h.playback = h.playback.copy(isPlaying = false)
        h.controller.tick()
        h.controller.persist()
        assertNotNull(ListenLogCodec.decode(h.prefs.listenLogJson))
    }
}
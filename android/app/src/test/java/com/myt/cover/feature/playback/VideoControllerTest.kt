package com.myt.cover.feature.playback

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.PlaybackUiState
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VideoControllerTest {
    private val show = Show("s1","s1","节目一","主持","", "", 0L, 0L, "", 0)
    private val video = "https://example.com/v.mp4"
    private val ep = Episode("e1","s1","视频","12-21",100,video,videoUrl=video)
    private val noVideo = Episode("e2","s1","纯音频","12-21",100,"https://example.com/a.mp3")

    private class FakeCommands : PlaybackCommands {
        val calls = mutableListOf<Triple<String, Long, String?>>()
        var toggles = 0
        override fun playEpisode(episode: Episode, show: Show?, startMs: Long, speed: Float, url: String?) { calls += Triple(episode.id, startMs, url) }
        override fun playStream(id: String, url: String, title: String, subtitle: String, altUrls: List<String>) {}
        override fun toggle() { toggles++ }
        override fun pause() {}
    }

    private class Harness(val show: Show, val ep: Episode) {
        val commands = FakeCommands()
        var state = PlaybackUiState()
        var local: File? = null
        var progress = 5_000L
        var toasts = mutableListOf<String>()
        var selected: String? = null
        var saved = mutableListOf<String>()
        var stoppedRadio = 0
        var clearedErrors = 0
        val controller = VideoController(
            playback = commands,
            playbackState = { state },
            episodeById = { if (it == ep.id) ep else null },
            showById = { if (it == show.id) show else null },
            progressOf = { progress },
            localDownloadFile = { local },
            skipIntro = { false },
            speed = { 1.5f },
            stopRadio = { stoppedRadio++ },
            clearRepeat = {},
            onSelectedEpisode = { selected = it },
            saveLastEpisode = { saved += it },
            clearError = { clearedErrors++ },
            toast = { toasts += it },
        )
    }

    @Test fun playWithoutVideoToastsAndDoesNotStart() {
        val h = Harness(show, ep)
        val audioOnly = Episode("e3","s1","纯音频","12-21",10,"https://example.com/a.mp3")
        h.controller.playVideo(audioOnly)
        assertTrue(h.commands.calls.isEmpty())
        assertTrue(h.toasts.single().contains("未提供视频流"))
    }

    @Test fun playVideoUsesLocalFileForPureVideoDownload() {
        val h = Harness(show, ep)
        val local = File("clip.mp4").absoluteFile
        h.local = local
        h.controller.playVideo(ep)
        val call = h.commands.calls.single()
        assertEquals("e1", call.first)
        assertEquals(local.toURI().toString(), call.third)
        assertEquals(PlaybackRules.startPositionMs(5_000L, 100_000L, false, false), call.second)
        assertEquals("e1", h.selected)
        assertEquals(1, h.stoppedRadio)
        h.state = PlaybackUiState(currentMediaId = "e1", connected = true, isPlaying = true)
        assertTrue(h.controller.isActive("e1"))
    }

    @Test fun togglePausesActiveVideoAndRestartsWhenEnded() {
        val h = Harness(show, ep)
        h.controller.playVideo(ep)
        h.state = PlaybackUiState(currentMediaId = "e1", connected = true, isPlaying = true)
        h.controller.toggleVideo(ep)
        assertEquals(1, h.commands.toggles)
        h.state = h.state.copy(ended = true)
        h.controller.toggleVideo(ep)
        assertEquals(2, h.commands.calls.size)
        h.controller.clearMode()
        assertFalse(h.controller.isActive("e1"))
        val audioOnly = Episode("e3","s1","纯音频","12-21",10,"https://example.com/a.mp3")
        h.controller.toggleVideo(audioOnly)
        assertTrue(h.toasts.isNotEmpty())
    }
}

package com.myt.cover.feature.playback

import com.myt.cover.data.RadioStation
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackCoordinatorTest {
    private val show = Show("s1","s1","节目一","主持","", "", 0L, 0L, "", 0)
    private val ep = Episode("e1","s1","直播","12-21",200,"https://example.com/e1.mp3")
    private val noAudio = Episode("e2","s1","无音频","12-21",200,null)

    private class FakeCommands : PlaybackCommands {
        data class Call(val episode: Episode, val show: Show?, val startMs: Long, val speed: Float, val url: String?)
        val episodes = mutableListOf<Call>()
        val streams = mutableListOf<Triple<String,String,String>>()
        var toggles = 0
        var pauses = 0
        override fun playEpisode(episode: Episode, show: Show?, startMs: Long, speed: Float, url: String?) { episodes += Call(episode, show, startMs, speed, url) }
        override fun playStream(id: String, url: String, title: String, subtitle: String, altUrls: List<String>) { streams += Triple(id, url, title) }
        override fun toggle() { toggles++ }
        override fun pause() { pauses++ }
    }

    private class Harness(val show: Show, val ep: Episode, val noAudio: Episode) {
        val commands = FakeCommands()
        var state = PlaybackUiState()
        var current: Episode? = ep
        var live: RadioStation? = null
        var selected: String? = null
        var progress = 30_000L
        var toasts = mutableListOf<String>()
        var clearedVideo = 0
        var clearedRepeat = 0
        var stoppedRadio = 0
        var saved = mutableListOf<String>()
        var clearedErrors = 0
        val coordinator = PlaybackCoordinator(
            playback = commands,
            playbackState = { state },
            currentEpisode = { current },
            episodeById = { if (it == ep.id) ep else null },
            showById = { if (it == show.id) show else null },
            episodesOf = { if (it == show.id) listOf(ep) else emptyList() },
            liveStation = { live },
            radioMediaId = { "radio:" + it.id },
            progressOf = { progress },
            mediaUrlFor = { it.playableUrl },
            speed = { 1.25f },
            skipIntro = { false },
            selectedEpisodeId = { selected },
            onSelectEpisode = { selected = it },
            clearVideoMode = { clearedVideo++ },
            clearRepeat = { clearedRepeat++ },
            stopRadioSession = { stoppedRadio++ },
            saveLastEpisode = { saved += it },
            clearError = { clearedErrors++ },
            toast = { toasts += it },
        )
    }

    @Test fun playEpisodeStartsAtSavedPositionAndResetsOtherModes() {
        val h = Harness(show, ep, noAudio)
        h.coordinator.playEpisode(ep)
        val call = h.commands.episodes.single()
        assertEquals("e1", call.episode.id)
        assertEquals(show, call.show)
        assertEquals(30_000L, call.startMs)
        assertEquals(1.25f, call.speed)
        assertEquals(ep.playableUrl, call.url)
        assertEquals("e1", h.selected)
        assertEquals(1, h.clearedVideo)
        assertEquals(1, h.clearedRepeat)
        assertEquals(1, h.stoppedRadio)
        assertEquals(listOf("e1"), h.saved)
    }

    @Test fun playEpisodeWithoutAudioOnlyToasts() {
        val h = Harness(show, ep, noAudio)
        h.coordinator.playEpisode(noAudio)
        assertTrue(h.commands.episodes.isEmpty())
        assertTrue(h.toasts.single().contains("没有可播放"))
    }

    @Test fun playAndSeekClampsToDuration() {
        val h = Harness(show, ep, noAudio)
        h.coordinator.playAndSeek(ep, 999_999L)
        assertEquals(200_000L, h.commands.episodes.single().startMs)
    }

    @Test fun clickedSelectedPlayingTogglesInsteadOfRestart() {
        val h = Harness(show, ep, noAudio)
        h.selected = "e1"
        h.state = PlaybackUiState(currentMediaId = "e1", connected = true, isPlaying = true)
        h.coordinator.onEpisodePlayClicked(ep)
        assertEquals(1, h.commands.toggles)
        assertTrue(h.commands.episodes.isEmpty())
    }

    @Test fun retryLivePlaysStreamAndPauseDelegates() {
        val h = Harness(show, ep, noAudio)
        h.live = RadioStation(id = "r1", name = "电台", url = "https://example.com/r.mp3", country = "CN", tags = "music")
        h.coordinator.retryPlayback()
        assertEquals("radio:r1", h.commands.streams.single().first)
        h.coordinator.pausePlayback()
        assertEquals(1, h.commands.pauses)
    }

    @Test fun playShowLatestStartsNewestEpisode() {
        val h = Harness(show, ep, noAudio)
        h.coordinator.playShowLatest("s1")
        assertEquals("e1", h.commands.episodes.single().episode.id)
        h.coordinator.playShowLatest("missing")
        assertTrue(h.toasts.any { it.contains("还没有单集") })
    }

    @Test fun musicEpisodeAlwaysStartsFromZeroIgnoringSavedProgress() {
        val h = Harness(show, ep, noAudio)
        val music = Episode("music:netease:wy:1", "music:netease:歌手", "歌曲", "", 180, "https://example.com/m.mp3")
        h.progress = 30_000L
        h.coordinator.playEpisode(music)
        val call = h.commands.episodes.single()
        assertEquals("music:netease:wy:1", call.episode.id)
        assertEquals(0L, call.startMs)
    }
}

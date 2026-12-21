package com.myt.cover.feature.playback

import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptUiState
import com.myt.cover.playback.PlaybackUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

private fun makeEp() = Episode(
    id = "ep1",
    showId = "show1",
    title = "第一集",
    dateLabel = "12-21",
    durationSec = 600,
    audioUrl = "https://example.com/ep1.mp3",
)

class FloatingSubtitleControllerTest {
    private class FakeGateway : FloatingSubtitleGateway {
        var overlays = false
        var starts = 0
        var stops = 0
        override fun canDrawOverlays(): Boolean = overlays
        override fun startService() { starts++ }
        override fun stopService() { stops++ }
    }

    private class FakePrefs(
        override var moduleTranscript: Boolean = true,
        override var moduleFloat: Boolean = false,
    ) : FloatingSubtitlePrefs

    private class Harness(
        prefs: FakePrefs = FakePrefs(),
        gateway: FakeGateway = FakeGateway(),
        initial: FloatingSubtitleState? = null,
    ) {
        val prefs = prefs
        val gateway = gateway
        val toasts = mutableListOf<String>()
        val ensured = mutableListOf<String>()
        var playback = PlaybackUiState()
        var episode: Episode? = makeEp()
        var lines: List<TranscriptLine> = emptyList()
        var transcriptEpisodeId: String? = null
        var transcriptState: TranscriptUiState = TranscriptUiState.Idle
        val controller = FloatingSubtitleController(
            gateway = gateway,
            prefs = prefs,
            playbackState = { playback },
            episodeById = { id -> episode?.takeIf { it.id == id } },
            currentEpisode = { episode },
            showNameOf = { "节目" },
            transcriptEpisodeId = { transcriptEpisodeId },
            transcriptState = { transcriptState },
            transcriptLines = { lines },
            ensureTranscript = {
                ensured += it
                transcriptEpisodeId = it
                transcriptState = TranscriptUiState.Loading
            },
            elapsedSec = { 5.0 },
            bilingual = { true },
            toast = { toasts += it },
            onChange = {},
            initial = initial ?: FloatingSubtitleState(prefs.moduleTranscript, prefs.moduleFloat),
        )
    }

    @Test fun sanitizeOnBootDisablesWithoutPermissionOrTranscript() {
        val prefs = FakePrefs(moduleFloat = true)
        val h = Harness(prefs = prefs, gateway = FakeGateway().apply { overlays = false })
        h.controller.sanitizeOnBoot()
        assertFalse(h.controller.state.floatModule)
        assertFalse(prefs.moduleFloat)

        val prefs2 = FakePrefs(moduleTranscript = false, moduleFloat = true)
        val h2 = Harness(prefs = prefs2, gateway = FakeGateway().apply { overlays = true })
        h2.controller.sanitizeOnBoot()
        assertFalse(h2.controller.state.floatModule)
        assertFalse(prefs2.moduleFloat)

        val prefs3 = FakePrefs(moduleFloat = true)
        val h3 = Harness(prefs = prefs3, gateway = FakeGateway().apply { overlays = true })
        h3.controller.sanitizeOnBoot()
        assertTrue(h3.controller.state.floatModule)
        assertTrue(prefs3.moduleFloat)
    }

    @Test fun applyTranscriptModulePersistsAndCascadesOff() {
        val h = Harness(
            prefs = FakePrefs(moduleTranscript = true, moduleFloat = true),
            gateway = FakeGateway().apply { overlays = true },
        )
        h.controller.applyTranscriptModule(false)
        assertFalse(h.controller.state.transcriptModule)
        assertFalse(h.prefs.moduleTranscript)
        assertFalse(h.controller.state.floatModule)
        assertFalse(h.prefs.moduleFloat)
        assertEquals(1, h.gateway.stops)
        assertTrue(h.toasts.any { it.contains("悬浮字幕也一并关闭") })
        assertTrue(h.toasts.last().contains("文字稿与字幕已关闭"))

        h.controller.applyTranscriptModule(true)
        assertTrue(h.controller.state.transcriptModule)
        assertTrue(h.prefs.moduleTranscript)
        assertEquals("文字稿与字幕已开启", h.toasts.last())
    }

    @Test fun applyFloatModuleRequiresTranscriptAndPermission() {
        val h = Harness(prefs = FakePrefs(moduleTranscript = false, moduleFloat = false))
        h.controller.applyFloatModule(true)
        assertFalse(h.controller.state.floatModule)
        assertFalse(h.prefs.moduleFloat)
        assertEquals("请先开启文字稿与字幕模块", h.toasts.last())

        val prefs = FakePrefs(moduleTranscript = true, moduleFloat = false)
        val h2 = Harness(prefs = prefs, gateway = FakeGateway().apply { overlays = false })
        h2.controller.applyFloatModule(true)
        assertFalse(h2.controller.state.floatModule)
        assertFalse(prefs.moduleFloat)
        assertTrue(h2.toasts.last().contains("未授予"))
    }

    @Test fun applyFloatModuleStartsServiceWhenPlayingAndRequestsTranscript() {
        val prefs = FakePrefs(moduleTranscript = true, moduleFloat = false)
        val h = Harness(prefs = prefs, gateway = FakeGateway().apply { overlays = true })
        h.playback = PlaybackUiState(currentMediaId = "ep1", connected = true, isPlaying = true)
        h.controller.applyFloatModule(true)
        assertTrue(h.controller.state.floatModule)
        assertTrue(prefs.moduleFloat)
        assertEquals(1, h.gateway.starts)
        assertTrue(h.controller.state.serviceStarted)
        assertEquals(listOf("ep1"), h.ensured)
        assertTrue(h.toasts.last().contains("悬浮字幕已开启"))
    }

    @Test fun applyFloatModuleOffStopsService() {
        val prefs = FakePrefs(moduleTranscript = true, moduleFloat = true)
        val h = Harness(
            prefs = prefs,
            gateway = FakeGateway().apply { overlays = true },
            initial = FloatingSubtitleState(transcriptModule = true, floatModule = true, serviceStarted = true),
        )
        h.controller.applyFloatModule(false)
        assertFalse(h.controller.state.floatModule)
        assertFalse(prefs.moduleFloat)
        assertFalse(h.controller.state.serviceStarted)
        assertEquals(1, h.gateway.stops)
        assertTrue(h.toasts.last().contains("悬浮字幕已关闭"))
    }

    @Test fun syncServiceTracksPlaybackAndPermission() {
        val gateway = FakeGateway().apply { overlays = true }
        val prefs = FakePrefs(moduleTranscript = true, moduleFloat = true)
        val h = Harness(
            prefs = prefs,
            gateway = gateway,
            initial = FloatingSubtitleState(transcriptModule = true, floatModule = true),
        )
        h.playback = PlaybackUiState(isPlaying = false)
        h.controller.syncService()
        assertFalse(h.controller.state.serviceStarted)
        assertEquals(0, gateway.starts)

        h.playback = PlaybackUiState(connected = true, isPlaying = true)
        h.controller.syncService()
        assertTrue(h.controller.state.serviceStarted)
        assertEquals(1, gateway.starts)
        h.controller.syncService()
        assertEquals(1, gateway.starts)

        h.playback = PlaybackUiState(connected = true, isPlaying = false)
        h.controller.syncService()
        assertFalse(h.controller.state.serviceStarted)
        assertEquals(1, gateway.stops)
    }

    @Test fun tickRequestsTranscriptWhenMissing() {
        val h = Harness(
            prefs = FakePrefs(moduleTranscript = true, moduleFloat = true),
            gateway = FakeGateway().apply { overlays = true },
            initial = FloatingSubtitleState(transcriptModule = true, floatModule = true, serviceStarted = true),
        )
        h.playback = PlaybackUiState(currentMediaId = "ep1", isPlaying = true)
        h.controller.tick()
        assertEquals(listOf("ep1"), h.ensured)
    }

    @Test fun tickNoopWhenNotEnabledOrServiceStopped() {
        val h = Harness(
            prefs = FakePrefs(moduleTranscript = true, moduleFloat = false),
            gateway = FakeGateway().apply { overlays = true },
            initial = FloatingSubtitleState(transcriptModule = true, floatModule = false, serviceStarted = true),
        )
        h.playback = PlaybackUiState(currentMediaId = "ep1", isPlaying = true)
        h.controller.tick()
        assertTrue(h.ensured.isEmpty())
    }

    @Test fun stopServiceOnlyStopsWhenStarted() {
        val gateway = FakeGateway().apply { overlays = true }
        val h = Harness(
            prefs = FakePrefs(moduleTranscript = true, moduleFloat = true),
            gateway = gateway,
            initial = FloatingSubtitleState(transcriptModule = true, floatModule = true, serviceStarted = false),
        )
        h.controller.stopService()
        assertEquals(1, gateway.stops)
        assertFalse(h.controller.state.serviceStarted)
    }
}
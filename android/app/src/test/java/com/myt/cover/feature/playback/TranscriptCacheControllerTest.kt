package com.myt.cover.feature.playback

import com.myt.cover.data.CacheInfo
import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptSource
import com.myt.cover.model.TranscriptUiState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TranscriptCacheControllerTest {
    private val ep = Episode(
        id = "ep1", showId = "show1", title = "第一集", dateLabel = "12-21",
        durationSec = 60, audioUrl = "https://example.com/ep1.mp3",
    )
    private val result = TranscriptResult(
        lines = listOf(TranscriptLine(0, 0.0, 2.0, "hello", "你好", emptyList())),
        source = TranscriptSource.REMOTE,
        note = "",
    )

    private class FakeGateway(var result: TranscriptResult?, var fail: Boolean = false) : TranscriptCacheGateway {
        var clearTranscriptCalls = 0
        var clearCoverCalls = 0
        var transcriptCache = CacheInfo(2, 2048L)
        var coverCache = CacheInfo(3, 4096L)
        override suspend fun loadTranscript(episode: Episode, force: Boolean): TranscriptResult? {
            if (fail) error("boom")
            return result
        }
        override fun transcriptCacheInfo(): CacheInfo = transcriptCache
        override fun coverCacheInfo(): CacheInfo = coverCache
        override suspend fun clearTranscriptCache() { clearTranscriptCalls++ }
        override suspend fun clearCoverCaches() { clearCoverCalls++ }
    }

    private class Harness(ep: Episode, result: TranscriptResult?) {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val gateway = FakeGateway(result)
        val states = mutableListOf<TranscriptCacheState>()
        val toasts = mutableListOf<String>()
        var clearedAsr = 0
        val controller = TranscriptCacheController(
            scope = scope,
            gateway = gateway,
            episodeById = { id -> ep.takeIf { it.id == id } },
            toast = { toasts += it },
            onClearAsrMemo = { clearedAsr++ },
            onChange = { states += it },
            io = Dispatchers.Unconfined,
        )
    }

    @Test fun loadSuccessThenEnsureDoesNotReload() {
        val h = Harness(ep, result)
        h.controller.loadTranscript("ep1")
        assertTrue(h.controller.state.transcriptState is TranscriptUiState.Ready)
        assertEquals("ep1", h.controller.state.episodeId)
        val before = h.states.size
        h.controller.ensureTranscript("ep1")
        assertEquals(before, h.states.size)
        h.scope.cancel()
    }

    @Test fun loadFailureBecomesErrorAndAsrReadyOverrides() {
        val h = Harness(ep, result)
        h.gateway.fail = true
        h.controller.loadTranscript("ep1")
        assertTrue(h.controller.state.transcriptState is TranscriptUiState.Error)
        h.controller.onAsrTranscriptReady("ep1", result)
        assertTrue(h.controller.state.transcriptState is TranscriptUiState.Ready)
        h.controller.onAsrTranscriptReady("other", result)
        assertTrue(h.controller.state.transcriptState is TranscriptUiState.Ready)
        h.scope.cancel()
    }

    @Test fun emptyResultWithoutSourceIsRealEmptyAndWithSourceIsError() {
        val empty = result.copy(lines = emptyList())
        val silent = ep.copy(transcriptUrl = null, transcriptAsset = null)
        val h1 = Harness(silent, empty)
        h1.controller.loadTranscript("ep1")
        assertTrue(h1.controller.state.transcriptState is TranscriptUiState.Ready)
        assertTrue((h1.controller.state.transcriptState as TranscriptUiState.Ready).result.lines.isEmpty())
        h1.scope.cancel()

        val remote = ep.copy(transcriptUrl = "https://raw.githubusercontent.com/a/b/data/ep1.json", transcriptAsset = null)
        val h2 = Harness(remote, empty)
        h2.controller.loadTranscript("ep1")
        val state = h2.controller.state.transcriptState
        assertTrue(state is TranscriptUiState.Error)
        assertEquals("文字稿加载失败", (state as TranscriptUiState.Error).message)
        h2.scope.cancel()
    }

    @Test fun refreshAndClearAllUpdateCacheInfoAndNotify() {
        val h = Harness(ep, result)
        h.controller.refreshCacheInfo()
        assertEquals(CacheInfo(2, 2048L), h.controller.state.transcriptCacheInfo)
        assertEquals(CacheInfo(3, 4096L), h.controller.state.coverCacheInfo)
        h.controller.clearAllCaches()
        assertEquals(1, h.gateway.clearTranscriptCalls)
        assertEquals(1, h.gateway.clearCoverCalls)
        assertEquals(1, h.clearedAsr)
        assertTrue(h.toasts.contains("缓存已清空"))
        assertTrue(h.controller.state.transcriptState is TranscriptUiState.Idle)
        h.scope.cancel()
    }
}

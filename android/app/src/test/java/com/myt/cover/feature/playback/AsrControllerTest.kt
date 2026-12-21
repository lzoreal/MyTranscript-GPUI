package com.myt.cover.feature.playback

import com.myt.cover.data.AsrProgress
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.coroutines.CoroutineContext

class AsrControllerTest {

    private val result = TranscriptResult(lines = emptyList(), source = TranscriptSource.ASR, note = "离线")

    private class FakeGateway : AsrGateway {
        var ready = false
        var size = 0L
        var downloadError: Throwable? = null
        var modelProgress = listOf(AsrProgress(0.5f, "下载中"), AsrProgress(0.8f, "解压中"))
        var downloadCount = 0
        var transcribeError: Throwable? = null
        var transcribeProgress = listOf(AsrProgress(0.4f, "识别中"))
        var transcribeCount = 0
        var transcribeResult = TranscriptResult(emptyList(), TranscriptSource.ASR, "")
        var deleted = 0
        val savedCaches = mutableListOf<String>()
        var hasCache = false
        var hasCacheQueries = 0

        override fun isModelReady(): Boolean = ready
        override fun modelSizeBytes(): Long = size
        override fun deleteModel() {
            deleted += 1
            ready = false
            size = 0L
        }
        override fun downloadModel(force: Boolean, onProgress: (AsrProgress) -> Unit) {
            downloadCount += 1
            modelProgress.forEach(onProgress)
            downloadError?.let { throw it }
        }
        override fun transcribe(audio: File, onProgress: (AsrProgress) -> Unit): TranscriptResult {
            transcribeCount += 1
            transcribeProgress.forEach(onProgress)
            transcribeError?.let { throw it }
            return transcribeResult
        }
        override suspend fun saveAsrCache(episodeId: String, result: TranscriptResult) {
            savedCaches += episodeId
        }
        override fun hasAsrCache(episodeId: String): Boolean {
            hasCacheQueries += 1
            return hasCache
        }
    }

    private class FakePrefs : AsrPrefs {
        override var modelConfirmed: Boolean = false
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) { queue.addLast(block) }
        fun runAll() { while (queue.isNotEmpty()) queue.removeFirst().run() }
    }

    private class InlineDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    private class Harness(queued: Boolean = false) {
        val inline = InlineDispatcher()
        val queue = QueueDispatcher()
        val scope = CoroutineScope(SupervisorJob() + if (queued) queue else inline)
        val gateway = FakeGateway()
        val prefs = FakePrefs()
        val toasts = mutableListOf<String>()
        val states = mutableListOf<AsrState>()
        val savedTranscripts = mutableListOf<String>()
        var audioFile: File? = null
        val controller = AsrController(
            scope = scope,
            gateway = gateway,
            prefs = prefs,
            io = inline,
            localDownloadFile = { audioFile },
            onTranscriptReady = { id, _ -> savedTranscripts += id },
            toast = { toasts += it },
            onChange = { states += it },
        )
        fun close() = scope.cancel()
    }

    @Test fun restoreSetsModelReadyAndSize() {
        val h = Harness()
        h.controller.restore(true, 12_000_000L)
        assertTrue(h.controller.state.modelReady)
        assertEquals(12_000_000L, h.controller.state.modelSize)
        h.close()
    }

    @Test fun downloadSuccessReportsProgressPersistsAndToasts() {
        val h = Harness()
        h.gateway.ready = true
        h.gateway.size = 10 * 1024 * 1024L
        h.controller.downloadModel()
        assertEquals(1, h.gateway.downloadCount)
        assertTrue(h.controller.state.modelReady)
        assertEquals(10 * 1024 * 1024L, h.controller.state.modelSize)
        assertNull(h.controller.state.modelFraction)
        assertEquals("", h.controller.state.modelStage)
        assertTrue(h.prefs.modelConfirmed)
        assertTrue(h.states.any { it.modelFraction == 0.5f && it.modelStage == "下载中" })
        assertTrue(h.states.any { it.modelFraction == 0.8f && it.modelStage == "解压中" })
        assertEquals("离线语音模型已就绪（约 10.0 MB）", h.toasts.last())
        h.close()
    }

    @Test fun downloadFailureRecordsErrorAndClearsProgress() {
        val h = Harness()
        h.gateway.downloadError = IllegalStateException("network")
        h.controller.downloadModel()
        assertNull(h.controller.state.modelFraction)
        assertEquals("", h.controller.state.modelStage)
        assertEquals("network", h.controller.state.modelError)
        assertEquals("模型下载失败：network", h.toasts.last())
        assertFalse(h.prefs.modelConfirmed)
        h.close()
    }

    @Test fun downloadDuplicateWhileActiveIsIgnored() {
        val h = Harness(queued = true)
        h.controller.downloadModel()
        h.controller.downloadModel()
        assertEquals("模型正在下载中…", h.toasts.last())
        h.queue.runAll()
        assertEquals(1, h.gateway.downloadCount)
        h.close()
    }

    @Test fun cancelModelDownloadClearsProgressAndToasts() {
        val h = Harness(queued = true)
        h.controller.downloadModel()
        assertTrue(h.controller.state.modelFraction != null)
        h.controller.cancelModelDownload()
        assertNull(h.controller.state.modelFraction)
        assertEquals("", h.controller.state.modelStage)
        assertEquals("已暂停模型下载（下次继续）", h.toasts.last())
        h.queue.runAll()
        assertEquals(0, h.gateway.downloadCount)
        h.close()
    }

    @Test fun deleteModelSuccessUpdatesStateAndPrefs() {
        val h = Harness()
        h.controller.restore(true, 100L)
        h.prefs.modelConfirmed = true
        h.controller.deleteModel()
        assertEquals(1, h.gateway.deleted)
        assertFalse(h.controller.state.modelReady)
        assertEquals(0L, h.controller.state.modelSize)
        assertFalse(h.prefs.modelConfirmed)
        assertFalse(h.controller.state.modelDeleting)
        assertEquals("已删除离线语音模型", h.toasts.last())
        h.close()
    }

    @Test fun deleteModelFailureRecordsErrorAndClearsDeleting() {
        val h = Harness()
        h.gateway.ready = true
        // FakeGateway.deleteModel 无异常入口时直接覆盖行为。
        val g = object : AsrGateway by h.gateway {
            override fun deleteModel() = throw IllegalStateException("disk")
        }
        val c = AsrController(
            scope = h.scope, gateway = g, prefs = h.prefs, io = h.inline,
            localDownloadFile = { null }, onTranscriptReady = { _, _ -> }, toast = { h.toasts += it },
            onChange = { h.states += it },
        )
        c.restore(true, 100L)
        c.deleteModel()
        assertEquals("disk", c.state.modelError)
        assertFalse(c.state.modelDeleting)
        assertEquals("删除模型失败：disk", h.toasts.last())
        h.close()
    }

    @Test fun transcribeRequiresReadyModelAndDownloadedAudio() {
        val h = Harness()
        h.controller.transcribeOffline("ep1")
        assertEquals("请先下载离线语音模型（约 42 MB）", h.toasts.last())
        h.controller.restore(true, 100L)
        h.controller.transcribeOffline("ep1")
        assertEquals("请先下载这一集；离线转写只读取本机已下载音频", h.toasts.last())
        assertEquals(0, h.gateway.transcribeCount)
        h.close()
    }

    @Test fun transcribeSuccessSavesCacheMarksTranscriptAndToasts() {
        val h = Harness()
        h.controller.restore(true, 100L)
        h.audioFile = File("/downloads/ep1.audio")
        h.gateway.transcribeResult = result
        h.controller.transcribeOffline("ep1")
        assertEquals(1, h.gateway.transcribeCount)
        assertTrue(h.states.any { it.episodeId == "ep1" && it.fraction == 0.4f && it.stage == "识别中" })
        assertEquals(listOf("ep1"), h.gateway.savedCaches)
        assertEquals(listOf("ep1"), h.savedTranscripts)
        assertNull(h.controller.state.episodeId)
        assertNull(h.controller.state.fraction)
        assertEquals("离线转写完成：0 句（仅英文）", h.toasts.last())
        assertEquals(0, h.gateway.hasCacheQueries)
        assertTrue(h.controller.hasAsrCache("ep1"))
        assertEquals(0, h.gateway.hasCacheQueries)
        h.close()
    }

    @Test fun transcribeFailureRecordsErrorAndClearsEpisode() {
        val h = Harness()
        h.controller.restore(true, 100L)
        h.audioFile = File("/downloads/ep1.audio")
        h.gateway.transcribeError = IllegalStateException("decode")
        h.controller.transcribeOffline("ep1")
        assertEquals("decode", h.controller.state.error)
        assertNull(h.controller.state.episodeId)
        assertNull(h.controller.state.fraction)
        assertEquals("离线转写失败：decode", h.toasts.last())
        h.close()
    }

    @Test fun cancelTranscribeClearsStateAndStopsJob() {
        val h = Harness(queued = true)
        h.controller.restore(true, 100L)
        h.audioFile = File("/downloads/ep1.audio")
        h.controller.transcribeOffline("ep1")
        assertTrue(h.controller.isAnyTranscribing())
        h.controller.cancelTranscribe()
        assertFalse(h.controller.isAnyTranscribing())
        assertNull(h.controller.state.episodeId)
        assertNull(h.controller.state.fraction)
        assertEquals("已取消离线转写", h.toasts.last())
        h.queue.runAll()
        assertEquals(0, h.gateway.transcribeCount)
        h.close()
    }

    @Test fun cacheMemoCanBeCleared() {
        val h = Harness()
        h.gateway.hasCache = true
        assertTrue(h.controller.hasAsrCache("ep1"))
        assertTrue(h.controller.hasAsrCache("ep1"))
        assertEquals(1, h.gateway.hasCacheQueries)
        h.controller.clearCacheMemo()
        assertTrue(h.controller.hasAsrCache("ep1"))
        assertEquals(2, h.gateway.hasCacheQueries)
        h.close()
    }

    @Test fun cancelAllStopsJobsAndClearsTransientState() {
        val h = Harness(queued = true)
        h.controller.restore(true, 100L)
        h.audioFile = File("/downloads/ep1.audio")
        h.controller.transcribeOffline("ep1")
        h.controller.downloadModel()
        h.controller.cancelAll()
        assertNull(h.controller.state.episodeId)
        assertNull(h.controller.state.modelFraction)
        h.queue.runAll()
        assertEquals(0, h.gateway.transcribeCount)
        assertEquals(0, h.gateway.downloadCount)
        h.close()
    }
}
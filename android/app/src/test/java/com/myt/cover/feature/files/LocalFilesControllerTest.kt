package com.myt.cover.feature.files

import com.myt.cover.data.AsrProgress
import com.myt.cover.data.LocalAudio
import com.myt.cover.data.RecordedAudio
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptSource
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlin.coroutines.CoroutineContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class LocalFilesControllerTest {

    private class FakeRecorderSession(
        override var liveActive: Boolean = false,
        var stopResult: RecordedAudio? = null,
        var failStart: Throwable? = null,
        override var lastError: String? = null,
    ) : LocalRecorderSession {
        var started = false
        var cancelled = false
        var onLiveText: ((String) -> Unit)? = null
        override fun start(onLiveText: (String) -> Unit) {
            failStart?.let { throw it }
            started = true
            this.onLiveText = onLiveText
        }
        override fun stop(): RecordedAudio? = stopResult
        override fun cancel() { cancelled = true }
    }

    private class FakeGateway : LocalFilesGateway {
        var nextImport = LocalImportOutcome(emptyList(), null)
        var importError: Throwable? = null
        var importedUris: List<String>? = null
        var importedKnownIds: Set<String>? = null

        var linkResult: LocalAudio? = null
        var linkError: Throwable? = null
        var downloadStarted: CountDownLatch? = null
        var downloadRelease: CountDownLatch? = null
        var downloadCalls = 0

        val recorder = FakeRecorderSession()
        var createRecorderError: Throwable? = null

        var deleteCalls = mutableListOf<LocalAudio>()
        var exists: (String) -> Boolean = { true }
        var modelReady = true
        var transcribeFailAt: String? = null
        var progressBeforeResult: AsrProgress? = null
        var savedTranscripts = mutableListOf<Pair<String, TranscriptResult>>()

        override fun importUris(uris: List<String>, knownIds: Set<String>, now: Long): LocalImportOutcome {
            importedUris = uris
            importedKnownIds = knownIds
            importError?.let { throw it }
            return nextImport
        }

        override fun downloadLink(raw: String, knownIds: Set<String>, now: Long): LocalAudio {
            downloadCalls += 1
            downloadStarted?.countDown()
            downloadRelease?.await(5, TimeUnit.SECONDS)
            linkError?.let { throw it }
            return linkResult ?: error("missing linkResult")
        }

        override fun createRecorder(): LocalRecorderSession {
            createRecorderError?.let { throw it }
            return recorder
        }

        override fun stopRecorder(session: LocalRecorderSession): RecordedAudio? = session.stop()

        override fun finalizeRecording(
            recorded: RecordedAudio,
            id: String,
            name: String,
            now: Long,
        ): LocalAudio = LocalAudio(
            id = id,
            name = name,
            audioPath = recorded.file.absolutePath,
            durationMs = recorded.durationMs,
            done = recorded.transcript != null,
            transcriptPath = if (recorded.transcript != null) "/tx/$id.json" else "",
            addedAt = now,
        )

        override fun deleteItem(item: LocalAudio) { deleteCalls.add(item) }

        override fun audioExists(path: String): Boolean = exists(path)

        override fun asrModelReady(): Boolean = modelReady

        override fun transcribe(audioPath: String, onProgress: (AsrProgress) -> Unit): TranscriptResult {
            progressBeforeResult?.let { onProgress(it) }
            if (audioPath == transcribeFailAt) throw IllegalStateException("boom")
            return TranscriptResult(emptyList(), TranscriptSource.ASR, "")
        }

        override fun saveTranscript(id: String, transcript: TranscriptResult): String {
            savedTranscripts.add(id to transcript)
            return "/tx/$id.json"
        }
    }

    private fun audio(id: String, done: Boolean = false) =
        LocalAudio(id, "$id.m4a", "/audio/$id.m4a", 1000L, done, if (done) "/tx/$id.json" else "", 1L)

    private class Harness(
        val gateway: FakeGateway = FakeGateway(),
        otherAsrBusy: () -> Boolean = { false },
    ) {
        private val inline = object : CoroutineDispatcher() {
            override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
        }
        val scope = CoroutineScope(SupervisorJob() + inline)
        val persisted = mutableListOf<List<LocalAudio>>()
        val toasts = mutableListOf<String>()
        val states = mutableListOf<LocalFilesState>()
        var nowMs = 1_000L
        var elapsedMs = 0L
        val controller = LocalFilesController(
            scope = scope,
            gateway = gateway,
            persist = { persisted.add(it) },
            io = inline,
            otherAsrBusy = otherAsrBusy,
            toast = { toasts.add(it) },
            onChange = { states.add(it) },
            now = { nowMs },
            elapsed = { elapsedMs },
        )
        fun close() = scope.cancel()
    }

    @Test fun restoreAndClearLinkError() {
        val h = Harness()
        val files = listOf(audio("a"))
        h.controller.restore(files)
        assertEquals(files, h.controller.state.files)
        h.controller.importLink("ftp://invalid")
        assertNotNull(h.controller.state.linkError)
        h.controller.clearLinkError()
        assertNull(h.controller.state.linkError)
        h.close()
    }

    @Test fun importUrisAddsFilesAndPersists() {
        val h = Harness()
        val added = listOf(audio("a"), audio("b"))
        h.gateway.nextImport = LocalImportOutcome(added, null)
        h.controller.importUris(listOf("content://x/1", "content://x/2"))
        assertEquals(listOf("content://x/1", "content://x/2"), h.gateway.importedUris)
        assertEquals(added, h.controller.state.files)
        assertEquals(listOf(added), h.persisted)
        assertEquals(listOf("已导入 2 个本地文件"), h.toasts)
        h.close()
    }

    @Test fun importUrisFailureKeepsExistingFilesAndReportsError() {
        val h = Harness()
        h.controller.restore(listOf(audio("old")))
        h.gateway.nextImport = LocalImportOutcome(emptyList(), "读取失败")
        h.controller.importUris(listOf("content://x/1"))
        assertEquals(listOf("old"), h.controller.state.files.map { it.id })
        assertTrue(h.persisted.isEmpty())
        assertEquals(listOf("导入失败：读取失败"), h.toasts)
        h.close()
    }

    @Test fun importLinkRejectsInvalidInputWithoutDownloading() {
        val h = Harness()
        var result: Boolean? = null
        h.controller.importLink("not a url") { result = it }
        assertEquals("请输入有效的 http/https 音频直链", h.controller.state.linkError)
        assertFalse(h.controller.state.linkImporting)
        assertEquals(false, result)
        assertEquals(0, h.gateway.downloadCalls)
        assertTrue(h.toasts.isEmpty())
        h.close()
    }

    @Test fun importLinkSuccessPersistsAndClearsBusy() {
        val h = Harness()
        val item = audio("linked")
        h.gateway.linkResult = item
        var result: Boolean? = null
        h.controller.importLink("https://example.com/a.mp3") { result = it }
        assertEquals(true, result)
        assertFalse(h.controller.state.linkImporting)
        assertNull(h.controller.state.linkError)
        assertEquals(listOf("linked"), h.controller.state.files.map { it.id })
        assertEquals(listOf(listOf(item)), h.persisted)
        assertEquals(listOf("已从链接导入：linked.m4a"), h.toasts)
        h.close()
    }

    @Test fun importLinkFailureReportsErrorAndClearsBusy() {
        val h = Harness()
        h.gateway.linkError = IllegalStateException("HTTP 500")
        var result: Boolean? = null
        h.controller.importLink("https://example.com/a.mp3") { result = it }
        assertEquals(false, result)
        assertFalse(h.controller.state.linkImporting)
        assertEquals("HTTP 500", h.controller.state.linkError)
        assertTrue(h.controller.state.files.isEmpty())
        assertTrue(h.persisted.isEmpty())
        assertEquals(listOf("导入失败：HTTP 500"), h.toasts)
        h.close()
    }

    @Test fun importLinkIgnoresSecondRequestWhileDownloading() {
        val h = Harness()
        h.gateway.linkResult = audio("linked")
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        h.gateway.downloadStarted = started
        h.gateway.downloadRelease = release
        var secondResult: Boolean? = null
        val worker = Thread { h.controller.importLink("https://example.com/a.mp3") }
        worker.start()
        assertTrue(started.await(5, TimeUnit.SECONDS))
        assertTrue(h.controller.state.linkImporting)
        h.controller.importLink("https://example.com/b.mp3") { secondResult = it }
        assertNull(secondResult)
        assertEquals(1, h.gateway.downloadCalls)
        release.countDown()
        worker.join(5000)
        assertEquals(1, h.controller.state.files.size)
        assertFalse(h.controller.state.linkImporting)
        h.close()
    }

    @Test fun removeDeletesFilesAndPersistsSnapshot() {
        val h = Harness()
        h.controller.restore(listOf(audio("a"), audio("b")))
        h.controller.remove("a")
        assertEquals(listOf("b"), h.controller.state.files.map { it.id })
        assertEquals(listOf("a"), h.gateway.deleteCalls.map { it.id })
        assertEquals(listOf(listOf("b")), h.persisted.map { list -> list.map { it.id } })
        assertEquals(listOf("已移除本地文件"), h.toasts)
        h.close()
    }

    @Test fun removeUnknownIdIsNoOp() {
        val h = Harness()
        h.controller.restore(listOf(audio("a")))
        h.controller.remove("missing")
        assertEquals(listOf("a"), h.controller.state.files.map { it.id })
        assertTrue(h.gateway.deleteCalls.isEmpty())
        assertTrue(h.toasts.isEmpty())
        h.close()
    }

    @Test fun transcribeRequiresModelAndIdleAsr() {
        val h = Harness()
        h.controller.restore(listOf(audio("a")))
        h.gateway.modelReady = false
        h.controller.transcribeAll()
        assertEquals(listOf("请先下载离线语音模型（约 42 MB），可在 设置 → 本地模型 下载"), h.toasts)
        assertFalse(h.controller.state.batchRunning)

        val busy = Harness(otherAsrBusy = { true })
        busy.controller.restore(listOf(audio("a")))
        busy.controller.transcribeAll()
        assertEquals(listOf("正在转写中，请稍候…"), busy.toasts)
        assertFalse(busy.controller.state.batchRunning)
        h.close()
        busy.close()
    }

    @Test fun transcribeHandlesEmptyAndAllDoneLists() {
        val h = Harness()
        h.controller.transcribeAll()
        assertEquals(listOf("还没有导入本地文件"), h.toasts)
        h.controller.restore(listOf(audio("a", done = true)))
        h.controller.transcribeAll()
        assertEquals(listOf("还没有导入本地文件", "本地文件都已转写"), h.toasts)
        assertTrue(h.persisted.isEmpty())
        h.close()
    }

    @Test fun transcribeAllUpdatesProgressAndPersistsEachFile() {
        val h = Harness()
        h.controller.restore(listOf(audio("a"), audio("b", done = true), audio("c")))
        h.gateway.progressBeforeResult = AsrProgress(0.5f, "识别中")
        h.controller.transcribeAll()
        assertEquals(listOf("a", "c"), h.gateway.savedTranscripts.map { it.first })
        assertEquals(2, h.persisted.size)
        assertTrue(h.controller.state.files.all { it.done })
        assertEquals("/tx/a.json", h.controller.state.files.first { it.id == "a" }.transcriptPath)
        assertFalse(h.controller.state.batchRunning)
        assertNull(h.controller.state.activeId)
        assertNull(h.controller.state.batchFraction)
        assertEquals("", h.controller.state.batchStage)
        assertEquals(listOf("本地转写完成：2 个文件"), h.toasts)
        assertTrue(
            h.states.any {
                it.batchRunning && it.activeId == "a" && it.batchFraction == 0.5f && it.batchStage == "a.m4a · 识别中"
            }
        )
        h.close()
    }

    @Test fun transcribePartialFailureKeepsCompletedAndClearsRunning() {
        val h = Harness()
        h.controller.restore(listOf(audio("a"), audio("b"), audio("c")))
        h.gateway.transcribeFailAt = "/audio/b.m4a"
        h.controller.transcribeAll()
        assertEquals(listOf("a"), h.gateway.savedTranscripts.map { it.first })
        val byId = h.controller.state.files.associateBy { it.id }
        assertTrue(byId.getValue("a").done)
        assertFalse(byId.getValue("b").done)
        assertFalse(byId.getValue("c").done)
        assertFalse(h.controller.state.batchRunning)
        assertNull(h.controller.state.activeId)
        assertEquals(listOf("已转写 1 个，下一个失败：boom"), h.toasts)
        h.close()
    }

    @Test fun cancelTranscribeClearsBatchState() {
        val h = Harness()
        h.controller.restore(listOf(audio("a")))
        h.controller.cancelTranscribe()
        assertFalse(h.controller.state.batchRunning)
        assertNull(h.controller.state.activeId)
        assertNull(h.controller.state.batchFraction)
        assertEquals("", h.controller.state.batchStage)
        assertEquals(listOf("已取消本地转写"), h.toasts)
        h.close()
    }

    @Test fun recordingStartLiveTextStopSavesTranscript() {
        val h = Harness()
        val transcript = TranscriptResult(emptyList(), TranscriptSource.ASR, "")
        h.gateway.recorder.liveActive = true
        h.gateway.recorder.stopResult = RecordedAudio(File("/tmp/rec.wav"), 12345L, transcript)
        h.controller.startRecording()
        assertTrue(h.gateway.recorder.started)
        assertTrue(h.controller.state.recording)
        assertTrue(h.controller.state.recordLiveActive)
        assertEquals("", h.controller.state.recordLiveText)

        h.elapsedMs = 2500L
        h.gateway.recorder.onLiveText?.invoke("正在说话")
        assertEquals("正在说话", h.controller.state.recordLiveText)
        assertTrue(h.states.any { it.recordLiveText == "正在说话" })

        h.controller.stopRecording()
        assertFalse(h.controller.state.recording)
        assertFalse(h.controller.state.recordSaving)
        assertEquals("", h.controller.state.recordLiveText)
        assertEquals(1, h.controller.state.files.size)
        val item = h.controller.state.files.single()
        assertTrue(item.done)
        assertEquals("/tx/${item.id}.json", item.transcriptPath)
        assertEquals(12345L, item.durationMs)
        assertEquals(1, h.persisted.size)
        assertTrue(h.toasts.single().startsWith("录音已保存并完成转写：录音 "))
        h.close()
    }

    @Test fun recordingStartFailureReportsError() {
        val h = Harness()
        h.gateway.recorder.failStart = IllegalStateException("mic denied")
        h.controller.startRecording()
        assertFalse(h.controller.state.recording)
        assertTrue(h.gateway.recorder.cancelled)
        assertEquals(listOf("无法开始录音：mic denied"), h.toasts)
        h.close()
    }

    @Test fun recordingStopWithoutAudioReportsError() {
        val h = Harness()
        h.gateway.recorder.stopResult = null
        h.gateway.recorder.lastError = "没有采集到音频"
        h.controller.startRecording()
        h.controller.stopRecording()
        assertFalse(h.controller.state.recording)
        assertFalse(h.controller.state.recordSaving)
        assertEquals("", h.controller.state.recordLiveText)
        assertTrue(h.controller.state.files.isEmpty())
        assertEquals(listOf("录音失败：没有采集到音频"), h.toasts)
        h.close()
    }

    @Test fun cancelRecordingCancelsSessionAndResetsState() {
        val h = Harness()
        h.controller.startRecording()
        h.controller.cancelRecording()
        assertTrue(h.gateway.recorder.cancelled)
        assertFalse(h.controller.state.recording)
        assertEquals(0L, h.controller.state.recordElapsedMs)
        assertEquals("", h.controller.state.recordLiveText)
        assertFalse(h.controller.state.recordLiveActive)
        assertEquals(listOf("已取消录音"), h.toasts)
        h.close()
    }

    @Test fun cancelActiveWorkCancelsRecorderAndStopsFutureStop() {
        val h = Harness()
        h.controller.startRecording()
        h.controller.cancelActiveWork()
        assertTrue(h.gateway.recorder.cancelled)
        // 控制器已释放录音会话，后续 stop 应为空操作。
        h.controller.stopRecording()
        assertTrue(h.controller.state.files.isEmpty())
        h.close()
    }
}
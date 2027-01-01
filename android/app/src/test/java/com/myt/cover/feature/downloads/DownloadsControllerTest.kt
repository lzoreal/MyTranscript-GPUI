package com.myt.cover.feature.downloads

import com.myt.cover.data.DownloadTask
import com.myt.cover.model.Episode
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

class DownloadsControllerTest {

    companion object {
        private fun episode(
            id: String,
            audio: String? = "https://example.com/$id.mp3",
            transcriptUrl: String? = null,
        ) = Episode(
            id = id,
            showId = "s1",
            title = "Title-$id",
            dateLabel = "12-21",
            durationSec = 60,
            audioUrl = audio,
            transcriptUrl = transcriptUrl,
        )
    }

    private fun task(id: String) = DownloadTask(
        episodeId = id,
        url = "https://example.com/$id.mp3",
        title = "Title-$id",
        showName = "Show",
        createdAt = 1L,
    )

    private class FakeGateway : DownloadsGateway {
        var snapshot = DownloadsSnapshot()
        var behavior: (DownloadTask, (Float) -> Unit) -> Unit = { task, cb ->
            cb(0.5f)
            cb(0.8f)
            cb(0.3f)
            snapshot = DownloadsSnapshot(setOf(task.episodeId), mapOf(task.episodeId to 100L))
        }
        val downloads = mutableListOf<DownloadTask>()
        var pending = mutableListOf<DownloadTask>()
        val deleted = mutableListOf<String>()
        var orphanDeletes = 0

        override fun scan(): DownloadsSnapshot = snapshot
        override fun download(task: DownloadTask, onProgress: (Float) -> Unit) {
            downloads.add(task)
            behavior(task, onProgress)
        }
        override fun pendingTasks(): List<DownloadTask> = pending
        override fun delete(episodeId: String) {
            deleted.add(episodeId)
            snapshot = snapshot.copy(
                ids = snapshot.ids - episodeId,
                sizes = snapshot.sizes - episodeId,
            )
            pending = pending.filterNot { it.episodeId == episodeId }.toMutableList()
        }
        override fun deleteOrphanParts() { orphanDeletes += 1 }
        override fun filePath(episodeId: String): String = "/downloads/$episodeId.audio"
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.addLast(block)
        }
        fun runAll() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
        fun runNext(): Boolean {
            if (queue.isEmpty()) return false
            queue.removeFirst().run()
            return true
        }
    }

    private class InlineDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    private class Harness(
        queued: Boolean = false,
        ioQueued: Boolean = false,
    ) {
        val inline = InlineDispatcher()
        val queue = QueueDispatcher()
        val scopeDispatcher: CoroutineDispatcher = if (queued) queue else inline
        val scope = CoroutineScope(SupervisorJob() + scopeDispatcher)
        val gateway = FakeGateway()
        val toasts = mutableListOf<String>()
        val states = mutableListOf<DownloadsState>()
        val ensured = mutableListOf<Episode>()
        val episodes = linkedMapOf(
            "ep1" to episode("ep1", transcriptUrl = "https://example.com/ep1.tx"),
            "ep2" to episode("ep2"),
            "ep3" to episode("ep3"),
            "a" to episode("a"),
            "b" to episode("b"),
            "c" to episode("c"),
        )
        private fun episode(id: String, transcriptUrl: String? = null) =
            DownloadsControllerTest.episode(id, transcriptUrl = transcriptUrl)
        var wifiOnly = false
        var unmetered = true
        var transcriptFlag = false
        val controller = DownloadsController(
            scope = scope,
            gateway = gateway,
            io = if (ioQueued) queue else inline,
            wifiOnly = { wifiOnly },
            onUnmetered = { unmetered },
            downloadTranscript = { transcriptFlag },
            episodeById = { episodes[it] },
            showNameOf = { "ShowName" },
            ensureTranscript = { ensured.add(it) },
            toast = { toasts.add(it) },
            onChange = { states.add(it) },
            now = { 777L },
        )
        fun close() = scope.cancel()
    }

    @Test fun restoreDerivesDownloadedQueriesAndLocalPath() {
        val h = Harness()
        h.controller.restore(DownloadsSnapshot(setOf("ep1", "zero"), mapOf("ep1" to 100L, "zero" to 0L)))
        assertTrue(h.controller.isDownloaded("ep1"))
        assertFalse(h.controller.isDownloaded("ep2"))
        assertEquals(100L, h.controller.downloadedBytes("ep1"))
        assertEquals(100L, h.controller.downloadedTotalBytes())
        assertEquals("/downloads/ep1.audio", h.controller.localFilePath("ep1"))
        assertNull(h.controller.localFilePath("zero"))
        assertNull(h.controller.localFilePath("ep2"))
        h.close()
    }

    @Test fun startDownloadRejectsNoAudioWifiAndAlreadyDownloaded() {
        val h = Harness()
        h.controller.startDownload(episode("x", audio = null))
        assertEquals("该单集没有可下载的音频或视频地址", h.toasts.last())
        h.wifiOnly = true
        h.unmetered = false
        h.controller.startDownload(episode("ep2"))
        assertEquals("已开启只在 Wi-Fi 下下载，请连接 Wi-Fi 后重试", h.toasts.last())
        h.wifiOnly = false
        h.unmetered = true
        h.controller.restore(DownloadsSnapshot(setOf("ep2"), mapOf("ep2" to 10L)))
        h.controller.startDownload(episode("ep2"))
        assertEquals("已下载这一集", h.toasts.last())
        assertTrue(h.gateway.downloads.isEmpty())
        h.close()
    }

    @Test fun startDownloadWifiCheckAllowsUnmeteredEvenWhenWifiOnly() {
        val h = Harness()
        h.wifiOnly = true
        h.unmetered = true
        h.controller.startDownload(episode("ep2"))
        assertEquals(1, h.gateway.downloads.size)
        assertEquals(listOf("已下载：Title-ep2"), h.toasts)
        h.close()
    }

    @Test fun startDownloadSuccessUpdatesProgressSnapshotAndTranscript() {
        val h = Harness()
        h.transcriptFlag = true
        h.controller.startDownload(episode("ep1", transcriptUrl = "https://example.com/ep1.tx"))
        val task = h.gateway.downloads.single()
        assertEquals("ep1", task.episodeId)
        assertEquals("ShowName", task.showName)
        assertEquals(777L, task.createdAt)
        assertTrue(h.controller.isDownloaded("ep1"))
        assertEquals(100L, h.controller.downloadedBytes("ep1"))
        assertNull(h.controller.downloadFraction("ep1"))
        assertEquals(listOf("ep1"), h.ensured.map { it.id })
        assertEquals(listOf("已下载：Title-ep1"), h.toasts)
        assertTrue(h.states.any { it.progress["ep1"] == 0.5f })
        assertTrue(h.states.any { it.progress["ep1"] == 0.8f })
        assertFalse(h.states.any { it.progress["ep1"] == 0.3f })
        h.close()
    }

    @Test fun startDownloadSkipsTranscriptWhenFlagOffOrMissingUrl() {
        val off = Harness()
        off.transcriptFlag = false
        off.controller.startDownload(episode("ep1", transcriptUrl = "https://example.com/ep1.tx"))
        assertTrue(off.ensured.isEmpty())
        off.close()

        val missing = Harness()
        missing.transcriptFlag = true
        missing.controller.startDownload(episode("ep2", transcriptUrl = null))
        assertTrue(missing.ensured.isEmpty())
        missing.close()
    }

    @Test fun downloadFailureClearsProgressAndAllowsRetry() {
        val h = Harness()
        h.gateway.behavior = { _, _ -> throw IllegalStateException("HTTP 500") }
        h.controller.startDownload(episode("ep2"))
        assertEquals(listOf("下载失败：HTTP 500"), h.toasts)
        assertNull(h.controller.downloadFraction("ep2"))
        assertFalse(h.controller.isDownloaded("ep2"))
        h.gateway.behavior = { task, cb ->
            cb(1f)
            h.gateway.snapshot = DownloadsSnapshot(setOf(task.episodeId), mapOf(task.episodeId to 50L))
        }
        h.controller.startDownload(episode("ep2"))
        assertEquals(2, h.gateway.downloads.size)
        assertEquals(listOf("下载失败：HTTP 500", "已下载：Title-ep2"), h.toasts)
        assertTrue(h.controller.isDownloaded("ep2"))
        h.close()
    }

    @Test fun duplicateActiveDownloadIsIgnored() {
        val h = Harness(queued = true)
        h.controller.startDownload(episode("ep2"))
        assertTrue(h.controller.downloadFraction("ep2") != null)
        h.controller.startDownload(episode("ep2"))
        assertEquals(listOf("正在下载这一集…"), h.toasts)
        assertTrue(h.gateway.downloads.isEmpty())
        h.controller.cancelAll()
        h.queue.runAll()
        assertTrue(h.gateway.downloads.isEmpty())
        h.close()
    }

    @Test fun cancelDownloadDeletesAndRefreshesSnapshot() {
        val h = Harness(queued = true)
        h.controller.restore(DownloadsSnapshot(setOf("ep1"), mapOf("ep1" to 100L)))
        h.controller.cancelDownload("ep1")
        assertEquals(listOf("已取消下载"), h.toasts)
        assertNull(h.controller.downloadFraction("ep1"))
        h.queue.runAll()
        assertEquals(listOf("ep1"), h.gateway.deleted)
        assertFalse(h.controller.isDownloaded("ep1"))
        assertEquals(0L, h.controller.downloadedTotalBytes())
        h.close()
    }

    @Test fun deleteDownloadDeletesAndRefreshesSnapshot() {
        val h = Harness(queued = true)
        h.controller.restore(DownloadsSnapshot(setOf("ep1"), mapOf("ep1" to 100L)))
        h.controller.deleteDownload("ep1")
        assertEquals(listOf("已删除下载"), h.toasts)
        h.queue.runAll()
        assertEquals(listOf("ep1"), h.gateway.deleted)
        assertFalse(h.controller.isDownloaded("ep1"))
        h.close()
    }

    @Test fun cancelAllClearsActiveJobsAndProgress() {
        val h = Harness(queued = true)
        h.controller.startDownload(episode("ep2"))
        assertTrue(h.controller.downloadFraction("ep2") != null)
        h.controller.cancelAll()
        assertNull(h.controller.downloadFraction("ep2"))
        h.queue.runAll()
        assertTrue(h.gateway.downloads.isEmpty())
        h.close()
    }

    @Test fun clearDownloadsDeletesDownloadedActiveAndPendingIds() {
        val h = Harness()
        h.controller.restore(DownloadsSnapshot(setOf("a", "b"), mapOf("a" to 1L, "b" to 2L)))
        h.gateway.snapshot = DownloadsSnapshot(setOf("a", "b"), mapOf("a" to 1L, "b" to 2L))
        h.gateway.pending = mutableListOf(task("c"), task("a"))
        h.controller.clearDownloads()
        assertEquals(setOf("a", "b", "c"), h.gateway.deleted.toSet())
        assertEquals(3, h.gateway.deleted.size)
        assertTrue(h.controller.state.downloadedIds.isEmpty())
        assertEquals(listOf("已删除全部下载"), h.toasts)
        h.close()
    }

    @Test fun resumePendingRestoresEligibleTasksOnceAndCleansOrphans() {
        val h = Harness()
        h.gateway.pending = mutableListOf(task("ep1"), task("missing"))
        runBlocking { h.controller.resumePending() }
        assertEquals(listOf("ep1"), h.gateway.downloads.map { it.episodeId })
        assertEquals(listOf("继续未完成的下载：Title-ep1", "已下载：Title-ep1"), h.toasts)
        assertEquals(1, h.gateway.orphanDeletes)
        assertTrue(h.controller.isDownloaded("ep1"))
        runBlocking { h.controller.resumePending() }
        assertEquals(1, h.gateway.downloads.size)
        assertEquals(2, h.gateway.orphanDeletes)
        h.close()
    }

    @Test fun resumePendingSkipsDownloadedEpisodes() {
        val h = Harness()
        h.controller.restore(DownloadsSnapshot(setOf("ep1"), mapOf("ep1" to 10L)))
        h.gateway.pending = mutableListOf(task("ep1"))
        runBlocking { h.controller.resumePending() }
        assertTrue(h.gateway.downloads.isEmpty())
        assertEquals(1, h.gateway.orphanDeletes)
        h.close()
    }

    @Test fun localFilePathOnlyForNonZeroCompletedFiles() {
        val h = Harness()
        h.controller.restore(DownloadsSnapshot(setOf("zero"), mapOf("zero" to 0L)))
        assertNull(h.controller.localFilePath("zero"))
        h.controller.restore(DownloadsSnapshot(setOf("zero"), mapOf("zero" to 3L)))
        assertEquals("/downloads/zero.audio", h.controller.localFilePath("zero"))
        h.close()
    }

    @Test fun cancelThenImmediateRedownloadWaitsForCleanupAndOldTaskDoesNotClobberNew() {
        val h = Harness(queued = true, ioQueued = true)
        var calls = 0
        h.gateway.behavior = { task, cb ->
            calls += 1
            if (calls == 1) {
                cb(0.4f)
            } else {
                cb(1f)
                h.gateway.snapshot = DownloadsSnapshot(setOf(task.episodeId), mapOf(task.episodeId to 100L))
            }
        }
        h.controller.startDownload(episode("ep2"))
        // 跑到第一次下载已落完分片、旧任务尚未收尾（scan/完成）的位置。
        var guard = 0
        while (h.gateway.downloads.isEmpty() && guard++ < 100) h.queue.runNext()
        assertEquals(1, h.gateway.downloads.size)

        // 取消的清理尚未执行时立刻重新下载同一集。
        h.controller.cancelDownload("ep2")
        h.controller.startDownload(episode("ep2"))
        assertTrue(h.controller.downloadFraction("ep2") != null)

        // 一路跑到第一次取消的删除真正执行：此时旧任务早已走完取消收尾。
        guard = 0
        while (!h.gateway.deleted.contains("ep2") && guard++ < 200) h.queue.runNext()
        assertTrue(h.gateway.deleted.contains("ep2"))
        // 旧任务的取消收尾不得清掉新任务的进度。
        assertTrue(h.controller.downloadFraction("ep2") != null)

        // 新任务仍归 jobs 管：此时取消它，队列里剩余的新任务启动块不得真正发起第二次下载。
        h.controller.cancelDownload("ep2")
        h.queue.runAll()
        assertEquals(1, h.gateway.downloads.size)
        assertNull(h.controller.downloadFraction("ep2"))
        assertFalse(h.controller.isDownloaded("ep2"))
        h.close()
    }
}
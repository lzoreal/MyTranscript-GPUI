package com.myt.cover.feature.downloads

import com.myt.cover.data.DownloadNetworkRules
import com.myt.cover.data.DownloadTask
import com.myt.cover.model.Episode
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext

data class DownloadsSnapshot(
    val ids: Set<String> = emptySet(),
    val sizes: Map<String, Long> = emptyMap(),
)

data class DownloadsState(
    val downloadedIds: Set<String> = emptySet(),
    val downloadedSizes: Map<String, Long> = emptyMap(),
    val progress: Map<String, Float> = emptyMap(),
)

/**
 * 下载平台端口：仓库扫描、阻塞下载（支持续传）、删除与任务恢复。
 * 由 [DownloadsController] 统一切到 IO 调度器并管理取消。
 */
interface DownloadsGateway {
    fun scan(): DownloadsSnapshot
    fun download(task: DownloadTask, onProgress: (Float) -> Unit)
    fun pendingTasks(): List<DownloadTask>
    fun delete(episodeId: String)
    fun deleteOrphanParts()
    fun filePath(episodeId: String): String
}

/**
 * 离线下载状态机：任务去重、Wi-Fi 限制、进度合并、落盘后刷新快照、取消/删除/清理与跨进程续传。
 */
class DownloadsController(
    private val scope: CoroutineScope,
    private val gateway: DownloadsGateway,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val wifiOnly: () -> Boolean = { false },
    private val onUnmetered: () -> Boolean = { true },
    private val downloadTranscript: () -> Boolean = { false },
    private val episodeById: (String) -> Episode? = { null },
    private val showNameOf: (String) -> String = { "" },
    private val ensureTranscript: suspend (Episode) -> Unit = {},
    private val toast: (String) -> Unit = {},
    private val onChange: (DownloadsState) -> Unit = {},
    private val now: () -> Long = System::currentTimeMillis,
) {
    var state = DownloadsState()
        private set(value) {
            field = value
            onChange(value)
        }

    private val jobs = HashMap<String, Job>()
    private val resumed = HashSet<String>()

    fun restore(snapshot: DownloadsSnapshot) {
        state = state.copy(
            downloadedIds = snapshot.ids,
            downloadedSizes = snapshot.sizes,
        )
    }

    fun isDownloaded(episodeId: String): Boolean = episodeId in state.downloadedIds

    fun downloadFraction(episodeId: String): Float? = state.progress[episodeId]

    fun downloadedBytes(episodeId: String): Long = state.downloadedSizes[episodeId] ?: 0L

    fun downloadedTotalBytes(): Long = state.downloadedSizes.values.sum()

    /** 只有下载完成且文件非空时才返回本地路径，避免播放器切到 0 字节半成品。 */
    fun localFilePath(episodeId: String): String? =
        if (isDownloaded(episodeId) && (state.downloadedSizes[episodeId] ?: 0L) > 0L) {
            gateway.filePath(episodeId)
        } else {
            null
        }

    fun startDownload(episode: Episode) {
        if (!episode.hasAudio) {
            toast("该单集没有可下载的音频或视频地址")
            return
        }
        if (DownloadNetworkRules.shouldBlock(wifiOnly(), onUnmetered())) {
            toast("已开启只在 Wi-Fi 下下载，请连接 Wi-Fi 后重试")
            return
        }
        if (isDownloaded(episode.id)) {
            toast("已下载这一集")
            return
        }
        if (jobs[episode.id]?.isActive == true) {
            toast("正在下载这一集…")
            return
        }
        val url = episode.playableUrl ?: return
        val task = DownloadTask(
            episodeId = episode.id,
            url = url,
            title = episode.title,
            showName = showNameOf(episode.showId),
            createdAt = now(),
        )
        startDownloadInternal(episode.id, task)
    }

    private fun startDownloadInternal(episodeId: String, task: DownloadTask) {
        if (jobs[episodeId]?.isActive == true) return
        state = state.copy(
            progress = state.progress + (episodeId to (state.progress[episodeId] ?: 0f)),
        )
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                runInterruptible(io) {
                    gateway.download(task) { fraction ->
                        scope.launch {
                            val current = state.progress[episodeId] ?: return@launch
                            if (fraction > current) {
                                state = state.copy(
                                    progress = state.progress + (episodeId to fraction.coerceIn(0f, 1f)),
                                )
                            }
                        }
                    }
                }
                val snapshot = withContext(io) { gateway.scan() }
                state = state.copy(
                    downloadedIds = snapshot.ids,
                    downloadedSizes = snapshot.sizes,
                    progress = state.progress - episodeId,
                )
                // 下载完成后顺带把在线文字稿落盘，离线也能读；内置/离线 ASR 稿本就可离线读取。
                episodeById(episodeId)?.let { ep ->
                    if (downloadTranscript() && (!ep.transcriptAsset.isNullOrBlank() || !ep.transcriptUrl.isNullOrBlank())) {
                        runCatching { ensureTranscript(ep) }
                    }
                }
                toast("已下载：${task.title}")
            } catch (c: CancellationException) {
                state = state.copy(progress = state.progress - episodeId)
                throw c
            } catch (t: Throwable) {
                state = state.copy(progress = state.progress - episodeId)
                toast("下载失败：${t.message ?: t.javaClass.simpleName}")
            } finally {
                jobs.remove(episodeId)
            }
        }
        jobs[episodeId] = job
        job.start()
    }

    /** 启动时（以及外部 RSS 加载完成后）恢复未完成任务，自动续传 .part。 */
    suspend fun resumePending() {
        val tasks = withContext(io) {
            runCatching { gateway.pendingTasks() }.getOrDefault(emptyList())
        }
        for (task in tasks) {
            if (task.episodeId in resumed) continue
            val ep = episodeById(task.episodeId) ?: continue
            if (!ep.hasAudio || isDownloaded(task.episodeId)) continue
            resumed.add(task.episodeId)
            if (jobs[task.episodeId]?.isActive == true) continue
            toast("继续未完成的下载：${task.title}")
            startDownloadInternal(task.episodeId, task)
        }
        withContext(io) { runCatching { gateway.deleteOrphanParts() } }
    }

    fun cancelDownload(episodeId: String) {
        jobs.remove(episodeId)?.cancel()
        state = state.copy(progress = state.progress - episodeId)
        resumed.remove(episodeId)
        scope.launch {
            withContext(io) { runCatching { gateway.delete(episodeId) } }
            val snapshot = withContext(io) { gateway.scan() }
            state = state.copy(
                downloadedIds = snapshot.ids,
                downloadedSizes = snapshot.sizes,
            )
        }
        toast("已取消下载")
    }

    fun deleteDownload(episodeId: String) {
        jobs.remove(episodeId)?.cancel()
        state = state.copy(progress = state.progress - episodeId)
        resumed.remove(episodeId)
        scope.launch {
            withContext(io) { runCatching { gateway.delete(episodeId) } }
            val snapshot = withContext(io) { gateway.scan() }
            state = state.copy(
                downloadedIds = snapshot.ids,
                downloadedSizes = snapshot.sizes,
            )
        }
        toast("已删除下载")
    }

    fun clearDownloads() {
        val active = jobs.keys.toList()
        active.forEach { jobs.remove(it)?.cancel() }
        val idsToDelete = state.downloadedIds + active
        state = state.copy(progress = emptyMap())
        resumed.clear()
        scope.launch {
            withContext(io) {
                val pending = runCatching { gateway.pendingTasks().map { it.episodeId } }.getOrDefault(emptyList())
                (idsToDelete + pending).distinct().forEach { runCatching { gateway.delete(it) } }
            }
            val snapshot = withContext(io) { gateway.scan() }
            state = state.copy(
                downloadedIds = snapshot.ids,
                downloadedSizes = snapshot.sizes,
            )
            toast("已删除全部下载")
        }
    }

    /** 清除本地数据 / ViewModel 销毁时取消全部在飞任务并清空进度镜像。 */
    fun cancelAll() {
        jobs.keys.toList().forEach { jobs.remove(it)?.cancel() }
        state = state.copy(progress = emptyMap())
        resumed.clear()
    }
}
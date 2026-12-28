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
 *
 * 并发约定：
 * - 每次下载持有 token；被取消/取代的旧任务不再改 progress、不清 busy、不删新任务的 jobs 引用；
 * - 取消/删除的落盘清理会先等旧任务真正退出再删文件，新任务则先等该清理结束再写 .part，
 *   因此「取消后立刻重新下载」不会出现旧清理删掉新文件或旧任务误删新任务引用的竞态。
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
    private val tokens = HashMap<String, Any>()
    private val pendingDeletes = HashMap<String, Job>()
    private var clearJob: Job? = null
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
        val token = Any()
        tokens[episodeId] = token
        state = state.copy(
            progress = state.progress + (episodeId to (state.progress[episodeId] ?: 0f)),
        )
        lateinit var job: Job
        job = scope.launch(start = CoroutineStart.LAZY) {
            // 先等同一集的取消/删除清理与「清空全部」结束，避免新下载的 .part 被旧清理删掉。
            pendingDeletes[episodeId]?.join()
            clearJob?.join()
            try {
                runInterruptible(io) {
                    gateway.download(task) { fraction ->
                        scope.launch {
                            if (tokens[episodeId] !== token) return@launch
                            val current = state.progress[episodeId] ?: return@launch
                            if (fraction > current) {
                                state = state.copy(
                                    progress = state.progress + (episodeId to fraction.coerceIn(0f, 1f)),
                                )
                            }
                        }
                    }
                }
                if (tokens[episodeId] !== token) return@launch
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
                if (tokens[episodeId] === token) state = state.copy(progress = state.progress - episodeId)
                throw c
            } catch (t: Throwable) {
                if (tokens[episodeId] === token) {
                    state = state.copy(progress = state.progress - episodeId)
                    toast("下载失败：${t.message ?: t.javaClass.simpleName}")
                }
            } finally {
                if (tokens[episodeId] === token) tokens.remove(episodeId)
                if (jobs[episodeId] === job) jobs.remove(episodeId)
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
        val previous = cancelActive(episodeId)
        state = state.copy(progress = state.progress - episodeId)
        resumed.remove(episodeId)
        scheduleDelete(episodeId, previous)
        toast("已取消下载")
    }

    fun deleteDownload(episodeId: String, silent: Boolean = false) {
        val previous = cancelActive(episodeId)
        state = state.copy(progress = state.progress - episodeId)
        resumed.remove(episodeId)
        scheduleDelete(episodeId, previous)
        if (!silent) toast("已删除下载")
    }

    private fun cancelActive(episodeId: String): Job? {
        tokens.remove(episodeId)
        val previous = jobs.remove(episodeId)
        previous?.cancel()
        return previous
    }

    /** 等旧任务退出 → 删文件 → 刷新快照；期间新下载会 join 该清理，不会抢跑写盘。 */
    private fun scheduleDelete(episodeId: String, previous: Job?) {
        val cleanup = scope.launch {
            previous?.join()
            withContext(io) { runCatching { gateway.delete(episodeId) } }
            val snapshot = withContext(io) { gateway.scan() }
            state = state.copy(
                downloadedIds = snapshot.ids,
                downloadedSizes = snapshot.sizes,
            )
        }
        pendingDeletes[episodeId] = cleanup
        scope.launch {
            cleanup.join()
            if (pendingDeletes[episodeId] === cleanup) pendingDeletes.remove(episodeId)
        }
    }

    fun clearDownloads() {
        val active = jobs.keys.toList()
        val cancelled = mutableListOf<Job>()
        active.forEach { id ->
            tokens.remove(id)
            jobs.remove(id)?.let { job ->
                job.cancel()
                cancelled += job
            }
        }
        val idsToDelete = state.downloadedIds + active
        state = state.copy(progress = emptyMap())
        resumed.clear()
        val job = scope.launch {
            cancelled.forEach { it.join() }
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
        clearJob = job
        scope.launch {
            job.join()
            if (clearJob === job) clearJob = null
        }
    }

    /** 清除本地数据 / ViewModel 销毁时取消全部在飞任务并清空进度镜像。 */
    fun cancelAll() {
        jobs.keys.toList().forEach { id ->
            tokens.remove(id)
            jobs.remove(id)?.cancel()
        }
        state = state.copy(progress = emptyMap())
        resumed.clear()
    }
}
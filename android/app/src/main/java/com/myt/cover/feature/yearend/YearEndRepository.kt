package com.myt.cover.feature.yearend

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** 年度档案远程快照同步：GitHub Pages 主源 → 本地缓存（年度榜单不再内置进 App）。 */
class YearEndRepository(context: Context) {
    private val app = context.applicationContext
    private val cacheFile: File get() = File(app.filesDir, FILE_NAME)
    private val checkFile: File get() = File(app.filesDir, "$FILE_NAME.last-check")

    @Volatile
    private var lastCheckCache: Long? = null

    /** 上次向远端检查年度榜单的时间（持久化到 filesDir，跨进程重启仍遵守一天一次）。 */
    fun lastCheckAt(): Long {
        lastCheckCache?.let { return it }
        val value = runCatching { checkFile.readText(Charsets.UTF_8).trim().toLong() }.getOrDefault(0L)
        lastCheckCache = value
        return value
    }

    fun markChecked(at: Long) {
        lastCheckCache = at
        runCatching {
            if (!app.filesDir.isDirectory) app.filesDir.mkdirs()
            checkFile.writeText(at.toString(), Charsets.UTF_8)
        }
    }

    fun clearChecked() {
        lastCheckCache = 0L
        runCatching { checkFile.delete() }
    }

    /** 只读本地缓存（上次远程同步落盘）；首次启动无缓存返回 null，由远程同步补齐。 */
    fun loadLocal(): YearEndArchive? {
        runCatching {
            val file = cacheFile
            if (file.isFile) {
                val text = file.readText(Charsets.UTF_8)
                YearEndArchive.parse(text)?.let { return it }
            }
        }
        return null
    }

    /**
     * 拉取远程快照（阻塞，调用方放 IO 线程）：
     * 仅 HTTP 200、体积不超过 2MB、合法 UTF-8、schema 兼容且 generatedAt 与本地不一致时原子写缓存并返回；
     * 失败 / 离线 / 版本过新静默返回 null，继续用当前快照。
     */
    fun syncRemote(currentGeneratedAt: String): YearEndArchive? {
        val text = runCatching { download(REMOTE_URL) }.getOrNull() ?: return null
        val archive = YearEndArchive.parse(text) ?: return null
        if (!isDifferent(archive.generatedAt, currentGeneratedAt)) return null
        runCatching {
            val dir = app.filesDir
            if (!dir.isDirectory) dir.mkdirs()
            val tmp = File(dir, "$FILE_NAME.tmp")
            tmp.writeText(text, Charsets.UTF_8)
            val target = cacheFile
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                target.writeText(text, Charsets.UTF_8)
                tmp.delete()
            }
        }
        return archive
    }

    private fun download(url: String): String? {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 6_000
            readTimeout = 10_000
            requestMethod = "GET"
            setRequestProperty("User-Agent", "MyTranscript/0.1")
            instanceFollowRedirects = true
        }
        try {
            if (conn.responseCode != 200) return null
            val bytes = conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0L
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > MAX_BYTES) return null
                    out.write(buf, 0, n)
                }
                out.toByteArray()
            }
            return bytes.toString(Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val FILE_NAME = "year-end-lists.json"
        const val REMOTE_URL = "https://lzoreal.github.io/MyTranscript-GPUI/data/year-end-lists.json"
        const val MAX_BYTES = 2L * 1024 * 1024
        const val SYNC_MIN_INTERVAL_MS = 60_000L
        const val SYNC_INTERVAL_MS = 24L * 60L * 60L * 1000L

        /** 与 Windows `is_different` 同口径：先读 generatedAt，与本地不一致才更新。 */
        fun isDifferent(remote: String, current: String): Boolean =
            remote.isNotEmpty() && remote != current
    }
}

/** 预览面板里的最近单集（Windows `PodcastPreviewEpisode`）。 */
data class YearEndFeedEpisode(
    val title: String,
    val date: String,
    val seconds: Int,
)

/**
 * 年度档案控制器：本地快照加载（带等待队列）+ 远程后台同步 + 节目详情 RSS 最近单集预览。
 * 全部回调都在主线程（controller scope 默认 Main）。
 */
class YearEndController(
    private val repo: YearEndRepository,
    private val scope: CoroutineScope,
    private val loadFeedPreview: suspend (String) -> List<YearEndFeedEpisode>,
) {
    private var archive: YearEndArchive? = null
    private val waiters = ArrayList<(YearEndArchive?) -> Unit>()
    private var loading = false
    private var lastSyncAt = 0L
    private var syncJob: Job? = null
    private var previewJob: Job? = null

    fun cached(): YearEndArchive? = archive

    /** 读取本地缓存；命中内存缓存直接回调，否则 IO 加载一次（并发调用并入同一批等待）。 */
    fun loadLocal(onReady: (YearEndArchive?) -> Unit) {
        archive?.let { onReady(it); return }
        waiters += onReady
        if (loading) return
        loading = true
        scope.launch {
            val loaded = withContext(Dispatchers.IO) { repo.loadLocal() }
            if (loaded != null) archive = loaded
            loading = false
            val pending = waiters.toList()
            waiters.clear()
            pending.forEach { it(loaded) }
        }
    }

    /** 每天最多检查一次远程；本地无缓存也触发同步，拉到新快照后通过 [onNewer] 通知页面刷新。 */
    fun syncRemote(current: YearEndArchive?, onNewer: (YearEndArchive) -> Unit) {
        val now = System.currentTimeMillis()
        if (syncJob?.isActive == true) return
        if (now - lastSyncAt in 0 until YearEndRepository.SYNC_INTERVAL_MS) return
        val currentGen = current?.generatedAt.orEmpty()
        val hasArchive = archive != null || current != null
        lastSyncAt = now
        syncJob = scope.launch {
            val allowed = withContext(Dispatchers.IO) {
                val last = repo.lastCheckAt()
                if (now - last in 0 until YearEndRepository.SYNC_INTERVAL_MS) {
                    false
                } else {
                    repo.markChecked(now)
                    true
                }
            }
            if (!allowed) return@launch
            val newer = withContext(Dispatchers.IO) {
                runCatching { repo.syncRemote(currentGen) }.getOrNull()
            }
            if (newer != null) {
                archive = newer
                onNewer(newer)
            } else if (!hasArchive) {
                // 首次无缓存且这次失败/离线：不锁死整天，下次打开年度页再重试。
                withContext(Dispatchers.IO) { repo.clearChecked() }
            }
        }
    }

    /** 拉取某档节目的 RSS 最近单集；新请求自动取消上一个。 */
    fun previewFeed(feedUrl: String, onResult: (Result<List<YearEndFeedEpisode>>) -> Unit) {
        previewJob?.cancel()
        previewJob = scope.launch {
            val result = try {
                Result.success(loadFeedPreview(feedUrl))
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                Result.failure(t)
            }
            onResult(result)
        }
    }

    fun cancelPreview() {
        previewJob?.cancel()
        previewJob = null
    }
}
package com.myt.cover.data

import android.content.Context
import com.myt.cover.model.Episode
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.TranscriptSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/** 磁盘缓存统计（文件数与字节数），供设置页展示真实占用。 */
data class CacheInfo(val files: Int, val bytes: Long)

/** 全局文字稿搜索的一条命中（来自本机已缓存文字稿原文）。 */
data class TranscriptSearchHitData(
    val episodeId: String,
    val snippet: String,
    val snippetZh: String,
    val startSec: Double,
)

class TranscriptRepository(private val context: Context) {
    // 近 N 集文字稿 LRU（访问序）：连续浏览多集不再无限累积堆内存。
    private val memory = object : LinkedHashMap<String, TranscriptResult>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, TranscriptResult>?): Boolean =
            size > MAX_MEMORY_EPISODES
    }
    private val cacheDir = File(context.filesDir, "transcripts")
    private val asrDir = File(context.filesDir, "transcripts_asr")

    /** 目录惰性创建：首次写缓存时在 IO 路径补建，冷启动构造不做 mkdirs。 */
    private fun ensureDir(dir: File) {
        if (!dir.isDirectory) runCatching { dir.mkdirs() }
    }

    private fun recall(episodeId: String): TranscriptResult? = synchronized(memory) { memory[episodeId] }

    private fun remember(episodeId: String, result: TranscriptResult) {
        synchronized(memory) { memory[episodeId] = result }
    }

    private fun asrCacheFile(episodeId: String): File =
        File(asrDir, "${SafeNames.stem(episodeId)}.json")

    private fun readAsrCache(episodeId: String): TranscriptResult? {
        val file = asrCacheFile(episodeId)
        if (!file.isFile) return null
        val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull() ?: return null
        return AsrTranscriptCodec.decode(raw)
    }

    /** 保存离线 ASR 结果到独立缓存目录；编码/写盘/替换全部在 IO 线程完成。 */
    suspend fun saveAsrCache(episodeId: String, result: TranscriptResult) = withContext(Dispatchers.IO) {
        val file = asrCacheFile(episodeId)
        runCatching {
            ensureDir(asrDir)
            val tmp = File(asrDir, file.name + ".tmp")
            tmp.writeText(AsrTranscriptCodec.encode(result), Charsets.UTF_8)
            AtomicFiles.replace(tmp, file)
        }
        remember(episodeId, result)
    }

    fun hasAsrCache(episodeId: String): Boolean = asrCacheFile(episodeId).let { it.isFile && it.length() > 0L }

    suspend fun load(episode: Episode, force: Boolean = false): TranscriptResult = withContext(Dispatchers.IO) {
        if (!force) {
            recall(episode.id)?.let { return@withContext it }
        }
        val cacheFile = File(cacheDir, "${SafeNames.stem(episode.id)}.json")

        if (!episode.transcriptAsset.isNullOrBlank()) {
            val raw = runCatching {
                context.assets.open(episode.transcriptAsset).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val lines = runCatching { TranscriptParser.parseLines(raw) }.getOrElse { emptyList() }
                if (lines.isNotEmpty()) {
                    val result = TranscriptResult(lines, TranscriptSource.LOCAL, "文字稿已就绪")
                    remember(episode.id, result)
                    return@withContext result
                }
            }
        }

        if (!force) {
            // 用户已经对本集做过离线转写：优先展示真实的离线识别结果，避免离线时长时间等待网络超时。
            readAsrCache(episode.id)?.let { asr ->
                remember(episode.id, asr)
                return@withContext asr
            }
        }

        if (!force && cacheFile.exists()) {
            val raw = runCatching { cacheFile.readText(Charsets.UTF_8) }.getOrNull()
            if (!raw.isNullOrBlank()) {
                val lines = runCatching { TranscriptParser.parseLines(raw) }.getOrElse { emptyList() }
                if (lines.isNotEmpty()) {
                    val result = TranscriptResult(lines, TranscriptSource.REMOTE, "文字稿已就绪 · 已缓存本机")
                    remember(episode.id, result)
                    return@withContext result
                }
            }
        }

        if (!episode.transcriptUrl.isNullOrBlank()) {
            // raw.githubusercontent.com 在部分网络直连不可达：先试 jsDelivr 镜像，再回退原始地址。
            for (url in TranscriptMirror.candidates(episode.transcriptUrl)) {
                val raw = runCatching { download(url) }.getOrNull()?.takeIf { it.isNotBlank() } ?: continue
                val lines = runCatching { TranscriptParser.parseLines(raw) }.getOrElse { emptyList() }
                if (lines.isEmpty()) continue
                runCatching {
                    ensureDir(cacheDir)
                    val tmp = File(cacheDir, cacheFile.name + ".tmp")
                    tmp.writeText(raw, Charsets.UTF_8)
                    AtomicFiles.replace(tmp, cacheFile)
                }
                val result = TranscriptResult(lines, TranscriptSource.REMOTE, "文字稿已就绪")
                remember(episode.id, result)
                return@withContext result
            }
        }

        // 强制刷新/在线拉取失败时，若有离线 ASR 缓存则回退到真实 ASR，而不是伪造示例稿。
        readAsrCache(episode.id)?.let { asr ->
            memory[episode.id] = asr
            return@withContext asr
        }

        // 没有文字稿或加载失败时返回空稿，由 UI 显示真实空态；绝不回退到无关的示例文字稿。
        val hasSource = !episode.transcriptAsset.isNullOrBlank() || !episode.transcriptUrl.isNullOrBlank()
        TranscriptResult(
            lines = emptyList(),
            source = TranscriptSource.LOCAL,
            note = if (hasSource) "文字稿加载失败 · 点重试" else "本集暂无文字稿",
        )
    }

    /** 全局文字稿搜索：只扫本机已缓存（远程缓存 / 离线 ASR）的单集，返回英文或译文命中的第一句，最多 [limit] 条。 */
    suspend fun searchCached(query: String, episodes: List<Episode>, limit: Int = 24): List<TranscriptSearchHitData> =
        withContext(Dispatchers.IO) {
            val q = query.trim()
            if (q.isEmpty()) return@withContext emptyList()
            val out = ArrayList<TranscriptSearchHitData>()
            for (ep in episodes) {
                if (out.size >= limit) break
                val stem = SafeNames.stem(ep.id)
                val files = listOf(
                    File(cacheDir, "$stem.json"),
                    File(asrDir, "$stem.json"),
                )
                val file = files.firstOrNull { it.isFile && it.length() > 0L } ?: continue
                val raw = runCatching { file.readText(Charsets.UTF_8) }.getOrNull()?.takeIf { it.isNotBlank() } ?: continue
                val lines = runCatching { TranscriptParser.parseLines(raw) }.getOrElse { emptyList() }
                val hit = lines.firstOrNull { l ->
                    l.en.contains(q, ignoreCase = true) || l.zh.contains(q, ignoreCase = true)
                } ?: continue
                out.add(
                    TranscriptSearchHitData(
                        episodeId = ep.id,
                        snippet = hit.en.trim(),
                        snippetZh = hit.zh.trim(),
                        startSec = hit.startSec,
                    )
                )
            }
            out
        }

    fun cacheInfo(): CacheInfo {
        var files = 0
        var bytes = 0L
        listOf(cacheDir, asrDir).forEach { dir ->
            dir.listFiles()?.filter { it.isFile && !it.name.endsWith(".tmp") }?.forEach {
                files += 1
                bytes += it.length()
            }
        }
        return CacheInfo(files, bytes)
    }

    fun clearCache() {
        synchronized(memory) { memory.clear() }
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
        asrDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    companion object {
        private const val MAX_MEMORY_EPISODES = 12
    }

    private fun download(url: String): String {
        val connection = NetRoute.open(url, NetKind.TRANSCRIPT).apply {
            connectTimeout = 6_000
            readTimeout = 12_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "MyTranscriptCover/0.1 (Android MVP)")
            setRequestProperty("Accept", "application/json, text/plain, */*")
        }
        try {
            val code = connection.responseCode
            if (code !in 200..299) error("HTTP $code")
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val builder = StringBuilder()
                val buffer = CharArray(8192)
                while (true) {
                    val read = reader.read(buffer)
                    if (read < 0) break
                    builder.append(buffer, 0, read)
                    if (builder.length > 12 * 1024 * 1024) error("transcript too large")
                }
                builder.toString()
            }
        } finally {
            connection.disconnect()
        }
    }
}

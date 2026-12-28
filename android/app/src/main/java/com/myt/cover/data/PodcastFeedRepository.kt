package com.myt.cover.data

import android.content.Context
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class ExternalFeedEntry(
    val url: String,
    val show: Show?,
    val episodes: List<Episode>,
    val error: String? = null,
    val fetchedAt: Long = 0L,
)

/** 外部 RSS 源 -> 本地 Show/Episode 模型。纯函数，方便 JVM 单测覆盖。 */
object ExternalFeedMapper {
    private val palette = listOf(
        0xFF5A3510L to 0xFF2A1806L,
        0xFF174567L to 0xFF0A2235L,
        0xFF5C2435L to 0xFF2D1018L,
        0xFF31501B to 0xFF15250B,
        0xFF5C3B13L to 0xFF2C1B07L,
        0xFF3C386B to 0xFF1B1934L,
        0xFF16494A to 0xFF082426L,
        0xFF5B2630L to 0xFF2B1016L,
    )

    fun normalizeUrl(raw: String): String? {
        var text = raw.trim()
        if (text.isEmpty() || text.any { it.isWhitespace() }) return null
        if (!text.startsWith("http://", ignoreCase = true) && !text.startsWith("https://", ignoreCase = true)) {
            if (text.contains("://") || !text.contains('.')) return null
            text = "https://$text"
        }
        return runCatching { URL(text).toURI().toString() }.getOrNull()?.takeIf {
            (it.startsWith("http://", true) || it.startsWith("https://", true)) && URL(it).host.isNotBlank()
        }
    }

    fun build(url: String, feed: RssFeed, nowMillis: Long = System.currentTimeMillis()): ExternalFeedEntry {
        val hash = PodcastRss.stableHash(url, 10)
        val showId = "ext:$hash"
        val fallbackHost = PodcastRss.hostOf(url)
        val title = feed.title.ifBlank { fallbackHost }.trim()
        val host = feed.link.takeIf { it.startsWith("http") }
            ?.let { PodcastRss.hostOf(it) }
            ?.takeIf { it.isNotBlank() }
            ?: fallbackHost
        val (c1, c2) = palette[(hash.take(2).toIntOrNull(16) ?: 0) % palette.size]
        val mono = title.split(Regex("\\s+"))
            .filter { it.isNotBlank() }
            .take(2)
            .joinToString("") { it.take(1).uppercase() }
            .ifBlank { "RS" }
            .take(2)
        val episodes = feed.items.mapNotNull { item ->
            val video = item.videoUrl?.takeIf { it.startsWith("http") }
            val audio = item.audioUrl?.takeIf { it.startsWith("http") } ?: video
            if (audio == null) return@mapNotNull null
            val epKey = PodcastRss.stableHash("${item.guid}|${item.title}", 12)
            val dateLabel = item.pubDateMillis
                ?.let { PodcastRss.relativeDateLabel(it, nowMillis) }
                ?: "RSS 单集"
            Episode(
                id = "$showId:$epKey",
                showId = showId,
                title = item.title,
                dateLabel = dateLabel,
                durationSec = item.durationSec,
                audioUrl = audio,
                description = item.description,
                transcriptUrl = item.transcriptUrl,
                chapters = item.chapters,
                chaptersUrl = item.chaptersUrl,
                chaptersOrigin = if (item.chapters.isNotEmpty()) "节目 RSS" else "",
                videoUrl = video,
                external = true,
                persons = item.persons,
                alternates = item.alternates,
                pubDateMs = item.pubDateMillis,
                artworkUrl = item.artworkUrl,
                explicit = item.explicit,
                seasonNumber = item.seasonNumber,
                episodeNumber = item.episodeNumber,
                episodeType = item.episodeType,
                link = item.link,
                descriptionHtml = item.richDescriptionHtml,
            )
        }.distinctBy { it.id }
        val show = Show(
            id = showId,
            slug = null,
            name = title,
            host = host,
            freq = "RSS 订阅",
            cat = "外部源",
            c1 = c1,
            c2 = c2,
            mono = mono,
            unread = 0,
            description = feed.description.ifBlank { "来自 $host 的外部 RSS 订阅源，单集实时解析并缓存到本机。" },
            latestDurationSec = episodes.firstOrNull()?.durationSec,
            feedUrl = url,
            imageUrl = feed.imageUrl,
            external = true,
            link = feed.link,
            supportUrl = feed.supportUrl,
            descriptionHtml = feed.descriptionHtml,
        )
        return ExternalFeedEntry(url = url, show = show, episodes = episodes, fetchedAt = nowMillis)
    }
}

/**
 * RSS 抓取与磁盘缓存：外部源原文 / 节目 RSS / 章节 JSON 都走同一个限流 HTTP 客户端。
 * 不直接触达 UI；调用方在 IO 线程调用，再把结果贴回 Compose 状态。
 */
class PodcastFeedRepository(context: Context) {
    private val cacheDir: File = File(context.filesDir, "feeds")

    private fun ensureCacheDir() {
        if (!cacheDir.isDirectory) runCatching { cacheDir.mkdirs() }
    }
    // 外部 RSS 解析结果按访问序做 LRU，避免多个大源（各最多 300 集）常驻堆内存。
    private val feedMemory = object : LinkedHashMap<String, RssFeed>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, RssFeed>?): Boolean =
            size > MAX_FEED_MEMORY_ENTRIES
    }

    private fun recallFeed(url: String): RssFeed? = synchronized(feedMemory) { feedMemory[url] }

    private fun rememberFeed(url: String, feed: RssFeed) {
        synchronized(feedMemory) { feedMemory[url] = feed }
    }

    private fun forgetFeed(url: String) {
        synchronized(feedMemory) { feedMemory.remove(url) }
    }

    fun cachedFeed(url: String, maxItems: Int = 300): RssFeed? {
        val file = feedFile(url)
        if (!file.isFile || file.length() == 0L) return null
        return runCatching { parseRichFeed(file.readText(Charsets.UTF_8), maxItems) }.getOrNull()
            ?.takeIf { it.title.isNotBlank() || it.items.isNotEmpty() }
    }

    /**
     * 获取并解析订阅源：缓存未过期直接读盘；否则联网刷新，网络失败时回退旧缓存。
     * @throws IOException 没有可用缓存且网络失败
     */
    fun loadFeed(
        url: String,
        force: Boolean = false,
        maxAgeMs: Long = 6 * 60 * 60 * 1000L,
        maxItems: Int = 300,
    ): RssFeed {
        val file = feedFile(url)
        val fresh = file.isFile && file.length() > 0L && System.currentTimeMillis() - file.lastModified() <= maxAgeMs
        if (!force && fresh) {
            recallFeed(url)?.let { if (it.items.size <= maxItems) return it }
            val parsed = runCatching { parseRichFeed(file.readText(Charsets.UTF_8), maxItems) }.getOrNull()
            if (parsed != null && (parsed.title.isNotBlank() || parsed.items.isNotEmpty())) {
                rememberFeed(url, parsed)
                return parsed
            }
        }
        return try {
            val raw = download(url, MAX_FEED_BYTES, "application/rss+xml, application/xml, text/xml;q=0.9, */*;q=0.5")
            if (!looksLikeRss(raw)) throw IOException("不是 RSS 2.0 订阅源")
            writeAtomically(file, raw)
            parseRichFeed(raw, maxItems).also { rememberFeed(url, it) }
        } catch (t: Throwable) {
            if (t is InterruptedException) throw t
            val cached = recallFeed(url)?.takeIf { it.items.size <= maxItems } ?: cachedFeed(url, maxItems)
            if (cached != null) cached else throw IOException(t.message ?: "订阅源解析失败", t)
        }
    }

    fun cachedChapters(url: String): List<Chapter>? {
        val file = chaptersFile(url)
        if (!file.isFile || file.length() == 0L) return null
        return runCatching {
            val raw = file.readText(Charsets.UTF_8)
            PodcastRichMeta.enrichChapters(raw, PodcastRss.parseChaptersJson(raw))
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun loadChapters(url: String, force: Boolean = false): List<Chapter> {
        if (!force) cachedChapters(url)?.let { return it }
        val raw = download(url, MAX_CHAPTERS_BYTES, "application/json, application/json+chapters, */*;q=0.5")
        val chapters = PodcastRichMeta.enrichChapters(raw, PodcastRss.parseChaptersJson(raw))
        if (chapters.isEmpty()) throw IOException("章节 JSON 为空或格式不支持")
        writeAtomically(chaptersFile(url), raw)
        return chapters
    }

    fun invalidateFeed(url: String) {
        forgetFeed(url)
        runCatching { feedFile(url).delete() }
    }

    fun invalidateChapters(url: String) {
        runCatching { chaptersFile(url).delete() }
    }

    fun deleteFeed(url: String) {
        forgetFeed(url)
        runCatching { feedFile(url).delete() }
    }

    fun clearCache() {
        synchronized(feedMemory) { feedMemory.clear() }
        cacheDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    /** 基础解析（Rust 内核 / Kotlin 回退）+ 原文富文本与元数据增强；保持 RustSelfCheck 的解析等价性不受影响。 */
    private fun parseRichFeed(raw: String, maxItems: Int): RssFeed =
        PodcastRichMeta.enrich(raw, PodcastRss.parseFeed(raw, maxItems))

    private fun feedFile(url: String): File = File(cacheDir, "feed-${PodcastRss.stableHash(url, 20)}.xml")

    private fun chaptersFile(url: String): File =
        File(cacheDir, "chapters-${PodcastRss.stableHash(url, 20)}.json")

    private fun looksLikeRss(raw: String): Boolean {
        val start = raw.take(4096).lowercase()
        return start.contains("<rss") || start.contains("<rdf:rdf")
    }

    private fun writeAtomically(target: File, text: String) {
        ensureCacheDir()
        val tmp = File(target.parentFile, target.name + ".tmp")
        tmp.writeText(text, Charsets.UTF_8)
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
            tmp.copyTo(target, overwrite = true)
            tmp.delete()
        }
    }

    private fun download(url: String, maxBytes: Long, accept: String): String {
        var conn: HttpURLConnection? = null
        try {
            conn = NetRoute.open(url, NetKind.RSS).apply {
                connectTimeout = 15_000
                readTimeout = 35_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "MyTranscript-Android/0.1 (RSS reader)")
                setRequestProperty("Accept", accept)
            }
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code")
            conn.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(64 * 1024)
                var total = 0L
                while (true) {
                    if (Thread.currentThread().isInterrupted) throw InterruptedException("已取消")
                    val n = input.read(buf)
                    if (n < 0) break
                    total += n
                    if (total > maxBytes) throw IOException("内容过大（超过 ${maxBytes / (1024 * 1024)} MB）")
                    out.write(buf, 0, n)
                }
                val text = out.toString(Charsets.UTF_8.name())
                return text.removePrefix("\uFEFF")
            }
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        const val MAX_FEED_BYTES: Long = 40L * 1024 * 1024
        const val MAX_CHAPTERS_BYTES: Long = 4L * 1024 * 1024
        private const val MAX_FEED_MEMORY_ENTRIES = 8
    }
}

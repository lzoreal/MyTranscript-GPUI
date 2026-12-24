package com.myt.cover.data

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.util.concurrent.ConcurrentHashMap

/** 一条 Apple Podcasts 在线搜索命中（含可直接订阅的 RSS 地址）。 */
data class OnlinePodcastHit(
    val appleId: String,
    val name: String,
    val artist: String,
    val feedUrl: String,
    val artworkUrl: String,
    val genre: String,
)

/** 一条 Apple Podcasts 公开 RSS 榜单条目。 */
data class ChartEntry(
    val appleId: String,
    val name: String,
    val artist: String,
    val genre: String,
    val artworkUrl: String,
    val link: String,
)

/** 22 个地区与 11 个分类，逐字对齐 cover-tint-2026 原型的 CHART_REGIONS / CHART_TABS。 */
object ChartCatalog {
    val regions = listOf(
        "美国", "中国", "英国", "日本", "德国", "法国", "加拿大", "澳大利亚", "印度", "巴西", "墨西哥",
        "西班牙", "意大利", "荷兰", "韩国", "新加坡", "中国台湾", "中国香港", "瑞典", "挪威", "丹麦", "芬兰",
    )
    val tabs = listOf("总榜", "科技", "设计", "心理", "历史", "犯罪", "商业", "科学", "音乐", "社会", "喜剧")

    private val regionCodes = mapOf(
        "美国" to "us", "中国" to "cn", "英国" to "gb", "日本" to "jp", "德国" to "de", "法国" to "fr",
        "加拿大" to "ca", "澳大利亚" to "au", "印度" to "in", "巴西" to "br", "墨西哥" to "mx",
        "西班牙" to "es", "意大利" to "it", "荷兰" to "nl", "韩国" to "kr", "新加坡" to "sg",
        "中国台湾" to "tw", "中国香港" to "hk", "瑞典" to "se", "挪威" to "no", "丹麦" to "dk", "芬兰" to "fi",
    )

    /** 总榜为 null；其余为 Apple Podcasts 分类 genre id（已逐项用公开 RSS 接口验证过）。 */
    private val tabGenres = mapOf(
        "科技" to 1318, "设计" to 1402,
        // Apple 播客没有独立的「心理」分类榜，心理内容归在 Health & Fitness（1512）。
        "心理" to 1512,
        "历史" to 1487, "犯罪" to 1488, "商业" to 1321, "科学" to 1533,
        "音乐" to 1310, "社会" to 1324, "喜剧" to 1303,
    )

    fun regionCode(label: String): String = regionCodes[label] ?: "us"

    fun genreId(tab: String): Int? = tabGenres[tab]

    fun chartUrl(regionLabel: String, tab: String): String {
        val code = regionCode(regionLabel)
        val genre = genreId(tab)
        return if (genre == null) {
            "https://itunes.apple.com/$code/rss/toppodcasts/limit=50/json"
        } else {
            "https://itunes.apple.com/$code/rss/toppodcasts/limit=25/genre=$genre/json"
        }
    }

    /** 榜单磁盘缓存文件名：地区码 + 分类 id（总榜为 top），纯函数便于单测。 */
    fun cacheKey(regionLabel: String, tab: String): String {
        val genre = genreId(tab)?.let { "g$it" } ?: "top"
        return "${regionCode(regionLabel)}-$genre.json"
    }
}

/** Apple 榜单 JSON 解析纯逻辑（不碰 Android / 网络），JVM 单测可直接验证。 */
object ChartParsing {

    /** 单次榜单最多展示的条目数：条目数由远端 JSON 决定，显式封顶避免异常源撑爆解析与列表。 */
    const val MAX_CHART_ENTRIES = 100

    fun parseEntries(raw: String): List<ChartEntry> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val feed = runCatching { JSONObject(trimmed).optJSONObject("feed") }.getOrNull() ?: return emptyList()
        val array = feed.optJSONArray("entry") ?: return emptyList()
        val out = ArrayList<ChartEntry>(array.length().coerceAtMost(MAX_CHART_ENTRIES))
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            if (out.size >= MAX_CHART_ENTRIES) break
            val obj = array.optJSONObject(i) ?: continue
            val name = labelOf(obj, "im:name").ifBlank { continue }
            val idObj = obj.optJSONObject("id")
            val linkObj = obj.optJSONObject("link")?.optJSONObject("attributes")
            val href = linkObj?.optString("href").orEmpty().trim()
            val appleId = idObj?.optJSONObject("attributes")?.optString("im:id").orEmpty().trim()
                .ifBlank { Regex("/id(\\d+)").find(href)?.groupValues?.getOrNull(1).orEmpty() }
            val images = obj.optJSONArray("im:image")
            val artwork = (if (images != null && images.length() > 0) {
                images.optJSONObject(images.length() - 1)?.optString("label").orEmpty()
            } else "").let(::upgradeArtwork)
            val genre = obj.optJSONObject("category")?.optJSONObject("attributes")
                ?.optString("label").orEmpty().trim()
            val key = appleId.ifBlank { name }
            if (!seen.add(key)) continue
            out.add(
                ChartEntry(
                    appleId = appleId.ifBlank { "chart-${name.hashCode()}" },
                    name = name.trim(),
                    artist = labelOf(obj, "im:artist").trim(),
                    genre = genre,
                    artworkUrl = artwork,
                    link = href,
                )
            )
        }
        return out
    }

    /** iTunes lookup JSON：返回该节目的 feedUrl；没有则空串。 */
    fun parseLookupFeedUrl(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        val results = runCatching { JSONObject(trimmed).optJSONArray("results") }.getOrNull() ?: return ""
        val first = results.optJSONObject(0) ?: return ""
        val feed = first.optString("feedUrl").trim()
        return if (feed.startsWith("http://") || feed.startsWith("https://")) feed else ""
    }

    /** Apple Podcasts Search API（`/search?media=podcast`）JSON → 在线搜索命中。 */
    fun parseSearchHits(raw: String): List<OnlinePodcastHit> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val results = runCatching { JSONObject(trimmed).optJSONArray("results") }.getOrNull() ?: return emptyList()
        val out = ArrayList<OnlinePodcastHit>(results.length())
        val seen = HashSet<String>()
        for (i in 0 until results.length()) {
            if (out.size >= MAX_SEARCH_HITS) break
            val obj = results.optJSONObject(i) ?: continue
            val name = obj.optString("collectionName").ifBlank { obj.optString("trackName") }.trim()
            val feed = obj.optString("feedUrl").trim()
            if (name.isEmpty() || !(feed.startsWith("http://") || feed.startsWith("https://"))) continue
            val id = obj.optString("collectionId").ifBlank { obj.optString("trackId") }.trim()
                .ifBlank { "search-${feed.hashCode()}" }
            if (!seen.add(feed)) continue
            val art = obj.optString("artworkUrl600").ifBlank { upgradeArtwork(obj.optString("artworkUrl100")) }
            out.add(
                OnlinePodcastHit(
                    appleId = id,
                    name = name,
                    artist = obj.optString("artistName").trim(),
                    feedUrl = feed,
                    artworkUrl = art.trim(),
                    genre = obj.optString("primaryGenreName").trim(),
                )
            )
        }
        return out
    }

    const val MAX_SEARCH_HITS = 12

    /** 把 Apple 的 170x170bb 缩略图换成 300x300bb，避免榜单封面发糊。 */
    fun upgradeArtwork(url: String): String =
        Regex("/\\d+x\\d+bb\\.(jpg|jpeg|png|webp)", RegexOption.IGNORE_CASE)
            .replace(url, "/300x300bb.\$1")

    /** 榜单离线缓存（纯 JSON）：编码 / 解码，损坏或空内容返回空列表。 */
    fun encodeCache(entries: List<ChartEntry>): String {
        val arr = JSONArray()
        entries.forEach { e ->
            arr.put(
                JSONObject()
                    .put("appleId", e.appleId)
                    .put("name", e.name)
                    .put("artist", e.artist)
                    .put("genre", e.genre)
                    .put("artworkUrl", e.artworkUrl)
                    .put("link", e.link),
            )
        }
        return JSONObject().put("version", 1).put("entries", arr).toString()
    }

    fun decodeCache(raw: String): List<ChartEntry> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val arr = runCatching { JSONObject(trimmed).optJSONArray("entries") }.getOrNull() ?: return emptyList()
        val out = ArrayList<ChartEntry>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val name = obj.optString("name").trim()
            val appleId = obj.optString("appleId").trim()
            if (name.isEmpty() || appleId.isEmpty()) continue
            if (!seen.add(appleId)) continue
            out.add(
                ChartEntry(
                    appleId = appleId,
                    name = name,
                    artist = obj.optString("artist").trim(),
                    genre = obj.optString("genre").trim(),
                    artworkUrl = obj.optString("artworkUrl").trim(),
                    link = obj.optString("link").trim(),
                )
            )
        }
        return out
    }

    /** 已解析过的 Apple ID → RSS feedUrl 映射（Preferences JSON）。 */
    fun encodeFeedMap(map: Map<String, String>): String {
        val obj = JSONObject()
        map.forEach { (id, feed) ->
            val key = id.trim()
            val value = feed.trim()
            if (key.isNotEmpty() && (value.startsWith("http://") || value.startsWith("https://"))) {
                obj.put(key, value)
            }
        }
        return obj.toString()
    }

    fun decodeFeedMap(raw: String): Map<String, String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyMap()
        val obj = runCatching { JSONObject(trimmed) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, String>()
        obj.keys().forEach { key ->
            val value = obj.optString(key).trim()
            if (key.isNotBlank() && (value.startsWith("http://") || value.startsWith("https://"))) {
                out[key.trim()] = value
            }
        }
        return out
    }

    private fun labelOf(obj: JSONObject, key: String): String =
        obj.optJSONObject(key)?.optString("label").orEmpty()
}

/** 榜单磁盘缓存的纯逻辑（文件 + 解析），不依赖 Android API，可被 JVM 单测直接验证。 */
internal object ChartCache {
    /** 榜单磁盘缓存新鲜期（6 小时，与 RSS 源缓存同口径）；期内切换地区/分类直接读盘。 */
    const val DEFAULT_MAX_AGE_MS: Long = 6 * 60 * 60 * 1000L

    fun file(cacheDir: File?, regionLabel: String, tab: String): File? =
        cacheDir?.let { File(it, ChartCatalog.cacheKey(regionLabel, tab)) }

    fun isFresh(file: File?, maxAgeMs: Long, nowMs: Long = System.currentTimeMillis()): Boolean =
        file != null && file.isFile && file.length() > 0L && nowMs - file.lastModified() <= maxAgeMs

    fun read(file: File?): List<ChartEntry>? {
        if (file == null || !file.isFile) return null
        return runCatching { ChartParsing.decodeCache(file.readText()) }.getOrNull()
    }

    fun write(file: File?, entries: List<ChartEntry>) {
        if (file == null || entries.isEmpty()) return
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(ChartParsing.encodeCache(entries))
            if (!tmp.renameTo(file)) {
                file.writeText(ChartParsing.encodeCache(entries))
                tmp.delete()
            }
        }
    }

    /**
     * 期内直接返回磁盘缓存；过期或 [force] 时联网刷新并落盘。
     * 网络成功落盘；返回空/失败时回退上次成功缓存（即使已过期）；无缓存时保留原结果或重新抛出。
     */
    fun load(
        file: File?,
        force: Boolean = false,
        maxAgeMs: Long = DEFAULT_MAX_AGE_MS,
        fetchText: () -> String,
    ): List<ChartEntry> {
        val cached = { read(file)?.takeIf { it.isNotEmpty() } }
        if (!force && isFresh(file, maxAgeMs)) {
            cached()?.let { return it }
        }
        try {
            val entries = ChartParsing.parseEntries(fetchText())
            if (entries.isNotEmpty()) {
                write(file, entries)
                return entries
            }
            return cached() ?: entries
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return cached() ?: throw e
        }
    }
}

/** 网络层：拉取 Apple Podcasts 公开 RSS 榜单、按 Apple ID 查 RSS，以及榜单/封面的内存 + 磁盘缓存。 */
class ChartRepository(cacheRoot: File? = null) {
    private val chartDir = cacheRoot?.let { File(it, "chart-json").also { dir -> runCatching { dir.mkdirs() } } }
    private val artDir = cacheRoot?.let { File(it, "chart-art").also { dir -> runCatching { dir.mkdirs() } } }
    private val artCache = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }
    // 同一 URL 的封面在飞去重：并发的列表项只让第一个请求走网络/解码，其余等待后直接命中缓存。
    private val artLocks = ConcurrentHashMap<String, Mutex>()

    /** 先读保鲜期内的磁盘缓存；过期、[force] 或返回空时联网，成功后落盘。 */
    suspend fun fetch(regionLabel: String, tab: String, force: Boolean = false): List<ChartEntry> =
        withContext(Dispatchers.IO) {
            val cacheFile = ChartCache.file(chartDir, regionLabel, tab)
            ChartCache.load(cacheFile, force = force) { getText(ChartCatalog.chartUrl(regionLabel, tab)) }
        }

    suspend fun lookupFeedUrl(appleId: String): String = withContext(Dispatchers.IO) {
        if (appleId.isBlank()) return@withContext ""
        ChartParsing.parseLookupFeedUrl(
            getText("https://itunes.apple.com/lookup?id=${appleId.trim()}&entity=podcast")
        )
    }

    /** 在线搜索 Apple Podcasts 公开目录（与桌面 `feed::itunes_search` 同接口、同 limit=12）。 */
    suspend fun searchOnline(term: String): List<OnlinePodcastHit> = withContext(Dispatchers.IO) {
        val q = term.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val encoded = java.net.URLEncoder.encode(q, "UTF-8").replace("+", "%20")
        ChartParsing.parseSearchHits(
            getText("https://itunes.apple.com/search?media=podcast&entity=podcast&limit=12&term=$encoded")
        )
    }

    /** 系统内存压力：释放榜单封面内存位图，磁盘缓存与榜单文本缓存保留。 */
    fun clearArtMemoryCache() {
        artCache.evictAll()
    }

    suspend fun loadArtwork(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        artCache.get(url)?.let { return it }
        val lock = artLocks.computeIfAbsent(url) { Mutex() }
        try {
            return lock.withLock {
                artCache.get(url)?.let { return@withLock it }
                withContext(Dispatchers.IO) { loadArtworkLocked(url) }
            }
        } finally {
            if (!lock.isLocked) artLocks.remove(url, lock)
        }
    }

    private fun loadArtworkLocked(url: String): ImageBitmap? {
        val file = artFile(url)
        val diskBytes = file?.takeIf { it.isFile }?.let { runCatching { it.readBytes() }.getOrNull() }
        val diskImage = diskBytes?.let { decodeImage(it) }
        if (diskImage != null) {
            val bitmap = diskImage.asImageBitmap()
            artCache.put(url, bitmap)
            return bitmap
        }
        val netBytes = runCatching {
            val conn = openCover(url)
            try {
                BoundedHttp.readBytes(conn, BoundedHttp.MAX_API_BYTES)
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
        val image = netBytes?.let { decodeImage(it) } ?: return null
        if (file != null && netBytes != null) {
            writeBytesAtomic(file, netBytes)
            pruneArtCache()
        }
        val bitmap = image.asImageBitmap()
        artCache.put(url, bitmap)
        return bitmap
    }

    private fun artFile(url: String): File? {
        val dir = artDir ?: return null
        val name = "${url.hashCode().toLong() and 0xffffffffL}-${url.length}.img"
        return File(dir, name)
    }

    private fun decodeImage(bytes: ByteArray) = runCatching {
        // 榜单封面只用于列表缩略图：先读边界再按最长边 512 下采样，避免全分辨率 ARGB_8888 解码峰值。
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w > 0 && h > 0) {
            while (w / sample > ART_MAX_DECODE_EDGE || h / sample > ART_MAX_DECODE_EDGE) sample *= 2
        }
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
        }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }.getOrNull()

    private companion object {
        const val ART_MAX_DECODE_EDGE = 512
    }

    private fun writeBytesAtomic(file: File, bytes: ByteArray) {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(file)) {
                file.writeBytes(bytes)
                tmp.delete()
            }
        }
    }

    private fun pruneArtCache() {
        val dir = artDir ?: return
        val files = runCatching { dir.listFiles()?.toList() }.getOrNull() ?: return
        if (files.size <= 300) return
        files.sortedBy { it.lastModified() }.take(files.size - 300).forEach { runCatching { it.delete() } }
    }

    private fun getText(url: String): String {
        val conn = open(url)
        try {
            return BoundedHttp.readText(conn, BoundedHttp.MAX_CATALOG_BYTES)
        } finally {
            conn.disconnect()
        }
    }

    private fun open(url: String): HttpURLConnection {
        val conn = NetRoute.open(url, NetKind.CATALOG)
        conn.connectTimeout = 12_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "MyTranscript-Android/0.1")
        conn.setRequestProperty("Accept", "application/json,*/*")
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw java.io.IOException("HTTP $code")
        }
        return conn
    }

    private fun openCover(url: String): HttpURLConnection {
        val conn = NetRoute.open(url, NetKind.COVER)
        conn.connectTimeout = 12_000
        conn.readTimeout = 15_000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "MyTranscript-Android/0.1")
        conn.setRequestProperty("Accept", "image/*,*/*")
        val code = conn.responseCode
        if (code !in 200..299) {
            conn.disconnect()
            throw java.io.IOException("HTTP $code")
        }
        return conn
    }
}
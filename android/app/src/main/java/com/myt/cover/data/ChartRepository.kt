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
    /** 节目总集数（Apple lookup trackCount；0 = 尚未补全）。 */
    val count: Int = 0,
    /** RSS feedUrl（Apple lookup 补全；空 = 订阅时再查）。 */
    val feed: String = "",
)

/** iTunes lookup 补全的节目资料（作者 / 中文分类 / 600 封面 / 集数 / RSS）。 */
data class ChartEnrichment(
    val artist: String = "",
    val genre: String = "",
    val artworkUrl: String = "",
    val count: Int = 0,
    val feed: String = "",
)

/** 22 个地区与 11 个分类，逐项对齐 Windows 桌面端 `src/pages/discover/chart.rs` 的 STORES / CATS。 */
object ChartCatalog {
    val regions = listOf(
        "中国大陆", "美国", "英国", "日本", "韩国", "中国香港", "中国台湾", "新加坡", "加拿大", "澳大利亚",
        "德国", "法国", "西班牙", "意大利", "荷兰", "瑞典", "巴西", "墨西哥", "印度", "阿联酋", "南非", "新西兰",
    )
    val tabs = listOf("总榜", "科技", "商业", "喜剧", "新闻", "社会与文化", "科学", "健康", "历史", "真实犯罪", "艺术")

    private val regionCodes = mapOf(
        "中国大陆" to "cn", "美国" to "us", "英国" to "gb", "日本" to "jp", "韩国" to "kr",
        "中国香港" to "hk", "中国台湾" to "tw", "新加坡" to "sg", "加拿大" to "ca", "澳大利亚" to "au",
        "德国" to "de", "法国" to "fr", "西班牙" to "es", "意大利" to "it", "荷兰" to "nl",
        "瑞典" to "se", "巴西" to "br", "墨西哥" to "mx", "印度" to "in", "阿联酋" to "ae",
        "南非" to "za", "新西兰" to "nz",
    )

    /** 总榜为 null；其余为 Apple Podcasts 分类 genre id（与桌面端 `disc_genre` 一一对应）。 */
    private val tabGenres = mapOf(
        "科技" to 1318, "商业" to 1321, "喜剧" to 1303, "新闻" to 1489, "社会与文化" to 1324,
        "科学" to 1533, "健康" to 1512, "历史" to 1487, "真实犯罪" to 1488, "艺术" to 1301,
    )

    fun regionCode(label: String): String = regionCodes[label] ?: "cn"

    fun genreId(tab: String): Int? = tabGenres[tab]

    fun chartUrl(regionLabel: String, tab: String): String {
        val code = regionCode(regionLabel)
        val genre = genreId(tab)
        return if (genre == null) {
            "https://itunes.apple.com/$code/rss/toppodcasts/limit=50/json"
        } else {
            "https://itunes.apple.com/$code/rss/toppodcasts/limit=50/genre=$genre/json"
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

    /** 把 Apple 的 100x100 / 170x170 缩略图换成 600x600bb，封面/播放页大图用。 */
    fun upgradeArtwork600(url: String): String =
        Regex("/\\d+x\\d+bb\\.(jpg|jpeg|png|webp)", RegexOption.IGNORE_CASE)
            .replace(url, "/600x600bb.\$1")

    /** 源站域名：去掉协议、路径与 www.（对齐 Windows `show_host`）。 */
    fun showHost(feed: String): String {
        val s = feed.trim()
        if (s.isEmpty()) return ""
        val afterScheme = s.split("://").getOrNull(1) ?: s
        val host = afterScheme.split('/', '?', '#').firstOrNull().orEmpty()
        return host.removePrefix("www.")
    }

    private fun zhGenre(en: String): String = when (en) {
        "Technology" -> "科技"
        "Business" -> "商业"
        "Entrepreneurship" -> "创业"
        "Comedy" -> "喜剧"
        "News" -> "新闻"
        "Society & Culture" -> "社会与文化"
        "Science" -> "科学"
        "Health & Fitness" -> "健康"
        "History" -> "历史"
        "True Crime" -> "真实犯罪"
        "Arts" -> "艺术"
        "Music" -> "音乐"
        "Education" -> "教育"
        "Kids & Family" -> "儿童与家庭"
        "Leisure" -> "休闲"
        "Sports" -> "体育"
        "TV & Film" -> "影视"
        "Fiction" -> "小说"
        else -> en
    }

    /** 批量 lookup JSON（`?id=a,b&entity=podcast`）→ collectionId 到补全资料。 */
    fun parseEnrich(raw: String): Map<String, ChartEnrichment> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyMap()
        val results = runCatching { JSONObject(trimmed).optJSONArray("results") }.getOrNull() ?: return emptyMap()
        val out = HashMap<String, ChartEnrichment>()
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val id = obj.opt("collectionId")?.toString()?.trim().orEmpty()
            if (id.isEmpty()) continue
            val feed = obj.optString("feedUrl").trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
            out[id] = ChartEnrichment(
                artist = obj.optString("artistName").trim(),
                genre = zhGenre(obj.optString("primaryGenreName").trim()),
                artworkUrl = obj.optString("artworkUrl600").trim().let { if (it.isEmpty()) "" else upgradeArtwork600(it) },
                count = obj.optInt("trackCount", 0).coerceAtLeast(0),
                feed = feed,
            )
        }
        return out
    }

    /** 把 lookup 结果并回榜单条目（对齐 Windows `enrich_lookup`：只在有值时覆盖/补齐）。 */
    fun applyEnrich(entries: List<ChartEntry>, enrich: Map<String, ChartEnrichment>): List<ChartEntry> =
        entries.map { e ->
            val hit = enrich[e.appleId] ?: return@map e
            e.copy(
                artist = hit.artist.ifEmpty { e.artist },
                genre = e.genre.ifEmpty { hit.genre },
                artworkUrl = hit.artworkUrl.ifEmpty { e.artworkUrl },
                count = hit.count,
                feed = hit.feed.ifEmpty { e.feed },
            )
        }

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
                    .put("link", e.link)
                    .put("count", e.count)
                    .put("feed", e.feed),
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
                    count = obj.optInt("count", 0).coerceAtLeast(0),
                    feed = obj.optString("feed").trim().takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty(),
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
        transform: (List<ChartEntry>) -> List<ChartEntry> = { it },
        fetchText: () -> String,
    ): List<ChartEntry> {
        val cached = { read(file)?.takeIf { it.isNotEmpty() } }
        if (!force && isFresh(file, maxAgeMs)) {
            cached()?.let { return it }
        }
        try {
            val entries = transform(ChartParsing.parseEntries(fetchText()))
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
            ChartCache.load(
                cacheFile,
                force = force,
                transform = { entries -> enrich(entries, ChartCatalog.regionCode(regionLabel)) },
            ) { getText(ChartCatalog.chartUrl(regionLabel, tab)) }
        }

    /** 用一次批量 lookup 补齐作者 / 中文分类 / 600 封面 / 集数 / RSS（对齐 Windows `enrich_lookup`）；失败保持原条目。 */
    private fun enrich(entries: List<ChartEntry>, regionCode: String): List<ChartEntry> {
        val ids = entries.map { it.appleId }.filter { it.isNotBlank() && !it.startsWith("chart-") }
        if (ids.isEmpty()) return entries
        return runCatching {
            val url = "https://itunes.apple.com/lookup?id=${ids.joinToString(",")}&entity=podcast&country=$regionCode"
            ChartParsing.applyEnrich(entries, ChartParsing.parseEnrich(getText(url)))
        }.getOrDefault(entries)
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
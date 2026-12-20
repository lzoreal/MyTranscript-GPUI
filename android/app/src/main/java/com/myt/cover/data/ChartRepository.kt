package com.myt.cover.data

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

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
}

/** Apple 榜单 JSON 解析纯逻辑（不碰 Android / 网络），JVM 单测可直接验证。 */
object ChartParsing {

    fun parseEntries(raw: String): List<ChartEntry> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val feed = runCatching { JSONObject(trimmed).optJSONObject("feed") }.getOrNull() ?: return emptyList()
        val array = feed.optJSONArray("entry") ?: return emptyList()
        val out = ArrayList<ChartEntry>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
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

    /** 把 Apple 的 170x170bb 缩略图换成 300x300bb，避免榜单封面发糊。 */
    fun upgradeArtwork(url: String): String =
        Regex("/\\d+x\\d+bb\\.(jpg|jpeg|png|webp)", RegexOption.IGNORE_CASE)
            .replace(url, "/300x300bb.\$1")

    private fun labelOf(obj: JSONObject, key: String): String =
        obj.optJSONObject(key)?.optString("label").orEmpty()
}

/** 网络层：拉取 Apple Podcasts 公开 RSS 榜单、按 Apple ID 查 RSS，以及榜单封面缓存。 */
class ChartRepository {
    private val artCache = object : LruCache<String, ImageBitmap>(16 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    suspend fun fetch(regionLabel: String, tab: String): List<ChartEntry> = withContext(Dispatchers.IO) {
        ChartParsing.parseEntries(getText(ChartCatalog.chartUrl(regionLabel, tab)))
    }

    suspend fun lookupFeedUrl(appleId: String): String = withContext(Dispatchers.IO) {
        if (appleId.isBlank()) return@withContext ""
        ChartParsing.parseLookupFeedUrl(
            getText("https://itunes.apple.com/lookup?id=${appleId.trim()}&entity=podcast")
        )
    }

    suspend fun loadArtwork(url: String): ImageBitmap? {
        if (url.isBlank()) return null
        artCache.get(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            artCache.get(url)?.let { return@withContext it }
            val image = runCatching {
                val conn = open(url)
                conn.inputStream.use { BitmapFactory.decodeStream(it) }
            }.getOrNull() ?: return@withContext null
            val bitmap = image.asImageBitmap()
            artCache.put(url, bitmap)
            bitmap
        }
    }

    private fun getText(url: String): String {
        val conn = open(url)
        return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
    }

    private fun open(url: String): HttpURLConnection {
        val conn = URL(url).openConnection() as HttpURLConnection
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
}
package com.myt.cover.data

import com.myt.cover.model.Chapter

/**
 * RSS 富文本 / 元数据增强层。
 *
 * Rust 内核与 `PodcastRss.parseFeedKotlin` 只产出基础字段（且保持二者逐字段相等）；本层在仓库缓存边界做一次
 * 轻量原文扫描，补齐单集封面、explicit、季集编号、原始 Show notes HTML、频道支持链接与章节 img/url。
 * 纯字符串规则：无 Android 依赖，可 JVM 单测；旧数据 / 无对应标签时保留默认值。
 */
object PodcastRichMeta {
    private val itemRegex = Regex("(?is)<item(?:\\s[^>]*)?>(.*?)</item>")
    private val itunesImageRegex = Regex("(?is)<itunes:image\\b[^>]*?\\bhref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val contentEncodedRegex = Regex("(?is)<content:encoded\\b[^>]*>(.*?)</content:encoded>")
    private val descriptionRegex = Regex("(?is)<description\\b[^>]*>(.*?)</description>")
    private val linkRegex = Regex("(?is)<link\\b[^>]*>(.*?)</link>")
    private val guidRegex = Regex("(?is)<guid\\b[^>]*>(.*?)</guid>")
    private val explicitRegex = Regex("(?is)<itunes:explicit\\b[^>]*>(.*?)</itunes:explicit>")
    private val seasonRegex = Regex("(?is)<itunes:season\\b[^>]*>(.*?)</itunes:season>")
    private val episodeRegex = Regex("(?is)<itunes:episode\\b[^>]*>(.*?)</itunes:episode>")
    private val episodeTypeRegex = Regex("(?is)<itunes:episodeType\\b[^>]*>(.*?)</itunes:episodeType>")
    private val fundingRegex = Regex("(?is)<podcast:funding\\b[^>]*?\\burl\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")

    data class ItemMeta(
        val richHtml: String = "",
        val artworkUrl: String = "",
        val explicit: Boolean = false,
        val seasonNumber: Int = 0,
        val episodeNumber: Int = 0,
        val episodeType: String = "",
        val linkOverride: String = "",
    )

    data class ChapterMeta(val startSec: Int, val img: String, val url: String)

    fun enrich(xml: String, feed: RssFeed): RssFeed {
        if (xml.isBlank() || feed.items.isEmpty()) return feed
        val blocks = itemRegex.findAll(xml).map { it.groupValues[1] }.toList()
        if (blocks.isEmpty()) return feed
        val channelEnd = xml.indexOf("<item", ignoreCase = true).takeIf { it > 0 } ?: xml.length
        val channel = xml.substring(0, channelEnd)
        val channelImage = feed.imageUrl.trim()
        val channelDesc = channel.let { firstTag(it, descriptionRegex) }
        val support = fundingRegex.find(channel)?.let { decodeEntities(it.groupValues[1].ifBlank { it.groupValues[2] }).trim() }.orEmpty()
            .takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()

        val byGuid = feed.items.withIndex().associate { (i, item) -> item.guid.trim() to i }
        val metaByIndex = arrayOfNulls<ItemMeta>(feed.items.size)
        blocks.forEachIndexed { blockIdx, block ->
            val guid = firstTag(block, guidRegex).let(::stripCdata).trim()
            val idx = byGuid[guid]?.takeIf { metaByIndex[it] == null } ?: blockIdx.takeIf { it < feed.items.size && metaByIndex[it] == null }
            if (idx != null) metaByIndex[idx] = parseItemMeta(block, channelImage)
        }
        val items = feed.items.mapIndexed { i, item ->
            val meta = metaByIndex.getOrNull(i) ?: return@mapIndexed item
            item.copy(
                richDescriptionHtml = meta.richHtml,
                artworkUrl = meta.artworkUrl,
                explicit = meta.explicit,
                seasonNumber = meta.seasonNumber,
                episodeNumber = meta.episodeNumber,
                episodeType = meta.episodeType,
                link = meta.linkOverride.ifBlank { item.link },
            )
        }
        return feed.copy(
            descriptionHtml = channelDesc,
            supportUrl = support,
            items = items,
        )
    }

    fun parseItemMeta(block: String, channelImage: String = ""): ItemMeta {
        val encoded = firstTag(block, contentEncodedRegex)
        val desc = firstTag(block, descriptionRegex)
        val rich = normalizeHtml(encoded.ifBlank { desc })
        val image = itunesImageRegex.find(block)?.let { match ->
            decodeEntities(match.groupValues[1].ifBlank { match.groupValues[2] }).trim()
        }.orEmpty()
        val artwork = if (image.startsWith("http") && image != channelImage) image else ""
        val explicitRaw = explicitTag(block, explicitRegex).lowercase()
        val explicit = explicitRaw in setOf("yes", "true", "explicit", "1")
        val season = explicitTag(block, seasonRegex).toIntOrNull() ?: 0
        val epNum = explicitTag(block, episodeRegex).toIntOrNull() ?: 0
        val epType = explicitTag(block, episodeTypeRegex).lowercase()
        val link = stripCdata(firstTag(block, linkRegex)).trim()
            .takeIf { it.startsWith("http://") || it.startsWith("https://") }.orEmpty()
        return ItemMeta(rich, artwork, explicit, season.coerceAtLeast(0), epNum.coerceAtLeast(0), epType, link)
    }

    /** 从章节 JSON 原文（Podcasting 2.0 chapters）取每章 img / url，按 startSec 对齐到已解析章节列表。 */
    fun enrichChapters(rawJson: String, base: List<Chapter>): List<Chapter> {
        if (base.isEmpty() || rawJson.isBlank()) return base
        val metas = parseChapterMetas(rawJson)
        if (metas.isEmpty()) return base
        val queues = metas.groupBy { it.startSec }.mapValues { ArrayDeque(it.value) }
        return base.map { ch ->
            val q = queues[ch.startSec] ?: return@map ch
            val meta = q.removeFirstOrNull() ?: return@map ch
            ch.copy(img = meta.img.ifBlank { ch.img }, url = meta.url.ifBlank { ch.url })
        }
    }

    fun parseChapterMetas(rawJson: String): List<ChapterMeta> {
        val start = rawJson.indexOf('[')
        val end = rawJson.lastIndexOf(']')
        if (start < 0 || end <= start) return emptyList()
        val body = rawJson.substring(start + 1, end)
        val objRegex = Regex("(?s)\\{.*?\\}")
        val out = ArrayList<ChapterMeta>()
        objRegex.findAll(body).forEach { m ->
            val o = m.value
            val seconds = Regex("(?i)\"start(?:Time)?\"\\s*:\\s*([0-9]+(?:\\.[0-9]+)?)")
                .find(o)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@forEach
            val img = jsonString(o, "img").takeIf { it.startsWith("http") }.orEmpty()
            val url = jsonString(o, "url").ifBlank { jsonString(o, "href") }
                .takeIf { it.startsWith("http") }.orEmpty()
            out.add(ChapterMeta(seconds.toInt().coerceAtLeast(0), img, url))
        }
        return out
    }

    private fun jsonString(obj: String, key: String): String {
        val m = Regex("\"" + key + "\"\\s*:\\s*\"((?:\\\\.|[^\"\\\\])*)\"").find(obj) ?: return ""
        return unescapeJson(m.groupValues[1]).trim()
    }

    private fun unescapeJson(s: String): String = s
        .replace("\\u0026", "&")
        .replace("\\/", "/")
        .replace("\\\"", "\"")
        .replace("\\\\", "\\")

    private fun firstTag(block: String, regex: Regex): String =
        regex.find(block)?.groupValues?.getOrNull(1)?.trim().orEmpty()

    private fun explicitTag(block: String, regex: Regex): String =
        stripCdata(firstTag(block, regex)).trim()

    private fun stripCdata(raw: String): String {
        val m = Regex("(?s)<!\\[CDATA\\[(.*?)\\]\\]>").find(raw)
        return m?.groupValues?.get(1) ?: raw
    }

    private fun normalizeHtml(raw: String): String {
        val text = stripCdata(raw).trim()
        if (text.isEmpty()) return ""
        // 去除 XML 包裹里的多余空行，保留原始标签（p / a / br / strong / ul / li / h*）。
        return text.replace(Regex("\\r\\n?"), "\n")
            .replace(Regex("\\n{3,}"), "\n\n")
            .trim()
    }

    fun decodeEntities(raw: String): String {
        if (!raw.contains('&')) return raw
        return raw
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")
            .replace("&#x2F;", "/")
            .replace("&nbsp;", " ")
            .replace(Regex("&#(\\d+);")) { m -> m.groupValues[1].toIntOrNull()?.toChar()?.toString() ?: m.value }
            .replace(Regex("&#x([0-9a-fA-F]+);")) { m -> m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value }
    }
}

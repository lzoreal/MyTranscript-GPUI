package com.myt.cover.data

import com.myt.cover.model.Alternate
import com.myt.cover.model.Chapter
import com.myt.cover.model.Person
import com.myt.cover.rust.RustCore
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

data class RssFeed(
    val title: String,
    val description: String,
    val link: String,
    val imageUrl: String,
    val items: List<RssItem>,
    /** 频道简介原始 HTML 与支持链接（富文本增强层填充，旧解析器留空）。 */
    val descriptionHtml: String = "",
    val supportUrl: String = "",
)

data class RssItem(
    val guid: String,
    val title: String,
    val pubDateMillis: Long?,
    val durationSec: Int,
    val audioUrl: String?,
    val videoUrl: String?,
    val videoMime: String?,
    val description: String,
    val link: String,
    val transcriptUrl: String?,
    val chapters: List<Chapter>,
    val chaptersUrl: String?,
    val imageUrl: String,
    val persons: List<Person> = emptyList(),
    val alternates: List<Alternate> = emptyList(),
    /** 以下为富文本 / 元数据增强层字段，默认空值保持旧解析器与 Rust 内核相等。 */
    val richDescriptionHtml: String = "",
    val artworkUrl: String = "",
    val explicit: Boolean = false,
    val seasonNumber: Int = 0,
    val episodeNumber: Int = 0,
    val episodeType: String = "",
)

/**
 * 纯 JVM 的播客 RSS 2.0 解析器：频道/单集、音频与视频 enclosure、podcast:transcript、
 * podcast:chapters（JSON 指针）与 psc:chapter（内联章节）。
 * 不依赖 Android API，可直接在 JVM 单测里覆盖；网络请求与缓存由 PodcastFeedRepository 负责。
 */
object PodcastRss {
    private val itemRegex = Regex("(?is)<item(?:\\s[^>]*)?>(.*?)</item>")
    private val enclosureRegex = Regex("(?is)<enclosure\\b([^>]*?)/?>")
    private val transcriptTagRegex = Regex("(?is)<podcast:transcript\\b([^>]*?)/?>")
    private val chaptersTagRegex = Regex("(?is)<podcast:chapters\\b([^>]*?)/?>")
    private val inlineChapterRegex = Regex("(?is)<(?:psc|podcast):chapter\\b([^>]*?)/?>")
    private val attrUrlRegex = Regex("(?i)\\burl\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val attrTypeRegex = Regex("(?i)\\btype\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val attrStartRegex = Regex("(?i)\\bstart(?:Time)?\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val attrTitleRegex = Regex("(?i)\\btitle\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val personTagRegex = Regex(
        "(?is)<podcast:person\\b([^>]*?)/>|<podcast:person\\b([^>]*)>(.*?)</podcast:person>"
    )
    private val alternateTagRegex = Regex(
        "(?is)<podcast:alternateEnclosure\\b([^>]*?)/>|<podcast:alternateEnclosure\\b([^>]*)>(.*?)</podcast:alternateEnclosure>"
    )
    private val podcastSourceRegex = Regex("(?is)<podcast:source\\b([^>]*?)/?>")
    private val itunesImageRegex =
        Regex("(?is)<itunes:image\\b[^>]*?\\bhref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
    private val channelImageTagRegex =
        Regex("(?is)<image\\b[^>]*>.*?<url>(.*?)</url>", RegexOption.DOT_MATCHES_ALL)
    private val digitsRegex = Regex("(\\d+)")
    private val whitespaceRegex = Regex("\\s+")
    private val brRegex = Regex("(?i)<br\\s*/?>")
    private val paragraphEndRegex = Regex("(?i)</p\\s*>")
    private val listItemRegex = Regex("(?i)<li\\b[^>]*>")
    private val htmlTagRegex = Regex("(?s)<[^>]+>")
    private val sentenceGapRegex = Regex("([.!?])(?=[A-Z])")
    private val spaceBeforePunctRegex = Regex("\\s+([.,!?;:])")
    private val hexEntityRegex = Regex("&#x([0-9a-fA-F]+);")
    private val decimalEntityRegex = Regex("&#(\\d+);")
    private val shortDateFormatter = DateTimeFormatter.ofPattern("M月d日")
    private val rfc1123Formatter = DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss Z", Locale.US)
    private val rssZoneOffsets = mapOf(
        "PST" to "-0800", "PDT" to "-0700",
        "MST" to "-0700", "MDT" to "-0600",
        "CST" to "-0600", "CDT" to "-0500",
        "EST" to "-0500", "EDT" to "-0400",
        "UTC" to "+0000", "GMT" to "+0000",
    )
    private val namedEntities = mapOf(
        "&nbsp;" to " ", "&amp;" to "&", "&quot;" to "\"", "&apos;" to "'", "&#39;" to "'",
        "&lt;" to "<", "&gt;" to ">", "&hellip;" to "…", "&mdash;" to "—", "&ndash;" to "–",
        "&rsquo;" to "’", "&lsquo;" to "‘", "&ldquo;" to "“", "&rdquo;" to "”", "&copy;" to "©",
    )
    private val attrCache = ConcurrentHashMap<String, Regex>()
    private val tagCache = ConcurrentHashMap<String, Regex>()

    // ---------- 共享 Rust 内核门面（mt_mobile::podcast；不可用 / 失败时回退 *Kotlin） ----------

    fun parseFeed(xml: String, maxItems: Int = 300): RssFeed {
        RustCore.podcastParseFeed(xml, maxItems)?.let { return it }
        return parseFeedKotlin(xml, maxItems)
    }

    fun parsePersons(block: String): List<Person> =
        RustCore.podcastParsePersons(block) ?: parsePersonsKotlin(block)

    fun parseAlternates(block: String): List<Alternate> =
        RustCore.podcastParseAlternates(block) ?: parseAlternatesKotlin(block)

    fun parseChaptersJson(raw: String): List<Chapter> =
        RustCore.podcastParseChaptersJson(raw) ?: parseChaptersJsonKotlin(raw)

    fun parseInlineChapters(block: String): List<Chapter> =
        RustCore.podcastParseInlineChapters(block) ?: parseInlineChaptersKotlin(block)

    fun parseTimecode(raw: String): Double? {
        val r = RustCore.podcastParseTimecode(raw)
        if (r != null) return if (r.isPresent) r.asDouble else null
        return parseTimecodeKotlin(raw)
    }

    fun parseDurationSeconds(raw: String): Int =
        RustCore.podcastParseDurationSeconds(raw) ?: parseDurationSecondsKotlin(raw)

    fun parseDateMillis(raw: String): Long? {
        val r = RustCore.podcastParseDateMillis(raw)
        if (r != null) return if (r.isPresent) r.asLong else null
        return parseDateMillisKotlin(raw)
    }

    fun relativeDateLabel(epochMillis: Long, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val offset = zone.rules.getOffset(Instant.ofEpochMilli(epochMillis)).totalSeconds
        RustCore.podcastRelativeDate(epochMillis, nowMillis, offset)?.let { return it }
        return relativeDateLabelKotlin(epochMillis, nowMillis, zone)
    }

    fun stableHash(value: String, length: Int = 12): String =
        RustCore.podcastStableHash(value, length) ?: stableHashKotlin(value, length)

    fun hostOf(url: String): String =
        RustCore.podcastHostOf(url) ?: hostOfKotlin(url)

    fun stripHtml(value: String): String =
        RustCore.podcastStripHtml(value) ?: stripHtmlKotlin(value)

    fun decodeEntities(value: String): String =
        RustCore.podcastDecodeEntities(value) ?: decodeEntitiesKotlin(value)

    fun parseFeedKotlin(xml: String, maxItems: Int = 300): RssFeed {
        require(xml.isNotBlank()) { "RSS 内容为空" }
        val firstItem = itemRegex.find(xml)
        val head = if (firstItem != null) xml.substring(0, firstItem.range.first) else xml
        val channelTitle = tagValue(head, "title").orEmpty().trim()
        val channelDescription = stripHtmlKotlin(
            tagValue(head, "description") ?: tagValue(head, "itunes:summary") ?: tagValue(head, "content:encoded").orEmpty()
        )
        val channelLink = tagValue(head, "link").orEmpty().trim()
        val channelImage = itunesImageRegex
            .find(head)?.let { it.groups[1]?.value ?: it.groups[2]?.value }
            ?: channelImageTagRegex.find(head)?.groupValues?.get(1)
            ?: ""
        val image = decodeEntitiesKotlin(channelImage.trim())

        val items = ArrayList<RssItem>()
        if (firstItem != null) {
            var match: MatchResult? = firstItem
            while (match != null && items.size < maxItems.coerceAtLeast(1)) {
                parseItemKotlin(match.groupValues[1], image)?.let { items.add(it) }
                match = itemRegex.find(xml, match.range.last + 1)
            }
        }
        return RssFeed(
            title = channelTitle,
            description = channelDescription,
            link = channelLink,
            imageUrl = image,
            items = items,
        )
    }

    private fun parseItemKotlin(block: String, channelImage: String): RssItem? {
        val title = stripHtmlKotlin(tagValue(block, "title") ?: tagValue(block, "itunes:title").orEmpty()).ifBlank { "未命名单集" }
        val guid = tagValue(block, "guid")?.ifBlank { null }
            ?: tagValue(block, "link")?.ifBlank { null }
            ?: title
        val pubRaw = tagValue(block, "pubDate") ?: tagValue(block, "published") ?: tagValue(block, "updated")
        val pubMillis = pubRaw?.let(::parseDateMillis)
        val duration = parseDurationSecondsKotlin(
            tagValue(block, "itunes:duration") ?: tagValue(block, "podcast:duration") ?: ""
        )
        var audioUrl: String? = null
        var videoUrl: String? = null
        var videoMime: String? = null
        enclosureRegex.findAll(block).forEach { m ->
            val attrs = m.groupValues[1]
            val url = attr(attrs, attrUrlRegex)?.takeIf { it.startsWith("http://") || it.startsWith("https://") } ?: return@forEach
            val mime = attr(attrs, attrTypeRegex).orEmpty().lowercase(Locale.US)
            val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
            when {
                mime.startsWith("audio/") || mime == "application/ogg" || path.endsWithAny(
                    ".mp3", ".m4a", ".aac", ".ogg", ".opus", ".wav", ".flac"
                ) -> if (audioUrl == null) audioUrl = url
                mime.startsWith("video/") || path.endsWithAny(
                    ".mp4", ".m4v", ".mov", ".webm", ".m3u8", ".ts"
                ) -> if (videoUrl == null) {
                    videoUrl = url
                    videoMime = mime.ifBlank { null }
                }
            }
        }
        val rawDescription = tagValue(block, "description")
            ?: tagValue(block, "itunes:summary")
            ?: tagValue(block, "content:encoded")
            ?: ""
        val transcriptUrl = transcriptTagRegex.findAll(block).mapNotNull { m ->
            val attrs = m.groupValues[1]
            val url = attr(attrs, attrUrlRegex)?.takeIf { it.startsWith("http") } ?: return@mapNotNull null
            val mime = attr(attrs, attrTypeRegex).orEmpty().lowercase(Locale.US)
            url to mime
        }.toList().let { list ->
            list.firstOrNull { it.second.contains("json") }?.first
                ?: list.firstOrNull { it.second.isBlank() || it.second.startsWith("text/") || it.second.contains("json") }?.first
        }
        val chaptersUrl = chaptersTagRegex.find(block)?.let { m ->
            attr(m.groupValues[1], attrUrlRegex)?.takeIf { it.startsWith("http") }
        }
        val inlineChapters = parseInlineChaptersKotlin(block)
        val itemImage = itunesImageRegex
            .find(block)?.let { it.groups[1]?.value ?: it.groups[2]?.value }
            ?.let(::decodeEntities)?.trim().orEmpty()
        return RssItem(
            guid = guid,
            title = title,
            pubDateMillis = pubMillis,
            durationSec = duration,
            audioUrl = audioUrl ?: videoUrl,
            videoUrl = videoUrl,
            videoMime = videoMime,
            description = stripHtmlKotlin(rawDescription),
            link = tagValue(block, "link").orEmpty().trim(),
            transcriptUrl = transcriptUrl,
            chapters = inlineChapters,
            chaptersUrl = chaptersUrl,
            imageUrl = itemImage.ifBlank { channelImage },
            persons = parsePersonsKotlin(block),
            alternates = parseAlternatesKotlin(block),
        )
    }

    /** `<podcast:person role="host" group="cast" name="...">`：自闭合与成对标签都认，成对且无 name 属性时取标签内文本。 */
    fun parsePersonsKotlin(block: String): List<Person> {
        if (!block.contains("podcast:person", ignoreCase = true)) return emptyList()
        val out = ArrayList<Person>()
        personTagRegex.findAll(block).forEach { m ->
            val selfClosing = m.groups[1] != null
            val attrs = if (selfClosing) m.groups[1]?.value.orEmpty() else m.groups[2]?.value.orEmpty()
            val body = if (selfClosing) null else m.groups[3]?.value
            var name = attrValue(attrs, "name").orEmpty().trim()
            if (name.isEmpty() && body != null) {
                name = decodeEntitiesKotlin(stripHtmlKotlin(body)).trim()
            }
            if (name.isNotEmpty()) {
                out.add(
                    Person(
                        name = name,
                        role = attrValue(attrs, "role").orEmpty().trim(),
                        group = attrValue(attrs, "group").orEmpty().trim(),
                    )
                )
            }
        }
        return out
    }

    /** `<podcast:alternateEnclosure type title length><podcast:source uri="..."/></...>`：没有 source uri 的丢弃。 */
    fun parseAlternatesKotlin(block: String): List<Alternate> {
        if (!block.contains("podcast:alternateEnclosure", ignoreCase = true)) return emptyList()
        val out = ArrayList<Alternate>()
        alternateTagRegex.findAll(block).forEach { m ->
            val selfClosing = m.groups[1] != null
            val attrs = if (selfClosing) m.groups[1]?.value.orEmpty() else m.groups[2]?.value.orEmpty()
            val body = if (selfClosing) null else m.groups[3]?.value
            if (body == null) return@forEach
            val source = podcastSourceRegex.find(body) ?: return@forEach
            val uri = attrValue(source.groupValues[1], "uri").orEmpty().trim()
            if (uri.isEmpty()) return@forEach
            val typ = attrValue(attrs, "type").orEmpty().trim()
            val title = attrValue(attrs, "title").orEmpty().trim().ifEmpty { typ }
            val bytes = attrValue(attrs, "length")?.trim()?.toLongOrNull() ?: 0L
            out.add(
                Alternate(
                    video = typ.lowercase(Locale.ROOT).contains("video"),
                    title = title,
                    kind = typ,
                    bytes = bytes,
                    uri = uri,
                )
            )
        }
        return out
    }

    /** Podcast Namespace JSON Chapters（version 1.x）：chapters[].startTime 为秒，兼容 HH:MM:SS 字符串。 */
    fun parseChaptersJsonKotlin(raw: String): List<Chapter> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return emptyList()
        val array: JSONArray = runCatching {
            if (trimmed.startsWith("[")) JSONArray(trimmed) else JSONObject(trimmed).optJSONArray("chapters") ?: JSONArray()
        }.getOrNull() ?: return emptyList()
        val result = ArrayList<Chapter>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val title = (obj.optString("title").ifBlank { obj.optString("name") }).trim()
            if (title.isEmpty()) continue
            val startRaw: Any? = when {
                obj.has("startTime") -> obj.opt("startTime")
                obj.has("start") -> obj.opt("start")
                else -> obj.opt("time")
            }
            val start = parseStartValue(startRaw) ?: continue
            if (start >= 0.0) result.add(Chapter(title, start.toInt()))
        }
        return normalizeChapters(result)
    }

    /** 内联 Podlove Simple Chapters（psc:chapter start="00:12:30" title="..."）。 */
    fun parseInlineChaptersKotlin(block: String): List<Chapter> {
        if (!block.contains("chapter", ignoreCase = true)) return emptyList()
        val result = ArrayList<Chapter>()
        inlineChapterRegex.findAll(block).forEach { m ->
            val attrs = m.groupValues[1]
            val titleRaw = attr(attrs, attrTitleRegex)?.trim().orEmpty()
            if (titleRaw.isEmpty()) return@forEach
            val startRaw = attr(attrs, attrStartRegex) ?: return@forEach
            val start = parseTimecodeKotlin(startRaw) ?: return@forEach
            if (start >= 0.0) result.add(Chapter(stripHtmlKotlin(titleRaw), start.toInt()))
        }
        return normalizeChapters(result)
    }

    private fun normalizeChapters(chapters: List<Chapter>): List<Chapter> {
        val sorted = chapters.sortedWith(compareBy<Chapter> { it.startSec }.thenBy { it.title })
        val seen = HashSet<String>()
        return sorted.filter { seen.add("${it.startSec}|${it.title.lowercase(Locale.US)}") }
    }

    fun parseTimecodeKotlin(raw: String): Double? {
        val text = raw.trim()
        if (text.isEmpty()) return null
        val parts = text.split(':')
        val value = try {
            when (parts.size) {
                1 -> parts[0].toDoubleOrNull()
                2 -> parts[0].toDouble() * 60.0 + parts[1].toDouble()
                3 -> parts[0].toDouble() * 3600.0 + parts[1].toDouble() * 60.0 + parts[2].toDouble()
                else -> null
            }
        } catch (_: NumberFormatException) {
            null
        }
        return value?.takeIf { it.isFinite() }
    }

    private fun parseStartValue(value: Any?): Double? = when (value) {
        null -> null
        is Number -> value.toDouble()
        is String -> value.trim().toDoubleOrNull() ?: parseTimecodeKotlin(value)
        else -> null
    }

    fun parseDurationSecondsKotlin(raw: String): Int {
        val text = raw.trim()
        if (text.isEmpty()) return 0
        val tc = parseTimecodeKotlin(text)
        return if (tc != null && tc.isFinite() && tc > 0.0) {
            tc.toInt()
        } else {
            digitsRegex.find(text)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }
    }

    /** 播客 pubDate 常见 RFC 1123（GMT / +0000 / PST 等）；统一成毫秒时间戳。 */
    fun parseDateMillisKotlin(raw: String): Long? {
        val cleaned = raw.trim().replace(whitespaceRegex, " ")
        if (cleaned.isEmpty()) return null
        var normalized = cleaned
        for ((name, offset) in rssZoneOffsets) {
            if (normalized.endsWith(" $name")) {
                normalized = normalized.dropLast(name.length) + offset
                break
            }
        }
        return runCatching { OffsetDateTime.parse(normalized, rfc1123Formatter).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(cleaned).toEpochMilli() }
            .getOrNull()
    }

    fun relativeDateLabelKotlin(epochMillis: Long, nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val date = Instant.ofEpochMilli(epochMillis)
        val base = Instant.ofEpochMilli(nowMillis)
        val d = Duration.between(date, base)
        if (d.isNegative) {
            return shortDateFormatter.withZone(zone).format(date)
        }
        val minutes = d.toMinutes()
        val hours = d.toHours()
        val days = d.toDays()
        return when {
            minutes < 60 -> "刚刚"
            hours < 24 -> "${hours} 小时前"
            days == 1L -> "昨天"
            days < 7 -> "${days} 天前"
            days < 30 -> "${days / 7} 周前"
            else -> DateTimeFormatter.ofPattern("M月d日").withZone(zone).format(date)
        }
    }

    fun stableHashKotlin(value: String, length: Int = 12): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(value.toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }
        return hex.take(length.coerceIn(4, hex.length))
    }

    fun hostOfKotlin(url: String): String {
        val host = runCatching { URI(url.trim()).host }.getOrNull()
        return host?.removePrefix("www.")?.takeIf { it.isNotBlank() } ?: url
    }

    fun stripHtmlKotlin(value: String): String {
        if (value.isBlank()) return ""
        var text = value
            .replace(brRegex, " ")
            .replace(paragraphEndRegex, " ")
            .replace(listItemRegex, " · ")
            .replace(htmlTagRegex, " ")
        text = decodeEntitiesKotlin(text)
        text = text.replace(sentenceGapRegex, "$1 ")
        text = text.replace(spaceBeforePunctRegex, "$1")
        return text.replace(whitespaceRegex, " ").trim()
    }

    fun decodeEntitiesKotlin(value: String): String {
        if (!value.contains('&')) return value
        var text = value
            .replace(hexEntityRegex) { m ->
                m.groupValues[1].toIntOrNull(16)?.let { code ->
                    runCatching { String(Character.toChars(code)) }.getOrDefault("")
                } ?: ""
            }
            .replace(decimalEntityRegex) { m ->
                m.groupValues[1].toIntOrNull()?.let { code ->
                    runCatching { String(Character.toChars(code)) }.getOrDefault("")
                } ?: ""
            }
        for ((entity, replacement) in namedEntities) {
            text = text.replace(entity, replacement)
        }
        return text
    }

    private fun tagValue(block: String, tag: String): String? {
        val regex = tagCache.getOrPut(tag) {
            val escaped = Regex.escape(tag)
            Regex("(?is)<$escaped(?:\\s[^>]*)?>(.*?)</$escaped>")
        }
        val raw = regex.find(block)?.groupValues?.get(1) ?: return null
        var text = raw.trim()
        if (text.startsWith("<![CDATA[") && text.endsWith("]]>")) {
            text = text.substring(9, text.length - 3).trim()
        }
        return decodeEntitiesKotlin(text)
    }

    private fun attr(source: String, regex: Regex): String? {
        val m = regex.find(source) ?: return null
        return (m.groups[1]?.value ?: m.groups[2]?.value)?.let(::decodeEntities)
    }

    private fun attrValue(attrs: String, name: String): String? {
        val regex = attrCache.getOrPut(name) {
            Regex("(?i)\\b${Regex.escape(name)}\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')")
        }
        return attr(attrs, regex)
    }

    private fun String.endsWithAny(vararg suffixes: String): Boolean = suffixes.any { endsWith(it) }
}

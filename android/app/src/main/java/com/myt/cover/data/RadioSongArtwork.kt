package com.myt.cover.data

import java.net.URLEncoder

/**
 * 电台在播歌曲的封面自动匹配规则（纯逻辑，JVM 单测直接覆盖）：
 * 台方只给了「艺人 + 歌名」时，用公开 iTunes Search API 按曲目查专辑封面；
 * 结果统一升级为 600×600bb，只接受 https。
 */
object RadioSongArtworkRules {
    /** 搜索词：艺人 + 歌名去重去空；歌名为空返回 null（不发起匹配）。 */
    fun term(artist: String?, title: String?): String? {
        val t = title.orEmpty().trim()
        if (t.isEmpty()) return null
        val a = artist.orEmpty().trim()
        if (a.isEmpty()) return t
        // ICY 标题有时已把「艺人 - 歌名」塞进 title，避免重复拼艺人与歌名。
        if (t.lowercase().startsWith(a.lowercase())) return t
        return "$a $t"
    }

    /** iTunes Search URL（media=music, entity=song, limit=1）；无有效歌名返回 null。 */
    fun searchUrl(artist: String?, title: String?): String? {
        val q = term(artist, title) ?: return null
        val encoded = runCatching { URLEncoder.encode(q, "UTF-8").replace("+", "%20") }.getOrNull() ?: return null
        return "https://itunes.apple.com/search?media=music&entity=song&limit=1&term=$encoded"
    }

    /** 把 Apple 专辑封面的 30/60/100 尺寸换成 600×600bb；非 https 返回 null。 */
    fun upgradeArtwork(url: String?): String? {
        val raw = url?.trim().orEmpty()
        if (!RadioNowPlayingRules.isHttpsUrl(raw)) return null
        return Regex("/\\d+x\\d+bb\\.(jpg|jpeg|png|webp)", RegexOption.IGNORE_CASE)
            .replace(raw, "/600x600bb.\$1")
            .ifBlank { null }
    }

    /** 从 iTunes Search JSON 取第一条结果的封面；无结果 / 坏 JSON / 非 https 返回 null。 */
    fun parseArtwork(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val results = runCatching { org.json.JSONObject(trimmed).optJSONArray("results") }.getOrNull() ?: return null
        val first = results.optJSONObject(0) ?: return null
        val art = first.optString("artworkUrl100").ifBlank { first.optString("artworkUrl60") }
        return upgradeArtwork(art)
    }
}
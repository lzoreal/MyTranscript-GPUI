package com.myt.cover.reader

import org.json.JSONArray
import org.json.JSONObject

/** 句子书签（长按字幕/文字稿一句 → 加为书签）。 */
data class BookmarkItem(
    val id: String,
    val episodeId: String,
    val episodeTitle: String,
    val showName: String,
    val en: String,
    val zh: String,
    val startSec: Double,
    val at: Long,
    /** 用户改名后的书签标题；空串时展示原句（旧数据默认空串）。 */
    val title: String = "",
) {
    val key: String get() = episodeId + "@" + String.format(java.util.Locale.US, "%.2f", startSec)
}

object Bookmarks {
    const val MAX = 500

    fun keyOf(episodeId: String, startSec: Double): String =
        episodeId + "@" + String.format(java.util.Locale.US, "%.2f", startSec)

    fun encode(items: List<BookmarkItem>): String {
        val arr = JSONArray()
        items.forEach { b ->
            arr.put(
                JSONObject()
                    .put("id", b.id)
                    .put("episodeId", b.episodeId)
                    .put("episodeTitle", b.episodeTitle)
                    .put("showName", b.showName)
                    .put("en", b.en)
                    .put("zh", b.zh)
                    .put("startSec", b.startSec)
                    .put("at", b.at)
                    .put("title", b.title)
            )
        }
        return arr.toString()
    }

    fun decode(raw: String?): List<BookmarkItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val epId = o.optString("episodeId")
                if (epId.isBlank()) return@mapNotNull null
                BookmarkItem(
                    id = o.optString("id").ifBlank { o.optString("episodeId") + "@" + o.optDouble("startSec", 0.0) },
                    episodeId = epId,
                    episodeTitle = o.optString("episodeTitle"),
                    showName = o.optString("showName"),
                    en = o.optString("en"),
                    zh = o.optString("zh"),
                    startSec = o.optDouble("startSec", 0.0),
                    at = o.optLong("at", 0L),
                    title = o.optString("title", ""),
                )
            }
        }.getOrDefault(emptyList())
    }
}
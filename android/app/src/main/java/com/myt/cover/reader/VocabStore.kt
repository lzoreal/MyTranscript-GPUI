package com.myt.cover.reader

import org.json.JSONArray
import org.json.JSONObject

/** 生词本条目：单词 + 用户释义 + 出处句子与时间点。 */
data class VocabItem(
    val word: String,
    val meaning: String,
    val episodeId: String,
    val context: String,
    val startSec: Double,
    val known: Boolean,
    val at: Long,
)

object VocabStore {
    const val MAX = 1000

    fun keyOf(word: String): String = word.trim().lowercase()

    fun encode(items: List<VocabItem>): String {
        val arr = JSONArray()
        items.forEach { v ->
            arr.put(
                JSONObject()
                    .put("word", v.word)
                    .put("meaning", v.meaning)
                    .put("episodeId", v.episodeId)
                    .put("context", v.context)
                    .put("startSec", v.startSec)
                    .put("known", v.known)
                    .put("at", v.at)
            )
        }
        return arr.toString()
    }

    fun decode(raw: String?): List<VocabItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val word = o.optString("word")
                if (word.isBlank()) return@mapNotNull null
                VocabItem(
                    word = word,
                    meaning = o.optString("meaning"),
                    episodeId = o.optString("episodeId"),
                    context = o.optString("context"),
                    startSec = o.optDouble("startSec", 0.0),
                    known = o.optBoolean("known", false),
                    at = o.optLong("at", 0L),
                )
            }
        }.getOrDefault(emptyList())
    }

    /**
     * 无本地词典时的轻量「教材释义」：根据词形给出词性/常见义提示占位，
     * 真正的释义由用户在查词卡里编辑保存；不联网、不编造词典释义。
     */
    fun fallbackMeaning(word: String): String {
        val w = word.trim().lowercase()
        if (w.isEmpty()) return ""
        val suffix = when {
            w.endsWith("ing") -> "（-ing 形式）"
            w.endsWith("ed") -> "（-ed 过去式/过去分词）"
            w.endsWith("s") && !w.endsWith("ss") -> "（复数/第三人称单数）"
            w.endsWith("ly") -> "（副词 -ly）"
            else -> ""
        }
        return suffix
    }
}
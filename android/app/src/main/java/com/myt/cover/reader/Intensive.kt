package com.myt.cover.reader

import org.json.JSONArray
import org.json.JSONObject

/** 本集精听笔记（复述文本）。 */
data class NoteItem(
    val episodeId: String,
    val title: String,
    val body: String,
    val at: Long,
)

/**
 * 「精听四步」（对齐 gpui-probe `src/player/intensive.rs`）：
 * 盲听 / 看稿 / 跟读 / 复述；进度按集落盘，提示文案与空态逐字对齐。
 */
object Intensive {

    val NAMES = listOf("盲听", "看稿", "跟读", "复述")

    val HINTS = listOf(
        "先不看文字，听 30 秒抓大意。文字会被模糊，但不锁滚动。",
        "恢复文字：对着当前句看一遍生词和连读。",
        "当前句连播 3 遍，跟着音频开口。",
        "合上文字，用一句话复述；写下来就存进本集笔记。",
    )

    const val DONE_HINT = "这集四步都走完了。可以重来，或去下一集。"

    fun defaultSteps(): List<Boolean> = List(4) { false }

    /** 当前步骤里第一个未完成的下标；四步都完成返回 null。 */
    fun nextStep(steps: List<Boolean>): Int? {
        for (i in 0 until 4) if (steps.getOrNull(i) != true) return i
        return null
    }

    fun doneCount(steps: List<Boolean>): Int = (0 until 4).count { steps.getOrNull(it) == true }

    fun hint(steps: List<Boolean>): String = nextStep(steps)?.let { HINTS[it] } ?: DONE_HINT

    fun markStep(steps: List<Boolean>, index: Int): List<Boolean> {
        val out = MutableList(4) { steps.getOrNull(it) == true }
        if (index in 0..3) out[index] = true
        return out
    }

    fun normalizeSteps(steps: List<Boolean>?): List<Boolean> = List(4) { steps?.getOrNull(it) == true }

    // ---------- 持久化编解码 ----------

    fun encodeProgress(progress: Map<String, List<Boolean>>): String {
        val root = JSONObject()
        progress.forEach { (id, steps) ->
            val arr = JSONArray()
            for (i in 0 until 4) arr.put(steps.getOrNull(i) == true)
            root.put(id, arr)
        }
        return root.toString()
    }

    fun decodeProgress(raw: String?): Map<String, List<Boolean>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, List<Boolean>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val arr = root.optJSONArray(id) ?: continue
            val steps = List(4) { i -> arr.optBoolean(i, false) }
            if (steps.any { it }) out[id] = steps
        }
        return out
    }

    fun encodeNotes(notes: List<NoteItem>): String {
        val arr = JSONArray()
        notes.forEach { n ->
            arr.put(
                JSONObject()
                    .put("episodeId", n.episodeId)
                    .put("title", n.title)
                    .put("body", n.body)
                    .put("at", n.at)
            )
        }
        return arr.toString()
    }

    fun decodeNotes(raw: String?): List<NoteItem> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<NoteItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val episodeId = o.optString("episodeId").trim()
            val body = o.optString("body").trim()
            if (episodeId.isEmpty() || body.isEmpty()) continue
            out.add(NoteItem(episodeId, o.optString("title", "精听复述"), body, o.optLong("at", 0L)))
        }
        return out
    }
}

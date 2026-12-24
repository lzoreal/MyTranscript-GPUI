package com.myt.cover.reader

import com.myt.cover.rust.RustCore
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
 * 「精听四步」（对齐 MyTranscript `src/player/intensive.rs`）：
 * 盲听 / 看稿 / 跟读 / 复述；进度按集落盘，提示文案与空态逐字对齐。
 * 步骤推进、提示文案与持久化编解码优先走共享 Rust 内核（`mt_mobile::intensive`），失败时回退 `*Kotlin`。
 */
object Intensive {

    private val NAMES_FALLBACK = listOf("盲听", "看稿", "跟读", "复述")

    val NAMES: List<String> = RustCore.intensiveNames() ?: NAMES_FALLBACK

    private val HINTS_FALLBACK = listOf(
        "先不看文字，听 30 秒抓大意。文字会被模糊，但不锁滚动。",
        "恢复文字：对着当前句看一遍生词和连读。",
        "当前句连播 3 遍，跟着音频开口。",
        "合上文字，用一句话复述；写下来就存进本集笔记。",
    )

    val HINTS: List<String> = RustCore.intensiveHints() ?: HINTS_FALLBACK

    const val DONE_HINT = "这集四步都走完了。可以重来，或去下一集。"

    fun defaultSteps(): List<Boolean> = List(4) { false }

    /** 当前步骤里第一个未完成的下标；四步都完成返回 null。 */
    fun nextStep(steps: List<Boolean>): Int? {
        val r = RustCore.intensiveNextStep(steps)
        if (r != null) return if (r < 0) null else r
        return nextStepKotlin(steps)
    }

    internal fun nextStepKotlin(steps: List<Boolean>): Int? {
        for (i in 0 until 4) if (steps.getOrNull(i) != true) return i
        return null
    }

    fun doneCount(steps: List<Boolean>): Int =
        RustCore.intensiveDoneCount(steps) ?: doneCountKotlin(steps)

    internal fun doneCountKotlin(steps: List<Boolean>): Int = (0 until 4).count { steps.getOrNull(it) == true }

    fun hint(steps: List<Boolean>): String =
        RustCore.intensiveHint(steps) ?: hintKotlin(steps)

    internal fun hintKotlin(steps: List<Boolean>): String = nextStepKotlin(steps)?.let { HINTS_FALLBACK[it] } ?: DONE_HINT

    fun markStep(steps: List<Boolean>, index: Int): List<Boolean> =
        RustCore.intensiveMarkStep(steps, index) ?: markStepKotlin(steps, index)

    internal fun markStepKotlin(steps: List<Boolean>, index: Int): List<Boolean> {
        val out = MutableList(4) { steps.getOrNull(it) == true }
        if (index in 0..3) out[index] = true
        return out
    }

    fun normalizeSteps(steps: List<Boolean>?): List<Boolean> = List(4) { steps?.getOrNull(it) == true }

    // ---------- 持久化编解码 ----------

    fun encodeProgress(progress: Map<String, List<Boolean>>): String =
        RustCore.intensiveEncodeProgress(progress) ?: encodeProgressKotlin(progress)

    internal fun encodeProgressKotlin(progress: Map<String, List<Boolean>>): String {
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
        RustCore.intensiveDecodeProgress(raw)?.let { return it }
        return decodeProgressKotlin(raw)
    }

    internal fun decodeProgressKotlin(raw: String?): Map<String, List<Boolean>> {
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

    fun encodeNotes(notes: List<NoteItem>): String =
        RustCore.intensiveEncodeNotes(notes) ?: encodeNotesKotlin(notes)

    internal fun encodeNotesKotlin(notes: List<NoteItem>): String {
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
        RustCore.intensiveDecodeNotes(raw)?.let { return it }
        return decodeNotesKotlin(raw)
    }

    internal fun decodeNotesKotlin(raw: String?): List<NoteItem> {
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
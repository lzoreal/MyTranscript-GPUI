package com.myt.cover.reader

import com.myt.cover.model.TranscriptLine
import com.myt.cover.rust.RustCore
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.max
import kotlin.math.min

/** 摘录本一条（对齐真壳 distill 的 cards[] 字段，并带 Android 需要的 episodeId / showName）。 */
data class Excerpt(
    val id: String,
    val episodeId: String,
    val title: String,
    val showName: String,
    val start: Double,
    val end: Double,
    val text: String,
    val at: Long,
    val clip: String = "",
)

data class ExcerptWindow(val text: String, val start: Double, val end: Double)

/**
 * 摘录本纯算法（对齐 MyTranscript `mt_core::excerpt` 与真壳 distill）：
 * 「当前句前后各一句」取窗、空白压缩、句下标定位、上限 500、JSON 编解码。
 * 优先走共享 Rust 内核（`mt_mobile::excerpt`），失败 / 内核不可用时回退 `*Kotlin`。
 */
object Excerpts {

    const val EXCERPT_MAX = 500

    /** 当前时间落在哪一句：整数 `hint` 命中就直接认，否则扫到最后一个 `start <= time + 0.05` 的句。 */
    fun cueIndexAt(lines: List<TranscriptLine>, timeSec: Double, hint: Int? = null): Int? {
        RustCore.excerptsCueIndex(lines, timeSec, hint)?.let { r ->
            return if (r.isPresent) r.asInt else null
        }
        return cueIndexAtKotlin(lines, timeSec, hint)
    }

    internal fun cueIndexAtKotlin(lines: List<TranscriptLine>, timeSec: Double, hint: Int? = null): Int? {
        if (hint != null && hint in lines.indices) return hint
        var idx: Int? = null
        for (i in lines.indices) {
            if (lines[i].startSec <= timeSec + 0.05) idx = i else break
        }
        return idx
    }

    /** 取窗：`idx` 前后各一句拼成一段，空白压成一个空格；越界返回 null。 */
    fun window(lines: List<TranscriptLine>, idx: Int): ExcerptWindow? =
        RustCore.excerptsWindow(lines, idx) ?: windowKotlin(lines, idx)

    internal fun windowKotlin(lines: List<TranscriptLine>, idx: Int): ExcerptWindow? {
        if (idx !in lines.indices) return null
        val lo = max(0, idx - 1)
        val hi = min(lines.size, idx + 2)
        val slice = lines.subList(lo, hi)
        val text = slice.joinToString(" ") { it.en }.trim().replace(Regex("\\s+"), " ")
        return ExcerptWindow(text, slice.first().startSec, slice.last().endSec)
    }

    /** 句尾：词级时间戳给不出就退到下一句起点，再不行按 +4 秒估。 */
    fun cueEnd(lines: List<TranscriptLine>, idx: Int): Double =
        RustCore.excerptsCueEnd(lines, idx) ?: cueEndKotlin(lines, idx)

    internal fun cueEndKotlin(lines: List<TranscriptLine>, idx: Int): Double {
        if (idx !in lines.indices) return 0.0
        val line = lines[idx]
        val lastWord = line.words.lastOrNull()
        if (lastWord != null && lastWord.endSec > line.startSec) return lastWord.endSec
        val next = lines.getOrNull(idx + 1)
        if (next != null) return next.startSec
        return line.startSec + 4.0
    }

    /** 新的在最前，上限 500 条。 */
    fun append(items: List<Excerpt>, item: Excerpt, max: Int = EXCERPT_MAX): List<Excerpt> =
        RustCore.excerptsAppend(items, item, max) ?: appendKotlin(items, item, max)

    internal fun appendKotlin(items: List<Excerpt>, item: Excerpt, max: Int = EXCERPT_MAX): List<Excerpt> =
        (listOf(item) + items).take(max.coerceAtLeast(1))

    private fun base36(n: Long): String {
        if (n == 0L) return "0"
        val digits = "0123456789abcdefghijklmnopqrstuvwxyz"
        var v = n
        val out = StringBuilder()
        while (v > 0L) {
            out.append(digits[(v % 36L).toInt()])
            v /= 36L
        }
        return out.reverse().toString()
    }

    /** 本机摘录 id：`dst-<base36 时间戳>-<4 位十六进制>`。 */
    fun newId(nowMs: Long, nonce: Long = nowMs): String =
        RustCore.excerptsNewId(nowMs, nonce) ?: newIdKotlin(nowMs, nonce)

    internal fun newIdKotlin(nowMs: Long, nonce: Long = nowMs): String {
        val hex = String.format(java.util.Locale.US, "%04x", (nonce and 0xffffL).toInt())
        return "dst-${base36(nowMs)}-$hex"
    }

    fun encode(items: List<Excerpt>): String =
        RustCore.excerptsEncode(items) ?: encodeKotlin(items)

    internal fun encodeKotlin(items: List<Excerpt>): String {
        val arr = JSONArray()
        items.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("episodeId", c.episodeId)
                    .put("title", c.title)
                    .put("showName", c.showName)
                    .put("start", c.start)
                    .put("end", c.end)
                    .put("text", c.text)
                    .put("at", c.at)
                    .put("clip", c.clip)
            )
        }
        return arr.toString()
    }

    fun decode(raw: String?): List<Excerpt> {
        if (raw.isNullOrBlank()) return emptyList()
        RustCore.excerptsDecode(raw)?.let { return it }
        return decodeKotlin(raw)
    }

    internal fun decodeKotlin(raw: String?): List<Excerpt> {
        if (raw.isNullOrBlank()) return emptyList()
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Excerpt>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("id").trim()
            val episodeId = o.optString("episodeId").ifBlank { o.optString("ep") }.trim()
            val text = o.optString("text")
            if (id.isEmpty() || episodeId.isEmpty() || text.isEmpty()) continue
            val start = o.optDouble("start", 0.0)
            val end = o.optDouble("end", start)
            if (start.isNaN() || end.isNaN()) continue
            out.add(
                Excerpt(
                    id = id,
                    episodeId = episodeId,
                    title = o.optString("title"),
                    showName = o.optString("showName").ifBlank { o.optString("show") },
                    start = start,
                    end = end,
                    text = text,
                    at = o.optLong("at", 0L),
                    clip = o.optString("clip"),
                )
            )
        }
        return out.take(EXCERPT_MAX)
    }

    /** 导出文件形状：`{version:1, exportedAt, cards:[...]}`。 */
    fun exportJson(items: List<Excerpt>, exportedAt: Long): String =
        RustCore.excerptsExport(items, exportedAt) ?: exportJsonKotlin(items, exportedAt)

    internal fun exportJsonKotlin(items: List<Excerpt>, exportedAt: Long): String {
        val root = JSONObject()
        root.put("version", 1)
        root.put("exportedAt", exportedAt)
        root.put("cards", JSONArray(encodeKotlin(items)))
        return root.toString()
    }
}
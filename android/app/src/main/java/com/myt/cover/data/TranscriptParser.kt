package com.myt.cover.data

import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.TranscriptSource
import com.myt.cover.model.TranscriptResult
import com.myt.cover.model.WordTime
import com.myt.cover.rust.RustCore
import org.json.JSONArray
import org.json.JSONObject

/** 真实文字稿 JSON（segments[] + words[]）与原型双语示例的解析器。 */
object TranscriptParser {

    /** 先走共享 Rust 内核（[RustCore]），内核不可用 / 解析失败再回退纯 Kotlin 实现；最后归并跨句错位的译文。 */
    fun parseLines(raw: String): List<TranscriptLine> =
        mergeSplitTranslations(RustCore.transcriptParse(raw) ?: parseLinesKotlin(raw))

    private val EN_TERMINAL = ".?!…"
    private val ZH_TERMINAL = "。！？!?…"

    /**
     * 合并「英文已断句、译文却跨到下一句」的相邻字幕：
     * 翻译分段与 ASR 英文断句不一致时，上一句译文常常停在半句（无句末标点）而句末标点落到下一句，
     * 例如 `Or did you only realize that was your catchphrase?` 的译文被拆到了下一句
     * `Once we started mocking you on air.` 上，导致文字稿与学习卡片中英错位。
     * 仅在「英文已收句 + 译文未收句 + 下一句译文收句」时把两句合成一条，保留完整时间与词级时间。
     */
    internal fun mergeSplitTranslations(lines: List<TranscriptLine>): List<TranscriptLine> {
        if (lines.size < 2) return lines.mapIndexed { i, l -> if (l.index == i) l else l.copy(index = i) }
        val out = ArrayList<TranscriptLine>(lines.size)
        var i = 0
        while (i < lines.size) {
            val cur = lines[i]
            val next = lines.getOrNull(i + 1)
            val curEn = cur.en.trimEnd()
            val curZh = cur.zh.trimEnd()
            val nextZh = next?.zh?.trimEnd().orEmpty()
            val split = next != null &&
                curZh.isNotEmpty() && nextZh.isNotEmpty() &&
                curEn.lastOrNull()?.let { it in EN_TERMINAL } == true &&
                curZh.lastOrNull()?.let { it !in ZH_TERMINAL } == true &&
                nextZh.lastOrNull()?.let { it in ZH_TERMINAL } == true
            if (split && next != null) {
                val nextEn = next.en.trim()
                val en = if (curEn.isEmpty()) nextEn else if (nextEn.isEmpty()) curEn else "$curEn $nextEn"
                out.add(
                    cur.copy(
                        index = out.size,
                        endSec = if (next.endSec > cur.startSec) next.endSec else cur.endSec,
                        en = en,
                        zh = curZh + next.zh.trim(),
                        words = cur.words + next.words,
                    )
                )
                i += 2
            } else {
                out.add(cur.copy(index = out.size))
                i++
            }
        }
        return out
    }

    /** 纯 Kotlin 解析（JVM 单测、回退路径与真机一致性自检的参照）。 */
    internal fun parseLinesKotlin(raw: String): List<TranscriptLine> {
        val trimmed = raw.trim()
        if (trimmed.startsWith("[")) {
            return parseSimpleArray(JSONArray(trimmed))
        }
        val root = JSONObject(trimmed)
        val segments = root.optJSONArray("segments")
        if (segments != null && segments.length() > 0) {
            return parseSegments(segments)
        }
        val array = root.optJSONArray("lines") ?: root.optJSONArray("transcript")
        if (array != null) return parseSimpleArray(array)
        return emptyList()
    }

    private fun parseSegments(segments: JSONArray): List<TranscriptLine> {
        val lines = ArrayList<TranscriptLine>(segments.length())
        val ends = ArrayList<Double>(segments.length())
        for (i in 0 until segments.length()) {
            val seg = segments.optJSONObject(i) ?: continue
            val start = if (seg.has("startTime")) seg.optDouble("startTime", 0.0) else seg.optLong("start", 0L) / 1000.0
            val end = if (seg.has("endTime")) seg.optDouble("endTime", start + 1.0) else seg.optLong("end", 0L) / 1000.0
            val body = seg.optString("body").ifBlank { seg.optString("text") }
            val parts = body.split("\n", limit = 2).map { it.trim() }.filter { it.isNotEmpty() }
            val en = parts.getOrNull(0) ?: ""
            val zh = parts.getOrNull(1) ?: ""
            val timings = ArrayList<Pair<String, Pair<Double, Double>>>()
            val words = seg.optJSONArray("words")
            if (words != null) {
                for (j in 0 until words.length()) {
                    val arr = words.optJSONArray(j) ?: continue
                    val text = arr.optString(0)
                    val startMs = arr.optLong(1, 0L)
                    val durMs = arr.optLong(2, 0L)
                    timings.add(text to (startMs / 1000.0 to (startMs + durMs) / 1000.0))
                }
            }
            lines.add(
                TranscriptLine(
                    index = lines.size,
                    startSec = if (start.isFinite()) start else 0.0,
                    endSec = if (end.isFinite() && end > start) end else start + 1.0,
                    en = en,
                    zh = zh,
                    // 词表原样入线（词文本、时间以 `words` 数组为准，与共享内核 `mt_core::transcript` 同口径）
                    words = timings.map { (text, range) -> WordTime(text, range.first, range.second) },
                )
            )
            ends.add(end)
        }
        normalizeWords(lines, ends)
        fillMissingWordTimings(lines, ends)
        return lines
    }

    /**
     * 零时长词簇归一化（与共享内核 `mt_core::transcript::normalize_words` 同口径）：
     * 同一毫秒挤着多个词且其中有零时长词时，按 [起点, 下一词起点 / 段尾) 均分，
     * 逐词高亮才会依次经过簇里的每个词，而不是直接跳到簇尾。
     */
    private fun normalizeWords(lines: MutableList<TranscriptLine>, ends: List<Double>) {
        for (ci in lines.indices) {
            val cueEnd = ends.getOrElse(ci) { 0.0 }
            val nextStart = lines.getOrNull(ci + 1)?.startSec
            val ws = lines[ci].words
            val n = ws.size
            val out = ws.toMutableList()
            var i = 0
            while (i < n) {
                val s = out[i].startSec
                var j = i + 1
                while (j < n && out[j].startSec == s) j++
                val anyZero = (i until j).any { out[it].endSec <= out[it].startSec }
                if (anyZero) {
                    var tEnd = if (j < n) out[j].startSec else cueEnd
                    if (tEnd <= s) tEnd = nextStart?.takeIf { it > s } ?: (s + 0.4)
                    val span = tEnd - s
                    if (span > 0) {
                        val step = span / (j - i)
                        for (k in i until j) {
                            val rel = (k - i).toDouble()
                            out[k] = out[k].copy(startSec = s + step * rel, endSec = s + step * (rel + 1))
                        }
                    }
                }
                i = j
            }
            if (out != ws) lines[ci] = lines[ci].copy(words = out)
        }
    }

    private fun parseSimpleArray(array: JSONArray): List<TranscriptLine> {
        val lines = ArrayList<TranscriptLine>(array.length())
        for (i in 0 until array.length()) {
            val obj = array.optJSONObject(i) ?: continue
            val start = obj.optDouble("t", obj.optDouble("startTime", 0.0))
            val dur = obj.optDouble("d", 1.0).let { if (it > 0) it else 1.0 }
            val en = obj.optString("en").ifBlank { obj.optString("text") }
            val zh = obj.optString("zh")
            lines.add(
                TranscriptLine(
                    index = lines.size,
                    startSec = start,
                    endSec = start + dur,
                    en = en,
                    zh = zh,
                    words = uniformWords(en, start, start + dur),
                )
            )
        }
        return lines
    }

    /** 句级时间均分逐词（移动端轻量形状用；与共享内核 `mt_mobile::transcript::build_words` 同口径）。 */
    private fun uniformWords(en: String, startSec: Double, endSec: Double): List<WordTime> {
        val tokens = en.split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return emptyList()
        val span = (endSec - startSec).coerceAtLeast(0.2)
        val each = span / tokens.size
        return tokens.mapIndexed { i, token -> WordTime(token, startSec + each * i, startSec + each * (i + 1)) }
    }

    /** 阅读时长估算的句尾收束（与共享内核 `mt_core::transcript::estimate_line_end` 同口径）。 */
    private fun estimateLineEnd(text: String, start: Double, nextStart: Double?): Double {
        var duration = ((nextStart?.let { it - start }) ?: 5.0).coerceAtLeast(0.1)
        val reading = text.codePointCount(0, text.length) * 0.5
        if (duration > reading + 2.0 && duration > 5.0) duration = minOf(duration, reading + 2.0)
        return start + duration
    }

    private fun isCjk(c: Char): Boolean {
        val u = c.code
        return u in 0x4E00..0x9FFF || u in 0x3040..0x30FF || u in 0xAC00..0xD7AF || u in 0x3400..0x4DBF
    }

    private const val CJK_PUNCT = "，。！？、：；\"'））（,.!?:;"

    /**
     * 只有句级时间时补逐词时间（与共享内核 `mt_core::transcript::build_timed_words` 同口径）：
     * CJK 按字（标点零权重）、拉丁按空格词加权（`1 + 长度×0.15`），活跃区取 90%，每词至少 50ms。
     */
    private fun buildTimedWords(text: String, start: Double, end: Double): List<WordTime> {
        val duration = (end - start).coerceAtLeast(0.1)
        val tokens = ArrayList<Pair<String, Double>>()
        var totalWeight = 0.0
        for (raw in text.split(Regex("\\s+")).filter { it.isNotEmpty() }) {
            if (raw.any { isCjk(it) }) {
                for (ch in raw) {
                    val w = if (ch in CJK_PUNCT) 0.0 else 1.0
                    tokens.add(ch.toString() to w)
                    totalWeight += w
                }
            } else {
                val w = 1.0 + raw.codePointCount(0, raw.length) * 0.15
                tokens.add(raw to w)
                totalWeight += w
            }
        }
        if (tokens.isEmpty()) return emptyList()
        if (totalWeight <= 0.0) totalWeight = 1.0
        val perWeight = duration * 0.9 / totalWeight
        val words = ArrayList<WordTime>(tokens.size)
        var cursor = start
        for ((t, w) in tokens) {
            val d = (w * perWeight).coerceAtLeast(0.05)
            words.add(WordTime(t, cursor, cursor + d))
            cursor += if (w > 0.0) w * perWeight else 0.05
        }
        val last = words.last()
        if (last.endSec > end && end > start) {
            val scale = (end - start) / (last.endSec - start)
            for (i in words.indices) {
                val w = words[i]
                words[i] = w.copy(startSec = start + (w.startSec - start) * scale, endSec = start + (w.endSec - start) * scale)
            }
        }
        return words
    }

    /** 没有可用词时间的句子按共享内核口径补全（已有词时间戳的句子不动）。 */
    private fun fillMissingWordTimings(lines: MutableList<TranscriptLine>, ends: List<Double>) {
        for (i in lines.indices) {
            val line = lines[i]
            if (line.words.any { it.endSec > it.startSec }) continue
            val start = line.startSec
            val next = lines.getOrNull(i + 1)?.startSec
            val rawEnd = ends.getOrNull(i)?.takeIf { it > start }
            val end = rawEnd ?: estimateLineEnd(line.en, start, next)
            lines[i] = line.copy(words = buildTimedWords(line.en, start, end))
        }
    }

    /** 原型里的 13 句双语示例；网络不可用或示例单集时仍能阅读，UI 会明确标记来源。 */
    fun sampleLines(): List<TranscriptLine> =
        RustCore.transcriptSample()?.takeIf { it.isNotEmpty() } ?: sampleLinesKotlin()

    /** 纯 Kotlin 示例稿（回退与自检参照）。 */
    internal fun sampleLinesKotlin(): List<TranscriptLine> {
        val rows = listOf(
            Triple("So the scene that everyone remembers is the one we cut.", "所以所有人记得的那场戏，其实是我们删掉的。", 6.0),
            Triple("We had it in the table read and it played fine.", "围读的时候它在，演得也还行。", 6.0),
            Triple("But it made the ending land in the wrong place.", "但它让结尾落在了错的位置上。", 7.0),
            Triple("You can still find the footage if you look hard enough.", "你要是真去找，素材还是能找到。", 6.0),
            Triple("And people ask us about it more than anything else in the episode.", "而这一集里，被问得最多的就是它。", 7.0),
            Triple("The truth is nobody planned to cut it.", "事实是没人打算删它。", 6.0),
            Triple("It just stopped being the scene the show needed.", "它只是不再是这部剧需要的那场戏了。", 7.0),
            Triple("That is how most of these decisions get made.", "大多数这种决定都是这么做的。", 6.0),
            Triple("Not in a room with a whiteboard, but in the edit.", "不是在会议室的白板上，而是在剪辑台前。", 7.0),
            Triple("We shot seventeen takes of the wedding.", "婚礼那场我们拍了十七条。", 6.0),
            Triple("Take four is the one that made it in, and it was an accident.", "进正片的是第四条，而那是个意外。", 7.0),
            Triple("Somebody dropped a glass and nobody stopped.", "有人打碎了一个杯子，没人喊停。", 6.0),
            Triple("That is the version you have watched a hundred times.", "你看过一百遍的就是那一版。", 7.0),
        )
        var t = 0.0
        return rows.mapIndexed { index, (en, zh, d) ->
            val start = t
            val end = t + d
            t = end
            TranscriptLine(
                index = index,
                startSec = start,
                endSec = end,
                en = en,
                zh = zh,
                words = uniformWords(en, start, end),
            )
        }
    }

    val SAMPLE: TranscriptResult = TranscriptResult(
        lines = sampleLines(),
        source = TranscriptSource.SAMPLE,
        note = "示例文字稿 · 原型演示内容",
    )
}

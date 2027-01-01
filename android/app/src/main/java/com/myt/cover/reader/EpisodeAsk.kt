package com.myt.cover.reader

import com.myt.cover.model.TranscriptLine
import com.myt.cover.rust.RustCore
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min

/** 一条问答检索输入：起止秒、原文、中文译文（可空）。 */
data class AskCue(
    val start: Double,
    val end: Double,
    val text: String,
    val zh: String = "",
)

/** 一条问答检索命中；`score` 越大越靠前，同分按时间升序。 */
data class AskHit(
    val index: Int,
    val start: Double,
    val end: Double,
    val text: String,
    val zh: String,
    val score: Int,
)

/**
 * 「本集问答」本地检索纯逻辑（对齐 MyTranscript `mt_core::ask`）：
 * 检索原话的打分规则、上下文挑取、提示词拼装、时间点解析。
 * 优先走共享 Rust 内核（`mt_mobile::ask`），失败 / 内核不可用时回退 `*Kotlin`。
 * Android 已接入 Gemini：先用本地检索挑原话，再把 `<片段>` 与问题交给在线模型回答。
 */
object EpisodeAsk {

    /** 送给模型的原话段数上限（本地检索面板取前 6 条命中展示）。 */
    const val ASK_TOP = 8

    /** 面板命中行展示上限（对齐真壳 ask_search 的 take(6)）。 */
    const val HIT_ROWS = 6

    /** 真壳 `ASK_SYSTEM`（逐字，含换行）；送给 Gemini 作为系统指令。 */
    const val ASK_SYSTEM = "你是播客文字稿的问答助手。\n规则：\n1. 只使用用户给出的 <片段> 作答，不要用片段之外的知识补全。\n2. 每个结论后面标出来源时间点，格式必须是 [m:ss] 或 [h:mm:ss]。\n3. 片段里没有相关信息时，直接回答「这集里没提到」，不要猜。\n4. 中文作答，简洁，最多 5 句；不要复述问题。"

    private val zhNoise = listOf(
        "这集", "这期", "本期", "节目里", "节目", "里面", "文中", "播客里", "播客中",
        "提过", "提到", "说过", "讲到", "聊过", "谈到", "讲过",
        "问一下", "想问", "是谁", "是什么", "为什么", "怎么样", "怎么",
        "哪些", "哪个", "多少", "是否", "有没有", "吗", "呢",
    )
    private val zhDrops = listOf("啊", "呀", "吧", "了")
    private val asciiPunct = setOf(
        ' ', '\t', '\n', ',', '.', ';', ':', '!', '?', '、', '，', '。', '；', '：', '！', '？',
    )
    private val zhSkip = setOf(
        ' ', '\t', '\n', ',', '.', '、', '，', '。', ';', '；', ':', '：', '!', '?', '！', '？',
        '"', '\'', '“', '”', '‘', '’', '(', ')', '（', '）', '《', '》',
    )
    private val zhSplit = setOf('的', '是', '在', '有', '和', '与', '及', '跟', '、')

    fun hasCjk(text: String): Boolean = text.any { it in '\u4e00'..'\u9fff' }

    /** 真壳 `queryTerms`：返回（整句、词表），词表已去重且保序。 */
    fun queryTerms(query: String): Pair<String, List<String>> =
        RustCore.askQueryTerms(query) ?: queryTermsKotlin(query)

    internal fun queryTermsKotlin(query: String): Pair<String, List<String>> {
        val base = query.trim().lowercase(Locale.ROOT)
        if (!hasCjk(base)) {
            val phrase = base.split(Regex("\\s+")).filter { it.isNotEmpty() }.joinToString(" ")
            val terms = ArrayList<String>()
            val cur = StringBuilder()
            fun flush() {
                if (cur.length > 1) terms.add(cur.toString())
                cur.setLength(0)
            }
            for (c in base) {
                if (c in asciiPunct) flush() else cur.append(c)
            }
            flush()
            return phrase to terms
        }
        val filtered = buildString {
            for (c in base) if (c !in zhSkip) append(c)
        }
        var cleaned = filtered
        for (d in zhNoise) cleaned = cleaned.replace(d, "")
        for (d in zhDrops) cleaned = cleaned.replace(d, "")
        val chunks = ArrayList<String>()
        val cur = StringBuilder()
        for (c in cleaned) {
            if (c in zhSplit) {
                if (cur.isNotEmpty()) {
                    chunks.add(cur.toString())
                    cur.setLength(0)
                }
            } else {
                cur.append(c)
            }
        }
        if (cur.isNotEmpty()) chunks.add(cur.toString())
        val terms = ArrayList<String>(chunks)
        for (chunk in chunks) {
            val len = chunk.length
            if (len >= 4) {
                for (n in 2..min(4, len)) {
                    for (i in 0..(len - n)) terms.add(chunk.substring(i, i + n))
                }
            }
        }
        val seen = LinkedHashSet<String>()
        for (t in terms) if (t.isNotEmpty()) seen.add(t)
        return cleaned to seen.toList()
    }

    /** 真壳 `search`：整句命中 +100、每个 term +12、全命中再 +12、覆盖补分 0..6。 */
    fun search(cues: List<AskCue>, query: String): List<AskHit> =
        RustCore.askSearch(cues, query) ?: searchKotlin(cues, query)

    internal fun searchKotlin(cues: List<AskCue>, query: String): List<AskHit> {
        val (phrase, terms) = queryTermsKotlin(query)
        val out = ArrayList<AskHit>()
        cues.forEachIndexed { index, cue ->
            val low = cue.text.lowercase(Locale.ROOT)
            val lowZh = cue.zh.lowercase(Locale.ROOT)
            var score = 0
            if (phrase.isNotEmpty() && (low.contains(phrase) || lowZh.contains(phrase))) {
                score += 100
            }
            var matched = 0
            for (t in terms) {
                if (low.contains(t) || lowZh.contains(t)) matched++
            }
            if (terms.isNotEmpty()) {
                score += matched * 12
                if (matched == terms.size) score += 12
                score += min(6, floor(matched.toDouble() / terms.size * 6.0).toInt())
            }
            if (score > 0) {
                out.add(AskHit(index, cue.start, cue.end, cue.text, cue.zh, score))
            }
        }
        out.sortWith(compareByDescending<AskHit> { it.score }.thenBy { it.start })
        return out
    }

    fun searchLines(lines: List<TranscriptLine>, query: String): List<AskHit> =
        search(lines.map { AskCue(it.startSec, it.endSec, it.en, it.zh) }, query)

    /** 真壳 `pickContext`：取前 `limit` 条命中，正文拼上「下一句」，空白压成一个空格。 */
    fun pickContext(cues: List<AskCue>, query: String, limit: Int = ASK_TOP): List<AskHit> =
        RustCore.askPickContext(cues, query, limit) ?: pickContextKotlin(cues, query, limit)

    internal fun pickContextKotlin(cues: List<AskCue>, query: String, limit: Int = ASK_TOP): List<AskHit> {
        return searchKotlin(cues, query).take(limit).map { hit ->
            val next = cues.getOrNull(hit.index + 1)?.text.orEmpty()
            val joined = listOf(hit.text, next).filter { it.isNotEmpty() }.joinToString(" ")
            val collapsed = joined.trim().replace(Regex("\\s+"), " ")
            hit.copy(text = collapsed)
        }
    }

    fun pickContextLines(lines: List<TranscriptLine>, query: String, limit: Int = ASK_TOP): List<AskHit> =
        pickContext(lines.map { AskCue(it.startSec, it.endSec, it.en, it.zh) }, query, limit)

    /** 真壳 `buildPrompt`。 */
    fun buildPrompt(question: String, hits: List<AskHit>): String =
        RustCore.askBuildPrompt(question, hits) ?: buildPromptKotlin(question, hits)

    internal fun buildPromptKotlin(question: String, hits: List<AskHit>): String {
        val body = hits.joinToString("\n") { "[${clockLabelKotlin(it.start)}] ${it.text}" }
        return "<片段>\n$body\n</片段>\n\n问题：$question"
    }

    /** 真壳 `fmtClock`：有小时就是 `h:mm:ss`，否则 `m:ss`。 */
    fun clockLabel(sec: Double): String =
        RustCore.askClockLabel(sec) ?: clockLabelKotlin(sec)

    internal fun clockLabelKotlin(sec: Double): String {
        val total = floor(sec.coerceAtLeast(0.0)).toLong()
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) {
            String.format(Locale.US, "%d:%02d:%02d", h, m, s)
        } else {
            String.format(Locale.US, "%d:%02d", m, s)
        }
    }

    /** 真壳 `parseClock`：`m:ss` 或 `h:mm:ss` → 秒。 */
    fun parseClock(text: String): Double? {
        when (val r = RustCore.askParseClock(text)) {
            null -> return parseClockKotlin(text)
            else -> return if (r.isPresent) r.asDouble else null
        }
    }

    internal fun parseClockKotlin(text: String): Double? {
        val parts = text.split(':').map { it.trim().toDoubleOrNull() ?: return null }
        return when (parts.size) {
            3 -> parts[0] * 3600.0 + parts[1] * 60.0 + parts[2]
            2 -> parts[0] * 60.0 + parts[1]
            else -> null
        }
    }

    /**
     * 回答正文里的 `[m:ss]` / `[h:mm:ss]` 片段清单：返回 (纯文本段, 时间点) 交替序列，供 UI 渲染可点击引用。
     */
    fun splitCitations(answer: String): List<Pair<String, Double?>> =
        RustCore.askSplitCitations(answer) ?: splitCitationsKotlin(answer)

    internal fun splitCitationsKotlin(answer: String): List<Pair<String, Double?>> {
        val out = ArrayList<Pair<String, Double?>>()
        val buf = StringBuilder()
        var i = 0
        while (i < answer.length) {
            if (answer[i] == '[') {
                var j = i + 1
                val inner = StringBuilder()
                while (j < answer.length && answer[j] != ']') {
                    val c = answer[j]
                    if (c.isDigit() || c == ':') {
                        inner.append(c)
                        j++
                    } else {
                        break
                    }
                }
                if (j < answer.length && answer[j] == ']') {
                    val at = parseClockKotlin(inner.toString())
                    if (at != null) {
                        if (buf.isNotEmpty()) {
                            out.add(buf.toString() to null)
                            buf.setLength(0)
                        }
                        out.add(inner.toString() to at)
                        i = j + 1
                        continue
                    }
                }
            }
            buf.append(answer[i])
            i++
        }
        if (buf.isNotEmpty()) out.add(buf.toString() to null)
        return out
    }

    /** 命中行里按当前词表做大小写不敏感匹配的高亮区间（可重叠，按起点排序）。 */
    fun highlightRanges(text: String, query: String): List<IntRange> =
        RustCore.askHighlight(text, query) ?: highlightRangesKotlin(text, query)

    internal fun highlightRangesKotlin(text: String, query: String): List<IntRange> {
        val (_, terms) = queryTermsKotlin(query)
        if (terms.isEmpty() || text.isEmpty()) return emptyList()
        val low = text.lowercase(Locale.ROOT)
        val out = ArrayList<IntRange>()
        for (t in terms) {
            if (t.isEmpty()) continue
            var from = 0
            while (from < low.length) {
                val pos = low.indexOf(t, from)
                if (pos < 0) break
                val end = pos + t.length
                if (end <= text.length) out.add(pos until end)
                from = maxOf(pos + 1, end)
            }
        }
        out.sortBy { it.first }
        return out
    }
}
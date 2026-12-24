package com.myt.cover.reader

import com.myt.cover.model.TranscriptLine
import com.myt.cover.rust.RustCore
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * 广告/推广/寒暄区间扫描（对齐 MyTranscript `mt_core::adscan`）：纯文本启发式。
 * 不引 regex、不联网、不碰音频；全部规则可在 JVM 单测里核对。
 */
data class AdRange(
    val start: Float,
    val end: Float,
    val why: String,
    val strong: Boolean = false,
    val ai: Boolean = false,
    val tag: String = TAG_AD,
) {
    /** 兼容旧数据里没有 tag 的区间：一律按广告算。 */
    fun tagName(): String = if (tag.isEmpty()) TAG_AD else tag
}

/** 广告跳过级别：决定自动跳过 / 手动跳过按钮认哪几类区间。 */
enum class SkipLevel(val key: String, val label: String) {
    Ads("ads", "仅广告"),
    AdsPromo("ads_promo", "广告 + 推广"),
    All("all", "广告 + 推广 + 寒暄");

    companion object {
        fun fromKey(key: String?): SkipLevel = entries.firstOrNull { it.key == key } ?: AdsPromo
    }
}

/** 一段扫描输入：字幕句的起止与原文。 */
data class AdCue(val start: Float, val end: Float, val text: String)

/** 单集的手动修正：`added` 手动标记的区间，`hidden` 被忽略的自动区间起止。 */
data class AdEdit(
    val added: List<AdRange> = emptyList(),
    val hidden: List<Pair<Float, Float>> = emptyList(),
) {
    fun isEmpty(): Boolean = added.isEmpty() && hidden.isEmpty()
}

const val TAG_AD = "ad"
const val TAG_PROMO = "promo"
const val TAG_FILLER = "filler"

object AdScan {

    fun tagLabel(tag: String): String = when (tag) {
        TAG_PROMO -> "自我推广"
        TAG_FILLER -> "寒暄"
        else -> "广告"
    }

    /** 跳过级别是否允许自动跳过这一类区间（真壳 `skipWanted` 的档位口径）。 */
    fun skipAllowed(level: SkipLevel, tag: String): Boolean = when (level) {
        SkipLevel.Ads -> tag == TAG_AD
        SkipLevel.AdsPromo -> tag == TAG_AD || tag == TAG_PROMO
        SkipLevel.All -> tag == TAG_AD || tag == TAG_PROMO || tag == TAG_FILLER
    }

    /** 自我推广：订阅 / 周边 / 巡演 / 会员 / 评价等。 */
    fun promoHit(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        val en = listOf(
            "subscribe", "patreon", "merch", "tour dates", "on tour", "live show",
            "get tickets", "newsletter", "leave a review", "leave us a review",
            "rate us", "follow us", "support the show", "become a member", "bonus episode",
        )
        if (en.any { low.contains(it) }) return true
        val zh = listOf("订阅", "关注我们", "周边", "巡演", "打赏", "加入会员", "转发", "点赞", "好评", "听友群")
        return zh.any { text.contains(it) }
    }

    /** 寒暄跑题：开场客套、题外话、扯远了等（收窄口径短语）。 */
    fun fillerHit(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        val en = listOf(
            "how are you doing", "how's everyone", "before we get started",
            "before we dive in", "before we jump in", "quick aside", "off topic",
            "going off on a tangent", "where was i", "as i was saying",
            "welcome back to the show", "thanks for listening",
        )
        if (en.any { low.contains(it) }) return true
        val zh = listOf("欢迎回来", "题外话", "扯远了", "说回正题", "寒暄")
        return zh.any { text.contains(it) }
    }

    /** 命中标记：只关心「有没有命中」，与真壳 13 条句式逐条对齐。 */
    fun hit(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        // 1 sponsored by / 2 brought to you by / 7 this episode is sponsored / 8 advertisement / 9 we'll be right back
        if (low.contains("sponsored by") ||
            low.contains("brought to you by") ||
            low.contains("this episode is sponsored") ||
            low.contains("advertisement") ||
            low.contains("we'll be right back") ||
            low.contains("we\u2019ll be right back")
        ) return true
        // 3 support for this (podcast|episode) (comes|is provided)
        if (low.contains("support for this") &&
            (low.contains("podcast") || low.contains("episode")) &&
            (low.contains("comes") || low.contains("is provided"))
        ) return true
        // 4 our (sponsor|partners?) (is|are)
        for (key in listOf("our sponsor", "our partner")) {
            val i = low.indexOf(key)
            if (i >= 0) {
                val rest = low.substring(i + key.length)
                if (rest.startsWith(" is") || rest.startsWith(" are") ||
                    rest.startsWith("s is") || rest.startsWith("s are")
                ) return true
            }
        }
        // 5 use (the )?(promo )?code
        val ci = low.indexOf("code")
        if (ci >= 0 && low.substring(0, ci).contains("use ")) return true
        // 6 promo code
        if (low.contains("promo code")) return true
        // 10 本节目由…（20 字内）赞助 / 支持
        val by = text.indexOf("本节目由")
        if (by >= 0) {
            val tail = text.substring(by + "本节目由".length).take(20)
            if (tail.contains("赞助") || tail.contains("支持")) return true
        }
        // 11 （感谢|由）…（16 字内）赞助 / 冠名
        for (key in listOf("感谢", "由")) {
            var from = 0
            while (true) {
                val i = text.indexOf(key, from)
                if (i < 0) break
                val at = i + key.length
                val tail = text.substring(at).take(16)
                if (tail.contains("赞助") || tail.contains("冠名")) return true
                from = at
            }
        }
        // 12 优惠码 / 折扣码 / 专属链接；13 广告时间 / 广告之后
        return text.contains("优惠码") ||
            text.contains("折扣码") ||
            text.contains("专属链接") ||
            text.contains("广告时间") ||
            text.contains("广告之后")
    }

    /** 强句式（决定「短段也保留」）。 */
    fun strong(text: String): Boolean {
        val low = text.lowercase(Locale.ROOT)
        if (low.contains("sponsored by") ||
            low.contains("brought to you by") ||
            low.contains("this episode is sponsored")
        ) return true
        val by = text.indexOf("本节目由")
        if (by >= 0) {
            val tail = text.substring(by + "本节目由".length).take(20)
            return tail.contains("赞助") || tail.contains("支持")
        }
        return false
    }

    /** 命中理由：前 42 个字符，超长追加省略号（共 43 字符）。 */
    fun why(text: String): String {
        val head = text.take(42)
        return if (text.length > 42) "$head…" else head
    }

    /** 扫一遍字幕找出疑似广告/推广/寒暄区间（并列时 广告 > 推广 > 寒暄）。 */
    /** 先走共享 Rust 内核（复用 mt-core::adscan），不可用时回退 [analyzeKotlin]。 */
    fun analyze(cues: List<AdCue>): List<AdRange> = RustCore.adScanAnalyze(cues) ?: analyzeKotlin(cues)

    /** 纯 Kotlin 扫描（JVM 单测、回退路径与自检参照）。 */
    internal fun analyzeKotlin(cues: List<AdCue>): List<AdRange> {
        val hits = ArrayList<AdRange>()
        for (cue in cues) {
            val tag = when {
                hit(cue.text) -> TAG_AD
                promoHit(cue.text) -> TAG_PROMO
                fillerHit(cue.text) -> TAG_FILLER
                else -> continue
            }
            hits += AdRange(
                start = cue.start,
                end = cue.end,
                why = why(cue.text),
                strong = strong(cue.text),
                ai = false,
                tag = tag,
            )
        }
        // 同类且间隔 ≤ 8 秒的合成一段
        val merged = ArrayList<AdRange>()
        for (h in hits) {
            val last = merged.lastOrNull()
            if (last != null && last.tag == h.tag && h.start - last.end <= 8f) {
                merged[merged.lastIndex] = last.copy(
                    end = max(last.end, h.end),
                    strong = last.strong || h.strong,
                )
            } else {
                merged += h
            }
        }
        // 广告最多留 5 段，推广/寒暄各自最多 4 段；短段（<6 秒）只有强句式广告才留
        val out = ArrayList<AdRange>()
        for (tag in listOf(TAG_AD, TAG_PROMO, TAG_FILLER)) {
            val cap = if (tag == TAG_AD) 5 else 4
            merged.asSequence()
                .filter { it.tag == tag }
                .filter { (it.end - it.start) >= 6f || (tag == TAG_AD && it.strong) }
                .take(cap)
                .forEach { out += it }
        }
        out.sortWith(compareBy<AdRange> { it.start }.thenBy { it.end })
        return out.map {
            it.copy(start = max(it.start - 1f, 0f), end = it.end + 1f, ai = false)
        }
    }

    fun analyzeLines(lines: List<TranscriptLine>): List<AdRange> = analyze(
        lines.map { AdCue(it.startSec.toFloat(), it.endSec.toFloat(), it.en) }
    )

    /**
     * 合并启发式区间与 AI 语义区间：按起点排序，重叠或间隔 ≤ 1 秒的并成一段。
     * 合并后理由优先保留启发式命中的原句，没有才用 AI 给的理由；合并体里含 AI 段就记 `ai = true`。
     * Android 的 AI 语义扫描（Gemini）已接入，结果按单集缓存在 PrefsStore.aiAdsJson。
     */
    fun mergeAdRanges(base: List<AdRange>, ai: List<AdRange>): List<AdRange> =
        RustCore.adScanMerge(base, ai) ?: mergeAdRangesKotlin(base, ai)

    /** 纯 Kotlin 合并（回退与自检参照）。 */
    internal fun mergeAdRangesKotlin(base: List<AdRange>, ai: List<AdRange>): List<AdRange> {
        val all = (base + ai).sortedWith(
            compareBy<AdRange> { it.start }.thenBy { it.end }.thenBy { it.tagName() }
        )
        val out = ArrayList<AdRange>()
        for (r in all) {
            val last = out.lastOrNull()
            if (last != null && r.start <= last.end + 1f && last.tagName() == r.tagName()) {
                val keepWhy = if (last.ai && !r.ai) r.why else last.why
                out[out.lastIndex] = last.copy(
                    start = min(last.start, r.start),
                    end = max(last.end, r.end),
                    strong = last.strong || r.strong,
                    ai = last.ai || r.ai,
                    why = keepWhy,
                )
                continue
            }
            out += r
        }
        return out
    }

    /** 应用手动修正：先滤掉 hidden（容差 1.0s / 1.5s），再并入 added，最后合并重叠/相邻。 */
    fun applyAdEdits(
        auto: List<AdRange>,
        hidden: List<Pair<Float, Float>>,
        added: List<AdRange>,
    ): List<AdRange> = RustCore.adScanApplyEdits(auto, hidden, added) ?: applyAdEditsKotlin(auto, hidden, added)

    /** 纯 Kotlin 手动修正（回退与自检参照）。 */
    internal fun applyAdEditsKotlin(
        auto: List<AdRange>,
        hidden: List<Pair<Float, Float>>,
        added: List<AdRange>,
    ): List<AdRange> {
        val base = auto.filter { r ->
            hidden.none { (s, e) -> abs(r.start - s) <= 1.0f && abs(r.end - e) <= 1.5f }
        } + added
        return mergeAdRangesKotlin(base, emptyList())
    }

    /**
     * 自动跳过的候选区间：与真壳 `ad_auto_tick` 同口径。
     * - `lastSkipped` 命中的区间（`s <= t < e`）不重复跳，避免真实音频位置回拉时来回跳；
     * - 当前时间落在区间内且距结尾还有 > 0.5 秒，并且档位允许跳过该 tag 才命中。
     * 调用方在 `timeSec >= lastSkipped.second` 时清空 lastSkipped 即可。
     */
    fun autoSkipTarget(
        timeSec: Float,
        ranges: List<AdRange>,
        level: SkipLevel,
        lastSkipped: Pair<Float, Float>?,
    ): AdRange? {
        if (lastSkipped != null) {
            val (s, e) = lastSkipped
            if (timeSec >= s && timeSec < e) return null
        }
        return ranges.firstOrNull { r ->
            timeSec >= r.start && timeSec < r.end - 0.5f && skipAllowed(level, r.tagName())
        }
    }

    // ---------- AI 广告区间编解码（按单集 id 落盘，与手动修正分开存） ----------

    fun encodeRanges(map: Map<String, List<AdRange>>): String {
        val root = JSONObject()
        map.forEach { (episodeId, ranges) ->
            if (episodeId.isBlank() || ranges.isEmpty()) return@forEach
            val arr = JSONArray()
            ranges.forEach { r ->
                arr.put(
                    JSONObject()
                        .put("start", r.start.toDouble())
                        .put("end", r.end.toDouble())
                        .put("why", r.why)
                        .put("strong", r.strong)
                        .put("ai", r.ai)
                        .put("tag", r.tagName())
                )
            }
            root.put(episodeId, arr)
        }
        return root.toString()
    }

    fun decodeRanges(raw: String?): Map<String, List<AdRange>> {
        if (raw.isNullOrBlank()) return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, List<AdRange>>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val id = keys.next()
            val arr = root.optJSONArray(id) ?: continue
            val list = ArrayList<AdRange>()
            for (i in 0 until arr.length()) {
                val r = arr.optJSONObject(i) ?: continue
                val start = r.optDouble("start", Double.NaN)
                val end = r.optDouble("end", Double.NaN)
                if (start.isNaN() || end.isNaN() || !start.isFinite() || !end.isFinite()) continue
                val s = max(start.coerceAtLeast(0.0), 0.0)
                if (end - s < 1.0) continue
                list += AdRange(
                    start = s.toFloat(),
                    end = end.toFloat(),
                    why = r.optString("why", "AI 识别"),
                    strong = r.optBoolean("strong", false),
                    ai = r.optBoolean("ai", true),
                    tag = r.optString("tag", TAG_AD).ifBlank { TAG_AD },
                )
            }
            if (list.isNotEmpty()) out[id] = list.sortedBy { it.start }
        }
        return out
    }

    // ---------- 手动修正编解码（按单集 id 落盘） ----------

    fun encodeEdits(edits: Map<String, AdEdit>): String =
        RustCore.adScanEncodeEdits(edits) ?: encodeEditsKotlin(edits)

    internal fun encodeEditsKotlin(edits: Map<String, AdEdit>): String {
        val root = JSONObject()
        edits.forEach { (episodeId, edit) ->
            if (edit.isEmpty()) return@forEach
            val obj = JSONObject()
            val added = JSONArray()
            edit.added.forEach { r ->
                added.put(
                    JSONObject()
                        .put("start", r.start.toDouble())
                        .put("end", r.end.toDouble())
                        .put("why", r.why)
                        .put("strong", r.strong)
                        .put("tag", r.tag)
                )
            }
            val hidden = JSONArray()
            edit.hidden.forEach { (s, e) -> hidden.put(JSONArray().put(s.toDouble()).put(e.toDouble())) }
            obj.put("added", added)
            obj.put("hidden", hidden)
            root.put(episodeId, obj)
        }
        return root.toString()
    }

    fun decodeEdits(raw: String?): Map<String, AdEdit> {
        if (raw.isNullOrBlank()) return emptyMap()
        RustCore.adScanDecodeEdits(raw)?.let { return it }
        return decodeEditsKotlin(raw)
    }

    internal fun decodeEditsKotlin(raw: String?): Map<String, AdEdit> {
        if (raw.isNullOrBlank()) return emptyMap()
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return emptyMap()
        val out = LinkedHashMap<String, AdEdit>()
        val keys = root.keys()
        while (keys.hasNext()) {
            val episodeId = keys.next()
            val obj = root.optJSONObject(episodeId) ?: continue
            val added = ArrayList<AdRange>()
            val addedArr = obj.optJSONArray("added") ?: JSONArray()
            for (i in 0 until addedArr.length()) {
                val r = addedArr.optJSONObject(i) ?: continue
                val start = r.optDouble("start", Double.NaN)
                val end = r.optDouble("end", Double.NaN)
                if (start.isNaN() || end.isNaN() || end <= start) continue
                added += AdRange(
                    start = start.toFloat(),
                    end = end.toFloat(),
                    why = r.optString("why", "手动标记"),
                    strong = r.optBoolean("strong", true),
                    ai = r.optBoolean("ai", false),
                    tag = r.optString("tag", TAG_AD).ifBlank { TAG_AD },
                )
            }
            val hidden = ArrayList<Pair<Float, Float>>()
            val hiddenArr = obj.optJSONArray("hidden") ?: JSONArray()
            for (i in 0 until hiddenArr.length()) {
                val pair = hiddenArr.optJSONArray(i) ?: continue
                val s = pair.optDouble(0, Double.NaN)
                val e = pair.optDouble(1, Double.NaN)
                if (s.isNaN() || e.isNaN()) continue
                hidden += s.toFloat() to e.toFloat()
            }
            val edit = AdEdit(added = added, hidden = hidden)
            if (!edit.isEmpty()) out[episodeId] = edit
        }
        return out
    }
}

package com.myt.cover.rust

import android.util.Log
import com.myt.cover.BuildConfig
import com.myt.cover.data.OpmlFeed
import com.myt.cover.data.RssFeed
import com.myt.cover.data.RssItem
import com.myt.cover.data.SyncPrefs
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.data.SyncTheme
import com.myt.cover.data.SyncThemeAsset
import com.myt.cover.data.normalizeExpressiveAppearance
import com.myt.cover.data.normalizeExpressivePlayerStyle
import com.myt.cover.data.normalizeExpressiveTheme
import com.myt.cover.data.normalizeExpressiveTrLang
import com.myt.cover.model.Alternate
import com.myt.cover.model.Chapter
import com.myt.cover.model.Episode
import com.myt.cover.model.Person
import com.myt.cover.model.Show
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.WordTime
import com.myt.cover.playback.ListeningSummary
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.ShowListening
import com.myt.cover.reader.AdCue
import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AskCue
import com.myt.cover.reader.AskHit
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.ExcerptWindow
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.SkipLevel
import java.util.OptionalDouble
import java.util.OptionalInt
import java.util.OptionalLong
import com.myt.cover.reader.ReaderTextMetrics
import com.myt.cover.reader.SearchField
import com.myt.cover.theme.schema.ThemeCheck
import com.myt.cover.theme.schema.ThemeIssue
import org.json.JSONArray
import org.json.JSONObject

/** 内核检索的一处命中：行号、命中的字段（英文原文 / 中文译文）、UTF-16 闭区间下标。 */
data class RustSearchHit(val lineIndex: Int, val field: SearchField, val range: IntRange)

/**
 * 共享 Rust 内核（MyTranscript/crates/mt-mobile，经 crates/mt-mobile-jni 编译成 libmt_mobile_jni.so）的
 * Android 门面。
 *
 * 约定：每个方法返回 null 表示「内核不可用 / ABI 不符 / 调用失败 / JSON 解析失败」，调用方回退到
 * 纯 Kotlin 实现——JVM 单测（没有 .so）与内核异常时应用都能正常工作；真机 / 模拟器上走 Rust。
 * JNI 返回统一信封：`{"ok":true,"<key>":…}` 或 `{"ok":false,"error":"…"}`。
 */
object RustCore {
    private const val TAG = "MtRustCore"
    private const val EXPECTED_ABI = 1

    val available: Boolean
    val abiVersion: Int
    val buildInfo: String?

    /** 「Rust 内核生效」日志各只打一次，避免翻页 / 输入时刷屏；也避免自检线程先打导致漏记。 */
    @Volatile
    private var loggedParse = false

    @Volatile
    private var loggedSearch = false

    init {
        var abi = -1
        var info: String? = null
        try {
            System.loadLibrary("mt_mobile_jni")
            abi = nativeAbiVersion()
            if (abi == EXPECTED_ABI) info = runCatching { nativeBuildInfo() }.getOrNull()
        } catch (t: Throwable) {
            log("共享 Rust 内核不可用，回退纯 Kotlin 实现：${t.message}")
        }
        abiVersion = abi
        buildInfo = info
        available = abi == EXPECTED_ABI
        if (available) log("共享 Rust 内核已加载 abi=$abi $info")
    }

    private external fun nativeAbiVersion(): Int
    private external fun nativeBuildInfo(): String
    private external fun nativeSafeNameStem(id: String): String
    private external fun nativeTranscriptParse(raw: String): String
    private external fun nativeTranscriptSample(): String
    private external fun nativeTranscriptSearch(linesJson: String, query: String): String
    private external fun nativeTranscriptSearchOpen(linesJson: String): String
    private external fun nativeTranscriptSearchHandle(handle: Long, query: String): String
    private external fun nativeTranscriptSearchClose(handle: Long): String
    private external fun nativeStudyPick(linesJson: String, count: Int): String
    private external fun nativeReaderMetrics(fontSp: Float, lead: Float): String
    private external fun nativeAdScanAnalyze(cuesJson: String): String
    private external fun nativeAdScanMerge(baseJson: String, aiJson: String): String
    private external fun nativeAdScanApplyEdits(autoJson: String, hiddenJson: String, addedJson: String): String
    private external fun nativePlaybackRepeatTick(hasLoop: Boolean, startSec: Double, endSec: Double, left: Int, elapsedSec: Double): String
    private external fun nativePlaybackAutoNext(episodesJson: String, currentId: String, autoNext: Boolean, sleepAtEnd: Boolean): String
    private external fun nativePlaybackStartPosition(savedMs: Long, durationMs: Long, fromBeginning: Boolean, skipIntro: Boolean, introMs: Long): String
    private external fun nativeStatsSummarize(showsJson: String, episodesJson: String, progressJson: String): String
    private external fun nativeStatsFormatListened(totalMs: Long): String
    private external fun nativeOpmlParse(xml: String): String
    private external fun nativeOpmlBuild(title: String, feedsJson: String): String
    private external fun nativeAskSearch(cuesJson: String, query: String): String
    private external fun nativeAskPickContext(cuesJson: String, query: String, limit: Int): String
    private external fun nativeAskQueryTerms(query: String): String
    private external fun nativeAskBuildPrompt(question: String, hitsJson: String): String
    private external fun nativeAskClockLabel(sec: Double): String
    private external fun nativeAskParseClock(text: String): String
    private external fun nativeAskSplitCitations(answer: String): String
    private external fun nativeAskHighlight(text: String, query: String): String
    private external fun nativeExcerptsCueIndex(linesJson: String, timeSec: Double, hint: Int): String
    private external fun nativeExcerptsWindow(linesJson: String, idx: Int): String
    private external fun nativeExcerptsCueEnd(linesJson: String, idx: Int): String
    private external fun nativeExcerptsAppend(itemsJson: String, itemJson: String, max: Int): String
    private external fun nativeExcerptsNewId(nowMs: Long, nonce: Long): String
    private external fun nativeExcerptsEncode(itemsJson: String): String
    private external fun nativeExcerptsDecode(raw: String): String
    private external fun nativeExcerptsExport(itemsJson: String, exportedAt: Long): String
    private external fun nativeIntensiveNames(): String
    private external fun nativeIntensiveHints(): String
    private external fun nativeIntensiveNextStep(mask: Int): String
    private external fun nativeIntensiveDoneCount(mask: Int): String
    private external fun nativeIntensiveHint(mask: Int): String
    private external fun nativeIntensiveMarkStep(mask: Int, index: Int): String
    private external fun nativeIntensiveEncodeProgress(pairsJson: String): String
    private external fun nativeIntensiveDecodeProgress(raw: String): String
    private external fun nativeIntensiveEncodeNotes(notesJson: String): String
    private external fun nativeIntensiveDecodeNotes(raw: String): String
    private external fun nativeAdScanEncodeEdits(editsJson: String): String
    private external fun nativeAdScanDecodeEdits(raw: String): String
    private external fun nativeSyncEncode(snapshotJson: String): String
    private external fun nativeSyncDecode(raw: String): String
    private external fun nativeSyncMerge(localJson: String, incomingJson: String): String
    private external fun nativePodcastParseFeed(xml: String, maxItems: Int): String
    private external fun nativePodcastParsePersons(block: String): String
    private external fun nativePodcastParseAlternates(block: String): String
    private external fun nativePodcastParseChaptersJson(raw: String): String
    private external fun nativePodcastParseInlineChapters(block: String): String
    private external fun nativePodcastParseTimecode(raw: String): String
    private external fun nativePodcastParseDurationSeconds(raw: String): String
    private external fun nativePodcastParseDateMillis(raw: String): String
    private external fun nativePodcastRelativeDate(epochMs: Long, nowMs: Long, offsetSecs: Int): String
    private external fun nativePodcastStableHash(value: String, length: Int): String
    private external fun nativePodcastHostOf(url: String): String
    private external fun nativePodcastStripHtml(value: String): String
    private external fun nativePodcastDecodeEntities(value: String): String
    private external fun nativeThemeSchema(): String
    private external fun nativeThemeCheck(themeJson: String): String
    private external fun nativeThemeResolve(themeJson: String, mode: String): String

    // ------------------------------------------------------------ 文字稿

    /** 单集 id → 稳定、单射的文件名 stem（与桌面端 `mt-core::hash::safe_id` 同口径）。 */
    fun safeNameStem(id: String): String? {
        if (!available) return null
        val rawJson = runCatching { nativeSafeNameStem(id) }.getOrNull()
        return envelope(rawJson, "stem") { root ->
            root.optString("stem").takeIf { it.isNotEmpty() }
        }
    }

    /** 解析文字稿 JSON（segments / lines / transcript / 顶层数组）。 */
    fun transcriptParse(raw: String): List<TranscriptLine>? {
        if (!available) return null
        val rawJson = runCatching { nativeTranscriptParse(raw) }.getOrNull()
        val lines = envelope(rawJson, "lines") { root ->
            root.optJSONArray("lines")?.let(::decodeLines)
        }
        if (lines != null && !loggedParse) {
            loggedParse = true
            log("Rust 内核生效：transcriptParse lines=${lines.size}")
        }
        return lines
    }

    /** 原型 13 句双语示例（Rust 侧静态数据）。 */
    fun transcriptSample(): List<TranscriptLine>? {
        if (!available) return null
        val rawJson = runCatching { nativeTranscriptSample() }.getOrNull()
        return envelope(rawJson, "lines") { root ->
            root.optJSONArray("lines")?.let(::decodeLines)
        }
    }

    /**
     * 全文查找；空查询直接返回空表（不跨 JNI）。
     *
     * 走 Rust 侧查找会话：同一 List 实例首次查询时把整份文字稿打开成句柄（Rust 侧解析并折叠一次），
     * 之后每次按键查找只传 `(handle, query)`，不再重复序列化整份 lines。切换稿件时关掉旧句柄；
     * 句柄打不开（如旧 .so 缺符号）则退回一次性 `nativeTranscriptSearch`。
     */
    fun transcriptSearch(lines: List<TranscriptLine>, query: String): List<RustSearchHit>? {
        if (!available) return null
        if (query.isBlank()) return emptyList()
        val rawJson = runCatching { searchWithSession(lines, query) }.getOrNull()
        val hits = envelope(rawJson, "hits") { root ->
            val arr = root.optJSONArray("hits") ?: JSONArray()
            val out = ArrayList<RustSearchHit>(arr.length())
            for (i in 0 until arr.length()) {
                val h = arr.optJSONObject(i) ?: continue
                val field = when (h.optString("f")) {
                    "zh" -> SearchField.ZH
                    "en" -> SearchField.EN
                    else -> continue
                }
                val start = h.optInt("s", -1)
                val end = h.optInt("e", -2)
                if (start < 0 || end < start) continue
                out.add(RustSearchHit(h.optInt("l", 0), field, start..end))
            }
            out
        }
        if (hits != null && !loggedSearch) {
            loggedSearch = true
            log("Rust 内核生效：transcriptSearch 首次查询 \"$query\" 命中 ${hits.size} 处")
        }
        return hits
    }

    /** 最近打开的查找会话（只保留一份，避免长稿 .so 内缓存堆积）。 */
    private var searchHandle: Long = 0L
    private var searchHandleLines: List<TranscriptLine>? = null

    @Synchronized
    private fun searchWithSession(lines: List<TranscriptLine>, query: String): String? {
        val handle = handleFor(lines)
        if (handle != 0L) {
            val rawJson = runCatching { nativeTranscriptSearchHandle(handle, query) }.getOrNull()
            if (rawJson != null) return rawJson
            // 句柄调用失败（如内核侧已失效）：丢弃本句柄，本次退回一次性查找
            releaseSearchHandle()
        }
        return runCatching { nativeTranscriptSearch(encodeLines(lines), query) }.getOrNull()
    }

    @Synchronized
    private fun handleFor(lines: List<TranscriptLine>): Long {
        if (searchHandle != 0L && searchHandleLines === lines) return searchHandle
        releaseSearchHandle()
        val rawJson = runCatching { nativeTranscriptSearchOpen(encodeLines(lines)) }.getOrNull()
        val handle = envelope(rawJson, "handle") { root -> root.optLong("handle", 0L).takeIf { it != 0L } } ?: 0L
        if (handle != 0L) {
            searchHandle = handle
            searchHandleLines = lines
        }
        return handle
    }

    @Synchronized
    private fun releaseSearchHandle() {
        val handle = searchHandle
        searchHandle = 0L
        searchHandleLines = null
        if (handle != 0L) runCatching { nativeTranscriptSearchClose(handle) }
    }

    // ------------------------------------------------------------ 学习卡片 / 阅读排版

    fun studyPick(lines: List<TranscriptLine>, count: Int): List<TranscriptLine>? {
        if (!available) return null
        val rawJson = runCatching { nativeStudyPick(encodeLines(lines), count) }.getOrNull()
        return envelope(rawJson, "lines") { root ->
            root.optJSONArray("lines")?.let(::decodeLines)
        }
    }

    fun readerMetrics(fontSp: Float, lead: Float): ReaderTextMetrics? {
        if (!available) return null
        val rawJson = runCatching { nativeReaderMetrics(fontSp, lead) }.getOrNull()
        return envelope(rawJson, "metrics") { root ->
            val m = root.optJSONObject("metrics") ?: return@envelope null
            ReaderTextMetrics(
                currentEnSp = m.getDouble("currentEnSp").toFloat(),
                normalEnSp = m.getDouble("normalEnSp").toFloat(),
                currentZhSp = m.getDouble("currentZhSp").toFloat(),
                normalZhSp = m.getDouble("normalZhSp").toFloat(),
                currentEnLineHeightSp = m.getDouble("currentEnLineHeightSp").toFloat(),
                normalEnLineHeightSp = m.getDouble("normalEnLineHeightSp").toFloat(),
                currentZhLineHeightSp = m.getDouble("currentZhLineHeightSp").toFloat(),
                normalZhLineHeightSp = m.getDouble("normalZhLineHeightSp").toFloat(),
            )
        }
    }

    // ------------------------------------------------------------ 广告区间（mt-core::adscan）

    fun adScanAnalyze(cues: List<AdCue>): List<AdRange>? {
        if (!available) return null
        val arr = JSONArray()
        cues.forEach { c ->
            arr.put(JSONObject().put("start", c.start.toDouble()).put("end", c.end.toDouble()).put("text", c.text))
        }
        val rawJson = runCatching { nativeAdScanAnalyze(arr.toString()) }.getOrNull()
        return envelope(rawJson, "ranges") { root ->
            root.optJSONArray("ranges")?.let(::decodeRanges)
        }
    }

    fun adScanMerge(base: List<AdRange>, ai: List<AdRange>): List<AdRange>? {
        if (!available) return null
        val rawJson = runCatching {
            nativeAdScanMerge(encodeRanges(base), encodeRanges(ai))
        }.getOrNull()
        return envelope(rawJson, "ranges") { root ->
            root.optJSONArray("ranges")?.let(::decodeRanges)
        }
    }

    fun adScanApplyEdits(
        auto: List<AdRange>,
        hidden: List<Pair<Float, Float>>,
        added: List<AdRange>,
    ): List<AdRange>? {
        if (!available) return null
        val hiddenArr = JSONArray()
        hidden.forEach { (s, e) -> hiddenArr.put(JSONArray().put(s.toDouble()).put(e.toDouble())) }
        val rawJson = runCatching {
            nativeAdScanApplyEdits(encodeRanges(auto), hiddenArr.toString(), encodeRanges(added))
        }.getOrNull()
        return envelope(rawJson, "ranges") { root ->
            root.optJSONArray("ranges")?.let(::decodeRanges)
        }
    }

    // ------------------------------------------------------------ 播放 / 统计规则

    fun playbackRepeatTick(loop: PlaybackRules.RepeatLoop?, elapsedSec: Double): PlaybackRules.RepeatTick? {
        if (!available) return null
        val rawJson = runCatching {
            nativePlaybackRepeatTick(loop != null, loop?.startSec ?: 0.0, loop?.endSec ?: 0.0, loop?.left ?: 0, elapsedSec)
        }.getOrNull()
        return envelope(rawJson, "tick") { root ->
            val tick = root.optJSONObject("tick") ?: return@envelope null
            val nextLoop = tick.optJSONObject("loop")?.let { l ->
                PlaybackRules.RepeatLoop(l.getDouble("startSec"), l.getDouble("endSec"), l.getInt("left"))
            }
            val seek = if (tick.isNull("seekToSec")) null else tick.optDouble("seekToSec")
            PlaybackRules.RepeatTick(nextLoop, seek, tick.optBoolean("pause", false))
        }
    }

    /** 返回下一集下标；没有下一集返回 -1，内核不可用返回 null。 */
    fun playbackAutoNext(episodes: List<Episode>, currentId: String, autoNext: Boolean, sleepAtEnd: Boolean): Int? {
        if (!available) return null
        val arr = JSONArray()
        episodes.forEach { e -> arr.put(JSONObject().put("id", e.id).put("hasAudio", e.hasAudio)) }
        val rawJson = runCatching {
            nativePlaybackAutoNext(arr.toString(), currentId, autoNext, sleepAtEnd)
        }.getOrNull()
        return envelope(rawJson, "index") { root ->
            if (!root.has("index")) null else root.optLong("index", -1L).toInt()
        }
    }

    fun playbackStartPosition(
        savedMs: Long,
        durationMs: Long,
        fromBeginning: Boolean,
        skipIntro: Boolean,
        introMs: Long,
    ): Long? {
        if (!available) return null
        val rawJson = runCatching {
            nativePlaybackStartPosition(savedMs, durationMs, fromBeginning, skipIntro, introMs)
        }.getOrNull()
        return envelope(rawJson, "ms") { root ->
            if (!root.has("ms")) null else root.optLong("ms", 0L)
        }
    }

    fun statsSummarize(
        shows: List<Show>,
        episodesByShow: Map<String, List<Episode>>,
        progress: Map<String, Long>,
    ): ListeningSummary? {
        if (!available) return null
        val showsArr = JSONArray()
        shows.forEach { s -> showsArr.put(JSONObject().put("id", s.id).put("name", s.name)) }
        val groups = JSONArray()
        episodesByShow.forEach { (showId, list) ->
            val eps = JSONArray()
            list.forEach { e -> eps.put(JSONObject().put("id", e.id).put("durationSec", e.durationSec)) }
            groups.put(JSONObject().put("showId", showId).put("episodes", eps))
        }
        val prog = JSONObject()
        progress.forEach { (k, v) -> prog.put(k, v) }
        val rawJson = runCatching { nativeStatsSummarize(showsArr.toString(), groups.toString(), prog.toString()) }.getOrNull()
        return envelope(rawJson, "summary") { root ->
            val s = root.optJSONObject("summary") ?: return@envelope null
            val top = s.optJSONArray("topShows") ?: JSONArray()
            val list = ArrayList<ShowListening>(top.length())
            for (i in 0 until top.length()) {
                val o = top.optJSONObject(i) ?: continue
                list.add(
                    ShowListening(
                        showId = o.optString("showId"),
                        showName = o.optString("showName"),
                        listenedMs = o.optLong("listenedMs", 0L),
                        episodesListened = o.optInt("episodesListened", 0),
                    )
                )
            }
            ListeningSummary(
                totalMs = s.optLong("totalMs", 0L),
                listenedCount = s.optInt("listenedCount", 0),
                finishedCount = s.optInt("finishedCount", 0),
                topShows = list,
            )
        }
    }

    fun statsFormatListened(totalMs: Long): String? {
        if (!available) return null
        val rawJson = runCatching { nativeStatsFormatListened(totalMs) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    // ------------------------------------------------------------ OPML

    fun opmlParse(xml: String): List<OpmlFeed>? {
        if (!available) return null
        val rawJson = runCatching { nativeOpmlParse(xml) }.getOrNull()
        return envelope(rawJson, "feeds") { root ->
            val arr = root.optJSONArray("feeds") ?: return@envelope null
            val out = ArrayList<OpmlFeed>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    OpmlFeed(
                        title = o.optString("title"),
                        xmlUrl = o.optString("xmlUrl"),
                        htmlUrl = o.optString("htmlUrl"),
                    )
                )
            }
            out
        }
    }

    fun opmlBuild(title: String, feeds: List<OpmlFeed>): String? {
        if (!available) return null
        val arr = JSONArray()
        feeds.forEach { f ->
            arr.put(JSONObject().put("title", f.title).put("xmlUrl", f.xmlUrl).put("htmlUrl", f.htmlUrl))
        }
        val rawJson = runCatching { nativeOpmlBuild(title, arr.toString()) }.getOrNull()
        return envelope(rawJson, "xml") { root ->
            if (!root.has("xml")) null else root.optString("xml")
        }
    }

    // ------------------------------------------------------------ 本集问答检索

    private fun encodeAskCues(cues: List<AskCue>): String {
        val arr = JSONArray()
        cues.forEach { c ->
            arr.put(
                JSONObject()
                    .put("start", c.start)
                    .put("end", c.end)
                    .put("text", c.text)
                    .put("zh", c.zh)
            )
        }
        return arr.toString()
    }

    private fun encodeAskHits(hits: List<AskHit>): String {
        val arr = JSONArray()
        hits.forEach { h ->
            arr.put(
                JSONObject()
                    .put("index", h.index)
                    .put("start", h.start)
                    .put("end", h.end)
                    .put("text", h.text)
                    .put("zh", h.zh)
                    .put("score", h.score)
            )
        }
        return arr.toString()
    }

    private fun decodeAskHits(root: JSONObject, key: String): List<AskHit>? {
        val arr = root.optJSONArray(key) ?: return null
        val out = ArrayList<AskHit>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                AskHit(
                    index = o.optInt("index", 0),
                    start = o.optDouble("start", 0.0),
                    end = o.optDouble("end", 0.0),
                    text = o.optString("text"),
                    zh = o.optString("zh"),
                    score = o.optInt("score", 0),
                )
            )
        }
        return out
    }

    fun askSearch(cues: List<AskCue>, query: String): List<AskHit>? {
        if (!available) return null
        val rawJson = runCatching { nativeAskSearch(encodeAskCues(cues), query) }.getOrNull()
        return envelope(rawJson, "hits") { root -> decodeAskHits(root, "hits") }
    }

    fun askPickContext(cues: List<AskCue>, query: String, limit: Int): List<AskHit>? {
        if (!available) return null
        val rawJson = runCatching { nativeAskPickContext(encodeAskCues(cues), query, limit) }.getOrNull()
        return envelope(rawJson, "hits") { root -> decodeAskHits(root, "hits") }
    }

    fun askQueryTerms(query: String): Pair<String, List<String>>? {
        if (!available) return null
        val rawJson = runCatching { nativeAskQueryTerms(query) }.getOrNull()
        return envelope(rawJson, "result") { root ->
            val r = root.optJSONObject("result") ?: return@envelope null
            val arr = r.optJSONArray("terms") ?: JSONArray()
            val terms = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) terms.add(arr.optString(i))
            r.optString("phrase") to terms
        }
    }

    fun askBuildPrompt(question: String, hits: List<AskHit>): String? {
        if (!available) return null
        val rawJson = runCatching { nativeAskBuildPrompt(question, encodeAskHits(hits)) }.getOrNull()
        return envelope(rawJson, "prompt") { root ->
            if (!root.has("prompt")) null else root.optString("prompt")
        }
    }

    fun askClockLabel(sec: Double): String? {
        if (!available) return null
        val rawJson = runCatching { nativeAskClockLabel(sec) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    /** 返回 null 表示内核不可用；`OptionalDouble.empty()` 表示文本不是合法时间码。 */
    fun askParseClock(text: String): OptionalDouble? {
        if (!available) return null
        val rawJson = runCatching { nativeAskParseClock(text) }.getOrNull()
        return envelope(rawJson, "sec") { root ->
            if (!root.has("sec")) null
            else if (root.isNull("sec")) OptionalDouble.empty()
            else OptionalDouble.of(root.optDouble("sec", 0.0))
        }
    }

    fun askSplitCitations(answer: String): List<Pair<String, Double?>>? {
        if (!available) return null
        val rawJson = runCatching { nativeAskSplitCitations(answer) }.getOrNull()
        return envelope(rawJson, "parts") { root ->
            val arr = root.optJSONArray("parts") ?: return@envelope null
            val out = ArrayList<Pair<String, Double?>>(arr.length())
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                val at = if (pair.isNull(1)) null else pair.optDouble(1, 0.0)
                out.add(pair.optString(0) to at)
            }
            out
        }
    }

    fun askHighlight(text: String, query: String): List<IntRange>? {
        if (!available) return null
        val rawJson = runCatching { nativeAskHighlight(text, query) }.getOrNull()
        return envelope(rawJson, "ranges") { root ->
            val arr = root.optJSONArray("ranges") ?: return@envelope null
            val out = ArrayList<IntRange>(arr.length())
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                val s = pair.optInt(0, -1)
                val e = pair.optInt(1, -1)
                if (s >= 0 && e > s) out.add(s until e)
            }
            out
        }
    }

    // ------------------------------------------------------------ 摘录本（mt-mobile::excerpt）

    private fun encodeExcerptItem(c: Excerpt): JSONObject =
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

    private fun encodeExcerpts(items: List<Excerpt>): String {
        val arr = JSONArray()
        items.forEach { arr.put(encodeExcerptItem(it)) }
        return arr.toString()
    }

    private fun decodeExcerpts(root: JSONObject, key: String): List<Excerpt>? {
        val arr = root.optJSONArray(key) ?: return null
        val out = ArrayList<Excerpt>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                Excerpt(
                    id = o.optString("id"),
                    episodeId = o.optString("episodeId"),
                    title = o.optString("title"),
                    showName = o.optString("showName"),
                    start = o.optDouble("start", 0.0),
                    end = o.optDouble("end", 0.0),
                    text = o.optString("text"),
                    at = o.optLong("at", 0L),
                    clip = o.optString("clip"),
                )
            )
        }
        return out
    }

    /** 返回 null 表示内核不可用；`OptionalInt.empty()` 表示没有命中的句。 */
    fun excerptsCueIndex(lines: List<TranscriptLine>, timeSec: Double, hint: Int?): OptionalInt? {
        if (!available) return null
        val rawJson = runCatching { nativeExcerptsCueIndex(encodeLines(lines), timeSec, hint ?: -1) }.getOrNull()
        return envelope(rawJson, "index") { root ->
            if (!root.has("index")) null
            else if (root.isNull("index")) OptionalInt.empty()
            else OptionalInt.of(root.optInt("index", 0))
        }
    }

    fun excerptsWindow(lines: List<TranscriptLine>, idx: Int): ExcerptWindow? {
        if (!available) return null
        val rawJson = runCatching { nativeExcerptsWindow(encodeLines(lines), idx) }.getOrNull()
        return envelope(rawJson, "window") { root ->
            val w = root.optJSONObject("window") ?: return@envelope null
            ExcerptWindow(w.optString("text"), w.optDouble("start", 0.0), w.optDouble("end", 0.0))
        }
    }

    fun excerptsCueEnd(lines: List<TranscriptLine>, idx: Int): Double? {
        if (!available) return null
        val rawJson = runCatching { nativeExcerptsCueEnd(encodeLines(lines), idx) }.getOrNull()
        return envelope(rawJson, "sec") { root ->
            if (!root.has("sec")) null else root.optDouble("sec", 0.0)
        }
    }

    fun excerptsAppend(items: List<Excerpt>, item: Excerpt, max: Int): List<Excerpt>? {
        if (!available) return null
        val rawJson = runCatching {
            nativeExcerptsAppend(encodeExcerpts(items), encodeExcerptItem(item).toString(), max)
        }.getOrNull()
        return envelope(rawJson, "excerpts") { root -> decodeExcerpts(root, "excerpts") }
    }

    fun excerptsNewId(nowMs: Long, nonce: Long): String? {
        if (!available) return null
        val rawJson = runCatching { nativeExcerptsNewId(nowMs, nonce) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    fun excerptsEncode(items: List<Excerpt>): String? {
        if (!available) return null
        val rawJson = runCatching { nativeExcerptsEncode(encodeExcerpts(items)) }.getOrNull()
        return envelope(rawJson, "json") { root ->
            if (!root.has("json")) null else root.optString("json")
        }
    }

    fun excerptsDecode(raw: String): List<Excerpt>? {
        if (!available) return null
        val rawJson = runCatching { nativeExcerptsDecode(raw) }.getOrNull()
        return envelope(rawJson, "excerpts") { root -> decodeExcerpts(root, "excerpts") }
    }

    fun excerptsExport(items: List<Excerpt>, exportedAt: Long): String? {
        if (!available) return null
        val rawJson = runCatching { nativeExcerptsExport(encodeExcerpts(items), exportedAt) }.getOrNull()
        return envelope(rawJson, "json") { root ->
            if (!root.has("json")) null else root.optString("json")
        }
    }

    // ------------------------------------------------------------ 精听四步（mt-mobile::intensive）

    private fun stepsMask(steps: List<Boolean>): Int =
        (0 until 4).fold(0) { m, i -> if (steps.getOrNull(i) == true) m or (1 shl i) else m }

    private fun maskSteps(mask: Int): List<Boolean> = List(4) { i -> (mask shr i) and 1 == 1 }

    fun intensiveNames(): List<String>? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveNames() }.getOrNull()
        return envelope(rawJson, "names") { root ->
            val arr = root.optJSONArray("names") ?: return@envelope null
            List(arr.length()) { arr.optString(it) }
        }
    }

    fun intensiveHints(): List<String>? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveHints() }.getOrNull()
        return envelope(rawJson, "hints") { root ->
            val arr = root.optJSONArray("hints") ?: return@envelope null
            List(arr.length()) { arr.optString(it) }
        }
    }

    /** 返回「下一个未完成步骤下标」：`null` = 内核不可用；`-1` = 四步都完成。 */
    fun intensiveNextStep(steps: List<Boolean>): Int? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveNextStep(stepsMask(steps)) }.getOrNull()
        return envelope(rawJson, "index") { root ->
            if (!root.has("index")) null else root.optInt("index", -1)
        }
    }

    fun intensiveDoneCount(steps: List<Boolean>): Int? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveDoneCount(stepsMask(steps)) }.getOrNull()
        return envelope(rawJson, "count") { root ->
            if (!root.has("count")) null else root.optInt("count", 0)
        }
    }

    fun intensiveHint(steps: List<Boolean>): String? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveHint(stepsMask(steps)) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    fun intensiveMarkStep(steps: List<Boolean>, index: Int): List<Boolean>? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveMarkStep(stepsMask(steps), index) }.getOrNull()
        return envelope(rawJson, "mask") { root ->
            if (!root.has("mask")) null else maskSteps(root.optInt("mask", 0))
        }
    }

    fun intensiveEncodeProgress(progress: Map<String, List<Boolean>>): String? {
        if (!available) return null
        val pairs = JSONArray()
        progress.forEach { (id, steps) ->
            val arr = JSONArray()
            for (i in 0 until 4) arr.put(steps.getOrNull(i) == true)
            pairs.put(JSONArray().put(id).put(arr))
        }
        val rawJson = runCatching { nativeIntensiveEncodeProgress(pairs.toString()) }.getOrNull()
        return envelope(rawJson, "json") { root ->
            if (!root.has("json")) null else root.optString("json")
        }
    }

    fun intensiveDecodeProgress(raw: String): Map<String, List<Boolean>>? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveDecodeProgress(raw) }.getOrNull()
        return envelope(rawJson, "entries") { root ->
            val arr = root.optJSONArray("entries") ?: return@envelope null
            val out = LinkedHashMap<String, List<Boolean>>()
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                val id = pair.optString(0)
                val steps = pair.optJSONArray(1) ?: continue
                out[id] = List(4) { j -> steps.optBoolean(j, false) }
            }
            out
        }
    }

    private fun encodeNoteItems(notes: List<NoteItem>): String {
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

    fun intensiveEncodeNotes(notes: List<NoteItem>): String? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveEncodeNotes(encodeNoteItems(notes)) }.getOrNull()
        return envelope(rawJson, "json") { root ->
            if (!root.has("json")) null else root.optString("json")
        }
    }

    fun intensiveDecodeNotes(raw: String): List<NoteItem>? {
        if (!available) return null
        val rawJson = runCatching { nativeIntensiveDecodeNotes(raw) }.getOrNull()
        return envelope(rawJson, "notes") { root ->
            val arr = root.optJSONArray("notes") ?: return@envelope null
            val out = ArrayList<NoteItem>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                out.add(
                    NoteItem(
                        episodeId = o.optString("episodeId"),
                        title = o.optString("title"),
                        body = o.optString("body"),
                        at = o.optLong("at", 0L),
                    )
                )
            }
            out
        }
    }

    // ------------------------------------------------------------ 跨设备同步（mt-mobile::sync）

private fun progressPairs(progress: Map<String, List<Boolean>>): JSONArray {
        val pairs = JSONArray()
        progress.forEach { (id, steps) ->
            val arr = JSONArray()
            for (i in 0 until 4) arr.put(steps.getOrNull(i) == true)
            pairs.put(JSONArray().put(id).put(arr))
        }
        return pairs
    }

    private fun encodeAdEditPairs(edits: Map<String, AdEdit>): JSONArray {
        val pairs = JSONArray()
        edits.forEach { (episodeId, edit) ->
            val added = JSONArray()
            edit.added.forEach { r ->
                added.put(
                    JSONObject()
                        .put("start", r.start.toDouble())
                        .put("end", r.end.toDouble())
                        .put("why", r.why)
                        .put("strong", r.strong)
                        .put("ai", r.ai)
                        .put("tag", r.tag)
                )
            }
            val hidden = JSONArray()
            edit.hidden.forEach { (s, e) -> hidden.put(JSONArray().put(s.toDouble()).put(e.toDouble())) }
            pairs.put(JSONArray().put(episodeId).put(JSONObject().put("added", added).put("hidden", hidden)))
        }
        return pairs
    }

    private fun decodeAdEditPairs(arr: JSONArray): Map<String, AdEdit> {
        val out = LinkedHashMap<String, AdEdit>()
        for (i in 0 until arr.length()) {
            val pair = arr.optJSONArray(i) ?: continue
            val episodeId = pair.optString(0)
            val obj = pair.optJSONObject(1) ?: continue
            val added = ArrayList<AdRange>()
            val addedArr = obj.optJSONArray("added") ?: JSONArray()
            for (j in 0 until addedArr.length()) {
                val r = addedArr.optJSONObject(j) ?: continue
                val start = r.optDouble("start", Double.NaN)
                val end = r.optDouble("end", Double.NaN)
                if (start.isNaN() || end.isNaN() || end <= start) continue
                added.add(
                    AdRange(
                        start = start.toFloat(),
                        end = end.toFloat(),
                        why = r.optString("why", "手动标记"),
                        strong = r.optBoolean("strong", true),
                        ai = r.optBoolean("ai", false),
                        tag = r.optString("tag", "ad").ifBlank { "ad" },
                    )
                )
            }
            val hidden = ArrayList<Pair<Float, Float>>()
            val hiddenArr = obj.optJSONArray("hidden") ?: JSONArray()
            for (j in 0 until hiddenArr.length()) {
                val p = hiddenArr.optJSONArray(j) ?: continue
                val s = p.optDouble(0, Double.NaN)
                val e = p.optDouble(1, Double.NaN)
                if (s.isNaN() || e.isNaN()) continue
                hidden.add(s.toFloat() to e.toFloat())
            }
            val edit = AdEdit(added = added, hidden = hidden)
            if (!edit.isEmpty()) out[episodeId] = edit
        }
        return out
    }

    private fun decodeProgressPairs(arr: JSONArray): Map<String, List<Boolean>> {
        val out = LinkedHashMap<String, List<Boolean>>()
        for (i in 0 until arr.length()) {
            val pair = arr.optJSONArray(i) ?: continue
            val id = pair.optString(0)
            val steps = pair.optJSONArray(1) ?: continue
            out[id] = List(4) { j -> steps.optBoolean(j, false) }
        }
        return out
    }

    private fun decodeExcerptArray(arr: JSONArray?): List<Excerpt> {
        if (arr == null) return emptyList()
        val out = ArrayList<Excerpt>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                Excerpt(
                    id = o.optString("id"),
                    episodeId = o.optString("episodeId"),
                    title = o.optString("title"),
                    showName = o.optString("showName"),
                    start = o.optDouble("start", 0.0),
                    end = o.optDouble("end", 0.0),
                    text = o.optString("text"),
                    at = o.optLong("at", 0L),
                    clip = o.optString("clip"),
                )
            )
        }
        return out
    }

    private fun decodeNoteArray(arr: JSONArray?): List<NoteItem> {
        if (arr == null) return emptyList()
        val out = ArrayList<NoteItem>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                NoteItem(
                    episodeId = o.optString("episodeId"),
                    title = o.optString("title"),
                    body = o.optString("body"),
                    at = o.optLong("at", 0L),
                )
            )
        }
        return out
    }

    fun adScanEncodeEdits(edits: Map<String, AdEdit>): String? {
        if (!available) return null
        val rawJson = runCatching { nativeAdScanEncodeEdits(encodeAdEditPairs(edits).toString()) }.getOrNull()
        return envelope(rawJson, "json") { root ->
            if (!root.has("json")) null else root.optString("json")
        }
    }

    fun adScanDecodeEdits(raw: String): Map<String, AdEdit>? {
        if (!available) return null
        val rawJson = runCatching { nativeAdScanDecodeEdits(raw) }.getOrNull()
        return envelope(rawJson, "entries") { root ->
            val arr = root.optJSONArray("entries") ?: return@envelope null
            decodeAdEditPairs(arr)
        }
    }

    private fun encodeSyncPrefsWire(p: SyncPrefs): JSONObject = JSONObject()
        .put("speed", p.speed.toDouble())
        .put("bilingual", p.bilingual)
        .put("autoNext", p.autoNext)
        .put("skipIntro", p.skipIntro)
        .put("gapless", p.gapless)
        .put("seekBackSec", p.seekBackSec)
        .put("seekForwardSec", p.seekForwardSec)
        .put("readerFontSp", p.readerFontSp.toDouble())
        .put("readerLead", p.readerLead.toDouble())
        .put("readerParaDp", p.readerParaDp.toDouble())
        .put("autoScroll", p.autoScroll)
        .put("wallCols", p.wallCols)
        .put("wallpaper", p.wallpaper)
        .put("tintStrength", p.tintStrength.toDouble())
        .put("skipAds", p.skipAds)
        .put("skipLevel", p.skipLevel)
        .put("intensiveCollapsed", p.intensiveCollapsed)
        .put("excerpts", JSONArray(encodeExcerpts(p.excerpts)))
        .put("adEdits", encodeAdEditPairs(p.adEdits))
        .put("intensiveProgress", progressPairs(p.intensiveProgress))
        .put("notes", JSONArray(encodeNoteItems(p.notes)))
        .put("expressiveTheme", p.expressiveTheme)
        .put("expressiveAppearance", p.expressiveAppearance)
        .put("expressivePlayerStyle", p.expressivePlayerStyle)
        .put("expressiveTrLang", p.expressiveTrLang)
        .put("expressiveMotion", p.expressiveMotion)
        .put("expressiveDynamicColor", p.expressiveDynamicColor)

    private fun encodeSyncSnapshotWire(s: SyncSnapshot): String {
        val progress = JSONArray()
        s.progress.forEach { (k, v) -> progress.put(JSONArray().put(k).put(v)) }
        val themes = JSONArray()
        s.themes.filter { it.id.trim().isNotEmpty() }.sortedBy { it.id.trim() }.forEach { t ->
            val o = JSONObject().put("id", t.id.trim()).put("themeJson", t.themeJson)
            if (t.assets.isNotEmpty()) {
                o.put("assets", JSONArray().apply {
                    t.assets.sortedBy { it.path }.forEach { a ->
                        put(JSONObject().put("path", a.path).put("base64", a.base64))
                    }
                })
            }
            themes.put(o)
        }
        val active = s.activeThemeId?.trim()?.takeIf { it.isNotEmpty() }
        val playerStyle = s.playerStyleId?.trim()?.takeIf { it.isNotEmpty() }
        val lyricStyle = s.lyricStyleId?.trim()?.takeIf { it.isNotEmpty() }
        return JSONObject()
            .put("version", s.version)
            .put("exportedAt", s.exportedAt)
            .put("progress", progress)
            .put("subscriptions", JSONArray(s.subscriptions.toList()))
            .put("favorites", JSONArray(s.favorites.toList()))
            .put("prefs", encodeSyncPrefsWire(s.prefs))
            .put("themes", themes)
            .put("activeThemeId", active ?: JSONObject.NULL)
            .put("playerStyleId", playerStyle ?: JSONObject.NULL)
            .put("lyricStyleId", lyricStyle ?: JSONObject.NULL)
            .toString()
    }

    private fun decodeSyncSnapshot(root: JSONObject): SyncSnapshot? {
        val s = root.optJSONObject("snapshot") ?: return null
        val progress = LinkedHashMap<String, Long>()
        s.optJSONArray("progress")?.let { arr ->
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                progress[pair.optString(0)] = pair.optLong(1, 0L)
            }
        }
        val subs = LinkedHashSet<String>()
        s.optJSONArray("subscriptions")?.let { arr -> for (i in 0 until arr.length()) subs.add(arr.optString(i)) }
        val favs = LinkedHashSet<String>()
        s.optJSONArray("favorites")?.let { arr -> for (i in 0 until arr.length()) favs.add(arr.optString(i)) }
        val po = s.optJSONObject("prefs") ?: JSONObject()
        val prefs = SyncPrefs(
            speed = po.optDouble("speed", 1.0).toFloat(),
            bilingual = po.optBoolean("bilingual", true),
            autoNext = po.optBoolean("autoNext", true),
            skipIntro = po.optBoolean("skipIntro", true),
            gapless = po.optBoolean("gapless", false),
            seekBackSec = po.optInt("seekBackSec", 15),
            seekForwardSec = po.optInt("seekForwardSec", 30),
            readerFontSp = po.optDouble("readerFontSp", 20.0).toFloat(),
            readerLead = po.optDouble("readerLead", 1.45).toFloat(),
            readerParaDp = ReaderStyle.clampPara(
                po.optDouble("readerParaDp", ReaderStyle.DEFAULT_PARA_DP.toDouble()).toFloat()
            ),
            autoScroll = po.optBoolean("autoScroll", true),
            wallCols = po.optInt("wallCols", 4),
            wallpaper = po.optString("wallpaper", "tint").ifBlank { "tint" },
            tintStrength = po.optDouble("tintStrength", 1.0).toFloat(),
            skipAds = po.optBoolean("skipAds", false),
            skipLevel = SkipLevel.fromKey(po.optString("skipLevel", SkipLevel.AdsPromo.key)).key,
            excerpts = decodeExcerptArray(po.optJSONArray("excerpts")),
            adEdits = decodeAdEditPairs(po.optJSONArray("adEdits") ?: JSONArray()),
            intensiveProgress = decodeProgressPairs(po.optJSONArray("intensiveProgress") ?: JSONArray()),
            intensiveCollapsed = po.optBoolean("intensiveCollapsed", true),
            notes = decodeNoteArray(po.optJSONArray("notes")),
            expressiveTheme = normalizeExpressiveTheme(po.optString("expressiveTheme", "classic")),
            expressiveAppearance = normalizeExpressiveAppearance(po.optString("expressiveAppearance", "Dark")),
            expressivePlayerStyle = normalizeExpressivePlayerStyle(po.optString("expressivePlayerStyle", "Expressive")),
            expressiveTrLang = normalizeExpressiveTrLang(po.optString("expressiveTrLang", "En")),
            expressiveMotion = po.optBoolean("expressiveMotion", true),
            expressiveDynamicColor = po.optBoolean("expressiveDynamicColor", true),
        )
        val byId = LinkedHashMap<String, SyncTheme>()
        s.optJSONArray("themes")?.let { arr ->
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").trim()
                if (id.isEmpty()) continue
                val assets = ArrayList<SyncThemeAsset>()
                o.optJSONArray("assets")?.let { aa ->
                    for (j in 0 until aa.length()) {
                        val ao = aa.optJSONObject(j) ?: continue
                        val path = ao.optString("path", "").trim()
                        val b64 = ao.optString("base64", "")
                        if (path.isNotEmpty() && b64.isNotEmpty()) assets.add(SyncThemeAsset(path, b64))
                    }
                }
                byId[id] = SyncTheme(id, o.optString("themeJson", ""), assets)
            }
        }
        val themes = byId.entries.sortedBy { it.key }.map { it.value }
        val activeThemeId = if (s.isNull("activeThemeId")) null
        else s.optString("activeThemeId", "").trim().takeIf { it.isNotEmpty() }
        val playerStyleId = if (s.isNull("playerStyleId")) null
        else s.optString("playerStyleId", "").trim().takeIf { it.isNotEmpty() }
        val lyricStyleId = if (s.isNull("lyricStyleId")) null
        else s.optString("lyricStyleId", "").trim().takeIf { it.isNotEmpty() }
        return SyncSnapshot(
            version = s.optInt("version", 1),
            exportedAt = s.optLong("exportedAt", 0L),
            progress = progress,
            subscriptions = subs,
            favorites = favs,
            prefs = prefs,
            themes = themes,
            activeThemeId = activeThemeId,
            playerStyleId = playerStyleId,
            lyricStyleId = lyricStyleId,
        )
    }

    fun syncEncode(snapshot: SyncSnapshot): String? {
        if (!available) return null
        val rawJson = runCatching { nativeSyncEncode(encodeSyncSnapshotWire(snapshot)) }.getOrNull()
        return envelope(rawJson, "json") { root ->
            if (!root.has("json")) null else root.optString("json")
        }
    }

    /** 返回 null 表示内核不可用或内核拒绝（调用方回退 Kotlin 解码，异常类型与原来一致）。 */
    fun syncDecode(raw: String): SyncSnapshot? {
        if (!available) return null
        val rawJson = runCatching { nativeSyncDecode(raw) }.getOrNull()
        return envelope(rawJson, "snapshot") { root -> decodeSyncSnapshot(root) }
    }

    fun syncMerge(local: SyncSnapshot, incoming: SyncSnapshot): SyncSnapshot? {
        if (!available) return null
        val rawJson = runCatching {
            nativeSyncMerge(encodeSyncSnapshotWire(local), encodeSyncSnapshotWire(incoming))
        }.getOrNull()
        return envelope(rawJson, "snapshot") { root -> decodeSyncSnapshot(root) }
    }

    // ------------------------------------------------------------ 播客 RSS（mt-mobile::podcast）

private fun nullableString(o: JSONObject, key: String): String? =
        if (!o.has(key) || o.isNull(key)) null else o.optString(key)

    private fun decodeChaptersWithApi(arr: JSONArray?): List<Chapter> {
        if (arr == null) return emptyList()
        val out = ArrayList<Chapter>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(Chapter(o.optString("title"), o.optInt("startSec", 0)))
        }
        return out
    }

    private fun decodePersonsWithApi(arr: JSONArray?): List<Person> {
        if (arr == null) return emptyList()
        val out = ArrayList<Person>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(Person(o.optString("name"), o.optString("role"), o.optString("group")))
        }
        return out
    }

    private fun decodeAlternatesWithApi(arr: JSONArray?): List<Alternate> {
        if (arr == null) return emptyList()
        val out = ArrayList<Alternate>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            out.add(
                Alternate(
                    video = o.optBoolean("video", false),
                    title = o.optString("title"),
                    kind = o.optString("kind"),
                    bytes = o.optLong("bytes", 0L),
                    uri = o.optString("uri"),
                )
            )
        }
        return out
    }

    private fun decodeRssFeed(root: JSONObject): RssFeed? {
        val o = root.optJSONObject("feed") ?: return null
        val itemsArr = o.optJSONArray("items") ?: JSONArray()
        val items = ArrayList<RssItem>(itemsArr.length())
        for (i in 0 until itemsArr.length()) {
            val it = itemsArr.optJSONObject(i) ?: continue
            val pub = if (!it.has("pubDateMillis") || it.isNull("pubDateMillis")) null else it.optLong("pubDateMillis", 0L)
            items.add(
                RssItem(
                    guid = it.optString("guid"),
                    title = it.optString("title"),
                    pubDateMillis = pub,
                    durationSec = it.optInt("durationSec", 0),
                    audioUrl = nullableString(it, "audioUrl"),
                    videoUrl = nullableString(it, "videoUrl"),
                    videoMime = nullableString(it, "videoMime"),
                    description = it.optString("description"),
                    link = it.optString("link"),
                    transcriptUrl = nullableString(it, "transcriptUrl"),
                    chapters = decodeChaptersWithApi(it.optJSONArray("chapters")),
                    chaptersUrl = nullableString(it, "chaptersUrl"),
                    imageUrl = it.optString("imageUrl"),
                    persons = decodePersonsWithApi(it.optJSONArray("persons")),
                    alternates = decodeAlternatesWithApi(it.optJSONArray("alternates")),
                )
            )
        }
        return RssFeed(
            title = o.optString("title"),
            description = o.optString("description"),
            link = o.optString("link"),
            imageUrl = o.optString("imageUrl"),
            items = items,
        )
    }

    fun podcastParseFeed(xml: String, maxItems: Int): RssFeed? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastParseFeed(xml, maxItems) }.getOrNull()
        return envelope(rawJson, "feed") { root -> decodeRssFeed(root) }
    }

    fun podcastParsePersons(block: String): List<Person>? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastParsePersons(block) }.getOrNull()
        return envelope(rawJson, "persons") { root -> decodePersonsWithApi(root.optJSONArray("persons")) }
    }

    fun podcastParseAlternates(block: String): List<Alternate>? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastParseAlternates(block) }.getOrNull()
        return envelope(rawJson, "alternates") { root -> decodeAlternatesWithApi(root.optJSONArray("alternates")) }
    }

    fun podcastParseChaptersJson(raw: String): List<Chapter>? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastParseChaptersJson(raw) }.getOrNull()
        return envelope(rawJson, "chapters") { root -> decodeChaptersWithApi(root.optJSONArray("chapters")) }
    }

    fun podcastParseInlineChapters(block: String): List<Chapter>? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastParseInlineChapters(block) }.getOrNull()
        return envelope(rawJson, "chapters") { root -> decodeChaptersWithApi(root.optJSONArray("chapters")) }
    }

    /** 返回 null 表示内核不可用；`OptionalDouble.empty()` 表示不是合法时间码。 */
    fun podcastParseTimecode(raw: String): OptionalDouble? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastParseTimecode(raw) }.getOrNull()
        return envelope(rawJson, "sec") { root ->
            if (!root.has("sec")) null
            else if (root.isNull("sec")) OptionalDouble.empty()
            else OptionalDouble.of(root.optDouble("sec", 0.0))
        }
    }

    fun podcastParseDurationSeconds(raw: String): Int? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastParseDurationSeconds(raw) }.getOrNull()
        return envelope(rawJson, "sec") { root ->
            if (!root.has("sec")) null else root.optInt("sec", 0)
        }
    }

    /** 返回 null 表示内核不可用；`OptionalLong.empty()` 表示解析失败。 */
    fun podcastParseDateMillis(raw: String): OptionalLong? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastParseDateMillis(raw) }.getOrNull()
        return envelope(rawJson, "ms") { root ->
            if (!root.has("ms")) null
            else if (root.isNull("ms")) OptionalLong.empty()
            else OptionalLong.of(root.optLong("ms", 0L))
        }
    }

    fun podcastRelativeDate(epochMs: Long, nowMs: Long, offsetSecs: Int): String? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastRelativeDate(epochMs, nowMs, offsetSecs) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    fun podcastStableHash(value: String, length: Int): String? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastStableHash(value, length) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    fun podcastHostOf(url: String): String? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastHostOf(url) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    fun podcastStripHtml(value: String): String? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastStripHtml(value) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    fun podcastDecodeEntities(value: String): String? {
        if (!available) return null
        val rawJson = runCatching { nativePodcastDecodeEntities(value) }.getOrNull()
        return envelope(rawJson, "text") { root ->
            if (!root.has("text")) null else root.optString("text")
        }
    }

    // ------------------------------------------------------------ 编码 / 解码

    /** 最近一次编码的 lines（同一 List 实例直接复用，ReaderScreen 每次按键查找不重复序列化）。 */
    private var cachedLines: List<TranscriptLine>? = null
    private var cachedLinesJson: String? = null

    @Synchronized
    internal fun encodeLines(lines: List<TranscriptLine>): String {
        if (cachedLines === lines && cachedLinesJson != null) return cachedLinesJson!!
        val arr = JSONArray()
        lines.forEach { line ->
            val words = JSONArray()
            line.words.forEach { w ->
                words.put(JSONArray().put(w.text).put(w.startSec).put(w.endSec))
            }
            arr.put(
                JSONObject()
                    .put("i", line.index)
                    .put("s", line.startSec)
                    .put("e", line.endSec)
                    .put("en", line.en)
                    .put("zh", line.zh)
                    .put("w", words)
            )
        }
        val json = arr.toString()
        cachedLines = lines
        cachedLinesJson = json
        return json
    }

    private fun decodeLines(arr: JSONArray): List<TranscriptLine> {
        val out = ArrayList<TranscriptLine>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val words = ArrayList<WordTime>()
            val w = o.optJSONArray("w")
            if (w != null) {
                for (j in 0 until w.length()) {
                    val t = w.optJSONArray(j) ?: continue
                    if (t.length() < 3) continue
                    words.add(WordTime(t.optString(0), t.optDouble(1, 0.0), t.optDouble(2, 0.0)))
                }
            }
            out.add(
                TranscriptLine(
                    index = o.optInt("i", out.size),
                    startSec = o.optDouble("s", 0.0),
                    endSec = o.optDouble("e", 0.0),
                    en = o.optString("en"),
                    zh = o.optString("zh"),
                    words = words,
                )
            )
        }
        return out
    }

    private fun encodeRanges(ranges: List<AdRange>): String {
        val arr = JSONArray()
        ranges.forEach { r ->
            arr.put(
                JSONObject()
                    .put("start", r.start.toDouble())
                    .put("end", r.end.toDouble())
                    .put("why", r.why)
                    .put("strong", r.strong)
                    .put("ai", r.ai)
                    .put("tag", r.tag)
            )
        }
        return arr.toString()
    }

    private fun decodeRanges(arr: JSONArray): List<AdRange> {
        val out = ArrayList<AdRange>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val start = o.optDouble("start", Double.NaN)
            val end = o.optDouble("end", Double.NaN)
            if (start.isNaN() || end.isNaN() || end <= start) continue
            out.add(
                AdRange(
                    start = start.toFloat(),
                    end = end.toFloat(),
                    why = o.optString("why"),
                    strong = o.optBoolean("strong", false),
                    ai = o.optBoolean("ai", false),
                    tag = o.optString("tag", "ad").ifBlank { "ad" },
                )
            )
        }
        return out
    }

    // ------------------------------------------------------------ 主题 schema（mt-mobile::theme）

    /** 当前版本（兼容 v1 的 v2）JSON Schema 文档（与桌面 `mt_core::theme::json_schema()` 同一份）。 */
    fun themeSchema(): String? {
        if (!available) return null
        val rawJson = runCatching { nativeThemeSchema() }.getOrNull()
        return envelope(rawJson, "themeSchema") { root ->
            root.optJSONObject("schema")?.toString()
        }
    }

    /** 校验一份 `theme.json`：id/name、ok 与全部 error/warning 问题。 */
    fun themeCheck(themeJson: String): ThemeCheck? {
        if (!available) return null
        val rawJson = runCatching { nativeThemeCheck(themeJson) }.getOrNull()
        return envelope(rawJson, "themeCheck") { root ->
            val o = root.optJSONObject("check") ?: return@envelope null
            val issues = ArrayList<ThemeIssue>()
            o.optJSONArray("issues")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    issues.add(
                        ThemeIssue(
                            severity = item.optString("severity", ThemeIssue.SEVERITY_ERROR),
                            field = item.optString("field", ""),
                            message = item.optString("message", ""),
                        )
                    )
                }
            }
            ThemeCheck(
                id = o.optString("id", ""),
                name = o.optString("name", ""),
                ok = o.optBoolean("ok", false),
                issues = issues,
            )
        }
    }

    /** 按 `light` / `dark` 解析成完整主题 JSON（与桌面 `ThemeSpec::resolve` 同口径）。 */
    fun themeResolve(themeJson: String, mode: String): String? {
        if (!available) return null
        val rawJson = runCatching { nativeThemeResolve(themeJson, mode) }.getOrNull()
        return envelope(rawJson, "themeResolve") { root ->
            root.optJSONObject("theme")?.toString()
        }
    }

    // ------------------------------------------------------------ 信封解析 / 日志

    private inline fun <T> envelope(raw: String?, key: String, block: (JSONObject) -> T?): T? {
        if (raw.isNullOrEmpty()) return null
        val root = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        if (!root.optBoolean("ok", false)) {
            logFallback(key, root.optString("error"))
            return null
        }
        return runCatching { block(root) }.getOrNull()
    }

    /** 仅 debug 构建输出原生失败日志，release 不把错误细节写到 logcat。 */
    private fun log(msg: String) {
        if (!BuildConfig.DEBUG) return
        runCatching { Log.i(TAG, msg) }
    }

    /**
     * JNI 失败回退分级日志（P1-3）：
     * - debug：记录具体错误细节，便于定位 JNI 反序列化/符号缺失；
     * - release：只记录方法名与回退事实，不泄漏错误细节，同时保留可观测性。
     */
    private fun logFallback(key: String, error: String) {
        if (BuildConfig.DEBUG) {
            log("$key 调用失败：$error")
        } else {
            runCatching { Log.w(TAG, "$key 回退 Kotlin 实现") }
        }
    }

    /** 供自检/诊断：当前原生库是否可用及 ABI 信息。 */
    fun diagnostics(): String = buildString {
        append("available=").append(available)
        append(", abi=").append(abiVersion)
        append(", expected=").append(EXPECTED_ABI)
        if (!buildInfo.isNullOrBlank()) append(", info=").append(buildInfo)
    }
}
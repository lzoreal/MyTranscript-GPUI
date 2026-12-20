package com.myt.cover.rust

import android.content.Context
import android.util.Log
import com.myt.cover.data.OpmlCodec
import com.myt.cover.data.OpmlFeed
import com.myt.cover.data.TranscriptParser
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.StatsRules
import com.myt.cover.reader.AdCue
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.AskCue
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.SearchHit
import com.myt.cover.reader.StudyCards
import com.myt.cover.reader.TranscriptSearch

/**
 * 调试包启动时的「共享 Rust 内核 ↔ Kotlin 回退」一致性自检。
 *
 * 只在 `BuildConfig.DEBUG` 下由 [com.myt.cover.CoverApp] 在后台线程跑一次，结果写 logcat（tag `MtRustCore`）：
 * `PARITY PASS n checks: …` 或 `PARITY FAIL <项> …`。release 包不执行、不影响启动。
 */
object RustSelfCheck {
    private const val TAG = "MtRustCore"

    fun runAsync(context: Context) {
        val app = context.applicationContext
        Thread(
            { runCatching { run(app) }.onFailure { Log.w(TAG, "PARITY ERROR ${it.message}") } },
            "mt-rust-parity",
        ).start()
    }

    fun run(context: Context): Boolean {
        if (!RustCore.available) {
            Log.w(TAG, "PARITY SKIP rust core unavailable (abi=${RustCore.abiVersion})")
            return false
        }
        val passed = ArrayList<String>()
        var ok = true
        fun check(name: String, cond: Boolean, detail: String = "") {
            if (cond) {
                passed.add(name)
            } else {
                ok = false
                Log.w(TAG, "PARITY FAIL $name $detail")
            }
        }

        // 1) 真实字幕：Rust 解析 == Kotlin 解析（全字段，含词级时间 double）
        val raw = context.assets.open("transcripts/smartless_bill_hader.json")
            .bufferedReader(Charsets.UTF_8).use { it.readText() }
        val kLines = TranscriptParser.parseLinesKotlin(raw)
        val rLines = RustCore.transcriptParse(raw)
        check("parse", rLines == kLines, "kotlin=${kLines.size} rust=${rLines?.size}")
        check("parse-1492", rLines?.size == 1492 && kLines.size == 1492, "rust=${rLines?.size}")
        if (rLines != null && rLines != kLines) {
            val i = rLines.indices.firstOrNull { rLines[it] != kLines.getOrNull(it) } ?: -1
            Log.w(TAG, "PARITY FAIL parse-detail index=$i rust=${rLines.getOrNull(i)} kotlin=${kLines.getOrNull(i)}")
        }

        // 2) 全文检索：Rust == Kotlin（大小写 / 英文 / 中文 / 重复命中）
        for (q in listOf("the", "The", "you", "a", "cut", "THE", "hello", "你好")) {
            val kHits = TranscriptSearch.findKotlin(kLines, q)
            val rHits = RustCore.transcriptSearch(kLines, q)?.map { SearchHit(it.lineIndex, it.field, it.range) }
            check("search:$q", rHits == kHits, "kotlin=${kHits.size} rust=${rHits?.size}")
        }

        // 2b) 查找会话句柄：切换稿件会关闭旧句柄并打开新句柄，切回后仍要一致
        val kSampleLines = TranscriptParser.sampleLinesKotlin()
        val kSampleHits = TranscriptSearch.findKotlin(kSampleLines, "the")
        val rSampleHits = RustCore.transcriptSearch(kSampleLines, "the")?.map { SearchHit(it.lineIndex, it.field, it.range) }
        check("search-session:sample", rSampleHits == kSampleHits, "kotlin=${kSampleHits.size} rust=${rSampleHits?.size}")
        val kBackHits = TranscriptSearch.findKotlin(kLines, "you")
        val rBackHits = RustCore.transcriptSearch(kLines, "you")?.map { SearchHit(it.lineIndex, it.field, it.range) }
        check("search-session:switch-back", rBackHits == kBackHits, "kotlin=${kBackHits.size} rust=${rBackHits?.size}")

        // 3) 学习卡片挑句
        val kPick = StudyCards.pickKotlin(kLines, 4)
        val rPick = RustCore.studyPick(kLines, 4)
        check("study", rPick == kPick, "kotlin=${kPick.map { it.index }} rust=${rPick?.map { it.index }}")

        // 4) 广告区间（mt-core::adscan 与 Kotlin 对齐版）
        val cues = kLines.map { AdCue(it.startSec.toFloat(), it.endSec.toFloat(), it.en) }
        val kAds = AdScan.analyzeKotlin(cues)
        val rAds = RustCore.adScanAnalyze(cues)
        check("adscan", rAds == kAds, "kotlin=${kAds.size} rust=${rAds?.size}")

        // 5) 示例稿 + 阅读排版尺寸
        check("sample", RustCore.transcriptSample() == TranscriptParser.sampleLinesKotlin())
        for ((font, lead) in listOf(20f to 1.45f, 24f to 1.65f, 12f to 1.0f, 28f to 1.3f)) {
            val km = ReaderStyle.metricsKotlin(font, lead)
            val rm = RustCore.readerMetrics(font, lead)
            check("metrics:$font/$lead", rm == km, "kotlin=$km rust=$rm")
        }

        // 6) 播放 / 统计规则（mt-mobile::rules）
        val loops = listOf(
            null to 0.0,
            PlaybackRules.RepeatLoop(1.5, 4.0, 3) to 3.0,
            PlaybackRules.RepeatLoop(1.5, 4.0, 3) to 3.95,
            PlaybackRules.RepeatLoop(-2.0, 4.0, 1) to 4.0,
        )
        for ((i, pair) in loops.withIndex()) {
            val (loop, elapsed) = pair
            val k = PlaybackRules.repeatTickKotlin(loop, elapsed)
            val r = RustCore.playbackRepeatTick(loop, elapsed)
            check("repeat:$i", r == k, "kotlin=$k rust=$r")
        }
        fun ep(id: String, audio: Boolean = true) = Episode(
            id = id, showId = "s", title = "Ep $id", dateLabel = "今天",
            durationSec = 600, audioUrl = if (audio) "https://example.com/$id.mp3" else null,
        )
        val eps = listOf(ep("a"), ep("b", audio = false), ep("c"))
        for ((i, args) in listOf(
            Triple("a", true, false),
            Triple("b", true, false),
            Triple("c", true, false),
            Triple("a", false, false),
            Triple("a", true, true),
            Triple("missing", true, false),
        ).withIndex()) {
            val (id, autoNext, sleep) = args
            val k = PlaybackRules.autoNextEpisodeKotlin(eps, id, autoNext, sleep)?.id
            val r = RustCore.playbackAutoNext(eps, id, autoNext, sleep)?.let { idx -> if (idx >= 0) eps.getOrNull(idx)?.id else null }
            check("autonext:$i", r == k, "kotlin=$k rust=$r")
        }
        for ((i, args) in listOf(
            longArrayOf(0, 3_600_000, 0, 1, 15_000),
            longArrayOf(0, 3_600_000, 0, 0, 15_000),
            longArrayOf(123_000, 3_600_000, 0, 1, 15_000),
            longArrayOf(3_595_000, 3_600_000, 0, 1, 15_000),
            longArrayOf(120_000, 3_600_000, 1, 1,15_000),
            longArrayOf(0, 20_000, 1, 1, 15_000),
            longArrayOf(0, 0, 0, 1, 15_000),
        ).withIndex()) {
            val (saved, dur, fromBegin, skip, intro) = args
            val k = PlaybackRules.startPositionMsKotlin(saved, dur, fromBegin != 0L, skip != 0L, intro)
            val r = RustCore.playbackStartPosition(saved, dur, fromBegin != 0L, skip != 0L, intro)
            check("start:$i", r == k, "kotlin=$k rust=$r")
        }
        fun show(id: String, name: String) = Show(
            id = id, slug = null, name = name, host = "H", freq = "W", cat = "T",
            c1 = 0xFF112233L, c2 = 0xFF445566L, mono = "XX", unread = 0,
        )
        fun epDur(id: String, showId: String, sec: Int) = Episode(
            id = id, showId = showId, title = "Ep $id", dateLabel = "2026-01-01",
            durationSec = sec, audioUrl = "https://example.com/$id.mp3",
        )
        val statsShows = listOf(show("a", "Alpha"), show("b", "Beta"), show("c", "Gamma"))
        val statsEps = mapOf(
            "a" to listOf(epDur("a1", "a", 100), epDur("a2", "a", 60)),
            "b" to listOf(epDur("b1", "b", 120)),
            "c" to listOf(epDur("c1", "c", 200)),
        )
        val statsProgress = mapOf("a1" to 90_000L, "a2" to 4_000L, "b1" to 120_000L, "c1" to 5_000L, "unknown" to 99_000L)
        val kStats = StatsRules.summarizeKotlin(statsShows, statsEps, statsProgress)
        val rStats = RustCore.statsSummarize(statsShows, statsEps, statsProgress)
        check("stats", rStats == kStats, "kotlin=$kStats rust=$rStats")
        for (ms in listOf(0L, 40_000L, 59 * 60_000L, 60 * 60_000L, 125 * 60_000L, -5L)) {
            val k = StatsRules.formatListenedKotlin(ms)
            val r = RustCore.statsFormatListened(ms)
            check("listened:$ms", r == k, "kotlin=$k rust=$r")
        }

        // 7b) 本集问答检索（mt-mobile::ask）
        val askCues = listOf(
            AskCue(0.0, 3.0, "Welcome to the show about coffee.", "欢迎收听这档聊咖啡的节目。"),
            AskCue(10.0, 14.0, "Coffee is best in the morning.", "早上喝咖啡最好。"),
            AskCue(20.0, 25.0, "The guest talks about AI and coffee.", ""),
            AskCue(30.0, 34.0, "Nothing relevant here.", ""),
        )
        for (q in listOf("coffee", "Coffee morning", "这集里提到的播客主是谁", "AI", "")) {
            val k = EpisodeAsk.queryTermsKotlin(q)
            val r = RustCore.askQueryTerms(q)
            check("ask:terms:$q", r == k, "kotlin=$k rust=$r")
            val kS = EpisodeAsk.searchKotlin(askCues, q)
            val rS = RustCore.askSearch(askCues, q)
            check("ask:search:$q", rS == kS, "kotlin=${kS.size} rust=${rS?.size}")
            val kP = EpisodeAsk.pickContextKotlin(askCues, q, 2)
            val rP = RustCore.askPickContext(askCues, q, 2)
            check("ask:pick:$q", rP == kP, "kotlin=$kP rust=$rP")
            val kH = EpisodeAsk.highlightRangesKotlin("Coffee and COFFEE 咖啡", q)
            val rH = RustCore.askHighlight("Coffee and COFFEE 咖啡", q)
            check("ask:hi:$q", rH == kH, "kotlin=$kH rust=$rH")
        }
        val kHits = EpisodeAsk.searchKotlin(askCues, "coffee")
        val kPrompt = EpisodeAsk.buildPromptKotlin("咖啡在哪句？", kHits)
        val rPrompt = RustCore.askBuildPrompt("咖啡在哪句？", kHits)
        check("ask:prompt", rPrompt == kPrompt, "kotlin=${kPrompt.length} rust=${rPrompt?.length}")
        for (sec in listOf(0.0, 75.9, 3725.0, -3.0, 59.999)) {
            val k = EpisodeAsk.clockLabelKotlin(sec)
            val r = RustCore.askClockLabel(sec)
            check("ask:clock:$sec", r == k, "kotlin=$k rust=$r")
        }
        for (tc in listOf("1:15", "1:02:05", "bad", "1:2:3:4", " 2 : 05 ")) {
            val k = EpisodeAsk.parseClockKotlin(tc)
            val r = RustCore.askParseClock(tc)?.let { if (it.isPresent) it.asDouble else null }
            check("ask:parse:$tc", r == k, "kotlin=$k rust=$r")
        }
        val answer = "答案是 [1:15]，另见 [0:05] 结束"
        val kParts = EpisodeAsk.splitCitationsKotlin(answer)
        val rParts = RustCore.askSplitCitations(answer)
        check("ask:citations", rParts == kParts, "kotlin=$kParts rust=$rParts")

        // 7) OPML（mt-mobile::opml）
        val opmlXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <head><title>My Subscriptions</title></head>
              <body>
                <outline text="Daily">
                  <outline text="The Daily" title="The Daily" type="rss"
                           xmlUrl="https://feeds.simplecast.com/Sl5CSM3S" htmlUrl="https://www.nytimes.com/column/the-daily" />
                  <outline text="No Feed Url" />
                </outline>
                <outline text="SmartLess" type="rss" xmlUrl="https://feeds.simplecast.com/wM3W8H6d" />
                <outline text="A &amp; B" type="rss" xmlUrl="https://feeds.simplecast.com/wM3W8H6d" />
              </body>
            </opml>
        """.trimIndent()
        val kFeeds = OpmlCodec.parseKotlin(opmlXml)
        val rFeeds = RustCore.opmlParse(opmlXml)
        check("opml:parse", rFeeds == kFeeds, "kotlin=$kFeeds rust=$rFeeds")
        val feedsToBuild = listOf(
            OpmlFeed("A & B <Show>", "https://example.com/feed?a=1&b=2", "https://example.com/\"home\""),
            OpmlFeed("第二档节目", "https://example.com/feed2.xml"),
        )
        val kXml = OpmlCodec.buildKotlin("我的订阅 & 备份", feedsToBuild)
        val rXml = RustCore.opmlBuild("我的订阅 & 备份", feedsToBuild)
        check("opml:build", rXml == kXml, "kotlin=${kXml.length} rust=${rXml?.length}")
        check("opml:roundtrip", RustCore.opmlParse(kXml) == kFeeds.let { OpmlCodec.parseKotlin(kXml) })

        val summary = "PARITY ${if (ok) "PASS" else "FAIL"} ${passed.size} checks: ${passed.joinToString(",")}"
        if (ok) Log.i(TAG, summary) else Log.w(TAG, summary)
        return ok
    }
}
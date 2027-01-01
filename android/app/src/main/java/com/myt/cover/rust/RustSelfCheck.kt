package com.myt.cover.rust

import android.content.Context
import android.util.Log
import com.myt.cover.data.OpmlCodec
import com.myt.cover.data.OpmlFeed
import com.myt.cover.data.PodcastRss
import com.myt.cover.data.SafeNames
import com.myt.cover.data.SyncCodec
import com.myt.cover.data.SyncPrefs
import com.myt.cover.data.SyncSnapshot
import com.myt.cover.data.SyncTheme
import com.myt.cover.data.TranscriptParser
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.playback.PlaybackRules
import com.myt.cover.playback.StatsRules
import com.myt.cover.model.TranscriptLine
import com.myt.cover.model.WordTime
import com.myt.cover.reader.AdCue
import com.myt.cover.reader.AdEdit
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.AskCue
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.reader.Excerpt
import com.myt.cover.reader.Excerpts
import com.myt.cover.reader.Intensive
import com.myt.cover.reader.NoteItem
import com.myt.cover.reader.ReaderStyle
import com.myt.cover.reader.SearchHit
import com.myt.cover.reader.StudyCards
import com.myt.cover.reader.TranscriptSearch
import com.myt.cover.theme.schema.ThemeMode
import com.myt.cover.theme.schema.ThemeSchemaKotlin
import org.json.JSONArray
import org.json.JSONObject
import java.time.ZoneId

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
        // JSON 语义相等：对象忽略键顺序、数字按数值比较（org.json 把 5.0 写成 5，serde_json 写成 5.0）。
        fun sameJson(a: Any?, b: Any?): Boolean = when {
            a is JSONObject && b is JSONObject ->
                a.length() == b.length() && a.keys().asSequence().all { k -> b.has(k) && sameJson(a.opt(k), b.opt(k)) }
            a is JSONArray && b is JSONArray ->
                a.length() == b.length() && (0 until a.length()).all { i -> sameJson(a.opt(i), b.opt(i)) }
            a is Number && b is Number -> a.toDouble() == b.toDouble()
            else -> a == b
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

        // 7a) 摘录本（mt-mobile::excerpt）
        val exLines = listOf(
            TranscriptLine(0, 0.0, 4.0, "First sentence.", "", emptyList()),
            TranscriptLine(1, 5.0, 9.0, "Second sentence.", "", emptyList()),
            TranscriptLine(2, 10.0, 14.0, "Third sentence.", "", listOf(WordTime("Third", 10.0, 12.5))),
        )
        val hintCases = listOf<Int?>(null, 1, 9, -1)
        for (t in listOf(-0.04, -1.0, 4.94, 6.0, 12.0, 99.0)) {
            for (h in hintCases) {
                val k = Excerpts.cueIndexAtKotlin(exLines, t, h)
                val r = RustCore.excerptsCueIndex(exLines, t, h)?.let { if (it.isPresent) it.asInt else null }
                check("excerpt:cueAt:$t/$h", r == k, "kotlin=$k rust=$r")
            }
        }
        for (idx in listOf(-1, 0, 1, 2, 3)) {
            val kw = Excerpts.windowKotlin(exLines, idx)
            val rw = RustCore.excerptsWindow(exLines, idx)
            check("excerpt:window:$idx", rw == kw, "kotlin=$kw rust=$rw")
            val ke = Excerpts.cueEndKotlin(exLines, idx)
            val re = RustCore.excerptsCueEnd(exLines, idx)
            check("excerpt:cueEnd:$idx", re == ke, "kotlin=$ke rust=$re")
        }
        val ex1 = Excerpt("dst-1-0001", "ep1", "Title", "Show", 5.0, 9.0, "hello", 1_700_000_000_000L, "")
        val ex2 = Excerpt("dst-2-00ff", "ep2", "", "", 0.0, 1.5, "second", 42L, "clip.mp3")
        val kAppend = Excerpts.appendKotlin(listOf(ex2), ex1, 3)
        val rAppend = RustCore.excerptsAppend(listOf(ex2), ex1, 3)
        check("excerpt:append", rAppend == kAppend, "kotlin=$kAppend rust=$rAppend")
        val kId = Excerpts.newIdKotlin(1_700_000_000_000L, 0xABCDL)
        val rId = RustCore.excerptsNewId(1_700_000_000_000L, 0xABCDL)
        check("excerpt:newId", rId == kId, "kotlin=$kId rust=$rId")
        val exItems = listOf(ex1, ex2)
        val kEnc = JSONArray(Excerpts.encodeKotlin(exItems))
        val rEnc = JSONArray(RustCore.excerptsEncode(exItems))
        check("excerpt:encode", sameJson(rEnc, kEnc), "kotlin=$kEnc rust=$rEnc")
        val kExp = JSONObject(Excerpts.exportJsonKotlin(exItems, 123456L))
        val rExp = JSONObject(RustCore.excerptsExport(exItems, 123456L))
        check("excerpt:export", sameJson(rExp, kExp), "kotlin=$kExp rust=$rExp")
        for (raw in listOf(
            "",
            "not json",
            Excerpts.encodeKotlin(exItems),
            """[{"id":"a","ep":"ep","show":"Sh","text":"ok"},{"id":"b","episodeId":"ep"},{"id":"","episodeId":"ep","text":"x"}]""",
        )) {
            val k = Excerpts.decodeKotlin(raw)
            val r = RustCore.excerptsDecode(raw)
            check("excerpt:decode:${raw.take(12)}", r == k, "kotlin=${k.size} rust=${r?.size}")
        }

        // 7a2) 精听四步（mt-mobile::intensive）
        check("intensive:names", RustCore.intensiveNames() == listOf("盲听", "看稿", "跟读", "复述"), "rust=${RustCore.intensiveNames()}")
        check("intensive:hints", RustCore.intensiveHints()?.size == 4, "rust=${RustCore.intensiveHints()}")
        for (steps in listOf(
            listOf(false, false, false, false),
            listOf(true, false, false, false),
            listOf(true, false, true, false),
            listOf(true, true, true, true),
        )) {
            val kNext = Intensive.nextStepKotlin(steps)
            val rNext = RustCore.intensiveNextStep(steps)?.let { if (it < 0) null else it }
            check("intensive:next:${steps.joinToString("") { if (it) "1" else "0" }}", rNext == kNext, "kotlin=$kNext rust=$rNext")
            check("intensive:done:${steps.count { it }}", RustCore.intensiveDoneCount(steps) == Intensive.doneCountKotlin(steps), "kotlin=${Intensive.doneCountKotlin(steps)} rust=${RustCore.intensiveDoneCount(steps)}")
            val kHint = Intensive.hintKotlin(steps)
            val rHint = RustCore.intensiveHint(steps)
            check("intensive:hint:${steps.indexOf(true)}", rHint == kHint, "kotlin=$kHint rust=$rHint")
            for (idx in listOf(-1, 0, 1, 2, 3, 4)) {
                val kMark = Intensive.markStepKotlin(steps, idx)
                val rMark = RustCore.intensiveMarkStep(steps, idx)
                check("intensive:mark:${steps.count { it }}/$idx", rMark == kMark, "kotlin=$kMark rust=$rMark")
            }
        }
        val prog = linkedMapOf(
            "ep1" to listOf(true, false, true, false),
            "none" to listOf(false, false, false, false),
            "ep2" to listOf(false, true, false, false),
        )
        val kProg = Intensive.encodeProgressKotlin(prog)
        val rProg = RustCore.intensiveEncodeProgress(prog)
        check("intensive:encProg", rProg == kProg, "kotlin=$kProg rust=$rProg")
        for (raw in listOf("", "bad", kProg)) {
            val k = Intensive.decodeProgressKotlin(raw)
            val r = RustCore.intensiveDecodeProgress(raw)
            check("intensive:decProg:${raw.take(8)}", r == k, "kotlin=$k rust=$r")
        }
        val notes = listOf(
            NoteItem("ep1", "精听复述", "一句话复述", 100L),
            NoteItem("ep2", "精听复述", "另一句", 200L),
        )
        val kNotes = Intensive.encodeNotesKotlin(notes)
        val rNotes = RustCore.intensiveEncodeNotes(notes)
        check("intensive:encNotes", rNotes == kNotes, "kotlin=$kNotes rust=$rNotes")
        for (raw in listOf(
            "",
            "bad",
            kNotes,
            """[{"episodeId":"ep","body":" ok "},{"episodeId":"ep","body":""},{"title":"t","episodeId":"e2","body":"b","at":7}]""",
        )) {
            val k = Intensive.decodeNotesKotlin(raw)
            val r = RustCore.intensiveDecodeNotes(raw)
            check("intensive:decNotes:${raw.take(8)}", r == k, "kotlin=$k rust=$r")
        }

        // 7a3) 广告手动修正 + 跨设备同步快照（mt-mobile::adscan edits / mt-mobile::sync）
        val edits = linkedMapOf(
            "ep1" to AdEdit(
                added = listOf(
                    AdRange(100f, 120f, "手动标记", strong = true, tag = "ad"),
                    AdRange(200f, 220.5f, "自我推广", strong = false, ai = true, tag = "promo"),
                ),
                hidden = listOf(10f to 20f, 30.5f to 40f),
            ),
            "empty" to AdEdit(),
            "ep2" to AdEdit(added = emptyList(), hidden = listOf(5f to 6f)),
        )
        val kEdStr = AdScan.encodeEditsKotlin(edits)
        val rEdStr = RustCore.adScanEncodeEdits(edits)
        check("adEdits:encode", rEdStr != null && sameJson(JSONObject(rEdStr), JSONObject(kEdStr)), "kotlin=$kEdStr rust=$rEdStr")
        val badEdJson = """{"ep":{"added":[{"start":1,"end":2},{"start":5,"end":5},{"start":"x","end":3},{"start":7,"end":9,"why":"","strong":false,"ai":true,"tag":"promo"}],"hidden":[[1,2],[3,"y"],[4,5]]},"skip":3,"none":{"added":[],"hidden":[]}}"""
        for (raw in listOf("", "bad", kEdStr ?: "", rEdStr ?: "", badEdJson)) {
            val k = AdScan.decodeEditsKotlin(raw)
            val r = RustCore.adScanDecodeEdits(raw)
            check("adEdits:decode:${raw.take(10)}", r == k, "kotlin=$k rust=$r")
        }

        val syncPrefs = SyncPrefs(
            speed = 1.45f,
            bilingual = false,
            autoNext = false,
            skipIntro = false,
            gapless = true,
            seekBackSec = 30,
            seekForwardSec = 45,
            readerFontSp = 24f,
            readerLead = 1.65f,
            readerParaDp = 33f,
            autoScroll = false,
            wallCols = 6,
            wallpaper = "noir",
            tintStrength = 1.25f,
            skipAds = true,
            skipLevel = "all",
            excerpts = listOf(ex1, ex2),
            adEdits = edits.filterKeys { it != "empty" },
            intensiveProgress = linkedMapOf("ep1" to listOf(true, false, true, false), "ep2" to listOf(false, true, false, false)),
            intensiveCollapsed = false,
            notes = notes,
            expressiveTheme = "expressive",
            expressiveAppearance = "Light",
            expressivePlayerStyle = "Circle",
            expressiveTrLang = "Zh",
            expressiveMotion = false,
            expressiveDynamicColor = false,
        )
        val syncSnap = SyncSnapshot(
            version = 1,
            exportedAt = 1_700_000_000_000L,
            progress = linkedMapOf("ep1" to 123_000L, "ep2" to 456_000L, "zero" to 0L),
            subscriptions = linkedSetOf("smartless", "office"),
            favorites = linkedSetOf("smartless:abc"),
            prefs = syncPrefs,
            themes = listOf(SyncTheme("paper", """{"schema":1,"id":"paper","name":"Paper"}""")),
            activeThemeId = "paper",
            playerStyleId = "paper",
            lyricStyleId = "lyric-pack",
        )
        val kSyncStr = SyncCodec.encodeKotlin(syncSnap)
        val rSyncStr = RustCore.syncEncode(syncSnap)
        check("sync:encode", rSyncStr != null && sameJson(JSONObject(rSyncStr), JSONObject(kSyncStr)), "kotlin=${kSyncStr.take(120)} rust=${rSyncStr?.take(120)}")
        for (raw in listOf(
            kSyncStr,
            rSyncStr ?: "",
            """{"app":"MyTranscript-Android","version":1}""",
            """{"app":"MyTranscript-Android","version":1,"prefs":{"speed":1.5}}""",
            """{"app":"MyTranscript-Android","version":1,"prefs":{"skipLevel":"bogus","excerpts":"oops","adEdits":{},"intensiveProgress":{},"notes":[],"readerParaDp":99}}""",
            """{"app":"MyTranscript-Android","version":1,"prefs":{"readerParaDp":2}}""",
            """{"app":"MyTranscript-Android","version":1,"prefs":{"readerParaDp":"oops"}}""",
            """{"app":"MyTranscript-Android","version":1,"prefs":{"expressiveTheme":"bogus","expressiveAppearance":"Neon","expressivePlayerStyle":"3D","expressiveTrLang":"Fr","expressiveMotion":"maybe","expressiveDynamicColor":0}}""",
        )) {
            val k = SyncCodec.decodeKotlin(raw)
            val r = RustCore.syncDecode(raw)
            check("sync:decode:${raw.take(14)}", r == k, "kotlin=${k.prefs.speed}/${k.progress} rust=${r?.prefs?.speed}/${r?.progress}")
        }
        val localSnap = SyncSnapshot(
            progress = linkedMapOf("a" to 100L, "b" to 500L),
            subscriptions = linkedSetOf("s1"),
            favorites = linkedSetOf("f1"),
            prefs = SyncPrefs(speed = 1f, wallpaper = "tint"),
            themes = listOf(SyncTheme("local", "{}"), SyncTheme("paper", "old")),
            activeThemeId = "local",
            playerStyleId = "local-player",
            lyricStyleId = "local-lyric",
        )
        val incomingSnap = SyncSnapshot(
            version = 2,
            exportedAt = 999L,
            progress = linkedMapOf("a" to 300L, "b" to 200L, "c" to 50L),
            subscriptions = linkedSetOf("s2"),
            favorites = linkedSetOf("f2"),
            prefs = SyncPrefs(speed = 2f, wallpaper = "dusk", wallCols = 3, expressiveTheme = "expressive"),
            themes = listOf(SyncTheme("paper", "new")),
            playerStyleId = "incoming-player",
        )
        val kMerge = SyncCodec.mergeKotlin(localSnap, incomingSnap)
        val rMerge = RustCore.syncMerge(localSnap, incomingSnap)
        check("sync:merge", rMerge == kMerge, "kotlin=$kMerge rust=$rMerge")
        check("sync:decode-foreign", RustCore.syncDecode("""{"app":"OtherApp","version":1}""") == null)

        // 7a4) 播客 RSS（mt-mobile::podcast）
        val pXml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd" xmlns:podcast="https://podcastindex.org/namespace/1.0" xmlns:psc="http://podlove.org/simple-chapters">
              <channel>
                <title>Test &amp; Show</title>
                <link>https://example.com/</link>
                <description><![CDATA[<p>A show about <b>tests</b>.</p>]]></description>
                <itunes:image href="https://example.com/cover.jpg" />
                <item>
                  <title>Episode One &amp; More</title>
                  <guid isPermaLink="false">42492acb-9cf3-4f53-ae8d-b52337b60148</guid>
                  <pubDate>Fri, 02 Jan 2026 10:30:00 GMT</pubDate>
                  <itunes:duration>01:02:03</itunes:duration>
                  <description><![CDATA[Hello<br/>world &amp; friends]]></description>
                  <enclosure url="https://cdn.example.com/ep1.mp3?token=1" type="audio/mpeg" length="12345" />
                  <podcast:transcript url="https://example.com/ep1.vtt" type="text/vtt" />
                  <podcast:transcript url="https://example.com/ep1.json" type="application/json" />
                  <podcast:chapters url="https://example.com/ep1/chapters.json" type="application/json+chapters" />
                  <psc:chapter start="00:00:00" title="Intro" />
                  <psc:chapter start="00:12:30" title="Deep Dive" />
                  <podcast:person role="host" group="cast" name="Alice" />
                  <podcast:person role="guest" group="cast">Bob &amp; Co</podcast:person>
                  <podcast:person role="guest" name="" />
                  <podcast:alternateEnclosure type="video/mp4" title="HD Video" length="10485760">
                    <podcast:source uri="https://cdn.example.com/v.mp4" />
                  </podcast:alternateEnclosure>
                  <podcast:alternateEnclosure type="audio/mpeg" length="2048">
                    <podcast:source uri="https://cdn.example.com/low.mp3" />
                  </podcast:alternateEnclosure>
                  <podcast:alternateEnclosure type="audio/mpeg"><podcast:source uri="" /></podcast:alternateEnclosure>
                  <podcast:alternateEnclosure type="audio/mpeg" title="No Source" />
                </item>
                <item>
                  <title>Episode Two</title>
                  <guid>ep-2</guid>
                  <pubDate>2026-01-02T10:30:00Z</pubDate>
                  <enclosure url="https://cdn.example.com/ep2_hd.mp4" type="video/mp4" length="99999" />
                  <itunes:duration>42:10</itunes:duration>
                </item>
                <item><title>No Enclosure</title><guid>ep-3</guid></item>
              </channel>
            </rss>
        """.trimIndent()
        val kFeed = PodcastRss.parseFeedKotlin(pXml, 300)
        val rFeed = RustCore.podcastParseFeed(pXml, 300)
        check("podcast:feed", rFeed == kFeed, "kotlin=${kFeed.items.size} rust=${rFeed?.items?.size}")
        check("podcast:feed-max1", RustCore.podcastParseFeed(pXml, 1) == PodcastRss.parseFeedKotlin(pXml, 1))
        val kFeed0 = PodcastRss.parseFeedKotlin(pXml, 0)
        check("podcast:feed-max0", RustCore.podcastParseFeed(pXml, 0) == kFeed0)
        val chRaw = """{"version":"1.2.0","chapters":[{"startTime":90.5,"title":"Second"},{"startTime":"00:00:10","title":"First"},{"startTime":"00:05:00","title":"Third"},{"startTime":90.5,"title":"Second"},{"title":"Missing Start"},{"start":"1:00","name":"B"}]}"""
        for (raw in listOf(
            "",
            "not json",
            chRaw,
            """[{"start": 5, "name": "A"}, {"start": "1:00", "title": "B"}]""",
            """{"chapters":[{"startTime":-5,"title":"neg"},{"time":"00:00:07","title":"<b>Seven</b>"}]}""",
        )) {
            val k = PodcastRss.parseChaptersJsonKotlin(raw)
            val r = RustCore.podcastParseChaptersJson(raw)
            check("podcast:chapters:${raw.take(10)}", r == k, "kotlin=$k rust=$r")
        }
        val inline = """<psc:chapter start="00:02:00" title="Later" /><psc:chapter start="00:00:05" title="Start" /><psc:chapter start="00:02:00" title="Later" /><podcast:chapter startTime="00:03:00" title="Third (x)" />"""
        check("podcast:inline", RustCore.podcastParseInlineChapters(inline) == PodcastRss.parseInlineChaptersKotlin(inline), "rust=${RustCore.podcastParseInlineChapters(inline)}")
        check("podcast:inline-none", RustCore.podcastParseInlineChapters("<description>no chapters</description>") == PodcastRss.parseInlineChaptersKotlin("<description>no chapters</description>"))
        for (b in listOf("<item><title>x</title></item>", pXml)) {
            check("podcast:persons:${b.take(8)}", RustCore.podcastParsePersons(b) == PodcastRss.parsePersonsKotlin(b))
            check("podcast:alternates:${b.take(8)}", RustCore.podcastParseAlternates(b) == PodcastRss.parseAlternatesKotlin(b))
        }
        for (tc in listOf("01:02:03", "1:30.5", "75", "abc", "", " 2 : 05 ", "1:2:3:4", "NaN")) {
            val k = PodcastRss.parseTimecodeKotlin(tc)
            val r = RustCore.podcastParseTimecode(tc)?.let { if (it.isPresent) it.asDouble else null }
            check("podcast:timecode:$tc", r == k, "kotlin=$k rust=$r")
        }
        for (dur in listOf("01:00:00", "3:05", "480", "", "about 12 min", "1:02:03:04", "  90 ")) {
            val k = PodcastRss.parseDurationSecondsKotlin(dur)
            val r = RustCore.podcastParseDurationSeconds(dur)
            check("podcast:duration:$dur", r == k, "kotlin=$k rust=$r")
        }
        for (d in listOf(
            "Fri, 02 Jan 2026 10:30:00 GMT",
            "Fri, 02 Jan 2026 02:30:00 PST",
            "Fri, 2 Jan 2026 10:30:00 +0800",
            "2026-01-02T10:30:00Z",
            "2026-01-02T10:30:00.123Z",
            "not a date",
            "",
            "Fri, 02 Jan 2026 10:30:00 CST",
            "Mon, 02 Jan 2026 10:30:00 GMT",
            "Fri, 02 Jan 2026 10:30:00 Z",
            "fri, 02 jan 2026 10:30:00 GMT",
            "Fri, 02 Jan 2026 24:00:00 GMT",
            "Fri, 02 Jan 2026 10:30:60 GMT",
            "Fri, 02 Jan 2026 10:30:00 +1900",
            "Fri, 02 Jan 2026 10:30:00 -0000",
            "Fri, 31 Feb 2026 10:30:00 GMT",
        )) {
            val k = PodcastRss.parseDateMillisKotlin(d)
            val r = RustCore.podcastParseDateMillis(d)?.let { if (it.isPresent) it.asLong else null }
            check("podcast:date:${d.take(12)}", r == k, "kotlin=$k rust=$r")
        }
        val zone = ZoneId.of("Asia/Shanghai")
        val nowMs = 1_767_340_800_000L
        for (epoch in listOf(
            nowMs - 10 * 60_000L,
            nowMs - 3 * 3_600_000L,
            nowMs - 30 * 3_600_000L,
            nowMs - 3 * 86_400_000L,
            nowMs - 15 * 86_400_000L,
            nowMs - 40 * 86_400_000L,
            nowMs + 86_400_000L,
            0L,
        )) {
            val k = PodcastRss.relativeDateLabelKotlin(epoch, nowMs, zone)
            val r = PodcastRss.relativeDateLabel(epoch, nowMs, zone)
            check("podcast:rel:$epoch", r == k, "kotlin=$k rust=$r")
        }
        for (len in listOf(10, 12, 20, 2, 64)) {
            val k = PodcastRss.stableHashKotlin("https://example.com/feed.xml?a=1", len)
            val r = RustCore.podcastStableHash("https://example.com/feed.xml?a=1", len)
            check("podcast:hash:$len", r == k, "kotlin=$k rust=$r")
        }
        for (u in listOf(
            "https://www.example.com:8443/feed.xml",
            "http://example.com/rss",
            "https://user@sub.example.com/a?b#c",
            "not a url",
            "example.com/feed.xml",
            "",
            "https://[::1]:8080/x",
        )) {
            val k = PodcastRss.hostOfKotlin(u)
            val r = RustCore.podcastHostOf(u)
            check("podcast:host:${u.take(16)}", r == k, "kotlin=$k rust=$r")
        }
        for (h in listOf(
            "",
            "  ",
            "Hello<br/>world &amp; friends",
            "<p>One.</p><p>Two!</p>Three",
            "<ul><li>a</li><li>b</li></ul>",
            "A &#x1F600; &#65; &amp;lt; &hellip; &mdash; &copy; &unknown;",
            "one.Two!Three?Four",
            "trailing space   ",
            "&#xZZ; &#; &#999999999;",
        )) {
            val ks = PodcastRss.stripHtmlKotlin(h)
            val rs = RustCore.podcastStripHtml(h)
            check("podcast:strip:${h.take(8)}", rs == ks, "kotlin=$ks rust=$rs")
            val ke = PodcastRss.decodeEntitiesKotlin(h)
            val re = RustCore.podcastDecodeEntities(h)
            check("podcast:entities:${h.take(8)}", re == ke, "kotlin=$ke rust=$re")
        }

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

        // 8) 本机缓存文件名 stem（mt-mobile::safe_names / mt-core::hash::safe_id）
        for ((idx, id) in listOf(
            "guid-123_abc",
            "",
            "a",
            "https://cdn.example/ep?id=1",
            "https://cdn.example/ep?id=2",
            "中文 id/含空格",
            "x".repeat(100),
        ).withIndex()) {
            val kStem = SafeNames.stemKotlin(id)
            val rStem = RustCore.safeNameStem(id)
            check("safeName[$idx]", rStem == kStem, "id=$id kotlin=$kStem rust=$rStem")
        }

        // 9) 主题 schema（mt-mobile::theme）
        val rSchema = RustCore.themeSchema()?.let { runCatching { JSONObject(it) }.getOrNull() }
        check(
            "theme:schema",
            sameJson(rSchema, ThemeSchemaKotlin.schema()),
            "rust=${rSchema?.length()} kotlin=${ThemeSchemaKotlin.schema().length()}",
        )
        val themeSamples = listOf(
            """
                { "schema": 1, "id": "morning-paper", "name": "晨间纸张",
                  "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" } }
            """.trimIndent(),
            """
                { "schema": 1, "id": "night-study", "name": "夜读", "author": "me",
                  "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
                  "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a", "panel2": "#24201b", "soft": "#b9b1a2", "dim": "#8a8376", "line": "#3a342c" },
                  "style": { "radius": 10, "card_radius": 16, "border_width": 1, "shadow": 0.8, "blur": 4, "serif": true, "font_ui": "Inter", "font_title": "Georgia", "font_mono": "Consolas",
                             "card_background": { "asset": "card-nine", "slice": 24, "tile": true, "opacity": 0.9 } },
                  "layout": { "shell": "top", "home": "editorial", "library": "list", "player": "stage", "transcript": "paper", "settings": "cards",
                              "home_modules": ["hero", "latest"], "library_modules": ["search", "shows"] },
                  "assets": [ { "id": "paper-bg", "kind": "image", "path": "backgrounds/paper.jpg" },
                              { "id": "card-nine", "kind": "image", "path": "cards/nine.png" },
                              { "id": "body-font", "kind": "font", "path": "fonts/body.ttf" } ],
                  "background": { "light": { "asset": "paper-bg", "fit": "contain", "opacity": 0.6, "dim": 0.1 },
                                  "dark": { "asset": "paper-bg", "fit": "cover", "opacity": 0.8, "blur": 4, "dim": 0.2 } },
                  "effects": { "background": "glow", "intensity": 0.4, "cover_glow": true },
                  "recipes": { "card": { "surface": "panel", "border": "panel2", "radius": 14, "padding": 12, "font": "body" },
                               "button": { "surface": "accent", "text": "panel", "radius": 12 } } }
            """.trimIndent(),
            """
                { "schema": 2, "id": "cover-player", "name": "封面播放器",
                  "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
                  "assets": [ { "id": "player-bg", "kind": "image", "path": "backgrounds/paper.jpg" },
                              { "id": "lyric-font", "kind": "font", "path": "fonts/body.ttf" } ],
                  "player_style": { "archetype": "vinyl", "cover": "disc", "controls": ["prev", "play", "next", "like"],
                                    "progress": "waveform", "palette": "cover", "background": "asset", "background_asset": "player-bg" },
                  "lyric_style": { "layout": "focus", "align": "center", "font_asset": "lyric-font",
                                   "highlight": "word_sweep", "effect": "snow", "effect_intensity": 0.6,
                                   "sizes": { "current": 1.2, "other": 0.95 } } }
            """.trimIndent(),
            """
                { "schema": 1, "id": "bad-color", "name": "坏颜色",
                  "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "1c1a16", "accent": "#7a4b12" } }
            """.trimIndent(),
        )
        for ((idx, json) in themeSamples.withIndex()) {
            val rc = RustCore.themeCheck(json)
            val kc = ThemeSchemaKotlin.check(json)
            check(
                "theme:check[$idx]:meta",
                rc != null && rc.ok == kc.ok && rc.id == kc.id && rc.name == kc.name,
                "rust=${rc?.ok}/${rc?.id} kotlin=${kc.ok}/${kc.id}",
            )
            check(
                "theme:check[$idx]:issues",
                rc != null && rc.issues.size == kc.issues.size &&
                    rc.issues.zip(kc.issues).all { (a, b) ->
                        a.severity == b.severity && a.field == b.field && a.message == b.message
                    },
                "rust=${rc?.issues} kotlin=${kc.issues}",
            )
            for (mode in listOf(ThemeMode.Light, ThemeMode.Dark)) {
                val rr = RustCore.themeResolve(json, mode.key)?.let { runCatching { JSONObject(it) }.getOrNull() }
                val kr = ThemeSchemaKotlin.resolve(json, mode)
                check(
                    "theme:resolve[$idx][${mode.key}]",
                    rr != null && kr != null && sameJson(rr, kr),
                    "rust=${rr?.length()} kotlin=${kr?.length()}",
                )
            }
        }

        val summary = "PARITY ${if (ok) "PASS" else "FAIL"} ${passed.size} checks: ${passed.joinToString(",")}"
        if (ok) Log.i(TAG, summary) else Log.w(TAG, summary)
        return ok
    }
}
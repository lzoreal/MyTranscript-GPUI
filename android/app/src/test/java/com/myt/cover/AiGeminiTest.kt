package com.myt.cover

import com.myt.cover.data.AiChapterCodec
import com.myt.cover.data.AiKeyRules
import com.myt.cover.data.GeminiClient
import com.myt.cover.data.GeminiException
import com.myt.cover.data.GeminiPrompts
import com.myt.cover.data.GeminiProtocol
import com.myt.cover.data.GeminiRetry
import com.myt.cover.model.Chapter
import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.EpisodeAsk
import com.myt.cover.reader.TAG_AD
import com.myt.cover.reader.TAG_FILLER
import com.myt.cover.reader.TAG_PROMO
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AiGeminiTest {

    private fun line(index: Int, start: Double, end: Double, en: String, zh: String = "") = TranscriptLine(
        index = index,
        startSec = start,
        endSec = end,
        en = en,
        zh = zh,
        words = emptyList(),
    )

    @Test
    fun keyNormalizeAndMaskNeverRevealFullKey() {
        val key = "AIzaSyTestKey1234567890abcd"
        assertEquals(key, AiKeyRules.normalize("  $key  "))
        assertNull(AiKeyRules.normalize(""))
        assertNull(AiKeyRules.normalize("short"))
        assertNull(AiKeyRules.normalize("AIzaSyTestKey 1234567890"))
        assertNull(AiKeyRules.normalize("AIzaSyTestKey1234567890\u0001"))
        assertEquals("未配置", AiKeyRules.mask(null))
        val masked = AiKeyRules.mask(key)
        assertEquals("已配置 · …abcd", masked)
        assertFalse(masked.contains("AIzaSy"))
        assertEquals("已配置", AiKeyRules.mask("1234567"))
        assertEquals("已配置 · …5678", AiKeyRules.mask("12345678"))
    }

    @Test
    fun modelNormalizationAndEndpoint() {
        assertEquals("gemini-2.5-flash", GeminiProtocol.normalizeModel(null))
        assertEquals("gemini-2.5-flash", GeminiProtocol.normalizeModel(""))
        assertEquals("gemini-2.5-flash", GeminiProtocol.normalizeModel("../evil"))
        assertEquals("gemini-2.5-flash", GeminiProtocol.normalizeModel("gemini 2.5"))
        assertEquals("gemini-2.5-pro", GeminiProtocol.normalizeModel(" gemini-2.5-pro "))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            GeminiProtocol.endpoint("gemini-2.5-flash"),
        )
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent",
            GeminiProtocol.endpoint("../evil"),
        )
    }

    @Test
    fun requestBodyContainsPromptSystemAndJsonMode() {
        val plain = JSONObject(GeminiProtocol.buildRequest("hello"))
        val contents = plain.getJSONArray("contents")
        assertEquals(1, contents.length())
        assertEquals("user", contents.getJSONObject(0).getString("role"))
        assertEquals(
            "hello",
            contents.getJSONObject(0).getJSONArray("parts").getJSONObject(0).getString("text"),
        )
        assertFalse(plain.has("systemInstruction"))
        assertFalse(plain.getJSONObject("generationConfig").has("responseMimeType"))
        assertEquals(0.2, plain.getJSONObject("generationConfig").getDouble("temperature"), 0.0001)

        val withSystem = JSONObject(
            GeminiProtocol.buildRequest("question", systemInstruction = "only json", jsonMode = true)
        )
        assertEquals(
            "only json",
            withSystem.getJSONObject("systemInstruction").getJSONArray("parts").getJSONObject(0).getString("text"),
        )
        assertEquals(
            "application/json",
            withSystem.getJSONObject("generationConfig").getString("responseMimeType"),
        )
    }

    @Test
    fun extractTextJoinsPartsAndSkipsThought() {
        val body = """
            {"candidates":[{"content":{"role":"model","parts":[
              {"text":"先想想","thought":true},
              {"text":"第一段"},
              {"text":"第二段"}
            ]},"finishReason":"STOP"}]}
        """.trimIndent()
        assertEquals("第一段\n第二段", GeminiProtocol.extractText(body))
        assertEquals("第一段\n第二段", GeminiProtocol.parseResponseBody(body))
    }

    @Test
    fun responseErrorsAreChineseAndDoNotLeakKey() {
        val blocked = """{"promptFeedback":{"blockReason":"SAFETY"}}"""
        val blockedError = runCatching { GeminiProtocol.parseResponseBody(blocked) }.exceptionOrNull()
        assertTrue(blockedError is GeminiException)
        assertTrue(blockedError!!.message!!.contains("SAFETY"))

        val truncated = """{"candidates":[{"finishReason":"MAX_TOKENS","content":{"parts":[]}}]}"""
        val truncError = runCatching { GeminiProtocol.parseResponseBody(truncated) }.exceptionOrNull()
        assertTrue(truncError is GeminiException)
        assertTrue(truncError!!.message!!.contains("MAX_TOKENS"))

        assertTrue(GeminiProtocol.errorMessage(400, null).contains("HTTP 400"))
        assertTrue(GeminiProtocol.errorMessage(401, null).contains("API Key 无效"))
        assertTrue(GeminiProtocol.errorMessage(403, null).contains("API Key 无效"))
        assertTrue(GeminiProtocol.errorMessage(404, null).contains("模型不可用"))
        assertTrue(GeminiProtocol.errorMessage(429, null).contains("额度用尽"))
        assertTrue(GeminiProtocol.errorMessage(503, null).contains("暂时不可用"))
        val detail = GeminiProtocol.errorMessage(
            400,
            """{"error":{"code":400,"message":"API key not valid. AIzaSySecret should never appear"}}""",
        )
        assertTrue(detail.contains("API key not valid"))
        assertFalse(detail.contains("AIzaSySecret"))
        assertTrue(detail.contains("[已隐藏]"))
    }

    @Test
    fun stripFenceHandlesJsonMarkdown() {
        assertEquals("""{"a":1}""", GeminiProtocol.stripFence("```json\n{\"a\":1}\n```"))
        assertEquals("""{"a":1}""", GeminiProtocol.stripFence("  {\"a\":1}  "))
        assertEquals("plain", GeminiProtocol.stripFence("```\nplain\n```"))
    }

    @Test
    fun parseTimeSupportsSecondsClockAndHours() {
        assertEquals(0.0, GeminiProtocol.parseTime(0)!!, 0.0)
        assertEquals(90.0, GeminiProtocol.parseTime("1:30")!!, 0.0)
        assertEquals(3661.5, GeminiProtocol.parseTime("1:01:01.5")!!, 0.0)
        assertEquals(12.5, GeminiProtocol.parseTime("12.5")!!, 0.0)
        assertNull(GeminiProtocol.parseTime("abc"))
        assertNull(GeminiProtocol.parseTime(null))
    }

    @Test
    fun parseChaptersSortsDedupesClampsAndSkipsInvalid() {
        val raw = """
            ```json
            {"chapters":[
              {"title":" 后半段  主题 ","startSec":"12:00"},
              {"title":"开场","startSec":0},
              {"title":"开场重复","startSec":0},
              {"title":"超出时长","startSec":9999},
              {"title":"","startSec":30},
              {"title":"无效时间","startSec":"abc"},
              {"title":"中段","start":"5:00"}
            ]}
            ```
        """.trimIndent()
        val chapters = GeminiProtocol.parseChapters(raw, durationSec = 1800)
        assertEquals(listOf("开场", "中段", "后半段 主题", "超出时长"), chapters.map { it.title })
        assertEquals(listOf(0, 300, 720, 1800), chapters.map { it.startSec })
    }

    @Test
    fun parseChaptersCapsAt40() {
        val items = (0 until 50).joinToString(",") { """{"title":"c$it","startSec":${it * 10}}""" }
        val chapters = GeminiProtocol.parseChapters("""{"chapters":[$items]}""", 3600)
        assertEquals(40, chapters.size)
        assertEquals(0, chapters.first().startSec)
        assertEquals(390, chapters.last().startSec)
    }

    @Test
    fun parseAdRangesValidatesBoundsTagsAndDuration() {
        val raw = """
            {"ads":[
              {"startSec":100,"endSec":160,"kind":"promo","reason":"推广会员"},
              {"startSec":10,"endSec":40,"kind":"ad","reason":"赞助口播"},
              {"startSec":40,"endSec":60,"kind":"filler"},
              {"startSec":200,"endSec":202,"kind":"ad","reason":"太短"},
              {"startSec":240,"endSec":260,"kind":"unknown"},
              {"startSec":-5,"endSec":5,"kind":"ad"},
              {"startSec":"1:10","endSec":"1:20","kind":"promo"},
              {"startSec":500,"endSec":520,"kind":"ad","reason":"超时长"}
            ]}
        """.trimIndent()
        val ranges = GeminiProtocol.parseAdRanges(raw, durationSec = 300)
        assertEquals(6, ranges.size)
        assertEquals(listOf(0f, 10f, 40f, 70f, 100f, 240f), ranges.map { it.start })
        assertEquals(listOf(5f, 40f, 60f, 80f, 160f, 260f), ranges.map { it.end })
        assertEquals(TAG_AD, ranges[0].tagName())
        assertEquals(TAG_AD, ranges[1].tagName())
        assertEquals(TAG_FILLER, ranges[2].tagName())
        assertEquals("AI 识别为广告/推广", ranges[2].why)
        assertEquals(TAG_PROMO, ranges[3].tagName())
        assertEquals(TAG_PROMO, ranges[4].tagName())
        assertEquals(TAG_AD, ranges[5].tagName())
        assertTrue(ranges.all { it.ai })
        assertTrue(ranges.none { it.strong })
        // 超过时长的区间被 clamp 到 300，仍保留
        val clamped = GeminiProtocol.parseAdRanges(
            """{"ads":[{"startSec":250,"endSec":999,"kind":"ad"}]}""",
            durationSec = 300,
        )
        assertEquals(250f, clamped[0].start)
        assertEquals(300f, clamped[0].end)
        // 起点超过时长的被 clamp 后 end <= start，被丢弃
        assertTrue(
            GeminiProtocol.parseAdRanges(
                """{"ads":[{"startSec":500,"endSec":520,"kind":"ad"}]}""",
                durationSec = 300,
            ).isEmpty()
        )
    }

    @Test
    fun parseWordDefinitionHandlesJsonFenceAndPlainFallback() {
        assertEquals("n. 主持人", GeminiProtocol.parseWordDefinition("""{"meaning":" n. 主持人 "}"""))
        assertEquals("adj. 脆弱的", GeminiProtocol.parseWordDefinition("```json\n{\"meaning\":\"adj. 脆弱的\"}\n```"))
        assertEquals("只返回纯文本", GeminiProtocol.parseWordDefinition("只返回纯文本"))
        assertNull(GeminiProtocol.parseWordDefinition("""{"meaning":"  "}"""))
        assertNull(GeminiProtocol.parseWordDefinition(""))
    }

    @Test
    fun transcriptFormattingKeepsTimestampsAndSamplesWithinBudget() {
        val lines = listOf(
            line(0, 0.0, 5.0, "Hello world", "你好"),
            line(1, 65.0, 70.0, "Second   line\nwith spaces"),
            line(2, 3661.0, 3665.0, "Last line"),
        )
        val full = GeminiPrompts.formatTranscript(lines)
        assertEquals("[0:00] Hello world\n[1:05] Second line with spaces\n[1:01:01] Last line", full)

        val many = (0 until 200).map { line(it, it.toDouble(), it + 1.0, "sentence-$it " + "x".repeat(80)) }
        val limited = GeminiPrompts.formatTranscript(many, maxChars = 900)
        assertTrue(limited.length <= 900)
        assertTrue(limited.contains("[0:00] sentence-0"))
        assertTrue(limited.contains("[3:19] sentence-199"))
    }

    @Test
    fun promptsContainContextAndJsonContract() {
        val lines = listOf(
            line(0, 0.0, 5.0, "This episode is sponsored by Acme."),
            line(1, 30.0, 35.0, "Let's talk about compilers."),
        )
        val ads = GeminiPrompts.adScan("Compilers 101", 3600, lines)
        assertTrue(ads.contains("Compilers 101"))
        assertTrue(ads.contains("""{"ads":["""))
        assertTrue(ads.contains("[0:00] This episode is sponsored by Acme."))
        assertTrue(ads.contains("1:00:00"))

        val chapters = GeminiPrompts.chapters("Compilers 101", 3600, lines)
        assertTrue(chapters.contains("""{"chapters":["""))
        assertTrue(chapters.contains("startSec"))
        assertTrue(chapters.contains("[0:30] Let's talk about compilers."))

        val word = GeminiPrompts.wordDefinition("host", "The host asks a question.", "主持人问了一个问题。")
        assertTrue(word.contains("host"))
        assertTrue(word.contains("The host asks a question."))
        assertTrue(word.contains("主持人问了一个问题。"))
        assertTrue(word.contains("""{"meaning":"""))
    }

    @Test
    fun aiAdRangesCodecRoundTripsAndSanitizes() {
        val map = mapOf(
            "ep1" to listOf(
                AdRange(10f, 40f, "赞助口播", strong = false, ai = true, tag = TAG_AD),
                AdRange(60f, 90f, "推广", strong = false, ai = true, tag = TAG_PROMO),
            ),
            "ep2" to emptyList(),
        )
        val encoded = AdScan.encodeRanges(map)
        val decoded = AdScan.decodeRanges(encoded)
        assertEquals(setOf("ep1"), decoded.keys)
        assertEquals(2, decoded["ep1"]!!.size)
        assertEquals(AdRange(10f, 40f, "赞助口播", false, true, TAG_AD), decoded["ep1"]!![0])
        assertTrue(AdScan.decodeRanges("not json").isEmpty())
        assertTrue(AdScan.decodeRanges("").isEmpty())
        val bad = """{"ep":[{"start":20,"end":10},{"start":-5,"end":20,"tag":"promo"}]}"""
        val cleaned = AdScan.decodeRanges(bad)
        assertEquals(1, cleaned["ep"]!!.size)
        assertEquals(0f, cleaned["ep"]!![0].start)
        assertEquals(20f, cleaned["ep"]!![0].end)
        assertEquals(TAG_PROMO, cleaned["ep"]!![0].tagName())
    }

    @Test
    fun aiChaptersCodecRoundTrips() {
        val map = mapOf(
            "ep1" to listOf(Chapter("开场", 0), Chapter("主题", 120)),
            "ep2" to emptyList(),
        )
        val decoded = AiChapterCodec.decode(AiChapterCodec.encode(map))
        assertEquals(setOf("ep1"), decoded.keys)
        assertEquals(listOf(Chapter("开场", 0), Chapter("主题", 120)), decoded["ep1"])
        assertTrue(AiChapterCodec.decode("").isEmpty())
        assertTrue(AiChapterCodec.decode("[]").isEmpty())
    }

    @Test
    fun askContextLinesFeedsPromptWithSnippetAndCitations() {
        val lines = listOf(
            line(0, 0.0, 5.0, "We use Kotlin for the parser.", "我们用 Kotlin 写解析器。"),
            line(1, 5.0, 10.0, "It keeps the code short.", "它让代码更短。"),
            line(2, 20.0, 25.0, "The weather is nice today.", "今天天气很好。"),
        )
        val hits = EpisodeAsk.pickContextLines(lines, "Kotlin")
        assertFalse(hits.isEmpty())
        assertEquals("We use Kotlin for the parser. It keeps the code short.", hits[0].text)
        val prompt = EpisodeAsk.buildPrompt("用什么写解析器？", hits)
        assertTrue(prompt.contains("<片段>"))
        assertTrue(prompt.contains("[0:00] We use Kotlin for the parser."))
        assertTrue(prompt.contains("用什么写解析器？"))
        val parts = EpisodeAsk.splitCitations("解析器用 Kotlin 写 [0:00]。")
        assertTrue(parts.any { it.second == 0.0 })
    }

    @Test
    fun generateWithoutKeyFailsBeforeNetwork() {
        val error = runBlocking {
            runCatching {
                GeminiClient { null }.generate("gemini-2.5-flash", "ping")
            }.exceptionOrNull()
        }
        assertNotNull(error)
        assertTrue(error is GeminiException)
        assertTrue(error!!.message!!.contains("未配置 Gemini API Key"))
    }

    @Test
    fun retryPolicyOnlyRetriesRateLimitAndServerErrors() {
        assertTrue(GeminiRetry.shouldRetry(429))
        assertTrue(GeminiRetry.shouldRetry(500))
        assertTrue(GeminiRetry.shouldRetry(503))
        assertFalse(GeminiRetry.shouldRetry(400))
        assertFalse(GeminiRetry.shouldRetry(401))
        assertFalse(GeminiRetry.shouldRetry(404))
        assertEquals(1_000L, GeminiRetry.backoffMs(0))
        assertEquals(2_000L, GeminiRetry.backoffMs(1))
        assertEquals(4_000L, GeminiRetry.backoffMs(2))
        assertEquals(10_000L, GeminiRetry.backoffMs(9))
        assertEquals(3_000L, GeminiRetry.backoffMs(0, retryAfterSec = 3L))
        assertEquals(500L, GeminiRetry.backoffMs(0, retryAfterSec = 0L).coerceAtMost(500L))
        assertEquals(10_000L, GeminiRetry.backoffMs(0, retryAfterSec = 120L))
        assertEquals(3L, GeminiRetry.parseRetryAfter(" 3 "))
        assertEquals(null, GeminiRetry.parseRetryAfter(null))
        assertEquals(null, GeminiRetry.parseRetryAfter("Wed, 21 Oct 2015 07:28:00 GMT"))
    }
}
package com.myt.cover.feature.ai

import com.myt.cover.data.GeminiException
import com.myt.cover.data.GeminiPrompts
import com.myt.cover.data.GeminiProtocol
import com.myt.cover.model.Chapter
import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AskHit
import com.myt.cover.reader.EpisodeAsk
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.suspendCancellableCoroutine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext
import kotlin.coroutines.resume

class AIControllerTest {

    private data class GenCall(
        val apiKey: String?,
        val model: String,
        val prompt: String,
        val system: String?,
        val jsonMode: Boolean,
        val connectTimeoutMs: Int,
        val readTimeoutMs: Int,
    )

    private class FakeGateway : AiGateway {
        var storedKey: String? = null
        var saveResult = true
        var saved: String? = null
        var cleared = 0
        val calls = mutableListOf<GenCall>()
        var handler: suspend (GenCall) -> String = { "{}" }

        override fun loadKey(): String? = storedKey
        override fun saveKey(key: String): Boolean {
            saved = key
            if (saveResult) storedKey = key
            return saveResult
        }
        override fun clearKey() {
            cleared += 1
            storedKey = null
        }
        override suspend fun generate(
            apiKey: String?,
            model: String,
            prompt: String,
            systemInstruction: String?,
            jsonMode: Boolean,
            connectTimeoutMs: Int,
            readTimeoutMs: Int,
        ): String {
            val call = GenCall(apiKey, model, prompt, systemInstruction, jsonMode, connectTimeoutMs, readTimeoutMs)
            calls += call
            return handler(call)
        }
    }

    private class FakePrefs : AiPrefs {
        override var model: String = GeminiProtocol.DEFAULT_MODEL
        override var adsJson: String = ""
        override var chaptersJson: String = ""
    }

    private class QueueDispatcher : CoroutineDispatcher() {
        private val queue = ArrayDeque<Runnable>()
        override fun dispatch(context: CoroutineContext, block: Runnable) {
            queue.addLast(block)
        }
        fun runAll() {
            while (queue.isNotEmpty()) queue.removeFirst().run()
        }
    }

    private class InlineDispatcher : CoroutineDispatcher() {
        override fun dispatch(context: CoroutineContext, block: Runnable) = block.run()
    }

    private val lines = listOf(
        TranscriptLine(
            index = 0,
            startSec = 0.0,
            endSec = 5.0,
            en = "hello artificial intelligence podcast",
            zh = "你好，人工智能播客",
            words = emptyList(),
        )
    )
    private val hit = AskHit(index = 0, start = 0.0, end = 5.0, text = "hello", zh = "", score = 3)
    private val adsJson = """{"ads":[{"startSec":10,"endSec":20,"kind":"ad","reason":"promo"}]}"""
    private val chaptersJson = """{"chapters":[{"title":"Intro","startSec":0},{"title":"Body","startSec":60}]}"""

    private class Harness(
        queued: Boolean = false,
        debounceMs: Long = 0L,
    ) {
        val inline = InlineDispatcher()
        val queue = QueueDispatcher()
        val scopeDispatcher: CoroutineDispatcher = if (queued) queue else inline
        val scope = CoroutineScope(SupervisorJob() + scopeDispatcher)
        val gateway = FakeGateway()
        val prefs = FakePrefs()
        val toasts = mutableListOf<String>()
        val states = mutableListOf<AiState>()
        val generated = mutableListOf<Pair<String, List<Chapter>>>()
        val cancelledChapterLoads = mutableListOf<String>()
        val askedQueries = mutableListOf<String>()
        var transcriptLines: List<TranscriptLine> = emptyList()
        var hits: Map<String, List<AskHit>> = emptyMap()
        val controller = AIController(
            scope = scope,
            gateway = gateway,
            prefs = prefs,
            io = inline,
            episodeInfo = { id -> AiEpisode("Ep-$id", 600) },
            transcriptLines = { transcriptLines },
            askSearch = { _, q ->
                askedQueries += q
                hits[q].orEmpty()
            },
            toast = { toasts += it },
            onChange = { states += it },
            onChaptersGenerated = { id, list -> generated += id to list },
            cancelChapterLoad = { cancelledChapterLoads += it },
            initial = AiState(model = GeminiProtocol.normalizeModel(prefs.model)),
            debounceMs = debounceMs,
        )
        fun close() = scope.cancel()
    }

    @Test fun restoreWithKeySetsConfiguredMaskAndCachesWithoutLeakingFullKey() {
        val h = Harness()
        h.controller.restore(
            apiKey = "sk-valid-key-1234",
            adRanges = mapOf("ep1" to listOf(AdRange(12f, 45f, "广告", ai = true))),
            chapters = mapOf("ep1" to listOf(Chapter("Intro", 0))),
        )
        assertTrue(h.controller.state.configured)
        assertEquals("已配置 · …1234", h.controller.state.keyMask)
        assertEquals(1, h.controller.state.adRanges["ep1"]!!.size)
        assertEquals(listOf("Intro"), h.controller.state.chapters["ep1"]!!.map { it.title })
        assertFalse(h.controller.state.toString().contains("sk-valid-key-1234"))
        h.close()
    }

    @Test fun restoreInvalidKeyTreatedAsUnconfigured() {
        val h = Harness()
        h.controller.restore("short")
        assertFalse(h.controller.state.configured)
        assertEquals("未配置", h.controller.state.keyMask)
        h.close()
    }

    @Test fun saveAiKeyInvalidFormatIsRejected() {
        val h = Harness()
        assertFalse(h.controller.saveAiKey("bad key"))
        assertEquals("API Key 格式无效：不能含空格，长度需在 12–256 位之间", h.toasts.single())
        assertNull(h.gateway.saved)
        h.close()
    }

    @Test fun saveAiKeySuccessPersistsMaskAndUsesKeyOnlyInGateway() {
        val h = Harness()
        assertTrue(h.controller.saveAiKey("sk-valid-key-1234"))
        assertEquals("sk-valid-key-1234", h.gateway.saved)
        assertTrue(h.controller.state.configured)
        assertEquals("已配置 · …1234", h.controller.state.keyMask)
        assertFalse(h.controller.state.keySaving)
        assertTrue(h.toasts.contains("已保存 Gemini API Key（界面只显示末四位）"))
        h.gateway.handler = { "OK" }
        h.controller.testAiConnection()
        assertEquals("sk-valid-key-1234", h.gateway.calls.single().apiKey)
        h.close()
    }

    @Test fun saveAiKeyWhileSavingRejectsSecondAttempt() {
        val h = Harness(queued = true)
        assertTrue(h.controller.saveAiKey("sk-valid-key-1234"))
        assertTrue(h.controller.state.keySaving)
        assertFalse(h.controller.saveAiKey("sk-another-key-5678"))
        assertTrue(h.toasts.isEmpty())
        h.queue.runAll()
        assertEquals("sk-valid-key-1234", h.gateway.saved)
        assertFalse(h.controller.state.keySaving)
        h.close()
    }

    @Test fun saveAiKeyFailureKeepsUnconfigured() {
        val h = Harness()
        h.gateway.saveResult = false
        assertTrue(h.controller.saveAiKey("sk-valid-key-1234"))
        assertFalse(h.controller.state.configured)
        assertFalse(h.controller.state.keySaving)
        assertEquals("保存失败：本机安全密钥库不可用", h.toasts.last())
        h.close()
    }

    @Test fun clearAiKeyClearsStateAndSecretAndToast() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.controller.clearAiKey()
        assertFalse(h.controller.state.configured)
        assertEquals("未配置", h.controller.state.keyMask)
        assertFalse(h.controller.state.testing)
        assertNull(h.controller.state.testMessage)
        assertEquals(1, h.gateway.cleared)
        assertEquals("已清除 Gemini API Key", h.toasts.last())
        h.close()
    }

    @Test fun applyAiModelNormalizesPersistsAndIgnoresSame() {
        val h = Harness()
        h.controller.applyAiModel("gemini-2.5-pro")
        assertEquals("gemini-2.5-pro", h.controller.state.model)
        assertEquals("gemini-2.5-pro", h.prefs.model)
        assertEquals(listOf("Gemini 模型已切换为 gemini-2.5-pro"), h.toasts)
        h.controller.applyAiModel("gemini-2.5-pro")
        assertEquals(1, h.toasts.size)
        h.controller.applyAiModel("bad model name")
        assertEquals(GeminiProtocol.DEFAULT_MODEL, h.controller.state.model)
        assertEquals(GeminiProtocol.DEFAULT_MODEL, h.prefs.model)
        h.close()
    }

    @Test fun testAiConnectionRequiresConfigured() {
        val h = Harness()
        h.controller.testAiConnection()
        assertEquals(listOf("先保存 Gemini API Key"), h.toasts)
        assertTrue(h.gateway.calls.isEmpty())
        h.close()
    }

    @Test fun testAiConnectionSuccessUpdatesMessageAndUsesTestPrompt() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.gateway.handler = { "OK" }
        h.controller.testAiConnection()
        val call = h.gateway.calls.single()
        assertEquals(GeminiPrompts.TEST_PROMPT, call.prompt)
        assertEquals(GeminiPrompts.TEST_SYSTEM, call.system)
        assertEquals(8_000, call.connectTimeoutMs)
        assertEquals(20_000, call.readTimeoutMs)
        assertFalse(h.controller.state.testing)
        assertEquals("连接成功 · ${h.controller.state.model} 可用", h.controller.state.testMessage)
        assertEquals("Gemini 连接成功", h.toasts.last())
        h.close()
    }

    @Test fun testAiConnectionFailureUpdatesMessageAndToast() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.gateway.handler = { throw GeminiException("boom") }
        h.controller.testAiConnection()
        assertFalse(h.controller.state.testing)
        assertEquals("连接失败：boom", h.controller.state.testMessage)
        assertEquals("Gemini 连接失败：boom", h.toasts.last())
        h.close()
    }

    @Test fun testAiConnectionIgnoresDuplicateWhileTesting() {
        val h = Harness(queued = true)
        h.controller.restore("sk-valid-key-1234")
        h.gateway.handler = { "OK" }
        h.controller.testAiConnection()
        assertTrue(h.controller.state.testing)
        h.controller.testAiConnection()
        h.queue.runAll()
        assertEquals(1, h.gateway.calls.size)
        assertFalse(h.controller.state.testing)
        h.close()
    }

    @Test fun scanAdsRequiresConfigAndTranscript() {
        val h = Harness()
        h.controller.scanAdsWithAi("ep1")
        assertEquals("未配置 Gemini API Key，请到 设置 → AI 接口 配置", h.toasts.last())
        h.controller.restore("sk-valid-key-1234")
        h.transcriptLines = emptyList()
        h.controller.scanAdsWithAi("ep1")
        assertEquals("文字稿还没加载完成，稍后再试", h.toasts.last())
        assertTrue(h.gateway.calls.isEmpty())
        h.close()
    }

    @Test fun scanAdsSuccessParsesStoresPrefsAndToasts() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.transcriptLines = lines
        h.gateway.handler = { adsJson }
        h.controller.scanAdsWithAi("ep1")
        val call = h.gateway.calls.single()
        assertTrue(call.jsonMode)
        assertTrue(call.prompt.contains("Ep-ep1"))
        assertEquals(1, h.controller.state.adRanges["ep1"]!!.size)
        assertTrue(h.prefs.adsJson.contains("\"ep1\""))
        assertTrue(h.controller.state.adBusyIds.isEmpty())
        assertEquals("AI 已找出 1 段广告/推广，可手动忽略", h.toasts.last())
        assertTrue(h.toasts.any { it == "AI 已找出 1 段广告/推广，可手动忽略" })
        h.close()
    }

    @Test fun scanAdsEmptyClearsExistingRanges() {
        val h = Harness()
        h.controller.restore(
            apiKey = "sk-valid-key-1234",
            adRanges = mapOf("ep1" to listOf(AdRange(12f, 45f, "旧", ai = true))),
        )
        h.transcriptLines = lines
        h.gateway.handler = { """{"ads":[]}""" }
        h.controller.scanAdsWithAi("ep1")
        assertFalse(h.controller.state.adRanges.containsKey("ep1"))
        assertEquals("{}", h.prefs.adsJson)
        assertEquals("AI 语义扫描完成：未发现广告区间", h.toasts.last())
        h.close()
    }

    @Test fun scanAdsFailureRecordsErrorAndClearsBusy() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.transcriptLines = lines
        h.gateway.handler = { throw GeminiException("boom") }
        h.controller.scanAdsWithAi("ep1")
        assertEquals("boom", h.controller.state.adErrors["ep1"])
        assertTrue(h.controller.state.adBusyIds.isEmpty())
        assertEquals("AI 扫描失败：boom", h.toasts.last())
        assertFalse(h.controller.aiAdsBusy("ep1"))
        assertEquals("boom", h.controller.aiAdsError("ep1"))
        h.close()
    }

    @Test fun scanAdsIgnoresDuplicateWhileBusy() {
        val h = Harness(queued = true)
        h.controller.restore("sk-valid-key-1234")
        h.transcriptLines = lines
        h.gateway.handler = { adsJson }
        h.controller.scanAdsWithAi("ep1")
        assertTrue(h.controller.aiAdsBusy("ep1"))
        h.controller.scanAdsWithAi("ep1")
        h.queue.runAll()
        assertEquals(1, h.gateway.calls.size)
        assertFalse(h.controller.aiAdsBusy("ep1"))
        h.close()
    }

    @Test fun generateAiChaptersRequiresConfigAndTranscriptAndCancelsRssLoad() {
        val h = Harness()
        h.controller.generateAiChapters("ep1")
        assertEquals("未配置 Gemini API Key，请到 设置 → AI 接口 配置", h.toasts.last())
        h.controller.restore("sk-valid-key-1234")
        h.controller.generateAiChapters("ep1")
        assertEquals("文字稿还没加载完成，稍后再试", h.toasts.last())
        h.transcriptLines = lines
        h.gateway.handler = { chaptersJson }
        h.controller.generateAiChapters("ep1")
        assertEquals(listOf("ep1"), h.cancelledChapterLoads)
        val call = h.gateway.calls.single()
        assertTrue(call.jsonMode)
        assertTrue(call.prompt.contains("Ep-ep1"))
        assertEquals(listOf("Intro", "Body"), h.controller.state.chapters["ep1"]!!.map { it.title })
        assertTrue(h.prefs.chaptersJson.contains("Intro"))
        assertEquals("ep1" to h.controller.state.chapters["ep1"]!!, h.generated.single())
        assertEquals("AI 已生成 2 个章节", h.toasts.last())
        h.close()
    }

    @Test fun generateAiChaptersEmptyResultSetsError() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.transcriptLines = lines
        h.gateway.handler = { """{"chapters":[]}""" }
        h.controller.generateAiChapters("ep1")
        assertEquals("Gemini 未返回可用章节", h.controller.state.chapterErrors["ep1"])
        assertEquals("AI 生成章节失败：Gemini 未返回可用章节", h.toasts.last())
        assertTrue(h.generated.isEmpty())
        assertFalse(h.controller.state.chapters.containsKey("ep1"))
        h.close()
    }

    @Test fun generateAiChaptersFailureSetsErrorAndClearsBusy() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.transcriptLines = lines
        h.gateway.handler = { throw GeminiException("boom") }
        h.controller.generateAiChapters("ep1")
        assertEquals("boom", h.controller.state.chapterErrors["ep1"])
        assertEquals("AI 生成章节失败：boom", h.toasts.last())
        assertFalse(h.controller.aiChaptersBusy("ep1"))
        assertEquals("boom", h.controller.aiChapterError("ep1"))
        h.close()
    }

    @Test fun resetGeneratedChaptersClearsStatePersistsAndKeepsNoError() {
        val h = Harness()
        h.controller.restore(
            apiKey = "sk-valid-key-1234",
            chapters = mapOf("ep1" to listOf(Chapter("Intro", 0))),
        )
        h.prefs.chaptersJson = "old"
        h.controller.resetGeneratedChapters("ep1")
        assertTrue(h.controller.state.chapters.isEmpty())
        assertEquals("{}", h.prefs.chaptersJson)
        h.close()
    }

    @Test fun askAiNowRequiresConfigAndQuestion() {
        val h = Harness()
        h.controller.askAiNow("ep1", lines)
        assertEquals("未配置 Gemini API Key，请到 设置 → AI 接口 配置", h.toasts.last())
        h.controller.restore("sk-valid-key-1234")
        h.controller.resetAsk("ep1")
        h.controller.askAiNow("ep1", lines)
        assertEquals("先输入问题", h.toasts.last())
        assertTrue(h.gateway.calls.isEmpty())
        h.close()
    }

    @Test fun askAiNowSuccessShowsLoadingThenAnswer() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.controller.resetAsk("ep1")
        h.controller.onAskQueryChange("ep1", "artificial")
        h.gateway.handler = { "答案 [0:00]" }
        h.controller.askAiNow("ep1", lines)
        val call = h.gateway.calls.single()
        assertEquals(EpisodeAsk.ASK_SYSTEM, call.system)
        assertTrue(call.prompt.contains("<片段>") || call.prompt.contains("hello artificial intelligence podcast"))
        val states = h.states.filter { it.answer != null && it.answer!!.question == "artificial" }
        assertTrue(states.any { it.answer!!.loading })
        val answer = h.controller.state.answer!!
        assertFalse(answer.loading)
        assertEquals("答案 [0:00]", answer.answer)
        assertEquals("", answer.error)
        h.close()
    }

    @Test fun askAiNowNoTranscriptAndNoConfigToast() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.controller.resetAsk("ep1")
        h.controller.onAskQueryChange("ep1", "artificial")
        h.controller.askAiNow("ep1", emptyList())
        assertEquals("这一集还没有可用文字稿，无法让 AI 回答", h.toasts.last())
        assertTrue(h.gateway.calls.isEmpty())
        h.close()
    }

    @Test fun askAiNowFailureRecordsError() {
        val h = Harness()
        h.controller.restore("sk-valid-key-1234")
        h.controller.resetAsk("ep1")
        h.controller.onAskQueryChange("ep1", "artificial")
        h.gateway.handler = { throw GeminiException("boom") }
        h.controller.askAiNow("ep1", lines)
        val answer = h.controller.state.answer!!
        assertFalse(answer.loading)
        assertEquals("boom", answer.error)
        h.close()
    }

    @Test fun aiDefineWordRequiresKeyAndParsesResult() {
        val h = Harness()
        assertEquals(
            "未配置 Gemini API Key，请到 设置 → AI 接口 配置",
            runBlocking { h.controller.aiDefineWord("word", "sentence", "句子") }.exceptionOrNull()?.message,
        )
        h.controller.restore("sk-valid-key-1234")
        h.gateway.handler = { """{"meaning":"人工智能"}""" }
        val ok = runBlocking { h.controller.aiDefineWord("word", "sentence", "句子") }
        assertEquals("人工智能", ok.getOrThrow())
        assertTrue(h.gateway.calls.single().jsonMode)
        h.gateway.handler = { """{}""" }
        val bad = runBlocking { h.controller.aiDefineWord("word", "sentence", "句子") }
        assertTrue(bad.isFailure)
        assertEquals("Gemini 返回的释义无法解析", bad.exceptionOrNull()?.message)
        h.close()
    }

    @Test fun resetAskAndQueryChangeSemantics() {
        val h = Harness()
        h.hits = mapOf("hello" to listOf(hit))
        h.controller.resetAsk("ep1")
        assertEquals("ep1", h.controller.state.askEpisodeId)
        assertTrue(h.controller.state.askQuery.isEmpty())
        h.controller.onAskQueryChange("ep1", "hello")
        assertEquals("hello", h.controller.state.askQuery)
        assertEquals(listOf(hit), h.controller.state.askHits)
        assertTrue(h.controller.state.askSearched)
        h.controller.onAskQueryChange("ep1", "   ")
        assertTrue(h.controller.state.askQuery.isBlank())
        assertTrue(h.controller.state.askHits.isEmpty())
        assertFalse(h.controller.state.askSearched)
        h.controller.resetAsk("ep2")
        assertEquals("ep2", h.controller.state.askEpisodeId)
        assertTrue(h.controller.state.askQuery.isEmpty())
        h.controller.onAskQueryChange("ep2", "hello")
        h.controller.askSearchNow("ep2")
        assertEquals(listOf(hit), h.controller.state.askHits)
        assertTrue(h.controller.state.askSearched)
        h.close()
    }

    @Test fun debouncedQueryOnlySearchesLatestQuery() {
        val h = Harness(queued = true, debounceMs = 0L)
        h.controller.resetAsk("ep1")
        h.controller.onAskQueryChange("ep1", "first")
        h.controller.onAskQueryChange("ep1", "second")
        h.queue.runAll()
        assertEquals(listOf("second"), h.askedQueries)
        assertEquals("second", h.controller.state.askQuery)
        h.close()
    }

    @Test fun cancelAllStopsInflightJobsAndResetsBusyState() {
        val h = Harness(queued = true)
        h.controller.restore("sk-valid-key-1234")
        h.transcriptLines = lines
        h.controller.scanAdsWithAi("ep1")
        h.controller.generateAiChapters("ep1")
        h.controller.testAiConnection()
        assertTrue(h.controller.aiAdsBusy("ep1"))
        assertTrue(h.controller.aiChaptersBusy("ep1"))
        assertTrue(h.controller.state.testing)
        h.controller.cancelAll()
        assertFalse(h.controller.aiAdsBusy("ep1"))
        assertFalse(h.controller.aiChaptersBusy("ep1"))
        assertFalse(h.controller.state.testing)
        h.queue.runAll()
        assertTrue(h.gateway.calls.isEmpty())
        h.close()
    }

    @Test fun resetThenRegenerateKeepsNewChapterJobOwnedAndCancellable() {
        val h = Harness(queued = true)
        h.controller.restore("sk-valid-key-1234")
        h.transcriptLines = lines
        var call = 0
        var second: CancellableContinuation<String>? = null
        h.gateway.handler = {
            call += 1
            if (call == 1) {
                suspendCancellableCoroutine { }
            } else {
                suspendCancellableCoroutine { cont -> second = cont }
            }
        }
        h.controller.generateAiChapters("ep1")
        h.queue.runAll()
        assertTrue(h.controller.aiChaptersBusy("ep1"))

        // reset 取消了旧任务，但旧任务的取消续体尚未得到调度；此时立刻重新发起新任务。
        h.controller.resetGeneratedChapters("ep1")
        h.controller.generateAiChapters("ep1")
        h.queue.runAll()
        // 旧任务的清理不得摘掉新任务的 busy 状态。
        assertTrue(h.controller.aiChaptersBusy("ep1"))

        // 新任务仍必须归 chapterJobs 管：reset 能取消它，之后即使网关返回也不会落章节。
        h.controller.resetGeneratedChapters("ep1")
        h.queue.runAll()
        assertFalse(h.controller.aiChaptersBusy("ep1"))
        assertTrue(second != null)
        second!!.resume(chaptersJson)
        h.queue.runAll()
        assertTrue(h.generated.isEmpty())
        assertTrue(h.controller.state.chapters.isEmpty())
        h.close()
    }
}
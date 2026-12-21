package com.myt.cover.feature.ai

import com.myt.cover.data.AiAnswerState
import com.myt.cover.data.AiChapterCodec
import com.myt.cover.data.AiKeyRules
import com.myt.cover.data.GeminiException
import com.myt.cover.data.GeminiPrompts
import com.myt.cover.data.GeminiProtocol
import com.myt.cover.model.Chapter
import com.myt.cover.model.TranscriptLine
import com.myt.cover.reader.AdRange
import com.myt.cover.reader.AdScan
import com.myt.cover.reader.AskHit
import com.myt.cover.reader.EpisodeAsk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 单集给 AI 提示词所需的最小元信息。 */
data class AiEpisode(val title: String, val durationSec: Int)

/** AI 偏好的持久化端口（只写标量/JSON，不直接碰 Android Prefs）。 */
interface AiPrefs {
    var model: String
    var adsJson: String
    var chaptersJson: String
}

/** AI 平台能力：Keystore 密钥存取 + Gemini 网络生成。 */
interface AiGateway {
    fun loadKey(): String?
    fun saveKey(key: String): Boolean
    fun clearKey()
    suspend fun generate(
        apiKey: String?,
        model: String,
        prompt: String,
        systemInstruction: String? = null,
        jsonMode: Boolean = false,
        connectTimeoutMs: Int = 10_000,
        readTimeoutMs: Int = 60_000,
    ): String
}

/** AI 与「本集问答」完整状态；整体不可变，每次变更通过 onChange 回传 UI。 */
data class AiState(
    val model: String = GeminiProtocol.DEFAULT_MODEL,
    val configured: Boolean = false,
    val keyMask: String = AiKeyRules.mask(null),
    val keySaving: Boolean = false,
    val testing: Boolean = false,
    val testMessage: String? = null,
    val adRanges: Map<String, List<AdRange>> = emptyMap(),
    val adBusyIds: Set<String> = emptySet(),
    val adErrors: Map<String, String> = emptyMap(),
    val chapters: Map<String, List<Chapter>> = emptyMap(),
    val chapterBusyIds: Set<String> = emptySet(),
    val chapterErrors: Map<String, String> = emptyMap(),
    val answer: AiAnswerState? = null,
    val askQuery: String = "",
    val askHits: List<AskHit> = emptyList(),
    val askSearched: Boolean = false,
    val askEpisodeId: String? = null,
)

/**
 * Gemini 在线能力与单集问答控制器：
 * - 配置（Keystore 密钥只显示末四位，完整密钥仅存私有字段；模型切换写偏好）
 * - 连接测试 / 广告语义扫描 / AI 章节生成
 * - 本集问答（350ms 防抖本地检索 + Gemini 回答）与生词释义
 */
class AIController(
    private val scope: CoroutineScope,
    private val gateway: AiGateway,
    private val prefs: AiPrefs,
    private val io: CoroutineDispatcher,
    private val episodeInfo: (String) -> AiEpisode?,
    private val transcriptLines: (String) -> List<TranscriptLine>,
    private val askSearch: (String, String) -> List<AskHit>,
    private val toast: (String) -> Unit,
    private val onChange: (AiState) -> Unit,
    private val onChaptersGenerated: (String, List<Chapter>) -> Unit = { _, _ -> },
    private val cancelChapterLoad: (String) -> Unit = {},
    initial: AiState? = null,
    private val debounceMs: Long = 350L,
) {
    var state: AiState = initial ?: AiState(model = GeminiProtocol.normalizeModel(prefs.model))
        private set

    /** 完整密钥只留在内存私有字段，不进入 AiState / 日志 / Compose。 */
    private var apiKey: String? = null
    private var testJob: Job? = null
    private var testGeneration = 0L
    private val adJobs = HashMap<String, Job>()
    private val adTokens = HashMap<String, Any>()
    private val chapterJobs = HashMap<String, Job>()
    private val chapterTokens = HashMap<String, Any>()
    private var answerJob: Job? = null
    private var askJob: Job? = null
    private var askSeq = 0

    private fun emit(next: AiState) {
        state = next
        onChange(next)
    }

    /** 启动 IO 阶段读完 Keystore 后调用：只贴入密钥派生状态与已解码的 AI 缓存。 */
    fun restore(
        apiKey: String?,
        adRanges: Map<String, List<AdRange>> = state.adRanges,
        chapters: Map<String, List<Chapter>> = state.chapters,
    ) {
        val key = apiKey?.let { AiKeyRules.normalize(it) }
        this.apiKey = key
        emit(
            state.copy(
                configured = key != null,
                keyMask = AiKeyRules.mask(key),
                adRanges = adRanges,
                chapters = chapters,
            )
        )
    }

    // ---------- 配置 / 模型 / 连接测试 ----------
    fun saveAiKey(raw: String): Boolean {
        val key = AiKeyRules.normalize(raw)
        if (key == null) {
            toast("API Key 格式无效：不能含空格，长度需在 12–256 位之间")
            return false
        }
        if (state.keySaving) return false
        emit(state.copy(keySaving = true))
        scope.launch {
            val ok = withContext(io) { gateway.saveKey(key) }
            if (ok) {
                apiKey = key
                emit(
                    state.copy(
                        keySaving = false,
                        configured = true,
                        keyMask = AiKeyRules.mask(key),
                        testMessage = null,
                    )
                )
                toast("已保存 Gemini API Key（界面只显示末四位）")
            } else {
                emit(state.copy(keySaving = false))
                toast("保存失败：本机安全密钥库不可用")
            }
        }
        return true
    }

    fun clearAiKey() {
        testGeneration++
        testJob?.cancel()
        apiKey = null
        emit(
            state.copy(
                testing = false,
                testMessage = null,
                configured = false,
                keyMask = AiKeyRules.mask(null),
            )
        )
        scope.launch {
            withContext(io) { gateway.clearKey() }
            toast("已清除 Gemini API Key")
        }
    }

    fun applyAiModel(model: String) {
        val next = GeminiProtocol.normalizeModel(model)
        if (next == state.model) return
        prefs.model = next
        emit(state.copy(model = next, testMessage = null))
        toast("Gemini 模型已切换为 $next")
    }

    fun testAiConnection() {
        if (!state.configured) {
            toast("先保存 Gemini API Key")
            return
        }
        if (state.testing) return
        testJob?.cancel()
        val generation = ++testGeneration
        emit(state.copy(testing = true, testMessage = null))
        testJob = scope.launch {
            val result = callAi {
                gateway.generate(
                    apiKey = apiKey,
                    model = state.model,
                    prompt = GeminiPrompts.TEST_PROMPT,
                    systemInstruction = GeminiPrompts.TEST_SYSTEM,
                    connectTimeoutMs = 8_000,
                    readTimeoutMs = 20_000,
                )
            }
            // 过期任务（被 clearAiKey / 新一次测试取消）不得再改新任务的 testing / 结果。
            if (generation != testGeneration) return@launch
            emit(state.copy(testing = false))
            result.onSuccess {
                emit(state.copy(testMessage = "连接成功 · ${state.model} 可用"))
                toast("Gemini 连接成功")
            }.onFailure { error ->
                val message = error.message ?: error.javaClass.simpleName
                emit(state.copy(testMessage = "连接失败：$message"))
                toast("Gemini 连接失败：$message")
            }
        }
    }

    // ---------- 广告段语义扫描 ----------
    fun aiAdsBusy(episodeId: String): Boolean = episodeId in state.adBusyIds
    fun aiAdsError(episodeId: String): String? = state.adErrors[episodeId]

    fun scanAdsWithAi(episodeId: String) {
        if (episodeId in state.adBusyIds) return
        if (!state.configured) {
            toast("未配置 Gemini API Key，请到 设置 → AI 接口 配置")
            return
        }
        val ep = episodeInfo(episodeId) ?: return
        val lines = transcriptLines(episodeId)
        if (lines.isEmpty()) {
            toast("文字稿还没加载完成，稍后再试")
            return
        }
        val model = state.model
        emit(
            state.copy(
                adErrors = state.adErrors - episodeId,
                adBusyIds = state.adBusyIds + episodeId,
            )
        )
        val token = Any()
        adTokens[episodeId] = token
        adJobs[episodeId] = scope.launch {
            val result = callAi {
                gateway.generate(
                    apiKey = apiKey,
                    model = model,
                    prompt = GeminiPrompts.adScan(ep.title, ep.durationSec, lines),
                    jsonMode = true,
                )
            }
            // 被取消 / 新任务取代的旧任务：不改 map、不清 busy、不写结果。
            if (adTokens[episodeId] !== token) return@launch
            adTokens.remove(episodeId)
            adJobs.remove(episodeId)
            emit(state.copy(adBusyIds = state.adBusyIds - episodeId))
            result.onSuccess { raw ->
                val ranges = GeminiProtocol.parseAdRanges(raw, ep.durationSec)
                val next = if (ranges.isEmpty()) state.adRanges - episodeId else state.adRanges + (episodeId to ranges)
                prefs.adsJson = AdScan.encodeRanges(next)
                emit(state.copy(adRanges = next, adErrors = state.adErrors - episodeId))
                toast(if (ranges.isEmpty()) "AI 语义扫描完成：未发现广告区间" else "AI 已找出 ${ranges.size} 段广告/推广，可手动忽略")
            }.onFailure { error ->
                val message = error.message ?: error.javaClass.simpleName
                emit(state.copy(adErrors = state.adErrors + (episodeId to message)))
                toast("AI 扫描失败：$message")
            }
        }
    }

    // ---------- 章节生成 ----------
    fun aiChaptersBusy(episodeId: String): Boolean = episodeId in state.chapterBusyIds
    fun aiChapterError(episodeId: String): String? = state.chapterErrors[episodeId]

    fun generateAiChapters(episodeId: String) {
        if (episodeId in state.chapterBusyIds) return
        if (!state.configured) {
            toast("未配置 Gemini API Key，请到 设置 → AI 接口 配置")
            return
        }
        val ep = episodeInfo(episodeId) ?: return
        val lines = transcriptLines(episodeId)
        if (lines.isEmpty()) {
            toast("文字稿还没加载完成，稍后再试")
            return
        }
        cancelChapterLoad(episodeId)
        val model = state.model
        emit(
            state.copy(
                chapterErrors = state.chapterErrors - episodeId,
                chapterBusyIds = state.chapterBusyIds + episodeId,
            )
        )
        val token = Any()
        chapterTokens[episodeId] = token
        chapterJobs[episodeId] = scope.launch {
            val result = callAi {
                gateway.generate(
                    apiKey = apiKey,
                    model = model,
                    prompt = GeminiPrompts.chapters(ep.title, ep.durationSec, lines),
                    jsonMode = true,
                )
            }
            // 被 reset / 新任务取代的旧任务：不改 map、不清 busy、不写章节。
            if (chapterTokens[episodeId] !== token) return@launch
            chapterTokens.remove(episodeId)
            chapterJobs.remove(episodeId)
            emit(state.copy(chapterBusyIds = state.chapterBusyIds - episodeId))
            result.onSuccess { raw ->
                val chapters = GeminiProtocol.parseChapters(raw, ep.durationSec)
                if (chapters.isEmpty()) {
                    val message = "Gemini 未返回可用章节"
                    emit(state.copy(chapterErrors = state.chapterErrors + (episodeId to message)))
                    toast("AI 生成章节失败：$message")
                    return@onSuccess
                }
                val next = state.chapters + (episodeId to chapters)
                prefs.chaptersJson = AiChapterCodec.encode(next)
                emit(state.copy(chapters = next, chapterErrors = state.chapterErrors - episodeId))
                onChaptersGenerated(episodeId, chapters)
                toast("AI 已生成 ${chapters.size} 个章节")
            }.onFailure { error ->
                val message = error.message ?: error.javaClass.simpleName
                emit(state.copy(chapterErrors = state.chapterErrors + (episodeId to message)))
                toast("AI 生成章节失败：$message")
            }
        }
    }

    /** 刷新 RSS 章节前清掉该集 AI 章节、在飞任务与错误态。 */
    fun resetGeneratedChapters(episodeId: String) {
        chapterTokens.remove(episodeId)
        chapterJobs.remove(episodeId)?.cancel()
        val next = state.chapters - episodeId
        if (state.chapters.containsKey(episodeId)) {
            prefs.chaptersJson = AiChapterCodec.encode(next)
        }
        emit(
            state.copy(
                chapters = next,
                chapterBusyIds = state.chapterBusyIds - episodeId,
                chapterErrors = state.chapterErrors - episodeId,
            )
        )
    }

    // ---------- 本集问答 / 生词释义 ----------
    fun askAiNow(episodeId: String, lines: List<TranscriptLine> = transcriptLines(episodeId)) {
        if (!state.configured) {
            toast("未配置 Gemini API Key，请到 设置 → AI 接口 配置")
            return
        }
        val q = if (state.askEpisodeId == episodeId) state.askQuery.trim() else ""
        if (q.isEmpty()) {
            toast("先输入问题")
            return
        }
        if (lines.isEmpty()) {
            toast("这一集还没有可用文字稿，无法让 AI 回答")
            return
        }
        val hits = EpisodeAsk.pickContextLines(lines, q, EpisodeAsk.ASK_TOP)
        if (hits.isEmpty()) {
            toast("文字稿里没有检索到相关原话，换个关键词再试")
            return
        }
        answerJob?.cancel()
        val origin = AiAnswerState(episodeId = episodeId, question = q, loading = true)
        emit(state.copy(answer = origin))
        val model = state.model
        answerJob = scope.launch {
            val result = callAi {
                gateway.generate(
                    apiKey = apiKey,
                    model = model,
                    prompt = EpisodeAsk.buildPrompt(q, hits),
                    systemInstruction = EpisodeAsk.ASK_SYSTEM,
                )
            }
            val current = state.answer
            if (current == null || current.episodeId != episodeId || current.question != q) return@launch
            result.onSuccess { raw ->
                emit(state.copy(answer = current.copy(loading = false, answer = raw, error = "")))
            }.onFailure { error ->
                emit(state.copy(answer = current.copy(loading = false, error = error.message ?: error.javaClass.simpleName)))
            }
        }
    }

    /** 生词释义：词 + 原句 + 译文交 Gemini，返回中文释义（含词性与语境义）。 */
    suspend fun aiDefineWord(word: String, sentenceEn: String, sentenceZh: String): Result<String> {
        if (!state.configured) {
            return Result.failure(GeminiException("未配置 Gemini API Key，请到 设置 → AI 接口 配置"))
        }
        val model = state.model
        return callAi {
            val raw = gateway.generate(
                apiKey = apiKey,
                model = model,
                prompt = GeminiPrompts.wordDefinition(word, sentenceEn, sentenceZh),
                jsonMode = true,
            )
            GeminiProtocol.parseWordDefinition(raw) ?: throw GeminiException("Gemini 返回的释义无法解析")
        }
    }

    /** 统一 AI 调用边界：取消异常原样上抛，只有真实失败才进入状态更新。 */
    private suspend fun <T> callAi(block: suspend () -> T): Result<T> =
        try {
            Result.success(block())
        } catch (c: CancellationException) {
            throw c
        } catch (t: Throwable) {
            Result.failure(t)
        }

    // ---------- 本集问答本地检索（350ms 防抖） ----------
    fun resetAsk(episodeId: String) {
        if (state.askEpisodeId == episodeId) return
        askJob?.cancel()
        answerJob?.cancel()
        askSeq += 1
        emit(
            state.copy(
                askEpisodeId = episodeId,
                askQuery = "",
                askHits = emptyList(),
                askSearched = false,
                answer = null,
            )
        )
    }

    fun onAskQueryChange(episodeId: String, query: String) {
        answerJob?.cancel()
        val base = if (state.askEpisodeId != episodeId) {
            state.copy(askEpisodeId = episodeId, askHits = emptyList(), askSearched = false)
        } else {
            state
        }
        askSeq += 1
        val seq = askSeq
        askJob?.cancel()
        val next = base.copy(askQuery = query, answer = null)
        if (query.isBlank()) {
            emit(next.copy(askHits = emptyList(), askSearched = false))
            return
        }
        emit(next)
        askJob = scope.launch {
            delay(debounceMs)
            if (seq != askSeq || state.askEpisodeId != episodeId) return@launch
            val hits = askSearch(episodeId, query)
            emit(state.copy(askSearched = true, askHits = hits))
        }
    }

    fun askSearchNow(episodeId: String) {
        askSeq += 1
        askJob?.cancel()
        val base = if (state.askEpisodeId != episodeId) {
            state.copy(askEpisodeId = episodeId, askHits = emptyList())
        } else {
            state
        }
        val q = base.askQuery.trim()
        val hits = if (q.isEmpty()) emptyList() else askSearch(episodeId, q)
        emit(base.copy(askSearched = true, askHits = hits))
    }

    /** VM 销毁 / 清空数据时取消全部在飞 AI 任务。 */
    fun cancelAll() {
        testGeneration++
        testJob?.cancel()
        answerJob?.cancel()
        askJob?.cancel()
        adTokens.clear()
        adJobs.values.forEach { it.cancel() }
        adJobs.clear()
        chapterTokens.clear()
        chapterJobs.values.forEach { it.cancel() }
        chapterJobs.clear()
        emit(
            state.copy(
                testing = false,
                adBusyIds = emptySet(),
                chapterBusyIds = emptySet(),
                answer = null,
            )
        )
    }
}
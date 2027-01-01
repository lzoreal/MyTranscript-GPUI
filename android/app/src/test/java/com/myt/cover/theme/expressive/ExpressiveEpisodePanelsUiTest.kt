package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「单集正文四面板」界面验收（对应经典 EpisodePanels / AsrUi）：
 * 广告区间（状态行 / 自动跳过 / 级别 / AI 扫描 / 区间动作 / 手动标记）、Podcasting 2.0（人物 / 其他音源 / 复制直链）、
 * 本集问答（输入 / 检索 / 命中高亮行 / AI 回答加载·失败·引用）、离线语音转写（模型四态 / 本机音频 / 转写态 / 产物句数）。
 * 每个用例只挂一块面板，避免下方 item 未被 LazyColumn 组合造成的假阴性。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveEpisodePanelsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val show0 = ExpressiveDemoData.episodes().first().show
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun detail() = ExEpisodeDetail(
        id = "ep-x", show = show0, showName = show0.name, title = "第一集：开场",
        meta = "2026/11/13 · 10 分钟", hasAudio = true, hasVideo = false, isFavorite = false,
        downloaded = true, downloading = false, downloadLabel = "已下载",
        isCurrent = false, playing = false, partial = false, playLabel = "播放",
        chaptersLoading = false, chaptersEmptyChecked = false, chaptersStateText = "章节 · 0 段",
        chapterError = null, aiBusy = false, aiError = null, aiOrigin = false,
        chapters = emptyList(), lines = emptyList(), bilingual = true, description = "",
    )

    private fun ad(
        ranges: List<ExAdRange> = listOf(
            ExAdRange(55, 92, "广告", ai = false, strong = false, why = "口播提及赞助商与优惠码"),
            ExAdRange(1620, 1650, "自我推广", ai = true, strong = true, why = "订阅与周边推广"),
        ),
        autoSkip: Boolean = false,
        levelLabel: String = "广告 + 推广",
        aiBusy: Boolean = false,
        aiError: String? = null,
        aiHasResult: Boolean = false,
        aiConfigured: Boolean = true,
        markStartSec: Int? = null,
        enabled: Boolean = true,
    ) = ExAdPanel(ranges, autoSkip, levelLabel, aiBusy, aiError, aiHasResult, aiConfigured, markStartSec, enabled)

    private fun ask(
        query: String = "",
        searched: Boolean = false,
        hits: List<ExAskHit> = emptyList(),
        hasLines: Boolean = true,
        aiConfigured: Boolean = true,
        ai: ExAskAi? = null,
    ) = ExAskPanel(query, searched, hits, hasLines, aiConfigured, ai)

    private fun asr(
        modelReady: Boolean = true,
        modelError: String? = null,
        modelDownloading: Boolean = false,
        modelStage: String = "正在下载模型",
        modelFraction: Float = 0f,
        modelSizeLabel: String = "42.0 MB",
        local: Boolean = true,
        transcribing: Boolean = false,
        stage: String = "离线转写中",
        fraction: Float = 0f,
        resultCount: Int? = null,
        hasCache: Boolean = false,
        error: String? = null,
        downloadFraction: Float? = null,
        downloadedLabel: String = "38.1 MB",
        hasAudio: Boolean = true,
    ) = ExAsrPanel(
        modelReady, modelError, modelDownloading, modelStage, modelFraction, modelSizeLabel,
        local, transcribing, stage, fraction, resultCount, hasCache, error,
        downloadFraction, downloadedLabel, hasAudio,
    )

    private fun panels(
        ad: ExAdPanel? = null,
        ask: ExAskPanel? = null,
        extras: ExExtras? = null,
        asr: ExAsrPanel? = null,
    ) = ExEpisodePanels(ad = ad, ask = ask, extras = extras, asr = asr)

    private fun launch(p: ExEpisodePanels) {
        state = ExUiState(
            view = ExView.EpisodeDetail, episodes = emptyList(), episodeId = "ep-x",
            episodeReturn = ExView.Home, episodeDetail = detail(), episodePanels = p,
            nowPlayingId = null, isPlaying = false,
        )
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(
                    state = state,
                    send = { intent ->
                        intents += intent
                        if (intent == ExIntent.Back) {
                            state = state.copy(view = state.episodeReturn, episodeId = null, episodeDetail = null, episodePanels = null)
                        }
                    },
                )
            }
        }
    }

    private fun swap(p: ExEpisodePanels) {
        intents.clear()
        state = state.copy(episodePanels = p)
    }

    @Test
    fun ad_panel_lists_ranges_and_emits_actions() {
        launch(panels(ad = ad()))
        compose.onNodeWithText("广告区间").assertExists()
        compose.onNodeWithText("疑似 2 段 · 含 AI").assertExists()
        // 顶行三个开关 / 动作
        compose.onNodeWithText("自动跳过 · 关").performClick()
        assertEquals(ExIntent.ToggleAdAutoSkip, intents.last())
        compose.onNodeWithText("级别：广告 + 推广").performClick()
        assertEquals(ExIntent.CycleAdSkipLevel, intents.last())
        compose.onNodeWithText("AI 语义扫描").performClick()
        assertEquals(ExIntent.AdScanWithAi("ep-x"), intents.last())
        compose.onAllNodesWithText("需先配置 Gemini").assertCountEquals(0) // 已配置不显示提示
        // 区间卡：起止时钟 / 标签（AI + 强）/ 理由
        compose.onNodeWithText("0:55–1:32").assertExists()
        compose.onNodeWithText("广告").assertExists()
        compose.onNodeWithText("27:00–27:30").assertExists()
        compose.onNodeWithText("自我推广 · AI · 强").assertExists()
        compose.onNodeWithText("口播提及赞助商与优惠码").assertExists()
        // 区间动作：跳过这段 / 听开头（按行发各自索引）；忽略 / 移除区间
        compose.onAllNodesWithText("跳过这段").onFirst().performClick()
        assertEquals(ExIntent.AdSkipRange("ep-x", 0), intents.last())
        compose.onAllNodesWithText("跳过这段").onLast().performClick()
        assertEquals(ExIntent.AdSkipRange("ep-x", 1), intents.last())
        compose.onAllNodesWithText("听开头").onLast().performClick()
        assertEquals(ExIntent.AdJumpRange("ep-x", 1), intents.last())
        compose.onAllNodesWithText("忽略").onFirst().performClick()
        assertEquals(ExIntent.AdRemoveRange("ep-x", 0), intents.last())
        compose.onAllNodesWithContentDescription("移除区间").onLast().performClick()
        assertEquals(ExIntent.AdRemoveRange("ep-x", 1), intents.last())
        // 未在标记：给「从当前时间标记广告」
        compose.onNodeWithText("从当前时间标记广告").performClick()
        assertEquals(ExIntent.AdMarkBegin, intents.last())
    }

    @Test
    fun ad_panel_marking_ai_states_empty_and_disabled() {
        // 1) AI 已扫过且无区间 + 正在标记
        launch(panels(ad = ad(ranges = emptyList(), aiHasResult = true, markStartSec = 61)))
        compose.onNodeWithText("AI 未发现广告段").assertExists()
        compose.onNodeWithText("AI 重新扫描").performClick()
        assertEquals(ExIntent.AdScanWithAi("ep-x"), intents.last())
        compose.onNodeWithText("未发现明显广告").assertExists()
        compose.onAllNodesWithText("跳过这段").assertCountEquals(0)
        compose.onAllNodesWithText("从当前时间标记广告").assertCountEquals(0)
        compose.onNodeWithText("起点 1:01").assertExists()
        compose.onNodeWithText("到此为止").performClick()
        assertEquals(ExIntent.AdMarkFinish, intents.last())
        compose.onNodeWithText("取消").performClick()
        assertEquals(ExIntent.AdMarkCancel, intents.last())

        // 2) 自动跳过开 + AI 忙碌 + 报错 + 未配置 + 不可播
        swap(
            panels(
                ad = ad(
                    ranges = listOf(ExAdRange(10, 20, "寒暄", ai = false, strong = false, why = "开场客套")),
                    autoSkip = true, aiBusy = true, aiError = "配额不足", aiConfigured = false, enabled = false,
                )
            )
        )
        compose.onNodeWithText("自动跳过 · 开").assertExists()
        // AI 忙碌时状态行让位给进度文案，不写「疑似 N 段」
        compose.onNodeWithText("正在用 AI 分析…").assertExists()
        compose.onAllNodesWithText("疑似 1 段").assertCountEquals(0)
        compose.onNodeWithText("需先配置 Gemini").assertExists()
        compose.onNodeWithText("AI 扫描失败：配额不足").assertExists()
        intents.clear()
        compose.onNodeWithText("AI 扫描中…").performClick() // 忙碌时不发扫描
        compose.onNodeWithText("跳过这段").performClick() // 不可播时不发跳过
        compose.onNodeWithText("听开头").performClick()
        assertTrue(intents.isEmpty())
    }

    @Test
    fun extras_panel_persons_alternates_and_copy_link() {
        launch(
            panels(
                extras = ExExtras(
                    persons = listOf(
                        ExPerson("Tom Holland", "主持 · The Rest Is History"),
                        ExPerson("未具名", ""),
                    ),
                    alternates = listOf(
                        ExAlternate("Video edition", "视频 · video/mp4 · 774.4 MB", "https://example.invalid/v.mp4"),
                        ExAlternate("未命名音源", "音频", ""),
                    ),
                )
            )
        )
        compose.onNodeWithText("谁在这集里").assertExists()
        compose.onNodeWithText("2 位").assertExists()
        compose.onNodeWithText("Tom Holland").assertExists()
        compose.onNodeWithText("主持 · The Rest Is History").assertExists()
        compose.onNodeWithText("未具名").assertExists()
        // 无副标题的人物不占一行
        compose.onAllNodesWithText("主持 · The Rest Is History").assertCountEquals(1)
        compose.onNodeWithText("这一集的其他音源").assertExists()
        compose.onNodeWithText("2 个").assertExists()
        compose.onNodeWithText("Video edition").assertExists()
        compose.onNodeWithText("视频 · video/mp4 · 774.4 MB").assertExists()
        compose.onNodeWithText("未命名音源").assertExists()
        // 有直链：写剪贴板并上报 ok
        compose.onAllNodesWithText("复制直链").onFirst().performClick()
        val hit = intents.last() as ExIntent.CopyAlternateLink
        assertEquals("https://example.invalid/v.mp4", hit.uri)
        assertTrue(hit.ok)
        // 空直链：不写剪贴板，上报失败
        compose.onAllNodesWithText("复制直链").onLast().performClick()
        val miss = intents.last() as ExIntent.CopyAlternateLink
        assertEquals("", miss.uri)
        assertFalse(miss.ok)
    }

    @Test
    fun ask_panel_query_hits_highlight_and_actions() {
        val hit = ExAskHit(1687.0, "28:07", "The amount of dinner plates that I have to suddenly put down.", "我突然得放下多少餐盘。")
        launch(panels(ask = ask(query = "plate", searched = true, hits = listOf(hit))))
        compose.onNodeWithText("本集问答").assertExists()
        compose.onNodeWithText("plate").assertExists()
        compose.onAllNodesWithText("问这一集").assertCountEquals(0) // 有词时不显示占位
        // 改词 / 清空 / 检索 / AI 回答
        compose.onNodeWithContentDescription("问这一集").performTextReplacement("plates")
        assertEquals(ExIntent.AskQueryChange("ep-x", "plates"), intents.last())
        compose.onNodeWithContentDescription("清除提问").performClick()
        assertEquals(ExIntent.AskQueryChange("ep-x", ""), intents.last())
        compose.onNodeWithText("检索原话").performClick()
        assertEquals(ExIntent.AskSearchNow("ep-x"), intents.last())
        compose.onNodeWithText("AI 回答").performClick()
        assertEquals(ExIntent.AskAiNow("ep-x"), intents.last())
        // 命中行：计数 + 时钟 + 原文 + 译文，点行跳到命中原话
        compose.onNodeWithText("命中 1 条").assertExists()
        compose.onNodeWithText("28:07").assertExists()
        compose.onNodeWithText(hit.text).assertExists()
        compose.onNodeWithText("我突然得放下多少餐盘。").assertExists()
        compose.onNodeWithText(hit.text).performClick()
        assertEquals(ExIntent.AskJump("ep-x", 1687.0), intents.last())
    }

    @Test
    fun ask_panel_ai_loading_error_citations_and_empty_states() {
        val hit = ExAskHit(1687.0, "28:07", "plates line", "盘子。")
        // 1) AI 加载中
        launch(panels(ask = ask(query = "plate", searched = true, hits = listOf(hit), ai = ExAskAi("谁下了命令？", loading = true, error = "", answer = "", citations = emptyList()))))
        compose.onNodeWithText("AI 回答 · 谁下了命令？").assertExists()
        compose.onNodeWithText("正在组织回答…").assertExists()
        compose.onNodeWithText("AI 回答中…").assertExists()
        intents.clear()
        compose.onNodeWithText("AI 回答中…").performClick() // 加载中不重复发
        compose.onAllNodesWithText("跳到 28:07").assertCountEquals(0)
        assertTrue(intents.isEmpty())

        // 2) AI 失败
        swap(panels(ask = ask(query = "plate", searched = true, hits = listOf(hit), ai = ExAskAi("谁下了命令？", loading = false, error = "配额不足", answer = "", citations = emptyList()))))
        compose.onNodeWithText("AI 回答失败：配额不足").assertExists()
        compose.onNodeWithText("AI 回答").performClick()
        assertEquals(ExIntent.AskAiNow("ep-x"), intents.last())

        // 3) AI 回答 + 引用跳转
        swap(
            panels(
                ask = ask(
                    query = "plate", searched = true, hits = listOf(hit),
                    ai = ExAskAi(
                        question = "谁下了命令？", loading = false, error = "",
                        answer = "节目里原话是：「The amount of dinner plates」[28:07]",
                        citations = listOf(ExAskCitation("28:07", 1687.0), ExAskCitation("1:02:05", 3725.0)),
                    ),
                )
            )
        )
        compose.onNodeWithText("节目里原话是：「The amount of dinner plates」[28:07]").assertExists()
        compose.onNodeWithText("引用").assertExists()
        compose.onNodeWithText("跳到 28:07").performClick()
        assertEquals(ExIntent.AskJump("ep-x", 1687.0), intents.last())
        compose.onNodeWithText("跳到 1:02:05").performClick()
        assertEquals(ExIntent.AskJump("ep-x", 3725.0), intents.last())

        // 4) 已检索但无命中
        swap(panels(ask = ask(query = "zzz", searched = true, hits = emptyList())))
        compose.onNodeWithText("没有找到相关原话").assertExists()
        compose.onAllNodesWithText("命中 0 条").assertCountEquals(0)

        // 5) 未检索：不显示命中区
        swap(panels(ask = ask(query = "zzz", searched = false, hits = emptyList())))
        compose.onAllNodesWithText("没有找到相关原话").assertCountEquals(0)
        compose.onAllNodesWithText("命中 0 条").assertCountEquals(0)
        compose.onNodeWithText("zzz").assertExists()

        // 6) 文字稿未加载 + 未配置：只给配置提示（提示位只放一条）+ 未加载行
        swap(panels(ask = ask(query = "", searched = false, hits = emptyList(), hasLines = false, aiConfigured = false)))
        compose.onNodeWithText("问这一集").assertExists() // 占位
        compose.onNodeWithText("需先配置 Gemini").assertExists()
        compose.onAllNodesWithText("文字稿加载后可用").assertCountEquals(0)
        compose.onNodeWithText("文字稿尚未加载").assertExists()
        compose.onAllNodesWithContentDescription("清除提问").assertCountEquals(0)
        compose.onNodeWithText("AI 回答").performClick()
        assertEquals(ExIntent.AskAiNow("ep-x"), intents.last())

        // 7) 已配置但文字稿未加载：提示位换成「文字稿加载后可用」
        swap(panels(ask = ask(query = "", searched = false, hits = emptyList(), hasLines = false, aiConfigured = true)))
        compose.onNodeWithText("文字稿加载后可用").assertExists()
        compose.onAllNodesWithText("需先配置 Gemini").assertCountEquals(0)
        compose.onNodeWithText("文字稿尚未加载").assertExists()
    }

    @Test
    fun asr_panel_model_download_and_error_states() {
        // 1) 未下载：下载离线模型 + 约 42 MB
        launch(panels(asr = asr(modelReady = false)))
        compose.onNodeWithText("离线语音转写").assertExists()
        compose.onAllNodesWithText("已就绪 · 42.0 MB").assertCountEquals(0)
        compose.onNodeWithText("下载离线模型").performClick()
        assertEquals(ExIntent.DownloadAsrModel, intents.last())
        compose.onNodeWithText("约 42 MB").assertExists()

        // 2) 上次失败：重试文案 + 失败原因
        swap(panels(asr = asr(modelReady = false, modelError = "网络超时")))
        compose.onNodeWithText("上次下载失败：网络超时").assertExists()
        compose.onNodeWithText("重试下载模型").performClick()
        assertEquals(ExIntent.DownloadAsrModel, intents.last())

        // 3) 下载中：阶段 + 进度 + 暂停
        swap(panels(asr = asr(modelReady = false, modelDownloading = true, modelStage = "正在解压模型", modelFraction = 0.4f)))
        compose.onNodeWithText("正在解压模型 · 40%").assertExists()
        compose.onNodeWithText("暂停下载").performClick()
        assertEquals(ExIntent.CancelAsrModelDownload, intents.last())
        compose.onAllNodesWithText("下载离线模型").assertCountEquals(0)
    }

    @Test
    fun asr_panel_ready_local_and_transcribe_states() {
        // 1) 模型就绪 + 本集音频下载中
        launch(panels(asr = asr(local = false, downloadFraction = 0.35f)))
        compose.onNodeWithText("已就绪 · 42.0 MB").assertExists()
        compose.onNodeWithText("下载本集音频 35%").assertExists()
        compose.onAllNodesWithText("需先下载本集音频").assertCountEquals(0)

        // 2) 未下载且没在下载：需先下载本集音频 + 下载入口
        swap(panels(asr = asr(local = false, downloadFraction = null)))
        compose.onNodeWithText("需先下载本集音频").assertExists()
        compose.onNodeWithText("下载本集音频").performClick()
        assertEquals(ExIntent.DownloadEpisode("ep-x"), intents.last())

        // 3) 没有可下载音频：文案换掉且点了不发
        swap(panels(asr = asr(local = false, hasAudio = false)))
        intents.clear()
        compose.onNodeWithText("本集没有可下载音频").performClick()
        assertTrue(intents.isEmpty())

        // 4) 转写中：阶段 + 进度 + 取消
        swap(panels(asr = asr(transcribing = true, stage = "正在识别第 2 段", fraction = 0.5f)))
        compose.onNodeWithText("正在识别第 2 段 · 50%").assertExists()
        compose.onNodeWithText("取消转写").performClick()
        assertEquals(ExIntent.CancelTranscribe("ep-x"), intents.last())
        compose.onAllNodesWithText("离线转写本集").assertCountEquals(0)

        // 5) 已生成本地文字稿（句数）+ 上次失败：重新转写
        swap(panels(asr = asr(resultCount = 12, hasCache = true, error = "识别失败")))
        compose.onNodeWithText("已生成 · 12 句").assertExists()
        compose.onNodeWithText("上次转写失败：识别失败").assertExists()
        compose.onNodeWithText("重新转写").performClick()
        assertEquals(ExIntent.TranscribeOffline("ep-x"), intents.last())

        // 6) 只有离线缓存没有句数：已有离线文字稿
        swap(panels(asr = asr(hasCache = true)))
        compose.onNodeWithText("已有离线文字稿").assertExists()
        compose.onNodeWithText("重新转写").performClick()
        assertEquals(ExIntent.TranscribeOffline("ep-x"), intents.last())

        // 7) 就绪且已下载、无产物：已下载 · 大小 + 离线转写本集
        swap(panels(asr = asr()))
        compose.onNodeWithText("已下载 · 38.1 MB").assertExists()
        compose.onAllNodesWithText("上次转写失败", substring = true).assertCountEquals(0)
        compose.onNodeWithText("离线转写本集").performClick()
        assertEquals(ExIntent.TranscribeOffline("ep-x"), intents.last())
    }
}
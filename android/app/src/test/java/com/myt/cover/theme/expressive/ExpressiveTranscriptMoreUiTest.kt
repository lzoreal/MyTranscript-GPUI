package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.myt.cover.reader.Intensive
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「字幕页更多浮层 / 精听四步 / 复读」界面验收（对应经典 ReaderScreen moreSheet / exportSheet /
 * askSheet / adSheet / asrSheet + IntensivePanel + BlindHint + RepeatStatusRow）：
 * - 字幕页 chips 行「更多」入口 → OpenTrMore；
 * - 更多浮层：阅读 / 本集文字稿 / 学习工具 / 离线四组行，逐行发对应意图；已开启项显示「进行中 / 已开启 / 剩 N 遍」；
 * - 导出文字稿浮层：SRT 字幕 / JSON 数据（有稿显示扩展名、空稿不显示）；
 * - 本集三面板子浮层：本集问答（问这一集 / 检索原话）、广告区间（有面板 / 空稿提示）、离线转写；
 * - 精听四步面板：标题 + done/4 + 本集笔记 + 重来 / 收起 + 提示行 + 四步芯片 + 第 4 步复述输入与存为笔记；盲听中提示；
 * - 复读状态行：区间 + 剩余遍数 + 停止复读。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveTranscriptMoreUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun base(
        sheets: ExSheet = ExSheet.None,
        excerpts: List<ExExcerptItem> = emptyList(),
        intensive: ExIntensive? = null,
        repeat: ExRepeat? = null,
        readerPanels: ExEpisodePanels? = null,
        readerFontSp: Float = 17f,
        trLookup: Boolean = false,
        trFocus: Boolean = false,
        trWordMode: Boolean = true,
        episodes: List<ExEpisode> = eps,
        nowPlayingId: String? = "ep-0",
    ) = ExUiState(
        view = ExView.Transcript,
        sheet = sheets,
        episodes = episodes,
        queue = episodes.take(3),
        nowPlayingId = nowPlayingId,
        positionMs = 28_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
        excerpts = excerpts,
        readerFontSp = readerFontSp,
        trFocus = trFocus,
        trLookup = trLookup,
        trWordMode = trWordMode,
        intensive = intensive,
        repeat = repeat,
        readerPanels = readerPanels,
    )

    /** 只记录意图 + 仅落盘会改变可见内容的几类（关闭浮层 / 查词开关 / 复述输入），其余保持浮层不收起便于连续点按。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None)
        is ExIntent.SetTrLookup -> s.copy(trLookup = i.on)
        is ExIntent.SetIntensiveNote -> s.copy(intensive = s.intensive?.copy(note = i.text))
        else -> s
    }

    private fun launch(initial: ExUiState) {
        state = initial
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(
                    state = state,
                    send = { intent ->
                        intents += intent
                        state = reduce(state, intent)
                    },
                )
            }
        }
    }

    private fun swap(next: ExUiState) {
        intents.clear()
        state = next
    }

    /* ------------------------------------------------------------ 「更多」入口与浮层 */

    @Test
    fun notes_module_off_hides_excerpt_rows_in_reader_more() {
        launch(base(sheets = ExSheet.ReaderMore).copy(moduleNotes = false))
        compose.onNodeWithText("本集问答").assertExists()
        compose.onNodeWithText("广告区间").assertExists()
        compose.onNodeWithText("摘录当前句").assertDoesNotExist()
        compose.onNodeWithText("打开摘录本").assertDoesNotExist()
    }

    @Test
    fun more_entry_opens_reader_more_and_every_row_sends_its_intent() {
        launch(base())
        // 普通模式：一级页面只留顶栏「更多」图标；逐词/查词/查找都收进浮层
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onAllNodesWithText("查找").assertCountEquals(0)
        compose.onNodeWithContentDescription("更多").performClick()
        assertEquals(ExIntent.OpenTrMore, intents.last())

        val excerpt = ExExcerptItem(
            id = "ex-1",
            episodeId = "ep-0",
            range = "0:28–0:41",
            text = "I think that's the part that people don't see from the outside.",
            source = "单集 · 节目",
            startSec = 28.0,
        )
        swap(base(sheets = ExSheet.ReaderMore, excerpts = listOf(excerpt), readerFontSp = 17f))

        // 四组标题 + 各行标签 / 右值
        // 浮层标题只有一处；底部不再有「更多」文字芯片
        compose.onAllNodesWithText("更多").assertCountEquals(1)
        compose.onNodeWithText("阅读").assertExists()
        // 译文相关：双语译文（开关）+ 译文排版（上下对照 / 仅译文），不再出现互相矛盾的「字幕原文 / 字幕译文」
        compose.onNodeWithText("双语译文").assertExists()
        compose.onNodeWithText("译文排版").assertExists()
        compose.onNodeWithText("上下对照").assertExists()
        compose.onNodeWithText("译文排版").performClick()
        assertEquals(ExIntent.SetTrLang(ExTrLang.Zh), intents.last())
        intents.clear()
        compose.onNodeWithText("双语译文").performClick()
        assertEquals(ExIntent.SetBilingual(false), intents.last())
        intents.clear()
        compose.onNodeWithText("逐词高亮").assertExists()
        compose.onNodeWithText("逐词").assertExists()
        compose.onNodeWithText("本集内查找").assertExists()
        compose.onNodeWithText("阅读设置").assertExists()
        compose.onNodeWithText("17 pt").assertExists()
        compose.onNodeWithText("本集文字稿").assertExists()
        compose.onNodeWithText("复制全文").assertExists()
        compose.onAllNodesWithText("当前没有可复制的文字稿").assertCountEquals(0)
        compose.onNodeWithText("导出文字稿").assertExists()
        compose.onNodeWithText("SRT / JSON").assertExists()
        compose.onNodeWithText("重新加载文字稿").assertExists()
        compose.onNodeWithText("学习工具").assertExists()
        compose.onNodeWithText("精听模式").assertExists()
        compose.onNodeWithText("查词模式").assertExists()
        compose.onNodeWithText("复读当前句").assertExists()
        compose.onNodeWithText("本集问答").assertExists()
        compose.onNodeWithText("广告区间").assertExists()
        compose.onNodeWithText("摘录当前句").assertExists()
        compose.onNodeWithText("1 条").assertExists()
        compose.onNodeWithText("打开摘录本").assertExists()
        compose.onNodeWithText("离线").assertExists()
        compose.onNodeWithText("离线转写（Vosk）").assertExists()

        compose.onNodeWithText("阅读设置").performClick()
        assertEquals(ExIntent.OpenReaderStyle, intents.last())
        intents.clear()

        compose.onNodeWithText("复制全文").performClick()
        assertEquals(ExIntent.CopyTranscript, intents.last())

        compose.onNodeWithText("导出文字稿").performClick()
        assertEquals(ExIntent.OpenTrExport, intents.last())

        compose.onNodeWithText("重新加载文字稿").performClick()
        assertEquals(ExIntent.ReloadTranscript, intents.last())

        compose.onNodeWithText("精听模式").performScrollTo().performClick()
        assertEquals(ExIntent.ToggleIntensive, intents.last())

        compose.onNodeWithText("本集问答").performScrollTo().performClick()
        assertEquals(ExIntent.OpenTrAsk, intents.last())

        compose.onNodeWithText("广告区间").performScrollTo().performClick()
        assertEquals(ExIntent.OpenTrAd, intents.last())

        compose.onNodeWithText("摘录当前句").performScrollTo().performClick()
        assertEquals(ExIntent.CaptureExcerpt, intents.last())

        compose.onNodeWithText("打开摘录本").performScrollTo().performClick()
        assertEquals(ExIntent.OpenNotesAt(ExNoteTab.Excerpts), intents.last())

        compose.onNodeWithText("离线转写（Vosk）").performScrollTo().performClick()
        assertEquals(ExIntent.OpenTrAsr, intents.last())

        // 查词模式：发 SetTrLookup(true) 后关闭浮层
        intents.clear()
        compose.onNodeWithText("查词模式").performScrollTo().performClick()
        assertEquals(listOf(ExIntent.SetTrLookup(true), ExIntent.CloseSheet), intents.toList())

        // 逐词高亮：切换并关闭浮层
        swap(base(sheets = ExSheet.ReaderMore, trWordMode = true))
        compose.waitForIdle()
        compose.onNodeWithText("逐词高亮").assertExists()
        compose.onNodeWithText("逐词高亮").performScrollTo().performClick()
        assertEquals(listOf(ExIntent.SetTrWordMode(false), ExIntent.CloseSheet), intents.toList())
        intents.clear()

        // 译文排版一行：选中态跟随 state.trLang，点选发送 SetTrLang（不收起浮层）
        swap(base(sheets = ExSheet.ReaderMore).copy(trLang = ExTrLang.Zh))
        compose.waitForIdle()
        compose.onNodeWithText("仅译文").assertExists()
        compose.onNodeWithText("译文排版").performScrollTo().performClick()
        assertEquals(ExIntent.SetTrLang(ExTrLang.En), intents.last())
        intents.clear()
        // 本次 reduce 不改 trLang，再点同一行仍从 state.trLang=Zh 起算，依旧发 En（幂等）
        compose.onNodeWithText("译文排版").performScrollTo().performClick()
        assertEquals(ExIntent.SetTrLang(ExTrLang.En), intents.last())
        intents.clear()

        // 本集内查找：收起浮层并打开查找栏
        swap(base(sheets = ExSheet.ReaderMore))
        compose.waitForIdle()
        compose.onNodeWithText("本集内查找").assertExists()
        compose.onNodeWithText("本集内查找").performScrollTo().performClick()
        assertEquals(listOf(ExIntent.CloseSheet, ExIntent.OpenTrSearch), intents.toList())

        // 复读当前句：发 ToggleRepeat
        swap(base(sheets = ExSheet.ReaderMore))
        compose.onNodeWithText("复读当前句").performScrollTo().performClick()
        assertEquals(ExIntent.ToggleRepeat, intents.last())

        // 关闭圆键
        compose.onNodeWithContentDescription("关闭更多").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
    }

    @Test
    fun more_sheet_reflects_running_intensive_lookup_and_repeat() {
        launch(
            base(
                sheets = ExSheet.ReaderMore,
                intensive = ExIntensive(steps = listOf(true, false, false, false), blind = true),
                repeat = ExRepeat(1651.0, 1661.0, 3),
                trLookup = true,
            )
        )
        compose.onNodeWithText("收起精听模式").assertExists()
        compose.onNodeWithText("进行中").assertExists()
        // 「退出查词」在浮层行与底下 chips 行各一处；点浮层行（后渲染）
        compose.onAllNodesWithText("退出查词").assertCountEquals(2)
        compose.onNodeWithText("已开启").assertExists()
        compose.onNodeWithText("剩 3 遍").assertExists()
        // 「停止复读」在浮层行与底下复读状态行各一处；点浮层行（后渲染）
        compose.onAllNodesWithText("停止复读").assertCountEquals(2)

        compose.onNodeWithText("收起精听模式").performClick()
        assertEquals(ExIntent.ToggleIntensive, intents.last())
        intents.clear()
        compose.onAllNodesWithText("停止复读")[1].performClick()
        assertEquals(ExIntent.ToggleRepeat, intents.last())
        intents.clear()
        // 查词开关会关闭浮层，放最后点
        compose.onAllNodesWithText("退出查词")[1].performClick()
        assertEquals(listOf(ExIntent.SetTrLookup(false), ExIntent.CloseSheet), intents.toList())
    }

    /* ------------------------------------------------------------ 导出文字稿浮层 */

    @Test
    fun export_sheet_offers_srt_and_json_only_when_transcript_has_lines() {
        launch(base(sheets = ExSheet.ReaderExport))
        compose.onNodeWithText("导出文字稿").assertExists()
        compose.onNodeWithText("选择格式").assertExists()
        compose.onNodeWithText("SRT 字幕").assertExists()
        compose.onNodeWithText(".srt").assertExists()
        compose.onNodeWithText("JSON 数据").assertExists()
        compose.onNodeWithText(".json").assertExists()

        compose.onNodeWithText("SRT 字幕").performClick()
        assertEquals(ExIntent.ExportTranscript(true), intents.last())
        compose.onNodeWithText("JSON 数据").performClick()
        assertEquals(ExIntent.ExportTranscript(false), intents.last())
        compose.onNodeWithContentDescription("关闭导出").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())

        // 空稿：只留格式行，不显示扩展名（点按仍由桥接 toast，不发导出）
        swap(base(sheets = ExSheet.ReaderExport, episodes = eps.map { if (it.id == "ep-0") it.copy(transcript = emptyList()) else it }))
        compose.onNodeWithText("SRT 字幕").assertExists()
        compose.onNodeWithText("JSON 数据").assertExists()
        compose.onAllNodesWithText(".srt").assertCountEquals(0)
        compose.onAllNodesWithText(".json").assertCountEquals(0)
        compose.onAllNodesWithText("当前没有可导出的文字稿").assertCountEquals(2)
    }

    /* ------------------------------------------------------------ 本集三面板子浮层 */

    @Test
    fun reader_ask_sheet_hosts_episode_ask_panel_and_forwards_intents() {
        val panels = ExEpisodePanels(
            ask = ExAskPanel(query = "", searched = false, hits = emptyList(), hasLines = true, aiConfigured = false, ai = null),
        )
        launch(base(sheets = ExSheet.ReaderAsk, readerPanels = panels))
        // 浮层标题 + 面板标题各一处
        compose.onAllNodesWithText("本集问答").assertCountEquals(2)
        compose.onNodeWithContentDescription("问这一集").assertExists()
        compose.onNodeWithText("检索原话").performClick()
        assertEquals(ExIntent.AskSearchNow("ep-0"), intents.last())
        compose.onNodeWithContentDescription("关闭本集问答").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
    }

    @Test
    fun reader_ad_sheet_shows_scanner_or_empty_transcript_hint() {
        val ad = ExAdPanel(
            ranges = emptyList(),
            autoSkip = false,
            levelLabel = "仅广告",
            aiBusy = false,
            aiError = null,
            aiHasResult = false,
            aiConfigured = false,
            markStartSec = null,
            enabled = true,
        )
        launch(base(sheets = ExSheet.ReaderAd, readerPanels = ExEpisodePanels(ad = ad)))
        compose.onAllNodesWithText("广告区间").assertCountEquals(2)
        compose.onNodeWithText("未发现广告段").assertExists()
        compose.onNodeWithText("自动跳过 · 关").assertExists()
        compose.onNodeWithText("级别：仅广告").performClick()
        assertEquals(ExIntent.CycleAdSkipLevel, intents.last())
        compose.onNodeWithContentDescription("关闭广告区间").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())

        // 空稿（没有面板数据）：显示提示文案
        swap(base(sheets = ExSheet.ReaderAd, readerPanels = null))
        compose.onAllNodesWithText("广告区间").assertCountEquals(1)
        compose.onNodeWithText("这一集还没有加载文字稿，暂时无法按文本扫描广告区间。").assertExists()
    }

    @Test
    fun reader_asr_sheet_hosts_offline_transcription_panel() {
        val asr = ExAsrPanel(
            modelReady = false,
            modelError = null,
            modelDownloading = false,
            modelStage = "",
            modelFraction = 0f,
            modelSizeLabel = "",
            local = false,
            transcribing = false,
            stage = "",
            fraction = 0f,
            resultCount = null,
            hasCache = false,
            error = null,
            downloadFraction = null,
            downloadedLabel = "",
            hasAudio = true,
        )
        launch(base(sheets = ExSheet.ReaderAsr, readerPanels = ExEpisodePanels(asr = asr)))
        compose.onNodeWithText("离线转写（Vosk）").assertExists()
        compose.onNodeWithText("离线语音转写").assertExists()
        compose.onNodeWithContentDescription("关闭离线转写").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
    }

    /* ------------------------------------------------------------ 精听四步 */

    @Test
    fun intensive_panel_shows_progress_hint_steps_and_actions() {
        val none = listOf(false, false, false, false)
        launch(base(intensive = ExIntensive(steps = none, blind = false)))
        compose.onNodeWithText("精听四步").assertExists()
        compose.onNodeWithText("0/4").assertExists()
        compose.onNodeWithText(Intensive.hint(none)).assertExists()
        compose.onNodeWithText("1 ${Intensive.NAMES[0]}").assertExists()
        compose.onNodeWithText("2 ${Intensive.NAMES[1]}").performClick()
        assertEquals(ExIntent.IntensiveStep(1), intents.last())
        compose.onNodeWithText("3 ${Intensive.NAMES[2]}").assertExists()
        compose.onNodeWithText("4 ${Intensive.NAMES[3]}").assertExists()
        // 第 4 步未完成：不出现复述输入与存为笔记
        compose.onAllNodesWithContentDescription("复述这一句").assertCountEquals(0)
        compose.onAllNodesWithText("存为笔记").assertCountEquals(0)

        compose.onNodeWithText("重来").performClick()
        assertEquals(ExIntent.ResetIntensive, intents.last())
        compose.onNodeWithText("收起").performClick()
        assertEquals(ExIntent.CollapseIntensive, intents.last())
    }

    @Test
    fun intensive_panel_counts_done_shows_blind_hint_and_empty_transcript_hint() {
        val steps = listOf(true, true, false, false)
        launch(
            base(
                intensive = ExIntensive(steps = steps, episodeNotes = 2, blind = true),
            )
        )
        compose.onNodeWithText("2/4").assertExists()
        compose.onNodeWithText("本集笔记 2 条").assertExists()
        compose.onNodeWithText(Intensive.hint(steps)).assertExists()
        compose.onNodeWithText("盲听中").assertExists()
        // 收起态不渲染面板与盲听提示
        swap(base(intensive = null))
        compose.onAllNodesWithText("精听四步").assertCountEquals(0)
        compose.onAllNodesWithText("盲听中").assertCountEquals(0)
        // 空稿：提示行换成「文字稿尚未加载。」
        swap(
            base(
                intensive = ExIntensive(steps = listOf(true, false, false, false), blind = true),
                episodes = eps.map { if (it.id == "ep-0") it.copy(transcript = emptyList()) else it },
            )
        )
        compose.onNodeWithText("文字稿尚未加载。").assertExists()
        assertEquals(1, compose.onAllNodesWithText("盲听中").fetchSemanticsNodes().size)
    }

    @Test
    fun intensive_fourth_step_offers_recap_input_and_save_note() {
        launch(
            base(
                intensive = ExIntensive(
                    steps = listOf(true, true, true, true),
                    note = "",
                    episodeNotes = 0,
                    blind = false,
                )
            )
        )
        compose.onNodeWithText("4/4").assertExists()
        compose.onNodeWithText("复述这一句…").assertExists()
        compose.onNodeWithContentDescription("复述这一句").performTextInput("盘子那一段是转折")
        assertEquals(ExIntent.SetIntensiveNote("盘子那一段是转折"), intents.last())
        compose.waitForIdle()
        compose.onNodeWithText("复述这一句…").assertDoesNotExist()
        compose.onNodeWithText("存为笔记").performClick()
        assertEquals(ExIntent.SaveIntensiveNote, intents.last())
    }

    /* ------------------------------------------------------------ 复读状态行 */

    @Test
    fun repeat_row_shows_range_left_count_and_stop() {
        launch(base(repeat = ExRepeat(startSec = 1651.0, endSec = 1661.0, left = 3)))
        compose.onNodeWithText("复读中 27:31–27:41 · 剩 3 遍").assertExists()
        compose.onNodeWithText("停止复读").performClick()
        assertEquals(ExIntent.StopRepeat, intents.last())

        swap(base(repeat = null))
        compose.onAllNodesWithText("复读中", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("停止复读").assertCountEquals(0)
    }

    /* ------------------------------------------------------------ 守卫：实时识别 / 专注模式不渲染更多内的常驻件 */

    @Test
    fun focus_mode_hides_more_chip_and_repeat_row_stays_inside_normal_view() {
        launch(base(trFocus = true, intensive = ExIntensive(blind = true), repeat = ExRepeat(1651.0, 1661.0, 3)))
        compose.onAllNodesWithText("更多").assertCountEquals(0)
        compose.onAllNodesWithText("精听四步").assertCountEquals(0)
        compose.onAllNodesWithText("复读中", substring = true).assertCountEquals(0)
    }
}
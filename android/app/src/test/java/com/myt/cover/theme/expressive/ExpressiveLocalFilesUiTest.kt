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
 * 表现力主题「本地文件」界面验收：全部功能入口 / 空态与批转写按钮禁用 / 列表行（首两字封面、时长·状态、移除）/
 * 导入方式浮层 / 链接导入输入、错误、下载中 / 批量转写进度 / 录音浮层（计时、实时转写、仅录音、保存中）。
 * 全部用例保持 isPlaying=false；系统选择器与麦克风授权由宿主负责，这里只验意图。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveLocalFilesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun files() = listOf(
        ExLocalFile("local-1", "TE", "TED Radio Hour 访谈.mp3", "42 分钟 · 已转写", active = false, done = true),
        ExLocalFile("local-2", "AI", "ai 访谈 第 3 期.m4a", "18 分钟 · 转写中…", active = true, done = false),
        ExLocalFile("local-3", "N", "noise.wav", "0 分钟 · 待转写", active = false, done = false),
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenLocalFiles -> s.copy(view = ExView.LocalFiles, sheet = ExSheet.None)
        // 只把「链接导入」的浮层态落下来（后面要靠它验输入、错误、下载中）；其余动作只记意图不动状态
        ExIntent.OpenLocalLinkSheet -> s.copy(localSheet = ExLocalSheet.Link, localLinkInput = "", localLinkError = null)
        ExIntent.CloseLocalSheet -> s.copy(localSheet = ExLocalSheet.None)
        is ExIntent.SetLocalLinkInput -> s.copy(localLinkInput = i.text, localLinkError = null)
        ExIntent.PickLocalAudio, ExIntent.StartRecording -> s.copy(localSheet = ExLocalSheet.None)
        ExIntent.CancelRecording -> s.copy(localRecording = false)
        ExIntent.Back -> if (s.localSheet != ExLocalSheet.None) {
            s.copy(localSheet = ExLocalSheet.None)
        } else {
            s.copy(view = ExView.Home)
        }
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

    @Test
    fun features_entry_opens_local_files_empty_state_and_disables_batch() {
        launch(ExUiState(view = ExView.Home, sheet = ExSheet.Features, episodes = eps, nowPlayingId = eps[0].id))
        compose.onNodeWithText("本地文件").performScrollTo().performClick()
        assertEquals(ExIntent.OpenLocalFiles, intents.last())
        assertEquals(ExView.LocalFiles, state.view)
        // 页头标题只此一处（Sheet 已关）
        compose.onAllNodesWithText("本地文件").assertCountEquals(1)
        compose.onNodeWithText("还没有导入本地文件").assertExists()
        compose.onNodeWithText("导入音频").assertExists()
        compose.onNodeWithText("批量转写").assertExists()
        // 没有文件也不在转写：批量转写按钮禁用，点了不发意图
        val before = intents.size
        compose.onNodeWithText("批量转写").performClick()
        assertEquals(before, intents.size)
        assertTrue(intents.none { it == ExIntent.ToggleBatchTranscribe })
    }

    @Test
    fun rows_show_initials_sub_state_and_actions_emit() {
        launch(ExUiState(view = ExView.LocalFiles, localFiles = files()))
        // 行内容：首两字封面、名称、时长 · 状态
        compose.onNodeWithText("TE").assertExists()
        compose.onNodeWithText("TED Radio Hour 访谈.mp3").assertExists()
        compose.onNodeWithText("42 分钟 · 已转写").assertExists()
        compose.onNodeWithText("AI").assertExists()
        compose.onNodeWithText("18 分钟 · 转写中…").assertExists()
        compose.onNodeWithText("N").assertExists()
        compose.onNodeWithText("0 分钟 · 待转写").assertExists()
        compose.onAllNodesWithContentDescription("移除本地文件").assertCountEquals(3)

        compose.onNodeWithText("导入音频").performClick()
        assertEquals(ExIntent.OpenLocalImportSheet, intents.last())

        compose.onNodeWithText("批量转写").performClick()
        assertEquals(ExIntent.ToggleBatchTranscribe, intents.last())

        compose.onAllNodesWithContentDescription("移除本地文件")[1].performClick()
        assertEquals(ExIntent.RemoveLocalFile("local-2"), intents.last())
    }

    @Test
    fun import_chooser_lists_three_ways_and_emits() {
        launch(ExUiState(view = ExView.LocalFiles, localFiles = emptyList(), localSheet = ExLocalSheet.Import))
        compose.onAllNodesWithText("导入音频").assertCountEquals(2) // 页面主按钮 + 浮层标题
        compose.onNodeWithText("从文件选择").assertExists()
        compose.onNodeWithText("mp3 / m4a / wav").assertExists()
        compose.onNodeWithText("从链接导入").assertExists()
        compose.onNodeWithText("录一段").assertExists()

        compose.onNodeWithText("从文件选择").performClick()
        assertEquals(ExIntent.PickLocalAudio, intents.last())
        compose.onAllNodesWithText("从文件选择").assertCountEquals(0)

        // 再开浮层选「录一段」
        state = state.copy(localSheet = ExLocalSheet.Import)
        compose.waitForIdle()
        compose.onNodeWithText("录一段").performClick()
        assertEquals(ExIntent.StartRecording, intents.last())
        assertEquals(ExLocalSheet.None, state.localSheet)
    }

    @Test
    fun link_sheet_typing_enables_import_and_shows_error_state() {
        launch(ExUiState(view = ExView.LocalFiles, localFiles = emptyList(), localSheet = ExLocalSheet.Import))
        compose.onNodeWithText("从链接导入").performClick()
        assertEquals(ExIntent.OpenLocalLinkSheet, intents.last())
        assertEquals(ExLocalSheet.Link, state.localSheet)
        compose.onNodeWithText("粘贴音频直链（https://…）").assertExists()

        // 输入空：导入按钮禁用不发意图
        val before = intents.size
        compose.onNodeWithText("导入").performClick()
        assertEquals(before, intents.size)

        // 输入直链：占位消失、按钮可用、点击发 ImportLocalLink
        compose.onNodeWithContentDescription("粘贴音频直链").performTextInput("https://example.invalid/a.mp3")
        compose.onAllNodesWithText("粘贴音频直链（https://…）").assertCountEquals(0)
        compose.onNodeWithText("导入").performClick()
        assertEquals(ExIntent.ImportLocalLink, intents.last())
    }

    @Test
    fun link_sheet_shows_error_and_downloading_state() {
        launch(
            ExUiState(
                view = ExView.LocalFiles,
                localFiles = emptyList(),
                localSheet = ExLocalSheet.Link,
                localLinkInput = "ftp://x",
                localLinkError = "请输入有效的 http/https 音频直链",
            ),
        )
        compose.onNodeWithText("导入失败：请输入有效的 http/https 音频直链").assertExists()
        compose.onNodeWithText("ftp://x").assertExists()

        // 下载中：按钮文案变「下载中…」且点击不再重复发
        state = state.copy(localLinkImporting = true)
        compose.waitForIdle()
        compose.onNodeWithText("下载中…").assertExists()
        compose.onAllNodesWithText("导入").assertCountEquals(0)
        val before = intents.size
        compose.onNodeWithText("下载中…").performClick()
        assertEquals(before, intents.size)
    }

    @Test
    fun batch_progress_shows_stage_percent_and_cancel() {
        launch(
            ExUiState(
                view = ExView.LocalFiles,
                localFiles = files(),
                localBatchRunning = true,
                localBatchFraction = 0.37f,
                localBatchStage = "正在转写「TED Radio Hour 访谈.mp3」",
            ),
        )
        compose.onNodeWithText("离线转写").assertExists()
        compose.onNodeWithText("37%").assertExists()
        compose.onNodeWithText("正在转写「TED Radio Hour 访谈.mp3」").assertExists()
        compose.onNodeWithText("取消转写").assertExists()
        compose.onAllNodesWithText("批量转写").assertCountEquals(0)
        compose.onNodeWithText("取消转写").performClick()
        assertEquals(ExIntent.ToggleBatchTranscribe, intents.last())
    }

    @Test
    fun batch_progress_without_fraction_falls_back_to_preparing_stage() {
        launch(
            ExUiState(
                view = ExView.LocalFiles,
                localFiles = files(),
                localBatchRunning = true,
                localBatchFraction = null,
                localBatchStage = " ",
            ),
        )
        compose.onNodeWithText("准备本地转写…").assertExists()
        compose.onAllNodesWithText("%").assertCountEquals(0)
    }

    @Test
    fun record_sheet_counts_live_text_cancel_and_saving_states() {
        // 录音中 + 实时转写 + 尚无识别文本
        launch(
            ExUiState(
                view = ExView.LocalFiles,
                localFiles = emptyList(),
                localRecording = true,
                localRecordElapsedMs = 72_000L,
                localRecordLiveActive = true,
                localRecordLiveText = "",
            ),
        )
        compose.onNodeWithText("录一段").assertExists()
        compose.onNodeWithText("01:12").assertExists()
        compose.onNodeWithText("实时转写").assertExists()
        compose.onNodeWithText("等待语音…").assertExists()

        state = state.copy(localRecordElapsedMs = 125_000L, localRecordLiveText = "今天聊的是本地转写")
        compose.waitForIdle()
        compose.onNodeWithText("02:05").assertExists()
        compose.onNodeWithText("今天聊的是本地转写").assertExists()
        compose.onAllNodesWithText("等待语音…").assertCountEquals(0)

        compose.onNodeWithText("停止并保存").performClick()
        assertEquals(ExIntent.StopRecording, intents.last())
        compose.onNodeWithText("取消").performClick()
        assertEquals(ExIntent.CancelRecording, intents.last())

        // 仅录音（无实时文本面板）；取消后 reduce 已收掉录音态，这里重新置回录音中
        state = state.copy(localRecording = true, localRecordLiveActive = false, localRecordLiveText = "")
        compose.waitForIdle()
        compose.onNodeWithText("仅录音").assertExists()
        compose.onAllNodesWithText("实时转写").assertCountEquals(0)
        compose.onAllNodesWithText("等待语音…").assertCountEquals(0)

        // 保存中：出「正在保存录音…」+ WAV，取消键收起，保存键禁用
        state = state.copy(localRecording = false, localRecordSaving = true)
        compose.waitForIdle()
        compose.onNodeWithText("正在保存录音…").assertExists()
        compose.onNodeWithText("WAV").assertExists()
        compose.onNodeWithText("保存中…").assertExists()
        compose.onAllNodesWithText("取消").assertCountEquals(0)
        compose.onAllNodesWithText("停止并保存").assertCountEquals(0)
        val before = intents.size
        compose.onNodeWithText("保存中…").performClick()
        assertEquals(before, intents.size)
    }

    @Test
    fun back_closes_sheet_first_then_returns_home() {
        launch(ExUiState(view = ExView.LocalFiles, localFiles = files(), localSheet = ExLocalSheet.Import))
        // 浮层铺在页面之上：点内容区只关浮层，不误触背后的返回键
        compose.onNodeWithContentDescription("返回播客").performClick()
        assertEquals(ExIntent.CloseLocalSheet, intents.last())
        assertEquals(ExLocalSheet.None, state.localSheet)
        assertEquals(ExView.LocalFiles, state.view)
        // 浮层收起后返回才回首页
        compose.onNodeWithContentDescription("返回播客").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)
    }
}
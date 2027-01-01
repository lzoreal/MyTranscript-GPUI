package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
 * 表现力主题「下载管理」界面验收：全部功能里的入口 / 空态与禁用态 / 大数字与集数 /
 * 两个下载选项开关 / 已下载与下载中两种行（副标题、删除与取消键）/ 下载当前单集 / 全部删除 / 返回。
 * 全部用例保持 isPlaying=false；真实下载进度由 VM 提供，这里只验意图与状态呈现。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveDownloadsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun rows() = listOf(
        ExDownloadItem(
            id = "d-1", show = eps[0].show, title = "已经下好的一集",
            sub = "42.3 MB · ${eps[0].show.name}", downloading = false, fraction = 0f, done = true,
        ),
        ExDownloadItem(
            id = "d-2", show = eps[1].show, title = "正在下载的一集",
            sub = "下载中 35% · ${eps[1].show.name}", downloading = true, fraction = 0.35f, done = false,
        ),
    )

    /** 只落导航、开关、删除与清空这类界面可观察状态；其余业务意图只记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenDownloads -> s.copy(
            view = ExView.Downloads, sheet = ExSheet.None, downloads = emptyList(),
            downloadTotalBytes = 0L, downloadCount = 0, downloadCurrentEnabled = false,
            downloadTranscript = false, wifiOnlyDownload = true,
        )
        is ExIntent.SetDownloadTranscript -> s.copy(downloadTranscript = i.on)
        is ExIntent.SetWifiOnlyDownload -> s.copy(wifiOnlyDownload = i.on)
        is ExIntent.RemoveDownload -> s.copy(downloads = s.downloads.filterNot { it.id == i.id })
        ExIntent.ClearDownloads, ExIntent.ConfirmClearDownloads -> s.copy(downloads = emptyList(), downloadTotalBytes = 0L, downloadCount = 0)
        ExIntent.Back -> s.copy(view = ExView.Home)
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
    fun features_sheet_entry_opens_empty_downloads_with_disabled_current() {
        launch(ExUiState(view = ExView.Home, sheet = ExSheet.Features, episodes = eps, nowPlayingId = eps[0].id))
        compose.onNodeWithText("下载管理").performScrollTo().performClick()
        assertEquals(ExIntent.OpenDownloads, intents.last())
        assertEquals(ExView.Downloads, state.view)
        // 页头标题只此一处
        compose.onAllNodesWithText("下载").assertCountEquals(1)
        compose.onNodeWithText("0 MB").assertExists()
        compose.onNodeWithText("0 集").assertExists()
        // 四个下载选项：连文字稿 / 仅 Wi-Fi / 听完自动删除 / 仅充电时下载
        compose.onAllNodes(isToggleable()).assertCountEquals(4)
        compose.onNodeWithText("连文字稿一起存").assertExists()
        compose.onNodeWithText("只在 Wi-Fi 下下载").assertExists()
        compose.onNodeWithText("下载当前单集").assertExists()
        compose.onNodeWithText("还没有下载的单集").assertExists()
        compose.onAllNodesWithText("全部删除").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("删除下载").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("取消下载").assertCountEquals(0)
        // 没有可下当前集：按钮禁用，点了不发意图
        val before = intents.size
        compose.onNodeWithText("下载当前单集").performClick()
        assertEquals(before, intents.size)
        assertTrue(intents.none { it == ExIntent.DownloadCurrent })
    }

    @Test
    fun toggles_emit_and_flip_with_state() {
        launch(ExUiState(view = ExView.Downloads, episodes = eps, wifiOnlyDownload = true))
        compose.onAllNodes(isToggleable())[0].performClick()
        assertEquals(ExIntent.SetDownloadTranscript(true), intents.last())
        assertTrue(state.downloadTranscript)
        compose.onAllNodes(isToggleable())[1].performClick()
        assertEquals(ExIntent.SetWifiOnlyDownload(false), intents.last())
        assertFalse(state.wifiOnlyDownload)
    }

    @Test
    fun rows_show_done_and_downloading_states_and_emit() {
        launch(
            ExUiState(
                view = ExView.Downloads, episodes = eps, downloads = rows(),
                downloadTotalBytes = 44_351_078L, downloadCount = 1,
                downloadCurrentEnabled = true, downloadTranscript = true, wifiOnlyDownload = false,
                nowPlayingId = eps[0].id, isPlaying = false,
            ),
        )
        // 汇总：大数字三位有效 + 集数
        compose.onNodeWithText("42.3 MB").assertExists()
        compose.onNodeWithText("1 集").assertExists()
        // 两种行的副标题
        compose.onNodeWithText("已经下好的一集").assertExists()
        compose.onNodeWithText("42.3 MB · ${eps[0].show.name}").assertExists()
        compose.onNodeWithText("正在下载的一集").assertExists()
        compose.onNodeWithText("下载中 35% · ${eps[1].show.name}").assertExists()
        // 尾部键：已完成是「删除下载」，下载中是「取消下载」
        compose.onAllNodesWithContentDescription("删除下载").assertCountEquals(1)
        compose.onAllNodesWithContentDescription("取消下载").assertCountEquals(1)

        // 下载当前单集（可用时）
        compose.onNodeWithText("下载当前单集").performClick()
        assertEquals(ExIntent.DownloadCurrent, intents.last())

        // 点行：先已完成后下载中，各自发 OpenDownload（打开与否由桥接按实时状态判断）
        compose.onNodeWithText("已经下好的一集").performClick()
        assertEquals(ExIntent.OpenDownload("d-1"), intents.last())
        compose.onNodeWithText("正在下载的一集").performClick()
        assertEquals(ExIntent.OpenDownload("d-2"), intents.last())

        // 删除 / 取消
        compose.onNodeWithContentDescription("删除下载").performClick()
        assertEquals(ExIntent.RemoveDownload("d-1"), intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithText("已经下好的一集").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("删除下载").assertCountEquals(0)

        compose.onNodeWithContentDescription("取消下载").performClick()
        assertEquals(ExIntent.RemoveDownload("d-2"), intents.last())
        compose.waitForIdle()
        compose.onNodeWithText("还没有下载的单集").assertExists()
        compose.onAllNodesWithText("全部删除").assertCountEquals(0)
    }

    @Test
    fun clear_all_emits_and_back_returns_home() {
        launch(
            ExUiState(
                view = ExView.Downloads, episodes = eps, downloads = rows(),
                downloadTotalBytes = 44_351_078L, downloadCount = 1, downloadCurrentEnabled = false,
            ),
        )
        // 全部删除为两步确认：首点只进入确认态，不发射 intent。
        compose.onNodeWithText("全部删除").performClick()
        compose.onNodeWithText("确认删除全部下载").assertExists()
        assertTrue(intents.none { it == ExIntent.ConfirmClearDownloads || it == ExIntent.ClearDownloads })
        compose.onNodeWithText("确认删除全部下载").performClick()
        assertEquals(ExIntent.ConfirmClearDownloads, intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithText("已经下好的一集").assertCountEquals(0)
        compose.onNodeWithText("还没有下载的单集").assertExists()
        compose.onNodeWithText("0 MB").assertExists()

        compose.onNodeWithContentDescription("返回播客").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)
    }
}
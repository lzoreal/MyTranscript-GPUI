package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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
 * 表现力主题「收听历史」界面验收：首页入口 / 行内容（听到 M:SS、已听完、已下架集兜底）/ 点行续播 /
 * 目录外集不响应点击 / 返回 / 空态。全部用例保持 isPlaying=false。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveHistoryUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun sampleMe(statsEnabled: Boolean = true, inboxUnread: Int = 0, historyCount: Int = 0) = ExMe(
        monthHours = 0, monthMinutes = 0, weekBars = emptyList(), weekLabel = "0 分",
        monthFinished = 0, streakDays = 0, monthRead = 0,
        inboxUnread = inboxUnread, queueCount = 0, historyCount = historyCount, downloadCount = 0,
        favoriteCount = 0, excerptCount = 0, bookmarkCount = 0, noteCount = 0,
        statsEnabled = statsEnabled,
    )

    private fun rows() = listOf(
        ExHistoryItem(
            id = eps[0].id, episode = eps[0], title = eps[0].episode.title,
            showName = eps[0].show.name, positionMs = 725_000L, finished = false, // 12:05
        ),
        ExHistoryItem(
            id = eps[1].id, episode = eps[1], title = eps[1].episode.title,
            showName = eps[1].show.name, positionMs = 4_159_000L, finished = true,
        ),
        ExHistoryItem(
            id = "ep-gone", episode = null, title = "已下架的一集",
            showName = "旧节目", positionMs = 120_000L, finished = false, // 2:00
        ),
        ExHistoryItem(
            id = "ep-zero", episode = null, title = "没有时长的日志",
            showName = "", positionMs = 0L, finished = false,
        ),
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenMe -> s.copy(view = ExView.Me, sheet = ExSheet.None)
        ExIntent.OpenHistory -> s.copy(view = ExView.History, sheet = ExSheet.None)
        is ExIntent.PlayEpisode -> s.copy(view = ExView.Player, nowPlayingId = i.id, heroId = i.id, isPlaying = false)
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
    fun home_header_history_entry_opens_history_and_empty_state() {
        launch(ExUiState(episodes = eps, nowPlayingId = eps[0].id, me = sampleMe()))
        // SimpMusic 风页头：头像圆钮 →「我的」→ 快捷方式「历史」。
        compose.onNodeWithContentDescription("我的").performClick()
        assertEquals(ExIntent.OpenMe, intents.last())
        compose.onNodeWithText("历史").performClick()
        assertEquals(ExIntent.OpenHistory, intents.last())
        // 已进入历史页：页头标题只此一处（Dock 无「收听历史」），空列表给出空态
        compose.onAllNodesWithText("收听历史").assertCountEquals(1)
        compose.onNodeWithText("还没有收听历史").assertExists()
    }

    @Test
    fun history_rows_show_position_finished_and_fallback_entries() {
        launch(ExUiState(view = ExView.History, episodes = eps, history = rows()))
        compose.onAllNodesWithText("收听历史").assertCountEquals(1)
        compose.onNodeWithText("4 集").assertExists()
        // 在库单集：标题 + 「节目 · 听到 M:SS」/「节目 · 已听完」
        compose.onNodeWithText(eps[0].episode.title).assertExists()
        compose.onNodeWithText("${eps[0].show.name} · 听到 12:05").assertExists()
        compose.onNodeWithText("${eps[1].show.name} · 已听完").assertExists()
        // 已不在目录的集：日志标题 + 节目名照常显示
        compose.onNodeWithText("已下架的一集").assertExists()
        compose.onNodeWithText("旧节目 · 听到 2:00").assertExists()
        // 节目名为空时只留状态，不出现多余分隔符
        compose.onNodeWithText("听到 0:00").assertExists()
        compose.onAllNodesWithText(" · 听到 0:00").assertCountEquals(0)
    }

    @Test
    fun history_log_only_row_is_not_clickable_and_back_returns_home() {
        launch(ExUiState(view = ExView.History, episodes = eps, history = rows()))
        compose.onNodeWithText("已下架的一集").performClick()
        assertTrue(intents.isEmpty()) // 不在目录的集不给假入口
        compose.onNodeWithContentDescription("返回播客").performClick()
        assertEquals(ExIntent.Back, intents.last())
    }

    @Test
    fun history_row_click_plays_catalog_episode_and_lands_on_player() {
        launch(ExUiState(view = ExView.History, episodes = eps, history = rows()))
        compose.onNodeWithText(eps[1].episode.title).performClick()
        assertEquals(ExIntent.PlayEpisode(eps[1].id, openPlayer = true), intents.last())
        assertEquals(ExView.Player, state.view)
    }
}
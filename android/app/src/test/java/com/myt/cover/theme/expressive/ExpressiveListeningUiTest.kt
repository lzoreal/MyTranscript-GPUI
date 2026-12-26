package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「收听模式」界面验收：标题 / 节目名 / 进度与时间 / 播放键语义与意图 / 回到播客 / 退出 / 无在播空态；
 * 以及「我的」工具节与全部功能浮层里的「收听模式」入口。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveListeningUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun listening(
        playing: Boolean = true,
        positionMs: Long = 65_000L,
        durationMs: Long = 225_000L,
        title: String = "第一集：开场",
        showName: String = "信号与噪声",
    ) = ExListening(title = title, showName = showName, positionMs = positionMs, durationMs = durationMs, playing = playing)

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.Back -> s.copy(view = ExView.Home, sheet = ExSheet.None)
        ExIntent.OpenFeatures -> s.copy(sheet = ExSheet.Features)
        ExIntent.OpenMe -> s.copy(view = ExView.Me, sheet = ExSheet.None)
        ExIntent.OpenListening -> s.copy(view = ExView.Listening, sheet = ExSheet.None)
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
    fun playing_shows_title_show_progress_clocks_and_pause_control() {
        launch(
            ExUiState(
                view = ExView.Listening, episodes = emptyList(), nowPlayingId = "ep-0",
                isPlaying = true, listening = listening(playing = true),
            )
        )
        compose.onNodeWithText("收听模式").assertExists()
        compose.onNodeWithText("第一集：开场").assertExists()
        compose.onNodeWithText("信号与噪声").assertExists()
        compose.onNodeWithText("1:05").assertExists()   // 已播
        compose.onNodeWithText("-2:40").assertExists()  // 剩余
        // 播放键语义：播放中为「暂停」；点击发 TogglePlay
        compose.onNodeWithContentDescription("暂停").performClick()
        assertEquals(ExIntent.TogglePlay, intents.last())
        // 「回到播客」发 Back
        compose.onNodeWithText("回到播客").performClick()
        assertEquals(ExIntent.Back, intents.last())
    }

    @Test
    fun paused_shows_play_control_and_top_back_exits() {
        launch(
            ExUiState(
                view = ExView.Listening, episodes = emptyList(), nowPlayingId = "ep-0",
                isPlaying = false, listening = listening(playing = false, positionMs = 0L, durationMs = 3_725_000L),
            )
        )
        compose.onNodeWithText("0:00").assertExists()
        compose.onNodeWithText("-1:02:05").assertExists() // 超过一小时带小时位
        compose.onNodeWithContentDescription("播放").performClick()
        assertEquals(ExIntent.TogglePlay, intents.last())
        compose.onNodeWithContentDescription("退出收听模式").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)
    }

    @Test
    fun no_current_episode_shows_empty_hint_and_returns() {
        launch(
            ExUiState(
                view = ExView.Listening, episodes = emptyList(), nowPlayingId = null,
                isPlaying = false, listening = null,
            )
        )
        compose.onNodeWithText("当前没有正在播放的单集").assertExists()
        compose.onNodeWithText("回到播客").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)
    }

    @Test
    fun features_sheet_and_me_tools_have_listening_entry() {
        launch(ExUiState(view = ExView.Home, episodes = emptyList(), nowPlayingId = null, isPlaying = false))
        compose.onNodeWithText("全部功能").performClick()
        // 全部功能浮层内区可滚动：先滚到「收听模式」所在行再点
        compose.onAllNodesWithText("收听模式").onFirst().performScrollTo().performClick()
        assertEquals(ExIntent.OpenListening, intents.last())
        assertEquals(ExView.Listening, state.view)

        // 我的 → 工具节 → 收听模式
        compose.runOnIdle {
            state = state.copy(
                view = ExView.Me, sheet = ExSheet.None, listening = null,
                me = ExMe(
                    monthHours = 9, monthMinutes = 0, weekBars = emptyList(), weekLabel = "3时30分",
                    monthFinished = 12, streakDays = 5, monthRead = 4, inboxUnread = 2, queueCount = 6,
                    historyCount = 3, downloadCount = 3, favoriteCount = 5, excerptCount = 2,
                    bookmarkCount = 2, noteCount = 2, statsEnabled = true,
                ),
            )
        }
        compose.waitForIdle()
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(6) // 工具节
        compose.onNodeWithText("收听模式").performClick()
        assertEquals(ExIntent.OpenListening, intents.last())
    }
}
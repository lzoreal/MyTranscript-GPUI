package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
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
 * 迷你播放条上滑进入正在播放页：跟手展开 / 过阈值打开 / 未过阈值回弹 / 拖回取消，
 * 以及横向切集、电台路径与关闭界面动效时的行为。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveMiniPullUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val sent = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun launch(initial: ExUiState) {
        state = initial
        sent.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(
                    state = state,
                    send = { intent ->
                        sent += intent
                        state = when (intent) {
                            is ExIntent.PlayEpisode ->
                                if (intent.openPlayer) state.copy(view = ExView.Player, nowPlayingId = intent.id) else state
                            ExIntent.OpenRadioPlayer -> state.copy(view = ExView.Player)
                            else -> state
                        }
                    },
                )
            }
        }
        compose.waitForIdle()
    }

    private fun homeState(
        motion: Boolean = true,
        nowPlayingId: String? = "ep-0",
        radioOnAir: ExStation? = null,
    ) = ExUiState(
        view = ExView.Home,
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = nowPlayingId,
        radioOnAir = radioOnAir,
        isPlaying = false,
        motion = motion,
        dateLabel = "12月26日 星期六",
    )

    private fun swipeMiniUp(tag: String) {
        compose.onNodeWithTag(tag).performTouchInput {
            down(center)
            moveBy(Offset(0f, -120f), delayMillis = 16)
            moveBy(Offset(0f, -280f), delayMillis = 16)
            moveBy(Offset(0f, -80f), delayMillis = 16)
            up()
        }
    }

    private fun playEpisodesOpened() = sent.filterIsInstance<ExIntent.PlayEpisode>().filter { it.openPlayer }

    @Test
    fun pull_up_past_threshold_opens_player_and_clears_overlay() {
        launch(homeState())
        swipeMiniUp("ex-mini-bar-main")
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()

        assertEquals(1, playEpisodesOpened().size)
        assertEquals("ep-0", playEpisodesOpened().first().id)
        assertEquals(ExView.Player, state.view)
        // 接管后覆盖层必须收起，不能残留在真实播放页上。
        compose.onAllNodesWithTag("ex-player-pull-overlay").assertCountEquals(0)
    }

    @Test
    fun small_slow_pull_snaps_back_without_opening() {
        launch(homeState())
        val d = compose.density.density
        compose.onNodeWithTag("ex-mini-bar-main").performTouchInput {
            down(center)
            // 50dp 慢拖：低于 64dp 阈值、速度约 200dp/s 也远低于 900dp/s 的甩动阈值。
            moveBy(Offset(0f, -50f * d), delayMillis = 250)
            up()
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()

        assertTrue("未过阈值的慢拉不应打开播放页：sent=$sent", sent.isEmpty())
        assertEquals(ExView.Home, state.view)
        compose.onAllNodesWithTag("ex-player-pull-overlay").assertCountEquals(0)
    }

    @Test
    fun dragging_back_down_then_releasing_cancels_even_after_crossing_threshold() {
        launch(homeState())
        compose.onNodeWithTag("ex-mini-bar-main").performTouchInput {
            down(center)
            moveBy(Offset(0f, -400f), delayMillis = 32)
            moveBy(Offset(0f, 400f), delayMillis = 32)
            moveBy(Offset(0f, 30f), delayMillis = 200)
            up()
        }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(1200)
        compose.waitForIdle()

        assertFalse("拖回起点再松手应回弹取消，而不是打开", playEpisodesOpened().isNotEmpty())
        assertEquals(ExView.Home, state.view)
        compose.onAllNodesWithTag("ex-player-pull-overlay").assertCountEquals(0)
    }

    @Test
    fun pull_up_with_motion_off_opens_without_preview_overlay() {
        launch(homeState(motion = false))
        swipeMiniUp("ex-mini-bar-main")
        compose.waitForIdle()

        assertEquals(1, playEpisodesOpened().size)
        assertEquals(ExView.Player, state.view)
        compose.onAllNodesWithTag("ex-player-pull-overlay").assertCountEquals(0)
    }

    @Test
    fun radio_mini_bar_pull_up_still_opens_radio_player() {
        val station = ExStation(id = "s3", name = "FIP", meta = "法国 · 音乐 · 爵士", isLive = true)
        launch(homeState(nowPlayingId = null, radioOnAir = station))
        swipeMiniUp("ex-radio-mini-bar-main")
        compose.waitForIdle()

        assertTrue("电台迷你条上滑应派发 OpenRadioPlayer", sent.contains(ExIntent.OpenRadioPlayer))
        assertTrue("电台不产生播客打开意图", playEpisodesOpened().isEmpty())
    }

    @Test
    fun horizontal_swipe_on_mini_bar_still_switches_episode() {
        launch(homeState())
        compose.onNodeWithTag("ex-mini-bar-main").performTouchInput {
            down(center)
            moveBy(Offset(-120f, 0f), delayMillis = 16)
            moveBy(Offset(-120f, 0f), delayMillis = 16)
            up()
        }
        compose.waitForIdle()

        assertTrue("横向左滑应继续切下一集", sent.contains(ExIntent.NextEpisode))
        assertFalse("横向滑动不应被竖向手势抢走", playEpisodesOpened().isNotEmpty())
        assertEquals(ExView.Home, state.view)
    }
}

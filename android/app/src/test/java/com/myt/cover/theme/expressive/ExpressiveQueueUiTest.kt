package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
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
 * 播放队列浮层验收（对齐经典 QueueScreen）：
 * - 顶部「正在播放」卡（封面 + 节目名 + 标题 + 播控键：未在播发 PlayEpisode(openPlayer)，在播发 TogglePlay）；
 * - 队列行上移 / 下移发 [ExIntent.MoveQueue]，首行上移、末行下移置灰禁用；行点播、清空、移出照旧；
 * - 空队列给「队列为空」+「去发现」入口；
 * - 演示控制器 reducer 同口径重排（越界 / 同位忽略）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveQueueUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun launch(
        queue: List<ExEpisode> = eps.take(3),
        nowPlayingId: String? = "ep-0",
        isPlaying: Boolean = false,
    ) {
        state = ExUiState(
            episodes = eps,
            queue = queue,
            nowPlayingId = nowPlayingId,
            positionMs = 60_000L,
            isPlaying = isPlaying,
            dateLabel = "12月26日 星期六",
            sheet = ExSheet.Queue,
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it })
            }
        }
    }

    @Test
    fun queue_rows_reorder_up_and_down_with_disabled_edges() {
        launch()
        // 首行上移禁用、末行下移禁用，中间两向可用
        compose.onNodeWithContentDescription("上移 ${eps[0].episode.title}").assertIsNotEnabled()
        compose.onNodeWithContentDescription("下移 ${eps[2].episode.title}").assertIsNotEnabled()

        compose.onNodeWithContentDescription("下移 ${eps[0].episode.title}").performClick()
        assertEquals(ExIntent.MoveQueue(0, 1), intents.last())

        compose.onNodeWithContentDescription("上移 ${eps[1].episode.title}").performClick()
        assertEquals(ExIntent.MoveQueue(1, 0), intents.last())

        compose.onNodeWithContentDescription("下移 ${eps[1].episode.title}").performClick()
        assertEquals(ExIntent.MoveQueue(1, 2), intents.last())
    }

    @Test
    fun queue_row_tap_plays_episode_and_header_clear_and_remove_still_work() {
        launch()
        // 底层首页也会渲染单集行；队列浮层最后组合，取最后一个匹配节点点击
        compose.onAllNodes(hasText(eps[1].episode.title) and hasClickAction()).onLast().performClick()
        assertEquals(ExIntent.PlayEpisode(eps[1].id, openPlayer = true), intents.last())

        compose.onNodeWithText("清空").performClick()
        compose.onNodeWithText("确认清空").performClick()
        assertEquals(ExIntent.ClearQueue, intents.last())

        compose.onAllNodesWithContentDescription("移出队列").onFirst().performClick()
        assertTrue(intents.last() is ExIntent.RemoveFromQueue)
    }

    @Test
    fun queue_now_playing_card_controls_playback() {
        launch(isPlaying = false)
        compose.onNodeWithContentDescription("继续播放").performClick()
        assertEquals(ExIntent.PlayEpisode("ep-0", openPlayer = true), intents.last())
    }

    @Test
    fun queue_now_playing_card_shows_pause_while_playing() {
        launch(isPlaying = true)
        compose.onNodeWithContentDescription("暂停").performClick()
        assertEquals(ExIntent.TogglePlay, intents.last())
    }

    @Test
    fun queue_empty_state_offers_discover() {
        launch(queue = emptyList(), nowPlayingId = "ep-0")
        compose.onNodeWithText("队列为空").assertExists()
        // 正在播放卡仍在
        compose.onNodeWithContentDescription("继续播放").assertExists()
        compose.onNodeWithText("去发现").performClick()
        assertEquals(ExIntent.OpenDiscover, intents.last())
    }

    @Test
    fun queue_without_now_playing_hides_card() {
        launch(queue = eps.take(2), nowPlayingId = null)
        compose.onNodeWithText("播放队列").assertExists()
        assertEquals(0, compose.onAllNodesWithContentDescription("继续播放").fetchSemanticsNodes().size)
        assertEquals(0, compose.onAllNodesWithContentDescription("暂停").fetchSemanticsNodes().size)
    }

    @Test
    fun demo_move_queue_reorders_and_ignores_out_of_range() {
        val c = ExpressiveDemoController(systemDark = { true })
        val start = c.state.queue.map { it.id }
        c.send(ExIntent.MoveQueue(2, 0))
        assertEquals(listOf(start[2], start[0], start[1]) + start.drop(3), c.state.queue.map { it.id })
        // 越界 / 同位：原样不动
        val before = c.state.queue.map { it.id }
        c.send(ExIntent.MoveQueue(-1, 0))
        c.send(ExIntent.MoveQueue(0, before.size))
        c.send(ExIntent.MoveQueue(0, 0))
        assertEquals(before, c.state.queue.map { it.id })
        // 移出 / 清空后 inQueue 同步
        c.send(ExIntent.ClearQueue)
        assertEquals(emptyList<String>(), c.state.queue.map { it.id })
        assertEquals(false, c.state.inQueue)
    }
}
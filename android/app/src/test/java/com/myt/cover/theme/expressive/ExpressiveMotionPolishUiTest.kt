package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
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
 * 动效打磨回归（2026-12-28）：
 * 底栏固定在页面转场之外、只保留一枚会滑动的选中指示器；切页时页面内容横滑而底栏保持锚定；
 * Hero 换片时新旧两张卡交叉过渡；首页切筛选回到顶部并让旧区段退场。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveMotionPolishUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private var state by mutableStateOf(ExUiState())

    private fun baseState() = ExUiState(
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = "ep-0",
        positionMs = 60_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
    )

    private fun launch(initial: ExUiState) {
        state = initial
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = {})
            }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun indicatorCenterX(): Float = bounds("ex-dock-indicator").center.x

    @Test
    fun dock_indicator_is_single_shared_pill_that_slides_between_slots() {
        compose.mainClock.autoAdvance = false
        var view by mutableStateOf(ExView.Home)
        val blank = baseState()
        compose.setContent {
            Box(Modifier.fillMaxWidth()) { ExDock(state = blank.copy(view = view), send = {}) }
        }
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()

        // 全底栏只有一枚指示器；初始停在「播客」格中央，宽度与一格等宽。
        compose.onAllNodesWithTag("ex-dock-indicator").assertCountEquals(1)
        val podcasts = bounds("ex-dock-podcasts")
        val radio = bounds("ex-dock-radio")
        val discover = bounds("ex-dock-discover")
        assertEquals("初始指示器应居中在播客格", podcasts.center.x, indicatorCenterX(), 1.5f)
        assertEquals("指示器应与一格格宽一致", podcasts.width, bounds("ex-dock-indicator").width, 1.5f)

        // 切到电台：中途采样应落在两格之间（真的在滑，不是跳）。
        compose.runOnIdle { view = ExView.Radio }
        // 逐帧采样：重组落地、弹簧起跑后，中途必有一帧落在两格之间（证明真的在滑而不是跳）。
        var mid = -1f
        for (i in 0 until 16) {
            compose.mainClock.advanceTimeByFrame()
            val x = indicatorCenterX()
            if (x > podcasts.center.x + 5f && x < radio.center.x - 5f) {
                mid = x
                break
            }
        }
        assertTrue(
            "中途应采到位于播客与电台之间的帧：mid=$mid podcasts=${podcasts.center.x} radio=${radio.center.x}",
            mid > 0f,
        )
        for (i in 0 until 60) {
            compose.mainClock.advanceTimeByFrame()
            if (kotlin.math.abs(indicatorCenterX() - radio.center.x) < 1.5f) break
        }
        assertEquals("切到电台后指示器应停在电台格中央", radio.center.x, indicatorCenterX(), 1.5f)

        // 再切到发现：同一枚指示器继续滑过去。
        compose.runOnIdle { view = ExView.Discover }
        for (i in 0 until 60) {
            compose.mainClock.advanceTimeByFrame()
            if (kotlin.math.abs(indicatorCenterX() - discover.center.x) < 1.5f) break
        }
        assertEquals("切到发现后指示器应停在发现格中央", discover.center.x, indicatorCenterX(), 1.5f)
    }

    @Test
    fun bottom_dock_stays_anchored_while_tab_pages_transition() {
        compose.mainClock.autoAdvance = false
        launch(baseState().copy(view = ExView.Home))
        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        val anchored = bounds("ex-dock-podcasts")

        // 从播客切到发现：整页横滑转场期间，底栏必须固定在原位，且始终只有一枚指示器。
        compose.runOnIdle { state = state.copy(view = ExView.Discover) }
        var drifted = false
        var sawTransitionFrames = 0
        for (i in 0 until 10) {
            compose.mainClock.advanceTimeByFrame()
            sawTransitionFrames++
            val now = bounds("ex-dock-podcasts")
            if (kotlin.math.abs(now.left - anchored.left) > 0.5f || kotlin.math.abs(now.top - anchored.top) > 0.5f) {
                drifted = true
            }
            compose.onAllNodesWithTag("ex-dock-indicator").assertCountEquals(1)
        }
        assertTrue("转场帧应被采样到", sawTransitionFrames == 10)
        assertTrue("页面横滑转场中底栏不应跟着移动", !drifted)

        compose.mainClock.advanceTimeBy(600)
        compose.waitForIdle()
        assertEquals("转场结束后指示器应停在发现格", bounds("ex-dock-discover").center.x, indicatorCenterX(), 1.5f)

        // 进入非一级页再回来：底栏仍在且只有一个实例。
        // 注：autoAdvance=false 下 waitForIdle 不会自动推进动画帧；这里逐帧推进到淡出/落位完成，
        // 避免单次 advanceTimeBy 只触发起始帧导致后续 Radio 状态尚未组合的时序抖动。
        compose.runOnIdle { state = state.copy(view = ExView.Me) }
        repeat(60) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-dock-indicator").assertCountEquals(1)
        compose.runOnIdle { state = state.copy(view = ExView.Radio) }
        val radio = bounds("ex-dock-radio")
        for (i in 0 until 90) {
            compose.mainClock.advanceTimeByFrame()
            if (kotlin.math.abs(indicatorCenterX() - radio.center.x) < 1.5f) break
        }
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-dock-indicator").assertCountEquals(1)
        assertEquals(radio.center.x, indicatorCenterX(), 1.5f)
    }
    @Test
    fun full_app_keeps_one_indicator_per_page_at_the_active_slot() {
        launch(baseState())
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-dock-indicator").assertCountEquals(1)
        assertEquals(bounds("ex-dock-podcasts").center.x, indicatorCenterX(), 1.5f)

        compose.runOnIdle { state = state.copy(view = ExView.Radio) }
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-dock-indicator").assertCountEquals(1)
        assertEquals(bounds("ex-dock-radio").center.x, indicatorCenterX(), 1.5f)

        compose.runOnIdle { state = state.copy(view = ExView.Me) }
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-dock-indicator").assertCountEquals(1)
    }

    @Test
    fun hero_crossfades_when_episode_changes() {
        compose.mainClock.autoAdvance = false
        // 未在播状态（Hero 与迷你胶囊不重复）下测 Hero 换片交叉淡入
        launch(baseState().copy(heroId = "ep-0", nowPlayingId = null))
        compose.mainClock.advanceTimeByFrame()
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-hero", useUnmergedTree = true).assertCountEquals(1)

        compose.runOnIdle { state = state.copy(heroId = "ep-1") }
        // 逐帧采样：换片中途旧卡还没淡完、新卡已入场，应短暂同时存在两张（证明走的是过渡而不是硬切）。
        var midCount = 0
        for (i in 0 until 16) {
            compose.mainClock.advanceTimeByFrame()
            midCount = compose.onAllNodesWithTag("ex-hero", useUnmergedTree = true).fetchSemanticsNodes().size
            if (midCount == 2) break
        }
        assertEquals("换片中途应同时存在新旧两张 Hero 卡", 2, midCount)

        // 过渡结束只剩当前这一张。
        compose.mainClock.advanceTimeBy(800)
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-hero", useUnmergedTree = true).assertCountEquals(1)
    }

    @Test
    fun player_sheet_opens_from_home_after_corner_spring_settles() {
        // 回归：圆角与整页上滑共用 Matter.Enter 弹簧，收尾轻微过冲时不得把圆角压成负数（实机曾因此崩在 RoundedCornerShape）。
        launch(baseState())
        compose.waitForIdle()
        compose.runOnIdle { state = state.copy(view = ExView.Player) }
        compose.waitForIdle()
        compose.onNodeWithContentDescription("收起播放页").assertExists()
    }

    @Test
    fun home_filter_switch_scrolls_list_back_to_top() {
        launch(baseState())
        compose.waitForIdle()
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasTestTag("ex-home-fav-shortcut"))
        compose.waitForIdle()

        compose.runOnIdle { state = state.copy(homeFilter = ExHomeFilter.New) }
        compose.waitForIdle()

        // 切筛选后新列表从顶部开始：顶栏筛选胶囊重新可见，筛选分区标题也出现。
        compose.onNodeWithText("全部 6").assertIsDisplayed()
        compose.onNodeWithText("新单集 5").assertIsDisplayed()
        compose.onNodeWithText("新单集").assertExists()
    }
}
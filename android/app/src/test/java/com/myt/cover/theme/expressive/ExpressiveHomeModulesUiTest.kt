package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.HomeModule
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** 表现力首页模块化验收：自定义排序生效、关闭模块不渲染、设置入口与「首页模块」浮层的开关/排序/恢复默认。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveHomeModulesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun baseState() = ExUiState(
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = "ep-0",
        positionMs = 60_000L,
        isPlaying = false,
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenHomeModules -> s.copy(sheet = ExSheet.HomeModules)
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None)
        is ExIntent.ToggleHomeModule -> s.copy(
            extras = s.extras.copy(
                homeHidden = if (i.module in s.homeHidden) s.homeHidden - i.module else s.homeHidden + i.module,
            ),
        )
        is ExIntent.MoveHomeModule -> s.copy(
            extras = s.extras.copy(homeModules = HomeLayoutRules.move(s.homeModules, i.module, i.delta)),
        )
        ExIntent.ResetHomeModules -> s.copy(
            extras = s.extras.copy(homeModules = HomeLayoutRules.DEFAULT_ORDER, homeHidden = emptySet()),
        )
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
        compose.waitForIdle()
    }

    @Test
    fun home_follows_custom_module_order_and_stops_rendering_hidden_modules() {
        val resume = ExHistoryItem(
            id = "ep-4",
            episode = eps[4],
            title = eps[4].episode.title,
            showName = eps[4].show.name,
            positionMs = 600_000L,
            finished = false,
        )
        val custom = listOf(HomeModule.Resume, HomeModule.Hero) +
            HomeModule.entries.filterNot { it == HomeModule.Resume || it == HomeModule.Hero }
        launch(baseState().copy(history = listOf(resume), extras = ExUiExtras(homeModules = custom)))

        val resumeTop = compose.onNodeWithTag("ex-home-resume").fetchSemanticsNode().boundsInRoot.top
        val heroTop = compose.onNodeWithTag("ex-hero", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.top
        assertTrue("继续收听应排在顶部主卡之前：resume=$resumeTop hero=$heroTop", resumeTop < heroTop)

        compose.runOnIdle {
            state = state.copy(extras = state.extras.copy(homeHidden = setOf(HomeModule.Hero, HomeModule.Resume)))
        }
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-hero", useUnmergedTree = true).assertCountEquals(0)
        compose.onAllNodesWithTag("ex-home-resume").assertCountEquals(0)
        // 其余模块照常渲染。
        compose.onNodeWithText("接下来播放").assertExists()
    }

    @Test
    fun settings_entry_opens_sheet_and_sheet_switches_moves_and_resets_modules() {
        launch(ExUiState(view = ExView.Settings, episodes = eps))
        compose.onNodeWithTag("ex-home-modules-entry")
            .performScrollTo()
            .performSemanticsAction(SemanticsActions.OnClick)
        assertEquals(ExIntent.OpenHomeModules, intents.last())
        compose.waitForIdle()

        compose.onNodeWithTag("ex-home-module-sheet-list").assertExists()
        compose.onNodeWithText("已开启 9/9").assertExists()
        val heroTop = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        val resumeTop = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        assertTrue("默认顶部主卡应排在继续收听前", heroTop < resumeTop)

        // 下移顶部主卡 → 继续收听升到第一位。
        compose.onNodeWithTag("ex-home-mod-down-Hero").performClick()
        assertEquals(ExIntent.MoveHomeModule(HomeModule.Hero, 1), intents.last())
        compose.waitForIdle()
        assertEquals(HomeModule.Resume, state.homeModules.first())
        val resumeTopMoved = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        val heroTopMoved = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        assertTrue("下移后继续收听应排在顶部主卡前", resumeTopMoved < heroTopMoved)
        // 重排后列表不因锚点保持而把新排到首位的行卷出视口。
        compose.onNodeWithTag("ex-home-mod-Resume").assertIsDisplayed()
        compose.onNodeWithTag("ex-home-mod-Hero").assertIsDisplayed()

        // 关闭「接下来播放」：开关发出意图，隐藏集合即时更新，计数同步。
        compose.onNodeWithTag("ex-home-mod-switch-Queue").performClick()
        assertEquals(ExIntent.ToggleHomeModule(HomeModule.Queue), intents.last())
        compose.waitForIdle()
        assertTrue(HomeModule.Queue in state.homeHidden)
        compose.onNodeWithText("已开启 8/9").assertExists()

        // 自定义后出现「恢复默认」，点击后顺序与开关全部复原。
        compose.onNodeWithTag("ex-home-mod-reset").performClick()
        assertEquals(ExIntent.ResetHomeModules, intents.last())
        compose.waitForIdle()
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, state.homeModules)
        assertTrue(state.homeHidden.isEmpty())
        compose.onNodeWithText("已开启 9/9").assertExists()
    }

    @Test
    fun discover_module_row_is_disabled_when_global_discover_module_is_off() {
        launch(ExUiState(view = ExView.Settings, sheet = ExSheet.HomeModules, moduleDiscover = false, episodes = eps))
        compose.onNodeWithTag("ex-home-mod-Discover").performScrollTo()
        compose.onNodeWithText("发现模块已关闭").assertExists()
        compose.onNodeWithTag("ex-home-mod-switch-Discover").assertIsNotEnabled()
        compose.onNodeWithTag("ex-home-mod-down-Discover").assertIsNotEnabled()
    }

    @Test
    fun demo_controller_routes_home_module_intents() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenHomeModules)
        assertEquals(ExSheet.HomeModules, c.state.sheet)
        c.send(ExIntent.MoveHomeModule(HomeModule.Hero, 1))
        assertEquals(HomeModule.Resume, c.state.homeModules.first())
        c.send(ExIntent.ToggleHomeModule(HomeModule.Hero))
        assertTrue(HomeModule.Hero in c.state.homeHidden)
        c.send(ExIntent.ResetHomeModules)
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, c.state.homeModules)
        assertTrue(c.state.homeHidden.isEmpty())
    }
}
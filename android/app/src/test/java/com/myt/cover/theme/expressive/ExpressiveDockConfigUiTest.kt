package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import com.myt.cover.data.DockItem
import com.myt.cover.data.DockLayoutRules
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
 * 底栏自定义验收：按用户顺序 / 显隐渲染底栏并保留搜索钮开关；配置浮层可拖动排序、切换显隐、切换搜索钮与恢复默认；
 * 模块关闭 / 无音源页签置灰不可操作；播客固定显示。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveDockConfigUiTest {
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
        is ExIntent.ToggleDockItem -> s.copy(
            extras = s.extras.copy(
                dockHidden = DockLayoutRules.toggleHidden(
                    s.dockHidden,
                    DockLayoutRules.available(s.moduleDiscover, s.extras.musicHomeAvailable),
                    i.item,
                ),
            ),
        )
        is ExIntent.MoveDockItem -> s.copy(
            extras = s.extras.copy(dockOrder = DockLayoutRules.move(s.dockOrder, i.item, i.delta)),
        )
        is ExIntent.SetDockSearchVisible -> s.copy(extras = s.extras.copy(dockSearchVisible = i.on))
        ExIntent.ResetDock -> s.copy(
            extras = s.extras.copy(
                dockOrder = DockLayoutRules.DEFAULT_ORDER,
                dockHidden = DockLayoutRules.DEFAULT_HIDDEN,
                dockSearchVisible = DockLayoutRules.DEFAULT_SEARCH_VISIBLE,
            ),
        )
        else -> s
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun launchDock(initial: ExUiState) {
        intents.clear()
        state = initial
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                Box(Modifier.fillMaxWidth()) {
                    ExDock(state = state, send = { intents += it })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun launchSheet(initial: ExUiState) {
        intents.clear()
        state = initial
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                Column(Modifier.fillMaxWidth()) {
                    DockSheetBody(state = state, send = { intent ->
                        intents += intent
                        state = reduce(state, intent)
                    })
                }
            }
        }
        compose.waitForIdle()
    }

    private fun invokeCustomAction(tag: String, label: String) {
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        val actions = node.config[SemanticsActions.CustomActions]
        compose.runOnUiThread { actions.first { it.label == label }.action() }
        compose.waitForIdle()
    }

    @Test
    fun dock_renders_user_order_hidden_tabs_and_search_toggle() {
        launchDock(
            baseState().copy(
                view = ExView.Music,
                extras = ExUiExtras(
                    musicHomeAvailable = true,
                    dockOrder = listOf(DockItem.Music, DockItem.Home, DockItem.Discover, DockItem.Radio),
                    dockHidden = setOf(DockItem.Discover),
                    dockSearchVisible = false,
                ),
            ),
        )
        // 隐藏的发现与关掉的搜索圆钮都不渲染。
        compose.onNodeWithTag("ex-dock-music").assertExists()
        compose.onNodeWithTag("ex-dock-podcasts").assertExists()
        compose.onNodeWithTag("ex-dock-radio").assertExists()
        compose.onAllNodesWithTag("ex-dock-discover").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-dock-search").assertCountEquals(0)
        // 渲染顺序跟随用户顺序：音乐 → 播客 → 电台。
        val music = bounds("ex-dock-music").center.x
        val podcasts = bounds("ex-dock-podcasts").center.x
        val radio = bounds("ex-dock-radio").center.x
        assertTrue("音乐应排在播客左侧：music=$music podcasts=$podcasts", music < podcasts)
        assertTrue("播客应排在电台左侧：podcasts=$podcasts radio=$radio", podcasts < radio)
        // 当前页是音乐（自定义后第一格），玻璃指示器落在第一格。
        assertEquals(bounds("ex-dock-music").center.x, bounds("ex-dock-indicator").center.x, 1.5f)
        // 点击页签按位置对应发意图。
        compose.onNodeWithTag("ex-dock-podcasts").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.OpenHome), intents)
        compose.onNodeWithTag("ex-dock-music").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.OpenHome, ExIntent.OpenMusic), intents)
    }

    @Test
    fun dock_shows_search_button_when_enabled() {
        launchDock(
            baseState().copy(
                extras = ExUiExtras(
                    musicHomeAvailable = true,
                    dockOrder = listOf(DockItem.Home, DockItem.Music, DockItem.Radio, DockItem.Discover),
                    dockHidden = emptySet(),
                    dockSearchVisible = true,
                ),
            ),
        )
        compose.onNodeWithTag("ex-dock-search").assertExists()
        // 四枚页签按自定义顺序横向排开（弹窗关闭搜索时为全宽三枚，仍在最右）。
        val discover = bounds("ex-dock-discover").center.x
        val search = bounds("ex-dock-search").center.x
        assertTrue("页签胶囊应在搜索钮左侧：discover=$discover search=$search", discover < search)
    }

    @Test
    fun dock_sheet_toggles_reorders_search_and_resets() {
        launchSheet(baseState().copy(extras = ExUiExtras(musicHomeAvailable = true)))
        compose.onNodeWithTag("ex-dock-row-Home").assertExists()
        compose.onNodeWithTag("ex-dock-row-Radio").assertExists()
        compose.onNodeWithTag("ex-dock-row-Discover").assertExists()
        compose.onNodeWithTag("ex-dock-row-Music").assertExists()
        // 播客固定显示：只有状态标签、没有开关。
        compose.onNodeWithText("固定").assertExists()
        compose.onAllNodesWithTag("ex-dock-toggle-Home").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-dock-reset").assertCountEquals(0)

        // 隐藏电台。
        compose.onNodeWithTag("ex-dock-toggle-Radio").performClick()
        assertEquals(ExIntent.ToggleDockItem(DockItem.Radio), intents.last())
        compose.waitForIdle()
        assertTrue(DockItem.Radio in state.dockHidden)

        // 无障碍「下移播客」：电台升到第一位。
        invokeCustomAction("ex-dock-drag-Home", "下移播客")
        assertEquals(ExIntent.MoveDockItem(DockItem.Home, 1), intents.last())
        assertEquals(listOf(DockItem.Radio, DockItem.Home, DockItem.Discover, DockItem.Music), state.dockOrder)
        val radioTop = bounds("ex-dock-row-Radio").top
        val homeTop = bounds("ex-dock-row-Home").top
        assertTrue("下移后电台应排在播客上方：radio=$radioTop home=$homeTop", radioTop < homeTop)

        // 关闭搜索按钮。
        compose.onNodeWithTag("ex-dock-search-toggle").performClick()
        assertEquals(ExIntent.SetDockSearchVisible(false), intents.last())
        assertFalse(state.dockSearchVisible)

        // 自定义后出现「恢复默认」，一键恢复顺序 / 显隐 / 搜索钮。
        compose.onNodeWithTag("ex-dock-reset").performClick()
        assertEquals("intents=$intents", ExIntent.ResetDock, intents.last())
        compose.waitForIdle()
        assertEquals(DockLayoutRules.DEFAULT_ORDER, state.dockOrder)
        assertTrue(state.dockHidden.isEmpty())
        assertTrue(state.dockSearchVisible)
        compose.onAllNodesWithTag("ex-dock-reset").assertCountEquals(0)
    }

    @Test
    fun dock_sheet_drag_handle_reorders_on_touch() {
        launchSheet(baseState().copy(extras = ExUiExtras(musicHomeAvailable = true)))
        val radioTop0 = bounds("ex-dock-row-Radio").top
        val discoverTop0 = bounds("ex-dock-row-Discover").top
        val stepPx = discoverTop0 - radioTop0
        assertTrue("相邻两行间距应为正：step=$stepPx", stepPx > 0f)

        compose.onNodeWithTag("ex-dock-drag-Radio").performTouchInput {
            down(center)
            moveBy(Offset(0f, stepPx * 0.75f))
            moveBy(Offset(0f, stepPx * 0.2f))
            up()
        }
        compose.waitForIdle()
        assertEquals(ExIntent.MoveDockItem(DockItem.Radio, 1), intents.last())
        assertEquals(listOf(DockItem.Home, DockItem.Discover, DockItem.Radio, DockItem.Music), state.dockOrder)
        assertTrue("拖动松手后应落位到发现之后", bounds("ex-dock-row-Discover").top < bounds("ex-dock-row-Radio").top)
        val rowHeight = bounds("ex-dock-row-Home").height
        assertEquals("松手后不应保留浮起放大", rowHeight, bounds("ex-dock-row-Radio").height, 0.5f)
    }

    @Test
    fun dock_sheet_marks_unavailable_tabs_and_disables_their_switches() {
        launchSheet(
            baseState().copy(
                moduleDiscover = false,
                extras = ExUiExtras(musicHomeAvailable = false),
            ),
        )
        compose.onNodeWithText("模块已关闭").assertExists()
        compose.onAllNodesWithText("暂无音源").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-dock-row-Music").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-dock-toggle-Discover").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-dock-toggle-Music").assertCountEquals(0)
        // 可用的电台仍有开关。
        compose.onNodeWithTag("ex-dock-toggle-Radio").assertExists()
        // 摘要只列实际显示页签。
        assertEquals("播客·电台", exDockSummary(state))
    }

    @Test
    fun demo_reducer_routes_dock_intents() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenDockSettings)
        assertEquals(ExSheet.Dock, c.state.sheet)
        c.send(ExIntent.ToggleDockItem(DockItem.Radio))
        assertTrue(DockItem.Radio in c.state.dockHidden)
        c.send(ExIntent.MoveDockItem(DockItem.Radio, -1))
        assertEquals(listOf(DockItem.Radio, DockItem.Home, DockItem.Discover, DockItem.Music), c.state.dockOrder)
        c.send(ExIntent.SetDockSearchVisible(false))
        assertFalse(c.state.dockSearchVisible)
        c.send(ExIntent.ResetDock)
        assertEquals(DockLayoutRules.DEFAULT_ORDER, c.state.dockOrder)
        assertTrue(c.state.dockHidden.isEmpty())
        assertTrue(c.state.dockSearchVisible)
    }
}

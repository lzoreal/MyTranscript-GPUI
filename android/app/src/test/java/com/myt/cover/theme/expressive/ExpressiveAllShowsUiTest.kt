package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「全部节目」页界面验收（对应经典封面墙「全部」分段）：
 * - 入口：发现页「本站目录」标题右侧「全部」、全部功能里「全部节目」；
 * - 行的呈现：封面 + 名称 + 「主播 · 频率 · 分类」+ 未读计数，点行进节目详情、返回键发 Back；
 * - 空态：目录为空时只留「还没有节目」，不出现计数；
 * - 找到的节目按整份目录顺序展示（不只本站目录前 4 档）。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveAllShowsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val shows = eps.map { it.show }.distinctBy { it.id }
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun allRows() = shows.mapIndexed { i, s ->
        ExpressiveMapping.showRow(s, unread = if (i == 0) 3 else 0, subscribed = i == 0)
    }

    /** 只落导航与 Sheet 这两类可观察状态；业务意图全部记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenDiscover -> s.copy(view = ExView.Discover, sheet = ExSheet.None, chartOpen = false)
        ExIntent.OpenAllShows -> s.copy(view = ExView.AllShows, sheet = ExSheet.None, chartOpen = false, allShows = allRows())
        ExIntent.OpenFeatures -> s.copy(sheet = ExSheet.Features)
        is ExIntent.OpenShow -> s.copy(view = ExView.ShowDetail, showId = i.id, sheet = ExSheet.None)
        ExIntent.Back -> s.copy(view = ExView.Discover, allShows = emptyList(), showId = null)
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None)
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
    fun discover_catalog_all_entry_and_features_entry_open_all_shows() {
        val discover = ExpressiveMapping.discover(
            shows = shows,
            episodesCount = { id -> eps.count { it.show.id == id } },
            subscribed = { it == shows[0].id },
            chip = null,
        )
        launch(ExUiState(view = ExView.Discover, episodes = eps, discover = discover))

        // 发现页已移除「全部节目」跳转入口；从「全部功能」里的宽条入口进入全部节目页
        compose.onAllNodesWithContentDescription("全部节目").assertCountEquals(0)
        compose.onNodeWithContentDescription("我的").assertExists()
        compose.onNodeWithContentDescription("设置").assertExists()
        compose.onAllNodesWithText("全部节目").assertCountEquals(0)

        state = ExUiState(view = ExView.Home, sheet = ExSheet.Features, episodes = eps)
        intents.clear()
        compose.onNodeWithText("全部节目").performClick()
        assertEquals(ExIntent.OpenAllShows, intents.last())
        assertEquals(ExView.AllShows, state.view)
        assertEquals(ExSheet.None, state.sheet)

        // 全部节目页：标题 + 计数 + 整份目录（超出本站目录前 4 档）
        compose.onNodeWithText("全部节目").assertExists()
        compose.onNodeWithText("${shows.size} 档").assertExists()
        assertEquals(allRows().map { it.id }, state.allShows.map { it.id })
        compose.onAllNodesWithText(shows[0].name).onFirst().assertExists()
        compose.onAllNodesWithText(allRows()[0].meta).onFirst().assertExists()

        // 返回键 → Back 并回发现页（不再依赖发现页入口）
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(ExIntent.Back, intents.last())
    }

    @Test
    fun all_shows_rows_show_meta_unread_open_detail_and_empty_state() {
        val rows = allRows()
        launch(ExUiState(view = ExView.AllShows, episodes = eps, allShows = rows))

        // 第一行：名称 + 「主播 · 频率 · 分类」+ 未读计数
        val first = rows[0]
        compose.onNodeWithText(first.name).assertExists()
        compose.onAllNodesWithText(first.meta).onFirst().assertExists()
        compose.onNodeWithText("3").assertExists()
        compose.onAllNodesWithText("3").assertCountEquals(1)

        // 点行 → OpenShow
        compose.onNodeWithText(first.name).performClick()
        assertEquals(ExIntent.OpenShow(first.id), intents.last())
        assertEquals(ExView.ShowDetail, state.view)

        // 空态：只剩「还没有节目」，不出现计数，也没有行
        state = ExUiState(view = ExView.AllShows, episodes = eps, allShows = emptyList())
        compose.onNodeWithText("还没有节目").assertExists()
        compose.onAllNodesWithText("${shows.size} 档").assertCountEquals(0)
        compose.onAllNodesWithText(first.name).assertCountEquals(0)
    }
}
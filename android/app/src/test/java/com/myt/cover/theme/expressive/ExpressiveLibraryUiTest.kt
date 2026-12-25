package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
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
 * 表现力主题「我的播客」（订阅节目库，对应经典 LibraryScreen）界面验收：
 * - 入口：「我的」页「浏览」分组里的「我的播客」、全部功能里的「我的播客」；
 * - 页面：标题、视图切换 / 添加播客按钮、库内搜索（占位 / 输入 / 清除）、四枚筛选芯片、
 *   行（封面 + 名称 + 「N 集 · 频率」+ 未读计数）与双列网格两种形态、空态（无订阅 / 无匹配）；
 * - 添加订阅浮层：标题、地址输入（占位 / 输入 / 清空）、「订阅这个地址」、「从 OPML 导入」、推荐订阅、关闭。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveLibraryUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val shows = eps.map { it.show }.distinctBy { it.id }
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun sampleMe() = ExMe(
        monthHours = 9, monthMinutes = 0, weekBars = emptyList(), weekLabel = "3时30分",
        monthFinished = 12, streakDays = 5, monthRead = 4, inboxUnread = 2, queueCount = 6,
        historyCount = 3, downloadCount = 3, favoriteCount = 5, excerptCount = 2,
        bookmarkCount = 2, noteCount = 2, statsEnabled = true,
    )

    /** 我的播客两行：第一档带 3 条未读，第二档干净（零未读）。 */
    private fun libraryRows() = shows.take(2).mapIndexed { i, s ->
        ExpressiveMapping.libraryRow(s, episodeCount = eps.count { it.show.id == s.id }, unread = if (i == 0) 3 else 0, subscribed = true)
    }

    private fun recommended() = listOf(
        ExpressiveMapping.showRow(shows.first { it.id == "daily" }, unread = 2, subscribed = false),
    )

    /** 只落导航 / 浮层 / 筛选这些可观察状态；业务意图全部记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenMe -> s.copy(view = ExView.Me, sheet = ExSheet.None)
        ExIntent.OpenFeatures -> if (s.view == ExView.Home) s.copy(sheet = ExSheet.Features) else s
        ExIntent.OpenLibrary -> s.copy(view = ExView.Library, sheet = ExSheet.None, library = libraryRows())
        is ExIntent.SetLibraryChip -> s.copy(libraryChip = i.chip)
        is ExIntent.SetLibraryQuery -> s.copy(libraryQuery = i.query)
        ExIntent.ToggleLibraryView -> s.copy(libraryGrid = !s.libraryGrid)
        ExIntent.OpenAddFeed -> s.copy(sheet = ExSheet.AddFeed, feedInput = "", feedRecommended = recommended())
        is ExIntent.SetFeedInput -> s.copy(feedInput = i.query)
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None, feedInput = "", feedRecommended = emptyList())
        ExIntent.ImportOpml -> s.copy(sheet = ExSheet.None, feedInput = "", feedRecommended = emptyList())
        is ExIntent.OpenShow -> s.copy(view = ExView.ShowDetail, showId = i.id, sheet = ExSheet.None, feedRecommended = emptyList())
        ExIntent.Back -> s.copy(view = ExView.Home, library = emptyList(), libraryChip = ExLibChip.All, libraryQuery = "")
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
    fun me_and_features_entries_open_library_and_header_actions_navigate() {
        launch(ExUiState(view = ExView.Me, episodes = emptyList(), me = sampleMe()))
        // 「我的」页「浏览」分组（LazyColumn 第 4 项）→「我的播客」→ OpenLibrary
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(3)
        compose.onNodeWithText("我的播客").performClick()
        assertEquals(ExIntent.OpenLibrary, intents.last())
        assertEquals(ExView.Library, state.view)

        // 页面头：标题 + 两个按钮；行名称 / 「N 集 · 频率」/ 未读计数都在
        val rows = libraryRows()
        compose.onNodeWithText("我的播客").assertExists()
        compose.onNodeWithText("在我的播客中搜索").assertExists()
        ExLibChip.entries.forEach { compose.onNodeWithText(it.label).assertExists() }
        compose.onNodeWithText(rows[0].name).assertExists()
        assertTrue(rows[0].meta.endsWith(" 集 · ${shows[0].freq}"))
        compose.onAllNodesWithText(rows[0].meta).onFirst().assertExists()
        compose.onNodeWithText("3").assertExists()
        compose.onNodeWithText(rows[1].name).assertExists()

        // 点行 → OpenShow
        compose.onNodeWithText(rows[1].name).performClick()
        assertEquals(ExIntent.OpenShow(rows[1].id), intents.last())
        assertEquals(ExView.ShowDetail, state.view)

        // 回我的播客页：芯片 → SetLibraryChip；切换视图 → ToggleLibraryView；添加播客 → OpenAddFeed；返回 → Back
        state = state.copy(view = ExView.Library, library = rows, showId = null)
        intents.clear()
        compose.onNodeWithText(ExLibChip.Unread.label).performClick()
        assertEquals(ExIntent.SetLibraryChip(ExLibChip.Unread), intents.last())
        assertEquals(ExLibChip.Unread, state.libraryChip)
        compose.onNodeWithContentDescription("切换视图").performClick()
        assertEquals(ExIntent.ToggleLibraryView, intents.last())
        assertTrue(state.libraryGrid)
        compose.onNodeWithContentDescription("添加播客").performClick()
        assertEquals(ExIntent.OpenAddFeed, intents.last())
        assertEquals(ExSheet.AddFeed, state.sheet)
        // 关掉浮层再点返回
        compose.runOnIdle { state = state.copy(sheet = ExSheet.None) }
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)

        // 全部功能里的宽条入口「我的播客」也能直达
        state = ExUiState(view = ExView.Home, sheet = ExSheet.Features, episodes = eps)
        intents.clear()
        compose.onNodeWithText("我的播客").performClick()
        assertEquals(ExIntent.OpenLibrary, intents.last())
        assertEquals(ExView.Library, state.view)
        assertEquals(ExSheet.None, state.sheet)
    }

    @Test
    fun library_search_grid_list_and_empty_states() {
        val rows = libraryRows()
        launch(ExUiState(view = ExView.Library, episodes = eps, library = rows))

        // 搜索框输入单个字符 → SetLibraryQuery
        compose.onNodeWithContentDescription("在我的播客中搜索").performTextInput("a")
        assertEquals(ExIntent.SetLibraryQuery("a"), intents.last())
        assertEquals("a", state.libraryQuery)

        // 有搜索词时出现清除键：点它 → SetLibraryQuery("")
        compose.onNodeWithContentDescription("清除搜索").performClick()
        assertEquals(ExIntent.SetLibraryQuery(""), intents.last())
        assertEquals("", state.libraryQuery)
        compose.onAllNodes(hasContentDescription("清除搜索")).assertCountEquals(0)

        // 双列网格：标题、芯片、行名称仍在，且行点击照常发 OpenShow
        compose.runOnIdle { state = state.copy(libraryGrid = true) }
        compose.onNodeWithContentDescription("切换视图").assertExists()
        compose.onNodeWithText(rows[0].name).performClick()
        assertEquals(ExIntent.OpenShow(rows[0].id), intents.last())

        // 空态：有搜索词 → 「没有匹配的播客」；无搜索词 → 「还没有订阅节目」
        compose.runOnIdle { state = state.copy(view = ExView.Library, library = emptyList(), libraryQuery = "zzz") }
        compose.onNodeWithText("没有匹配的播客").assertExists()
        compose.runOnIdle { state = state.copy(libraryQuery = "") }
        compose.onNodeWithText("还没有订阅节目").assertExists()
        compose.onAllNodesWithText(rows[0].name).assertCountEquals(0)
    }

    @Test
    fun add_feed_sheet_input_clear_submit_opml_recommended_and_close() {
        launch(ExUiState(view = ExView.Library, episodes = eps, sheet = ExSheet.AddFeed, feedRecommended = recommended()))

        // 浮层骨架：标题 + 占位 + 主按钮 + OPML 行 + 推荐订阅
        compose.onNodeWithText("添加订阅").assertExists()
        compose.onNodeWithText("粘贴 RSS 地址或节目链接").assertExists()
        compose.onNodeWithText("订阅这个地址").assertExists()
        compose.onNodeWithText("从 OPML 导入").assertExists()
        compose.onNodeWithText("推荐订阅").assertExists()
        val rec = recommended().single()
        compose.onNodeWithText(rec.name).assertExists()

        // 输入地址 → SetFeedInput；再点主按钮 → AddFeed(当前输入)
        compose.onNodeWithContentDescription("粘贴 RSS 地址或节目链接").performTextInput("https://example.com/feed.xml")
        assertEquals(ExIntent.SetFeedInput("https://example.com/feed.xml"), intents.last())
        compose.onNodeWithText("订阅这个地址").performClick()
        assertEquals(ExIntent.AddFeed("https://example.com/feed.xml"), intents.last())

        // 有输入才出现「清空订阅地址」：点它 → SetFeedInput("")
        compose.onNodeWithContentDescription("清空订阅地址").performClick()
        assertEquals(ExIntent.SetFeedInput(""), intents.last())
        assertEquals("", state.feedInput)
        compose.onAllNodes(hasContentDescription("清空订阅地址")).assertCountEquals(0)

        // 「从 OPML 导入」→ ImportOpml；推荐订阅点行 → OpenShow；关闭键 → CloseSheet
        compose.onNodeWithText("从 OPML 导入").performClick()
        assertEquals(ExIntent.ImportOpml, intents.last())
        compose.runOnIdle { state = state.copy(sheet = ExSheet.AddFeed, feedRecommended = recommended()) }
        compose.onNodeWithText(rec.name).performClick()
        assertEquals(ExIntent.OpenShow(rec.id), intents.last())
        compose.runOnIdle { state = state.copy(sheet = ExSheet.AddFeed, feedRecommended = recommended()) }
        compose.onNodeWithContentDescription("关闭添加订阅").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
        assertEquals(ExSheet.None, state.sheet)
    }
}
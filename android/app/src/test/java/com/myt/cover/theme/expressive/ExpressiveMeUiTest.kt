package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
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
 * 表现力主题「我的」界面验收：全部功能浮层入口、本月大数字与 7 日脉冲、四列摘要、四个数字捷径、
 * 各分组行意图、统计模块关闭时隐藏「统计与回顾」、返回首页。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveMeUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun sampleMe(
        statsEnabled: Boolean = true,
        inboxUnread: Int = 2,
        monthHours: Int = 9,
        monthMinutes: Int = 0,
    ) = ExMe(
        monthHours = monthHours,
        monthMinutes = monthMinutes,
        weekBars = listOf(
            ExMeBar("日", 0f, false),
            ExMeBar("一", 0.11f, false),
            ExMeBar("二", 0.33f, false),
            ExMeBar("三", 0.67f, false),
            ExMeBar("四", 0.22f, false),
            ExMeBar("五", 0f, false),
            ExMeBar("六", 1f, true),
        ),
        weekLabel = "3 小时 30 分钟",
        monthFinished = 12,
        streakDays = 5,
        monthRead = 4,
        inboxUnread = inboxUnread,
        queueCount = 6,
        historyCount = 3,
        downloadCount = 3,
        favoriteCount = 5,
        excerptCount = 2,
        bookmarkCount = 2,
        noteCount = 2,
        statsEnabled = statsEnabled,
    )

    /** 只落浮层 / 视图 / 返回等导航；分组行意图只记录（保持停在「我的」页）。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        // 首页底栏「全部功能」才展开浮层；我的页里的「全部功能」行只记录意图、不盖浮层
        ExIntent.OpenFeatures -> if (s.view == ExView.Home) s.copy(sheet = ExSheet.Features) else s
        ExIntent.OpenMe -> s.copy(view = ExView.Me, sheet = ExSheet.None)
        ExIntent.Back -> s.copy(view = ExView.Home, sheet = ExSheet.None)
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

    /** 按 LazyColumn 序号滚到对应项（0 头部 / 1 本月 / 2 捷径 / 3 浏览 / 4 资料 / 5 数据 / 6 工具 / 7 应用）。 */
    private fun scrollToIndex(index: Int) {
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(index)
    }

    @Test
    fun features_sheet_entry_into_me_shows_month_big_numbers_bars_and_summary() {
        launch(ExUiState(view = ExView.Home, sheet = ExSheet.Features, episodes = emptyList(), nowPlayingId = null, isPlaying = false, me = sampleMe()))
        // 全部功能浮层里新增「我的」入口（底栏已无「全部功能」标签，由「我的」页入口进入本浮层）
        compose.onNodeWithText("我的").performClick()
        assertEquals(ExIntent.OpenMe, intents.last())
        assertEquals(ExView.Me, state.view)
        // 标题 + 设置圆钮
        compose.onNodeWithText("我的").assertExists()
        compose.onNodeWithContentDescription("设置").assertExists()
        // 本月收听：9 小时 0 分钟 + 摘要四列
        compose.onNodeWithText("本月收听").assertExists()
        compose.onAllNodesWithText("9").onFirst().assertExists()
        compose.onNodeWithText("小时").assertExists()
        compose.onNodeWithText("0").assertExists()
        compose.onNodeWithText("分钟").assertExists()
        compose.onNodeWithText("3 小时 30 分钟").assertExists()
        compose.onNodeWithText("12 集").assertExists()
        compose.onNodeWithText("5 天").assertExists()
        compose.onNodeWithText("4 集").assertExists()
        compose.onNodeWithText("本周").assertExists()
        compose.onNodeWithText("听完").assertExists()
        compose.onNodeWithText("连续").assertExists()
        compose.onNodeWithText("已读").assertExists()
        // 7 日脉冲标签
        for (label in listOf("日", "一", "二", "三", "四", "五", "六")) compose.onNodeWithText(label).assertExists()
        // 首屏分组（底栏第三格也叫「发现」，内容行在前）
        compose.onNodeWithText("浏览").assertExists()
        compose.onAllNodesWithText("发现").onFirst().assertExists()
        compose.onAllNodesWithText("电台").onFirst().assertExists() // 分组行 + 底栏「电台」
    }

    @Test
    fun header_and_body_share_page_gutter() {
        launch(ExUiState(view = ExView.Me, episodes = emptyList(), nowPlayingId = null, isPlaying = false, me = sampleMe()))
        val titleLeft = compose.onNodeWithText("我的").getUnclippedBoundsInRoot().left.value
        val bodyLeft = compose.onNodeWithText("本月收听").getUnclippedBoundsInRoot().left.value
        // 标题与正文同一 16dp 页边距：头栏不再叠加第二层横向内边距。
        assertEquals(bodyLeft, titleLeft, 1f)
        assertEquals(ExPageGutter.value, bodyLeft, 0.5f)
    }

    @Test
    fun shortcuts_emit_inbox_queue_history_downloads() {
        launch(ExUiState(view = ExView.Me, episodes = emptyList(), nowPlayingId = null, isPlaying = false, me = sampleMe()))
        compose.onAllNodesWithText("2").onFirst().assertExists() // 收件箱未读 2 与书签 / 笔记计数共用数字
        compose.onNodeWithText("收件箱").performClick()
        assertEquals(ExIntent.OpenInbox, intents.last())
        compose.onNodeWithText("队列").performClick()
        assertEquals(ExIntent.OpenQueue, intents.last())
        compose.onNodeWithText("历史").performClick()
        assertEquals(ExIntent.OpenHistory, intents.last())
        compose.onAllNodesWithText("下载").onFirst().performClick()
        assertEquals(ExIntent.OpenDownloads, intents.last())
    }

    @Test
    fun section_rows_emit_discover_radio_favorites_notes_tabs_stats_local_and_settings() {
        launch(ExUiState(view = ExView.Me, episodes = emptyList(), nowPlayingId = null, isPlaying = false, me = sampleMe()))
        // 底栏第三格也是「发现」（内容行在前）
        compose.onAllNodesWithText("发现").onFirst().performClick()
        assertEquals(ExIntent.OpenDiscover, intents.last())
        compose.onAllNodesWithText("电台").onFirst().performClick()
        assertEquals(ExIntent.OpenRadio, intents.last())

        scrollToIndex(4) // 资料
        compose.onNodeWithText("收藏").performClick()
        assertEquals(ExIntent.OpenFavorites, intents.last())
        compose.onNodeWithText("摘录").performClick()
        assertEquals(ExIntent.OpenNotesAt(ExNoteTab.Excerpts), intents.last())
        compose.onNodeWithText("书签").performClick()
        assertEquals(ExIntent.OpenNotesAt(ExNoteTab.Bookmarks), intents.last())
        compose.onNodeWithText("笔记").performClick()
        assertEquals(ExIntent.OpenNotesAt(ExNoteTab.Notes), intents.last())

        scrollToIndex(5) // 数据
        compose.onNodeWithText("收听统计").performClick()
        assertEquals(ExIntent.OpenStats, intents.last())

        // 工具节：上方的「全部功能」行与底栏按钮共用文案，取内容行（先出现）
        scrollToIndex(6)
        compose.onNodeWithText("本地文件").performClick()
        assertEquals(ExIntent.OpenLocalFiles, intents.last())
        compose.onAllNodesWithText("全部功能").onFirst().performClick()
        assertEquals(ExIntent.OpenFeatures, intents.last())

        scrollToIndex(7) // 应用
        compose.onNodeWithText("设置").performClick()
        assertEquals(ExIntent.OpenSettings, intents.last())
    }

    @Test
    fun stats_module_off_hides_stats_section() {
        launch(
            ExUiState(
                view = ExView.Me, episodes = emptyList(), nowPlayingId = null, isPlaying = false,
                me = sampleMe(statsEnabled = false),
            )
        )
        // 头部圆钮（contentDescription「设置」）在首屏；统计模块关闭 → 首屏无「数据」节
        compose.onNodeWithContentDescription("设置").assertExists()
        compose.onNodeWithText("数据").assertDoesNotExist()
        // 无「数据」节后序号前移：5 = 工具，6 = 应用
        scrollToIndex(5)
        compose.onNodeWithText("本地文件").assertExists()
        compose.onNodeWithText("收听统计").assertDoesNotExist()
        scrollToIndex(6)
        compose.onNodeWithText("应用").assertExists()
        compose.onAllNodesWithText("设置").assertCountEquals(1)
    }

    @Test
    fun modules_off_hide_discover_local_and_cards_entries_and_dock_tab() {
        launch(
            ExUiState(
                view = ExView.Me, episodes = emptyList(), nowPlayingId = null, isPlaying = false,
                me = sampleMe(statsEnabled = true),
                moduleDiscover = false, moduleNotes = false, moduleLocal = false, cardsEnabled = false,
            )
        )
        // 发现模块关闭：底栏第三格与「我的 · 浏览」里的发现行都不再出现
        compose.onAllNodesWithText("发现").assertCountEquals(0)
        compose.onNodeWithContentDescription("设置").assertExists()
        // 资料节只剩收藏，摘录 / 书签 / 笔记三行随笔记模块隐藏
        scrollToIndex(3)
        compose.onNodeWithText("收藏").assertExists()
        listOf("摘录", "书签", "笔记").forEach { label ->
            compose.onAllNodesWithText(label).assertCountEquals(0)
        }
        // 工具节只剩「全部功能」，本地文件 / 学习卡片行隐藏
        scrollToIndex(5)
        compose.onNodeWithText("本地文件").assertDoesNotExist()
        compose.onNodeWithText("学习卡片").assertDoesNotExist()
        scrollToIndex(6)
        compose.onAllNodesWithText("全部功能").onFirst().assertExists()
    }

    @Test
    fun back_from_notes_returns_home() {
        launch(ExUiState(view = ExView.Me, episodes = emptyList(), nowPlayingId = null, isPlaying = false, me = sampleMe()))
        scrollToIndex(4) // 资料
        compose.onNodeWithText("摘录").performClick()
        assertEquals(ExIntent.OpenNotesAt(ExNoteTab.Excerpts), intents.last())
        val tabIntent = intents.last() as ExIntent.OpenNotesAt
        assertEquals(ExNoteTab.Excerpts, tabIntent.tab)
        // 模拟桥接把视图切到「摘录与笔记」，再按返回回首页
        compose.runOnIdle { state = state.copy(view = ExView.Notes, noteTab = tabIntent.tab) }
        compose.runOnIdle { state = reduce(state, ExIntent.Back) }
        assertEquals(ExView.Home, state.view)
        compose.runOnIdle { state = state.copy(view = ExView.Me, me = sampleMe()) }
        scrollToIndex(7)
        compose.onNodeWithText("应用").assertExists()
    }
}
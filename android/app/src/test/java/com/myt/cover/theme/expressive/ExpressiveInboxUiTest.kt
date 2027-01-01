package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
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
 * 表现力主题「收件箱」界面验收：首页入口（未读角标）/ 列表（未读圆点、标已读、移除、点开起播）/
 * 关闭自动收件箱与空态。全部用例保持 isPlaying=false，避免无限动画阻塞测试时钟。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveInboxUiTest {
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

    private fun twoRows() = listOf(
        ExInboxItem(eps[0], unread = true),
        ExInboxItem(eps[1], unread = false),
    )

    /** 只落导航这类界面态；收件箱动作只记录意图，由断言核对。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenMe -> s.copy(view = ExView.Me, sheet = ExSheet.None)
        ExIntent.OpenInbox -> s.copy(view = ExView.Inbox, sheet = ExSheet.None)
        is ExIntent.OpenInboxItem -> s.copy(
            view = ExView.Player,
            nowPlayingId = i.id,
            heroId = i.id,
            isPlaying = false,
            inbox = s.inbox.map { if (it.episode.id == i.id) it.copy(unread = false) else it },
        )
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
    fun home_header_inbox_entry_shows_unread_count_and_opens_inbox() {
        launch(ExUiState(episodes = eps, nowPlayingId = eps[0].id, inboxUnread = 3, me = sampleMe(inboxUnread = 3)))
        // SimpMusic 风页头：收件箱收进「我的」页快捷方式（未读数字用主色高亮）。
        compose.onNodeWithContentDescription("我的").performClick()
        assertEquals(ExIntent.OpenMe, intents.last())
        compose.onNodeWithText("收件箱").performClick()
        assertEquals(ExIntent.OpenInbox, intents.last())
        // 已进入收件箱页：页头标题（Dock 里没有「收件箱」标签，只此一处）+ 无条目时的空态
        compose.onAllNodesWithText("收件箱").assertCountEquals(1)
        compose.onNodeWithText("收件箱是空的").assertExists()
    }

    @Test
    fun home_inbox_has_no_header_entry_and_me_shortcut_dispatches_OpenInbox() {
        launch(ExUiState(episodes = eps, nowPlayingId = eps[0].id, inboxUnread = 0, me = sampleMe(inboxUnread = 0)))
        // 首页顶栏只留头像、「全部/新单集/收藏/已下载」胶囊与外观圆钮。
        compose.onAllNodesWithContentDescription("收件箱").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("收件箱，0 条未读").assertCountEquals(0)
        compose.onNodeWithContentDescription("我的").performClick()
        compose.onNodeWithText("收件箱").performClick()
        assertEquals(ExIntent.OpenInbox, intents.last())
    }

    @Test
    fun inbox_view_lists_rows_with_unread_dot_and_dispatches_actions() {
        launch(ExUiState(view = ExView.Inbox, episodes = eps, inbox = twoRows(), inboxUnread = 1))
        compose.onAllNodesWithText("收件箱").assertCountEquals(1)
        compose.onNodeWithText("未读 1").assertExists()
        // 未读圆点只在未读行出现一次
        compose.onAllNodesWithContentDescription("未读").assertCountEquals(1)
        // 两行都在：标题 + 节目·日期
        compose.onNodeWithText(eps[0].episode.title).assertExists()
        compose.onNodeWithText(eps[1].episode.title).assertExists()
        // 标已读（未读行）/ 标未读（已读行）：行尾等宽勾形图标键 → 同一意图 ToggleInboxRead
        compose.onNodeWithContentDescription("标为已读 ${eps[0].episode.title}").performClick()
        assertEquals(ExIntent.ToggleInboxRead(eps[0].id), intents.last())
        compose.onNodeWithContentDescription("标为未读 ${eps[1].episode.title}").performClick()
        assertEquals(ExIntent.ToggleInboxRead(eps[1].id), intents.last())
        // 移除该条更新
        compose.onNodeWithContentDescription("移除 ${eps[0].episode.title}").performClick()
        assertEquals(ExIntent.RemoveInboxItem(eps[0].id), intents.last())
        // 返回播客
        compose.onNodeWithContentDescription("返回播客").performClick()
        assertEquals(ExIntent.Back, intents.last())
    }

    @Test
    fun inbox_row_click_opens_item_and_lands_on_player() {
        launch(ExUiState(view = ExView.Inbox, episodes = eps, inbox = twoRows(), inboxUnread = 1))
        compose.onNodeWithText(eps[1].episode.title).performClick()
        assertEquals(ExIntent.OpenInboxItem(eps[1].id), intents.last())
        // 演示 reducer 把点开映射成起播：落到播放页，未读圆点消失
        assertEquals(ExView.Player, state.view)
        compose.onAllNodesWithContentDescription("未读").assertCountEquals(0)
    }

    @Test
    fun inbox_all_read_header_shows_total_count() {
        launch(
            ExUiState(
                view = ExView.Inbox,
                episodes = eps,
                inbox = listOf(ExInboxItem(eps[0], unread = false)),
                inboxUnread = 0,
            )
        )
        compose.onNodeWithText("1 集").assertExists()
        compose.onAllNodesWithText("未读").assertCountEquals(0)
        compose.onNodeWithContentDescription("未读").assertDoesNotExist()
    }

    @Test
    fun inbox_empty_state_differs_when_auto_inbox_is_off() {
        launch(ExUiState(view = ExView.Inbox, episodes = eps, inbox = emptyList(), inboxAuto = false))
        compose.onNodeWithText("自动收件箱已关闭").assertExists()
        compose.onAllNodesWithText("收件箱是空的").assertCountEquals(0)
    }
}
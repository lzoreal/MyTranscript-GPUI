package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
 * 表现力主题「摘录与笔记」界面验收：全部功能里的入口 / 三段切换 / 摘录行与跳转、删单条、导出、清空二次确认 /
 * 书签与笔记行 / 空态 / 书签定位让文字稿滚到远处的目标句。全部用例保持 isPlaying=false。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveNotesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun excerpts() = listOf(
        ExExcerptItem(
            id = "ex-1", episodeId = eps[0].id, range = "0:12–0:28",
            text = "第一段摘录正文", source = "第 1 期 · 节目 A", startSec = 12.0,
        ),
        ExExcerptItem(
            id = "ex-2", episodeId = eps[1].id, range = "4:05–4:19",
            text = "第二段摘录正文", source = "未知单集", startSec = 245.0,
        ),
    )

    private fun bookmarks() = listOf(
        ExBookmarkItem(
            id = "bk-1", episodeId = eps[0].id, quote = "“Hello world.”",
            line = "你好，世界。", source = "节目 A · 第 12 秒", startSec = 12.0,
        ),
        ExBookmarkItem(
            id = "bk-2", episodeId = eps[1].id, quote = "“Bye.”",
            line = "", source = "未知节目 · 第 0 秒", startSec = 0.0,
        ),
    )

    private fun notes() = listOf(
        ExNoteItem(
            key = "n-1", episodeId = eps[0].id, at = 111L, quote = "“一句话”",
            body = "笔记正文一行", source = "节目 A · 12月25日 14:40",
        ),
        ExNoteItem(
            key = "n-2", episodeId = eps[1].id, at = 222L, quote = "“只有引用”",
            body = "", source = "12月26日 14:40",
        ),
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.OpenNotes -> s.copy(view = ExView.Notes, sheet = ExSheet.None)
        is ExIntent.SetNoteTab -> s.copy(noteTab = i.tab)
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
    fun features_sheet_entry_opens_notes_page() {
        launch(ExUiState(view = ExView.Home, sheet = ExSheet.Features, episodes = eps, nowPlayingId = eps[0].id))
        compose.onNodeWithText("摘录与笔记").performScrollTo().performClick()
        assertEquals(ExIntent.OpenNotes, intents.last())
        assertEquals(ExView.Notes, state.view)
        assertEquals(ExSheet.None, state.sheet)
        // 已进入摘录与笔记页：标题只此一处（Sheet 已关闭）
        compose.onAllNodesWithText("摘录与笔记").assertCountEquals(1)
    }

    @Test
    fun excerpts_tab_lists_rows_and_emits_jump_delete_export_clear() {
        launch(ExUiState(view = ExView.Notes, excerpts = excerpts()))
        compose.onNodeWithText("2 / 500").assertExists()
        compose.onAllNodesWithText("0:12–0:28").assertCountEquals(1)
        compose.onNodeWithText("第一段摘录正文").assertExists()
        compose.onNodeWithText("第 1 期 · 节目 A").assertExists()
        compose.onNodeWithText("4:05–4:19").assertExists()
        compose.onNodeWithText("第二段摘录正文").assertExists()
        compose.onNodeWithText("未知单集").assertExists()

        // 点行 → 跳到那一集那一秒
        compose.onNodeWithText("第一段摘录正文").performClick()
        assertEquals(ExIntent.OpenExcerpt("ex-1"), intents.last())

        // 删单条 → 只发那一条的删除
        compose.onAllNodesWithContentDescription("删除摘录").assertCountEquals(2)
        compose.onAllNodesWithContentDescription("删除摘录")[0].performClick()
        assertEquals(ExIntent.RemoveExcerpt("ex-1"), intents.last())

        // 导出 → 交给桥接判断空否并拉起系统保存框
        compose.onNodeWithText("导出").performClick()
        assertEquals(ExIntent.ExportExcerpts, intents.last())

        // 点「清空」先出二次确认，取消不丢数据、不删
        compose.onNodeWithText("清空").performClick()
        compose.onNodeWithText("清空 2 条摘录？").assertExists()
        compose.onNodeWithText("清空后不可恢复。").assertExists()
        compose.onNodeWithText("取消").performClick()
        compose.onAllNodesWithText("清空 2 条摘录？").assertCountEquals(0)
        assertTrue(intents.none { it == ExIntent.ClearExcerpts })

        // 再来一次，点确认（弹层里的「清空」在页面动作之后）才真清空
        compose.onNodeWithText("清空").performClick()
        compose.onAllNodesWithText("清空").onLast().performClick()
        assertEquals(ExIntent.ClearExcerpts, intents.last())
        compose.onAllNodesWithText("清空 2 条摘录？").assertCountEquals(0)
    }

    @Test
    fun excerpts_empty_state_hides_count_and_actions() {
        launch(ExUiState(view = ExView.Notes, excerpts = emptyList()))
        compose.onNodeWithText("还没有摘录").assertExists()
        compose.onAllNodesWithText("导出").assertCountEquals(0)
        compose.onAllNodesWithText("清空").assertCountEquals(0)
        compose.onAllNodesWithText("0 / 500").assertCountEquals(0)
    }

    @Test
    fun tabs_switch_between_excerpts_bookmarks_notes_and_rows_emit_open() {
        launch(
            ExUiState(
                view = ExView.Notes,
                excerpts = excerpts(),
                bookmarks = bookmarks(),
                notes = notes(),
            ),
        )
        // 默认摘录段
        compose.onAllNodesWithText("0:12–0:28").assertCountEquals(1)

        // 切到书签
        compose.onNodeWithText("书签").performClick()
        assertEquals(ExIntent.SetNoteTab(ExNoteTab.Bookmarks), intents.last())
        assertEquals(ExNoteTab.Bookmarks, state.noteTab)
        compose.onAllNodesWithText("0:12–0:28").assertCountEquals(0)
        compose.onNodeWithText("“Hello world.”").assertExists()
        compose.onNodeWithText("你好，世界。").assertExists()
        compose.onNodeWithText("节目 A · 第 12 秒").assertExists()
        compose.onNodeWithText("“Bye.”").assertExists()
        compose.onNodeWithText("未知节目 · 第 0 秒").assertExists()
        // 书签行不留导出 / 清空动作
        compose.onAllNodesWithText("导出").assertCountEquals(0)
        compose.onAllNodesWithText("清空").assertCountEquals(0)

        compose.onNodeWithText("“Hello world.”").performClick()
        assertEquals(ExIntent.OpenBookmark("bk-1"), intents.last())

        // 切到笔记
        compose.onNodeWithText("笔记").performClick()
        assertEquals(ExIntent.SetNoteTab(ExNoteTab.Notes), intents.last())
        assertEquals(ExNoteTab.Notes, state.noteTab)
        compose.onNodeWithText("“一句话”").assertExists()
        compose.onNodeWithText("笔记正文一行").assertExists()
        compose.onNodeWithText("节目 A · 12月25日 14:40").assertExists()
        compose.onNodeWithText("“只有引用”").assertExists()
        compose.onNodeWithText("12月26日 14:40").assertExists()

        compose.onNodeWithText("“一句话”").performClick()
        assertEquals(ExIntent.OpenNote(eps[0].id, 111L), intents.last())
    }

    @Test
    fun bookmarks_and_notes_have_own_empty_states() {
        launch(ExUiState(view = ExView.Notes, noteTab = ExNoteTab.Bookmarks, bookmarks = emptyList()))
        compose.onNodeWithText("还没有书签").assertExists()
        compose.onNodeWithText("笔记").performClick()
        compose.onNodeWithText("还没有笔记").assertExists()
        compose.onNodeWithText("还没有书签").assertDoesNotExist()
    }

    @Test
    fun transcript_jump_scrolls_far_target_line_into_view() {
        val long = eps[0].copy(
            transcript = (0 until 60).map { i ->
                ExTranscriptLine(i * 8.0, i * 8.0 + 8.0, "远行第 $i 句")
            },
        )
        // 播放位置在 0（当前句第 0 行），书签定位在第 52 行：必须滚到并组合出远处那句
        launch(
            ExUiState(
                view = ExView.Transcript,
                episodes = listOf(long),
                heroId = long.id,
                nowPlayingId = long.id,
                positionMs = 0L,
                isPlaying = false,
                trJumpSec = 420.0,
            ),
        )
        compose.onNodeWithText("远行第 52 句").assertExists()
        compose.onNodeWithText("远行第 0 句").assertDoesNotExist()
    }
}
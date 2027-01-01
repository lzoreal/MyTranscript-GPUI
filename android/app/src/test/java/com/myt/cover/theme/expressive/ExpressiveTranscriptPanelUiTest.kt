package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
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
 * 表现力主题「字幕页本集分段」界面验收（对齐经典 ReaderTabBar / ReaderExtraPanel）：
 * - 顶栏下五个分段：文字稿 / 笔记 / 书签 / 生词 / 章节；切到非文字稿分段时隐藏查词·查找·更多与时间条，换成本集面板；
 * - 笔记：只列当前集（引用句 + 正文 + 出处），点行回文字稿；
 * - 书签：只列当前集（原句 + 译文 + 出处 + 时间点），点行跳秒并回文字稿（该集无音频时不切回）；
 * - 生词：整本按加入时间倒序（单词 + 学习中/已掌握 + 释义 + 语境句），点行切换已掌握、✕ 移除；
 * - 章节：本集章节（标题 + 起点），点行跳章并回文字稿；空 / 加载中各一句状态。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveTranscriptPanelUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private val vocabItems = listOf(
        ExVocabItem("resonance", "共鸣；回声", known = false, context = "Noise is signal that has not been read yet.", at = 200L),
        ExVocabItem("curiosity", "好奇心", known = true, at = 100L),
    )

    private fun base(
        tab: ExTrTab = ExTrTab.Text,
        episodes: List<ExEpisode> = eps,
        notes: List<ExNoteItem> = ExpressiveDemoData.notes(),
        bookmarks: List<ExBookmarkItem> = ExpressiveDemoData.bookmarks(),
        vocab: List<ExVocabItem> = vocabItems,
        chaptersLoading: Boolean = false,
    ) = ExUiState(
        view = ExView.Transcript,
        episodes = episodes,
        queue = eps.take(2),
        nowPlayingId = "ep-0",
        positionMs = 60_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
        trTab = tab,
        notes = notes,
        bookmarks = bookmarks,
        vocab = vocab,
        trChaptersLoading = chaptersLoading,
    )

    /** 只落与分段面板显示相关的状态（切分段 / 生词已掌握切换 / 移除生词），跳转意图只记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.SetTrTab -> s.copy(trTab = i.tab)
        is ExIntent.ToggleWordKnown -> s.copy(
            vocab = s.vocab.map { if (it.word == i.word) it.copy(known = !it.known) else it },
        )
        is ExIntent.RemoveWord -> s.copy(vocab = s.vocab.filterNot { it.word == i.word })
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
        // 分段栏初次进入默认收起；分段面板用例统一展开后再找分段键。
        compose.waitForIdle()
        if (compose.onAllNodesWithContentDescription("展开分段栏").fetchSemanticsNodes().isNotEmpty()) {
            compose.onNodeWithContentDescription("展开分段栏").performClick()
            compose.waitForIdle()
        }
    }

    private fun clickChip(label: String) {
        compose.onNodeWithContentDescription(label).performClick()
    }

    private fun assertNoText(label: String) {
        assertTrue("不应出现「$label」", compose.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun notes_module_off_hides_notes_and_marks_tabs_and_falls_back_to_text() {
        launch(base(tab = ExTrTab.Notes).copy(moduleNotes = false))
        // 分段只剩文字稿 / 生词 / 章节；当前分段即使停在已关闭的「笔记」也回落到文字稿正文
        for (label in listOf("文字稿", "生词", "章节")) {
            compose.onNodeWithContentDescription(label).assertExists()
        }
        assertNoText("笔记")
        assertNoText("书签")
        // 分段键现在图标下带小字，可点分段本身就是文字稿标签节点
        compose.onNode(hasText("文字稿") and hasClickAction()).assertExists()
        compose.onNodeWithContentDescription("更多").assertExists()
    }

    @Test
    fun tabs_show_five_segments_and_switch_panels() {
        launch(base())
        // 文字稿分段：图标分段键（当前项选中）+ 查词 / 查找 / 更多 收进「更多」
        for (label in listOf("文字稿", "笔记", "书签", "生词", "章节")) {
            compose.onNodeWithContentDescription(label).assertExists()
        }
        compose.onNodeWithContentDescription("文字稿").assertIsSelected()
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onAllNodesWithText("查找").assertCountEquals(0)

        // 笔记：本集笔记（ep-0 的引用句 + 正文），朗读模式入口隐藏
        clickChip("笔记")
        assertEquals(ExTrTab.Notes, state.trTab)
        compose.onNodeWithText("“先问是什么，再问为什么。”").assertExists()
        compose.onNodeWithText("听到这里暂停了一下：先描述现象，不急着解释；解释得越早，看到的越少。", substring = true).assertExists()
        assertNoText("查看查词模式")
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onAllNodesWithText("查找").assertCountEquals(0)

        // 书签：本集书签
        clickChip("书签")
        assertEquals(ExTrTab.Marks, state.trTab)
        compose.onNodeWithText("“Curiosity is not a luxury; it is a practice.”").assertExists()
        compose.onNodeWithText("0:12").assertExists()

        // 生词：整本生词
        clickChip("生词")
        assertEquals(ExTrTab.Vocab, state.trTab)
        compose.onNodeWithText("resonance").assertExists()
        compose.onNodeWithText("共鸣；回声").assertExists()
        compose.onNodeWithText("curiosity").assertExists()

        // 章节：本集章节
        clickChip("章节")
        assertEquals(ExTrTab.Series, state.trTab)
        compose.onNodeWithText("开场").assertExists()
        compose.onNodeWithText("两位临床心理学家").assertExists()
        compose.onNodeWithText("0:00").assertExists()
    }

    @Test
    fun notes_panel_lists_only_current_episode_and_click_returns_to_text() {
        launch(base(tab = ExTrTab.Notes))
        compose.onNodeWithText("“先问是什么，再问为什么。”").assertExists()
        assertNoText("“把注意力当作一种可以训练的肌肉。”")

        compose.onNode(hasText("“先问是什么，再问为什么。”") and hasClickAction()).performClick()
        assertTrue(intents.contains(ExIntent.SetTrTab(ExTrTab.Text)))
        assertEquals(ExTrTab.Text, state.trTab)
        // 回到文字稿：顶栏「更多」入口重新出现，一级不再展开文字芯片
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onAllNodesWithText("查词").assertCountEquals(0)
    }

    @Test
    fun marks_panel_lists_current_episode_and_seeks_back_to_text() {
        launch(base(tab = ExTrTab.Marks))
        compose.onNodeWithText("“Curiosity is not a luxury; it is a practice.”").assertExists()
        compose.onNodeWithText("好奇心不是奢侈品，而是一种练习。").assertExists()
        compose.onNodeWithText("${eps[0].show.name} · 第 12 秒").assertExists()
        assertNoText("“Noise is signal that has not been read yet.”")

        intents.clear()
        compose.onNode(hasText("“Curiosity is not a luxury; it is a practice.”") and hasClickAction()).performClick()
        assertEquals(listOf(ExIntent.SeekReader(12_000L), ExIntent.SetTrTab(ExTrTab.Text)), intents)
        assertEquals(ExTrTab.Text, state.trTab)
    }

    @Test
    fun marks_panel_without_audio_does_not_leave_marks() {
        val silent = eps.mapIndexed { i, e ->
            if (i == 0) e.copy(episode = e.episode.copy(audioUrl = null, videoUrl = null)) else e
        }
        launch(base(tab = ExTrTab.Marks, episodes = silent))
        compose.onNode(hasText("“Curiosity is not a luxury; it is a practice.”") and hasClickAction()).performClick()
        assertEquals(listOf<ExIntent>(ExIntent.SeekReader(12_000L)), intents)
        assertEquals(ExTrTab.Marks, state.trTab)
    }

    @Test
    fun vocab_panel_rows_toggle_known_and_remove() {
        launch(base(tab = ExTrTab.Vocab))
        // 按加入时间倒序：resonance（学习中）在前，curiosity（已掌握）在后
        compose.onNodeWithText("resonance").assertExists()
        compose.onNodeWithText("学习中").assertExists()
        compose.onNodeWithText("Noise is signal that has not been read yet.").assertExists()
        compose.onNodeWithText("curiosity").assertExists()
        compose.onNodeWithText("已掌握").assertExists()

        // 点行切换已掌握
        intents.clear()
        compose.onNode(hasText("resonance") and hasClickAction()).performClick()
        assertEquals(listOf<ExIntent>(ExIntent.ToggleWordKnown("resonance")), intents)
        assertTrue(state.vocab.first { it.word == "resonance" }.known)
        compose.onAllNodesWithText("已掌握").assertCountEquals(2)

        // 行尾 ✕ 移除生词
        intents.clear()
        compose.onNodeWithContentDescription("移除 resonance").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.RemoveWord("resonance")), intents)
        assertEquals(listOf("curiosity"), state.vocab.map { it.word })
        assertNoText("resonance")
    }

    @Test
    fun empty_states_for_notes_marks_vocab_and_chapters() {
        val noChapters = eps.mapIndexed { i, e -> if (i == 0) e.copy(chapters = emptyList()) else e }
        launch(base(tab = ExTrTab.Notes, episodes = noChapters, notes = emptyList(), bookmarks = emptyList(), vocab = emptyList()))
        compose.onNodeWithText("还没有笔记").assertExists()

        clickChip("书签")
        compose.onNodeWithText("还没有书签").assertExists()

        clickChip("生词")
        compose.onNodeWithText("生词本是空的").assertExists()

        clickChip("章节")
        compose.onNodeWithText("还没有章节").assertExists()

        // 章节加载中：空态改「正在加载章节…」
        state = state.copy(trChaptersLoading = true)
        compose.waitForIdle()
        compose.onNodeWithText("正在加载章节…").assertExists()
        assertNoText("还没有章节")
    }

    @Test
    fun chapters_panel_seeks_and_returns_to_text() {
        launch(base(tab = ExTrTab.Series))
        compose.onNodeWithText("两位临床心理学家").assertExists()
        intents.clear()
        compose.onNode(hasText("两位临床心理学家") and hasClickAction()).performClick()
        assertEquals(listOf(ExIntent.SeekReader(390_000L), ExIntent.SetTrTab(ExTrTab.Text)), intents)
        assertEquals(ExTrTab.Text, state.trTab)
    }

    @Test
    fun switching_back_to_text_restores_transcript_controls() {
        launch(base(tab = ExTrTab.Notes))
        assertNoText("查词")
        assertNoText("查找")
        clickChip("文字稿")
        assertEquals(ExTrTab.Text, state.trTab)
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onAllNodesWithText("查找").assertCountEquals(0)
    }
}
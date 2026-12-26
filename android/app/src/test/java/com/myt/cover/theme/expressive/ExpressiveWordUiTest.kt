package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「查词」界面验收（对应经典 ReaderScreen 查词模式 + ui/WordLookupSheet）：
 * - 字幕页「查词 / 退出查词」胶囊与「点单词查词」提示（专注模式不渲染）；
 * - 查词卡：标题 / 单词 / 生词状态 / 词形提示 / 出处句 / Gemini 释义（成功填入、未配置提示、失败错误）/
 *   释义输入 / 加入生词本·更新释义 / 标为已掌握·改回学习中 / 移出生词本 / 关闭。
 * AI 释义由宿主注入的 [defineWord] 替身为确定性结果，这里验的是界面与意图。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveWordUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())
    private var aiResult: Result<String> = Result.success("n. 板块；盘子")

    private fun base(
        view: ExView,
        sheet: ExSheet = ExSheet.None,
        word: ExWord? = null,
        trLookup: Boolean = false,
        trFocus: Boolean = false,
    ) = ExUiState(
        view = view,
        sheet = sheet,
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = "ep-0",
        positionMs = 28_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
        trLookup = trLookup,
        trFocus = trFocus,
        word = word,
    )

    private fun word(
        existingKnown: Boolean? = null,
        existingMeaning: String = "",
        hint: String = "疑似复数或第三人称单数形式",
        aiConfigured: Boolean = true,
    ) = ExWord(
        word = "plates",
        episodeId = "ep-0",
        sentenceEn = "The plates are shifting.",
        sentenceZh = "板块正在移动。",
        startSec = 28.7,
        existingKnown = existingKnown,
        existingMeaning = existingMeaning,
        hint = hint,
        aiConfigured = aiConfigured,
    )

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.SetTrLookup -> s.copy(trLookup = i.on)
        is ExIntent.WordTap -> s.copy(
            sheet = ExSheet.Word,
            word = word().copy(
                word = i.word,
                episodeId = i.episodeId,
                sentenceEn = i.sentenceEn,
                sentenceZh = i.sentenceZh,
                startSec = i.startSec,
            ),
        )
        ExIntent.CloseWord, ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None, word = null)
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
                    defineWord = { aiResult },
                )
            }
        }
    }

    private fun swap(next: ExUiState) {
        intents.clear()
        state = next
    }

    /* ------------------------------------------------------------ 字幕页查词模式 */

    @Test
    fun transcript_lookup_toggles_from_more_sheet_and_exits_cleanly_in_normal_mode() {
        launch(base(ExView.Transcript, trLookup = false))
        compose.onNodeWithContentDescription("更多").assertExists()
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onAllNodesWithText("查找").assertCountEquals(0)
        compose.onAllNodesWithText("退出查词").assertCountEquals(0)
        compose.onNodeWithContentDescription("更多").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.OpenTrMore), intents)

        swap(base(ExView.Transcript, trLookup = false, sheet = ExSheet.ReaderMore))
        compose.onNodeWithText("查词模式").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.SetTrLookup(true), ExIntent.CloseSheet), intents)
        assertEquals(true, state.trLookup)

        swap(base(ExView.Transcript, trLookup = true))
        compose.onNodeWithText("退出查词").assertExists()
        compose.onAllNodesWithText("查找").assertCountEquals(0)
        compose.onAllNodesWithText("查词").assertCountEquals(0)
        compose.onNodeWithText("退出查词").performClick()
        assertEquals(ExIntent.SetTrLookup(false), intents.last())

        // 专注模式：隐去顶栏与模式条，查词入口不渲染
        swap(base(ExView.Transcript, trLookup = true, trFocus = true))
        compose.onAllNodesWithText("退出查词").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("更多").assertCountEquals(0)
        compose.onAllNodesWithText("查找").assertCountEquals(0)
    }

    /* ------------------------------------------------------------ 查词卡：新词 */

    @Test
    fun word_sheet_new_word_shows_card_ai_define_fills_meaning_and_save_emits() {
        aiResult = Result.success("n. 板块；盘子")
        launch(base(ExView.Player, sheet = ExSheet.Word, word = word()))
        // 标题 / 单词 / 词形提示 / 出处句（英 + 中）
        compose.onNodeWithText("查词").assertExists()
        compose.onNodeWithText("plates").assertExists()
        compose.onNodeWithText("词形提示：疑似复数或第三人称单数形式").assertExists()
        compose.onNodeWithText("The plates are shifting.").assertExists()
        compose.onNodeWithText("板块正在移动。").assertExists()
        // 未收录：没有状态标签、主按钮是「加入生词本」、没有次操作
        compose.onAllNodesWithText("学习中").assertCountEquals(0)
        compose.onAllNodesWithText("已掌握").assertCountEquals(0)
        compose.onNodeWithText("加入生词本").assertExists()
        compose.onAllNodesWithText("更新释义").assertCountEquals(0)
        compose.onAllNodesWithText("标为已掌握").assertCountEquals(0)
        compose.onAllNodesWithText("移出生词本").assertCountEquals(0)
        // 释义框空 → 占位可见
        compose.onNodeWithText("写一句自己的释义").assertExists()

        // 用 Gemini 释义：结果填入释义框（占位消失），再保存把 AI 释义一起发出
        compose.onNodeWithText("用 Gemini 释义").performClick()
        compose.waitForIdle()
        compose.onNodeWithContentDescription("写一句自己的释义").assertTextContains("n. 板块；盘子")
        compose.onAllNodesWithText("写一句自己的释义").assertCountEquals(0)
        compose.onAllNodesWithText("AI 释义失败", substring = true).assertCountEquals(0)

        compose.onNodeWithText("加入生词本").performClick()
        assertEquals(
            ExIntent.SaveWord("plates", "ep-0", "The plates are shifting.", 28.7, "n. 板块；盘子"),
            intents.last(),
        )
    }

    @Test
    fun word_sheet_manual_meaning_is_saved_as_typed() {
        launch(base(ExView.Player, sheet = ExSheet.Word, word = word()))
        compose.onNodeWithContentDescription("写一句自己的释义").performTextInput("盘子")
        compose.onNodeWithText("加入生词本").performClick()
        assertEquals(
            ExIntent.SaveWord("plates", "ep-0", "The plates are shifting.", 28.7, "盘子"),
            intents.last(),
        )
    }

    /* ------------------------------------------------------------ 查词卡：已收录 */

    @Test
    fun word_sheet_existing_word_shows_status_prefilled_meaning_and_secondary_actions() {
        launch(base(ExView.Player, sheet = ExSheet.Word, word = word(existingKnown = false, existingMeaning = "盘子")))
        compose.onNodeWithText("学习中").assertExists()
        compose.onAllNodesWithText("已掌握").assertCountEquals(0)
        compose.onNodeWithText("更新释义").assertExists()
        compose.onAllNodesWithText("加入生词本").assertCountEquals(0)
        compose.onNodeWithContentDescription("写一句自己的释义").assertTextContains("盘子")
        compose.onNodeWithText("标为已掌握").assertExists()
        compose.onNodeWithText("移出生词本").assertExists()
        compose.onAllNodesWithText("改回学习中").assertCountEquals(0)

        // 更新释义：发出已存释义（未改词）
        compose.onNodeWithText("更新释义").performClick()
        assertEquals(
            ExIntent.SaveWord("plates", "ep-0", "The plates are shifting.", 28.7, "盘子"),
            intents.last(),
        )

        // 标为已掌握
        compose.onNodeWithText("标为已掌握").performClick()
        assertEquals(ExIntent.ToggleWordKnown("plates"), intents.last())

        // 移出生词本
        compose.onNodeWithText("移出生词本").performClick()
        assertEquals(ExIntent.RemoveWord("plates"), intents.last())

        // 已掌握：状态变「已掌握」，次按钮变「改回学习中」
        swap(base(ExView.Player, sheet = ExSheet.Word, word = word(existingKnown = true, existingMeaning = "盘子")))
        compose.onNodeWithText("已掌握").assertExists()
        compose.onAllNodesWithText("学习中").assertCountEquals(0)
        compose.onNodeWithText("改回学习中").assertExists()
        compose.onAllNodesWithText("标为已掌握").assertCountEquals(0)
        compose.onNodeWithText("改回学习中").performClick()
        assertEquals(ExIntent.ToggleWordKnown("plates"), intents.last())
    }

    /* ------------------------------------------------------------ 查词卡：AI 缺省 / 失败 / 关闭 */

    @Test
    fun word_sheet_shows_gemini_missing_hint_and_ai_failure() {
        aiResult = Result.failure(IllegalStateException("额度不足"))
        launch(base(ExView.Player, sheet = ExSheet.Word, word = word(aiConfigured = false)))
        compose.onNodeWithText("未配置 Gemini").assertExists()
        compose.onNodeWithText("用 Gemini 释义").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("AI 释义失败：额度不足").assertExists()
        // 失败不写入释义：仍是空框，保存不带释义
        compose.onNodeWithText("写一句自己的释义").assertExists()
        compose.onNodeWithText("加入生词本").performClick()
        assertEquals(
            ExIntent.SaveWord("plates", "ep-0", "The plates are shifting.", 28.7, ""),
            intents.last(),
        )

        // 已配置时不再提示缺省；无词形提示时整行不渲染
        swap(base(ExView.Player, sheet = ExSheet.Word, word = word(aiConfigured = true, hint = "")))
        compose.onAllNodesWithText("未配置 Gemini").assertCountEquals(0)
        compose.onAllNodesWithText("词形提示", substring = true).assertCountEquals(0)
    }

    @Test
    fun word_sheet_close_button_emits_close_word() {
        launch(base(ExView.Player, sheet = ExSheet.Word, word = word()))
        compose.onNodeWithContentDescription("关闭查词").performClick()
        assertEquals(ExIntent.CloseWord, intents.last())
        assertEquals(ExSheet.None, state.sheet)
        compose.onAllNodesWithText("用 Gemini 释义").assertCountEquals(0)
    }
}
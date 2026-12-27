package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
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
 * 表现力主题「学习卡片页」界面验收（对应经典 PluginCardsScreen）：
 * 插件停用（一键重新启用）/ 没有选中的单集（去发现）/ 文字稿加载中·失败（重试）/
 * 就绪（头部单集信息 + 4 张中英文卡片 + 时钟 + 去听）/ 就绪但无可做卡片的句子 / 空数据。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveCardsUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val show0 = ExpressiveDemoData.episodes().first().show
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun cards(
        enabled: Boolean = true,
        episodeId: String? = "ep-x",
        withShow: Boolean = true,
        episodeTitle: String = "第一集：开场",
        showName: String = "记忆的傲慢",
        loading: Boolean = false,
        error: String? = null,
        ready: Boolean = false,
        lines: List<ExCardLine> = emptyList(),
    ) = ExCards(
        enabled = enabled,
        episodeId = episodeId,
        show = if (withShow) show0 else null,
        episodeTitle = episodeTitle,
        showName = showName,
        loading = loading,
        error = error,
        ready = ready,
        lines = lines,
    )

    private fun line(index: Int, startSec: Double, clock: String, en: String, zh: String) =
        ExCardLine(index = index, startSec = startSec, clock = clock, en = en, zh = zh)

    private fun launch(c: ExCards?) {
        state = ExUiState(
            view = ExView.Cards, episodes = emptyList(), cards = c, cardsReturn = ExView.Home,
            nowPlayingId = "ep-x", isPlaying = false,
        )
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intent -> intents += intent })
            }
        }
    }

    private fun swap(c: ExCards?) {
        intents.clear()
        state = state.copy(cards = c)
    }

    @Test
    fun disabled_state_offers_reenable_and_back_returns() {
        launch(cards(enabled = false, episodeId = null, withShow = false, loading = false))

        compose.onNodeWithText("学习卡片已停用").assertExists()
        compose.onAllNodesWithText("去发现").assertCountEquals(0)
        compose.onNodeWithText("重新启用学习卡片").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.EnablePluginCards), intents)

        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(ExIntent.EnablePluginCards, intents.first())
        assertEquals(ExIntent.Back, intents.last())
    }

    @Test
    fun no_episode_offers_discover() {
        launch(cards(episodeId = null, withShow = false, loading = true))

        compose.onNodeWithText("还没有选中的单集").assertExists()
        compose.onAllNodesWithText("重新启用学习卡片").assertCountEquals(0)
        compose.onNodeWithText("去发现").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.OpenDiscover), intents)
    }

    @Test
    fun transcript_loading_then_error_retry() {
        launch(cards(loading = true))

        compose.onNodeWithTag("ex-skeleton").assertExists()
        compose.onAllNodesWithText("重试加载文字稿").assertCountEquals(0)

        swap(cards(error = "文字稿拉取失败：网络超时"))
        compose.onNodeWithText("文字稿拉取失败：网络超时").assertExists()
        compose.onNodeWithTag("ex-skeleton").assertDoesNotExist()
        compose.onNodeWithText("重试加载文字稿").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.ReloadCardsTranscript("ep-x")), intents)
    }

    @Test
    fun ready_renders_picked_cards_and_play_jumps_to_line_start() {
        launch(
            cards(
                ready = true,
                lines = listOf(
                    line(0, 65.0, "1:05", "Sentence A.", "第一句。"),
                    line(1, 1687.5, "28:07", "Sentence B.", "第二句。"),
                ),
            )
        )

        // 头部：单集标题 + 节目名
        compose.onNodeWithText("第一集：开场").assertExists()
        compose.onNodeWithText("记忆的傲慢").assertExists()
        // 卡片：原文带引号 / 译文 / 「节目 · 时钟」
        compose.onNodeWithText("“Sentence A.”").assertExists()
        compose.onNodeWithText("第一句。").assertExists()
        compose.onNodeWithText("“Sentence B.”").assertExists()
        compose.onNodeWithText("第二句。").assertExists()
        compose.onNodeWithText("记忆的傲慢 · 1:05").assertExists()
        compose.onNodeWithText("记忆的傲慢 · 28:07").assertExists()
        compose.onAllNodesWithText("去听").assertCountEquals(2)

        // 点第一张卡的「去听」：发 PlayCard(单集, 起始秒)
        compose.onAllNodesWithText("去听").onFirst().performClick()
        assertEquals(listOf<ExIntent>(ExIntent.PlayCard("ep-x", 65.0)), intents)
    }

    @Test
    fun ready_card_without_translation_hides_zh_line() {
        launch(
            cards(
                ready = true,
                lines = listOf(line(3, 195.0, "3:15", "Only English line.", "")),
            )
        )

        compose.onNodeWithText("“Only English line.”").assertExists()
        compose.onNodeWithText("记忆的傲慢 · 3:15").assertExists()
        compose.onNodeWithText("去听").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.PlayCard("ep-x", 195.0)), intents)
    }

    @Test
    fun ready_with_no_pickable_lines_shows_empty_hint() {
        launch(cards(ready = true, lines = emptyList()))

        compose.onNodeWithText("第一集：开场").assertExists()
        compose.onNodeWithText("这一集的文字稿没有可用来做卡片的中英文句子").assertExists()
        compose.onAllNodesWithText("去听").assertCountEquals(0)
        compose.onAllNodesWithText("重试加载文字稿").assertCountEquals(0)
    }

    @Test
    fun missing_cards_payload_shows_hint_and_back_still_works() {
        launch(null)

        compose.onNodeWithText("没有可显示的学习卡片").assertExists()
        compose.onNodeWithContentDescription("返回").performClick()
        assertTrue(intents.contains(ExIntent.Back))
    }
}
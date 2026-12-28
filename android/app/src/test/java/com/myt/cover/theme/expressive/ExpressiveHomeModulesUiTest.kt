package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import com.myt.cover.data.HomeLayoutRules
import com.myt.cover.data.HomeModule
import com.myt.cover.reader.VocabStatus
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

/** 表现力首页模块化验收：自定义排序、开关、默认关闭的新模块（更新日历 / 收听小结 / 复习生词）与交互。 */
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
        ExIntent.OpenVocabReview -> if (s.moduleTranscript) s.copy(sheet = ExSheet.VocabReview) else s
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
            extras = s.extras.copy(homeModules = HomeLayoutRules.DEFAULT_ORDER, homeHidden = HomeLayoutRules.DEFAULT_HIDDEN),
        )
        is ExIntent.SetWordStatus -> s.copy(
            vocab = s.vocab.map {
                if (it.word == i.word) {
                    it.copy(
                        known = i.status == VocabStatus.Known,
                        ignored = i.status == VocabStatus.Ignored,
                    )
                } else {
                    it
                }
            },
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

    private fun learningVocab(): List<ExVocabItem> = listOf(
        ExVocabItem(
            word = "serendipity", meaning = "意外发现", known = false,
            context = "A fortunate discovery.", at = 3_000L,
        ),
        ExVocabItem(
            word = "resonance", meaning = "共鸣；回声", known = false,
            context = "Noise is signal that has not been read yet.", at = 2_000L,
        ),
        ExVocabItem(
            word = "curiosity", meaning = "好奇心", known = true,
            context = "Curiosity is not a luxury; it is a practice.", at = 1_000L,
        ),
    )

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
        compose.onNodeWithText("已开启 9/12").assertExists()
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
        compose.onNodeWithText("已开启 8/12").assertExists()

        // 自定义后出现「恢复默认」，点击后顺序与默认开关复原（新模块回到默认关闭）。
        compose.onNodeWithTag("ex-home-mod-reset").performClick()
        assertEquals(ExIntent.ResetHomeModules, intents.last())
        compose.waitForIdle()
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, state.homeModules)
        assertEquals(HomeLayoutRules.DEFAULT_HIDDEN, state.homeHidden)
        compose.onNodeWithText("已开启 9/12").assertExists()
    }

    @Test
    fun new_module_rows_are_disabled_by_parent_modules_and_can_be_enabled_and_reset() {
        launch(
            ExUiState(
                view = ExView.Settings,
                sheet = ExSheet.HomeModules,
                moduleStats = false,
                moduleTranscript = false,
                episodes = eps,
            )
        )
        compose.onNodeWithTag("ex-home-mod-Calendar").performScrollTo()
        compose.onNodeWithTag("ex-home-mod-switch-Calendar").assertIsDisplayed()
        assertTrue(HomeModule.Calendar in state.homeHidden)
        // 三个新模块默认关闭，未自定义时不显示「恢复默认」。
        compose.onAllNodesWithTag("ex-home-mod-reset").assertCountEquals(0)

        compose.onNodeWithTag("ex-home-mod-Calendar").performScrollTo()
        compose.onNodeWithTag("ex-home-mod-switch-Calendar").performClick()
        assertEquals(ExIntent.ToggleHomeModule(HomeModule.Calendar), intents.last())
        compose.waitForIdle()
        assertFalse(HomeModule.Calendar in state.homeHidden)
        compose.onNodeWithText("已开启 10/12").assertExists()
        compose.onNodeWithTag("ex-home-mod-reset").assertExists()

        // 父模块关闭：收听小结 / 复习生词禁用并说明原因。
        compose.onNodeWithTag("ex-home-mod-Stats").performScrollTo()
        compose.onNodeWithText("收听统计已关闭").assertExists()
        compose.onNodeWithTag("ex-home-mod-switch-Stats").assertIsNotEnabled()
        compose.onNodeWithTag("ex-home-mod-Vocab").performScrollTo()
        compose.onNodeWithText("文字稿与字幕已关闭").assertExists()
        compose.onNodeWithTag("ex-home-mod-switch-Vocab").assertIsNotEnabled()
    }

    @Test
    fun new_modules_stay_hidden_by_default_even_when_data_is_ready() {
        launch(
            baseState().copy(
                calendar = ExpressiveDemoData.calendar(),
                stats = ExpressiveDemoData.stats(),
                vocab = learningVocab(),
                extras = ExUiExtras(homeModules = listOf(HomeModule.Calendar, HomeModule.Stats, HomeModule.Vocab)),
            )
        )
        compose.onAllNodesWithTag("ex-home-calendar").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-home-stats").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-home-vocab").assertCountEquals(0)
    }

    @Test
    fun new_modules_render_and_vocab_review_marks_words_known_without_closing() {
        val cal = ExpressiveDemoData.calendar()
        launch(
            baseState().copy(
                calendar = cal,
                stats = ExpressiveDemoData.stats(),
                vocab = learningVocab(),
                extras = ExUiExtras(
                    homeModules = listOf(HomeModule.Calendar, HomeModule.Stats, HomeModule.Vocab),
                    homeHidden = emptySet(),
                ),
            )
        )

        // 更新日历：预测行展示、点击进节目；右上「日历」进日历页。
        compose.onNodeWithTag("ex-home-calendar").assertExists()
        val firstPred = cal.predictions.first()
        compose.onNodeWithText("更新日历").assertExists()
        compose.onNodeWithTag("ex-home-cal-${firstPred.show.id}")
            .performScrollTo()
            .performClick()
        assertEquals(ExIntent.OpenShow(firstPred.show.id), intents.last())
        compose.onNodeWithText("日历").performClick()
        assertEquals(ExIntent.OpenCalendar, intents.last())

        // 收听小结：本周 / 连续 / 本月听完，卡片与右上键都进统计页。
        compose.onNodeWithTag("ex-home-stats").performScrollTo().performClick()
        assertEquals(ExIntent.OpenStats, intents.last())
        compose.onNodeWithText("收听小结").assertExists()
        compose.onNodeWithText("统计").performClick()
        assertEquals(ExIntent.OpenStats, intents.last())

        // 复习生词：卡片预览学习中词条，点击打开复习浮层。
        compose.onNodeWithTag("ex-home-vocab").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("复习生词").assertExists()
        compose.onNodeWithTag("ex-home-vocab").performClick()
        assertEquals(ExIntent.OpenVocabReview, intents.last())
        compose.waitForIdle()
        compose.onNodeWithTag("ex-vocab-review-sheet").assertExists()
        compose.onNodeWithTag("ex-vocab-review-progress").assertTextEquals("1 / 2")
        compose.onNodeWithTag("ex-vocab-review-word").assertTextEquals("serendipity")
        compose.onAllNodesWithTag("ex-vocab-review-meaning").assertCountEquals(0)

        // 显示释义 → 还不熟：不改状态，切到下一个学习中词条。
        compose.onNodeWithTag("ex-vocab-review-reveal").performClick()
        compose.onNodeWithTag("ex-vocab-review-meaning").assertTextEquals("意外发现")
        compose.onNodeWithTag("ex-vocab-review-again").performClick()
        compose.onNodeWithTag("ex-vocab-review-progress").assertTextEquals("2 / 2")
        compose.onNodeWithTag("ex-vocab-review-word").assertTextEquals("resonance")
        compose.onAllNodesWithTag("ex-vocab-review-meaning").assertCountEquals(0)

        // 记住了：写入已掌握，浮层保持打开并继续复习剩余词条。
        compose.onNodeWithTag("ex-vocab-review-reveal").performClick()
        compose.onNodeWithTag("ex-vocab-review-meaning").assertTextEquals("共鸣；回声")
        compose.onNodeWithTag("ex-vocab-review-known").performClick()
        assertEquals(ExIntent.SetWordStatus("resonance", VocabStatus.Known), intents.last())
        compose.waitForIdle()
        assertTrue(state.vocab.first { it.word == "resonance" }.known)
        assertEquals(ExSheet.VocabReview, state.sheet)
        compose.onNodeWithTag("ex-vocab-review-progress").assertTextEquals("1 / 1")
        compose.onNodeWithTag("ex-vocab-review-word").assertTextEquals("serendipity")

        // 最后一个也记住：浮层留在原地显示空态，不关闭也不跳跃。
        compose.onNodeWithTag("ex-vocab-review-reveal").performClick()
        compose.onNodeWithTag("ex-vocab-review-known").performClick()
        compose.waitForIdle()
        assertTrue(state.vocab.first { it.word == "serendipity" }.known)
        assertEquals(ExSheet.VocabReview, state.sheet)
        compose.onNodeWithTag("ex-vocab-review-empty").assertExists()
        compose.onNodeWithText("没有待复习的生词").assertExists()
    }

    @Test
    fun new_modules_respect_parent_module_switches_on_home() {
        launch(
            baseState().copy(
                calendar = ExpressiveDemoData.calendar(),
                stats = ExpressiveDemoData.stats(),
                vocab = learningVocab(),
                moduleStats = false,
                moduleTranscript = false,
                extras = ExUiExtras(
                    homeModules = listOf(HomeModule.Calendar, HomeModule.Stats, HomeModule.Vocab),
                    homeHidden = emptySet(),
                ),
            )
        )
        compose.onNodeWithTag("ex-home-calendar").assertExists()
        compose.onAllNodesWithTag("ex-home-stats").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-home-vocab").assertCountEquals(0)
    }

    @Test
    fun discover_module_row_is_disabled_when_global_discover_module_is_off() {
        launch(ExUiState(view = ExView.Settings, sheet = ExSheet.HomeModules, moduleDiscover = false, episodes = eps))
        compose.onNodeWithTag("ex-home-mod-Discover").performScrollTo()
        compose.onNodeWithText("发现模块已关闭").assertExists()
        compose.onNodeWithTag("ex-home-mod-switch-Discover").assertIsNotEnabled()
    }

    @Test
    fun demo_controller_routes_home_module_intents_and_vocab_review() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenHomeModules)
        assertEquals(ExSheet.HomeModules, c.state.sheet)
        c.send(ExIntent.MoveHomeModule(HomeModule.Hero, 1))
        assertEquals(HomeModule.Resume, c.state.homeModules.first())
        c.send(ExIntent.ToggleHomeModule(HomeModule.Hero))
        assertTrue(HomeModule.Hero in c.state.homeHidden)
        c.send(ExIntent.ResetHomeModules)
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, c.state.homeModules)
        assertEquals(HomeLayoutRules.DEFAULT_HIDDEN, c.state.homeHidden)

        c.send(ExIntent.OpenVocabReview)
        assertEquals(ExSheet.VocabReview, c.state.sheet)
        assertEquals(listOf("resonance", "curiosity"), c.state.vocab.map { it.word })
        c.send(ExIntent.SetWordStatus("resonance", VocabStatus.Known))
        assertEquals(ExSheet.VocabReview, c.state.sheet)
        assertTrue(c.state.vocab.first { it.word == "resonance" }.known)
    }
}
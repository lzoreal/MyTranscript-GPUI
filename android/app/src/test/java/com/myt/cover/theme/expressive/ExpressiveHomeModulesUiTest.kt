package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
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
import kotlin.math.abs

/** 表现力首页模块化验收：调整布局（拖动排序 / 移除 / 恢复默认）、添加组件画廊、样式变体与数据回顾组件。 */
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

    private fun resumeItem() = ExHistoryItem(
        id = "ep-4",
        episode = eps[4],
        title = eps[4].episode.title,
        showName = eps[4].show.name,
        positionMs = 600_000L,
        finished = false,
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
        is ExIntent.SetHomeModuleStyle -> s.copy(
            extras = s.extras.copy(homeStyles = HomeLayoutRules.setStyle(s.homeStyles, i.module, i.style)),
        )
        ExIntent.ResetHomeModules -> s.copy(
            extras = s.extras.copy(
                homeModules = HomeLayoutRules.DEFAULT_ORDER,
                homeHidden = HomeLayoutRules.DEFAULT_HIDDEN,
                homeStyles = emptyMap(),
            ),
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

    private fun invokeCustomAction(tag: String, label: String) {
        val node = compose.onNodeWithTag(tag).fetchSemanticsNode()
        val actions = node.config[SemanticsActions.CustomActions]
        compose.runOnUiThread {
            actions.first { it.label == label }.action()
        }
        compose.waitForIdle()
    }

    private fun scrollGalleryTo(tag: String) {
        compose.onNodeWithTag("ex-home-gallery-grid").performScrollToNode(hasTestTag(tag))
        compose.waitForIdle()
    }

    private fun scrollHomeTo(tag: String) {
        compose.onNodeWithTag("ex-home-list").performScrollToNode(hasTestTag(tag))
        // 内容会滚到悬浮迷你条/底栏下方；再上推一个底栏安全区，模拟用户把目标滚到可点击位置。
        compose.onNodeWithTag("ex-home-list").performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 560f) }
        compose.waitForIdle()
    }

    @Test
    fun home_follows_custom_module_order_and_stops_rendering_hidden_modules() {
        val custom = listOf(HomeModule.Resume, HomeModule.Hero) +
            HomeModule.entries.filterNot { it == HomeModule.Resume || it == HomeModule.Hero }
        // Hero 与迷你胶囊重复时会自动让位，这里要测 Hero 所在位置 → 停在未在播状态，Hero 由收听日志里最近的一集承担；
        // 日志里再放一条别的半途单集，确保「继续收听」横滑仍有内容。
        val history = listOf(
            resumeItem(),
            ExHistoryItem("ep-1", eps[1], eps[1].episode.title, eps[1].show.name, 300_000L, finished = false),
        )
        launch(baseState().copy(history = history, nowPlayingId = null, extras = ExUiExtras(homeModules = custom)))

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
    fun layout_editor_drags_removes_and_resets_modules_without_switches() {
        launch(baseState())
        compose.onNodeWithTag("ex-home-modules-entry").performClick()
        assertEquals(ExIntent.OpenHomeModules, intents.last())
        compose.waitForIdle()

        compose.onNodeWithTag("ex-home-module-sheet-list").assertExists()
        compose.onNodeWithText("调整布局").assertExists()
        compose.onAllNodesWithTag("ex-home-mod-switch-Hero").assertCountEquals(0)
        compose.onAllNodesWithTag("ex-home-mod-up-Hero").assertCountEquals(0)

        val heroTop = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        val resumeTop = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        assertTrue("默认顶部主卡应排在继续收听前", heroTop < resumeTop)

        // 把手无障碍动作「下移顶部主卡」→ 继续收听升到第一位（与拖动把手同一实现）。
        invokeCustomAction("ex-home-mod-drag-Hero", "下移顶部主卡")
        assertEquals(ExIntent.MoveHomeModule(HomeModule.Hero, 1), intents.last())
        compose.waitForIdle()
        assertEquals(HomeModule.Resume, state.homeModules.first())
        val resumeTopMoved = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        val heroTopMoved = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        assertTrue("下移后继续收听应排在顶部主卡前", resumeTopMoved < heroTopMoved)

        // × 移除「接下来播放」：发出关闭意图并从布局列表消失。
        compose.onNodeWithTag("ex-home-mod-remove-Queue").performClick()
        assertEquals(ExIntent.ToggleHomeModule(HomeModule.Queue), intents.last())
        compose.waitForIdle()
        assertTrue(HomeModule.Queue in state.homeHidden)
        compose.onAllNodesWithTag("ex-home-mod-Queue").assertCountEquals(0)

        // 自定义后出现「恢复默认」，点击后顺序 / 开关 / 样式全部复原。
        compose.runOnIdle {
            state = state.copy(
                extras = state.extras.copy(homeStyles = mapOf(HomeModule.Resume to "stack")),
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ex-home-mod-reset").performClick()
        assertEquals(ExIntent.ResetHomeModules, intents.last())
        compose.waitForIdle()
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, state.homeModules)
        assertEquals(HomeLayoutRules.DEFAULT_HIDDEN, state.homeHidden)
        assertTrue(state.homeStyles.isEmpty())
        compose.onAllNodesWithTag("ex-home-mod-reset").assertCountEquals(0)
    }

    @Test
    fun layout_editor_drag_handle_lifts_follows_finger_and_neighbors_spring_into_place() {
        launch(baseState())
        compose.onNodeWithTag("ex-home-modules-entry").performClick()
        compose.waitForIdle()
        val heroTop0 = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        val resumeTop0 = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        val stepPx = resumeTop0 - heroTop0
        assertTrue("相邻两行间距应为正：step=$stepPx", stepPx > 0f)

        compose.mainClock.autoAdvance = false
        val handle = compose.onNodeWithTag("ex-home-mod-drag-Hero")
        handle.performTouchInput { down(center) }
        compose.mainClock.advanceTimeByFrame()

        // 拖过约 0.45 格（越过触摸阈值、未到换位中线）：被拖行跟手下移并浮起，顺序未变。
        handle.performTouchInput { moveBy(Offset(0f, stepPx * 0.45f)) }
        compose.mainClock.advanceTimeByFrame()
        val heroTopFollow = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        assertTrue("拖动初期被拖行应跟手下移：before=$heroTop0 now=$heroTopFollow", heroTopFollow > heroTop0 + stepPx * 0.05f)
        assertTrue("未过半格不应换位：intents=$intents", intents.none { it is ExIntent.MoveHomeModule })
        val liftedHeight = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.height
        val restHeight = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.height
        assertTrue("拖动中行应浮起（放大 1.02）：lifted=$liftedHeight rest=$restHeight", liftedHeight > restHeight + 0.5f)

        // 再拖约 0.4 格（合计超过换位中线）：立即换位，被拖行扣回一格位移保持跟手连续。
        handle.performTouchInput { moveBy(Offset(0f, stepPx * 0.4f)) }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        assertEquals(ExIntent.MoveHomeModule(HomeModule.Hero, 1), intents.last())
        assertEquals(HomeModule.Resume, state.homeModules.first())
        val heroTopSwapped = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        val movedPx = stepPx * 0.4f
        assertTrue(
            "换位后应继续跟手一指距离、不瞬移：before=$heroTopFollow after=$heroTopSwapped moved=$movedPx",
            abs((heroTopSwapped - heroTopFollow) - movedPx) < stepPx * 0.12f,
        )
        // 邻居不是瞬移：此刻 Resume 正从旧槽位（heroTop0 处）向新槽位弹簧补位，处于两槽位之间。
        val resumeTopMid = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        assertTrue(
            "邻居应处于滑入中途而非瞬移到终点：mid=$resumeTopMid from=$resumeTop0 to=$heroTop0",
            resumeTopMid > heroTop0 + 1f && resumeTopMid < resumeTop0 - 1f,
        )

        // 松手：被拖行弹簧落位、收回浮起态，两行最终交换位置。
        handle.performTouchInput { up() }
        compose.mainClock.autoAdvance = true
        compose.waitForIdle()
        val resumeTopFinal = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        val heroTopFinal = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        assertTrue("落位后继续收听应排在顶部主卡上方：resume=$resumeTopFinal hero=$heroTopFinal", resumeTopFinal < heroTopFinal)
        assertEquals("落位后继续收听应回到原顶部主卡的槽位", heroTop0, resumeTopFinal, 1.5f)
        val heroFinalHeight = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.height
        assertEquals("松手后应收回放大", restHeight, heroFinalHeight, 0.5f)
    }

    @Test
    fun layout_editor_drag_still_reorders_when_motion_is_disabled() {
        launch(baseState().copy(motion = false))
        compose.runOnIdle { state = state.copy(sheet = ExSheet.HomeModules) }
        compose.waitForIdle()
        val heroTop0 = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        val resumeTop0 = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        val stepPx = resumeTop0 - heroTop0

        val handle = compose.onNodeWithTag("ex-home-mod-drag-Hero")
        handle.performTouchInput {
            down(center)
            moveBy(Offset(0f, stepPx * 0.95f))
            up()
        }
        compose.waitForIdle()
        assertEquals(ExIntent.MoveHomeModule(HomeModule.Hero, 1), intents.last())
        assertEquals(HomeModule.Resume, state.homeModules.first())
        val resumeTop = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.top
        val heroTop = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.top
        assertTrue("关闭界面动效后换位仍应直接生效：resume=$resumeTop hero=$heroTop", resumeTop < heroTop)
        val heroHeight = compose.onNodeWithTag("ex-home-mod-Hero").fetchSemanticsNode().boundsInRoot.height
        val restHeight = compose.onNodeWithTag("ex-home-mod-Resume").fetchSemanticsNode().boundsInRoot.height
        assertEquals("关闭界面动效不保留浮起放大", restHeight, heroHeight, 0.5f)
    }

    @Test
    fun gallery_previews_adds_removes_and_switches_variants() {
        launch(
            baseState().copy(
                history = listOf(resumeItem()),
                calendar = ExpressiveDemoData.calendar(),
                stats = ExpressiveDemoData.stats(),
                extras = ExUiExtras(homeStyles = emptyMap(), homeHidden = HomeLayoutRules.DEFAULT_HIDDEN),
            )
        )
        // 直接从设置进入更贴近真实入口；这里先打开浮层。
        compose.runOnIdle { state = state.copy(sheet = ExSheet.HomeModules) }
        compose.waitForIdle()
        compose.onNodeWithTag("ex-home-mod-add").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("添加组件").assertExists()
        compose.onNodeWithTag("ex-home-gallery-grid").assertExists()
        // 同能力多变体各占一张卡。
        compose.onNodeWithTag("ex-home-gallery-Resume-cards").assertExists()
        compose.onNodeWithTag("ex-home-gallery-Resume-stack").assertExists()
        compose.onNodeWithTag("ex-home-gallery-Resume-compact").assertExists()
        scrollGalleryTo("ex-home-gallery-Stats-ring")
        compose.onNodeWithTag("ex-home-gallery-Stats-ring").assertExists()
        scrollGalleryTo("ex-home-gallery-Stats-bars")
        compose.onNodeWithTag("ex-home-gallery-Stats-bars").assertExists()
        // 分类筛选：切到数据后只剩数据组件。
        compose.onNodeWithTag("ex-home-gallery-tab-data").performClick()
        compose.waitForIdle()
        compose.onAllNodesWithTag("ex-home-gallery-Resume-stack").assertCountEquals(0)
        compose.onNodeWithTag("ex-home-gallery-Heatmap-default").assertExists()
        compose.onNodeWithTag("ex-home-gallery-tab-all").performClick()
        compose.waitForIdle()

        // 选中 Resume 的另一个变体：同一可见模块只切样式，不重复开关。
        scrollGalleryTo("ex-home-gallery-Resume-stack")
        compose.onNodeWithTag("ex-home-gallery-Resume-stack").performClick()
        assertEquals(ExIntent.SetHomeModuleStyle(HomeModule.Resume, "stack"), intents.last())
        compose.waitForIdle()
        assertEquals("stack", state.homeStyles[HomeModule.Resume])
        assertFalse(HomeModule.Resume in state.homeHidden)

        // 隐藏中的 Stats 点击变体卡：先开启再切到 ring。
        scrollGalleryTo("ex-home-gallery-Stats-ring")
        compose.onNodeWithTag("ex-home-gallery-Stats-ring").performClick()
        compose.waitForIdle()
        assertFalse(HomeModule.Stats in state.homeHidden)
        assertEquals("ring", state.homeStyles[HomeModule.Stats])

        // 已选中的卡片再点一次 → 移除（回到隐藏）。
        scrollGalleryTo("ex-home-gallery-Resume-stack")
        compose.onNodeWithTag("ex-home-gallery-Resume-stack").performClick()
        compose.waitForIdle()
        assertTrue(HomeModule.Resume in state.homeHidden)

        // 返回调整布局：Resume 行不在；Stats 行带当前变体副标题。
        compose.onNodeWithTag("ex-home-gallery-back").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("调整布局").assertExists()
        compose.onAllNodesWithTag("ex-home-mod-Resume").assertCountEquals(0)
        compose.onNodeWithText("单项半环").assertExists()
        compose.onNodeWithTag("ex-home-mod-reset").assertExists()
    }

    @Test
    fun gallery_marks_blocked_modules_disabled_with_reason() {
        launch(
            ExUiState(
                view = ExView.Settings,
                sheet = ExSheet.HomeModules,
                moduleDiscover = false,
                moduleStats = false,
                moduleTranscript = false,
                episodes = eps,
            )
        )
        compose.onNodeWithTag("ex-home-mod-add").performClick()
        compose.waitForIdle()
        scrollGalleryTo("ex-home-gallery-Discover-default")
        compose.onNodeWithTag("ex-home-gallery-Discover-default").assertIsNotEnabled()
        compose.onNodeWithTag("ex-home-gallery-tab-data").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("ex-home-gallery-Stats-metrics").assertIsNotEnabled()
        assertTrue(compose.onAllNodesWithText("收听统计已关闭").fetchSemanticsNodes().isNotEmpty())
        compose.onNodeWithTag("ex-home-gallery-tab-review").performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("ex-home-gallery-Vocab-default").assertIsNotEnabled()
        assertTrue(compose.onAllNodesWithText("文字稿与字幕已关闭").fetchSemanticsNodes().isNotEmpty())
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
        listOf(
            "ex-home-calendar", "ex-home-stats", "ex-home-vocab", "ex-home-heatmap",
            "ex-home-milestone", "ex-home-categories", "ex-home-achievements", "ex-home-yearmonths",
        ).forEach { tag -> compose.onAllNodesWithTag(tag).assertCountEquals(0) }
        // 随机推荐同样默认关闭，由添加组件画廊主动开启。
        compose.onAllNodesWithTag("ex-home-random-block").assertCountEquals(0)
        assertTrue(HomeModule.RandomPick in HomeLayoutRules.DEFAULT_HIDDEN)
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
                    homeHidden = HomeModule.entries.toSet() - setOf(HomeModule.Calendar, HomeModule.Stats, HomeModule.Vocab),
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
        listOf(
            "ex-home-stats", "ex-home-vocab", "ex-home-heatmap", "ex-home-milestone",
            "ex-home-categories", "ex-home-achievements", "ex-home-yearmonths",
        ).forEach { tag -> compose.onAllNodesWithTag(tag).assertCountEquals(0) }
    }

    @Test
    fun variant_styles_render_their_layouts_on_home() {
        val only = setOf(HomeModule.Resume, HomeModule.Queue, HomeModule.Calendar, HomeModule.Stats)
        launch(
            baseState().copy(
                history = listOf(resumeItem()),
                calendar = ExpressiveDemoData.calendar(),
                stats = ExpressiveDemoData.stats(),
                extras = ExUiExtras(
                    homeHidden = HomeModule.entries.toSet() - only,
                    homeStyles = mapOf(
                        HomeModule.Resume to "stack",
                        HomeModule.Queue to "cards",
                        HomeModule.Calendar to "week",
                        HomeModule.Stats to "ring",
                    ),
                ),
            )
        )
        compose.onNodeWithTag("ex-home-resume-stack").assertExists()
        compose.onNodeWithTag("ex-home-queue-cards").assertExists()
        scrollHomeTo("ex-home-calendar-week")
        compose.onNodeWithTag("ex-home-calendar-week").assertExists()
        compose.onNodeWithTag("ex-home-calendar-week").performClick()
        assertEquals(ExIntent.OpenCalendar, intents.last())
        scrollHomeTo("ex-home-stats-ring")
        compose.onNodeWithTag("ex-home-stats-ring").assertExists()
        compose.onNodeWithTag("ex-home-stats-ring").performClick()
        assertEquals(ExIntent.OpenStats, intents.last())

        // 切换其余变体：compact / list / list / bars。
        compose.runOnIdle {
            state = state.copy(
                extras = state.extras.copy(
                    homeStyles = mapOf(
                        HomeModule.Resume to "compact",
                        HomeModule.Queue to "list",
                        HomeModule.Calendar to "list",
                        HomeModule.Stats to "bars",
                    ),
                ),
            )
        }
        compose.waitForIdle()
        scrollHomeTo("ex-home-resume-compact")
        compose.onNodeWithTag("ex-home-resume-compact").assertExists()
        scrollHomeTo("ex-home-queue")
        compose.onNodeWithTag("ex-home-queue").assertExists()
        scrollHomeTo("ex-home-calendar")
        compose.onNodeWithTag("ex-home-calendar").assertExists()
        scrollHomeTo("ex-home-stats-bars")
        compose.onNodeWithTag("ex-home-stats-bars").assertExists()
    }

    @Test
    fun data_review_widgets_render_real_data_and_open_stats_or_play() {
        val targets = setOf(
            HomeModule.Heatmap, HomeModule.Milestone, HomeModule.Categories,
            HomeModule.Achievements, HomeModule.YearMonths, HomeModule.RandomPick,
        )
        launch(
            baseState().copy(
                stats = ExpressiveDemoData.stats(),
                extras = ExUiExtras(homeHidden = HomeModule.entries.toSet() - targets),
            )
        )
        compose.onNodeWithTag("ex-home-heatmap").assertExists()
        compose.onNodeWithTag("ex-home-heatmap").performClick()
        assertEquals(ExIntent.OpenStats, intents.last())

        scrollHomeTo("ex-home-milestone")
        compose.onNodeWithTag("ex-home-milestone").assertExists()
        compose.onNodeWithTag("ex-home-milestone").performClick()
        assertEquals(ExIntent.OpenStats, intents.last())

        scrollHomeTo("ex-home-categories")
        compose.onNodeWithTag("ex-home-categories").assertExists()
        compose.onNodeWithTag("ex-home-categories").performClick()
        assertEquals(ExIntent.OpenStats, intents.last())

        scrollHomeTo("ex-home-achievements")
        compose.onNodeWithTag("ex-home-achievements").assertExists()
        scrollHomeTo("ex-home-yearmonths")
        compose.onNodeWithTag("ex-home-yearmonths").assertExists()

        scrollHomeTo("ex-home-random")
        compose.onNodeWithTag("ex-home-random").assertExists()
        compose.onNodeWithText("换一期").performClick()
        compose.onNodeWithTag("ex-home-random").performClick()
        assertTrue(intents.last() is ExIntent.PlayEpisode)
    }

    @Test
    fun demo_controller_routes_home_module_intents_styles_and_vocab_review() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenHomeModules)
        assertEquals(ExSheet.HomeModules, c.state.sheet)
        c.send(ExIntent.MoveHomeModule(HomeModule.Hero, 1))
        assertEquals(HomeModule.Resume, c.state.homeModules.first())
        c.send(ExIntent.ToggleHomeModule(HomeModule.Hero))
        assertTrue(HomeModule.Hero in c.state.homeHidden)
        c.send(ExIntent.SetHomeModuleStyle(HomeModule.Resume, "stack"))
        assertEquals("stack", c.state.homeStyles[HomeModule.Resume])
        c.send(ExIntent.ResetHomeModules)
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, c.state.homeModules)
        assertEquals(HomeLayoutRules.DEFAULT_HIDDEN, c.state.homeHidden)
        assertTrue(c.state.homeStyles.isEmpty())

        c.send(ExIntent.OpenVocabReview)
        assertEquals(ExSheet.VocabReview, c.state.sheet)
        assertEquals(listOf("resonance", "curiosity"), c.state.vocab.map { it.word })
        c.send(ExIntent.SetWordStatus("resonance", VocabStatus.Known))
        assertEquals(ExSheet.VocabReview, c.state.sheet)
        assertTrue(c.state.vocab.first { it.word == "resonance" }.known)
    }
}

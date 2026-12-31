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
import org.junit.Test
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 表现力主题「节目详情」界面验收：hero（分类 / 名称 / 主播 · 频率）、最新一集与订阅、分享、
 * 四枚筛选芯片、单集行（文字稿 / 只录音 / 已听完 / 进行中标记、播放键语义）、空态、返回。
 * 全部用例保持 isPlaying=false。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveShowUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val show0 = eps.first().show
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun ep(
        id: String,
        title: String,
        meta: String,
        transcript: Boolean = false,
        sample: Boolean = false,
        finished: Boolean = false,
        partial: Boolean = false,
        fraction: Float = 0f,
        current: Boolean = false,
        playing: Boolean = false,
    ) = ExShowEpisode(id, title, meta, transcript, sample, finished, partial, fraction, current, playing)

    private fun detail(
        episodes: List<ExShowEpisode> = listOf(
            ep("x1", "第一集：开场", "2026/11/13 · 10 分钟", transcript = true, finished = true),
            ep(
                "x2", "第二集：骑兵冲锋", "2026/11/12 · 1 小时 30 分",
                partial = true, fraction = 0.4f, current = true, playing = false,
            ),
            ep("x3", "第三集：没有音频", "2026/11/11 · 1 小时", sample = true),
        ),
        subscribed: Boolean = true,
        latestId: String? = "x1",
        tab: ExShowTab = ExShowTab.New,
        emptyText: String = "这个节目还没有单集",
    ) = ExShowDetail(
        id = show0.id, show = show0, cat = show0.cat, meta = "${show0.host} · ${show0.freq}",
        subscribed = subscribed, latestId = latestId, tab = tab, episodes = episodes, emptyText = emptyText,
    )

    /** 只落导航与筛选芯片这类可观察状态；其余业务意图只记录。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.SetShowTab -> s.copy(showTab = i.tab, showDetail = s.showDetail?.copy(tab = i.tab))
        ExIntent.Back -> s.copy(view = s.showReturn, showDetail = null, showId = null)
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
    fun hero_shows_cat_name_meta_and_actions_emit() {
        launch(
            ExUiState(
                view = ExView.ShowDetail, episodes = eps, showId = show0.id, showReturn = ExView.Discover,
                showDetail = detail(subscribed = false), nowPlayingId = null, isPlaying = false,
            ),
        )
        compose.onNodeWithText(show0.name).assertExists()
        compose.onNodeWithText(show0.cat).assertExists()
        compose.onNodeWithText("${show0.host} · ${show0.freq}").assertExists()
        compose.onNodeWithText("最新一集").assertExists()
        compose.onNodeWithText("订阅").performClick()
        assertEquals(ExIntent.ToggleSubscribe(show0.id), intents.last())
        compose.onNodeWithText("最新一集").performClick()
        assertEquals(ExIntent.PlayShowLatest(show0.id), intents.last())
        compose.onNodeWithContentDescription("分享节目").performClick()
        assertEquals(ExIntent.ShareShow(show0.id), intents.last())
        // 返回：回到进来之前那一页
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Discover, state.view)
    }

    @Test
    fun subscribed_state_and_rows_show_marks_and_emit_play() {
        launch(
            ExUiState(
                view = ExView.ShowDetail, episodes = eps, showId = show0.id, showReturn = ExView.Discover,
                showDetail = detail(), nowPlayingId = "x2", isPlaying = false,
            ),
        )
        // 已订阅态
        compose.onNodeWithText("已订阅").assertExists()
        compose.onAllNodesWithText("订阅").assertCountEquals(0)
        // 三行标题与标记
        compose.onNodeWithText("第一集：开场").assertExists()
        compose.onNodeWithText(" · 文字稿").assertExists()
        compose.onNodeWithText(" · 已听完").assertExists()
        compose.onNodeWithText("第二集：骑兵冲锋").assertExists()
        compose.onNodeWithText("第三集：没有音频").assertExists()
        compose.onNodeWithText(" · 无在线音频").assertExists()
        compose.onNodeWithText("2026/11/13 · 10 分钟").assertExists()
        compose.onNodeWithText("2026/11/12 · 1 小时 30 分").assertExists()
        // 播放键语义：未听过 = 播放；当前集停在进度中（未在播）= 继续播放
        compose.onNodeWithContentDescription("播放 第一集：开场").assertExists()
        compose.onAllNodesWithContentDescription("继续播放 第二集：骑兵冲锋").assertCountEquals(1)
        compose.onNodeWithContentDescription("播放 第三集：没有音频").assertExists()
        // 点行 → 进单集详情（不再直接起播跳播放页，避免绕开简介与章节）；点当前集的圆形键 → 切换播放（不切页）
        compose.onNodeWithText("第一集：开场").performClick()
        assertEquals(ExIntent.OpenEpisodeDetail("x1"), intents.last())
        val before = intents.size
        compose.onNodeWithContentDescription("继续播放 第二集：骑兵冲锋").performClick()
        assertEquals(before + 1, intents.size)
        assertEquals(ExIntent.TogglePlay, intents.last())
        // 点第三行的播放键 → 起播第三集
        compose.onNodeWithContentDescription("播放 第三集：没有音频").performClick()
        assertEquals(ExIntent.PlayEpisode("x3", openPlayer = true), intents.last())
    }

    @Test
    fun chips_switch_tabs_and_playing_row_uses_pause_semantics() {
        val playing = detail(
            episodes = listOf(
                ep("x2", "正在播的一集", "2026/11/12 · 1 小时", partial = true, fraction = 0.4f, current = true, playing = true),
            ),
            tab = ExShowTab.New,
        )
        launch(
            ExUiState(
                view = ExView.ShowDetail, episodes = eps, showId = show0.id, showReturn = ExView.Discover,
                showDetail = playing, nowPlayingId = "x2", isPlaying = false,
            ),
        )
        // 正在播（行上 playing = true）：播放键语义为「暂停」
        compose.onAllNodesWithContentDescription("暂停 正在播的一集").assertCountEquals(1)
        compose.onNodeWithContentDescription("暂停 正在播的一集").performClick()
        assertEquals(ExIntent.TogglePlay, intents.last())
        // 四枚芯片
        listOf("最新", "最早", "未听", "已下载").forEach { compose.onNodeWithText(it).assertExists() }
        compose.onNodeWithText("最早").performClick()
        assertEquals(ExIntent.SetShowTab(ExShowTab.Old), intents.last())
        assertEquals(ExShowTab.Old, state.showTab)
        compose.onNodeWithText("未听").performClick()
        assertEquals(ExIntent.SetShowTab(ExShowTab.Unheard), intents.last())
        compose.onNodeWithText("已下载").performClick()
        assertEquals(ExIntent.SetShowTab(ExShowTab.Offline), intents.last())
        compose.onNodeWithText("最新").performClick()
        assertEquals(ExIntent.SetShowTab(ExShowTab.New), intents.last())
    }

    @Test
    fun empty_tab_hint_and_disabled_latest_when_no_episodes() {
        launch(
            ExUiState(
                view = ExView.ShowDetail, episodes = eps, showId = show0.id, showReturn = ExView.Home,
                showDetail = detail(
                    episodes = emptyList(), subscribed = false, latestId = null,
                    tab = ExShowTab.Offline, emptyText = "还没有下载这一集的音频",
                ),
                nowPlayingId = null, isPlaying = false,
            ),
        )
        compose.onNodeWithText("还没有下载这一集的音频").assertExists()
        compose.onNodeWithText("订阅").assertExists()
        compose.onAllNodesWithContentDescription("播放").assertCountEquals(0)
        // 没有单集：最新一集禁用，点了不发意图
        val before = intents.size
        compose.onNodeWithText("最新一集").performClick()
        assertEquals(before, intents.size)
        assertTrue(intents.none { it is ExIntent.PlayShowLatest })
        // 返回首页
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)
    }

    @Test
    fun show_intro_renders_and_toggles_expand() {
        val longIntro = "这是一档关于好奇心与日常观察的播客，".repeat(12)
        val withIntro = detail().let { it.copy(show = it.show.copy(description = longIntro)) }
        launch(
            ExUiState(
                view = ExView.ShowDetail, episodes = eps, showId = show0.id, showReturn = ExView.Home,
                showDetail = withIntro, nowPlayingId = null, isPlaying = false,
            ),
        )
        compose.onNodeWithText(longIntro).assertExists()
        val titleLeft = compose.onNodeWithText(show0.name).fetchSemanticsNode().boundsInRoot.left
        val introLeft = compose.onNodeWithText(longIntro).fetchSemanticsNode().boundsInRoot.left
        assertTrue(
            "节目简介应与标题左对齐：titleLeft=$titleLeft introLeft=$introLeft",
            kotlin.math.abs(titleLeft - introLeft) < 1.5f,
        )
        // 首屏操作行排在长简介之前，避免被底部悬浮迷你条 / 底栏盖住。
        val actionTop = compose.onNodeWithText("最新一集").fetchSemanticsNode().boundsInRoot.top
        val introTop = compose.onNodeWithText(longIntro).fetchSemanticsNode().boundsInRoot.top
        assertTrue("操作行应位于节目简介之前：actionTop=$actionTop introTop=$introTop", actionTop < introTop)
        compose.onNodeWithText("展开").performClick()
        compose.onNodeWithText("收起").assertExists()
        compose.onNodeWithText("收起").performClick()
        compose.onNodeWithText("展开").assertExists()
    }
}
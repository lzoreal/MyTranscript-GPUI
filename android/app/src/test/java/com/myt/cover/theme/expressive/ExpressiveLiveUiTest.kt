package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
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
 * 表现力主题「实时识别」界面验收（对应经典 LiveAsrBar / LiveAsrTranscript）：
 * 状态条（最新文本 / 已提前 N 秒 / 跟随直播 / 已暂停 / 错误态无复制与进度且动作变关闭 / 复制与停止意图）+
 * 识别行（最新行光标 ▍ 与时钟 / 空态 / 错误空态）+ 播放页实时识别区与顶栏入口（模块开关门控 / 非当前集不渲染）+
 * 字幕页 live-on 接管与停止后恢复原文字稿 + 设置页模块开关与提前量选项。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveLiveUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun liveOn(
        on: Boolean = true,
        episodeId: String? = "ep-0",
        stream: Boolean = false,
        err: Boolean = false,
        text: String = "So the question is whether memory is a kind of arrogance.",
        lines: List<ExLiveLine> = listOf(
            ExLiveLine(0.0, "0:00", "First live line."),
            ExLiveLine(65.4, "1:05", "Second live line."),
        ),
        aheadSec: Double = 42.6,
        progress: Float = 0.5f,
        paused: Boolean = false,
        leadSecs: Int = 60,
        moduleOn: Boolean = true,
    ) = ExLiveAsr(on, episodeId, stream, err, text, lines, aheadSec, progress, paused, leadSecs, moduleOn)

    private fun base(view: ExView, live: ExLiveAsr = ExLiveAsr()) = ExUiState(
        view = view,
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = "ep-0",
        positionMs = 60_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
        live = live,
    )

    private fun launch(initial: ExUiState) {
        state = initial
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intent -> intents += intent })
            }
        }
    }

    private fun swap(next: ExUiState) {
        intents.clear()
        state = next
    }

    /* ------------------------------------------------------------ 字幕页内的识别条与识别行 */

    @Test
    fun live_bar_running_shows_text_ahead_and_dispatches_copy_stop() {
        launch(base(ExView.Transcript, liveOn()))
        // 状态条：语义容器 + 最新文本 + 已提前 N 秒（42.6 四舍五入 43）+ 动作
        compose.onNodeWithContentDescription("实时识别状态条").assertExists()
        compose.onNodeWithText("So the question is whether memory is a kind of arrogance.").assertExists()
        compose.onNodeWithText("已提前 43 秒").assertExists()
        compose.onNodeWithText("复制").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.LiveCopy), intents)
        compose.onNodeWithText("停止").performClick()
        assertEquals(ExIntent.LiveStop, intents.last())

        // 识别行接管：原文字稿第一句不再渲染；最新一行带 ▍ 光标，时钟与文本都在
        val manuscriptFirst = eps.first().transcript.first().en
        compose.onAllNodesWithText(manuscriptFirst, substring = true).assertCountEquals(0)
        compose.onNodeWithText("First live line.").assertExists()
        compose.onNodeWithText("Second live line. ▍").assertExists()
        compose.onNodeWithText("1:05").assertExists()
        compose.onNodeWithText("字幕与文字稿").assertExists()
    }

    @Test
    fun live_bar_stream_paused_and_zero_lead_label_variants() {
        launch(base(ExView.Transcript, liveOn(stream = true, aheadSec = 0.0)))
        // 直播流：跟随直播，不是「已提前」
        compose.onNodeWithText("跟随直播").assertExists()
        compose.onAllNodesWithText("已提前 43 秒").assertCountEquals(0)
        compose.onNodeWithContentDescription("停止本次实时识别").assertExists()

        // 直播会话遇普通暂停：标签变「已暂停」
        swap(base(ExView.Transcript, liveOn(stream = true, paused = true)))
        compose.onNodeWithText("已暂停").assertExists()
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)

        // 单集 + 提前量 0（跟随播放）：整个标签不渲染
        swap(base(ExView.Transcript, liveOn(leadSecs = 0, aheadSec = 0.0)))
        compose.onNodeWithContentDescription("实时识别状态条").assertExists()
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)
        compose.onAllNodesWithText("已暂停").assertCountEquals(0)
        compose.onAllNodesWithText("已提前", substring = true).assertCountEquals(0)
        // 单集识别：停止按钮说明是「停止本次实时识别并恢复原文字稿」
        compose.onNodeWithContentDescription("停止本次实时识别并恢复原文字稿").assertExists()
    }

    @Test
    fun live_error_state_hides_copy_and_progress_and_offers_close() {
        launch(
            base(
                ExView.Transcript,
                liveOn(
                    err = true,
                    text = "识别失败：模型文件缺失",
                    lines = emptyList(),
                    aheadSec = 10.0,
                ),
            )
        )
        compose.onNodeWithContentDescription("实时识别出错").assertExists()
        compose.onAllNodesWithContentDescription("实时识别中").assertCountEquals(0)
        compose.onAllNodesWithText("实时识别中…").assertCountEquals(0)
        compose.onAllNodesWithText("复制").assertCountEquals(0)
        compose.onAllNodesWithText("停止").assertCountEquals(0)
        compose.onAllNodesWithText("已提前", substring = true).assertCountEquals(0)
        // 状态条文本与识别视图错误说明同文（各一处）
        compose.onAllNodesWithText("识别失败：模型文件缺失").assertCountEquals(2)
        compose.onNodeWithText("本次会话没有识别出文字").assertExists()
        compose.onNodeWithText("关闭").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.LiveStop), intents)

        // 会话仍在（on=true）时即使出错也接管文字稿区（与经典 live-on 同口径）
        val manuscriptFirst = eps.first().transcript.first().en
        compose.onAllNodesWithText(manuscriptFirst, substring = true).assertCountEquals(0)

        // 顶栏入口在出错会话里仍是「停止实时识别」（可停掉并恢复原文字稿）
        compose.onNodeWithContentDescription("实时识别状态条").assertExists()
    }

    /* ------------------------------------------------------------ 播放页 */

    @Test
    fun player_live_section_and_top_bar_toggle_follow_session_and_module() {
        launch(base(ExView.Player, liveOn()))
        // 播放页内实时识别区：标题 + 状态条 + 识别行
        compose.onNodeWithText("实时识别").assertExists()
        compose.onNodeWithContentDescription("实时识别状态条").assertExists()
        compose.onNodeWithText("Second live line. ▍").assertExists()
        // 顶栏入口在识别中显示为「停止实时识别」
        compose.onNodeWithContentDescription("停止实时识别").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.LiveToggle), intents)

        // 识别属于别的集：不渲染实时识别区，顶栏入口回到「实时识别」
        swap(base(ExView.Player, liveOn(episodeId = "ep-1")))
        compose.onAllNodesWithText("实时识别").assertCountEquals(0)
        compose.onNodeWithContentDescription("实时识别").performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())

        // 没有会话：只有顶栏入口
        swap(base(ExView.Player, ExLiveAsr()))
        compose.onAllNodesWithText("实时识别").assertCountEquals(0)
        compose.onNodeWithContentDescription("实时识别").assertExists()

        // 模块关闭：顶栏入口整个不渲染
        swap(base(ExView.Player, liveOn().copy(on = false, moduleOn = false)))
        compose.onAllNodesWithContentDescription("实时识别").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("停止实时识别").assertCountEquals(0)
    }

    @Test
    fun player_all_four_styles_render_live_section() {
        launch(base(ExView.Player, liveOn()))
        for (style in ExPlayerStyle.entries) {
            swap(base(ExView.Player, liveOn()).copy(playerStyle = style))
            compose.onNodeWithText("实时识别").assertExists()
            compose.onNodeWithContentDescription("实时识别状态条").assertExists()
            compose.onNodeWithContentDescription("停止实时识别").assertExists()
        }
    }

    /* ------------------------------------------------------------ 字幕页接管与恢复 */

    @Test
    fun transcript_live_on_replaces_manuscript_and_restores_after_stop() {
        launch(base(ExView.Transcript))
        val manuscriptFirst = eps.first().transcript.first().en
        compose.onNodeWithText(manuscriptFirst, substring = true).assertExists()
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)

        // 开启识别（属于当前集）：原文字稿隐藏，出现识别条与识别行
        swap(base(ExView.Transcript, liveOn()))
        compose.onAllNodesWithText(manuscriptFirst, substring = true).assertCountEquals(0)
        compose.onNodeWithContentDescription("实时识别状态条").assertExists()
        compose.onNodeWithText("Second live line. ▍").assertExists()

        // 停止识别：恢复原文字稿，识别条消失
        swap(base(ExView.Transcript, liveOn().copy(on = false, err = false, lines = emptyList())))
        compose.onNodeWithText(manuscriptFirst, substring = true).assertExists()
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)
    }

    /* ------------------------------------------------------------ 设置页 */

    @Test
    fun settings_live_switch_and_advance_chips_dispatch() {
        // 设置页只需验证开关与提前量：抹掉正在播放态避免悬浮迷你条盖住下方设置卡片，点按坐标才稳定。
        launch(base(ExView.Settings).copy(nowPlayingId = null, live = liveOn().copy(on = false)))
        compose.onNodeWithContentDescription("设置分类 全部").performSemanticsAction(SemanticsActions.OnClick)
        compose.onNodeWithText("实时识别").performScrollTo().assertExists()
        compose.onNodeWithText("实时字幕提前量").performScrollTo().assertExists()
        // 开关数量：外观卡 5（含拟物动效）+ 实时识别 1 + 播放卡 3 + 字幕样式卡 2 + 模块卡 4 + 广告区间跳过 1 + 自动刷新卡 3（本用例只会动静止的实时识别开关）
        compose.onAllNodes(isToggleable()).assertCountEquals(21)
        compose.onAllNodes(isToggleable())[5].performScrollTo().performClick()
        assertEquals(ExIntent.SetModuleLiveAsr(false), intents.last())
        // 提前量选项（当前 60 秒 = 1 分钟）：点「15 秒」发 SetAdvanceSecs(15)
        // 「15 秒」也出现在下方「快退」芯片组里，按出现顺序第一枚是提前量；先把下一张卡带入视口，
        // 保证提前量行滚到悬浮迷你条/底栏之上再点，避免点到覆盖层。
        compose.onNodeWithText("自动连播下一集").performScrollTo()
        compose.onAllNodesWithText("15 秒").onFirst().performClick()
        assertEquals(ExIntent.SetAdvanceSecs(15), intents.last())
        compose.onNodeWithText("跟随播放").performClick()
        assertEquals(ExIntent.SetAdvanceSecs(0), intents.last())
        assertTrue(intents.isNotEmpty())
    }
}
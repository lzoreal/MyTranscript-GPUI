package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.click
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
import androidx.compose.ui.test.performTouchInput
import com.myt.cover.playback.LiveAsrRules
import com.myt.cover.playback.LiveLine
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
 * 表现力主题「实时识别」界面验收（新口径）：
 * 识别结果按播放头同步，直接接入原文字稿 / 专注模式 / 播放页字幕位 / 电台原界面，
 * 不再出现独立识别条（实时识别状态条）、独立识别面板（▍光标）或播放页内新增的识别区。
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
        tapped: Boolean = false,
    ) = ExLiveAsr(on, episodeId, stream, err, text, lines, aheadSec, progress, paused, leadSecs, moduleOn, tapped)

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

    /* ------------------------------------------------------------ 字幕页：识别行直接接入原文字稿界面 */

    @Test
    fun live_transcript_renders_in_original_transcript_ui_without_separate_bar_or_panel() {
        launch(base(ExView.Transcript, liveOn(lines = listOf(ExLiveLine(0.0, "0:00", "First live line.")), aheadSec = 42.6)))
        // 原顶栏：状态并入副题；原时间条保留；不再有实时识别状态条和独立识别面板
        compose.onNodeWithText("字幕与文字稿 · 实时").assertExists()
        compose.onNodeWithText("实时识别 · 已预识别 43 秒").assertExists()
        compose.onNodeWithContentDescription("播放进度").assertExists()
        compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)
        compose.onAllNodesWithText("停止").assertCountEquals(0)
        // 原文字稿隐藏，识别行走原文字稿列表排版；没有 ▍ 光标
        val manuscriptFirst = eps.first().transcript.first().en
        compose.onAllNodesWithText(manuscriptFirst, substring = true).assertCountEquals(0)
        compose.onNodeWithText("First live line.").assertExists()
        compose.onAllNodesWithText("▍", substring = true).assertCountEquals(0)
        // 更多浮层承载复制与停止
        compose.onNodeWithContentDescription("更多").performClick()
        assertEquals(ExIntent.OpenTrMore, intents.last())
    }

    @Test
    fun live_stream_paused_tapped_zero_lead_status_variants() {
        launch(base(ExView.Transcript, liveOn(stream = true, aheadSec = 0.0)))
        compose.onNodeWithText("实时识别 · 跟随直播").assertExists()
        compose.onAllNodesWithText("已提前", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("已预识别", substring = true).assertCountEquals(0)
        // 状态并入原顶栏，停止入口收在「更多」里
        compose.onNodeWithContentDescription("更多").assertExists()

        // 直播会话遇普通暂停：标签变「已暂停」
        swap(base(ExView.Transcript, liveOn(stream = true, paused = true)))
        compose.onNodeWithText("已暂停").assertExists()
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)

        // 抽头回退会话：跟随播放
        swap(base(ExView.Transcript, liveOn(tapped = true, aheadSec = 0.0)))
        compose.onNodeWithText("实时识别 · 跟随播放").assertExists()

        // 单集 + 提前量 0（跟随播放）：无提前量标签，显示识别中
        swap(base(ExView.Transcript, liveOn(leadSecs = 0, aheadSec = 0.0)))
        compose.onNodeWithText("实时识别中…").assertExists()
        compose.onAllNodesWithText("跟随直播").assertCountEquals(0)
        compose.onAllNodesWithText("已暂停").assertCountEquals(0)
    }

    @Test
    fun live_error_state_shows_error_and_close_action_in_more_sheet() {
        launch(
            base(
                ExView.Transcript,
                liveOn(
                    err = true,
                    text = "识别失败：模型文件缺失",
                    lines = emptyList(),
                    aheadSec = 10.0,
                ),
            ).copy(sheet = ExSheet.ReaderMore)
        )
        // 错误文案：顶栏副题 + 居中错误态；不显示进度/提前量类标签
        compose.onAllNodesWithText("识别失败：模型文件缺失").assertCountEquals(2)
        compose.onAllNodesWithText("已提前", substring = true).assertCountEquals(0)
        compose.onAllNodesWithText("已预识别", substring = true).assertCountEquals(0)
        // 更多浮层：错误态不提供复制，提供关闭实时识别
        compose.onAllNodesWithText("复制识别文本").assertCountEquals(0)
        compose.onNodeWithText("关闭实时识别").performClick()
        assertEquals(listOf<ExIntent>(ExIntent.LiveStop), intents)

        // 会话仍在时仍由实时识别接管文字稿区
        val manuscriptFirst = eps.first().transcript.first().en
        compose.onAllNodesWithText(manuscriptFirst, substring = true).assertCountEquals(0)
    }

    @Test
    fun transcript_more_sheet_copy_and_stop_dispatch() {
        launch(base(ExView.Transcript, liveOn()).copy(sheet = ExSheet.ReaderMore))
        compose.onNodeWithText("复制识别文本").assertExists()
        compose.onNodeWithText("2 行").assertExists()
        compose.onNodeWithText("复制识别文本").performClick()
        assertEquals(ExIntent.LiveCopy, intents.last())
        compose.onNodeWithText("停止实时识别").performClick()
        assertEquals(ExIntent.LiveStop, intents.last())
    }

    /* ------------------------------------------------------------ 播放页：字幕并入原字幕位，不新增识别区 */

    @Test
    fun player_shows_live_caption_in_original_lyric_slot_for_all_styles() {
        launch(base(ExView.Player, liveOn()))
        for (style in ExPlayerStyle.entries) {
            swap(base(ExView.Player, liveOn()).copy(playerStyle = style))
            // 当前句占原歌词位；无独立识别区与识别面板
            compose.onAllNodesWithText("Second live line.").onFirst().assertExists()
            compose.onAllNodesWithContentDescription("实时识别状态条").assertCountEquals(0)
            compose.onAllNodesWithText("▍", substring = true).assertCountEquals(0)
            // 顶栏入口在识别中显示为「停止实时识别」
            compose.onNodeWithContentDescription("停止实时识别").assertExists()
        }
        compose.onNodeWithContentDescription("停止实时识别").performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())

        // 识别属于别的集：不显示字幕，顶栏入口回到「实时识别」
        swap(base(ExView.Player, liveOn(episodeId = "ep-1")))
        compose.onAllNodesWithText("Second live line.").assertCountEquals(0)
        compose.onNodeWithContentDescription("实时识别").performClick()
        assertEquals(ExIntent.LiveToggle, intents.last())

        // 没有会话：不显示实时字幕，只有顶栏入口
        swap(base(ExView.Player, ExLiveAsr()))
        compose.onAllNodesWithText("实时识别中…").assertCountEquals(0)
        compose.onNodeWithContentDescription("实时识别").assertExists()

        // 模块关闭：顶栏入口整个不渲染
        swap(base(ExView.Player, liveOn().copy(on = false, moduleOn = false)))
        compose.onAllNodesWithContentDescription("实时识别").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("停止实时识别").assertCountEquals(0)
    }

    @Test
    fun player_apple_lyric_slot_shows_synced_live_caption_and_placeholder() {
        val apple = base(ExView.Player, liveOn(lines = emptyList())).copy(playerStyle = ExPlayerStyle.AppleMusic)
        launch(apple)
        // 还没出字：原歌词位给「实时识别中…」
        compose.onNodeWithContentDescription("实时字幕").assertExists()
        compose.onNodeWithText("实时识别中…").assertExists()
        // 有当前句：显示同步后的当前句
        swap(base(ExView.Player, liveOn(lines = listOf(ExLiveLine(0.0, "0:00", "Synced caption.")))).copy(playerStyle = ExPlayerStyle.AppleMusic))
        compose.onNodeWithText("Synced caption.").assertExists()
    }

    /* ------------------------------------------------------------ 同步门控与恢复 */

    @Test
    fun visible_lines_are_gated_by_playhead_and_restored_after_stop() {
        // 识别器已提前识别到 1:05，但播放头在 0:42：只显示 0:00 那句
        val all = listOf(LiveLine(0.0, "First live line."), LiveLine(65.4, "Second live line."))
        assertEquals(listOf("First live line."), LiveAsrRules.visibleLines(all, 42.0).map { it.text })
        // 播放头到 1:06 才显示第二句
        assertEquals(listOf("First live line.", "Second live line."), LiveAsrRules.visibleLines(all, 66.0).map { it.text })
        // 还没播到第一句：不显示任何行
        assertTrue(LiveAsrRules.visibleLines(all, 0.0).drop(1).isEmpty())

        launch(base(ExView.Transcript))
        val manuscriptFirst = eps.first().transcript.first().en
        compose.onNodeWithText(manuscriptFirst, substring = true).assertExists()
        compose.onAllNodesWithText("字幕与文字稿 · 实时").assertCountEquals(0)

        // 开启识别：仍在原文字稿界面，只显示已同步行
        swap(base(ExView.Transcript, liveOn(lines = listOf(ExLiveLine(0.0, "0:00", "First live line.")))))
        compose.onAllNodesWithText(manuscriptFirst, substring = true).assertCountEquals(0)
        compose.onNodeWithText("First live line.").assertExists()
        compose.onAllNodesWithText("Second live line.").assertCountEquals(0)

        // 停止识别：恢复原文字稿
        swap(base(ExView.Transcript, liveOn().copy(on = false, err = false, lines = emptyList())))
        compose.onNodeWithText(manuscriptFirst, substring = true).assertExists()
        compose.onAllNodesWithText("字幕与文字稿 · 实时").assertCountEquals(0)
    }

    /* ------------------------------------------------------------ 实时逐词查词 / 生词下划线 */

    @Test
    fun live_line_supports_word_lookup_and_vocab_marks() {
        // 实时识别行：默认逐词高亮（trWordMode 默认 true），且无需先开查词模式即可点词查词。
        val live = liveOn(
            lines = listOf(ExLiveLine(0.0, "0:00", "First live line.")),
            aheadSec = 42.6,
        )
        launch(
            base(ExView.Transcript, live).copy(
                vocab = listOf(
                    ExVocabItem("first", "第一", known = false, at = 1L),
                    ExVocabItem("live", "现场", known = true, at = 2L),
                    ExVocabItem("line", "行", known = false, at = 3L, ignored = true),
                ),
            )
        )
        // 文本内容与逐词切分一致（带生词下划线的行仍可被整句定位）
        val node = compose.onNodeWithText("First live line.")
        node.assertExists()
        // 实时行内任意词可直接点按查词：发 WordTap，出处句是实时识别行、时间取行起点
        node.performTouchInput { click(Offset(24f, 24f)) }
        val tap = intents.lastOrNull()
        assertTrue("期望 WordTap，实际 $tap", tap is ExIntent.WordTap)
        tap as ExIntent.WordTap
        assertTrue(tap.word in listOf("First", "live", "line"))
        assertEquals("ep-0", tap.episodeId)
        assertEquals("First live line.", tap.sentenceEn)
        assertEquals("", tap.sentenceZh)
        assertEquals(0.0, tap.startSec, 0.0001)

        // 实时模式下「更多」不再出现可切换的查词模式（词始终可查）
        swap(
            base(ExView.Transcript, live).copy(
                sheet = ExSheet.ReaderMore,
                vocab = listOf(ExVocabItem("first", "第一", known = false, at = 1L)),
            )
        )
        compose.onAllNodesWithText("查词模式").assertCountEquals(0)
        compose.onAllNodesWithText("退出查词").assertCountEquals(0)
        // 逐词/逐句开关仍保留，可用于关掉实时逐词高亮
        compose.onNodeWithText("逐词高亮").assertExists()
    }

    @Test
    fun live_blank_area_does_not_trigger_word_lookup() {
        val live = liveOn(
            lines = listOf(ExLiveLine(0.0, "0:00", "Hi.")),
            aheadSec = 42.6,
        )
        launch(base(ExView.Transcript, live))
        val node = compose.onNodeWithText("Hi.")
        node.assertExists()
        // 行尾大片空白：旧逻辑按最近字符会误查 "Hi"，新逻辑必须不触发查词。
        node.performTouchInput { click(Offset(width - 4f, centerY)) }
        compose.waitForIdle()
        assertTrue(
            "点空白不应发查词意图，实际 $intents",
            intents.none { it is ExIntent.WordTap },
        )
    }

    /* ------------------------------------------------------------ 设置页 */

    @Test
    fun settings_live_switch_and_advance_chips_dispatch() {
        // 设置页只需验证开关与提前量：抹掉正在播放态避免悬浮迷你条盖住下方设置卡片，点按坐标才稳定。
        launch(base(ExView.Settings).copy(nowPlayingId = null, live = liveOn().copy(on = false)))
        compose.onNodeWithContentDescription("设置分类 全部").performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.OnClick)
        compose.onNodeWithText("实时识别").performScrollTo().assertExists()
        compose.onNodeWithText("实时字幕提前量").performScrollTo().assertExists()
        // 开关数量：外观卡 5（含拟物动效）+ 实时识别 1 + 播放卡 3 + 字幕样式卡 2 + 模块卡 7 + 广告区间跳过 1 + 自动刷新卡 3（本用例只会动静止的实时识别开关）
        compose.onAllNodes(isToggleable()).assertCountEquals(31)
        compose.onAllNodes(isToggleable())[5].performScrollTo().performClick()
        assertEquals(ExIntent.SetModuleLiveAsr(false), intents.last())
        // 提前量选项（当前 60 秒 = 1 分钟）：点「15 秒」发 SetAdvanceSecs(15)
        compose.onNodeWithText("自动连播下一集").performScrollTo()
        compose.onAllNodesWithText("15 秒").onFirst().performClick()
        assertEquals(ExIntent.SetAdvanceSecs(15), intents.last())
        compose.onNodeWithText("跟随播放").performClick()
        assertEquals(ExIntent.SetAdvanceSecs(0), intents.last())
        assertTrue(intents.isNotEmpty())
    }
}
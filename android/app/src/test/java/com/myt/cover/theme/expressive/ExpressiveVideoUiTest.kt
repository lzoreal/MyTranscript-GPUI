package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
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
 * 表现力主题「视频播放」界面验收：16:9 舞台（视频角标 / 中央播放键 / 失败重试 / 缓冲 / 进度时钟 / 无视频封面兜底）、
 * 标题、动作键行、字幕四态与字幕窗（点句 / 长按）、字幕样式浮层、句子长按浮层与返回。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveVideoUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val show0 = ExpressiveDemoData.episodes().first().show
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun sampleLines() = listOf(
        ExVideoLine(0, 0.0, "Hello.", "你好。", active = false),
        ExVideoLine(1, 10.0, "Second line.", null, active = true),
        ExVideoLine(2, 20.0, "Third.", "第三。", active = false),
    )

    private fun video(
        hasVideo: Boolean = true,
        playing: Boolean = false,
        downloaded: Boolean = false,
        downloading: Boolean = false,
        downloadLabel: String = "下载本集",
        buffering: Boolean = false,
        error: String? = null,
        positionMs: Long = 65_000L,
        durationMs: Long = 600_000L,
        transcriptLoading: Boolean = false,
        transcriptError: String? = null,
        transcriptEmpty: Boolean = false,
        lines: List<ExVideoLine> = sampleLines(),
    ) = ExVideo(
        id = "ep-0", show = show0, title = "第一集：开场", meta = "信号与噪声 · 2026/11/13 · 10 分钟",
        hasVideo = hasVideo, hasAudio = true, playing = playing,
        downloading = downloading, downloaded = downloaded, downloadLabel = downloadLabel,
        buffering = buffering, error = error, positionMs = positionMs, durationMs = durationMs,
        transcriptLoading = transcriptLoading, transcriptError = transcriptError,
        transcriptEmpty = transcriptEmpty, lines = lines,
    )

    /** 只落浮层 / 返回；其余意图只记录，页面保持挂载。 */
    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        ExIntent.Back -> s.copy(view = s.videoReturn, videoId = null, video = null, lineTarget = null, sheet = ExSheet.None)
        ExIntent.OpenReaderStyle -> s.copy(sheet = ExSheet.Reader)
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None, lineTarget = null)
        is ExIntent.VideoLineLongPress -> {
            val line = s.video?.lines?.firstOrNull { it.index == i.index }
            if (line == null) s else s.copy(
                sheet = ExSheet.Line,
                lineTarget = ExLineTarget("ep-0", line.index, line.en, line.zh.orEmpty(), line.startSec, bookmarked = false),
            )
        }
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

    private fun videoState(
        v: ExVideo,
        sheet: ExSheet = ExSheet.None,
        lineTarget: ExLineTarget? = null,
        bilingual: Boolean = true,
        readerFontSp: Float = 17f,
        readerLead: Float = 1.5f,
        readerAutoScroll: Boolean = true,
        moduleNotes: Boolean = true,
    ) = ExUiState(
        view = ExView.Video, episodes = emptyList(), nowPlayingId = null, isPlaying = false,
        videoId = v.id, videoReturn = ExView.Home, video = v,
        sheet = sheet, lineTarget = lineTarget,
        bilingual = bilingual, readerFontSp = readerFontSp, readerLead = readerLead,
        readerAutoScroll = readerAutoScroll, moduleNotes = moduleNotes,
    )

    @Test
    fun video_stage_badge_play_overlay_progress_title_meta_and_actions() {
        launch(videoState(video(playing = false)))
        // 视频角标 + 标题 + 元信息 + 进度时钟
        compose.onNodeWithText("视频").assertExists()
        compose.onNodeWithText("第一集：开场").assertExists()
        compose.onNodeWithText("信号与噪声 · 2026/11/13 · 10 分钟").assertExists()
        compose.onNodeWithText("1:05").assertExists()
        compose.onNodeWithText("10:00").assertExists()
        // 中央播放键（cd 播放视频）→ VideoToggle
        compose.onNodeWithContentDescription("播放视频").performClick()
        assertEquals(ExIntent.VideoToggle, intents.last())
        // 动作键行
        compose.onNodeWithText("分享").performClick()
        assertEquals(ExIntent.ShareEpisode("ep-0"), intents.last())
        compose.onNodeWithText("下载本集").performClick()
        assertEquals(ExIntent.DownloadEpisode("ep-0"), intents.last())
        compose.onNodeWithText("从头播放").performClick()
        assertEquals(ExIntent.VideoPlayFromStart("ep-0"), intents.last())
        compose.onNodeWithText("打开播放页").performClick()
        assertEquals(ExIntent.OpenPlayerFromVideo("ep-0"), intents.last())
        compose.onNodeWithText("字幕样式").performClick()
        assertEquals(ExIntent.OpenReaderStyle, intents.last())
        assertEquals(ExSheet.Reader, state.sheet)
        compose.onNodeWithText("双语").assertExists()
    }

    @Test
    fun playing_video_hides_play_overlay_and_flags_error_buffering_download_states() {
        launch(videoState(video(playing = true)))
        // 在播：中央播放键隐藏
        compose.onNodeWithContentDescription("播放视频").assertDoesNotExist()

        // 下载中 / 已下载两态文案与选中态
        compose.runOnIdle {
            state = state.copy(video = state.video!!.copy(downloading = true, downloadLabel = "下载中 42%"))
        }
        compose.onNodeWithText("下载中 42%").performClick()
        assertEquals(ExIntent.DownloadEpisode("ep-0"), intents.last())
        compose.runOnIdle {
            state = state.copy(video = state.video!!.copy(downloading = false, downloaded = true, downloadLabel = "已下载"))
        }
        compose.onNodeWithText("已下载").assertExists()

        // 缓冲提示
        compose.runOnIdle { state = state.copy(video = state.video!!.copy(buffering = true)) }
        compose.onNodeWithText("视频缓冲中…").assertExists()

        // 失败：错误文案（截断到 70 字）+ 重试 → VideoRetry；此时不再显示播放键
        compose.runOnIdle {
            state = state.copy(video = state.video!!.copy(playing = false, buffering = false, error = "解码失败"))
        }
        compose.onNodeWithText("视频播放失败：解码失败").assertExists()
        compose.onNodeWithText("重试视频").performClick()
        assertEquals(ExIntent.VideoRetry, intents.last())
        compose.onNodeWithContentDescription("播放视频").assertDoesNotExist()
    }

    @Test
    fun no_video_stage_uses_cover_fallback_without_progress_or_restart() {
        launch(videoState(video(hasVideo = false, positionMs = 65_000L)))
        compose.onNodeWithText("无视频").assertExists()
        compose.onNodeWithText("视频").assertDoesNotExist()
        compose.onNodeWithContentDescription("播放视频").assertDoesNotExist()
        compose.onNodeWithText("从头播放").assertDoesNotExist()
        // 无视频舞台没有进度时钟（进度条只属于真实视频画面）
        compose.onNodeWithText("1:05").assertDoesNotExist()
        compose.onNodeWithText("10:00").assertDoesNotExist()
        // 其余动作仍在
        compose.onNodeWithText("分享").assertExists()
        compose.onNodeWithText("打开播放页").assertExists()
    }

    @Test
    fun subtitle_states_loading_error_empty_and_line_click_long_press() {
        launch(videoState(video(transcriptLoading = true, lines = emptyList())))
        compose.onNodeWithText("正在加载字幕…").assertExists()

        compose.runOnIdle {
            state = state.copy(video = state.video!!.copy(transcriptLoading = false, transcriptError = "加载超时：网络不可用"))
        }
        compose.onNodeWithText("加载超时：网络不可用").assertExists()
        compose.onNodeWithText("重新加载字幕").performClick()
        assertEquals(ExIntent.ReloadVideoTranscript("ep-0"), intents.last())

        compose.runOnIdle {
            state = state.copy(
                video = state.video!!.copy(transcriptError = null, transcriptEmpty = true, lines = emptyList())
            )
        }
        compose.onNodeWithText("这一集没有可显示的字幕").assertExists()

        compose.runOnIdle {
            state = state.copy(video = state.video!!.copy(transcriptEmpty = false, lines = sampleLines()))
        }
        // 字幕窗：英文 + 有中文的句；只有英文的句不补中文
        compose.onNodeWithText("Hello.").assertExists()
        compose.onNodeWithText("你好。").assertExists()
        compose.onNodeWithText("Second line.").assertExists()
        compose.onNodeWithText("Third.").assertExists()
        compose.onNodeWithText("第三。").assertExists()
        // 点句 → 跳到这一句
        compose.onNodeWithText("Hello.").performClick()
        assertEquals(ExIntent.VideoLineClick("ep-0", 0.0), intents.last())
        // 长按 → 打开句子浮层
        compose.onNodeWithText("Second line.").performTouchInput { longClick() }
        assertTrue(intents.last() is ExIntent.VideoLineLongPress)
        assertEquals(1, (intents.last() as ExIntent.VideoLineLongPress).index)
        assertEquals(ExSheet.Line, state.sheet)
        compose.onNodeWithText("第 0:10 这句").assertExists()
    }

    @Test
    fun reader_sheet_emits_font_lead_bilingual_autoscroll_and_closes() {
        launch(videoState(video(), sheet = ExSheet.Reader, bilingual = true, readerFontSp = 20f, readerLead = 1.45f))
        // 字号/行距改为自由滑块：细粒度字号与行距，不再局限四档/三档芯片。
        compose.onNodeWithContentDescription("字号")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(24f) }
        assertEquals(ExIntent.SetReaderFont(24f), intents.last())
        compose.onNodeWithContentDescription("行距")
            .performSemanticsAction(SemanticsActions.SetProgress) { it(1.65f) }
        assertEquals(ExIntent.SetReaderLead(1.65f), intents.last())
        // 两个开关：双语 / 跟随播放自动滚动
        compose.onAllNodes(isToggleable()).onFirst().performClick()
        assertEquals(ExIntent.SetBilingual(false), intents.last())
        compose.onAllNodes(isToggleable()).onLast().performClick()
        assertEquals(ExIntent.ToggleReaderAutoScroll, intents.last())
        // 关闭圆钮
        compose.onNodeWithContentDescription("关闭字幕样式").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
    }

    @Test
    fun line_sheet_shows_quote_and_emits_copy_note_bookmark_play_jump() {
        launch(
            videoState(
                video(),
                sheet = ExSheet.Line,
                lineTarget = ExLineTarget("ep-0", 1, "Second line.", "第二行。", 10.0, bookmarked = false),
            )
        )
        compose.onNodeWithText("第 0:10 这句").assertExists()
        // 引用卡里的英文与底层字幕窗同文，取浮层首节点
        compose.onAllNodesWithText("Second line.").onFirst().assertExists()
        compose.onNodeWithText("第二行。").assertExists()
        compose.onNodeWithText("复制这一句").performClick()
        assertEquals(ExIntent.LineCopy, intents.last())
        compose.onNodeWithText("记一条笔记").performClick()
        assertEquals(ExIntent.LineNote, intents.last())
        compose.onNodeWithText("加为书签").performClick()
        assertEquals(ExIntent.LineBookmarkToggle, intents.last())
        compose.onNodeWithText("从这一句朗读").performClick()
        assertEquals(ExIntent.LineJump(true), intents.last())
        compose.onNodeWithText("跳到这一句").performClick()
        assertEquals(ExIntent.LineJump(false), intents.last())
        compose.onNodeWithContentDescription("关闭句子操作").performClick()
        assertEquals(ExIntent.CloseSheet, intents.last())
    }

    @Test
    fun line_sheet_bookmarked_and_notes_disabled_variant() {
        launch(
            videoState(
                video(),
                sheet = ExSheet.Line,
                lineTarget = ExLineTarget("ep-0", 1, "Second line.", "第二行。", 10.0, bookmarked = true),
                moduleNotes = false,
            )
        )
        compose.onNodeWithText("移除书签").assertExists()
        compose.onNodeWithText("加为书签").assertDoesNotExist()
        compose.onNodeWithText("记一条笔记").assertDoesNotExist()
        compose.onNodeWithText("复制这一句").assertExists()
        compose.onNodeWithText("从这一句朗读").assertExists()
        compose.onNodeWithText("跳到这一句").assertExists()
    }

    @Test
    fun subtitle_style_font_and_lead_scale_video_subtitle_window() {
        launch(videoState(video(), readerFontSp = 16f, readerLead = 1.3f))
        compose.waitForIdle()
        val small = compose.onNodeWithTag("ex-video-sub-1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.height
        compose.runOnIdle { state = state.copy(readerFontSp = 28f, readerLead = 1.65f) }
        compose.waitForIdle()
        val large = compose.onNodeWithTag("ex-video-sub-1", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue("视频字幕窗应跟随字号/行距放大：$small → $large", large > small * 1.25f)
    }

    @Test
    fun top_back_exits_to_return_view() {
        launch(videoState(video()))
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(ExIntent.Back, intents.last())
        assertEquals(ExView.Home, state.view)
    }
}
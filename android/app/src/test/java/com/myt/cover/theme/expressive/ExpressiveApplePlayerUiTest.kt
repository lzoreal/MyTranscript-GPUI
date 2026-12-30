package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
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

/** Apple Music 风播放页：作为默认播放样式，标题行动作、三键播控、音量条与底部停靠行都接真实意图。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveApplePlayerUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun launchWith(initial: ExUiState) {
        state = initial
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it })
            }
        }
    }

    private fun launch() {
        launchWith(
            ExUiState(
                view = ExView.Player,
                episodes = eps,
                queue = eps.take(3),
                nowPlayingId = "ep-0",
                positionMs = 125_000L,
                isPlaying = false,
                dateLabel = "12月26日 星期六",
            )
        )
        assert(state.playerStyle == ExPlayerStyle.AppleMusic)
    }

    @Test
    fun apple_music_hides_transcript_and_notes_entries_when_modules_off() {
        launchWith(
            ExUiState(
                view = ExView.Player,
                episodes = eps,
                queue = eps.take(3),
                nowPlayingId = "ep-0",
                positionMs = 125_000L,
                isPlaying = false,
                dateLabel = "12月26日 星期六",
                moduleTranscript = false,
                moduleNotes = false,
            )
        )
        compose.onNodeWithContentDescription("当前文字稿").assertDoesNotExist()
        compose.onNodeWithText("暂无文字稿").assertDoesNotExist()
        compose.onNodeWithContentDescription("字幕与文字稿").assertDoesNotExist()
        compose.onNodeWithContentDescription("本集笔记").assertDoesNotExist()
        compose.onNodeWithContentDescription("播放速度 1.0×").assertExists()
        compose.onNodeWithContentDescription("播放队列").assertExists()
    }

    @Test
    fun apple_music_is_the_default_style_with_expected_layout() {
        launch()
        compose.onNodeWithText(eps[0].episode.title, substring = true).assertExists()
        compose.onNodeWithText(eps[0].show.name, substring = true).assertExists()
        // 音质行（播客没有码率时显示集号 · 音频）
        compose.onNodeWithText("音频", substring = true).assertExists()
        // 播放页不再提供应用内音量条（音量统一由系统媒体键控制）
        compose.onNodeWithContentDescription("媒体音量").assertDoesNotExist()
        // 无同步歌词时显示「暂无文字稿」空态（歌词条仍可点开文字稿），不再显示无解释的加载三点
        compose.onNodeWithContentDescription("当前文字稿").assertExists()
        compose.onNodeWithText("暂无文字稿").assertExists()
        compose.onNodeWithTag("ex-player-wait-dots", useUnmergedTree = true).assertDoesNotExist()
        // 进度条对齐 SimpMusic ThinSlider：无拇指粗圆角轨道
        compose.onNodeWithTag("ex-apple-thin-slider").assertExists()
    }

    @Test
    fun themeV2ControlsReplaceAppleTransportAndDispatchShuffle() {
        val v2 = """
            {
              "schema": 2, "id": "v2-player", "name": "V2 Player",
              "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
              "dark": { "bg": "#101010", "panel": "#1c1c1c", "ink": "#f5f5f5", "accent": "#77aaff" },
              "player_style": {
                "archetype": "cover", "cover": "square",
                "controls": ["shuffle", "play", "queue"],
                "progress": "segmented"
              }
            }
        """.trimIndent()
        launchWith(
            ExUiState(
                view = ExView.Player,
                episodes = eps,
                queue = eps.take(3),
                nowPlayingId = "ep-0",
                positionMs = 125_000L,
                isPlaying = false,
                dateLabel = "12月26日 星期六",
                extras = ExUiExtras(
                    customThemes = listOf(ExCustomTheme("v2-player", "V2 Player")),
                    activeCustomThemeId = "v2-player",
                    activeCustomThemeJson = v2,
                ),
            )
        )
        // 声明的按钮按顺序接管原生五键播控，未声明的上一集/下一集不再渲染。
        compose.onNodeWithContentDescription("上一集").assertDoesNotExist()
        compose.onNodeWithContentDescription("下一集").assertDoesNotExist()
        compose.onNodeWithContentDescription("随机播放").assertExists().performClick()
        assertEquals(ExIntent.ToggleShuffle, intents.last())
        // audio 队列按钮由声明保留，标题行的队列动作仍可触达。
        assertTrue(compose.onAllNodesWithContentDescription("播放队列").fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun apple_music_thin_slider_drag_dispatches_seek() {
        launch()
        val duration = state.durationMs
        assertTrue(duration > 0L)
        compose.onNodeWithTag("ex-apple-thin-slider").performTouchInput {
            click(Offset(width * 0.5f, height / 2f))
        }
        compose.waitForIdle()
        val seek = intents.lastOrNull { it is ExIntent.Seek } as? ExIntent.Seek
        assertTrue("拖动进度条应派发 Seek", seek != null)
        val delta = kotlin.math.abs(seek!!.positionMs - (duration * 0.5f).toLong())
        assertTrue("seek 位置应接近轨道中点，实际 ${seek.positionMs} / $duration", delta <= duration * 0.06f)
    }

    @Test
    fun apple_music_title_actions_dispatch_queue_like_and_share() {
        launch()
        compose.onNodeWithContentDescription("加入队列").performClick()
        assertEquals(ExIntent.ToggleQueue, intents.last())
        compose.onNodeWithContentDescription("喜欢").performClick()
        assertEquals(ExIntent.ToggleLiked, intents.last())
        compose.onNodeWithContentDescription("分享").performClick()
        assertEquals(ExIntent.ShareEpisode("ep-0"), intents.last())
    }

    @Test
    fun apple_music_hides_next_peek_while_other_styles_keep_it() {
        // Apple 样式主封面下缘 DstIn 渐隐，后排下一集封面会透出来形成双封面叠影，因此 Apple 样式不铺后排；
        // 其他播放样式仍保留自研母题「后排下一集」。
        launch()
        compose.onNodeWithTag("ex-next-peek").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(playerStyle = ExPlayerStyle.Expressive) }
        compose.onNodeWithTag("ex-next-peek").assertExists()
        compose.runOnIdle { state = state.copy(playerStyle = ExPlayerStyle.Classic) }
        compose.onNodeWithTag("ex-next-peek").assertExists()
        // 其他样式的「后排下一集」仍遵守原规则：队列不足两集或关闭界面动效时消失。
        compose.runOnIdle { state = state.copy(playerStyle = ExPlayerStyle.Expressive, queue = eps.take(1)) }
        compose.onNodeWithTag("ex-next-peek").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(queue = eps.take(3), motion = false) }
        compose.onNodeWithTag("ex-next-peek").assertDoesNotExist()
        compose.runOnIdle { state = state.copy(motion = true) }
        compose.onNodeWithTag("ex-next-peek").assertExists()
    }

    @Test
    fun skip_steps_and_current_lyric_follow_reader_settings() {
        launch()
        compose.runOnIdle { state = state.copy(seekBackSec = 10, seekForwardSec = 20) }
        compose.onNodeWithContentDescription("后退 10 秒").performClick()
        assertEquals(ExIntent.SkipBy(-10), intents.last())
        compose.onNodeWithContentDescription("前进 20 秒").performClick()
        assertEquals(ExIntent.SkipBy(20), intents.last())

        val line = eps[0].transcript.first()
        compose.runOnIdle { state = state.copy(positionMs = line.startMs + 100L, bilingual = true) }
        compose.onNodeWithText(line.zh).assertExists()
        compose.runOnIdle { state = state.copy(bilingual = false) }
        compose.onNodeWithText(line.en).assertExists()
    }

    @Test
    fun apple_player_distinguishes_loading_and_failure_from_empty_lyrics() {
        launch()
        val noTranscript = eps.mapIndexed { i, e -> if (i == 0) e.copy(transcript = emptyList()) else e }
        compose.runOnIdle {
            state = state.copy(episodes = noTranscript, transcriptLoading = true)
        }
        compose.onNodeWithText("正在加载文字稿…").assertExists()
        compose.onNodeWithText("暂无文字稿").assertDoesNotExist()
        compose.runOnIdle {
            state = state.copy(transcriptLoading = false, transcriptError = "文字稿加载失败")
        }
        compose.onNodeWithText("文字稿加载失败").assertExists()
        compose.onNodeWithText("正在加载文字稿…").assertDoesNotExist()
        compose.runOnIdle {
            state = state.copy(transcriptError = null)
        }
        compose.onNodeWithText("暂无文字稿").assertExists()
    }

    @Test
    fun apple_music_transport_and_dock_dispatch_playback_intents() {
        launch()
        compose.onNodeWithContentDescription("后退 15 秒").performClick()
        assertEquals(ExIntent.SkipBy(-15), intents.last())
        compose.onNodeWithContentDescription("前进 30 秒").performClick()
        assertEquals(ExIntent.SkipBy(30), intents.last())
        compose.onNodeWithContentDescription("播放").performClick()
        assertEquals(ExIntent.TogglePlay, intents.last())
        compose.onNodeWithContentDescription("播放速度 1.0×").performClick()
        assertEquals(ExIntent.OpenSpeed, intents.last())
        compose.onNodeWithContentDescription("单集详情").performClick()
        assertEquals(ExIntent.OpenEpisodeDetail("ep-0"), intents.last())
        compose.onNodeWithContentDescription("本集笔记").performClick()
        assertEquals(ExIntent.OpenNotesAt(ExNoteTab.Notes), intents.last())
        compose.onNodeWithContentDescription("字幕与文字稿").performClick()
        assertEquals(ExIntent.OpenTranscript, intents.last())
        compose.onNodeWithContentDescription("播放队列").performClick()
        assertEquals(ExIntent.OpenQueue, intents.last())
    }

    @Test
    fun apple_music_transport_switches_to_pause_immediately_while_starting() {
        launch()
        compose.runOnIdle {
            state = state.copy(extras = state.extras.copy(playStarting = true))
        }
        // 起播等待期：主键立刻切暂停（可再点取消），不再停在播放键像卡住。
        compose.onNodeWithContentDescription("暂停").assertExists()
        compose.onNodeWithContentDescription("播放").assertDoesNotExist()
        compose.onNodeWithContentDescription("暂停").performClick()
        assertEquals(ExIntent.TogglePlay, intents.last())
    }
}
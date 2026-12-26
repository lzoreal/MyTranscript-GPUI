package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.myt.cover.ui.LocalCoverLoader
import com.myt.cover.ui.LocalMotionEnabled
import com.myt.cover.ui.Motion
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 动效巡检回归：主题「界面动效」开关回退到通用 Motion 与表现力页面；
 * 关闭后页面、播放页进度条与逐词文字稿仍保持功能与内容完整，不残留无限动画。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveMotionAuditUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    @Test
    fun themeMotionOverrideControlsMotionEnabled() {
        var override by mutableStateOf(false)
        var seen: Boolean? = null
        compose.setContent {
            CompositionLocalProvider(LocalMotionEnabled provides override) {
                seen = Motion.enabled()
            }
        }
        compose.waitForIdle()
        assertFalse("界面动效关闭时应通知所有 Motion 原语停止动画", seen == true)

        compose.runOnIdle { override = true }
        compose.waitForIdle()
        assertTrue("界面动效打开时保持系统动画开关语义", seen == true)
    }

    @Test
    fun expressive_player_with_motion_off_still_renders_progress() {
        state = ExUiState(
            view = ExView.Player,
            playerStyle = ExPlayerStyle.Expressive,
            episodes = eps,
            queue = eps.take(3),
            nowPlayingId = "ep-0",
            positionMs = 60_000L,
            isPlaying = true,
            motion = false,
            matter = true,
            dateLabel = "12月26日 星期六",
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it })
            }
        }
        compose.onNodeWithContentDescription("播放进度").assertExists()
        compose.onNodeWithText(eps[0].episode.title, substring = true).assertExists()
    }

    @Test
    fun transcript_word_mode_with_motion_off_still_shows_current_line() {
        val ep = eps[0]
        val line = ep.transcript.first { it.en.isNotBlank() }
        val firstWord = line.en.split(' ').first { it.isNotEmpty() }
        state = ExUiState(
            view = ExView.Transcript,
            episodes = listOf(ep),
            queue = listOf(ep),
            nowPlayingId = ep.id,
            positionMs = line.startMs + 100L,
            isPlaying = false,
            motion = false,
            matter = true,
            trWordMode = true,
            dateLabel = "12月26日 星期六",
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it })
            }
        }
        compose.onAllNodesWithText(firstWord, substring = true).onFirst().assertExists()
    }
}
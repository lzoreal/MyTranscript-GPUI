package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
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

/** 正在播放页横向手势：左滑进单集详情，右滑进字幕页；字幕模块关闭时不响应右滑。 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressivePlayerSwipeUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun launch(moduleTranscript: Boolean = true) {
        state = ExUiState(
            view = ExView.Player,
            episodes = eps,
            queue = eps.take(3),
            nowPlayingId = "ep-0",
            positionMs = 125_000L,
            isPlaying = false,
            moduleTranscript = moduleTranscript,
        )
        intents.clear()
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it })
            }
        }
    }

    @Test
    fun swipeLeft_opens_episode_detail() {
        launch()
        compose.onNodeWithTag("ex-player-view").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertTrue("左滑应派发单集详情，实际 $intents", intents.contains(ExIntent.OpenEpisodeDetail("ep-0")))
    }

    @Test
    fun swipeRight_opens_transcript() {
        launch()
        compose.onNodeWithTag("ex-player-view").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertTrue("右滑应派发字幕页，实际 $intents", intents.contains(ExIntent.OpenTranscript))
    }

    @Test
    fun swipeRight_ignored_when_transcript_module_off() {
        launch(moduleTranscript = false)
        compose.onNodeWithTag("ex-player-view").performTouchInput { swipeRight() }
        compose.waitForIdle()
        assertFalse("字幕模块关闭时右滑不应派发意图，实际 $intents", intents.contains(ExIntent.OpenTranscript))
        assertFalse(intents.contains(ExIntent.OpenEpisodeDetail("ep-0")))
    }

    @Test
    fun swipeLeft_in_default_style_also_opens_detail() {
        state = ExUiState(
            view = ExView.Player,
            episodes = eps,
            queue = eps.take(3),
            nowPlayingId = "ep-0",
            positionMs = 125_000L,
            playerStyle = ExPlayerStyle.Expressive,
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it })
            }
        }
        compose.onNodeWithTag("ex-player-view").performTouchInput { swipeLeft() }
        compose.waitForIdle()
        assertEquals(ExIntent.OpenEpisodeDetail("ep-0"), intents.last())
    }
}

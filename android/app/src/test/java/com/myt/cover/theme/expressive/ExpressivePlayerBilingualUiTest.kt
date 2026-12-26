package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 播放页快捷「译文 / 仅英文」开关：对齐经典播放页芯片行（PlayerScreen 343 行），
 * 对齐时一步切换 [ExUiState.bilingual]，四种播放页样式（表现力 / 经典 / 圆封面 / 沉浸）都要有入口。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressivePlayerBilingualUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        is ExIntent.SetBilingual -> s.copy(bilingual = i.value)
        else -> s
    }

    private fun verifyToggle(style: ExPlayerStyle) {
        state = ExUiState(
            episodes = eps,
            queue = eps.take(3),
            nowPlayingId = "ep-0",
            positionMs = 60_000L,
            isPlaying = false,
            dateLabel = "12月26日 星期六",
            view = ExView.Player,
            playerStyle = style,
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it; state = reduce(state, it) })
            }
        }
        // 默认双语：显示「译文」；点一下 → 仅英文
        compose.onAllNodesWithText("译文").onFirst().performClick()
        assertEquals(ExIntent.SetBilingual(false), intents.last())
        compose.waitForIdle()
        compose.onAllNodesWithText("仅英文").onFirst().performClick()
        assertEquals(ExIntent.SetBilingual(true), intents.last())
    }

    @Test
    fun apple_music_style_chip_toggles_bilingual() = verifyToggle(ExPlayerStyle.AppleMusic)

    @Test
    fun expressive_style_chip_toggles_bilingual() = verifyToggle(ExPlayerStyle.Expressive)

    @Test
    fun classic_style_chip_toggles_bilingual() = verifyToggle(ExPlayerStyle.Classic)

    @Test
    fun circle_style_chip_toggles_bilingual() = verifyToggle(ExPlayerStyle.Circle)

    @Test
    fun immersive_style_chip_toggles_bilingual() = verifyToggle(ExPlayerStyle.Immersive)
}
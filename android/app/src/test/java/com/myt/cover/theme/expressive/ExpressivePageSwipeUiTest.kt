package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 一级页左右滑动切换：播客 ↔ 电台 ↔ 发现；发现模块关闭后滑动不再进入发现。
 * 底栏拖动与页面滑动共用同一套一级页顺序与 ExIntent。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressivePageSwipeUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private var state by mutableStateOf(baseState())

    private fun baseState() = ExUiState(
        episodes = eps,
        queue = eps.take(3),
        nowPlayingId = "ep-0",
        positionMs = 60_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
        moduleDiscover = true,
    )

    private fun launch(initial: ExUiState) {
        state = initial
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(
                    state = state,
                    send = { intent ->
                        when (intent) {
                            ExIntent.OpenHome -> state = state.copy(view = ExView.Home, sheet = ExSheet.None)
                            ExIntent.OpenRadio -> state = state.copy(view = ExView.Radio, sheet = ExSheet.None)
                            ExIntent.OpenDiscover -> state = state.copy(view = ExView.Discover, sheet = ExSheet.None)
                            else -> Unit
                        }
                    },
                )
            }
        }
    }

    private fun swipePage(left: Boolean) {
        compose.onNodeWithTag("ex-pager").performTouchInput {
            val y = height * 0.45f
            val from = Offset(if (left) width * 0.86f else width * 0.14f, y)
            val to = Offset(if (left) width * 0.14f else width * 0.86f, y)
            swipe(start = from, end = to, durationMillis = 220)
        }
        compose.waitForIdle()
    }

    @Test
    fun horizontal_swipe_cycles_primary_pages() {
        // 首页：在 Hero 上左滑进入电台（未在播态，Hero 不被迷你胶囊让位）。
        launch(baseState().copy(view = ExView.Home, nowPlayingId = null))
        compose.waitForIdle()

        // 首页：在 Hero 上左滑进入电台。
        compose.onNodeWithTag("ex-hero", useUnmergedTree = true).performTouchInput {
            swipe(
                start = Offset(width * 0.86f, height * 0.5f),
                end = Offset(width * 0.14f, height * 0.5f),
                durationMillis = 220,
            )
        }
        compose.waitForIdle()
        assertEquals(ExView.Radio, state.view)

        // 电台左滑进入发现，再右滑返回电台。
        swipePage(left = true)
        assertEquals(ExView.Discover, state.view)
        swipePage(left = false)
        assertEquals(ExView.Radio, state.view)
        swipePage(left = false)
        assertEquals(ExView.Home, state.view)
    }

    @Test
    fun horizontal_swipe_skips_discover_when_module_disabled() {
        launch(baseState().copy(view = ExView.Radio, moduleDiscover = false, nowPlayingId = null))
        compose.waitForIdle()

        swipePage(left = true)
        assertEquals("发现模块关闭后左滑不应离开电台", ExView.Radio, state.view)
        swipePage(left = false)
        assertEquals("发现模块关闭后右滑直接回播客", ExView.Home, state.view)
        swipePage(left = true)
        assertEquals("播客左滑到电台（跳过已关闭的发现）", ExView.Radio, state.view)
    }
}
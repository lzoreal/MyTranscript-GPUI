package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.abs

/**
 * 底栏双层玻璃：底层静态轨道 + 上层可移动玻璃指示器的行为回归。
 * 只验证可观察行为：滑动中途有克制的横向拉伸、收尾回到格宽、关闭动效直接落位、中途改目标能续接。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveDockGlassUiTest {
    @get:Rule
    val compose = createComposeRule()

    private var view by mutableStateOf(ExView.Home)
    private var motion by mutableStateOf(true)
    private val sent = mutableListOf<ExIntent>()

    private val dockState = ExUiState(
        episodes = ExpressiveDemoData.episodes(),
        dateLabel = "12月26日 星期六",
    )

    private fun launchDock() {
        sent.clear()
        compose.setContent {
            CompositionLocalProvider(LocalExpressiveMotion provides motion) {
                Box(Modifier.fillMaxWidth()) {
                    ExDock(state = dockState.copy(view = view), send = { sent += it })
                }
            }
        }
    }

    private fun bounds(tag: String) = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    private fun indicatorCenterX(): Float = bounds("ex-dock-indicator").center.x

    private fun advanceFrames(count: Int) = repeat(count) { compose.mainClock.advanceTimeByFrame() }

    private fun settleTo(view: ExView, maxFrames: Int = 120): Int {
        compose.runOnIdle { this.view = view }
        compose.waitForIdle()
        val target = bounds("ex-dock-${tabTag(view)}").center.x
        var frames = 0
        while (frames < maxFrames) {
            compose.mainClock.advanceTimeByFrame()
            frames++
            if (abs(indicatorCenterX() - target) < 1.5f && abs(bounds("ex-dock-indicator").width - bounds("ex-dock-podcasts").width) < 1.5f) break
        }
        return frames
    }

    private fun tabTag(view: ExView): String = when (view) {
        ExView.Home -> "podcasts"
        ExView.Radio -> "radio"
        ExView.Discover -> "discover"
        else -> "podcasts"
    }

    @Test
    fun dock_glass_stretches_during_slide_and_settles_back_to_slot_width() {
        compose.mainClock.autoAdvance = false
        launchDock()
        advanceFrames(30)
        compose.waitForIdle()

        val restWidth = bounds("ex-dock-podcasts").width
        assertEquals(restWidth, bounds("ex-dock-indicator").width, 1.5f)
        assertEquals(bounds("ex-dock-podcasts").center.x, indicatorCenterX(), 1.5f)

        compose.runOnIdle { view = ExView.Radio }
        compose.waitForIdle()
        val radio = bounds("ex-dock-radio")
        var maxWidth = restWidth
        var maxCenterWidth = 0f
        for (i in 0 until 90) {
            compose.mainClock.advanceTimeByFrame()
            val w = bounds("ex-dock-indicator").width
            if (w > maxWidth) maxWidth = w
            if (indicatorCenterX() > bounds("ex-dock-podcasts").center.x + 8f &&
                indicatorCenterX() < radio.center.x - 8f && w > maxCenterWidth
            ) {
                maxCenterWidth = w
            }
            if (abs(indicatorCenterX() - radio.center.x) < 1.5f && i > 8) break
        }
        // 中途玻璃被速度带出克制的横向拉伸：>2% 起效，<14% 不夸张。
        assertTrue("滑动中途应采到拉伸帧：rest=$restWidth max=$maxWidth", maxWidth > restWidth * 1.02f)
        assertTrue("拉伸应保持克制：rest=$restWidth max=$maxWidth", maxWidth < restWidth * 1.14f)
        assertTrue("应采样到位移中途帧：maxCenter=$maxCenterWidth", maxCenterWidth > restWidth)
        assertEquals("落位后应停在电台格中央", radio.center.x, indicatorCenterX(), 1.5f)

        // 收尾回弹后回到标准格宽，不残留放大。
        advanceFrames(150)
        compose.waitForIdle()
        assertEquals("收尾后玻璃宽度应回到格宽", restWidth, bounds("ex-dock-indicator").width, 1.5f)
        compose.onAllNodesWithTag("ex-dock-indicator").assertCountEquals(1)
    }

    @Test
    fun dock_glass_follows_horizontal_drag_and_snaps_to_nearest_tab() {
        launchDock()
        compose.waitForIdle()
        val track = bounds("ex-dock-track")
        val podcasts = bounds("ex-dock-podcasts")
        val radio = bounds("ex-dock-radio")
        val start = Offset(podcasts.center.x - track.left, track.center.y - track.top)
        val end = Offset(radio.center.x - track.left, track.center.y - track.top)

        // 按住底栏从播客格拖到电台格：松手吸附电台并只派发一次 OpenRadio，不触发底栏点击。
        compose.onNodeWithTag("ex-dock-track").performTouchInput {
            down(start)
            moveTo(Offset(start.x + (end.x - start.x) * 0.35f, start.y), delayMillis = 60)
            moveTo(Offset(start.x + (end.x - start.x) * 0.7f, start.y), delayMillis = 60)
            moveTo(end, delayMillis = 60)
            up()
        }
        compose.waitForIdle()
        assertEquals(listOf(ExIntent.OpenRadio), sent)
        assertEquals(radio.center.x, indicatorCenterX(), 1.5f)
    }

    @Test
    fun dock_glass_snaps_without_motion() {
        motion = false
        compose.mainClock.autoAdvance = false
        launchDock()
        advanceFrames(5)
        compose.waitForIdle()
        val restWidth = bounds("ex-dock-podcasts").width

        compose.runOnIdle { view = ExView.Discover }
        compose.waitForIdle()
        advanceFrames(5)
        compose.waitForIdle()
        assertEquals("关闭动效应直接落位", bounds("ex-dock-discover").center.x, indicatorCenterX(), 1.5f)
        assertEquals("关闭动效不应保留形变", restWidth, bounds("ex-dock-indicator").width, 1.5f)
    }

    @Test
    fun dock_glass_continues_from_current_slot_when_target_changes_mid_slide() {
        compose.mainClock.autoAdvance = false
        launchDock()
        advanceFrames(30)
        val restWidth = bounds("ex-dock-podcasts").width

        compose.runOnIdle { view = ExView.Radio }
        compose.waitForIdle()
        advanceFrames(6)
        val midX = indicatorCenterX()
        assertTrue(
            "切到中途时玻璃应已离开起点但未到电台：mid=$midX",
            midX > bounds("ex-dock-podcasts").center.x + 5f && midX < bounds("ex-dock-radio").center.x - 5f,
        )

        val frames = settleTo(ExView.Discover, maxFrames = 120)
        assertTrue("中途改目标应在合理帧数内收敛：frames=$frames", frames < 120)
        assertEquals("中途改目标后应停在最终目标格", bounds("ex-dock-discover").center.x, indicatorCenterX(), 1.5f)
        assertEquals("收尾后应回到格宽", restWidth, bounds("ex-dock-indicator").width, 1.5f)
    }
}
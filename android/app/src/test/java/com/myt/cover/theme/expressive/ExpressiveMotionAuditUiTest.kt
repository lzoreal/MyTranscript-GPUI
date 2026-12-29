package com.myt.cover.theme.expressive

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import com.myt.cover.ui.LocalCoverLoader
import com.myt.cover.ui.LocalMotionEnabled
import com.myt.cover.ui.Motion
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
    fun sheetTransitionsKeepUnderlayVisibleAndExitingSheetOnTop() {
        // 进入 sheet：目标 sheet 在上层；底层页不能被 ExitTransition.None 立即移除（否则上滑时露出空白底色）。
        val enter = exViewContentTransform(ExView.Home, ExView.Player, motionOn = true)
        assertTrue("进入 sheet 应绘制在底层页之上", enter.targetContentZIndex > 0f)
        assertTrue("进入 sheet 时底层页应保留可见", enter.initialContentExit != ExitTransition.None)

        // 退出 sheet：目标页在下层，退场 sheet 在上层下滑（否则目标页立即盖住 sheet = 1 帧瞬灭）。
        val exit = exViewContentTransform(ExView.Player, ExView.Home, motionOn = true)
        assertTrue("退场 sheet 应绘制在目标页之上", exit.targetContentZIndex < 0f)
        assertTrue("退场 sheet 应保留下滑退场动画", exit.initialContentExit != ExitTransition.None)

        // sheet 叠 sheet 进出同样保持层级；reduced（motionOff）直接切换。
        val sheetOverSheet = exViewContentTransform(ExView.Player, ExView.Transcript, motionOn = true)
        assertTrue(sheetOverSheet.targetContentZIndex > 0f)
        assertTrue(sheetOverSheet.initialContentExit != ExitTransition.None)
        val reduced = exViewContentTransform(ExView.Home, ExView.Player, motionOn = false)
        assertEquals(ExitTransition.None, reduced.initialContentExit)
    }

    @Test
    fun sheetOpenKeepsUnderlayComposedDuringSlide() {
        compose.mainClock.autoAdvance = false
        var view by mutableStateOf(ExView.Home)
        compose.setContent {
            AnimatedContent(
                targetState = view,
                transitionSpec = { exViewContentTransform(initialState, targetState, motionOn = true) },
                label = "sheetUnderlayProbe",
            ) { v ->
                Box(Modifier.fillMaxSize().testTag(if (v == ExView.Home) "underlay" else "sheet"))
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.onAllNodesWithTag("underlay").onFirst().assertExists()

        compose.runOnIdle { view = ExView.Player }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        // 上滑 100ms 时 sheet 尚未盖满屏幕，底层页必须仍在场，不能露出空白底色。
        val underlay = compose.onAllNodesWithTag("underlay").fetchSemanticsNodes().firstOrNull()
        assertNotNull("进入 sheet 100ms 后底层页应仍可见", underlay)
        val sheet = compose.onAllNodesWithTag("sheet").fetchSemanticsNodes().firstOrNull()
        assertNotNull("进入 sheet 100ms 后 sheet 应已进场", sheet)
        val fullHeight = underlay!!.boundsInRoot.height
        assertTrue(
            "进入 100ms 时 sheet 应在中途（top=${sheet!!.boundsInRoot.top}, h=$fullHeight）",
            sheet.boundsInRoot.top > 0f && sheet.boundsInRoot.top < fullHeight,
        )
        compose.mainClock.advanceTimeBy(600)
        assertTrue(
            "sheet 落位后底层页应退出组合",
            compose.onAllNodesWithTag("underlay").fetchSemanticsNodes().isEmpty(),
        )
    }

    @Test
    fun sheetExitKeepsExitingSheetOnTopDuringSlide() {
        compose.mainClock.autoAdvance = false
        var view by mutableStateOf(ExView.Player)
        compose.setContent {
            AnimatedContent(
                targetState = view,
                transitionSpec = { exViewContentTransform(initialState, targetState, motionOn = true) },
                label = "sheetExitProbe",
            ) { v ->
                Box(Modifier.fillMaxSize().testTag(if (v == ExView.Home) "target" else "sheet"))
            }
        }
        compose.mainClock.advanceTimeByFrame()
        compose.runOnIdle { view = ExView.Home }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(100)
        compose.waitForIdle()
        val target = compose.onAllNodesWithTag("target").fetchSemanticsNodes().firstOrNull()
        assertNotNull("目标页应在 sheet 下方就位", target)
        val sheet = compose.onAllNodesWithTag("sheet").fetchSemanticsNodes().firstOrNull()
        assertNotNull("退场 sheet 应保留下滑动画（不能瞬间销毁）", sheet)
        val fullHeight = target!!.boundsInRoot.height
        assertTrue(
            "退场 100ms 时 sheet 应在下滑途中（top=${sheet!!.boundsInRoot.top}, h=$fullHeight）",
            sheet.boundsInRoot.top > 0f && sheet.boundsInRoot.top < fullHeight,
        )
        compose.mainClock.advanceTimeBy(400)
        assertTrue(
            "退场完成后 sheet 应退出组合",
            compose.onAllNodesWithTag("sheet").fetchSemanticsNodes().isEmpty(),
        )
    }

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
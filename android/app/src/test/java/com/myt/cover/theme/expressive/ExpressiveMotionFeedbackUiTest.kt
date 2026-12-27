package com.myt.cover.theme.expressive

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.sp
import com.myt.cover.ui.AppToastBus
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * 克制动效六场景原语回归：数字滚动 / 状态文案切换 / 骨架屏与揭示 / Toast 宿主 / 计数 Badge / 思考呼吸。
 * 重点验证语义文本完整、状态切换与开关关闭后的静态回退，不依赖截图。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveMotionFeedbackUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun animated_counter_keeps_single_semantic_text_across_updates() {
        var value by mutableStateOf(35)
        compose.setContent {
            ExAnimatedCounter(
                value = value,
                prefix = "下载本集音频 ",
                suffix = "%",
                size = 12.5.sp,
                weight = androidx.compose.ui.text.font.FontWeight.Medium,
            )
        }
        compose.waitForIdle()
        compose.onNodeWithText("下载本集音频 35%").assertExists()

        compose.runOnIdle { value = 40 }
        compose.waitForIdle()
        compose.onNodeWithText("下载本集音频 40%").assertExists()
    }

    @Test
    fun state_text_swaps_between_values() {
        var text by mutableStateOf("未开始")
        compose.setContent {
            ExStateText(text = text, size = 16.sp)
        }
        compose.waitForIdle()
        compose.onNodeWithText("未开始").assertExists()

        compose.runOnIdle { text = "下载中 42%" }
        compose.waitForIdle()
        compose.onNodeWithText("下载中 42%").assertExists()
        compose.onNodeWithText("未开始").assertDoesNotExist()
    }

    @Test
    fun skeleton_reveal_shows_skeleton_then_content() {
        var loading by mutableStateOf(true)
        compose.setContent {
            ExSkeletonReveal(
                loading = loading,
                modifier = Modifier,
                skeleton = { ExSkeletonLines(lineCount = 3) },
                content = { ExText("内容已就绪") },
            )
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ex-skeleton").assertExists()
        compose.onNodeWithText("内容已就绪").assertDoesNotExist()

        compose.runOnIdle { loading = false }
        compose.waitForIdle()
        compose.onNodeWithText("内容已就绪").assertExists()
        compose.onNodeWithTag("ex-skeleton").assertDoesNotExist()
    }

    @Test
    fun skeleton_and_reveal_fall_back_static_when_motion_off() {
        var loading by mutableStateOf(true)
        compose.setContent {
            CompositionLocalProvider(LocalExpressiveMotion provides false) {
                ExSkeletonReveal(
                    loading = loading,
                    skeleton = { ExSkeletonLines(lineCount = 2) },
                    content = { ExText("静态内容") },
                )
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ex-skeleton").assertExists()

        compose.runOnIdle { loading = false }
        compose.waitForIdle()
        compose.onNodeWithText("静态内容").assertExists()
        compose.onNodeWithTag("ex-skeleton").assertDoesNotExist()
    }

    @Test
    fun count_badge_updates_and_hides_at_zero() {
        var count by mutableStateOf(3)
        compose.setContent {
            ExCountBadge(count = count)
        }
        compose.waitForIdle()
        compose.onNodeWithText("3").assertExists()

        compose.runOnIdle { count = 4 }
        compose.waitForIdle()
        compose.onNodeWithText("4").assertExists()

        compose.runOnIdle { count = 0 }
        compose.waitForIdle()
        compose.onNodeWithText("4").assertDoesNotExist()
    }

    @Test
    fun thinking_text_renders_and_swaps_state() {
        var text by mutableStateOf("正在用 AI 分析…")
        compose.setContent {
            Column {
                ExThinkingText(text = text)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithText("正在用 AI 分析…").assertExists()

        compose.runOnIdle { text = "AI 未发现广告段" }
        compose.waitForIdle()
        compose.onNodeWithText("AI 未发现广告段").assertExists()
    }

    @Test
    fun toast_host_shows_bus_event_and_auto_dismisses() {
        compose.mainClock.autoAdvance = false
        compose.setContent {
            CompositionLocalProvider(LocalExpressiveMotion provides false) {
                ExToastHost()
            }
        }
        compose.mainClock.advanceTimeByFrame()
        var accepted = false
        compose.runOnIdle { accepted = AppToastBus.show("已加入播放队列") }
        compose.waitForIdle()
        repeat(3) { compose.mainClock.advanceTimeByFrame() }
        compose.waitForIdle()
        compose.mainClock.advanceTimeBy(200)
        compose.waitForIdle()
        org.junit.Assert.assertTrue("宿主应已挂载并接收 Toast 事件", accepted)
        compose.onNodeWithTag("ex-toast").assertExists()
        compose.onNodeWithText("已加入播放队列").assertExists()

        // 停留 2300ms + 退场 100ms 后自动收起
        compose.mainClock.advanceTimeBy(2800)
        compose.waitForIdle()
        compose.onNodeWithTag("ex-toast").assertDoesNotExist()
        compose.onAllNodesWithText("已加入播放队列").assertCountEquals(0)
    }
}
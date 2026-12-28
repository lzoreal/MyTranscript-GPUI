package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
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
 * 全部功能浮层补齐经典入口 + 设置分区直达验收：
 * - 经典 MeScreen「全部功能」里的 播放页 / 阅读页 / 电台 / 内置插件 / 关于与诊断 / 主题外观 都在本层有真实入口并发出对应意图；
 * - 浮层入口多，内区可滚动，靠后的行滚入视口后可点；
 * - 设置页收到 settingsFocus（外观 / 插件 / 关于）时滚到对应卡片并清空定位；
 * - 「我的」页应用区有「主题外观」直达外观分区；
 * - 演示控制器 reducer：OpenSettingsAt 带定位进设置、ClearSettingsFocus 清空、OpenPlayer 回播放页。
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveFeaturesUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val eps = ExpressiveDemoData.episodes()
    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    private fun reduce(s: ExUiState, i: ExIntent): ExUiState = when (i) {
        // 业务跳转只记录意图、不真正换页，便于同一用例里连续点多个入口；定位清空要落状态驱动重组。
        ExIntent.ClearSettingsFocus -> s.copy(settingsFocus = null)
        ExIntent.CloseSheet -> s.copy(sheet = ExSheet.None)
        else -> s
    }

    private fun launch(initial: ExUiState) {
        state = initial
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it; state = reduce(state, it) })
            }
        }
    }

    private fun featuresState() = ExUiState(
        episodes = eps,
        nowPlayingId = "ep-0",
        positionMs = 60_000L,
        isPlaying = false,
        dateLabel = "12月26日 星期六",
        view = ExView.Home,
        sheet = ExSheet.Features,
    )

    @Test
    fun features_sheet_dismisses_on_downward_swipe() {
        launch(featuresState())
        compose.onNodeWithTag("ex-sheet").assertExists()
        compose.onNodeWithTag("ex-sheet").performTouchInput {
            swipe(start = center, end = center + Offset(0f, 700f), durationMillis = 220)
        }
        compose.waitForIdle()
        assertEquals(ExIntent.CloseSheet, intents.last())
        assertEquals(ExSheet.None, state.sheet)
    }

    @Test
    fun features_sheet_has_all_classic_extra_entries() {
        launch(featuresState())
        listOf("播放页", "阅读页", "电台", "主题外观", "内置插件", "关于与诊断").forEach { label ->
            assertTrue("缺少入口：$label", compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test
    fun features_sheet_hides_entries_of_disabled_modules() {
        launch(
            featuresState().copy(
                moduleDiscover = false, moduleVideo = false, moduleLocal = false,
                moduleTranscript = false, moduleNotes = false, cardsEnabled = false,
            )
        )
        listOf("文字稿", "阅读页", "摘录与笔记", "发现", "视频播放", "本地文件", "学习卡片").forEach { label ->
            assertTrue("关闭的模块入口不应出现：$label", compose.onAllNodesWithText(label).fetchSemanticsNodes().isEmpty())
        }
        // 其余入口不受影响
        listOf("播放页", "电台", "下载管理", "主题外观").forEach { label ->
            assertTrue("缺少入口：$label", compose.onAllNodesWithText(label).fetchSemanticsNodes().isNotEmpty())
        }
    }

    @Test
    fun features_sheet_new_entries_emit_real_intents() {
        launch(featuresState())
        compose.onNodeWithText("播放页").performScrollTo().performClick()
        assertEquals(ExIntent.OpenPlayer, intents.last())

        compose.onNodeWithText("阅读页").performScrollTo().performClick()
        assertEquals(ExIntent.OpenTranscript, intents.last())

        // 底层首页底栏也有「电台」标签，浮层后组合，取最后一个匹配节点
        compose.onAllNodesWithText("电台").onLast().performScrollTo().performClick()
        assertEquals(ExIntent.OpenRadio, intents.last())

        compose.onNodeWithText("主题外观").performScrollTo().performClick()
        assertEquals(ExIntent.OpenSettingsAt(ExSettingsCard.Appearance), intents.last())

        compose.onNodeWithText("内置插件").performScrollTo().performClick()
        assertEquals(ExIntent.OpenSettingsAt(ExSettingsCard.Plugins), intents.last())

        compose.onNodeWithText("关于与诊断").performScrollTo().performClick()
        assertEquals(ExIntent.OpenSettingsAt(ExSettingsCard.About), intents.last())
    }

    @Test
    fun settings_focus_scrolls_to_about_then_clears() {
        launch(
            ExUiState(
                episodes = eps,
                nowPlayingId = "ep-0",
                isPlaying = false,
                view = ExView.Settings,
                settingsFocus = ExSettingsCard.About,
            )
        )
        compose.waitForIdle()
        // 直达关于卡片：项目主页一行在视口内可见；定位随后被清空
        compose.onNodeWithText("项目主页").assertIsDisplayed()
        assertEquals(ExIntent.ClearSettingsFocus, intents.last())
        assertEquals(null, state.settingsFocus)
    }

    @Test
    fun settings_focus_scrolls_to_plugins() {
        launch(
            ExUiState(
                episodes = eps,
                nowPlayingId = "ep-0",
                isPlaying = false,
                view = ExView.Settings,
                settingsFocus = ExSettingsCard.Plugins,
            )
        )
        compose.waitForIdle()
        compose.onNodeWithText("文字稿库").assertIsDisplayed()
        assertEquals(ExIntent.ClearSettingsFocus, intents.last())
    }

    @Test
    fun me_page_theme_appearance_row_opens_settings_appearance() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenMe)
        val me = checkNotNull(c.state.me)
        launch(
            ExUiState(
                episodes = eps,
                nowPlayingId = "ep-0",
                isPlaying = false,
                view = ExView.Me,
                me = me,
            )
        )
        // 我的页是 LazyColumn：应用节在第 7 项（header / month / shortcuts / browse / library / stats / tools / app）
        compose.onAllNodes(hasScrollToIndexAction()).onFirst().performScrollToIndex(7)
        compose.onNodeWithText("主题外观").performClick()
        assertEquals(ExIntent.OpenSettingsAt(ExSettingsCard.Appearance), intents.last())
    }

    @Test
    fun demo_controller_settings_focus_and_open_player() {
        val c = ExpressiveDemoController(systemDark = { true })
        c.send(ExIntent.OpenSettingsAt(ExSettingsCard.About))
        assertEquals(ExView.Settings, c.state.view)
        assertEquals(ExSettingsCard.About, c.state.settingsFocus)
        c.send(ExIntent.ClearSettingsFocus)
        assertEquals(null, c.state.settingsFocus)
        // 普通进设置不带定位
        c.send(ExIntent.OpenSettingsAt(ExSettingsCard.Plugins))
        c.send(ExIntent.OpenSettings)
        assertEquals(null, c.state.settingsFocus)
        // 任意页回播放页
        c.send(ExIntent.OpenPlayer)
        assertEquals(ExView.Player, c.state.view)
        assertEquals(ExSheet.None, c.state.sheet)
    }
}
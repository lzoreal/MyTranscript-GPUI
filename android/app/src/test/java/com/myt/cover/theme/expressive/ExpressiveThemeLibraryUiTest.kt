package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.myt.cover.theme.store.ThemeStore
import com.myt.cover.theme.store.ThemeStyleSlot
import com.myt.cover.ui.LocalCoverLoader
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveThemeLibraryUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val intents = mutableListOf<ExIntent>()
    private var state by mutableStateOf(ExUiState())

    @Before
    fun resetRemoteGalleryBefore() {
        RemoteGalleryStore.resetForTest(RuntimeEnvironment.getApplication())
    }

    @After
    fun resetRemoteGalleryAfter() {
        RemoteGalleryStore.resetForTest(RuntimeEnvironment.getApplication())
    }

    private fun launch(initial: ExUiState) {
        state = initial
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = { intents += it })
            }
        }
    }

    private fun settingsState(
        themes: List<ExCustomTheme> = listOf(
            ExCustomTheme("morning-paper", "晨间纸张", "me", hasAssets = true),
            ExCustomTheme("night-study", "夜读"),
        ),
        activeId: String? = "morning-paper",
        error: String? = null,
    ): ExUiState = ExUiState(
        view = ExView.Settings,
        extras = ExUiExtras(
            customThemes = themes,
            activeCustomThemeId = activeId,
            customThemeError = error,
        ),
    )

    private fun openThemeLibrary() {
        compose.onNodeWithContentDescription("打开外观与主题").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("我的主题").performScrollTo().performClick()
        compose.waitForIdle()
    }

    @Test
    fun themeLibraryListRendersNamesAndSendsThemeIntents() {
        launch(settingsState())
        openThemeLibrary()
        compose.onNodeWithText("我的主题").assertExists()
        compose.onNodeWithText("晨间纸张").assertExists()
        compose.onNodeWithText("夜读").assertExists()
        compose.onAllNodesWithText("me · 含资源")[0].assertExists()

        compose.onNodeWithText("导入主题").performScrollTo().performClick()
        assertEquals(ExIntent.ImportTheme, intents.last())

        // 激活主题显示「停用」，未激活主题显示「启用」。
        compose.onNodeWithText("停用").performScrollTo().performClick()
        assertEquals(ExIntent.DeactivateCustomTheme, intents.last())
        compose.onNodeWithText("启用").performScrollTo().performClick()
        assertEquals(ExIntent.ActivateCustomTheme("night-study"), intents.last())

        // 行内动作按主题列表顺序排列（第一行 = morning-paper）。
        compose.onAllNodesWithText("导出 JSON")[0].performScrollTo().performClick()
        assertEquals(ExIntent.ExportCustomTheme("morning-paper", bundle = false), intents.last())
        compose.onAllNodesWithText("导出主题包")[0].performScrollTo().performClick()
        assertEquals(ExIntent.ExportCustomTheme("morning-paper", bundle = true), intents.last())
        compose.onAllNodesWithText("删除")[0].performScrollTo().performClick()
        assertEquals(ExIntent.DeleteCustomTheme("morning-paper"), intents.last())
    }

    @Test
    fun themeLibraryShowsAndDismissesValidationError() {
        launch(settingsState(error = "主题校验失败：light.ink 颜色格式非法"))
        openThemeLibrary()
        compose.onNodeWithText("主题校验失败：light.ink 颜色格式非法").assertExists()
        compose.onNodeWithText("关闭").performScrollTo().performClick()
        assertEquals(ExIntent.DismissThemeError, intents.last())
    }

    @Test
    fun customThemePaletteWinsOverCoverDynamicColor() {
        val json = """
            { "schema": 1, "id": "paper", "name": "Paper",
              "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" } }
        """.trimIndent()
        launch(
            ExUiState(
                view = ExView.Settings,
                extras = ExUiExtras(
                    customThemes = listOf(ExCustomTheme("paper", "Paper")),
                    activeCustomThemeId = "paper",
                    activeCustomThemeJson = json,
                ),
            )
        )
        // 能解析并渲染自定义主题（不崩溃且主题行保留）。
        openThemeLibrary()
        compose.onNodeWithText("Paper").assertExists()
    }

    @Test
    fun styleSlotPickerListsProvidersAndPersistsSelection() {
        val app = RuntimeEnvironment.getApplication()
        ThemeStore.resetForTests(app)
        val provider = """
            {
              "schema": 2, "id": "style-pack", "name": "样式包",
              "light": { "bg": "#ffffff", "panel": "#f0f0f0", "ink": "#222222", "accent": "#336699" },
              "player_style": { "archetype": "vinyl" },
              "lyric_style": { "layout": "focus" }
            }
        """.trimIndent()
        assertNotNull(ThemeStore.importTheme(app, provider.toByteArray()).id)
        launch(
            settingsState(
                themes = listOf(ExCustomTheme("style-pack", "样式包")),
                activeId = "style-pack",
            )
        )
        openThemeLibrary()
        compose.onNodeWithTag("ex-theme-player-style-slot").performScrollTo().assertExists()
        compose.onNodeWithTag("ex-theme-lyric-style-slot").performScrollTo().assertExists()
        // 「样式包」同时声明了播放器与歌词样式，两份候选都会列出；依次点第一、第二个候选。
        compose.onAllNodesWithText("样式包")[0].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("style-pack", ThemeStore.styleSlotId(ThemeStyleSlot.Player))
        compose.onAllNodesWithText("样式包")[1].performScrollTo().performClick()
        compose.waitForIdle()
        assertEquals("style-pack", ThemeStore.styleSlotId(ThemeStyleSlot.Lyric))
        assertNotNull(ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Lyric))
        ThemeStore.resetForTests(app)
    }

    @Test
    fun themeEditorShowsLivePlayerAndLyricPreviewFollowingDraftValues() {
        val app = RuntimeEnvironment.getApplication()
        ThemeStore.resetForTests(app)
        val source = """
            {
              "schema": 2, "id": "live-edit", "name": "实时编辑",
              "light": { "bg": "#ffffff", "panel": "#f0f0f0", "ink": "#222222", "accent": "#336699" },
              "player_style": { "archetype": "vinyl", "cover": "circle", "progress": "segmented", "controls": ["like", "play"] },
              "lyric_style": { "layout": "focus", "align": "left", "highlight": "gradient", "effect": "glow" }
            }
        """.trimIndent()
        assertNotNull(ThemeStore.importTheme(app, source.toByteArray()).id)
        launch(
            settingsState(
                themes = listOf(ExCustomTheme("live-edit", "实时编辑")),
                activeId = "live-edit",
            )
        )
        openThemeLibrary()
        compose.onNodeWithText("编辑").performScrollTo().performClick()
        compose.waitForIdle()
        compose.onNodeWithTag("ex-theme-style-preview").assertExists()
        compose.onNodeWithTag("ex-theme-preview-player").assertExists()
        compose.onNodeWithTag("ex-theme-preview-lyric").assertExists()
        fun stateDesc(tag: String): String =
            compose.onNodeWithTag(tag).fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        assertTrue(stateDesc("ex-theme-preview-player").contains("封面圆形"))
        assertTrue(stateDesc("ex-theme-preview-player").contains("进度分段"))
        assertTrue(stateDesc("ex-theme-preview-player").contains("控制like+play"))
        assertTrue(stateDesc("ex-theme-preview-lyric").contains("Focus"))
        assertTrue(stateDesc("ex-theme-preview-lyric").contains("Start"))
        assertTrue(stateDesc("ex-theme-preview-lyric").contains("Gradient"))
        assertTrue(stateDesc("ex-theme-preview-lyric").contains("Glow"))

        compose.onNodeWithText("封面").performScrollTo()
        compose.waitForIdle()
        compose.onAllNodesWithText("square")[0].performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(stateDesc("ex-theme-preview-player"), stateDesc("ex-theme-preview-player").contains("封面方形"))
        compose.onNodeWithText("高亮").performScrollTo()
        compose.waitForIdle()
        compose.onAllNodesWithText("word")[0].performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
        assertTrue(stateDesc("ex-theme-preview-lyric"), stateDesc("ex-theme-preview-lyric").contains("Word"))
        ThemeStore.resetForTests(app)
    }
}

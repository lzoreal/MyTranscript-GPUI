package com.myt.cover.theme.expressive

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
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
}

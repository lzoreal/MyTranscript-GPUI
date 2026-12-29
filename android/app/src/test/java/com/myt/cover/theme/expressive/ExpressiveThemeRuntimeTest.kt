package com.myt.cover.theme.expressive

import android.app.Application
import android.graphics.Bitmap
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.myt.cover.data.HomeModule
import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import com.myt.cover.theme.schema.ResolvedTheme
import com.myt.cover.theme.schema.SurfaceRole
import com.myt.cover.theme.schema.ThemeMode
import com.myt.cover.theme.schema.ThemeResolveResult
import com.myt.cover.theme.schema.ThemeSchema
import com.myt.cover.ui.LocalCoverLoader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.nio.file.Files

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.LEGACY)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExpressiveThemeRuntimeTest {
    @get:Rule
    val compose = createComposeRule()

    private val app: Application get() = RuntimeEnvironment.getApplication()

    private val fullTheme = """
        {
          "schema": 1,
          "id": "runtime-test",
          "name": "Runtime",
          "light": { "bg": "#101010", "panel": "#202020", "panel2": "#303030", "ink": "#f0f0f0", "soft": "#c0c0c0", "dim": "#808080", "line": "#444444", "accent": "#aa5500", "accent2": "#0055aa" },
          "style": { "radius": 3, "card_radius": 7, "border_width": 2, "sharp": false, "serif": false, "font_ui": "Segoe UI" },
          "recipes": {
            "chip": { "surface": "panel2", "border": "accent", "text": "accent2", "radius": 4, "border_width": 3, "padding": 9 },
            "card": { "surface": "panel", "border": "panel2", "text": "accent", "radius": 6, "border_width": 4 }
          },
          "effects": { "background": "scanlines", "intensity": 0.5 },
          "assets": [
            { "id": "bg", "kind": "image", "path": "bg.png" },
            { "id": "font", "kind": "font", "path": "font.ttf" }
          ],
          "background": { "light": { "asset": "bg", "fit": "tile", "opacity": 0.8, "dim": 0.2 } }
        }
    """.trimIndent()

    private fun resolve(json: String, mode: ThemeMode = ThemeMode.Light): ResolvedTheme {
        val result = ThemeSchema.resolve(json, mode)
        assertTrue("resolve failed: $result", result is ThemeResolveResult.Ok)
        return (result as ThemeResolveResult.Ok).theme
    }

    @Test
    fun roleColorsComeFromResolvedTokens() {
        val theme = resolve(fullTheme)
        assertEquals(Color(theme.tokens.color("bg")), themeRoleColor(theme, SurfaceRole.Bg))
        assertEquals(Color(theme.tokens.color("panel")), themeRoleColor(theme, SurfaceRole.Panel))
        assertEquals(Color(theme.tokens.color("nav")), themeRoleColor(theme, SurfaceRole.Nav))
        assertEquals(Color.Transparent, themeRoleColor(theme, SurfaceRole.Transparent))
    }

    @Test
    fun recipeHelpersHonorRecipeAndSharpStyle() {
        val theme = resolve(fullTheme)
        assertEquals(Color(theme.tokens.color("panel2")), themeRecipeSurface(theme, "chip"))
        assertEquals(Color(theme.tokens.color("accent")), themeRecipeBorder(theme, "chip"))
        assertEquals(Color(theme.tokens.color("accent2")), themeRecipeText(theme, "chip"))
        assertEquals(4f, themeRecipeRadius(theme, "chip", 50f))
        assertEquals(3f, themeRecipeBorderWidth(theme, "chip", 1f))
        assertEquals(9f, themeRecipePadding(theme, "chip", 13f))
        assertNull(themeRecipeSurface(theme, "missing"))

        assertEquals(3f, themeStyleRadius(theme, 12f))
        assertEquals(7f, themeStyleRadius(theme, 12f, card = true))
        assertEquals(2f, themeStyleBorderWidth(theme, 0.75f))
        assertNull(themeRecipeSurface(null, "chip"))
        assertEquals(50f, themeRecipeRadius(null, "chip", 50f))

        val sharp = resolve(fullTheme.replace("\"sharp\": false", "\"sharp\": true"))
        assertEquals(0f, themeRecipeRadius(sharp, "chip", 50f))
        assertEquals(0f, themeStyleRadius(sharp, 12f))
        assertEquals(0f, themeRecipeRadius(sharp, "missing", 50f))
    }

    @Test
    fun surfaceDecorationFollowsBackgroundAndEffects() {
        val theme = resolve(fullTheme)
        assertTrue(theme.hasSurfaceDecoration())
        val none = resolve(
            """{ "schema": 1, "id": "plain", "name": "Plain", "light": { "bg": "#ffffff", "panel": "#eeeeee", "ink": "#111111", "accent": "#0000ff" } }"""
        )
        assertFalse(none.hasSurfaceDecoration())
        val glow = resolve(
            """{ "schema": 1, "id": "glow", "name": "Glow", "light": { "bg": "#ffffff", "panel": "#eeeeee", "ink": "#111111", "accent": "#0000ff" }, "effects": { "cover_glow": true, "intensity": 0.4 } }"""
        )
        assertTrue(glow.hasSurfaceDecoration())
    }

    @Test
    fun homeLayoutOrchestrationReordersModulesAndRevealsListedOnes() {
        val fallback = com.myt.cover.data.HomeModule.entries.toList()
        val hidden = setOf(com.myt.cover.data.HomeModule.Stats, com.myt.cover.data.HomeModule.Hero)
        // 无主题或默认模块表：不覆盖用户布局。
        val plain = resolve(
            """{ "schema": 1, "id": "plain", "name": "Plain", "light": { "bg": "#ffffff", "panel": "#eeeeee", "ink": "#111111", "accent": "#0000ff" } }"""
        )
        assertEquals(fallback to hidden, themeHomeLayout(plain, fallback, hidden))
        // 自定义模块顺序：列出的模块提前并取消隐藏，其余保持原相对顺序。
        val themed = resolve(
            """
            {
              "schema": 1, "id": "layout-test", "name": "Layout",
              "light": { "bg": "#ffffff", "panel": "#eeeeee", "ink": "#111111", "accent": "#0000ff" },
              "layout": { "home_modules": ["stats", "shows", "hero", "unknown"] }
            }
            """.trimIndent()
        )
        val (order, hiddenAfter) = themeHomeLayout(themed, fallback, hidden)
        assertEquals(
            listOf(
                com.myt.cover.data.HomeModule.Stats,
                com.myt.cover.data.HomeModule.Shows,
                com.myt.cover.data.HomeModule.Hero,
            ) + fallback.filterNot {
                it == com.myt.cover.data.HomeModule.Stats ||
                    it == com.myt.cover.data.HomeModule.Shows ||
                    it == com.myt.cover.data.HomeModule.Hero
            },
            order,
        )
        assertFalse(com.myt.cover.data.HomeModule.Stats in hiddenAfter)
        assertFalse(com.myt.cover.data.HomeModule.Hero in hiddenAfter)
    }

    @Test
    fun safeAssetFileRejectsTraversalAndOutsidePaths() {
        val dir = Files.createTempDirectory("theme-assets").toFile()
        val file = File(dir, "cards/a.png")
        file.parentFile!!.mkdirs()
        file.writeBytes(byteArrayOf(1, 2, 3))
        assertEquals(file.canonicalFile, safeThemeAssetFile(dir.path, "cards/a.png"))
        assertNull(safeThemeAssetFile(dir.path, "../outside.png"))
        assertNull(safeThemeAssetFile(dir.path, "cards/../../outside.png"))
        assertNull(safeThemeAssetFile(dir.path, "/absolute.png"))
        assertNull(safeThemeAssetFile(dir.path, "cards\\a.png"))
        assertNull(safeThemeAssetFile(dir.path, ""))
    }

    private fun writeTinyPng(name: String): File {
        val dir = File(app.filesDir, "themes/runtime-test/assets")
        dir.mkdirs()
        val file = File(dir, name)
        val bitmap = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(0xFFAA5500.toInt())
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return dir
    }

    @Test
    fun activeThemeRendersBackdropEffectsAndSurvivesBadFontAsset() {
        val assets = writeTinyPng("bg.png")
        // 非法字体文件应被跳过并回落到默认字体，不崩溃。
        File(assets, "font.ttf").writeText("not-a-font")
        val themeJson = """
            {
              "schema": 1,
              "id": "runtime-test",
              "name": "Runtime",
              "light": { "bg": "#101010", "panel": "#202020", "panel2": "#303030", "ink": "#f0f0f0", "soft": "#c0c0c0", "dim": "#808080", "line": "#444444", "accent": "#aa5500", "accent2": "#0055aa" },
              "style": { "radius": 3, "card_radius": 7, "border_width": 2, "card_background": { "asset": "bg", "slice": 12 } },
              "recipes": { "chip": { "radius": 4, "surface": "panel2" }, "card": { "surface": "panel", "border": "accent" } },
              "effects": { "background": "ripple", "intensity": 0.6 },
              "assets": [
                { "id": "bg", "kind": "image", "path": "bg.png" },
                { "id": "font", "kind": "font", "path": "font.ttf" }
              ],
              "background": { "light": { "asset": "bg", "fit": "tile", "opacity": 0.8, "dim": 0.2 } }
            }
        """.trimIndent()
        val state = ExUiState(
            view = ExView.Settings,
            extras = ExUiExtras(
                customThemes = listOf(ExCustomTheme("runtime-test", "Runtime", hasAssets = true)),
                activeCustomThemeId = "runtime-test",
                activeCustomThemeJson = themeJson,
                activeCustomThemeAssetsDir = assets.path,
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ex-theme-backdrop").assertExists()
        compose.onNodeWithTag("ex-theme-effects").assertExists()
        compose.onNodeWithTag("ex-pager").assertExists()
    }

    @Test
    fun effectsHiddenWhenMotionDisabled() {
        writeTinyPng("bg.png")
        val themeJson = """
            {
              "schema": 1,
              "id": "runtime-test",
              "name": "Runtime",
              "light": { "bg": "#101010", "panel": "#202020", "ink": "#f0f0f0", "accent": "#aa5500" },
              "effects": { "background": "grain", "intensity": 0.6 }
            }
        """.trimIndent()
        val state = ExUiState(
            motion = false,
            view = ExView.Settings,
            extras = ExUiExtras(
                activeCustomThemeId = "runtime-test",
                activeCustomThemeJson = themeJson,
                customThemes = listOf(ExCustomTheme("runtime-test", "Runtime")),
                activeCustomThemeAssetsDir = File(app.filesDir, "themes/runtime-test/assets").path,
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ex-theme-effects").assertDoesNotExist()
    }

    @Test
    fun nineSlicePlanComputesSourceAndTargetInsets() {
        val plan = nineSlicePlan(30, 30, 100, 60, slice = 10f, density = 1f)
        assertNotNull(plan)
        assertEquals(10, plan!!.srcSlice)
        assertEquals(10, plan.dstSlice)
        assertEquals(0, plan.sx(0, 30))
        assertEquals(10, plan.sx(1, 30))
        assertEquals(20, plan.sx(2, 30))
        assertEquals(0, plan.dx(0, 100))
        assertEquals(10, plan.dx(1, 100))
        assertEquals(90, plan.dx(2, 100))
        // 目标角随密度放大，但不超过短边一半。
        val dense = nineSlicePlan(90, 90, 400, 100, slice = 10f, density = 3f)
        assertEquals(30, dense!!.dstSlice)
        val narrow = nineSlicePlan(40, 40, 12, 60, slice = 10f, density = 3f)
        assertEquals(6, narrow!!.dstSlice)
        // 图像过小或尺寸为零时不切片，回退整图铺满。
        assertNull(nineSlicePlan(8, 8, 100, 100, slice = 10f, density = 1f))
        assertNull(nineSlicePlan(0, 30, 100, 100, slice = 10f, density = 1f))
        assertNull(nineSlicePlan(30, 30, 0, 100, slice = 10f, density = 1f))
    }


    private fun sampleEpisode(lines: List<ExTranscriptLine>): ExEpisode = ExEpisode(
        show = Show(
            id = "show-test",
            slug = "show-test",
            name = "测试节目",
            host = "",
            freq = "",
            cat = "",
            c1 = 0xFF3355AAL,
            c2 = 0xFF112244L,
            mono = "T",
            unread = 0,
        ),
        episode = Episode(
            id = "ep-test",
            showId = "show-test",
            title = "测试单集",
            dateLabel = "2026",
            durationSec = 60,
            audioUrl = null,
        ),
        transcript = lines,
    )

    @Test
    fun layoutArchetypesMapToAndroidSkeletons() {
        val layoutJson = """{
            "schema": 1, "id": "layout-archetypes", "name": "Layout",
            "light": { "bg": "#ffffff", "panel": "#eeeeee", "ink": "#111111", "accent": "#0000ff" },
            "layout": {
              "shell": "top", "home": "editorial", "library": "list", "player": "stage",
              "transcript": "paper", "settings": "tabs",
              "library_modules": ["search", "shows"]
            }
        }"""
        val theme = resolve(layoutJson)
        assertEquals("editorial", themeHomeArchetype(theme))
        assertEquals("list", themeLibraryArchetype(theme))
        assertFalse(themeLibraryGrid(theme, true))
        assertEquals(ExPlayerStyle.Expressive, themePlayerStyle(theme, ExPlayerStyle.Classic))
        assertEquals("paper", themeTranscriptArchetype(theme))
        assertEquals("tabs", themeSettingsArchetype(theme))
        assertEquals(listOf("search", "shows"), themeLibraryModules(theme))
        assertEquals("compact", themeHomeStyle(theme, HomeModule.Resume, emptyMap()))
        // 用户已选的非默认模块样式优先于主题默认样式。
        assertEquals("stack", themeHomeStyle(theme, HomeModule.Resume, mapOf(HomeModule.Resume to "stack")))

        val split = resolve(layoutJson.replace("\"stage\"", "\"split\"").replace("\"paper\"", "\"split\""))
        assertEquals(ExPlayerStyle.Classic, themePlayerStyle(split, ExPlayerStyle.AppleMusic))
        assertEquals("split", themeTranscriptArchetype(split))
        val minimal = resolve(layoutJson.replace("\"stage\"", "\"minimal\"").replace("\"list\"", "\"spotlight\""))
        assertEquals(ExPlayerStyle.Circle, themePlayerStyle(minimal, ExPlayerStyle.AppleMusic))
        assertTrue(themeLibraryGrid(minimal, false))
        assertEquals("ledger", themeHomeArchetype(null))
        assertEquals("flow", themeTranscriptArchetype(null))
        assertEquals("grid", themeLibraryArchetype(null))
        assertEquals("sidebar", themeSettingsArchetype(null))

        val fallback = HomeModule.entries.toList()
        val (editorialOrder, _) = themeHomeLayout(theme, fallback, emptySet())
        assertEquals(
            listOf(
                HomeModule.Hero, HomeModule.Resume, HomeModule.Latest, HomeModule.Shows,
                HomeModule.Queue, HomeModule.Inbox, HomeModule.Replay, HomeModule.Shortcuts,
                HomeModule.Discover,
            ),
            editorialOrder.take(9),
        )
        val terminal = resolve(layoutJson.replace("\"editorial\"", "\"terminal\""))
        val (terminalOrder, _) = themeHomeLayout(terminal, fallback, emptySet())
        assertEquals(HomeModule.Inbox, terminalOrder.first())
        assertEquals(HomeModule.Hero, terminalOrder[5])

        val plain = resolve(
            """{ "schema": 1, "id": "plain", "name": "Plain", "light": { "bg": "#ffffff", "panel": "#eeeeee", "ink": "#111111", "accent": "#0000ff" } }"""
        )
        assertEquals("ledger", themeHomeArchetype(plain))
        assertEquals("sidebar", themeSettingsArchetype(plain))
        assertEquals(ExPlayerStyle.Classic, themePlayerStyle(plain, ExPlayerStyle.Classic))
        assertTrue(themeLibraryGrid(plain, true))
        assertFalse(themeLibraryGrid(plain, false))
        assertEquals(fallback, themeHomeLayout(plain, fallback, emptySet()).first)
    }

    @Test
    fun transcriptPaperAndSplitSkeletonsRender() {
        val paperTheme = """
            {
              "schema": 1, "id": "paper-layout", "name": "Paper Layout",
              "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
              "layout": { "transcript": "paper" }
            }
        """.trimIndent()
        val ep = sampleEpisode(
            listOf(
                ExTranscriptLine(0.0, 2.0, "hello world", "你好世界"),
                ExTranscriptLine(2.0, 4.0, "second line", "第二行"),
            )
        )
        val state = ExUiState(
            view = ExView.Transcript,
            episodes = listOf(ep),
            nowPlayingId = ep.id,
            extras = ExUiExtras(
                activeCustomThemeId = "paper-layout",
                activeCustomThemeJson = paperTheme,
                customThemes = listOf(ExCustomTheme("paper-layout", "Paper Layout")),
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ex-theme-tr-paper").assertExists()
        compose.onNodeWithTag("ex-theme-tr-paper-list").assertExists()
    }

    @Test
    fun transcriptSplitSkeletonRendersInfoAndListPanes() {
        val splitTheme = """
            {
              "schema": 1, "id": "split-layout", "name": "Split Layout",
              "light": { "bg": "#101010", "panel": "#202020", "ink": "#f0f0f0", "accent": "#aa5500" },
              "layout": { "transcript": "split" }
            }
        """.trimIndent()
        val ep = sampleEpisode(listOf(ExTranscriptLine(0.0, 2.0, "hello world", "你好世界")))
        val state = ExUiState(
            view = ExView.Transcript,
            episodes = listOf(ep),
            nowPlayingId = ep.id,
            extras = ExUiExtras(
                activeCustomThemeId = "split-layout",
                activeCustomThemeJson = splitTheme,
                customThemes = listOf(ExCustomTheme("split-layout", "Split Layout")),
            ),
        )
        compose.setContent {
            CompositionLocalProvider(LocalCoverLoader provides NullCoverLoader) {
                ExpressiveApp(state = state, send = {})
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("ex-theme-tr-split").assertExists()
        compose.onNodeWithTag("ex-theme-tr-split-list").assertExists()
    }
}

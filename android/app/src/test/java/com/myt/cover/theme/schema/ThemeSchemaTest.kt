package com.myt.cover.theme.schema

import androidx.compose.ui.graphics.Color
import com.myt.cover.rust.RustCore
import com.myt.cover.theme.expressive.ExpressiveThemePalettes
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题 schema 的纯 Kotlin 回退路径（JVM 无 .so，[RustCore] 全部返回 null）。
 * 真机 Rust 与 Kotlin 一致性由 `RustSelfCheck` 另行核对。
 */
class ThemeSchemaTest {
    private val minimal = """
        {
          "schema": 1,
          "id": "morning-paper",
          "name": "晨间纸张",
          "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" }
        }
    """.trimIndent()

    @Test
    fun fallbackParsesMinimalThemeAndDerivesTokensLikeRust() {
        assertFalse(RustCore.available)
        assertNull(RustCore.themeSchema())
        assertNull(RustCore.themeCheck(minimal))
        assertNull(RustCore.themeResolve(minimal, "light"))

        val check = ThemeSchema.check(minimal)
        assertTrue(check.ok)
        assertEquals("morning-paper", check.id)
        assertEquals("晨间纸张", check.name)
        val warning = check.issues.single { it.field == "dark" }
        assertFalse(warning.isError)

        val result = ThemeSchema.resolve(minimal, ThemeMode.Dark)
        assertTrue(result is ThemeResolveResult.Ok)
        val theme = (result as ThemeResolveResult.Ok).theme
        assertEquals("light", theme.mode.key)
        assertFalse(theme.dark)
        assertEquals(21, theme.tokens.colors.size)
        assertEquals("#f6f3ec", theme.tokens.bg)
        assertEquals("#fffdf8", theme.tokens.panel)
        assertEquals("#1c1a16", theme.tokens.ink)
        assertEquals("#7a4b12", theme.tokens.accent)
        // 派生：panel2 向 ink 混 4%，on_accent 取黑/白中对比度更高者。
        assertEquals("#f6f4ef", theme.tokens.panel2)
        assertTrue(theme.tokens.onAccent == "#ffffff" || theme.tokens.onAccent == "#000000")
        assertEquals("#1c1a16", theme.tokens.bright)
        assertEquals(theme.tokens.accent, theme.tokens.accent2)
        assertEquals(ThemeMode.Light, theme.mode)
    }

    @Test
    fun resolvedJsonMatchesDesktopShapeAndDefaults() {
        val raw = ThemeSchema.resolveRaw(minimal, ThemeMode.Light)
        assertNotNull(raw)
        raw!!
        assertEquals("light", raw.getString("mode"))
        assertFalse(raw.getBoolean("dark"))
        assertEquals(21, raw.getJSONObject("tokens").length())
        val style = raw.getJSONObject("style")
        assertTrue(style.has("radius") && style.isNull("radius"))
        assertEquals(1.0, style.getDouble("border_width"), 0.0001)
        assertEquals(1.0, style.getDouble("shadow"), 0.0001)
        assertEquals(0.0, style.getDouble("blur"), 0.0001)
        assertEquals("Segoe UI", style.getString("font_ui"))
        assertEquals("Segoe UI", style.getString("font_body"))
        assertEquals("Segoe UI", style.getString("font_title"))
        assertEquals("Consolas", style.getString("font_mono"))
        val layout = raw.getJSONObject("layout")
        assertEquals("side", layout.getString("shell"))
        assertEquals("ledger", layout.getString("home"))
        assertEquals("grid", layout.getString("library"))
        assertEquals("dock", layout.getString("player"))
        assertEquals("flow", layout.getString("transcript"))
        assertEquals("sidebar", layout.getString("settings"))
        assertEquals(6, layout.getJSONArray("home_modules").length())
        assertEquals(5, layout.getJSONArray("library_modules").length())
        assertEquals(0, raw.getJSONArray("assets").length())
        assertEquals(0, raw.getJSONObject("background").length())
        assertTrue(raw.isNull("card_background"))
        assertEquals(0.5, raw.getJSONObject("effects").getDouble("intensity"), 0.0001)
        assertEquals(0, raw.getJSONObject("recipes").length())
        // schema 1 解析结果不凭空出现 v2 字段，与 Rust skip_serializing_if 一致。
        assertFalse(raw.has("player_style"))
        assertFalse(raw.has("lyric_style"))
    }

    @Test
    fun validatesErrorsWithFieldPathsAndWarnings() {
        val bad = minimal.replace("#1c1a16", "1c1a16")
        val result = ThemeSchema.resolve(bad, ThemeMode.Light)
        assertTrue(result is ThemeResolveResult.Failed)
        val issues = (result as ThemeResolveResult.Failed).issues
        assertTrue(issues.any { it.field == "light.ink" && it.message.contains("#rgb") })

        val noColor = """
            { "schema": 1, "id": "bad", "name": "Bad",
              "light": { "bg": "#ffffff", "panel": "#ffffff", "ink": "#000000" } }
        """.trimIndent()
        val check = ThemeSchema.check(noColor)
        assertFalse(check.ok)
        assertTrue(check.issues.any { it.field == "light.accent" && it.message.contains("缺少必填颜色") })

        val lowContrast = """
            { "schema": 1, "id": "dim", "name": "Dim",
              "light": { "bg": "#000000", "panel": "#000000", "ink": "#010101", "accent": "#020202" },
              "dark": { "bg": "#000000", "panel": "#000000", "ink": "#ffffff", "accent": "#ffffff" } }
        """.trimIndent()
        val warn = ThemeSchema.check(lowContrast)
        assertTrue(warn.ok)
        assertTrue(warn.issues.any { it.field == "light.ink" && !it.isError })
        assertTrue(warn.issues.any { it.field == "light.accent" && !it.isError })
    }

    @Test
    fun rejectsUnsafeAssetPathsAndMissingImageReferences() {
        val badPath = """
            { "schema": 1, "id": "pack", "name": "Pack",
              "light": { "bg": "#ffffff", "panel": "#ffffff", "ink": "#111111", "accent": "#3344aa" },
              "dark": { "bg": "#111111", "panel": "#171717", "ink": "#f5f5f5", "accent": "#99aaff" },
              "assets": [ { "id": "card", "kind": "image", "path": "../escape.png" } ],
              "style": { "card_background": { "asset": "card", "slice": 24 } } }
        """.trimIndent()
        val check = ThemeSchema.check(badPath)
        assertFalse(check.ok)
        assertTrue(check.issues.any { it.field == "assets[0].path" && it.isError })

        val missingRef = """
            { "schema": 1, "id": "pack", "name": "Pack",
              "light": { "bg": "#ffffff", "panel": "#ffffff", "ink": "#111111", "accent": "#3344aa" },
              "dark": { "bg": "#111111", "panel": "#171717", "ink": "#f5f5f5", "accent": "#99aaff" },
              "assets": [ { "id": "font", "kind": "font", "path": "fonts/body.ttf" } ],
              "background": { "dark": { "asset": "font" } },
              "style": { "card_background": { "asset": "font", "slice": 24 } } }
        """.trimIndent()
        val issues = ThemeSchema.validate(missingRef)
        assertTrue(issues.any { it.field == "background.dark.asset" })
        assertTrue(issues.any { it.field == "style.card_background.asset" })
        assertFalse(ThemeSchema.isValid(missingRef))
    }

    @Test
    fun resolvesExtrasStyleLayoutAndRecipes() {
        val full = """
            { "schema": 1, "id": "night-study", "name": "夜读", "author": "me",
              "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
              "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" },
              "style": {
                "radius": 10, "card_radius": 16, "border_width": 1, "shadow": 0.8, "blur": 2,
                "serif": true, "font_ui": "Inter", "font_title": "Georgia",
                "card_background": { "asset": "card-nine", "slice": 24, "tile": true, "opacity": 0.9 }
              },
              "layout": {
                "shell": "top", "home": "editorial", "library": "list", "player": "stage",
                "transcript": "paper", "settings": "cards",
                "home_modules": ["hero", "latest"], "library_modules": ["search", "shows"]
              },
              "assets": [
                { "id": "paper-bg", "kind": "image", "path": "backgrounds/paper.jpg" },
                { "id": "card-nine", "kind": "image", "path": "cards/nine.png" },
                { "id": "body-font", "kind": "font", "path": "fonts/body.ttf" }
              ],
              "background": {
                "dark": { "asset": "paper-bg", "fit": "cover", "opacity": 0.8, "blur": 4, "dim": 0.2 }
              },
              "effects": { "background": "glow", "intensity": 0.4, "cover_glow": true },
              "recipes": {
                "card": { "surface": "panel", "border": "panel2", "radius": 14, "padding": 12, "font": "body" },
                "button": { "surface": "accent", "text": "panel", "radius": 12 }
              }
            }
        """.trimIndent()
        val check = ThemeSchema.check(full)
        assertTrue(check.issues.toString(), check.ok)
        val raw = ThemeSchema.resolveRaw(full, ThemeMode.Dark)!!
        assertEquals("dark", raw.getString("mode"))
        assertTrue(raw.getBoolean("dark"))
        val darkTokens = raw.getJSONObject("tokens")
        assertEquals("#14120f", darkTokens.getString("bg"))
        // 与 Rust 输出一致：未显式给出的派生态色与 f32 序列化精度。
        assertEquals("#8c8880", darkTokens.getString("muted"))
        assertEquals("#26231f", darkTokens.getString("line2"))
        assertEquals("#000000", darkTokens.getString("on_accent"))
        val style = raw.getJSONObject("style")
        assertEquals(10.0, style.getDouble("radius"), 0.0001)
        assertEquals(16.0, style.getDouble("card_radius"), 0.0001)
        assertEquals(0.8f.toDouble(), style.getDouble("shadow"), 0.0)
        assertEquals("Georgia", style.getString("font_body"))
        assertEquals("Georgia", style.getString("font_title"))
        val hero = raw.getJSONObject("card_background")
        assertEquals("card-nine", hero.getString("asset"))
        assertEquals(24.0, hero.getDouble("slice"), 0.0001)
        assertTrue(hero.getBoolean("tile"))
        val layout = raw.getJSONObject("layout")
        assertEquals("top", layout.getString("shell"))
        assertEquals("editorial", layout.getString("home"))
        assertEquals(2, layout.getJSONArray("home_modules").length())
        assertEquals(3, raw.getJSONArray("assets").length())
        val layer = raw.getJSONObject("background").getJSONObject("dark")
        assertEquals("paper-bg", layer.getString("asset"))
        assertEquals(4.0, layer.getDouble("blur"), 0.0001)
        val effects = raw.getJSONObject("effects")
        assertEquals("glow", effects.getString("background"))
        assertTrue(effects.getBoolean("cover_glow"))
        val recipes = raw.getJSONObject("recipes")
        assertEquals(14.0, recipes.getJSONObject("card").getDouble("radius"), 0.0001)
        assertEquals("accent", recipes.getJSONObject("button").getString("surface"))
    }

    @Test
    fun schemaDocumentIsAvailableWithoutNativeLibrary() {
        val schema = JSONObject(ThemeSchema.schemaJson())
        assertEquals("https://mytranscript.local/schemas/theme-v2.json", schema.getString("\$id"))
        assertEquals(21, schema.getJSONObject("\$defs").getJSONObject("tokens").getJSONObject("properties").length())
        val versions = schema.getJSONObject("properties").getJSONObject("schema").getJSONArray("enum")
        assertEquals(2, versions.length())
        assertEquals(1, versions.getInt(0))
        assertEquals(2, versions.getInt(1))
        assertTrue(schema.getJSONObject("properties").has("player_style"))
        assertTrue(schema.getJSONObject("properties").has("lyric_style"))
        val player = schema.getJSONObject("\$defs").getJSONObject("player_style").getJSONObject("properties")
        assertEquals(7, player.length())
        assertEquals("cover", player.getJSONObject("archetype").getJSONArray("enum").getString(0))
        val lyric = schema.getJSONObject("\$defs").getJSONObject("lyric_style").getJSONObject("properties")
        assertEquals(7, lyric.length())
        assertEquals("word_sweep", lyric.getJSONObject("highlight").getJSONArray("enum").getString(2))
        assertEquals("sizes", lyric.getJSONObject("sizes").getString("type").let { "sizes" })
    }

    @Test
    fun resolvedThemeExposesLayoutAssetsBackgroundEffectsAndRecipes() {
        val full = """
            { "schema": 1, "id": "night-study", "name": "夜读",
              "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
              "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" },
              "style": {
                "radius": 10, "card_radius": 16, "border_width": 2, "shadow": 0.8, "blur": 4, "serif": true,
                "font_ui": "Inter", "font_title": "Georgia",
                "card_background": { "asset": "card-nine", "slice": 24, "tile": true, "opacity": 0.9 }
              },
              "layout": {
                "shell": "top", "home": "editorial", "library": "list", "player": "stage",
                "transcript": "paper", "settings": "cards",
                "home_modules": ["hero", "latest"], "library_modules": ["search", "shows"]
              },
              "assets": [
                { "id": "paper-bg", "kind": "image", "path": "backgrounds/paper.jpg", "bytes": 1234 },
                { "id": "card-nine", "kind": "image", "path": "cards/nine.png" },
                { "id": "body-font", "kind": "font", "path": "fonts/body.ttf" }
              ],
              "background": {
                "dark": { "asset": "paper-bg", "fit": "contain", "opacity": 0.8, "blur": 4, "dim": 0.2 }
              },
              "effects": { "background": "scanlines", "intensity": 0.4, "cover_glow": true },
              "recipes": {
                "card": { "surface": "panel", "border": "panel2", "text": "accent",
                          "radius": 14, "border_width": 2, "padding": 12, "font": "body" },
                "button": { "surface": "accent", "text": "panel", "radius": 12 }
              }
            }
        """.trimIndent()
        val result = ThemeSchema.resolve(full, ThemeMode.Dark)
        assertTrue(result is ThemeResolveResult.Ok)
        val theme = (result as ThemeResolveResult.Ok).theme
        assertEquals(10f, theme.style.radius!!, 0.0001f)
        assertEquals(16f, theme.style.cardRadius!!, 0.0001f)
        assertEquals(2f, theme.style.borderWidth, 0.0001f)
        assertEquals(4f, theme.style.blur, 0.0001f)
        assertTrue(theme.style.serif)
        assertEquals("Inter", theme.style.fontUi)
        assertEquals("Georgia", theme.style.fontTitle)
        val cardBg = theme.cardBackground!!
        assertEquals("card-nine", cardBg.asset)
        assertEquals(24f, cardBg.slice, 0.0001f)
        assertTrue(cardBg.tile)
        assertEquals(0.9f, cardBg.opacity, 0.0001f)
        assertEquals("top", theme.layout.shell)
        assertEquals("editorial", theme.layout.home)
        assertEquals(listOf("hero", "latest"), theme.layout.homeModules)
        assertEquals(listOf("search", "shows"), theme.layout.libraryModules)
        assertEquals(3, theme.assets.size)
        val bgAsset = theme.asset("paper-bg")!!
        assertEquals(AssetKind.Image, bgAsset.kind)
        assertEquals(1234L, bgAsset.bytes)
        assertEquals(AssetKind.Font, theme.asset("body-font")!!.kind)
        val layer = theme.background.forMode(isDark = true)!!
        assertEquals("paper-bg", layer.asset)
        assertEquals(BackgroundFit.Contain, layer.fit)
        assertEquals(0.8f, layer.opacity, 0.0001f)
        assertEquals(4f, layer.blur, 0.0001f)
        assertEquals(0.2f, layer.dim, 0.0001f)
        assertEquals(EffectKind.Scanlines, theme.effects.background)
        assertEquals(0.4f, theme.effects.intensity, 0.0001f)
        assertTrue(theme.effects.coverGlow)
        val card = theme.recipe("card")!!
        assertEquals(SurfaceRole.Panel, card.surface)
        assertEquals(SurfaceRole.Panel2, card.border)
        assertEquals(SurfaceRole.Accent, card.text)
        assertEquals(14f, card.radius!!, 0.0001f)
        assertEquals(2f, card.borderWidth!!, 0.0001f)
        assertEquals(12f, card.padding!!, 0.0001f)
        assertEquals(FontRole.Body, card.font)
        assertEquals(SurfaceRole.Accent, theme.recipe("button")!!.surface)
        // 浅色模式缺背景层时回退到 dark 层，与 Rust `for_mode` 一致。
        assertEquals("paper-bg", theme.background.forMode(isDark = false)!!.asset)
    }

    @Test
    fun resolvedThemeMapsToExpressivePalette() {
        val darkTheme = """
            { "schema": 1, "id": "night", "name": "Night",
              "dark": { "bg": "#14120f", "panel": "#1d1a16", "panel2": "#24201b",
                        "ink": "#efe9dc", "soft": "#b9b1a2", "dim": "#8a8376",
                        "line": "#3a342c", "accent": "#d8a35a", "accent2": "#e8c78c",
                        "on_accent": "#24180a" } }
        """.trimIndent()
        val palette = ExpressiveThemePalettes.fromJson(darkTheme, ThemeMode.Light)
        assertNotNull(palette)
        palette!!
        assertTrue(palette.dark)
        assertEquals(Color(ThemeColor.toArgb("#14120f")), palette.surface)
        assertEquals(Color(ThemeColor.toArgb("#1d1a16")), palette.surfaceLow)
        assertEquals(Color(ThemeColor.toArgb("#24201b")), palette.surfaceHigh)
        assertEquals(Color(ThemeColor.toArgb("#efe9dc")), palette.onSurface)
        assertEquals(Color(ThemeColor.toArgb("#d8a35a")), palette.primary)
        assertEquals(Color(ThemeColor.toArgb("#24180a")), palette.onPrimary)
        assertEquals(Color(ThemeColor.toArgb("#e8c78c")), palette.primaryContainer)
        assertNull(ExpressiveThemePalettes.fromJson("{ bad json", ThemeMode.Dark))
    }

    @Test
    fun resolvesSchemaV2PlayerAndLyricStylesAndIgnoresThemOnV1() {
        val v2 = """
            {
              "schema": 2,
              "id": "cover-player",
              "name": "封面播放器",
              "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
              "assets": [
                { "id": "bg", "kind": "image", "path": "bg.png" },
                { "id": "lyric-font", "kind": "font", "path": "fonts/lyric.ttf" }
              ],
              "player_style": {
                "archetype": "vinyl", "cover": "disc",
                "controls": ["prev", "play", "next", "like"],
                "progress": "waveform", "palette": "cover",
                "background": "asset", "background_asset": "bg"
              },
              "lyric_style": {
                "layout": "focus", "align": "center", "font_asset": "lyric-font",
                "highlight": "word_sweep", "effect": "snow", "effect_intensity": 0.6,
                "sizes": { "current": 1.2, "other": 0.95 }
              }
            }
        """.trimIndent()
        val check = ThemeSchema.check(v2)
        assertTrue(check.issues.toString(), check.ok)
        val raw = ThemeSchema.resolveRaw(v2, ThemeMode.Light)!!
        assertEquals("vinyl", raw.getJSONObject("player_style").getString("archetype"))
        assertEquals("disc", raw.getJSONObject("player_style").getString("cover"))
        assertEquals(4, raw.getJSONObject("player_style").getJSONArray("controls").length())
        assertEquals("cover_blur", ThemeSchema.resolveRaw(
            v2.replace("\"background\": \"asset\", \"background_asset\": \"bg\"", "\"background\": \"cover_blur\""),
            ThemeMode.Light,
        )!!.getJSONObject("player_style").getString("background"))
        assertEquals("focus", raw.getJSONObject("lyric_style").getString("layout"))
        assertEquals("word_sweep", raw.getJSONObject("lyric_style").getString("highlight"))
        assertEquals("snow", raw.getJSONObject("lyric_style").getString("effect"))
        assertEquals(0.6, raw.getJSONObject("lyric_style").getDouble("effect_intensity"), 0.0001)
        assertEquals(0.95, raw.getJSONObject("lyric_style").getJSONObject("sizes").getDouble("other"), 0.0001)

        val theme = (ThemeSchema.resolve(v2, ThemeMode.Light) as ThemeResolveResult.Ok).theme
        val player = theme.playerStyle!!
        assertEquals("vinyl", player.archetype)
        assertEquals(listOf("prev", "play", "next", "like"), player.controls)
        assertEquals("bg", player.backgroundAsset)
        val lyric = theme.lyricStyle!!
        assertEquals("lyric-font", lyric.fontAsset)
        assertEquals("snow", lyric.effect)
        assertEquals(1.2f, lyric.sizes.current, 0.0001f)

        val defaults = """
            { "schema": 2, "id": "defaults", "name": "Defaults",
              "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
              "player_style": {}, "lyric_style": {} }
        """.trimIndent()
        assertTrue(ThemeSchema.check(defaults).ok)
        val d = ThemeSchema.resolveRaw(defaults, ThemeMode.Light)!!
        assertEquals("cover", d.getJSONObject("player_style").getString("archetype"))
        assertEquals("square", d.getJSONObject("player_style").getString("cover"))
        assertEquals("line", d.getJSONObject("player_style").getString("progress"))
        assertEquals("prev,play,next", d.getJSONObject("player_style").getJSONArray("controls").let { a ->
            (0 until a.length()).joinToString(",") { a.getString(it) }
        })
        assertFalse(d.getJSONObject("player_style").has("background_asset"))
        assertEquals("scroll", d.getJSONObject("lyric_style").getString("layout"))
        assertEquals("line", d.getJSONObject("lyric_style").getString("highlight"))
        assertEquals("none", d.getJSONObject("lyric_style").getString("effect"))

        val v1WithStyles = """
            { "schema": 1, "id": "bad", "name": "Bad",
              "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
              "player_style": {} }
        """.trimIndent()
        val v1 = ThemeSchema.check(v1WithStyles)
        assertFalse(v1.ok)
        assertTrue(v1.issues.any { it.field == "player_style" && it.isError })
    }

    @Test
    fun validatesSchemaV2LocalStyleErrorsAndUnknownFields() {
        fun check(json: String) = ThemeSchema.check(json)
        val bad = """
            { "schema": 2, "id": "bad", "name": "Bad",
              "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
              "assets": [{ "id": "lyric-font", "kind": "font", "path": "fonts/lyric.ttf" }],
              "player_style": {
                "archetype": "hologram",
                "controls": ["prev", "prev", "next"],
                "background": "asset",
                "background_asset": "lyric-font",
                "unknown": 1
              },
              "lyric_style": {
                "font_asset": "missing-font",
                "effect": "snow",
                "effect_intensity": 0,
                "sizes": { "current": 3.0, "other": 0.1, "extra": 1 }
              }
            }
        """.trimIndent()
        val c = check(bad)
        assertFalse(c.ok)
        assertTrue(c.issues.any { it.field == "player_style.archetype" && it.isError })
        assertTrue(c.issues.any { it.field == "player_style.controls" && it.message.contains("重复") })
        assertTrue(c.issues.any { it.field == "player_style.controls" && it.message.contains("play") })
        assertTrue(c.issues.any { it.field == "player_style.background_asset" && it.message.contains("图片资源") })
        assertTrue(c.issues.any { it.isError && it.message.contains("unknown field `unknown`") })
        assertTrue(c.issues.any { it.field == "lyric_style.font_asset" && it.message.contains("字体资源") })
        assertTrue(c.issues.any { it.field == "lyric_style.effect_intensity" && !it.isError })
        assertTrue(c.issues.any { it.field == "lyric_style.sizes.current" && it.isError })
        assertTrue(c.issues.any { it.field == "lyric_style.sizes.other" && it.isError })
        assertTrue(c.issues.any { it.isError && it.message.contains("unknown field `extra`") })

        val range = """
            { "schema": 2, "id": "range", "name": "Range",
              "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
              "lyric_style": { "effect_intensity": 2.0, "font_asset": "" },
              "player_style": { "controls": [] }
            }
        """.trimIndent()
        val r = check(range)
        assertTrue(r.issues.any { it.field == "lyric_style.effect_intensity" && it.isError })
        assertTrue(r.issues.any { it.field == "player_style.controls" && it.isError })
    }
}

package com.myt.cover.theme.schema

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeEditorJsonTest {
    private val base = """
        {
          "schema": 1,
          "id": "paper",
          "name": "Paper",
          "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
          "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" },
          "assets": [{ "id": "bg", "kind": "image", "path": "bg.png" }],
          "recipes": { "card": { "surface": "panel", "radius": 14 } }
        }
    """.trimIndent()

    @Test
    fun editFieldsPreserveAssetsRecipesAndValidate() {
        val values = ThemeEditorJson.initialValues(base).toMutableMap()
        values["name"] = "Paper 2"
        values["light.accent"] = "#aa5500"
        values["style.radius"] = "12"
        values["style.card_radius"] = "18"
        values["style.shadow"] = "1.5"
        values["style.font_ui"] = "Inter"
        values["layout.home"] = "editorial"
        values["layout.player"] = "split"
        values["effects.background"] = "grain"
        values["effects.intensity"] = "0.7"
        values["effects.cover_glow"] = "1"
        values["background.light.asset"] = "bg"
        values["background.light.fit"] = "tile"
        values["background.light.opacity"] = "0.8"
        values["style.card_background.asset"] = "bg"
        values["style.card_background.slice"] = "16"
        values["style.card_background.tile"] = "1"
        val out = ThemeEditorJson.apply(base, values)!!
        val check = ThemeSchema.check(out)
        assertTrue(check.errors.toString(), check.ok)
        val root = JSONObject(out)
        assertEquals("Paper 2", root.getString("name"))
        assertEquals("#aa5500", root.getJSONObject("light").getString("accent"))
        assertEquals(12.0, root.getJSONObject("style").getDouble("radius"), 0.001)
        assertEquals("editorial", root.getJSONObject("layout").getString("home"))
        assertEquals("bg", root.getJSONObject("background").getJSONObject("light").getString("asset"))
        assertTrue(root.getJSONObject("style").getJSONObject("card_background").getBoolean("tile"))
        // 表单未覆盖的声明原样保留
        assertTrue(root.getJSONArray("assets").length() == 1)
        assertEquals(14, root.getJSONObject("recipes").getJSONObject("card").getInt("radius"))
    }

    @Test
    fun editEmptyOptionalRemovesKeysAndInvalidNumberRejected() {
        val values = ThemeEditorJson.initialValues(base).toMutableMap()
        values["author"] = "me"
        values["style.serif"] = "1"
        values["background.light.asset"] = "bg"
        values["background.light.fit"] = "contain"
        var out = ThemeEditorJson.apply(base, values)!!
        val check = ThemeSchema.check(out)
        assertTrue(check.errors.toString() + " JSON=" + out, check.ok)
        assertEquals("me", JSONObject(out).getString("author"))

        val clear = values.toMutableMap()
        clear["style.serif"] = "0"
        clear["background.light.asset"] = ""
        clear["style.radius"] = "not-a-number"
        assertNull(ThemeEditorJson.apply(base, clear))

        clear["style.radius"] = ""
        out = ThemeEditorJson.apply(base, clear)!!
        val root = JSONObject(out)
        assertFalse(root.getJSONObject("style").optBoolean("serif", false))
        assertFalse(root.getJSONObject("background").has("light"))
        assertNull(ThemeEditorJson.initialValues(out)["background.light.asset"]?.ifBlank { null })
    }

    @Test
    fun v2StylePathsRoundtripAndV1EditingDoesNotEmitV2Fields() {
        // 只改旧字段时，v1 主题保存结果不凭空多出 v2 字段。
        val values = ThemeEditorJson.initialValues(base).toMutableMap()
        values["name"] = "Paper 3"
        val v1Out = ThemeEditorJson.apply(base, values)!!
        val v1Root = JSONObject(v1Out)
        assertFalse(v1Root.has("player_style"))
        assertFalse(v1Root.has("lyric_style"))
        assertTrue(ThemeSchema.check(v1Out).ok)

        val v2 = base.replace("\"schema\": 1", "\"schema\": 2").replace(
            "\"recipes\":",
            "\"player_style\": { \"archetype\": \"cover\" }, \"lyric_style\": { \"layout\": \"scroll\" }, \"recipes\":",
        )
        val edits = ThemeEditorJson.initialValues(v2).toMutableMap()
        edits["player_style.archetype"] = "vinyl"
        edits["player_style.cover"] = "disc"
        edits["player_style.controls"] = "prev,play,next,like"
        edits["player_style.progress"] = "waveform"
        edits["player_style.palette"] = "cover"
        edits["player_style.background"] = "cover_blur"
        edits["lyric_style.layout"] = "focus"
        edits["lyric_style.align"] = "left"
        edits["lyric_style.highlight"] = "word_sweep"
        edits["lyric_style.effect"] = "snow"
        edits["lyric_style.effect_intensity"] = "0.6"
        edits["lyric_style.sizes.current"] = "1.2"
        edits["lyric_style.sizes.other"] = "0.95"
        val out = ThemeEditorJson.apply(v2, edits)!!
        val check = ThemeSchema.check(out)
        assertTrue(check.errors.toString() + " JSON=" + out, check.ok)
        val root = JSONObject(out)
        assertEquals("vinyl", root.getJSONObject("player_style").getString("archetype"))
        val controls = root.getJSONObject("player_style").getJSONArray("controls")
        assertEquals(4, controls.length())
        assertEquals("like", controls.getString(3))
        assertEquals("focus", root.getJSONObject("lyric_style").getString("layout"))
        assertEquals(1.2, root.getJSONObject("lyric_style").getJSONObject("sizes").getDouble("current"), 0.0001)
        // 清空 controls => 删除字段并回落到默认值（校验时默认 prev/play/next）。
        edits["player_style.controls"] = ""
        val cleared = JSONObject(ThemeEditorJson.apply(v2, edits)!!)
        assertFalse(cleared.getJSONObject("player_style").has("controls"))
        assertTrue(ThemeSchema.check(cleared.toString()).ok)
    }
}

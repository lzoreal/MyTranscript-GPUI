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
}

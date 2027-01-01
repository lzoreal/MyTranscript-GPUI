package com.myt.cover.theme.expressive

import android.app.Application
import com.myt.cover.theme.schema.ThemeSchema
import com.myt.cover.theme.store.StoredTheme
import com.myt.cover.theme.store.ThemeStore
import com.myt.cover.theme.store.ThemeStyleSlot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeShareCardTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Before
    fun fresh() {
        ThemeStore.resetForTests(app)
    }

    @After
    fun cleanup() {
        ThemeStore.resetForTests(app)
    }

    private val paper = """
        {
          "schema": 1,
          "id": "paper-share",
          "name": "晨间纸张",
          "author": "me",
          "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" },
          "dark": { "bg": "#14120f", "panel": "#1d1a16", "ink": "#efe9dc", "accent": "#d8a35a" },
          "layout": { "home": "editorial", "shell": "top" }
        }
    """.trimIndent()

    @Test
    fun rendersVerticalCardForBothModes() {
        val theme = StoredTheme("paper-share", "晨间纸张", "me", paper, false)
        val light = ThemeShareCard.render(app, theme, preferDark = false)
        assertNotNull(light)
        assertEquals(ThemeShareCard.W, light!!.width)
        assertEquals(ThemeShareCard.H, light.height)
        val dark = ThemeShareCard.render(app, theme, preferDark = true)
        assertNotNull(dark)
        assertEquals(ThemeShareCard.W, dark!!.width)
    }

    @Test
    fun activeThemeShareReflectsIndependentPlayerAndLyricStyleSlots() {
        val baseJson = """
            {
              "schema": 1, "id": "share-base", "name": "分享底版",
              "light": { "bg": "#f6f3ec", "panel": "#fffdf8", "ink": "#1c1a16", "accent": "#7a4b12" }
            }
        """.trimIndent()
        val styleJson = """
            {
              "schema": 2, "id": "share-style", "name": "样式包",
              "light": { "bg": "#ffffff", "panel": "#f0f0f0", "ink": "#222222", "accent": "#336699" },
              "player_style": { "archetype": "vinyl", "cover": "circle", "progress": "segmented", "controls": ["shuffle", "like", "play"] },
              "lyric_style": { "layout": "focus", "align": "left", "highlight": "gradient", "effect": "glow" }
            }
        """.trimIndent()
        assertTrue(ThemeStore.importTheme(app, baseJson.toByteArray()).ok)
        val styleImport = ThemeStore.importTheme(app, styleJson.toByteArray())
        assertTrue(styleImport.error ?: "style import failed", styleImport.ok)
        assertTrue(ThemeStore.activate(app, "share-base"))
        val base = ThemeStore.theme("share-base")!!
        val baseResolved = (ThemeSchema.resolve(base.themeJson, com.myt.cover.theme.schema.ThemeMode.Light) as com.myt.cover.theme.schema.ThemeResolveResult.Ok).theme
        val (beforePlayer, beforeLyric) = ThemeShareCard.styleSpecs(app, base, baseResolved)
        assertNull(beforePlayer)
        assertNull(beforeLyric)
        assertNotNull(ThemeShareCard.render(app, base, preferDark = false))
        assertTrue(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Player, "share-style"))
        assertTrue(ThemeStore.setStyleSlot(app, ThemeStyleSlot.Lyric, "share-style"))
        assertEquals("share-style", ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Player)?.id)
        assertEquals("share-style", ThemeStore.effectiveStyleTheme(ThemeStyleSlot.Lyric)?.id)
        val (player, lyric) = ThemeShareCard.styleSpecs(app, base, baseResolved)
        assertEquals("circle", player?.cover)
        assertEquals("segmented", player?.progress)
        assertEquals(listOf("shuffle", "like", "play"), player?.controls)
        assertEquals("focus", lyric?.layout)
        assertEquals("left", lyric?.align)
        assertEquals("gradient", lyric?.highlight)
        assertEquals("glow", lyric?.effect)
        assertNotNull(ThemeShareCard.render(app, base, preferDark = false))
        // 非当前激活主题的分享卡不套用当前库的独立样式槽位。
        val other = StoredTheme("other-share", "其他", "", baseJson, false)
        val (otherPlayer, otherLyric) = ThemeShareCard.styleSpecs(app, other, baseResolved)
        assertNull(otherPlayer)
        assertNull(otherLyric)
    }
}

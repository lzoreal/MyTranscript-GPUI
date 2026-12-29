package com.myt.cover.theme.expressive

import android.app.Application
import com.myt.cover.theme.store.StoredTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ThemeShareCardTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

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
}

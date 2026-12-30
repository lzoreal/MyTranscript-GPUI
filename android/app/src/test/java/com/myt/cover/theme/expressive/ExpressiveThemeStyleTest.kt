package com.myt.cover.theme.expressive

import com.myt.cover.theme.schema.ThemeMode
import com.myt.cover.theme.schema.ThemeResolveResult
import com.myt.cover.theme.schema.ThemeSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExpressiveThemeStyleTest {
    private val v1 = """
        {
          "schema": 1,
          "id": "v1-theme",
          "name": "V1",
          "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
          "layout": { "player": "stage" }
        }
    """.trimIndent()

    private val v2 = """
        {
          "schema": 2,
          "id": "v2-theme",
          "name": "V2",
          "light": { "bg": "#ffffff", "panel": "#f2f2f2", "ink": "#111111", "accent": "#2255cc" },
          "layout": { "player": "split" },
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
            "layout": "focus", "align": "left", "font_asset": "lyric-font",
            "highlight": "word_sweep", "effect": "snow", "effect_intensity": 0.6,
            "sizes": { "current": 1.2, "other": 0.95 }
          }
        }
    """.trimIndent()

    private fun theme(json: String) =
        (ThemeSchema.resolve(json, ThemeMode.Light) as ThemeResolveResult.Ok).theme

    @Test
    fun v1ThemeKeepsExistingPlayerFallbackAndDefaultLyricStyle() {
        val t = theme(v1)
        val visual = resolveExPlayerVisual(t, ExPlayerStyle.AppleMusic)
        assertFalse(visual.hasThemeStyle)
        assertTrue(visual.styleFromTheme)
        assertEquals(ExPlayerStyle.Expressive, visual.style)
        assertEquals(ExCoverShape.Square, visual.cover)
        assertEquals(ExProgressStyle.Line, visual.progress)
        assertEquals(listOf("prev", "play", "next"), visual.controls)
        assertEquals(ExPlayerPaletteMode.Theme, visual.palette)
        assertEquals(ExPlayerBackgroundMode.Theme, visual.background)
        assertNull(visual.backgroundAsset)

        // layout.player = dock 时保留用户偏好。
        val dock = v1.replace("\"stage\"", "\"dock\"")
        val keep = resolveExPlayerVisual(theme(dock), ExPlayerStyle.Immersive)
        assertEquals(ExPlayerStyle.Immersive, keep.style)
        assertFalse(keep.styleFromTheme)

        val lyric = resolveExLyricVisual(t)
        assertFalse(lyric.hasThemeStyle)
        assertNull(lyric.layout)
        assertNull(lyric.align)
        assertNull(lyric.fontAsset)
        assertEquals(ExLyricHighlight.Line, lyric.highlight)
        assertEquals(ExLyricEffect.None, lyric.effect)
        assertEquals(1f, lyric.currentScale, 0.0001f)
        assertEquals(1f, lyric.otherScale, 0.0001f)
        assertFalse(lyric.wordHighlight)
    }

    @Test
    fun v2PlayerAndLyricStylesResolveWithThemeOverUserPriority() {
        val t = theme(v2)
        val visual = resolveExPlayerVisual(t, ExPlayerStyle.AppleMusic)
        assertTrue(visual.hasThemeStyle)
        assertTrue(visual.styleFromTheme)
        assertEquals(ExPlayerStyle.Circle, visual.style) // archetype vinyl 优先于 layout.player=split
        assertEquals(ExCoverShape.Disc, visual.cover)
        assertEquals(ExProgressStyle.Waveform, visual.progress)
        assertEquals(listOf("prev", "play", "next", "like"), visual.controls)
        assertEquals(ExPlayerPaletteMode.Cover, visual.palette)
        assertEquals(ExPlayerBackgroundMode.Asset, visual.background)
        assertEquals("bg", visual.backgroundAsset)

        val lyric = resolveExLyricVisual(t)
        assertTrue(lyric.hasThemeStyle)
        assertEquals(ExLyricLayout.Focus, lyric.layout)
        assertEquals(ExLyricAlign.Start, lyric.align)
        assertEquals("lyric-font", lyric.fontAsset)
        assertEquals(ExLyricHighlight.WordSweep, lyric.highlight)
        assertTrue(lyric.wordHighlight)
        assertFalse(lyric.gradient)
        assertEquals(ExLyricEffect.Snow, lyric.effect)
        assertEquals(0.6f, lyric.effectIntensity, 0.0001f)
        assertEquals(1.2f, lyric.currentScale, 0.0001f)
        assertEquals(0.95f, lyric.otherScale, 0.0001f)
    }

    @Test
    fun a11yOverridesNewStyleColorsAndDecorativeEffects() {
        val t = theme(v2)
        for (highContrast in listOf(false, true)) {
            for (eink in listOf(false, true)) {
                if (!highContrast && !eink) continue
                val player = resolveExPlayerVisual(t, ExPlayerStyle.AppleMusic, highContrast, eink)
                assertEquals(ExPlayerPaletteMode.Theme, player.palette)
                assertEquals(ExPlayerStyle.Circle, player.style) // 版式保留
                if (eink) assertEquals(ExPlayerBackgroundMode.Theme, player.background)

                val lyric = resolveExLyricVisual(t, highContrast, eink)
                assertEquals(ExLyricEffect.None, lyric.effect)
                assertEquals(0f, lyric.effectIntensity, 0.0001f)
                // 非装饰属性（对齐/字号/字体/高亮词）保留。
                assertEquals("lyric-font", lyric.fontAsset)
                assertEquals(1.2f, lyric.currentScale, 0.0001f)
            }
        }
    }

    @Test
    fun invalidOrMissingV2ValuesFallBackToSafeDefaults() {
        // 运行时数据可能来自旧端或外部编辑，解析层对未知枚举/无效引用保持宽容。
        val base = theme(v2)
        val fallbackPlayer = base.copy(
            playerStyle = com.myt.cover.theme.schema.PlayerStyleSpec(
                archetype = "hologram",
                controls = listOf("prev", "bogus", "prev"),
                progress = "bars",
            ),
        )
        val p = resolveExPlayerVisual(fallbackPlayer, ExPlayerStyle.Immersive)
        assertEquals(ExPlayerStyle.AppleMusic, p.style)
        assertEquals(listOf("prev", "play", "next"), p.controls)
        assertEquals(ExProgressStyle.Line, p.progress)

        val fallbackLyric = base.copy(
            lyricStyle = com.myt.cover.theme.schema.LyricStyleSpec(
                layout = "bogus",
                fontAsset = "bg", // 图片资源不能当歌词字体
                highlight = "gradient",
                effect = "sparkle",
                effectIntensity = 9f,
                sizes = com.myt.cover.theme.schema.LyricSizes(current = 0.1f, other = 99f),
            ),
        )
        val l = resolveExLyricVisual(fallbackLyric)
        assertEquals(ExLyricLayout.Scroll, l.layout)
        assertNull(l.fontAsset)
        assertEquals(ExLyricHighlight.Gradient, l.highlight)
        assertTrue(l.gradient)
        // 高对比/ E-Ink 下渐变退化为整行点亮。
        assertEquals(ExLyricHighlight.Line, resolveExLyricVisual(fallbackLyric, highContrast = true).highlight)
        assertEquals(ExLyricEffect.None, l.effect)
        assertEquals(1f, l.effectIntensity, 0.0001f)
        assertEquals(0.5f, l.currentScale, 0.0001f)
        assertEquals(2.5f, l.otherScale, 0.0001f)
    }

    @Test
    fun independentStyleSlotsOverlayOnlyLocalStyleAndProviderAssets() {
        val base = theme(v1)
        val provider = theme(v2)

        val playerTheme = overlayExPlayerTheme(base, provider)!!
        // 颜色与页面骨架仍来自基础主题，只替换 player_style 与来源主题资源。
        assertEquals(base.tokens, playerTheme.tokens)
        assertEquals(base.layout, playerTheme.layout)
        assertEquals(provider.assets, playerTheme.assets)
        val playerVisual = resolveExPlayerVisual(playerTheme, ExPlayerStyle.AppleMusic)
        assertTrue(playerVisual.hasThemeStyle)
        assertEquals(ExPlayerStyle.Circle, playerVisual.style)
        assertEquals("bg", playerVisual.backgroundAsset)

        val lyricTheme = overlayExLyricTheme(base, provider)!!
        assertEquals(base.tokens, lyricTheme.tokens)
        assertEquals(provider.assets, lyricTheme.assets)
        assertEquals(ExLyricLayout.Focus, resolveExLyricVisual(lyricTheme).layout)

        // 来源主题未声明该槽位时保持基础主题不变。
        assertEquals(base, overlayExPlayerTheme(base, theme(v1)))
        assertEquals(base, overlayExLyricTheme(base, theme(v1)))
        // 没有基础主题时直接用来源主题作为局部解析源。
        assertEquals(provider, overlayExPlayerTheme(null, provider))
        assertEquals(provider, overlayExLyricTheme(null, provider))
    }

    @Test
    fun lyricSizesScaleReaderMetricsOnlyWhenThemeDeclaresStyle() {
        val base = exReaderMetrics(17f, 1.5f)
        val v1Visual = resolveExLyricVisual(theme(v1))
        assertEquals(base, exLyricMetrics(base, v1Visual))

        val visual = resolveExLyricVisual(theme(v2))
        val scaled = exLyricMetrics(base, visual)
        assertEquals(base.currentEnSp * 1.2f, scaled.currentEnSp, 0.001f)
        assertEquals(base.normalEnSp * 0.95f, scaled.normalEnSp, 0.001f)
        assertEquals(base.focusEnSp * 1.2f, scaled.focusEnSp, 0.001f)
        assertEquals(base.zhCurrentEnSp * 1.2f, scaled.zhCurrentEnSp, 0.001f)
        assertEquals(base.zhNormalEnSp * 0.95f, scaled.zhNormalEnSp, 0.001f)
        assertEquals(base.currentZhLineSp * 1.2f, scaled.currentZhLineSp, 0.001f)
    }
}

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
    fun lyricTuningOverlaysStyleFieldsAndKeepsUnspecifiedOnes() {
        val base = builtinExLyricVisual(ExLyricStyle.Immersive)
        val tuned = applyExLyricTuning(
            base,
            ExLyricTuning(
                layout = ExLyricLayout.Split,
                align = ExLyricAlign.Start,
                currentScale = 1.8f,
                lineGapScale = 1.4f,
            ),
        )
        assertTrue(tuned.hasThemeStyle)
        assertEquals(ExLyricLayout.Split, tuned.layout)
        assertEquals(ExLyricAlign.Start, tuned.align)
        assertEquals(1.8f, tuned.currentScale, 0.0001f)
        assertEquals(1.4f, tuned.lineGapScale, 0.0001f)
        // 未调项继续跟随原样式包
        assertEquals(base.highlight, tuned.highlight)
        assertEquals(base.effect, tuned.effect)
        assertEquals(base.effectIntensity, tuned.effectIntensity, 0.0001f)
        assertEquals(base.otherScale, tuned.otherScale, 0.0001f)

        // 超出范围的字号 / 行距 / 特效强度收回到安全区间
        val clamped = applyExLyricTuning(
            base,
            ExLyricTuning(
                currentScale = 99f,
                otherScale = 0f,
                lineGapScale = 99f,
                effectIntensity = 5f,
            ),
        )
        assertEquals(ExLyricTuning.CURRENT_MAX, clamped.currentScale, 0.0001f)
        assertEquals(ExLyricTuning.OTHER_MIN, clamped.otherScale, 0.0001f)
        assertEquals(ExLyricTuning.GAP_MAX, clamped.lineGapScale, 0.0001f)
        assertEquals(1f, clamped.effectIntensity, 0.0001f)
    }

    @Test
    fun lyricTuningRespectsA11yOverridesForDecorativeEffects() {
        val tuned = resolveExLyricVisual(
            theme(v2),
            highContrast = true,
            eink = false,
            tuning = ExLyricTuning(
                layout = ExLyricLayout.Split,
                align = ExLyricAlign.Center,
                highlight = ExLyricHighlight.Gradient,
                effect = ExLyricEffect.Snow,
                effectIntensity = 0.9f,
                lineGapScale = 1.25f,
            ),
        )
        // 版式 / 对齐 / 行距等非装饰属性保留；装饰特效在高对比下仍被关闭
        assertEquals(ExLyricLayout.Split, tuned.layout)
        assertEquals(ExLyricAlign.Center, tuned.align)
        assertEquals(1.25f, tuned.lineGapScale, 0.0001f)
        assertEquals(ExLyricEffect.None, tuned.effect)
        assertEquals(0f, tuned.effectIntensity, 0.0001f)
        assertEquals(ExLyricHighlight.Line, tuned.highlight)
    }

    @Test
    fun lyricLineGapSpecIsParsedAndClamped() {
        val spec = com.myt.cover.theme.schema.LyricStyleSpec(layout = "scroll", lineGap = 1.35f)
        val visual = exLyricVisualFromSpec(spec, theme(v2))
        assertEquals(1.35f, visual.lineGapScale, 0.0001f)
        val clamped = exLyricVisualFromSpec(spec.copy(lineGap = 9f), theme(v2))
        assertEquals(ExLyricTuning.GAP_MAX, clamped.lineGapScale, 0.0001f)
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
    fun builtInLyricStylesCoverFivePlayerStylesAndAutoFollowsPlayer() {
        // 未显式选择时，Auto 与五个播放页样式一一对应，且都能驱动字号缩放与高亮。
        val expected: Map<ExPlayerStyle, ExLyricStyle> = mapOf(
            ExPlayerStyle.AppleMusic to ExLyricStyle.Apple,
            ExPlayerStyle.Expressive to ExLyricStyle.Expressive,
            ExPlayerStyle.Classic to ExLyricStyle.Classic,
            ExPlayerStyle.Circle to ExLyricStyle.Circle,
            ExPlayerStyle.Immersive to ExLyricStyle.Immersive,
        )
        expected.forEach { (player, lyric) ->
            val auto = resolveExLyricVisual(null, userStyle = ExLyricStyle.Auto, playerStyle = player)
            val direct = resolveExLyricVisual(null, userStyle = lyric, playerStyle = ExPlayerStyle.AppleMusic)
            assertTrue(auto.hasThemeStyle)
            assertEquals(direct.layout, auto.layout)
            assertEquals(direct.align, auto.align)
            assertEquals(direct.highlight, auto.highlight)
            assertEquals(direct.effect, auto.effect)
            assertEquals(direct.currentScale, auto.currentScale, 0.0001f)
        }
        val apple = resolveExLyricVisual(null, userStyle = ExLyricStyle.Apple)
        assertEquals(ExLyricAlign.Center, apple.align)
        assertEquals(ExLyricHighlight.Line, apple.highlight)
        assertEquals(ExLyricEffect.None, apple.effect)

        val expressive = resolveExLyricVisual(null, userStyle = ExLyricStyle.Expressive)
        assertEquals(ExLyricAlign.Start, expressive.align)
        assertEquals(ExLyricHighlight.WordSweep, expressive.highlight)
        assertTrue(expressive.wordHighlight)

        val classic = resolveExLyricVisual(null, userStyle = ExLyricStyle.Classic)
        assertEquals(ExLyricAlign.Start, classic.align)
        assertEquals(ExLyricLayout.Paper, classic.layout)
        assertEquals(ExLyricHighlight.Line, classic.highlight)

        val circle = resolveExLyricVisual(null, userStyle = ExLyricStyle.Circle)
        assertEquals(ExLyricAlign.Center, circle.align)
        assertEquals(ExLyricHighlight.Gradient, circle.highlight)
        assertTrue(circle.gradient)

        val immersive = resolveExLyricVisual(null, userStyle = ExLyricStyle.Immersive)
        assertEquals(ExLyricEffect.Glow, immersive.effect)
        assertTrue(immersive.effectIntensity > 0.3f)
        assertTrue(immersive.currentScale > apple.currentScale)
        assertTrue(immersive.otherScale < apple.otherScale)

        // 高对比 / E-Ink 仍会压掉内置样式里的渐变与光晕。
        val circleA11y = resolveExLyricVisual(null, highContrast = true, userStyle = ExLyricStyle.Circle)
        assertEquals(ExLyricHighlight.Line, circleA11y.highlight)
        val immersiveA11y = resolveExLyricVisual(null, eink = true, userStyle = ExLyricStyle.Immersive)
        assertEquals(ExLyricEffect.None, immersiveA11y.effect)
        assertEquals(0f, immersiveA11y.effectIntensity, 0.0001f)

        // 显式选择的歌词预设覆盖主题声明；Auto 时主题声明优先。
        val explicit = resolveExLyricVisual(theme(v2), userStyle = ExLyricStyle.Immersive, playerStyle = ExPlayerStyle.AppleMusic)
        assertEquals(ExLyricAlign.Center, explicit.align)
        assertNull(explicit.fontAsset)
        val autoWithTheme = resolveExLyricVisual(theme(v2), userStyle = ExLyricStyle.Auto, playerStyle = ExPlayerStyle.AppleMusic)
        assertEquals(ExLyricLayout.Focus, autoWithTheme.layout)
        assertEquals("lyric-font", autoWithTheme.fontAsset)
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

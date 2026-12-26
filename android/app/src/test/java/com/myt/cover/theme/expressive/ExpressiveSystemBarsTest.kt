package com.myt.cover.theme.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 系统栏图标明暗策略：全局随主题；Apple 播放/字幕深底页在亮色主题下仍须浅色图标。 */
class ExpressiveSystemBarsTest {
    @Test
    fun dark_theme_always_uses_light_system_bar_icons() {
        for (style in ExPlayerStyle.entries) {
            for (view in ExView.entries) {
                assertTrue("$style/$view", exUseLightSystemBarIcons(dark = true, style = style, view = view))
            }
        }
    }

    @Test
    fun light_theme_uses_dark_icons_except_apple_player_and_transcript() {
        for (style in ExPlayerStyle.entries) {
            for (view in ExView.entries) {
                val expected = style == ExPlayerStyle.AppleMusic &&
                    (view == ExView.Player || view == ExView.Transcript)
                assertEquals("$style/$view", expected, exUseLightSystemBarIcons(dark = false, style = style, view = view))
            }
        }
        // 其他播放样式在亮色主题保持深色图标；非沉浸页保持深色图标。
        assertFalse(exUseLightSystemBarIcons(false, ExPlayerStyle.Expressive, ExView.Player))
        assertFalse(exUseLightSystemBarIcons(false, ExPlayerStyle.AppleMusic, ExView.Home))
        assertFalse(exUseLightSystemBarIcons(false, ExPlayerStyle.AppleMusic, ExView.Settings))
    }
}
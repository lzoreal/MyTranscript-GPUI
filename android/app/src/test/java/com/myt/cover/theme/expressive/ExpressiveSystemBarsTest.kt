package com.myt.cover.theme.expressive

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 系统栏图标明暗策略：全局随主题（亮色用深色图标、暗色用浅色图标），Apple 播放/字幕页也随主题明暗，不再单独锁深底。 */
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
    fun light_theme_uses_dark_icons_for_every_style_including_apple_player_and_transcript() {
        for (style in ExPlayerStyle.entries) {
            for (view in ExView.entries) {
                assertFalse("$style/$view", exUseLightSystemBarIcons(dark = false, style = style, view = view))
            }
        }
        assertFalse(exUseLightSystemBarIcons(false, ExPlayerStyle.Expressive, ExView.Player))
        assertFalse(exUseLightSystemBarIcons(false, ExPlayerStyle.AppleMusic, ExView.Home))
        assertFalse(exUseLightSystemBarIcons(false, ExPlayerStyle.AppleMusic, ExView.Settings))
    }
}
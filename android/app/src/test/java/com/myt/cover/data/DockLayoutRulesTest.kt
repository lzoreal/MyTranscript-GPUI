package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 底栏布局纯规则：解析 / 归一化 / 编码、可用性过滤、显隐（播客固定）、移动与脏数据兜底。 */
class DockLayoutRulesTest {
    private val allAvailable = DockLayoutRules.available(discoverOn = true, musicOn = true)
    private val homeRadioAvailable = DockLayoutRules.available(discoverOn = false, musicOn = false)

    @Test
    fun default_order_is_home_radio_discover_music() {
        assertEquals(listOf(DockItem.Home, DockItem.Radio, DockItem.Discover, DockItem.Music), DockLayoutRules.DEFAULT_ORDER)
        assertEquals(DockLayoutRules.DEFAULT_ORDER, DockLayoutRules.parseOrder(""))
        assertEquals(DockLayoutRules.DEFAULT_ORDER, DockLayoutRules.parseOrder(null))
        assertTrue(DockLayoutRules.DEFAULT_HIDDEN.isEmpty())
        assertTrue(DockLayoutRules.DEFAULT_SEARCH_VISIBLE)
    }

    @Test
    fun parse_order_drops_unknown_duplicates_and_appends_missing_tabs() {
        assertEquals(
            listOf(DockItem.Music, DockItem.Radio, DockItem.Home, DockItem.Discover),
            DockLayoutRules.parseOrder("Music, Radio, Unknown, Music"),
        )
        assertEquals(
            listOf(DockItem.Discover, DockItem.Home, DockItem.Radio, DockItem.Music),
            DockLayoutRules.parseOrder("Discover"),
        )
        assertEquals("Music,Radio,Home,Discover", DockLayoutRules.encodeOrder(listOf(DockItem.Music, DockItem.Radio)))
    }

    @Test
    fun hidden_prefs_drop_fixed_home_and_unknown_keys() {
        assertEquals(
            setOf(DockItem.Radio, DockItem.Music),
            DockLayoutRules.parseHidden(setOf("Home", "Radio", "Nope", "Music")),
        )
        assertEquals(setOf("Radio"), DockLayoutRules.encodeHidden(setOf(DockItem.Home, DockItem.Radio)))
    }

    @Test
    fun visible_order_respects_user_order_hidden_and_availability() {
        val order = listOf(DockItem.Music, DockItem.Discover, DockItem.Home, DockItem.Radio)
        val hidden = setOf(DockItem.Discover, DockItem.Radio)
        assertEquals(
            listOf(DockItem.Music, DockItem.Home),
            DockLayoutRules.visibleOrder(order, hidden, allAvailable),
        )
        // 音乐不可用（无音源插件）时自动从底栏消失，但用户顺序与隐藏集合不变。
        assertEquals(
            listOf(DockItem.Home),
            DockLayoutRules.visibleOrder(order, hidden, homeRadioAvailable),
        )
        // 发现模块关闭时自动消失。
        assertEquals(
            listOf(DockItem.Music, DockItem.Home, DockItem.Radio),
            DockLayoutRules.visibleOrder(order, setOf(DockItem.Discover), homeRadioAvailable + DockItem.Music),
        )
    }

    @Test
    fun fixed_home_is_never_hidden_even_with_dirty_state() {
        val hidden = setOf(DockItem.Home, DockItem.Radio)
        assertEquals(
            listOf(DockItem.Home, DockItem.Discover, DockItem.Music),
            DockLayoutRules.visibleOrder(DockLayoutRules.DEFAULT_ORDER, hidden, allAvailable),
        )
        // 脏状态里含 Home 时，切换 Home 不会改动隐藏集合。
        assertEquals(hidden, DockLayoutRules.toggleHidden(hidden, allAvailable, DockItem.Home))
        assertFalse(DockLayoutRules.canToggle(DockItem.Home, allAvailable))
    }

    @Test
    fun toggle_hidden_only_affects_available_non_fixed_tabs() {
        // 可用且当前显示 → 隐藏。
        assertEquals(setOf(DockItem.Radio), DockLayoutRules.toggleHidden(emptySet(), allAvailable, DockItem.Radio))
        // 已隐藏 → 重新显示。
        assertEquals(emptySet<DockItem>(), DockLayoutRules.toggleHidden(setOf(DockItem.Radio), allAvailable, DockItem.Radio))
        // 不可用页签即使点了也不落隐藏。
        assertEquals(emptySet<DockItem>(), DockLayoutRules.toggleHidden(emptySet(), homeRadioAvailable, DockItem.Music))
        assertFalse(DockLayoutRules.canToggle(DockItem.Discover, homeRadioAvailable))
    }

    @Test
    fun move_reorders_clamped_and_keeps_full_order() {
        assertEquals(
            listOf(DockItem.Radio, DockItem.Home, DockItem.Discover, DockItem.Music),
            DockLayoutRules.move(DockLayoutRules.DEFAULT_ORDER, DockItem.Radio, -1),
        )
        assertEquals(
            listOf(DockItem.Home, DockItem.Discover, DockItem.Music, DockItem.Radio),
            DockLayoutRules.move(DockLayoutRules.DEFAULT_ORDER, DockItem.Radio, 5),
        )
        assertEquals(
            DockLayoutRules.DEFAULT_ORDER,
            DockLayoutRules.move(DockLayoutRules.DEFAULT_ORDER, DockItem.Home, -3),
        )
        // 传入缺少页签的历史顺序时先归一化，不丢页签。
        assertEquals(
            listOf(DockItem.Music, DockItem.Discover, DockItem.Home, DockItem.Radio),
            DockLayoutRules.move(listOf(DockItem.Discover, DockItem.Music, DockItem.Home), DockItem.Music, -1),
        )
    }
}

package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页模块布局纯规则：默认顺序、旧/未知数据修复、持久化编码、上下移与隐藏过滤。 */
class HomeLayoutRulesTest {
    @Test
    fun default_order_matches_enum_declaration_order() {
        assertEquals(HomeModule.entries.toList(), HomeLayoutRules.DEFAULT_ORDER)
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, HomeLayoutRules.parseOrder(""))
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, HomeLayoutRules.parseOrder(null))
        assertEquals(HomeLayoutRules.DEFAULT_ORDER, HomeLayoutRules.normalizeOrder(emptyList()))
    }

    @Test
    fun parse_order_keeps_custom_relative_order_and_appends_new_modules_at_tail() {
        // 老版本只存了部分模块 / 混入已删除键 / 重复键：保留合法项顺序，缺失模块按默认顺序补末尾。
        val parsed = HomeLayoutRules.parseOrder("Latest,bogus,Hero,Latest,Resume")
        assertEquals(
            listOf(
                HomeModule.Latest,
                HomeModule.Hero,
                HomeModule.Resume,
                HomeModule.Queue,
                HomeModule.Inbox,
                HomeModule.Shows,
                HomeModule.Replay,
                HomeModule.Shortcuts,
                HomeModule.Discover,
                HomeModule.Calendar,
                HomeModule.Stats,
                HomeModule.Vocab,
            ),
            parsed,
        )
        // 编码一次后再解析完全等价（跨版本升级不丢用户排序）。
        assertEquals(parsed, HomeLayoutRules.parseOrder(HomeLayoutRules.encodeOrder(parsed)))
    }

    @Test
    fun hidden_roundtrip_drops_unknown_keys() {
        val raw = setOf("Hero", "OldModule", "Shortcuts")
        val hidden = HomeLayoutRules.parseHidden(raw)
        assertEquals(setOf(HomeModule.Hero, HomeModule.Shortcuts), hidden)
        assertEquals(setOf("Hero", "Shortcuts"), HomeLayoutRules.encodeHidden(hidden))
        assertTrue(HomeLayoutRules.parseHidden(null).isEmpty())
    }

    @Test
    fun move_swaps_neighbors_and_stops_at_edges() {
        val order = HomeLayoutRules.DEFAULT_ORDER
        val movedDown = HomeLayoutRules.move(order, HomeModule.Hero, 1)
        assertEquals(listOf(HomeModule.Resume, HomeModule.Hero), movedDown.take(2))
        assertEquals(order.size, movedDown.size)
        // 首项上移 / 末项下移越界原样返回。
        assertEquals(order, HomeLayoutRules.move(order, HomeModule.Hero, -1))
        assertEquals(order, HomeLayoutRules.move(order, HomeModule.Vocab, 1))
        // 跨位移动：Hero 下移两位到 Queue 后面。
        assertEquals(
            listOf(HomeModule.Resume, HomeModule.Queue, HomeModule.Hero),
            HomeLayoutRules.move(order, HomeModule.Hero, 2).take(3),
        )
    }

    @Test
    fun visible_layout_filters_hidden_in_custom_order() {
        val custom = listOf(HomeModule.Latest, HomeModule.Resume) + HomeLayoutRules.DEFAULT_ORDER
        val visible = HomeLayoutRules.visibleLayout(custom, setOf(HomeModule.Resume, HomeModule.Shows))
        assertEquals(HomeModule.Latest, visible.first())
        assertTrue(HomeModule.Resume !in visible)
        assertTrue(HomeModule.Shows !in visible)
        assertEquals(HomeModule.entries.size - 2, visible.size)
        // 剩余项顺序不被过滤打乱。
        val expected = HomeLayoutRules.normalizeOrder(custom).filterNot { it in setOf(HomeModule.Resume, HomeModule.Shows) }
        assertEquals(expected, visible)
    }

    @Test
    fun new_modules_are_default_off_and_migrate_into_old_hidden_sets() {
        assertEquals(
            setOf(HomeModule.Calendar, HomeModule.Stats, HomeModule.Vocab),
            HomeLayoutRules.DEFAULT_HIDDEN,
        )
        // 首次安装 / 老版本没写过隐藏集合：三个新模块默认隐藏。
        assertEquals(
            HomeLayoutRules.DEFAULT_HIDDEN,
            HomeLayoutRules.migrateHidden(emptySet(), 0),
        )
        // 老版本自定义过隐藏集合：保留老选择，同时并入新模块，避免升级后自动冒出来。
        val oldHidden = setOf(HomeModule.Hero, HomeModule.Discover)
        assertEquals(
            oldHidden + HomeLayoutRules.DEFAULT_HIDDEN,
            HomeLayoutRules.migrateHidden(oldHidden, 0),
        )
        // 迁移版本已是最新：用户升级后主动开启的新模块不再被重新隐藏。
        assertEquals(
            oldHidden,
            HomeLayoutRules.migrateHidden(oldHidden, HomeLayoutRules.HIDDEN_DEFAULTS_VERSION),
        )
    }
}
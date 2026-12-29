package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 首页模块布局纯规则：默认顺序、旧/未知数据修复、持久化编码、移动、样式变体、隐藏过滤与默认关闭迁移。 */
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
                HomeModule.Heatmap,
                HomeModule.Milestone,
                HomeModule.Categories,
                HomeModule.Achievements,
                HomeModule.YearMonths,
                HomeModule.RandomPick,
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
        assertEquals(order, HomeLayoutRules.move(order, HomeModule.RandomPick, 1))
        // 跨位移动：Hero 下移两位到 Queue 后面。
        assertEquals(
            listOf(HomeModule.Resume, HomeModule.Queue, HomeModule.Hero),
            HomeLayoutRules.move(order, HomeModule.Hero, 2).take(3),
        )
    }

    @Test
    fun move_visible_skips_hidden_rows_and_keeps_hidden_relative_order() {
        val order = HomeLayoutRules.DEFAULT_ORDER
        // 默认隐藏 Calendar / Stats / Vocab 等；可见第二行 Queue 上移一位应与 Resume 交换。
        val hidden = HomeLayoutRules.DEFAULT_HIDDEN
        val moved = HomeLayoutRules.moveVisible(order, hidden, HomeModule.Queue, -1)
        assertEquals(listOf(HomeModule.Hero, HomeModule.Queue, HomeModule.Resume), moved.take(3))
        assertEquals(order.toSet(), moved.toSet())
        // 隐藏项自身顺序不应被可见拖动打乱：Calendar 仍在 Stats 前。
        assertTrue(moved.indexOf(HomeModule.Calendar) < moved.indexOf(HomeModule.Stats))
        // 可见首行再上移 / 末行下移保持原样。
        assertEquals(order, HomeLayoutRules.moveVisible(order, hidden, HomeModule.Hero, -1))
        assertEquals(order, HomeLayoutRules.moveVisible(order, hidden, HomeModule.RandomPick, 1))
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
    fun styles_parse_validate_roundtrip_and_default_to_first_variant() {
        assertEquals("cards", HomeModule.Resume.defaultStyle)
        assertEquals(listOf("cards", "stack", "compact"), HomeModule.Resume.allVariants.map { it.key })
        assertEquals("default", HomeModule.Hero.defaultStyle)

        val raw = "Resume=stack,Queue=cards,Stats=nope,Hero=default,Bogus=x,Resume=compact"
        val parsed = HomeLayoutRules.parseStyles(raw)
        // 同模块后者覆盖前者；无效变体与默认样式不落盘。
        assertEquals(mapOf(HomeModule.Resume to "compact", HomeModule.Queue to "cards"), parsed)
        assertEquals("Resume=compact,Queue=cards", HomeLayoutRules.encodeStyles(parsed))
        assertEquals(parsed, HomeLayoutRules.parseStyles(HomeLayoutRules.encodeStyles(parsed)))
        assertTrue(HomeLayoutRules.parseStyles("").isEmpty())
        assertTrue(HomeLayoutRules.parseStyles(null).isEmpty())

        val styled = HomeLayoutRules.setStyle(emptyMap(), HomeModule.Stats, "ring")
        assertEquals("ring", HomeLayoutRules.styleOf(styled, HomeModule.Stats))
        assertEquals("cards", HomeLayoutRules.styleOf(styled, HomeModule.Resume))
        // 设回默认样式会从 map 中移除，避免无意义落盘。
        val reset = HomeLayoutRules.setStyle(styled, HomeModule.Stats, "metrics")
        assertTrue(reset.isEmpty())
        // 非法 key 走默认样式。
        assertEquals("metrics", HomeLayoutRules.styleOf(HomeLayoutRules.setStyle(styled, HomeModule.Stats, "bogus"), HomeModule.Stats))
    }

    @Test
    fun new_modules_are_default_off_and_migrate_into_old_hidden_sets() {
        assertEquals(
            setOf(
                HomeModule.Calendar,
                HomeModule.Stats,
                HomeModule.Vocab,
                HomeModule.Heatmap,
                HomeModule.Milestone,
                HomeModule.Categories,
                HomeModule.Achievements,
                HomeModule.YearMonths,
                HomeModule.RandomPick,
            ),
            HomeLayoutRules.DEFAULT_HIDDEN,
        )
        // 本轮新增的六个数据/回顾组件默认关闭，由用户从画廊主动添加。
        assertTrue(HomeModule.RandomPick in HomeLayoutRules.DEFAULT_HIDDEN)
        // 首次安装 / 老版本没写过隐藏集合：默认关闭的新模块全部隐藏。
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
        // 版本 1（只有三张新模块）升级到版本 2 时，再并入本轮新增默认关闭组件。
        assertEquals(
            oldHidden + HomeLayoutRules.DEFAULT_HIDDEN,
            HomeLayoutRules.migrateHidden(oldHidden, 1),
        )
    }
}


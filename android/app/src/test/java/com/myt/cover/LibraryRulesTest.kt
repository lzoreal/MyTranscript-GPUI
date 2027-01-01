package com.myt.cover

import com.myt.cover.data.LibraryRules
import com.myt.cover.model.Show
import java.text.Collator
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRulesTest {
    private fun show(
        id: String,
        name: String,
        host: String = "",
        cat: String = "科技",
        unread: Int = 0,
    ) = Show(
        id = id,
        slug = null,
        name = name,
        host = host,
        freq = "每周一",
        cat = cat,
        c1 = 0xFF1E3E59,
        c2 = 0xFF0B1F2E,
        mono = "XX",
        unread = unread,
    )

    @Test
    fun defaultsAndNormalizationMatchPrototype() {
        assertEquals("wall", LibraryRules.normalizeView(null))
        assertEquals("wall", LibraryRules.normalizeView("bogus"))
        assertEquals("grid", LibraryRules.normalizeView("grid"))
        assertEquals("list", LibraryRules.normalizeView("list"))
        assertEquals("all", LibraryRules.normalizeChip(null))
        assertEquals("unread", LibraryRules.normalizeChip("unread"))
        assertTrue("首次安装不预置订阅", LibraryRules.DEFAULT_SUBSCRIPTIONS.isEmpty())
        assertEquals(setOf("hwmym", "99pi", "daily", "office", "hidden"), LibraryRules.LEGACY_DEFAULT_SUBSCRIPTIONS)
    }

    @Test
    fun filtersBySubscriptionChipAndQuery() {
        val shows = listOf(
            show("a", "How We Made Your Mother", "Audacy", unread = 2),
            show("b", "The Daily", "The New York Times", unread = 5),
            show("c", "The Pragmatic Engineer", "Gergely Orosz", unread = 0),
        )
        val subs = setOf("a", "b", "c")
        assertEquals(listOf("a", "b", "c"), LibraryRules.apply(shows, subs, "all", "") { 20 }.map { it.id })
        assertEquals(listOf("a", "b"), LibraryRules.apply(shows, subs, "unread", "") { 20 }.map { it.id })
        assertEquals(listOf("b"), LibraryRules.apply(shows, subs, "all", "new york") { 20 }.map { it.id })
        assertEquals(listOf("c"), LibraryRules.apply(shows, subs, "all", "GERGELY") { 20 }.map { it.id })
        assertEquals(emptyList<String>(), LibraryRules.apply(shows, setOf("a"), "all", "") { 20 }.map { it.id }.filter { it != "a" })
        assertEquals(emptyList<String>(), LibraryRules.apply(shows, subs, "all", "不存在") { 20 })
        // 有未读 chip 以实时收件箱未读集合为准，不再依赖种子里的静态 unread。
        assertEquals(
            listOf("c"),
            LibraryRules.apply(shows, subs, "unread", "", unreadIds = setOf("c")) { 20 }.map { it.id },
        )
    }

    @Test
    fun pinnedShowsComeFirstAndRecentSortsByLatestPublishDate() {
        val shows = listOf(show("a", "Alpha"), show("b", "Beta"), show("c", "Gamma"))
        val subs = setOf("a", "b", "c")
        val published = mapOf("a" to 100L, "b" to 300L, "c" to 200L)
        val recent = LibraryRules.apply(
            shows, subs, "recent", "",
            pinnedIds = setOf("a"),
            latestPublishedMs = { published[it] ?: 0L },
        ) { 1 }
        // 最近更新按最新单集发布时间倒序：b(300) > c(200) > a(100)，但置顶的 a 永远排最前。
        assertEquals(listOf("a", "b", "c"), recent.map { it.id })

        val all = LibraryRules.apply(
            shows, subs, "all", "",
            pinnedIds = setOf("c"),
        ) { 1 }
        assertEquals(listOf("c", "a", "b"), all.map { it.id })
    }

    @Test
    fun recentKeepsInputOrderAndCatSortsByCategoryName() {
        val shows = listOf(
            show("z", "Zeta", cat = "历史"),
            show("a", "Alpha", cat = "科技"),
            show("b", "Beta", cat = "历史"),
        )
        val subs = shows.map { it.id }.toSet()
        assertEquals(listOf("z", "a", "b"), LibraryRules.apply(shows, subs, "recent", "") { 10 }.map { it.id })

        val collator = Collator.getInstance(Locale.SIMPLIFIED_CHINESE)
        val expected = shows.sortedWith(compareBy(collator) { it.cat + it.name }).map { it.id }
        val actual = LibraryRules.apply(shows, subs, "cat", "") { 10 }.map { it.id }
        assertEquals(expected, actual)
        assertTrue(actual.size == 3)
    }
}
package com.myt.cover.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 最近搜索：首次安装为空，真实搜索后落盘，去重且最多 8 条。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class RecentSearchPrefsTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun recent_searches_default_empty_and_persist_deduped() {
        val store = PrefsStore(app)
        assertTrue("首次安装不应带预置搜索记录", store.recentSearches.isEmpty())

        store.recentSearches = listOf("  Radio  ", "Light", "Radio", "", "  ", "算法")
        val reopened = PrefsStore(app)
        assertEquals(listOf("Radio", "Light", "算法"), reopened.recentSearches)

        reopened.recentSearches = (1..12).map { "q$it" } + listOf("q3")
        // 写入端按去重后取前 8 条；不保留重复 / 超出部分。
        assertEquals(listOf("q1", "q2", "q3", "q4", "q5", "q6", "q7", "q8"), PrefsStore(app).recentSearches)

        PrefsStore(app).recentSearches = emptyList()
        assertTrue(PrefsStore(app).recentSearches.isEmpty())
    }
}
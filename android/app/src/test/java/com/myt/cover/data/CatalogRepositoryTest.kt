package com.myt.cover.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 真实目录加载：不允许再用原型示例节目 / 示例单集填充。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class CatalogRepositoryTest {
    private val app: Application get() = RuntimeEnvironment.getApplication()

    @Test
    fun catalog_contains_only_real_shows_and_episodes() {
        val data = CatalogRepository(app).load()
        assertEquals(14, data.shows.size)
        assertEquals(280, data.episodesById.size)
        assertTrue("不应再有 The Pragmatic Engineer 示例节目", data.shows.none { it.id == "prag" || it.name == "The Pragmatic Engineer" })
        assertTrue("不应再注入示例单集", data.episodesById.values.none {
            it.isSample || it.id.contains(":sample-") || it.dateLabel == "示例单集" || it.title.contains("技术面试正在变成")
        })
        assertTrue("每个节目都应有真实目录单集", data.shows.all { show ->
            data.episodesByShow[show.id].orEmpty().isNotEmpty()
        })
        assertTrue("默认订阅只能指向存在的节目", LibraryRules.DEFAULT_SUBSCRIPTIONS.all { id ->
            data.showsById.containsKey(id)
        })
    }
}
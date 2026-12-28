package com.myt.cover.data

import android.app.Application
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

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

    @Test
    fun catalog_pub_dates_are_rebased_onto_the_same_clock_as_relative_labels() {
        val zone = ZoneId.of("Asia/Shanghai")
        val nowMs = LocalDateTime.of(2026, 12, 28, 12, 50).atZone(zone).toInstant().toEpochMilli()
        val data = CatalogRepository(app).load(nowMs)
        val daily = data.episodesByShow.getValue("daily")
        val latest = daily.maxByOrNull { it.pubDateMs ?: Long.MIN_VALUE }
        assertNotNull(latest)
        // 目录快照里最新一集标为「22 小时前」，平移后距当前时间仍是 22 小时（不是 42 天前）
        assertEquals("22 小时前", latest!!.dateLabel)
        assertEquals(22L, (nowMs - latest.pubDateMs!!) / 3_600_000L)
        // 日历用当前时间推算：The Daily 每天更新，最新一集在昨天 → 下集预计今天，不再被误判成超期
        val pred = ReleaseCalendarRules.predict("daily", daily, nowMs, zone)
        assertNotNull(pred)
        assertEquals(LocalDate.of(2026, 12, 28), ReleaseCalendarRules.localDate(pred!!.dueDayMs, zone))
        assertEquals(0, pred.overdueDays)
    }
}
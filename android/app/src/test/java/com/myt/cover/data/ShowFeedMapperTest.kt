package com.myt.cover.data

import com.myt.cover.model.Episode
import com.myt.cover.model.Show
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShowFeedMapperTest {
    private val show = Show(
        id = "s1", slug = "s1", name = "节目", host = "主播", freq = "每周",
        cat = "分类", c1 = 0L, c2 = 0L, mono = "SP", unread = 0,
        feedUrl = "https://example.com/feed.xml",
    )

    private fun item(guid: String, title: String, day: Long, audio: String? = "https://cdn.example.com/$guid.mp3") =
        RssItem(
            guid = guid, title = title, pubDateMillis = day, durationSec = 600,
            audioUrl = audio, videoUrl = null, videoMime = null, description = "简介",
            link = "", transcriptUrl = null, chapters = emptyList(), chaptersUrl = null, imageUrl = "",
        )

    private fun feed(vararg items: RssItem) = RssFeed("节目", "", "", "", items.toList())

    @Test
    fun mergeReusesCatalogEpisodeIdsAndAppendsOlderFeedItems() {
        val cached = Episode("s1:g1", "s1", "第一集", "目录日期", 600, "https://cdn.example.com/g1.mp3", description = "目录版")
        val feed = feed(
            item("g1", "第一集", 1_700_000_000_000L),
            item("g2", "第二集", 1_600_000_000_000L),
            item("g3", "第三集", 1_500_000_000_000L),
        )
        val merged = ShowFeedMapper.merge(show, feed, listOf(cached), nowMillis = 1_800_000_000_000L)
        assertEquals(listOf("s1:g1", "s1:g2", "s1:g3"), merged.map { it.id })
        // 目录已有集保留原对象，文字稿资产、进度与下载记录不断链。
        assertEquals("目录版", merged[0].description)
        assertEquals("s1", merged[1].showId)
        assertEquals("https://cdn.example.com/g2.mp3", merged[1].audioUrl)
        assertEquals(600, merged[1].durationSec)
        assertFalse(merged[1].external)
    }

    @Test
    fun mergeSkipsItemsWithoutPlayableEnclosureAndDeduplicatesGuids() {
        val feed = feed(
            item("g1", "无音频", 3_000L, audio = null),
            item("g2", "可播放", 2_000L),
            item("g2", "重复", 1_000L),
        )
        val merged = ShowFeedMapper.merge(show, feed, emptyList(), nowMillis = 5_000L)
        assertEquals(listOf("s1:g2"), merged.map { it.id })
    }

    @Test
    fun emptyFeedFallsBackToCatalogSnapshot() {
        val cached = Episode("s1:g1", "s1", "第一集", "目录日期", 600, "https://cdn.example.com/g1.mp3")
        assertEquals(listOf(cached), ShowFeedMapper.merge(show, feed(), listOf(cached)))
    }

    @Test
    fun externalShowKeepsExistingHashedEpisodeIds() {
        val extUrl = "https://example.com/ext.xml"
        val extShow = show.copy(id = "ext:${PodcastRss.stableHash(extUrl, 10)}", external = true, feedUrl = extUrl)
        val rssItem = item("guid-1", "外部第一集", 1_700_000_000_000L)
        val oldEntry = ExternalFeedMapper.build(extShow.feedUrl, feed(rssItem), nowMillis = 1_800_000_000_000L)
        val oldEp = oldEntry.episodes.single()
        val merged = ShowFeedMapper.merge(extShow, feed(rssItem, item("guid-2", "更早一集", 1_600_000_000_000L)), oldEntry.episodes, 1_800_000_000_000L)
        assertEquals(2, merged.size)
        assertEquals(oldEp.id, merged[0].id)
        assertTrue(merged[0].external)
        assertEquals("${extShow.id}:${PodcastRss.stableHash("guid-2|更早一集", 12)}", merged[1].id)
    }
}
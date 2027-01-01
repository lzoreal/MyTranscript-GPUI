package com.myt.cover.data

import com.myt.cover.model.Chapter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastRichMetaTest {
    private val block = """
        <item>
          <guid>g1</guid>
          <title>第 12 集</title>
          <link>https://example.com/ep12</link>
          <itunes:explicit>yes</itunes:explicit>
          <itunes:season>2</itunes:season>
          <itunes:episode>12</itunes:episode>
          <itunes:episodeType>full</itunes:episodeType>
          <itunes:image href="https://cdn.example.com/art.jpg" />
          <content:encoded><![CDATA[<p>本期聊 <a href="https://a.com">链接</a></p><p>00:12:30 正片</p>]]></content:encoded>
        </item>
    """.trimIndent()

    @Test fun parsesRichItemMetadata() {
        val meta = PodcastRichMeta.parseItemMeta(block, channelImage = "https://cdn.example.com/show.jpg")
        assertTrue(meta.explicit)
        assertEquals(2, meta.seasonNumber)
        assertEquals(12, meta.episodeNumber)
        assertEquals("full", meta.episodeType)
        assertEquals("https://cdn.example.com/art.jpg", meta.artworkUrl)
        assertEquals("https://example.com/ep12", meta.linkOverride)
        assertTrue(meta.richHtml.contains("<a href=\"https://a.com\">链接</a>"))
        assertTrue(meta.richHtml.contains("00:12:30 正片"))
    }

    @Test fun sameAsChannelImageArtworkIsDroppedAndExplicitFalseByDefault() {
        val plain = "<item><guid>g2</guid><itunes:image href=\"https://cdn.example.com/show.jpg\" /><itunes:explicit>no</itunes:explicit></item>"
        val meta = PodcastRichMeta.parseItemMeta(plain, channelImage = "https://cdn.example.com/show.jpg")
        assertFalse(meta.explicit)
        assertEquals("", meta.artworkUrl)
    }

    @Test fun chapterMetasAlignByStartSecAndFillImgUrl() {
        val json = """[{"startTime":0,"img":"https://i/0.jpg","url":"https://c/0"},{"start":65.4,"img":"https://i/1.jpg","href":"https://c/1"}]"""
        val base = listOf(Chapter(startSec = 0, title = "开场"), Chapter(startSec = 65, title = "正片"))
        val enriched = PodcastRichMeta.enrichChapters(json, base)
        assertEquals("https://i/0.jpg", enriched[0].img)
        assertEquals("https://c/0", enriched[0].url)
        assertEquals("https://i/1.jpg", enriched[1].img)
        assertEquals("https://c/1", enriched[1].url)
        assertEquals("开场", enriched[0].title)
        // 无章节或无法解析时原样返回
        assertEquals(base, PodcastRichMeta.enrichChapters("garbage", base))
    }
}

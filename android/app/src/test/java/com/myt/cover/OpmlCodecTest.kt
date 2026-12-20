package com.myt.cover

import com.myt.cover.data.OpmlCodec
import com.myt.cover.data.OpmlFeed
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OpmlCodecTest {

    @Test
    fun parsesNestedOutlinesAndSkipsFolders() {
        val xml = """
            <?xml version="1.0" encoding="UTF-8"?>
            <opml version="2.0">
              <head><title>My Subscriptions</title></head>
              <body>
                <outline text="Daily">
                  <outline text="The Daily" title="The Daily" type="rss"
                           xmlUrl="https://feeds.simplecast.com/Sl5CSM3S" htmlUrl="https://www.nytimes.com/column/the-daily" />
                  <outline text="No Feed Url" />
                </outline>
                <outline text="SmartLess" type="rss" xmlUrl="https://feeds.simplecast.com/wM3W8H6d" />
                <outline text="Duplicate" type="rss" xmlUrl="https://feeds.simplecast.com/wM3W8H6d" />
              </body>
            </opml>
        """.trimIndent()
        val feeds = OpmlCodec.parse(xml)
        assertEquals(2, feeds.size)
        assertEquals("The Daily", feeds[0].title)
        assertEquals("https://feeds.simplecast.com/Sl5CSM3S", feeds[0].xmlUrl)
        assertEquals("https://www.nytimes.com/column/the-daily", feeds[0].htmlUrl)
        assertEquals("SmartLess", feeds[1].title)
    }

    @Test
    fun buildRoundTripsThroughParseWithEscaping() {
        val feeds = listOf(
            OpmlFeed("A & B <Show>", "https://example.com/feed?a=1&b=2", "https://example.com/\"home\""),
            OpmlFeed("第二档节目", "https://example.com/feed2.xml"),
        )
        val xml = OpmlCodec.build("我的订阅 & 备份", feeds)
        assertTrue(xml.contains("xmlUrl=\"https://example.com/feed?a=1&amp;b=2\""))
        val parsed = OpmlCodec.parse(xml)
        assertEquals(feeds, parsed)
    }
}

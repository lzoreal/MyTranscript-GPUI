package com.myt.cover

import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.PodcastRss
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastRssTest {

    private val sampleFeed = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0"
             xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd"
             xmlns:podcast="https://podcastindex.org/namespace/1.0"
             xmlns:psc="http://podlove.org/simple-chapters">
          <channel>
            <title>Test &amp; Show</title>
            <link>https://example.com/</link>
            <description><![CDATA[<p>A show about <b>tests</b>.</p>]]></description>
            <itunes:image href="https://example.com/cover.jpg" />
            <item>
              <title>Episode One &amp; More</title>
              <guid isPermaLink="false">42492acb-9cf3-4f53-ae8d-b52337b60148</guid>
              <pubDate>Fri, 02 Jan 2026 10:30:00 GMT</pubDate>
              <itunes:duration>01:02:03</itunes:duration>
              <description><![CDATA[Hello<br/>world &amp; friends]]></description>
              <enclosure url="https://cdn.example.com/ep1.mp3?token=1" type="audio/mpeg" length="12345" />
              <podcast:transcript url="https://example.com/ep1.vtt" type="text/vtt" />
              <podcast:transcript url="https://example.com/ep1.json" type="application/json" />
              <podcast:chapters url="https://example.com/ep1/chapters.json" type="application/json+chapters" />
              <psc:chapter start="00:00:00" title="Intro" />
              <psc:chapter start="00:12:30" title="Deep Dive" />
            </item>
            <item>
              <title>Episode Two</title>
              <guid>ep-2</guid>
              <enclosure url="https://cdn.example.com/ep2_hd.mp4" type="video/mp4" length="99999" />
              <itunes:duration>42:10</itunes:duration>
            </item>
            <item>
              <title>No Enclosure</title>
              <guid>ep-3</guid>
            </item>
          </channel>
        </rss>
    """.trimIndent()

    @Test
    fun parsesChannelAndItemsWithEnclosuresTranscriptAndChapters() {
        val feed = PodcastRss.parseFeed(sampleFeed)
        assertEquals("Test & Show", feed.title)
        assertEquals("https://example.com/cover.jpg", feed.imageUrl)
        assertEquals("A show about tests.", feed.description)
        assertEquals("https://example.com/", feed.link)
        assertEquals(3, feed.items.size)

        val first = feed.items[0]
        assertEquals("42492acb-9cf3-4f53-ae8d-b52337b60148", first.guid)
        assertEquals("Episode One & More", first.title)
        assertEquals(3723, first.durationSec)
        assertEquals("https://cdn.example.com/ep1.mp3?token=1", first.audioUrl)
        assertNull(first.videoUrl)
        assertEquals("https://example.com/ep1.json", first.transcriptUrl)
        assertEquals("https://example.com/ep1/chapters.json", first.chaptersUrl)
        assertEquals(listOf("Intro", "Deep Dive"), first.chapters.map { it.title })
        assertEquals(listOf(0, 750), first.chapters.map { it.startSec })
        assertEquals("Hello world & friends", first.description)
        assertNotNull(first.pubDateMillis)

        val second = feed.items[1]
        assertEquals("https://cdn.example.com/ep2_hd.mp4", second.videoUrl)
        assertEquals("video/mp4", second.videoMime)
        // 纯视频单集也把 video 作为可播放地址返回。
        assertEquals("https://cdn.example.com/ep2_hd.mp4", second.audioUrl)
        assertEquals(2530, second.durationSec)

        val third = feed.items[2]
        assertNull(third.audioUrl)
        assertNull(third.videoUrl)
        assertTrue(third.chapters.isEmpty())
    }

    @Test
    fun parsesPodcastChaptersJsonWithNumericAndTimecodeStarts() {
        val raw = """
            {
              "version": "1.2.0",
              "chapters": [
                {"startTime": 90.5, "title": "Second"},
                {"startTime": "00:00:10", "title": "First"},
                {"startTime": "00:05:00", "title": "Third"},
                {"startTime": 90.5, "title": "Second"},
                {"title": "Missing Start"}
              ]
            }
        """.trimIndent()
        val chapters = PodcastRss.parseChaptersJson(raw)
        assertEquals(listOf("First", "Second", "Third"), chapters.map { it.title })
        assertEquals(listOf(10, 90, 300), chapters.map { it.startSec })

        val arrayForm = """[{"start": 5, "name": "A"}, {"start": "1:00", "title": "B"}]"""
        assertEquals(listOf(5, 60), PodcastRss.parseChaptersJson(arrayForm).map { it.startSec })
        assertTrue(PodcastRss.parseChaptersJson("not json").isEmpty())
    }

    @Test
    fun parsesInlineChaptersOnlyWhenPresentAndNormalizes() {
        val block = """
            <psc:chapter start="00:02:00" title="Later" />
            <psc:chapter start="00:00:05" title="Start" />
            <psc:chapter start="00:02:00" title="Later" />
        """.trimIndent()
        val chapters = PodcastRss.parseInlineChapters(block)
        assertEquals(listOf("Start", "Later"), chapters.map { it.title })
        assertEquals(listOf(5, 120), chapters.map { it.startSec })
        assertTrue(PodcastRss.parseInlineChapters("<description>no chapters</description>").isEmpty())
    }

    @Test
    fun parsesTimecodesDurationsAndDates() {
        assertEquals(3723.0, PodcastRss.parseTimecode("01:02:03")!!, 0.001)
        assertEquals(90.5, PodcastRss.parseTimecode("1:30.5")!!, 0.001)
        assertEquals(75.0, PodcastRss.parseTimecode("75")!!, 0.001)
        assertNull(PodcastRss.parseTimecode("abc"))

        assertEquals(3600, PodcastRss.parseDurationSeconds("01:00:00"))
        assertEquals(185, PodcastRss.parseDurationSeconds("3:05"))
        assertEquals(480, PodcastRss.parseDurationSeconds("480"))
        assertEquals(0, PodcastRss.parseDurationSeconds(""))

        val gmt = PodcastRss.parseDateMillis("Fri, 02 Jan 2026 10:30:00 GMT")
        val pst = PodcastRss.parseDateMillis("Fri, 02 Jan 2026 02:30:00 PST")
        assertNotNull(gmt)
        assertEquals(gmt, pst)
        assertNull(PodcastRss.parseDateMillis("not a date"))
    }

    @Test
    fun mapsExternalFeedIntoShowAndPlayableEpisodes() {
        val feed = PodcastRss.parseFeed(sampleFeed)
        val entry = ExternalFeedMapper.build("https://example.com/feed.xml", feed, nowMillis = 1767340800000L)
        val show = entry.show
        assertNotNull(show)
        show!!
        assertTrue(show.external)
        assertTrue(show.id.startsWith("ext:"))
        assertEquals("Test & Show", show.name)
        assertEquals("https://example.com/feed.xml", show.feedUrl)
        assertEquals("example.com", show.host)
        assertTrue(show.mono.isNotBlank())
        // 无 enclosure 的 item 被丢弃。
        assertEquals(2, entry.episodes.size)
        val audioEp = entry.episodes[0]
        assertTrue(audioEp.id.startsWith("${show.id}:"))
        assertTrue(audioEp.external)
        assertEquals("https://cdn.example.com/ep1.mp3?token=1", audioEp.audioUrl)
        assertFalse(audioEp.hasVideo)
        assertTrue(audioEp.hasAudio)
        assertEquals(2, audioEp.chapters.size)
        val videoEp = entry.episodes[1]
        assertTrue(videoEp.hasVideo)
        assertEquals(videoEp.videoUrl, videoEp.playableUrl)
        assertEquals("https://cdn.example.com/ep2_hd.mp4", videoEp.playableUrl)
    }

    @Test
    fun normalizeUrlAcceptsBareHostAndRejectsInvalid() {
        assertEquals("https://example.com/feed.xml", ExternalFeedMapper.normalizeUrl("example.com/feed.xml"))
        assertEquals("http://example.com/rss", ExternalFeedMapper.normalizeUrl(" http://example.com/rss "))
        assertNull(ExternalFeedMapper.normalizeUrl(""))
        assertNull(ExternalFeedMapper.normalizeUrl("not a url"))
        assertNull(ExternalFeedMapper.normalizeUrl("ftp://example.com/feed.xml"))
        assertNull(ExternalFeedMapper.normalizeUrl("https://example.com/feed.xml extra"))
    }
}

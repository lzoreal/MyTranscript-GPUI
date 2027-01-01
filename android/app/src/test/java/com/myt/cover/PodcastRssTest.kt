package com.myt.cover

import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.PodcastRss
import java.io.File
import org.json.JSONObject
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
    fun goldenRssFixtureMatchesSharedContract() {
        // 与桌面 src/feed.rs、crates/mt-mobile/src/podcast.rs 共用同一份 golden；
        // 这里显式走 Kotlin 回退实现，确保无 Rust 内核时口径也不漂移。
        val xml = sharedRssAsset("golden_feed.xml").readText(Charsets.UTF_8)
        val expected = JSONObject(sharedRssAsset("golden_expected.json").readText(Charsets.UTF_8))
        val feed = PodcastRss.parseFeedKotlin(xml)
        assertEquals(expected.getString("title"), feed.title)
        assertEquals(expected.getString("description"), feed.description)
        assertEquals(expected.getString("imageUrl"), feed.imageUrl)

        val expItems = expected.getJSONArray("items")
        assertEquals(expItems.length(), feed.items.size)
        for (i in 0 until expItems.length()) {
            val exp = expItems.getJSONObject(i)
            val item = feed.items[i]
            assertEquals("guid #$i", exp.getString("guid"), item.guid)
            assertEquals("title #$i", exp.getString("title"), item.title)
            assertEquals("pubDateMillis #$i", exp.getLong("pubDateMillis"), item.pubDateMillis)
            assertEquals("durationSec #$i", exp.getInt("durationSec"), item.durationSec)
            assertNullableString(exp, "audioUrl", item.audioUrl, i)
            assertNullableString(exp, "videoUrl", item.videoUrl, i)
            assertEquals("description #$i", exp.getString("description"), item.description)
            assertNullableString(exp, "transcriptUrl", item.transcriptUrl, i)
            assertNullableString(exp, "chaptersUrl", item.chaptersUrl, i)

            val expChapters = exp.getJSONArray("chapters")
            assertEquals("chapters.size #$i", expChapters.length(), item.chapters.size)
            for (j in 0 until expChapters.length()) {
                val c = expChapters.getJSONObject(j)
                assertEquals("chapter[$j].startSec #$i", c.getInt("startSec"), item.chapters[j].startSec)
                assertEquals("chapter[$j].title #$i", c.getString("title"), item.chapters[j].title)
            }

            val expPersons = exp.getJSONArray("persons")
            assertEquals("persons.size #$i", expPersons.length(), item.persons.size)
            for (j in 0 until expPersons.length()) {
                val p = expPersons.getJSONObject(j)
                assertEquals("person[$j].name #$i", p.getString("name"), item.persons[j].name)
                assertEquals("person[$j].role #$i", p.getString("role"), item.persons[j].role)
                assertEquals("person[$j].group #$i", p.getString("group"), item.persons[j].group)
            }

            val expAlternates = exp.getJSONArray("alternates")
            assertEquals("alternates.size #$i", expAlternates.length(), item.alternates.size)
            for (j in 0 until expAlternates.length()) {
                val a = expAlternates.getJSONObject(j)
                val actual = item.alternates[j]
                assertEquals("alt[$j].video #$i", a.getBoolean("video"), actual.video)
                assertEquals("alt[$j].title #$i", a.getString("title"), actual.title)
                assertEquals("alt[$j].kind #$i", a.getString("kind"), actual.kind)
                assertEquals("alt[$j].bytes #$i", a.getLong("bytes"), actual.bytes)
                assertEquals("alt[$j].uri #$i", a.getString("uri"), actual.uri)
            }
        }
    }

    private fun assertNullableString(exp: JSONObject, key: String, actual: String?, itemIndex: Int) {
        if (actual == null) {
            assertTrue("$key #$itemIndex expected null but was $actual", exp.isNull(key))
        } else {
            assertEquals("$key #$itemIndex", exp.getString(key), actual)
        }
    }

    private fun sharedRssAsset(name: String): File {
        val candidates = listOf(
            File("../../assets/rss/$name"),
            File("../assets/rss/$name"),
            File("assets/rss/$name"),
        )
        return candidates.firstOrNull { it.isFile }
            ?: error("shared assets/rss/$name not found, cwd=${File(".").absolutePath}")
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

package com.myt.cover

import com.myt.cover.data.ExternalFeedMapper
import com.myt.cover.data.PodcastRss
import com.myt.cover.model.Alternate
import com.myt.cover.reader.PodcastExtras
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PodcastExtrasTest {

    @Test
    fun formatAltBytesMatchesDesktopFmtBytes() {
        assertEquals("", PodcastExtras.formatAltBytes(0L))
        assertEquals("", PodcastExtras.formatAltBytes(-5L))
        assertEquals("0 KB", PodcastExtras.formatAltBytes(500L))
        assertEquals("2 KB", PodcastExtras.formatAltBytes(2048L))
        assertEquals("1.5 MB", PodcastExtras.formatAltBytes(1536L * 1024L))
        assertEquals("10.0 MB", PodcastExtras.formatAltBytes(10L * 1024L * 1024L))
        assertEquals("1.50 GB", PodcastExtras.formatAltBytes(1024L * 1024L * 1024L * 3L / 2L))
    }

    @Test
    fun alternateTitleFallsBackToKindThenPlaceholder() {
        assertEquals("HD", PodcastExtras.alternateTitle(Alternate(title = "HD", kind = "video/mp4")))
        assertEquals("video/mp4", PodcastExtras.alternateTitle(Alternate(title = "", kind = "video/mp4")))
        assertEquals("未命名音源", PodcastExtras.alternateTitle(Alternate(title = " ", kind = "")))
    }

    @Test
    fun personSubtitleJoinsRoleAndGroupSkippingBlanks() {
        assertEquals("host · cast", PodcastExtras.personSubtitle("host", "cast"))
        assertEquals("guest", PodcastExtras.personSubtitle("guest", ""))
        assertEquals("", PodcastExtras.personSubtitle("", ""))
    }

    private val p20Feed = """
        <?xml version="1.0" encoding="UTF-8"?>
        <rss version="2.0" xmlns:podcast="https://podcastindex.org/namespace/1.0">
          <channel>
            <title>P20 Show</title>
            <item>
              <title>Episode P20</title>
              <guid>p20-guid</guid>
              <enclosure url="https://cdn.example.com/a.mp3" type="audio/mpeg" length="1024" />
              <podcast:person role="host" group="cast" name="Alice" />
              <podcast:person role="guest" group="cast">Bob &amp; Co</podcast:person>
              <podcast:person role="guest" name="" />
              <podcast:alternateEnclosure type="video/mp4" title="HD Video" length="10485760">
                <podcast:source uri="https://cdn.example.com/v.mp4" />
              </podcast:alternateEnclosure>
              <podcast:alternateEnclosure type="audio/mpeg" length="2048">
                <podcast:source uri="https://cdn.example.com/low.mp3" />
              </podcast:alternateEnclosure>
              <podcast:alternateEnclosure type="audio/mpeg"><podcast:source uri="" /></podcast:alternateEnclosure>
              <podcast:alternateEnclosure type="audio/mpeg" title="No Source" />
            </item>
          </channel>
        </rss>
    """.trimIndent()

    @Test
    fun parserReadsPersonsAndAlternateEnclosures() {
        val feed = PodcastRss.parseFeed(p20Feed)
        assertEquals(1, feed.items.size)
        val item = feed.items[0]
        assertEquals(2, item.persons.size)
        assertEquals("Alice", item.persons[0].name)
        assertEquals("host", item.persons[0].role)
        assertEquals("cast", item.persons[0].group)
        assertEquals("Bob & Co", item.persons[1].name)
        assertEquals("guest", item.persons[1].role)

        assertEquals(2, item.alternates.size)
        val video = item.alternates[0]
        assertTrue(video.video)
        assertEquals("HD Video", video.title)
        assertEquals("video/mp4", video.kind)
        assertEquals(10485760L, video.bytes)
        assertEquals("https://cdn.example.com/v.mp4", video.uri)
        val audio = item.alternates[1]
        assertFalse(audio.video)
        assertEquals("audio/mpeg", audio.title) // title 空回退 type
        assertEquals(2048L, audio.bytes)
        assertEquals("https://cdn.example.com/low.mp3", audio.uri)
    }

    @Test
    fun externalMapperCarriesPersonsAndAlternatesToEpisode() {
        val feed = PodcastRss.parseFeed(p20Feed)
        val entry = ExternalFeedMapper.build("https://example.com/p20.xml", feed, nowMillis = 1767340800000L)
        assertEquals(1, entry.episodes.size)
        val ep = entry.episodes[0]
        assertEquals(listOf("Alice", "Bob & Co"), ep.persons.map { it.name })
        assertEquals(2, ep.alternates.size)
        assertEquals("https://cdn.example.com/v.mp4", ep.alternates[0].uri)
    }

    @Test
    fun parserReturnsEmptyWhenNoPodcastExtensions() {
        assertTrue(PodcastRss.parsePersons("<item><title>x</title></item>").isEmpty())
        assertTrue(PodcastRss.parseAlternates("<item><title>x</title></item>").isEmpty())
    }
}

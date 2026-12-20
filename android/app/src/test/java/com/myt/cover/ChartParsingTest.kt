package com.myt.cover

import com.myt.cover.data.ChartCatalog
import com.myt.cover.data.ChartParsing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartParsingTest {

    @Test fun catalogMatchesPrototypeDimensions() {
        assertEquals(22, ChartCatalog.regions.size)
        assertEquals(11, ChartCatalog.tabs.size)
        assertEquals("美国", ChartCatalog.regions.first())
        assertEquals("芬兰", ChartCatalog.regions.last())
        assertEquals("总榜", ChartCatalog.tabs.first())
        assertEquals("喜剧", ChartCatalog.tabs.last())
        assertEquals("us", ChartCatalog.regionCode("美国"))
        assertEquals("tw", ChartCatalog.regionCode("中国台湾"))
        assertEquals("hk", ChartCatalog.regionCode("中国香港"))
        assertEquals("https://itunes.apple.com/us/rss/toppodcasts/limit=50/json", ChartCatalog.chartUrl("美国", "总榜"))
        assertEquals(
            "https://itunes.apple.com/cn/rss/toppodcasts/limit=25/genre=1318/json",
            ChartCatalog.chartUrl("中国", "科技"),
        )
        assertEquals(1512, ChartCatalog.genreId("心理"))
        assertTrue(ChartCatalog.tabs.drop(1).all { ChartCatalog.genreId(it) != null })
    }

    @Test fun parseEntriesReadsNameArtistGenreArtworkAndId() {
        val raw = """
            {"feed":{"entry":[
              {"im:name":{"label":"All-In Podcast"},
               "im:artist":{"label":"All-In Podcast, LLC"},
               "im:image":[{"label":"https://is1-ssl.mzstatic.com/thumb/a/55x55bb.png"},
                           {"label":"https://is1-ssl.mzstatic.com/thumb/a/170x170bb.png"}],
               "category":{"attributes":{"label":"Technology"}},
               "link":{"attributes":{"href":"https://podcasts.apple.com/us/podcast/all-in/id1502871393?uo=2"}},
               "id":{"label":"https://podcasts.apple.com/us/podcast/all-in/id1502871393","attributes":{"im:id":"1502871393"}}},
              {"im:name":{"label":"No Id Show"},
               "im:artist":{"label":"Somebody"},
               "im:image":[{"label":"https://is1-ssl.mzstatic.com/thumb/b/100x100bb.jpg"}],
               "category":{"attributes":{"label":"Comedy"}},
               "link":{"attributes":{"href":"https://podcasts.apple.com/us/podcast/no-id/id42"}}}
            ]}}
        """.trimIndent()
        val entries = ChartParsing.parseEntries(raw)
        assertEquals(2, entries.size)
        assertEquals("All-In Podcast", entries[0].name)
        assertEquals("All-In Podcast, LLC", entries[0].artist)
        assertEquals("Technology", entries[0].genre)
        assertEquals("1502871393", entries[0].appleId)
        assertEquals("https://is1-ssl.mzstatic.com/thumb/a/300x300bb.png", entries[0].artworkUrl)
        assertEquals("42", entries[1].appleId)
        assertEquals("https://is1-ssl.mzstatic.com/thumb/b/300x300bb.jpg", entries[1].artworkUrl)
    }

    @Test fun parseEntriesHandlesEmptyMalformedAndDeduplicates() {
        assertTrue(ChartParsing.parseEntries("").isEmpty())
        assertTrue(ChartParsing.parseEntries("{}").isEmpty())
        assertTrue(ChartParsing.parseEntries("""{"feed":{"entry":[]}}""").isEmpty())
        val dup = """
            {"feed":{"entry":[
              {"im:name":{"label":"Same"},"id":{"attributes":{"im:id":"9"}}},
              {"im:name":{"label":"Same"},"id":{"attributes":{"im:id":"9"}}}
            ]}}
        """.trimIndent()
        assertEquals(1, ChartParsing.parseEntries(dup).size)
    }

    @Test fun lookupFeedUrlRequiresHttpFeed() {
        assertEquals(
            "https://rss.libsyn.com/shows/254861/destinations/1928300.xml",
            ChartParsing.parseLookupFeedUrl("""{"resultCount":1,"results":[{"feedUrl":"https://rss.libsyn.com/shows/254861/destinations/1928300.xml"}]}"""),
        )
        assertEquals("", ChartParsing.parseLookupFeedUrl("""{"resultCount":0,"results":[]}"""))
        assertEquals("", ChartParsing.parseLookupFeedUrl("""{"results":[{"feedUrl":"javascript:alert(1)"}]}"""))
        assertEquals("", ChartParsing.parseLookupFeedUrl("not json"))
    }
}
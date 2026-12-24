package com.myt.cover

import com.myt.cover.data.ChartCache
import com.myt.cover.data.ChartCatalog
import com.myt.cover.data.ChartEntry
import com.myt.cover.data.ChartParsing
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException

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

    @Test fun cacheCodecRoundTripsAndRejectsBrokenInput() {
        val entries = listOf(
            com.myt.cover.data.ChartEntry(
                appleId = "1502871393",
                name = "All-In Podcast",
                artist = "All-In Podcast, LLC",
                genre = "Technology",
                artworkUrl = "https://is1-ssl.mzstatic.com/a/300x300bb.png",
                link = "https://podcasts.apple.com/us/podcast/all-in/id1502871393",
            ),
            com.myt.cover.data.ChartEntry("42", "No Id Show", "Somebody", "Comedy", "", ""),
        )
        val raw = ChartParsing.encodeCache(entries)
        val decoded = ChartParsing.decodeCache(raw)
        assertEquals(entries, decoded)
        assertTrue(ChartParsing.decodeCache("").isEmpty())
        assertTrue(ChartParsing.decodeCache("not json").isEmpty())
        assertTrue(ChartParsing.decodeCache("""{"entries":[{"appleId":"1"},{"name":"x"},{"appleId":"2","name":"ok"}]}""").size == 1)
        val dup = ChartParsing.decodeCache(
            """{"entries":[{"appleId":"9","name":"Same"},{"appleId":"9","name":"Same"}]}""",
        )
        assertEquals(1, dup.size)
    }

    @Test fun feedMapCodecRoundTripsAndFiltersNonHttp() {
        val map = mapOf(
            "1502871393" to "https://feeds.example.com/all-in.xml",
            "42" to "http://feeds.example.com/legacy.xml",
        )
        val raw = ChartParsing.encodeFeedMap(map)
        assertEquals(map, ChartParsing.decodeFeedMap(raw))
        assertTrue(ChartParsing.decodeFeedMap("").isEmpty())
        assertTrue(ChartParsing.decodeFeedMap("not json").isEmpty())
        assertEquals(
            mapOf("7" to "https://ok.example.com/feed"),
            ChartParsing.decodeFeedMap("""{"7":"https://ok.example.com/feed","8":"javascript:x","9":""}"""),
        )
        assertEquals("us-top.json", ChartCatalog.cacheKey("美国", "总榜"))
        assertEquals("cn-g1318.json", ChartCatalog.cacheKey("中国", "科技"))
    }

    @Test fun chartCacheFallsBackToDiskOnNetworkFailure() {
        val dir = File(System.getProperty("java.io.tmpdir"), "myt-chart-cache-test-${System.nanoTime()}")
        dir.mkdirs()
        try {
            val file = ChartCache.file(dir, "美国", "总榜")
            assertEquals("us-top.json", file?.name)
            val online = """{"feed":{"entry":[{"im:name":{"label":"The Daily"},"id":{"attributes":{"im:id":"1"}}}]}}"""
            val first = ChartCache.load(file) { online }
            assertEquals(1, first.size)
            assertEquals("The Daily", first[0].name)
            assertTrue(file!!.isFile)

            // 网络失败：回退磁盘缓存，不抛错。
            val fallback = ChartCache.load(file) { throw IOException("offline") }
            assertEquals("The Daily", fallback[0].name)

            // 网络返回空：也回退缓存。
            val emptyFallback = ChartCache.load(file) { "{}" }
            assertEquals("The Daily", emptyFallback[0].name)

            // 无缓存且网络失败：抛错交给界面显示错误态。
            val missing = ChartCache.file(dir, "中国", "科技")
            var threw = false
            try {
                ChartCache.load(missing) { throw IOException("offline") }
            } catch (_: IOException) {
                threw = true
            }
            assertTrue(threw)

            // 坏缓存文件被忽略，重新请求成功会覆盖。
            file.writeText("broken json")
            val refreshed = ChartCache.load(file) { online }
            assertEquals(1, refreshed.size)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun searchParsingKeepsPlayableFeedsAndDedupes() {
        val raw = """
            {"resultCount":4,"results":[
              {"collectionId":1,"collectionName":"Tech Show","artistName":"Host A","feedUrl":"https://a.example/feed.xml","artworkUrl600":"https://a.example/600.jpg","artworkUrl100":"https://a.example/100bb.jpg","primaryGenreName":"Technology"},
              {"collectionId":2,"trackName":"Track Fallback","artistName":"Host B","feedUrl":"https://b.example/rss","artworkUrl100":"https://b.example/100x100bb.jpg","primaryGenreName":"Design"},
              {"collectionId":3,"collectionName":"No Feed","artistName":"Host C","feedUrl":"","artworkUrl600":"https://c.example/600.jpg"},
              {"collectionId":4,"collectionName":"Tech Show Dup","artistName":"Host A","feedUrl":"https://a.example/feed.xml","artworkUrl600":"https://a.example/600.jpg"},
              {"collectionId":5,"collectionName":"Bad Feed Scheme","artistName":"Host D","feedUrl":"ftp://x/feed"}
            ]}
        """.trimIndent()
        val hits = ChartParsing.parseSearchHits(raw)
        assertEquals(2, hits.size)
        assertEquals("Tech Show", hits[0].name)
        assertEquals("Host A", hits[0].artist)
        assertEquals("https://a.example/feed.xml", hits[0].feedUrl)
        assertEquals("https://a.example/600.jpg", hits[0].artworkUrl)
        assertEquals("Technology", hits[0].genre)
        assertEquals("Track Fallback", hits[1].name)
        assertEquals("https://b.example/300x300bb.jpg", hits[1].artworkUrl)
    }

    @Test fun searchParsingHandlesBadJsonAndCapsAtTwelve() {
        assertEquals(0, ChartParsing.parseSearchHits("not json").size)
        assertEquals(0, ChartParsing.parseSearchHits("{}").size)
        val items = (1..20).joinToString(",") {
            """{"collectionId":$it,"collectionName":"S$it","feedUrl":"https://x.example/$it.xml"}"""
        }
        val hits = ChartParsing.parseSearchHits("""{"results":[$items]}""")
        assertEquals(ChartParsing.MAX_SEARCH_HITS, hits.size)
    }
}
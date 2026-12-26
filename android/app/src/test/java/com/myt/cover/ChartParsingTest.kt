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
        // 对齐 Windows 桌面端 STORES / CATS：中国大陆居首，新西兰收尾；10 个分类。
        assertEquals("中国大陆", ChartCatalog.regions.first())
        assertEquals("新西兰", ChartCatalog.regions.last())
        assertEquals(listOf("阿联酋", "南非", "新西兰"), ChartCatalog.regions.takeLast(3))
        assertEquals("总榜", ChartCatalog.tabs.first())
        assertEquals("艺术", ChartCatalog.tabs.last())
        assertEquals("cn", ChartCatalog.regionCode("中国大陆"))
        assertEquals("us", ChartCatalog.regionCode("美国"))
        assertEquals("tw", ChartCatalog.regionCode("中国台湾"))
        assertEquals("hk", ChartCatalog.regionCode("中国香港"))
        assertEquals("ae", ChartCatalog.regionCode("阿联酋"))
        assertEquals("nz", ChartCatalog.regionCode("新西兰"))
        assertEquals("https://itunes.apple.com/us/rss/toppodcasts/limit=50/json", ChartCatalog.chartUrl("美国", "总榜"))
        assertEquals(
            "https://itunes.apple.com/cn/rss/toppodcasts/limit=50/genre=1318/json",
            ChartCatalog.chartUrl("中国大陆", "科技"),
        )
        assertEquals(1318, ChartCatalog.genreId("科技"))
        assertEquals(1321, ChartCatalog.genreId("商业"))
        assertEquals(1303, ChartCatalog.genreId("喜剧"))
        assertEquals(1489, ChartCatalog.genreId("新闻"))
        assertEquals(1324, ChartCatalog.genreId("社会与文化"))
        assertEquals(1533, ChartCatalog.genreId("科学"))
        assertEquals(1512, ChartCatalog.genreId("健康"))
        assertEquals(1487, ChartCatalog.genreId("历史"))
        assertEquals(1488, ChartCatalog.genreId("真实犯罪"))
        assertEquals(1301, ChartCatalog.genreId("艺术"))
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
        assertEquals("cn-g1318.json", ChartCatalog.cacheKey("中国大陆", "科技"))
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
            val missing = ChartCache.file(dir, "中国大陆", "科技")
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
    @Test fun enrichParsesLookupAndMergesWindowsFields() {
        val raw = """
            {"resultCount":2,"results":[
              {"collectionId":1502871393,"artistName":"All-In Podcast, LLC","primaryGenreName":"Technology",
               "trackCount":210,"feedUrl":"https://feeds.example.com/all-in.xml","artworkUrl600":"https://is1.mzstatic.com/a/600x600bb.jpg"},
              {"collectionId":42,"artistName":"","primaryGenreName":"Comedy","trackCount":12,"feedUrl":"ftp://bad/feed"}
            ]}
        """.trimIndent()
        val enrich = ChartParsing.parseEnrich(raw)
        assertEquals(2, enrich.size)
        assertEquals("科技", enrich.getValue("1502871393").genre)
        assertEquals(210, enrich.getValue("1502871393").count)
        assertEquals("https://feeds.example.com/all-in.xml", enrich.getValue("1502871393").feed)
        assertEquals("", enrich.getValue("42").feed)
        val entries = listOf(
            ChartEntry("1502871393", "All-In Podcast", "Old", "", "https://a/170x170bb.jpg", "https://apple/1"),
            ChartEntry("42", "Comedy Show", "Somebody", "喜剧", "", ""),
            ChartEntry("99", "Unknown", "Host", "历史", "", ""),
        )
        val merged = ChartParsing.applyEnrich(entries, enrich)
        assertEquals("All-In Podcast, LLC", merged[0].artist)
        assertEquals("科技", merged[0].genre)
        assertEquals(210, merged[0].count)
        assertEquals("https://feeds.example.com/all-in.xml", merged[0].feed)
        assertEquals("https://is1.mzstatic.com/a/600x600bb.jpg", merged[0].artworkUrl)
        // 已有分类保留，不覆盖；空 author 保留原值
        assertEquals("喜剧", merged[1].genre)
        assertEquals("Somebody", merged[1].artist)
        assertEquals(12, merged[1].count)
        assertEquals("", merged[1].feed)
        // 未命中条目原样保留
        assertEquals(entries[2], merged[2])
        assertEquals("feeds.example.com", ChartParsing.showHost("https://www.feeds.example.com/a/b?x=1"))
        assertEquals("", ChartParsing.showHost("  "))
        assertEquals("https://is1.mzstatic.com/a/600x600bb.jpg", ChartParsing.upgradeArtwork600("https://is1.mzstatic.com/a/100x100bb.jpg"))
    }
}
